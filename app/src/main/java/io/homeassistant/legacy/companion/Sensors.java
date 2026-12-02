package io.homeassistant.legacy.companion;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.util.J;

/**
 * Device sensors reported to Home Assistant through the mobile_app webhook, like the official companion app.
 * Blocking calls: run them on a background thread.
 */
public final class Sensors {
    private static final String TAG = "Sensors";

    /** Sensor definition: unique id, name, type, device class, unit, icon, entity category, state class. */
    public static final class Def {
        public final String id, name, type, deviceClass, unit, icon, category, stateClass;

        Def(String id, String name, String type, String deviceClass, String unit, String icon, String category,
            String stateClass) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.deviceClass = deviceClass;
            this.unit = unit;
            this.icon = icon;
            this.category = category;
            this.stateClass = stateClass;
        }
    }

    public static final Def[] ALL = {
            new Def("battery_level", "Battery level", "sensor", "battery", "%", "mdi:battery", "diagnostic",
                    "measurement"),
            new Def("battery_state", "Battery state", "sensor", "enum", null, "mdi:battery-charging", "diagnostic",
                    null),
            new Def("is_charging", "Is charging", "binary_sensor", "plug", null, "mdi:power-plug", "diagnostic",
                    null),
            new Def("charger_type", "Charger type", "sensor", "enum", null, "mdi:power-plug", "diagnostic", null),
            new Def("battery_temperature", "Battery temperature", "sensor", "temperature", "°C",
                    "mdi:battery", "diagnostic", "measurement"),
            new Def("wifi_connection", "Wi-Fi connection", "sensor", null, null, "mdi:wifi", null, null),
            new Def("wifi_signal_strength", "Wi-Fi signal strength", "sensor", "signal_strength", "dBm",
                    "mdi:wifi-strength-3", "diagnostic", "measurement"),
            new Def("network_type", "Network type", "sensor", null, null, "mdi:network", null, null),
            new Def("interactive", "Interactive", "binary_sensor", null, null, "mdi:cellphone", null, null),
            new Def("phone_state", "Phone state", "sensor", "enum", null, "mdi:phone", null, null),
            new Def("ringer_mode", "Ringer mode", "sensor", "enum", null, "mdi:volume-high", null, null),
            new Def("storage_sensor", "Internal storage", "sensor", null, "%", "mdi:harddisk", "diagnostic",
                    "measurement"),
            new Def("memory", "Available memory", "sensor", "data_size", "MB", "mdi:memory", "diagnostic",
                    "measurement"),
            new Def("last_reboot", "Last reboot", "sensor", "timestamp", null, "mdi:restart", "diagnostic", null),
    };

    private Sensors() {
    }

    public static boolean enabled(App app, Def d) {
        return app.prefs.sensorEnabled(d.id, true);
    }

    /** Registers every sensor (called after the device registration). */
    public static void registerAll(App app) {
        JSONObject states = collect(app);
        for (Def d : ALL) {
            JSONObject s = states.optJSONObject(d.id);
            JSONObject data = J.obj("unique_id", d.id, "name", d.name, "type", d.type, "icon", d.icon,
                    "state", s == null ? JSONObject.NULL : s.opt("state"),
                    "attributes", s == null ? new JSONObject() : s.optJSONObject("attributes"));
            if (d.deviceClass != null) J.put(data, "device_class", d.deviceClass);
            if (d.unit != null) J.put(data, "unit_of_measurement", d.unit);
            if (d.category != null) J.put(data, "entity_category", d.category);
            if (d.stateClass != null) J.put(data, "state_class", d.stateClass);
            if (!enabled(app, d)) J.put(data, "disabled", true);
            Registration.webhook("register_sensor", data);
        }
    }

    /** Sends the current value of all enabled sensors. */
    public static void update(App app) {
        if (app.prefs.webhookId() == null) return;
        JSONObject states = collect(app);
        JSONArray payload = new JSONArray();
        for (Def d : ALL) {
            if (!enabled(app, d)) continue;
            JSONObject s = states.optJSONObject(d.id);
            if (s == null) continue;
            payload.put(J.obj("unique_id", d.id, "type", d.type, "icon", J.str(s, "icon", d.icon),
                    "state", s.opt("state"), "attributes", s.optJSONObject("attributes")));
        }
        Object r = Registration.webhook("update_sensor_states", payload);
        if (r instanceof JSONObject) {
            // Sensors unknown to the server (deleted) must be registered again.
            JSONObject res = (JSONObject) r;
            boolean missing = false;
            for (Def d : ALL) {
                JSONObject o = res.optJSONObject(d.id);
                if (o != null && !o.optBoolean("success", true)
                        && "not_registered".equals(J.str(o.optJSONObject("error"), "code"))) missing = true;
            }
            if (missing) registerAll(app);
        }
    }

    private static JSONObject state(Object value, JSONObject attributes) {
        return J.obj("state", value == null ? JSONObject.NULL : value, "attributes",
                attributes == null ? new JSONObject() : attributes);
    }

    private static JSONObject collect(App app) {
        JSONObject out = new JSONObject();
        Context c = app;
        try {
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int pct = level < 0 ? -1 : Math.round(level * 100f / Math.max(1, scale));
                int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
                J.put(out, "battery_level", state(pct < 0 ? null : pct, null));
                String st;
                switch (status) {
                    case BatteryManager.BATTERY_STATUS_CHARGING:
                        st = "charging";
                        break;
                    case BatteryManager.BATTERY_STATUS_DISCHARGING:
                        st = "discharging";
                        break;
                    case BatteryManager.BATTERY_STATUS_FULL:
                        st = "full";
                        break;
                    case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                        st = "not_charging";
                        break;
                    default:
                        st = "unknown";
                }
                J.put(out, "battery_state", state(st, J.obj("options",
                        J.arr("charging", "discharging", "full", "not_charging", "unknown"))));
                J.put(out, "is_charging", state(charging, null));
                String charger = plugged == BatteryManager.BATTERY_PLUGGED_AC ? "ac"
                        : plugged == BatteryManager.BATTERY_PLUGGED_USB ? "usb"
                        : plugged == 4 /* wireless */ ? "wireless" : "none";
                J.put(out, "charger_type", state(charger, J.obj("options", J.arr("ac", "usb", "wireless", "none"))));
                int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                if (t != Integer.MIN_VALUE) J.put(out, "battery_temperature", state(t / 10.0, null));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "battery", e);
        }
        try {
            WifiManager wm = (WifiManager) c.getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            boolean wifi = ni != null && ni.isConnected() && ni.getType() == ConnectivityManager.TYPE_WIFI;
            String ssid = wifi && wi != null ? wi.getSSID() : null;
            if (ssid != null && ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() > 1) {
                ssid = ssid.substring(1, ssid.length() - 1);
            }
            JSONObject attrs = new JSONObject();
            if (wifi && wi != null) {
                J.put(attrs, "bssid", wi.getBSSID());
                J.put(attrs, "link_speed", wi.getLinkSpeed());
                int ip = wi.getIpAddress();
                J.put(attrs, "ip_address", (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF) + "."
                        + ((ip >> 24) & 0xFF));
                J.put(attrs, "frequency", JSONObject.NULL);
            }
            J.put(out, "wifi_connection", state(ssid == null ? "<not connected>" : ssid, attrs));
            if (wifi && wi != null) J.put(out, "wifi_signal_strength", state(wi.getRssi(), null));
            String type = ni == null || !ni.isConnected() ? "unavailable" : ni.getTypeName().toLowerCase(Locale.US);
            J.put(out, "network_type", state(type, null));
        } catch (RuntimeException e) {
            Log.w(TAG, "network", e);
        }
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            J.put(out, "interactive", state(pm != null && pm.isScreenOn(), null));
        } catch (RuntimeException e) {
            Log.w(TAG, "power", e);
        }
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) {
                int s = tm.getCallState();
                String v = s == TelephonyManager.CALL_STATE_RINGING ? "ringing"
                        : s == TelephonyManager.CALL_STATE_OFFHOOK ? "offhook" : "idle";
                J.put(out, "phone_state", state(v, J.obj("options", J.arr("idle", "ringing", "offhook"))));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "phone", e);
        }
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int m = am.getRingerMode();
                String v = m == AudioManager.RINGER_MODE_SILENT ? "silent"
                        : m == AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : "normal";
                J.put(out, "ringer_mode", state(v, J.obj("options", J.arr("normal", "silent", "vibrate"))));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "audio", e);
        }
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            long total = fs.getBlockCountLong() * fs.getBlockSizeLong();
            long free = fs.getAvailableBlocksLong() * fs.getBlockSizeLong();
            double pct = total == 0 ? 0 : Math.round(free * 1000.0 / total) / 10.0;
            J.put(out, "storage_sensor", state(pct, J.obj("free_internal_storage", (free >> 20) + " MB",
                    "total_internal_storage", (total >> 20) + " MB")));
        } catch (RuntimeException e) {
            Log.w(TAG, "storage", e);
        }
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            J.put(out, "memory", state(mi.availMem >> 20, J.obj("low_memory", mi.lowMemory)));
        } catch (RuntimeException e) {
            Log.w(TAG, "memory", e);
        }
        long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        // Rounded to the minute so that the value does not change at every update.
        boot = boot / 60000 * 60000;
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+00:00'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        J.put(out, "last_reboot", state(iso.format(new Date(boot)), null));
        return out;
    }
}
