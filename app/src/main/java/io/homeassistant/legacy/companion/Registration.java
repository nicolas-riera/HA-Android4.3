package io.homeassistant.legacy.companion;

import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.BuildConfig;
import io.homeassistant.legacy.Prefs;
import io.homeassistant.legacy.core.Auth;
import io.homeassistant.legacy.net.Http;
import io.homeassistant.legacy.util.J;

/** Registration with the mobile_app integration, and its webhook API. Blocking calls. */
public final class Registration {
    private static final String TAG = "Registration";
    public static final String APP_ID = "io.homeassistant.legacy";

    private Registration() {
    }

    public static String deviceId() {
        String id = Settings.Secure.getString(App.get().getContentResolver(), Settings.Secure.ANDROID_ID);
        return id != null ? id : Build.SERIAL;
    }

    /** Registers this device; returns null on success or an error message. */
    public static String register(String deviceName) {
        App app = App.get();
        String base = app.prefs.internalUrl();
        try {
            String token = Auth.accessToken(base);
            JSONObject body = J.obj(
                    "device_id", deviceId(),
                    "app_id", APP_ID,
                    "app_name", "Home Assistant (Android 4)",
                    "app_version", BuildConfig.VERSION_NAME,
                    "device_name", deviceName,
                    "manufacturer", Build.MANUFACTURER,
                    "model", Build.MODEL,
                    "os_name", "Android",
                    "os_version", Build.VERSION.RELEASE,
                    "supports_encryption", false,
                    // Notifications are delivered over the WebSocket: no Firebase on these devices.
                    "app_data", J.obj("push_websocket_channel", true));
            Http.Response r = Http.postJson(base + "/api/mobile_app/registrations", token, body.toString());
            if (!r.ok()) return "HTTP " + r.code + " " + r.text();
            JSONObject res = new JSONObject(r.text());
            app.prefs.setRegistration(J.str(res, "webhook_id"), J.str(res, "cloudhook_url"),
                    J.str(res, "remote_ui_url"));
            app.prefs.setDeviceName(deviceName);
            Sensors.registerAll(app);
            return null;
        } catch (Exception e) {
            Log.w(TAG, "registration failed", e);
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    /** Updates the registration (app version, name) at startup. */
    public static void updateRegistration() {
        App app = App.get();
        Prefs p = app.prefs;
        if (p.webhookId() == null) return;
        JSONObject data = J.obj(
                "app_version", BuildConfig.VERSION_NAME,
                "device_name", p.deviceName() == null ? Build.MODEL : p.deviceName(),
                "manufacturer", Build.MANUFACTURER,
                "model", Build.MODEL,
                "os_version", Build.VERSION.RELEASE,
                "app_data", J.obj("push_websocket_channel", true));
        webhook("update_registration", data);
    }

    /**
     * Sends a webhook message. Returns the parsed response (object or array), or null on failure.
     * A 410 response means the device was deleted in Home Assistant: the registration is dropped.
     */
    public static Object webhook(String type, Object data) {
        App app = App.get();
        String id = app.prefs.webhookId();
        if (id == null) return null;
        String base = app.client.baseUrl();
        String url = base + "/api/webhook/" + id;
        try {
            Http.Response r = Http.postJson(url, null, J.obj("type", type, "data", data).toString());
            if (r.code == 410) {
                Log.w(TAG, "device removed from Home Assistant");
                app.prefs.clearRegistration();
                return null;
            }
            if (!r.ok()) {
                // The internal URL may be unreachable: try the cloudhook.
                String cloud = app.prefs.cloudhookUrl();
                if (cloud != null && !cloud.isEmpty()) {
                    r = Http.postJson(cloud, null, J.obj("type", type, "data", data).toString());
                }
                if (!r.ok()) return null;
            }
            String text = r.text().trim();
            if (text.isEmpty()) return new JSONObject();
            if (text.startsWith("[")) return new org.json.JSONArray(text);
            return new JSONObject(text);
        } catch (IOException | org.json.JSONException e) {
            Log.w(TAG, "webhook " + type + " failed: " + e);
            return null;
        }
    }
}
