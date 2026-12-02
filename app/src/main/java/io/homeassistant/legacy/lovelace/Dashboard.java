package io.homeassistant.legacy.lovelace;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.util.J;

/**
 * Loads a dashboard config: from the disk cache first (instant display), then from the server. Dashboards
 * without a stored config, or using a strategy, are generated locally.
 */
public final class Dashboard {
    public interface Callback {
        /** @param config the dashboard config ({views: [...]}); never null. */
        void onConfig(JSONObject config, boolean fromCache);
    }

    private static final ExecutorService disk = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private Dashboard() {
    }

    private static String cacheKey(String urlPath) {
        return "lovelace_" + (urlPath == null ? "default" : urlPath.replaceAll("[^A-Za-z0-9_-]", "_"));
    }

    /** Delivers the cached config (if any), then the fresh one when connected. */
    public static void load(final String urlPath, final Callback cb) {
        final App app = App.get();
        disk.execute(() -> {
            final JSONObject cached = J.parse(app.hass.readCacheBlocking(cacheKey(urlPath)));
            main.post(() -> {
                if (cached != null) cb.onConfig(cached, true);
                fetch(urlPath, cached, cb);
            });
        });
    }

    /** Fetches the config from the server; {@code cb} is called only when it differs from {@code current}. */
    public static void fetch(final String urlPath, final JSONObject current, final Callback cb) {
        final Hass hass = App.get().hass;
        if (!hass.client.isConnected()) return;
        HaClient.Command cmd = HaClient.newCommand("lovelace/config").putSafe("force", false);
        if (urlPath != null) cmd.putSafe("url_path", urlPath);
        hass.client.send(cmd, (ok, r, e) -> {
            JSONObject config;
            if (ok && r instanceof JSONObject) {
                config = (JSONObject) r;
                hass.writeCache(cacheKey(urlPath) + "_raw", config.toString());
                JSONObject strategy = config.optJSONObject("strategy");
                if (strategy != null) config = fromStrategy(hass, strategy);
            } else if (e != null && "config_not_found".equals(J.str(e, "code"))) {
                config = Generator.generate(hass);
            } else {
                return;
            }
            String text = config.toString();
            if (current != null && text.equals(current.toString())) return;
            hass.writeCache(cacheKey(urlPath), text);
            cb.onConfig(config, false);
        });
    }

    private static JSONObject fromStrategy(Hass hass, JSONObject strategy) {
        String type = J.str(strategy, "type", "original-states");
        if ("original-states".equals(type) || "areas".equals(type) || "home".equals(type)) {
            return Generator.generate(hass);
        }
        // Map, iframe, energy...: a single view with an unsupported placeholder.
        return J.obj("views", J.arr(J.obj("title", type, "cards",
                J.arr(J.obj("type", "strategy:" + type)))));
    }

    /** Whether a config was generated locally (it must be regenerated when entities change). */
    public static boolean isGenerated(JSONObject config) {
        return config.optBoolean(Generator.GENERATED, false);
    }
}
