package io.homeassistant.legacy.ui;

import android.app.Activity;
import android.content.Intent;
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
import io.homeassistant.legacy.companion.HaService;
import io.homeassistant.legacy.companion.Registration;
import io.homeassistant.legacy.companion.Sensors;
import io.homeassistant.legacy.core.Auth;
import io.homeassistant.legacy.util.J;
import io.homeassistant.legacy.widget.EntityWidgetProvider;

/** Companion app settings: server, appearance, background connection, sensors, account. */
public final class SettingsActivity extends Activity {
    private App app;
    private Prefs prefs;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get();
        prefs = app.prefs;
        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Theme.background);
        LinearLayout bar = Ui.horizontal(this);
        bar.setBackgroundColor(Theme.headerBg);
        TextView back = Ui.iconButton(this, "mdi:arrow-left", Theme.headerText);
        back.setOnClickListener(v -> finish());
        bar.addView(back, Ui.lp(Theme.dp(48), Theme.dp(48)));
        TextView title = Ui.title(this, getString(R.string.app_settings), 18);
        title.setTextColor(Theme.headerText);
        bar.addView(title, Ui.lp(0, Ui.WRAP, 1));
        root.addView(bar, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));
        ScrollView sv = new ScrollView(this);
        list = Ui.vertical(this);
        list.setPadding(0, 0, 0, Theme.dp(16));
        sv.addView(list);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        setContentView(root);
        build();
    }

    private void build() {
        list.removeAllViews();
        section(R.string.settings_server);
        item(getString(R.string.settings_internal_url), prefs.internalUrl(), v ->
                Dialogs.text(this, getString(R.string.settings_internal_url), prefs.internalUrl(), false, t -> {
                    String url = Auth.normalizeUrl(t);
                    if (url == null || url.isEmpty()) return;
                    prefs.setServer(url, prefs.externalUrl(), prefs.homeSsids());
                    app.client.reconnect();
                    build();
                }));
        item(getString(R.string.settings_external_url), prefs.externalUrl(), v ->
                Dialogs.text(this, getString(R.string.settings_external_url), prefs.externalUrl(), false, t -> {
                    String url = t.trim().isEmpty() ? null : Auth.normalizeUrl(t);
                    prefs.setServer(prefs.internalUrl(), url, prefs.homeSsids());
                    build();
                }));
        item(getString(R.string.settings_home_ssids), prefs.homeSsids() == null || prefs.homeSsids().isEmpty()
                ? getString(R.string.settings_home_ssids_summary) : prefs.homeSsids(), v ->
                Dialogs.text(this, getString(R.string.settings_home_ssids), prefs.homeSsids(), false, t -> {
                    prefs.setServer(prefs.internalUrl(), prefs.externalUrl(), t.trim());
                    build();
                }));

        section(R.string.settings_appearance);
        final String[] themes = {Prefs.THEME_AUTO, Prefs.THEME_LIGHT, Prefs.THEME_DARK};
        final String[] themeLabels = {getString(R.string.theme_auto), getString(R.string.theme_light),
                getString(R.string.theme_dark)};
        int cur = 0;
        for (int i = 0; i < themes.length; i++) if (themes[i].equals(prefs.theme())) cur = i;
        final int current = cur;
        item(getString(R.string.settings_theme), themeLabels[cur], v ->
                Dialogs.select(this, getString(R.string.settings_theme), themeLabels, current, i -> {
                    if (i == current) return;
                    prefs.setTheme(themes[i]);
                    Theme.init(app, prefs);
                    // Colors are read when views are built: restart the screens.
                    startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                }));
        toggle(getString(R.string.settings_keep_screen_on), getString(R.string.settings_keep_screen_on_summary),
                prefs.keepScreenOn(), on -> prefs.setBool("keep_screen_on", on));

        section(R.string.settings_companion);
        toggle(getString(R.string.settings_persistent), getString(R.string.settings_persistent_summary),
                prefs.persistentConnection(), on -> {
                    prefs.setBool("persistent_connection", on);
                    HaService.start(this, HaService.ACTION_FOREGROUND);
                });
        if (prefs.webhookId() != null) {
            item(getString(R.string.settings_device_name), getString(R.string.settings_registered,
                    prefs.deviceName() == null ? Build.MODEL : prefs.deviceName()), null);
            item(getString(R.string.settings_update_sensors), null, v -> {
                HaService.start(this, HaService.ACTION_UPDATE_SENSORS);
                app.toast(getString(R.string.saved));
            });
            section(R.string.settings_sensors);
            for (final Sensors.Def d : Sensors.ALL) {
                toggle(d.name, null, prefs.sensorEnabled(d.id, true), on -> {
                    prefs.setSensorEnabled(d.id, on);
                    new Thread(() -> Sensors.registerAll(app), "sensors").start();
                });
            }
        } else {
            item(getString(R.string.settings_register), getString(R.string.settings_not_registered), v ->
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

        section(R.string.settings_account);
        String user = J.str(app.hass.user, "name", "?");
        item(getString(R.string.settings_logged_in_as, user), prefs.internalUrl(), null);
        item(getString(R.string.logout), null, v -> Dialogs.confirm(this, getString(R.string.logout_confirm),
                this::logout));

        section(R.string.settings_about);
        item(getString(R.string.settings_version, BuildConfig.VERSION_NAME,
                app.client.haVersion() == null ? "?" : app.client.haVersion()), null, null);
        item(getString(R.string.settings_clear_cache), null, v -> {
            app.hass.clearCache();
            io.homeassistant.legacy.ui.ImageLoader.trim(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
            app.toast(getString(R.string.cache_cleared));
        });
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
        startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    // ------------------------------------------------------------------ builders

    private void section(int title) {
        TextView t = Ui.title(this, getString(title), 13);
        t.setTextColor(Theme.primary);
        t.setPadding(Theme.dp(16), Theme.dp(16), Theme.dp(16), Theme.dp(4));
        list.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private void item(String title, String summary, View.OnClickListener l) {
        LinearLayout row = Ui.vertical(this);
        row.setPadding(Theme.dp(16), Theme.dp(10), Theme.dp(16), Theme.dp(10));
        row.setMinimumHeight(Theme.dp(48));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.text(this, title, 15, Theme.textPrimary));
        if (summary != null) row.addView(Ui.text(this, summary, 13, Theme.textSecondary));
        if (l != null) {
            row.setBackgroundDrawable(Ui.pressableRect());
            row.setOnClickListener(l);
        }
        list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private interface OnToggle {
        void on(boolean on);
    }

    private void toggle(String title, String summary, boolean value, final OnToggle cb) {
        LinearLayout row = Ui.horizontal(this);
        row.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(8), Theme.dp(8));
        row.setMinimumHeight(Theme.dp(48));
        row.setBackgroundDrawable(Ui.pressableRect());
        LinearLayout texts = Ui.vertical(this);
        texts.addView(Ui.text(this, title, 15, Theme.textPrimary));
        if (summary != null) texts.addView(Ui.text(this, summary, 13, Theme.textSecondary));
        row.addView(texts, Ui.lp(0, Ui.WRAP, 1));
        final android.widget.CheckBox box = new android.widget.CheckBox(this);
        box.setChecked(value);
        box.setOnCheckedChangeListener((b, on) -> cb.on(on));
        row.addView(box, Ui.lp(Ui.WRAP, Ui.WRAP));
        row.setOnClickListener(v -> box.toggle());
        list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
    }
}
