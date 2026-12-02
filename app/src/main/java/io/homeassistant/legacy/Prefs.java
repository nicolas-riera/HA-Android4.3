package io.homeassistant.legacy;

import android.content.Context;
import android.content.SharedPreferences;

/** Typed access to the app settings. */
public final class Prefs {
    public static final String THEME_AUTO = "auto", THEME_LIGHT = "light", THEME_DARK = "dark";

    private final SharedPreferences sp;

    Prefs(Context context) {
        sp = context.getSharedPreferences("ha", Context.MODE_PRIVATE);
    }

    public SharedPreferences raw() {
        return sp;
    }

    // --- Server ---

    public String internalUrl() {
        return sp.getString("internal_url", null);
    }

    public String externalUrl() {
        return sp.getString("external_url", null);
    }

    /** Comma separated SSIDs on which the internal URL is preferred; empty means "always try internal first". */
    public String homeSsids() {
        return sp.getString("home_ssids", "");
    }

    public void setServer(String internal, String external, String ssids) {
        sp.edit().putString("internal_url", internal).putString("external_url", external)
                .putString("home_ssids", ssids == null ? "" : ssids).apply();
    }

    public boolean isLoggedIn() {
        return refreshToken() != null && internalUrl() != null;
    }

    // --- Tokens ---

    public String accessToken() {
        return sp.getString("access_token", null);
    }

    public String refreshToken() {
        return sp.getString("refresh_token", null);
    }

    public long tokenExpiry() {
        return sp.getLong("token_expiry", 0);
    }

    public void setTokens(String access, String refresh, long expiry) {
        SharedPreferences.Editor e = sp.edit().putString("access_token", access).putLong("token_expiry", expiry);
        if (refresh != null) e.putString("refresh_token", refresh);
        e.commit();
    }

    public void clearSession() {
        sp.edit().remove("access_token").remove("refresh_token").remove("token_expiry")
                .remove("webhook_id").remove("cloudhook_url").remove("remote_ui_url").remove("registration_secret")
                .remove("last_dashboard").remove("last_view").commit();
    }

    // --- Mobile app registration ---

    public String webhookId() {
        return sp.getString("webhook_id", null);
    }

    public String cloudhookUrl() {
        return sp.getString("cloudhook_url", null);
    }

    public void setRegistration(String webhookId, String cloudhookUrl, String remoteUiUrl) {
        sp.edit().putString("webhook_id", webhookId).putString("cloudhook_url", cloudhookUrl)
                .putString("remote_ui_url", remoteUiUrl).apply();
    }

    public void clearRegistration() {
        sp.edit().remove("webhook_id").remove("cloudhook_url").remove("remote_ui_url").apply();
    }

    public String deviceName() {
        return sp.getString("device_name", null);
    }

    public void setDeviceName(String name) {
        sp.edit().putString("device_name", name).apply();
    }

    // --- UI ---

    public String theme() {
        return sp.getString("theme", THEME_DARK);
    }

    public void setTheme(String theme) {
        sp.edit().putString("theme", theme).apply();
    }

    public String lastDashboard() {
        return sp.getString("last_dashboard", null);
    }

    public String lastView() {
        return sp.getString("last_view", null);
    }

    public void setLast(String dashboard, String view) {
        sp.edit().putString("last_dashboard", dashboard).putString("last_view", view).apply();
    }

    public boolean keepScreenOn() {
        return sp.getBoolean("keep_screen_on", false);
    }

    // --- Companion features ---

    /** Keep a background connection to receive notifications and update widgets live. */
    public boolean persistentConnection() {
        return sp.getBoolean("persistent_connection", false);
    }

    /** Periodic widget and sensor updates (see BackgroundUpdate). */
    public boolean backgroundUpdates() {
        return sp.getBoolean("background_updates", true);
    }

    public boolean updateOnlyWhenCharging() {
        return sp.getBoolean("update_only_charging", true);
    }

    public int updateIntervalMinutes() {
        return sp.getInt("update_interval", 15);
    }

    public void setUpdateIntervalMinutes(int minutes) {
        sp.edit().putInt("update_interval", minutes).apply();
    }

    public boolean reconnectWifi() {
        return sp.getBoolean("reconnect_wifi", true);
    }

    public long lastUpdateTime() {
        return sp.getLong("last_update_time", 0);
    }

    /** Why the last background update failed ("network", "server"), or null if it worked. */
    public String lastUpdateError() {
        return sp.getString("last_update_error", null);
    }

    public void setLastUpdate(long time, String error) {
        sp.edit().putLong("last_update_time", time).putString("last_update_error", error).apply();
    }

    public boolean sensorEnabled(String id, boolean def) {
        return sp.getBoolean("sensor_" + id, def);
    }

    public void setSensorEnabled(String id, boolean enabled) {
        sp.edit().putBoolean("sensor_" + id, enabled).apply();
    }

    public boolean getBool(String key, boolean def) {
        return sp.getBoolean(key, def);
    }

    public void setBool(String key, boolean value) {
        sp.edit().putBoolean(key, value).apply();
    }
}
