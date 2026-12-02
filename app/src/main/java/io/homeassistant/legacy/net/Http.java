package io.homeassistant.legacy.net;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

/** Minimal blocking HTTP client built on HttpURLConnection. Never call it on the main thread. */
public final class Http {
    private static Context appContext;

    private Http() {
    }

    public static void init(Context context) {
        appContext = context.getApplicationContext();
        // Platform keep-alive is fine on 4.3, but keep the pool small: RAM is scarce.
        System.setProperty("http.maxConnections", "3");
    }

    public static final class Response {
        public final int code;
        public final byte[] body;

        Response(int code, byte[] body) {
            this.code = code;
            this.body = body;
        }

        public boolean ok() {
            return code >= 200 && code < 300;
        }

        public String text() {
            try {
                return new String(body, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public static HttpURLConnection open(String url, String bearer) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (c instanceof HttpsURLConnection) {
            ((HttpsURLConnection) c).setSSLSocketFactory(Tls.factory(appContext));
        }
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "HomeAssistantLegacy/1.0 (Android 4.3)");
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
        return c;
    }

    public static Response request(String method, String url, String bearer, String contentType, byte[] body)
            throws IOException {
        HttpURLConnection c = open(url, bearer);
        try {
            c.setRequestMethod(method);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", contentType);
                c.setFixedLengthStreamingMode(body.length);
                OutputStream out = c.getOutputStream();
                out.write(body);
                out.close();
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Response(code, in == null ? new byte[0] : readAll(in));
        } finally {
            c.disconnect();
        }
    }

    public static Response get(String url, String bearer) throws IOException {
        return request("GET", url, bearer, null, null);
    }

    public static Response postJson(String url, String bearer, String json) throws IOException {
        return request("POST", url, bearer, "application/json", json.getBytes("UTF-8"));
    }

    public static Response postForm(String url, Map<String, String> form) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        return request("POST", url, null, "application/x-www-form-urlencoded", sb.toString().getBytes("UTF-8"));
    }

    /**
     * Downloads an image and decodes it subsampled so that it is not much bigger than the requested size:
     * a full-size camera snapshot would not even fit in the 48 MB heap of the target devices.
     */
    public static Bitmap bitmap(String url, String bearer, int maxWidth, int maxHeight) throws IOException {
        Response r = get(url, bearer);
        if (!r.ok()) throw new IOException("HTTP " + r.code);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(r.body, 0, r.body.length, o);
        int sample = 1;
        while ((o.outWidth / (sample * 2)) >= maxWidth && (o.outHeight / (sample * 2)) >= maxHeight) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        // Small pictures (avatars) may be transparent; big ones (cameras) are not and halve their memory.
        o.inPreferredConfig = maxWidth * maxHeight <= 160 * 160 ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        o.inPurgeable = true;
        o.inInputShareable = true;
        return BitmapFactory.decodeByteArray(r.body, 0, r.body.length, o);
    }

    public static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
