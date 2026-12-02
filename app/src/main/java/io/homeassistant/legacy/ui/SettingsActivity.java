package io.homeassistant.legacy.ui;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.BuildConfig;
import io.homeassistant.legacy.Prefs;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.companion.BackgroundUpdate;
import io.homeassistant.legacy.companion.HaService;
import io.homeassistant.legacy.companion.Registration;
import io.homeassistant.legacy.companion.Sensors;
import io.homeassistant.legacy.core.Auth;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.ui.widget.Draw;
import io.homeassistant.legacy.util.J;
import io.homeassistant.legacy.widget.EntityWidgetProvider;

/**
 * Settings, in two pages like the frontend: the profile (account, theme, logout) and the companion app
 * settings (server, background updates, sensors, widgets).
 */
public final class SettingsActivity extends Activity {
    public static final String EXTRA_PROFILE = "profile";

    private App app;
    private Prefs prefs;
    private Localize l;
    private LinearLayout list;
    private LinearLayout card;
    private boolean profile;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get();
        prefs = app.prefs;
        l = app.hass.localize;
        profile = getIntent().getBooleanExtra(EXTRA_PROFILE, false);
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Theme.background);
        LinearLayout bar = Ui.horizontal(this);
        bar.setBackgroundColor(Theme.headerBg);
        TextView back = Ui.iconButton(this, "mdi:arrow-left", Theme.headerText);
        back.setOnClickListener(v -> finish());
        bar.addView(back, Ui.lp(Theme.dp(48), Theme.dp(48)));
        TextView title = Ui.singleLine(Ui.text(this, profile ? l.t("panel.profile") : l.t("panel.config"), 19,
                Theme.headerText));
        title.setPadding(Theme.dp(6), 0, 0, 0);
        bar.addView(title, Ui.lp(0, Ui.WRAP, 1));
        root.addView(bar, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));
        root.addView(Ui.divider(this));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        list = Ui.vertical(this);
        list.setPadding(Theme.dp(8), Theme.dp(4), Theme.dp(8), Theme.dp(16));
        sv.addView(list);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        list.removeAllViews();
        if (profile) buildProfile();
        else buildSettings();
    }

    // ------------------------------------------------------------------ profile

    private void buildProfile() {
        String user = J.str(app.hass.user, "name", "?");
        section(null);
        LinearLayout head = Ui.horizontal(this);
        head.setPadding(Theme.dp(16), Theme.dp(14), Theme.dp(16), Theme.dp(14));
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = Ui.text(this, initials(user), 16, 0xFFFFFFFF);
        badge.setTypeface(Ui.MEDIUM);
        badge.setGravity(Gravity.CENTER);
        badge.setBackgroundDrawable(Ui.round(Theme.primary, 20));
        head.addView(badge, Ui.lp(Theme.dp(40), Theme.dp(40)));
        LinearLayout texts = Ui.vertical(this);
        texts.setPadding(Theme.dp(14), 0, 0, 0);
        texts.addView(Ui.title(this, user, 18));
        if (app.hass.user.optBoolean("is_owner", false)) {
            texts.addView(Ui.text(this, l.t("ui.panel.profile.is_owner"), 13, Theme.textSecondary));
        }
        head.addView(texts, Ui.lp(0, Ui.WRAP, 1));
        card.addView(head);

        section(l.t("ui.panel.profile.themes.header"));
        final String[] themes = {Prefs.THEME_AUTO, Prefs.THEME_LIGHT, Prefs.THEME_DARK};
        final String[] labels = {l.t("ui.panel.profile.themes.dark_mode.auto"),
                l.t("ui.panel.profile.themes.dark_mode.light"), l.t("ui.panel.profile.themes.dark_mode.dark")};
        int cur = 2;
        for (int i = 0; i < themes.length; i++) if (themes[i].equals(prefs.theme())) cur = i;
        final int current = cur;
        item("mdi:palette", l.t("ui.panel.profile.themes.theme_mode"), labels[cur], v ->
                Dialogs.select(this, l.t("ui.panel.profile.themes.theme_mode"), labels, current, i -> {
                    if (i == current) return;
                    prefs.setTheme(themes[i]);
                    Theme.init(app, prefs);
                    // Colors are read when views are built: restart the screens.
                    startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                }));
        toggle("mdi:monitor", getString(R.string.settings_keep_screen_on),
                getString(R.string.settings_keep_screen_on_summary), prefs.keepScreenOn(),
                on -> prefs.setBool("keep_screen_on", on));

        section(null);
        TextView logout = Ui.text(this, l.t("ui.panel.profile.logout"), 15, Theme.error);
        logout.setTypeface(Ui.MEDIUM);
        logout.setGravity(Gravity.CENTER);
        logout.setMinHeight(Theme.dp(48));
        logout.setBackgroundDrawable(Ui.pressableRect());
        logout.setOnClickListener(v -> Dialogs.confirm(this, l.t("ui.panel.profile.logout_text"), this::logout));
        card.addView(logout, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && sb.length() < 2) sb.append(Character.toUpperCase(part.charAt(0)));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ companion settings

    private void buildSettings() {
        section(getString(R.string.settings_server));
        item("mdi:home-import-outline", getString(R.string.settings_internal_url), prefs.internalUrl(), v ->
                Dialogs.text(this, getString(R.string.settings_internal_url), prefs.internalUrl(), false, t -> {
                    String url = Auth.normalizeUrl(t);
                    if (url == null || url.isEmpty()) return;
                    prefs.setServer(url, prefs.externalUrl(), prefs.homeSsids());
                    app.client.reconnect();
                    build();
                }));
        item("mdi:web", getString(R.string.settings_external_url), prefs.externalUrl() == null ? "—"
                : prefs.externalUrl(), v ->
                Dialogs.text(this, getString(R.string.settings_external_url), prefs.externalUrl(), false, t -> {
                    String url = t.trim().isEmpty() ? null : Auth.normalizeUrl(t);
                    prefs.setServer(prefs.internalUrl(), url, prefs.homeSsids());
                    build();
                }));
        item("mdi:wifi", getString(R.string.settings_home_ssids), prefs.homeSsids() == null
                || prefs.homeSsids().isEmpty() ? getString(R.string.settings_home_ssids_summary) : prefs.homeSsids(),
                v -> Dialogs.text(this, getString(R.string.settings_home_ssids), prefs.homeSsids(), false, t -> {
                    prefs.setServer(prefs.internalUrl(), prefs.externalUrl(), t.trim());
                    build();
                }));

        section(getString(R.string.settings_background));
        toggle("mdi:update", getString(R.string.settings_background_enabled),
                getString(R.string.settings_background_enabled_summary, prefs.updateIntervalMinutes()),
                prefs.backgroundUpdates(), on -> {
                    prefs.setBool("background_updates", on);
                    BackgroundUpdate.schedule(this);
                });
        boolean charging = BackgroundUpdate.isCharging(this);
        toggle("mdi:battery-charging", getString(R.string.settings_only_charging),
                getString(R.string.settings_only_charging_summary, getString(charging ? R.string.battery_charging
                        : R.string.battery_discharging)), prefs.updateOnlyWhenCharging(), on -> {
                    prefs.setBool("update_only_charging", on);
                    BackgroundUpdate.schedule(this);
                });
        final int[] intervals = {15, 30, 60, 120};
        final String[] intervalLabels = new String[intervals.length];
        int ci = 0;
        for (int i = 0; i < intervals.length; i++) {
            intervalLabels[i] = getString(R.string.interval_minutes, intervals[i]);
            if (intervals[i] == prefs.updateIntervalMinutes()) ci = i;
        }
        final int currentInterval = ci;
        item("mdi:timer-outline", getString(R.string.settings_interval), intervalLabels[ci], v ->
                Dialogs.select(this, getString(R.string.settings_interval), intervalLabels, currentInterval, i -> {
                    prefs.setUpdateIntervalMinutes(intervals[i]);
                    BackgroundUpdate.schedule(this);
                    build();
                }));
        toggle("mdi:wifi-refresh", getString(R.string.settings_reconnect_wifi),
                getString(R.string.settings_reconnect_wifi_summary), prefs.reconnectWifi(),
                on -> prefs.setBool("reconnect_wifi", on));
        item("mdi:history", getString(R.string.settings_last_update), lastUpdate(), v -> {
            BackgroundUpdate.runNow(this, true);
            app.toast(getString(R.string.update_started));
            list.postDelayed(() -> {
                if (!isFinishing()) build();
            }, 8000);
        });

        section(getString(R.string.settings_companion));
        toggle("mdi:lan-connect", getString(R.string.settings_persistent),
                getString(R.string.settings_persistent_summary), prefs.persistentConnection(), on -> {
                    prefs.setBool("persistent_connection", on);
                    HaService.start(this, HaService.ACTION_FOREGROUND);
                });
        int widgets = AppWidgetManager.getInstance(this).getAppWidgetIds(new ComponentName(this,
                EntityWidgetProvider.class)).length;
        item("mdi:widgets-outline", getString(R.string.settings_widgets, widgets),
                getString(R.string.settings_widgets_summary), widgets == 0 ? null : v -> {
                    EntityWidgetProvider.refreshAll(this);
                    app.toast(getString(R.string.update_started));
                });
        if (prefs.webhookId() != null) {
            item("mdi:cellphone", getString(R.string.settings_device_name), getString(R.string.settings_registered,
                    prefs.deviceName() == null ? Build.MODEL : prefs.deviceName()), null);
            item("mdi:upload", getString(R.string.settings_update_sensors), null, v -> {
                BackgroundUpdate.runNow(this, true);
                app.toast(getString(R.string.update_started));
            });
            section(getString(R.string.settings_sensors));
            for (final Sensors.Def d : Sensors.ALL) {
                toggle(d.icon, d.name, sensorValue(d), prefs.sensorEnabled(d.id, true), on -> {
                    prefs.setSensorEnabled(d.id, on);
                    new Thread(() -> Sensors.registerAll(app), "sensors").start();
                });
            }
        } else {
            item("mdi:cellphone-arrow-down", getString(R.string.settings_register),
                    getString(R.string.settings_not_registered), v ->
                            Dialogs.text(this, getString(R.string.device_name), Build.MODEL, false, name -> {
                                final String n = name.trim().isEmpty() ? Build.MODEL : name.trim();
                                new Thread(() -> {
                                    String err = Registration.register(n);
                                    runOnUiThread(() -> {
                                        if (err != null) app.toast(getString(R.string.registration_failed, err));
                                        else HaService.start(this, HaService.ACTION_FOREGROUND);
                                        build();
                                    });
                                }, "register").start();
                            }));
        }

        section(getString(R.string.settings_about));
        item("mdi:information-outline", getString(R.string.settings_version, BuildConfig.VERSION_NAME,
                app.client.haVersion() == null ? "?" : app.client.haVersion()), null, null);
        item("mdi:delete-sweep-outline", getString(R.string.settings_clear_cache), null, v -> {
            app.hass.clearCache();
            ImageLoader.trim(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
            app.toast(getString(R.string.cache_cleared));
        });
        item("mdi:account-circle-outline", l.t("panel.profile"), J.str(app.hass.user, "name", null), v ->
                startActivity(new Intent(this, SettingsActivity.class).putExtra(EXTRA_PROFILE, true)));
    }

    private String lastUpdate() {
        long t = prefs.lastUpdateTime();
        if (t <= 0) return getString(R.string.last_update_never);
        String when = app.format.relative(t);
        String error = prefs.lastUpdateError();
        if ("network".equals(error)) return getString(R.string.last_update_network, when);
        if ("server".equals(error)) return getString(R.string.last_update_server, when);
        return getString(R.string.last_update_ok, when);
    }

    /** The sensor's state in Home Assistant, when the app knows it. */
    private String sensorValue(Sensors.Def d) {
        for (Entity e : app.hass.states.all()) {
            io.homeassistant.legacy.core.Registry.EntityEntry entry = app.hass.registry.entity(e.id);
            if (entry == null || !"mobile_app".equals(entry.platform)) continue;
            io.homeassistant.legacy.core.Registry.Device device = app.hass.registry.deviceOf(e.id);
            String mine = prefs.deviceName() == null ? Build.MODEL : prefs.deviceName();
            if (device == null || !mine.equals(device.displayName())) continue;
            String friendly = e.friendlyName();
            if (friendly != null && friendly.endsWith(d.name)) return app.format.state(e);
        }
        return null;
    }

    private void logout() {
        final String base = app.client.baseUrl();
        new Thread(() -> Auth.revoke(base), "logout").start();
        stopService(new Intent(this, HaService.class));
        EntityWidgetProvider.detach();
        app.client.disconnect();
        prefs.clearSession();
        prefs.clearRegistration();
        app.hass.reset();
        BackgroundUpdate.schedule(this);
        startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    // ------------------------------------------------------------------ builders

    /** Starts a new group: an optional title, then a card that receives the next rows. */
    private void section(String title) {
        if (title != null) {
            TextView t = Ui.text(this, title, 14, Theme.textSecondary);
            t.setTypeface(Ui.MEDIUM);
            t.setPadding(Theme.dp(8), Theme.dp(16), Theme.dp(8), Theme.dp(6));
            list.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        card = Ui.vertical(this);
        card.setBackgroundDrawable(Ui.cardBackground());
        card.setPadding(0, Theme.dp(2), 0, Theme.dp(2));
        LinearLayout.LayoutParams lp = Ui.lp(Ui.MATCH, Ui.WRAP);
        if (title == null) lp.topMargin = Theme.dp(12);
        list.addView(card, lp);
    }

    private LinearLayout row(String icon) {
        LinearLayout row = Ui.horizontal(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), Theme.dp(8));
        row.setMinimumHeight(Theme.dp(52));
        if (icon != null) {
            row.addView(Ui.icon(this, icon, 22, Theme.textSecondary), Ui.lpMargins(Theme.dp(28), Ui.WRAP, 0, 0,
                    Theme.dp(14), 0));
        }
        if (card.getChildCount() > 0) {
            View div = Ui.divider(this);
            card.addView(div, Ui.lpMargins(Ui.MATCH, 1, Theme.dp(icon != null ? 54 : 12), 0, 0, 0));
        }
        return row;
    }

    private void item(String icon, String title, String summary, View.OnClickListener l) {
        LinearLayout row = row(icon);
        LinearLayout texts = Ui.vertical(this);
        texts.addView(Ui.text(this, title, 15, Theme.textPrimary));
        if (summary != null) texts.addView(Ui.text(this, summary, 13, Theme.textSecondary));
        row.addView(texts, Ui.lp(0, Ui.WRAP, 1));
        if (l != null) {
            row.addView(Ui.icon(this, "mdi:chevron-right", 20, Theme.textSecondary), Ui.lp(Ui.WRAP, Ui.WRAP));
            row.setBackgroundDrawable(Ui.pressableRect());
            row.setOnClickListener(l);
        }
        card.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private interface OnToggle {
        void on(boolean on);
    }

    private void toggle(String icon, String title, String summary, boolean value, final OnToggle cb) {
        LinearLayout row = row(icon);
        row.setBackgroundDrawable(Ui.pressableRect());
        LinearLayout texts = Ui.vertical(this);
        texts.addView(Ui.text(this, title, 15, Theme.textPrimary));
        if (summary != null) texts.addView(Ui.text(this, summary, 13, Theme.textSecondary));
        row.addView(texts, Ui.lp(0, Ui.WRAP, 1));
        final SwitchView sw = new SwitchView(this, value);
        row.addView(sw, Ui.lpMargins(Theme.dp(44), Theme.dp(28), Theme.dp(8), 0, 0, 0));
        row.setOnClickListener(v -> {
            sw.checked = !sw.checked;
            sw.invalidate();
            cb.on(sw.checked);
        });
        card.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    /** The frontend's switch, drawn (the Holo one does not match). */
    private static final class SwitchView extends View {
        boolean checked;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SwitchView(android.content.Context c, boolean checked) {
            super(c);
            this.checked = checked;
        }

        @Override
        protected void onDraw(Canvas c) {
            Draw.switchControl(c, getWidth() / 2f, getHeight() / 2f, checked ? 1f : 0f, true, paint);
        }
    }
}
