package io.homeassistant.legacy.ui.page;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import io.homeassistant.legacy.BuildConfig;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.ui.Markdown;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.util.J;

/**
 * The Home Assistant settings ("/config"): the dashboard and its simple pages. Only the sections this app
 * implements are listed; the others need the web interface.
 */
public final class ConfigPages {
    private ConfigPages() {
    }

    /** Creates the native page for a path, or null when the path is not one. */
    public static Page create(Page.Host host, Context c, String path) {
        String p = path;
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        String[] parts = p.replaceFirst("^/", "").split("/");
        String panel = parts[0];
        String section = parts.length > 1 ? parts[1] : "";
        String sub = parts.length > 2 ? parts[2] : "";
        String arg = parts.length > 3 ? parts[3] : null;
        if ("history".equals(panel)) return new HistoryPage(host, c, path);
        if ("logbook".equals(panel)) return new LogbookPage(host, c, path);
        if (!"config".equals(panel)) return null;
        switch (section) {
            case "":
            case "dashboard":
                return new Dashboard(host, c, path);
            case "integrations":
                if ("integration".equals(sub) && arg != null) return new DevicePages.Integration(host, c, path, arg);
                return new DevicePages.Integrations(host, c, path);
            case "devices":
                if ("device".equals(sub) && arg != null) return new DevicePages.Device(host, c, path, arg);
                return new DevicePages.Devices(host, c, path);
            case "entities":
                return new DevicePages.Entities(host, c, path);
            case "areas":
                if ("area".equals(sub) && arg != null) return new DevicePages.Area(host, c, path, arg);
                return new DevicePages.Areas(host, c, path);
            case "automation":
            case "scene":
            case "script":
                return new AutomationPages(host, c, path, section);
            case "person":
                return new People(host, c, path);
            case "system":
                return new SystemPage(host, c, path);
            case "repairs":
                return new Repairs(host, c, path);
            case "updates":
                return new Updates(host, c, path);
            case "logs":
                return new Logs(host, c, path);
            case "info":
                return new Info(host, c, path);
            default:
                return null;
        }
    }

    // ------------------------------------------------------------------ shared views

    /** A rounded card holding rows. */
    static LinearLayout card(Context c, LinearLayout parent) {
        LinearLayout card = Ui.vertical(c);
        card.setBackgroundDrawable(Ui.cardBackground());
        card.setPadding(0, Theme.dp(4), 0, Theme.dp(4));
        parent.addView(card, Ui.lpMargins(Ui.MATCH, Ui.WRAP, Theme.dp(8), Theme.dp(8), Theme.dp(8), Theme.dp(4)));
        return card;
    }

    static LinearLayout scrollContent(Context c) {
        LinearLayout l = Ui.vertical(c);
        l.setPadding(0, Theme.dp(4), 0, Theme.dp(16));
        return l;
    }

    /** A navigation row (ha-navigation-list): colored round icon, title and description. */
    static View navRow(Context c, String icon, int color, String title, String secondary, String badge,
                       View.OnClickListener onClick) {
        LinearLayout row = Ui.horizontal(c);
        row.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), Theme.dp(8));
        row.setMinimumHeight(Theme.dp(60));
        row.setBackgroundDrawable(Ui.pressableRect());
        TextView i = Ui.icon(c, icon, 22, 0xFFFFFFFF);
        i.setBackgroundDrawable(Ui.round(color, 20));
        row.addView(i, Ui.lp(Theme.dp(40), Theme.dp(40)));
        LinearLayout texts = Ui.vertical(c);
        texts.setPadding(Theme.dp(16), 0, Theme.dp(8), 0);
        texts.addView(Ui.text(c, title, 16, Theme.textPrimary));
        if (secondary != null) texts.addView(Ui.text(c, secondary, 13, Theme.textSecondary));
        row.addView(texts, Ui.lp(0, Ui.WRAP, 1));
        if (badge != null) {
            TextView b = Ui.text(c, badge, 12, 0xFFFFFFFF);
            b.setGravity(Gravity.CENTER);
            b.setMinWidth(Theme.dp(22));
            b.setPadding(Theme.dp(6), Theme.dp(2), Theme.dp(6), Theme.dp(2));
            b.setBackgroundDrawable(Ui.round(Theme.accent, 11));
            row.addView(b);
        }
        row.setClickable(true);
        row.setOnClickListener(onClick);
        return row;
    }

    static int updatesCount(io.homeassistant.legacy.core.Hass hass) {
        int n = 0;
        for (Entity e : hass.states.ofDomain("update")) {
            io.homeassistant.legacy.core.Registry.EntityEntry reg = hass.registry.entity(e.id);
            if ("on".equals(e.state) && (reg == null || !reg.hidden)) n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ dashboard

    /** The settings dashboard (ha-config-dashboard). */
    static final class Dashboard extends Page {
        private LinearLayout content;
        private int repairs = -1;

        Dashboard(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("panel.config");
        }

        @Override
        protected View build() {
            content = scrollContent(context);
            fill();
            if (hass.isAdmin()) {
                hass.client.send(HaClient.newCommand("repairs/list_issues"), (ok, r, e) -> {
                    if (destroyed || !ok || !(r instanceof JSONObject)) return;
                    JSONArray issues = ((JSONObject) r).optJSONArray("issues");
                    int n = 0;
                    if (issues != null) {
                        for (int i = 0; i < issues.length(); i++) {
                            JSONObject o = issues.optJSONObject(i);
                            if (o != null && !o.optBoolean("ignored", false)) n++;
                        }
                    }
                    repairs = n;
                    fill();
                });
            }
            return content;
        }

        private String main(String key) {
            return l.t("ui.panel.config.dashboard." + key + ".main");
        }

        private String secondary(String key) {
            return l.t("ui.panel.config.dashboard." + key + ".secondary");
        }

        private void fill() {
            content.removeAllViews();
            // This app's own settings (dashboard_external_app in the frontend).
            LinearLayout app = card(context, content);
            app.addView(navRow(context, "mdi:cellphone-cog", 0xFF8E24AA, main("companion"), secondary("companion"),
                    null, v -> host.navigate("/config/companion")));
            if (!hass.isAdmin()) return;
            int updates = updatesCount(hass);
            if (repairs > 0 || updates > 0) {
                LinearLayout pending = card(context, content);
                if (repairs > 0) {
                    pending.addView(navRow(context, "mdi:wrench", Theme.ORANGE,
                            l.t("ui.panel.config.repairs.caption"), null, String.valueOf(repairs),
                            v -> host.navigate("/config/repairs")));
                }
                if (updates > 0) {
                    pending.addView(navRow(context, "mdi:package-up", Theme.primary,
                            l.t("ui.panel.config.updates.caption"), null, String.valueOf(updates),
                            v -> host.navigate("/config/updates")));
                }
            }
            LinearLayout main = card(context, content);
            main.addView(navRow(context, "mdi:devices", 0xFF0D47A1, main("devices"), secondary("devices"), null,
                    v -> host.navigate("/config/integrations/dashboard")));
            main.addView(navRow(context, "mdi:robot", 0xFF518C43, main("automations"), secondary("automations"),
                    null, v -> host.navigate("/config/automation/dashboard")));
            main.addView(navRow(context, "mdi:sofa", 0xFFE48629, main("areas"), secondary("areas"), null,
                    v -> host.navigate("/config/areas/dashboard")));
            main.addView(navRow(context, "mdi:account", 0xFF5A87FA, main("people"), secondary("people"), null,
                    v -> host.navigate("/config/person")));
            main.addView(navRow(context, "mdi:cog", 0xFF301ABE, main("system"), secondary("system"), null,
                    v -> host.navigate("/config/system")));
            main.addView(navRow(context, "mdi:information-outline", 0xFF4A5963, main("about"), secondary("about"),
                    null, v -> host.navigate("/config/info")));
        }

        @Override
        public void onHassChanged(int what) {
            if (content != null) fill();
        }
    }

    // ------------------------------------------------------------------ system

    static final class SystemPage extends Page {
        SystemPage(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.dashboard.system.main");
        }

        @Override
        public void addActions(LinearLayout bar) {
            if (hass.isAdmin()) actionButton(bar, "mdi:power", v -> showRestart(context, host));
        }

        @Override
        protected View build() {
            LinearLayout content = scrollContent(context);
            LinearLayout card = card(context, content);
            card.addView(navRow(context, "mdi:package-variant", 0xFF3B808E, l.t("ui.panel.config.updates.caption"),
                    null, updatesCount(hass) > 0 ? String.valueOf(updatesCount(hass)) : null,
                    v -> host.navigate("/config/updates")));
            card.addView(navRow(context, "mdi:medical-bag", 0xFF5B8F2F, l.t("ui.panel.config.repairs.caption"),
                    null, null, v -> host.navigate("/config/repairs")));
            card.addView(navRow(context, "mdi:math-log", 0xFFC65326, l.t("ui.panel.config.logs.caption"),
                    null, null, v -> host.navigate("/config/logs")));
            LinearLayout restart = card(context, content);
            restart.addView(navRow(context, "mdi:power", Theme.RED, l.t("ui.dialogs.restart.heading"), null, null,
                    v -> showRestart(context, host)));
            return content;
        }
    }

    /** The restart dialog: quick reload or full restart (after a confirmation). */
    static void showRestart(final Context c, Page.Host host) {
        final io.homeassistant.legacy.core.Localize l = io.homeassistant.legacy.App.get().hass.localize;
        final HaClient client = io.homeassistant.legacy.App.get().client;
        LinearLayout list = Ui.vertical(c);
        list.setPadding(0, Theme.dp(8), 0, Theme.dp(8));
        final AlertDialog[] dialog = new AlertDialog[1];
        list.addView(navRow(c, "mdi:auto-fix", Theme.AMBER, l.t("ui.dialogs.restart.reload.title"),
                l.t("ui.dialogs.restart.reload.description"), null, v -> {
                    dialog[0].dismiss();
                    client.callService("homeassistant", "reload_all", null, null, null);
                }));
        list.addView(navRow(c, "mdi:refresh", Theme.RED, l.t("ui.dialogs.restart.restart.title"),
                l.t("ui.dialogs.restart.restart.description"), null, v -> {
                    dialog[0].dismiss();
                    new AlertDialog.Builder(c, AlertDialog.THEME_HOLO_DARK)
                            .setTitle(l.t("ui.dialogs.restart.restart.confirm_title"))
                            .setMessage(l.t("ui.dialogs.restart.restart.confirm_description"))
                            .setNegativeButton(l.t("ui.common.cancel"), null)
                            .setPositiveButton(l.t("ui.dialogs.restart.restart.confirm_action"),
                                    (d, w) -> client.callService("homeassistant", "restart", null, null, null))
                            .show();
                }));
        dialog[0] = new AlertDialog.Builder(c, Theme.dark ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT)
                .setTitle(l.t("ui.dialogs.restart.heading"))
                .setView(list)
                .setNegativeButton(l.t("ui.common.cancel"), null)
                .show();
    }

    // ------------------------------------------------------------------ about

    static final class Info extends Page {
        Info(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.info.caption");
        }

        @Override
        protected View build() {
            LinearLayout content = scrollContent(context);
            content.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView logo = new ImageView(context);
            logo.setImageResource(R.drawable.ha_logo);
            logo.setContentDescription(l.t("ui.panel.config.info.home_assistant_logo"));
            content.addView(logo, Ui.lpMargins(Theme.dp(96), Theme.dp(96), 0, Theme.dp(24), 0, Theme.dp(12)));
            TextView name = Ui.title(context, "Home Assistant", 22);
            name.setGravity(Gravity.CENTER);
            content.addView(name, Ui.lp(Ui.MATCH, Ui.WRAP));
            LinearLayout card = card(context, content);
            card.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(16), Theme.dp(8));
            infoLine(card, "Core", J.str(hass.config, "version", "?"));
            infoLine(card, context.getString(R.string.app_name), BuildConfig.VERSION_NAME);
            String installation = J.str(hass.config, "installation_type");
            if (installation != null) infoLine(card, l.t("ui.panel.config.info.installation_method"), installation);
            infoLine(card, "URL", hass.client.baseUrl());
            return content;
        }

        private void infoLine(LinearLayout parent, String k, String v) {
            LinearLayout row = Ui.horizontal(context);
            row.setPadding(0, Theme.dp(8), 0, Theme.dp(8));
            row.addView(Ui.text(context, k, 14, Theme.textPrimary), Ui.lp(0, Ui.WRAP, 1));
            TextView value = Ui.text(context, v, 14, Theme.textSecondary);
            value.setGravity(Gravity.RIGHT);
            row.addView(value, Ui.lp(0, Ui.WRAP, 1));
            parent.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
    }

    // ------------------------------------------------------------------ people

    static final class People extends Page {
        private Rows rows;

        People(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.person.caption");
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        protected View build() {
            rows = new Rows(context, null);
            List<Rows.Item> items = new ArrayList<>();
            for (final Entity e : hass.states.ofDomain("person")) {
                Rows.Item i = new Rows.Item();
                i.primary = format.entityName(e);
                i.icon = "mdi:account";
                i.picture = e.attr("entity_picture");
                i.binder = (row, item) -> {
                    Entity x = hass.entity(e.id);
                    if (x != null) row.setSecondary(format.state(x));
                };
                i.onClick = () -> host.openMoreInfo(e.id);
                items.add(i);
            }
            sortByPrimary(items);
            rows.setEmptyText(l.t("ui.panel.config.person.caption"));
            rows.setItems(items);
            return rows.view();
        }
    }

    static void sortByPrimary(List<Rows.Item> items) {
        final java.text.Collator collator = java.text.Collator.getInstance();
        Collections.sort(items, (a, b) -> collator.compare(a.primary, b.primary));
    }

    // ------------------------------------------------------------------ updates

    static final class Updates extends Page {
        private Rows rows;

        Updates(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.updates.caption");
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        protected View build() {
            rows = new Rows(context, null);
            rows.setEmptyText(l.t("ui.panel.config.logs.no_issues"));
            fill();
            return rows.view();
        }

        private void fill() {
            List<Rows.Item> items = new ArrayList<>();
            for (final Entity e : hass.states.ofDomain("update")) {
                if (!"on".equals(e.state)) continue;
                Rows.Item i = new Rows.Item();
                i.primary = e.attr("title") != null ? e.attr("title") : format.entityName(e);
                i.secondary = e.attr("installed_version") + " → " + e.attr("latest_version");
                i.icon = app.icons.entityIcon(e);
                i.iconColor = Theme.ORANGE;
                i.picture = e.attr("entity_picture");
                i.onClick = () -> host.openMoreInfo(e.id);
                if (e.supports(1)) {
                    i.binder = (row, item) -> {
                        Entity x = hass.entity(e.id);
                        boolean busy = x != null && x.attributes.optBoolean("in_progress", false);
                        if (busy) row.setTrailingText("…");
                        else row.setTrailingButton(context.getString(R.string.install));
                    };
                    i.onTrailing = () -> hass.client.callService("update", "install", e.id, null);
                }
                items.add(i);
            }
            sortByPrimary(items);
            rows.setItems(items);
        }
    }

    // ------------------------------------------------------------------ repairs

    static final class Repairs extends Page {
        private Rows rows;
        private JSONObject issuesTranslations = new JSONObject();

        Repairs(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.repairs.caption");
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        protected View build() {
            rows = new Rows(context, null);
            rows.setEmptyText(l.t("ui.common.loading"));
            rows.setItems(new ArrayList<>());
            hass.client.send(HaClient.newCommand("frontend/get_translations").putSafe("language", hass.language())
                    .putSafe("category", "issues"), (ok, r, e) -> {
                if (ok && r instanceof JSONObject) {
                    JSONObject res = ((JSONObject) r).optJSONObject("resources");
                    if (res != null) issuesTranslations = res;
                }
                hass.client.send(HaClient.newCommand("repairs/list_issues"), (ok2, r2, e2) -> {
                    if (destroyed) return;
                    rows.setEmptyText(l.t("ui.panel.config.logs.no_issues"));
                    if (ok2 && r2 instanceof JSONObject) fill(((JSONObject) r2).optJSONArray("issues"));
                });
            });
            return rows.view();
        }

        private String tr(JSONObject issue, String part) {
            String key = "component." + J.str(issue, "domain") + ".issues." + J.str(issue, "translation_key") + "."
                    + part;
            String s = J.str(issuesTranslations, key);
            if (s == null) return null;
            JSONObject ph = issue.optJSONObject("translation_placeholders");
            if (ph != null) {
                Iterator<String> it = ph.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    s = s.replace("{" + k + "}", ph.optString(k));
                }
            }
            return s;
        }

        private void fill(JSONArray issues) {
            List<Rows.Item> items = new ArrayList<>();
            if (issues != null) {
                for (int n = 0; n < issues.length(); n++) {
                    final JSONObject o = issues.optJSONObject(n);
                    if (o == null || o.optBoolean("ignored", false)) continue;
                    Rows.Item i = new Rows.Item();
                    String t = tr(o, "title");
                    i.primary = t != null ? t : J.str(o, "issue_id", "?");
                    i.secondary = hass.domainName(J.str(o, "domain", "homeassistant"));
                    String severity = J.str(o, "severity", "warning");
                    i.icon = "error".equals(severity) || "critical".equals(severity) ? "mdi:alert-circle" : "mdi:alert";
                    i.iconColor = "error".equals(severity) || "critical".equals(severity) ? Theme.RED : Theme.ORANGE;
                    final String title = i.primary;
                    i.onClick = () -> {
                        String d = tr(o, "description");
                        if (d == null) {
                            String s = J.str(issuesTranslations, "component." + J.str(o, "domain") + ".issues."
                                    + J.str(o, "translation_key") + ".fix_flow.step.confirm.description");
                            d = s != null ? s : "";
                        }
                        TextView msg = Ui.text(context, Markdown.toSpanned(d), 14, Theme.textPrimary);
                        msg.setPadding(Theme.dp(16), Theme.dp(12), Theme.dp(16), Theme.dp(12));
                        android.widget.ScrollView sv = new android.widget.ScrollView(context);
                        sv.addView(msg);
                        new AlertDialog.Builder(context, Theme.dark ? AlertDialog.THEME_HOLO_DARK
                                : AlertDialog.THEME_HOLO_LIGHT).setTitle(title).setView(sv)
                                .setPositiveButton(l.t("ui.common.close"), null).show();
                    };
                    items.add(i);
                }
            }
            rows.setItems(items);
        }
    }

    // ------------------------------------------------------------------ logs

    static final class Logs extends Page {
        private Rows rows;

        Logs(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.logs.caption");
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        public boolean onBack() {
            return rows != null && rows.clearSearch();
        }

        @Override
        public void addActions(LinearLayout bar) {
            actionButton(bar, "mdi:refresh", v -> load());
        }

        @Override
        protected View build() {
            rows = new Rows(context, l.t("ui.panel.config.logs.search"));
            rows.setEmptyText(l.t("ui.common.loading"));
            rows.setItems(new ArrayList<>());
            load();
            return rows.view();
        }

        private void load() {
            hass.client.send(HaClient.newCommand("system_log/list"), (ok, r, e) -> {
                if (destroyed) return;
                rows.setEmptyText(l.t("ui.panel.config.logs.no_errors"));
                if (ok && r instanceof JSONArray) fill((JSONArray) r);
            });
        }

        private void fill(JSONArray arr) {
            List<Rows.Item> items = new ArrayList<>();
            for (int n = arr.length() - 1; n >= 0; n--) {
                final JSONObject o = arr.optJSONObject(n);
                if (o == null) continue;
                JSONArray messages = o.optJSONArray("message");
                String first = messages != null && messages.length() > 0 ? messages.optString(0) : "";
                String level = J.str(o, "level", "ERROR");
                Rows.Item i = new Rows.Item();
                i.primary = first.split("\n")[0];
                long t = (long) (o.optDouble("timestamp", 0) * 1000);
                int count = o.optInt("count", 1);
                String name = J.str(o, "name", "");
                i.secondary = format.dateTime(t) + " · " + name + (count > 1 ? " (" + count + ")" : "");
                boolean error = "ERROR".equals(level) || "CRITICAL".equals(level);
                i.icon = error ? "mdi:alert-circle" : "WARNING".equals(level) ? "mdi:alert" : "mdi:information";
                i.iconColor = error ? Theme.RED : "WARNING".equals(level) ? Theme.ORANGE : Theme.stateIcon;
                i.searchable(name, level);
                i.onClick = () -> showEntry(o);
                items.add(i);
            }
            rows.setItems(items);
        }

        private void showEntry(JSONObject o) {
            StringBuilder b = new StringBuilder();
            JSONArray messages = o.optJSONArray("message");
            if (messages != null) {
                for (int i = 0; i < messages.length(); i++) b.append(messages.optString(i)).append("\n\n");
            }
            JSONArray source = o.optJSONArray("source");
            if (source != null) b.append(source.optString(0)).append(':').append(source.optString(1)).append("\n");
            String exception = J.str(o, "exception");
            if (exception != null && !exception.isEmpty()) b.append("\n").append(exception);
            TextView msg = Ui.text(context, b.toString().trim(), 12, Theme.textPrimary);
            msg.setTypeface(android.graphics.Typeface.MONOSPACE);
            msg.setTextIsSelectable(true);
            msg.setPadding(Theme.dp(16), Theme.dp(12), Theme.dp(16), Theme.dp(12));
            android.widget.ScrollView sv = new android.widget.ScrollView(context);
            sv.addView(msg);
            String level = J.str(o, "level", "");
            new AlertDialog.Builder(context, Theme.dark ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT)
                    .setTitle(l.t("ui.panel.config.logs.level." + level.toLowerCase(java.util.Locale.ROOT)) + " · "
                            + J.str(o, "name", ""))
                    .setView(sv).setPositiveButton(l.t("ui.common.close"), null).show();
        }
    }
}
