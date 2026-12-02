package io.homeassistant.legacy.ui;

import android.content.ComponentCallbacks2;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Auth;

/** Downloads pictures (entity pictures, camera snapshots) off the main thread, with a small memory cache. */
public final class ImageLoader {
    private static final String TAG = "ImageLoader";

    public interface Callback {
        void onBitmap(Bitmap bitmap);
    }

    // At most ~4 MB of decoded pictures: the heap is 48 MB on the target devices.
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getRowBytes() * value.getHeight();
        }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(2);
    private static final Handler main = new Handler(Looper.getMainLooper());

    private ImageLoader() {
    }

    public static Bitmap cached(String url, int w, int h) {
        return cache.get(url + "#" + w + "x" + h);
    }

    /** Loads {@code pathOrUrl} (relative to the server or absolute), callback on the main thread. */
    public static void load(final String pathOrUrl, final int w, final int h, final boolean noCache,
                            final Callback cb) {
        if (pathOrUrl == null) return;
        final String key = pathOrUrl + "#" + w + "x" + h;
        if (!noCache) {
            Bitmap b = cache.get(key);
            if (b != null) {
                cb.onBitmap(b);
                return;
            }
        }
        final App app = App.get();
        final String url = app.hass.url(pathOrUrl);
        final String base = app.client.baseUrl();
        // Only send the token to our own server.
        final boolean ours = url.startsWith(base);
        pool.execute(() -> {
            try {
                String token = ours ? Auth.accessToken(base) : null;
                Bitmap b = io.homeassistant.legacy.net.Http.bitmap(url, token, w, h);
                if (b == null) return;
                cache.put(key, b);
                main.post(() -> cb.onBitmap(b));
            } catch (Throwable t) {
                Log.w(TAG, "load failed " + pathOrUrl + ": " + t);
            }
        });
    }

    public static void trim(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) cache.evictAll();
        else if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) cache.trimToSize(cache.size() / 2);
    }
}
