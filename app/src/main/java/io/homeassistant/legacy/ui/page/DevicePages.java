package io.homeassistant.legacy.ui.page;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.EntityStore;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.EntityRowBinder;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.util.J;

/** "Devices & services": integrations, devices, entities, a device, the areas. */
final class DevicePages {
    private DevicePages() {
    }

    /** Config entries ("config_entries/get"), kept for the session. */
    private static JSONArray entries;

    interface EntriesCallback {
        void onEntries(JSONArray entries);
    }

    static void loadEntries(final EntriesCallback cb) {
        if (entries != null) {
            cb.onEntries(entries);
            return;
        }
        App.get().client.send(HaClient.newCommand("config_entries/get"), (ok, r, e) -> {
            if (ok && r instanceof JSONArray) entries = (JSONArray) r;
            cb.onEntries(entries == null ? new JSONArray() : entries);
        });
    }

    static Map<String, String> entryDomains(JSONArray entries) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject o = entries.optJSONObject(i);
            if (o != null) m.put(J.str(o, "entry_id"), J.str(o, "domain"));
        }
        return m;
    }

    static Page.Tab[] tabs(Localize l) {
        return new Page.Tab[]{
                new Page.Tab("/config/integrations/dashboard", "mdi:puzzle", l.t("ui.panel.config.integrations.caption")),
                new Page.Tab("/config/devices/dashboard", "mdi:devices", l.t("ui.panel.config.devices.caption")),
                new Page.Tab("/config/entities", "mdi:shape", l.t("ui.panel.config.entities.caption"))};
    }

    static String deviceName(Hass hass, Registry.Device d) {
        String n = d.displayName();
        if (n != null && !n.isEmpty()) return n;
        return hass.localize.t("ui.panel.config.devices.unnamed_device", "type",
                hass.localize.t("ui.panel.config.devices.data_table.device"));
    }

    static String areaName(Hass hass, String areaId) {
        Registry.Area a = areaId == null ? null : hass.registry.areas.get(areaId);
        return a == null ? null : a.name;
    }

    static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (b.length() > 0) b.append(" · ");
            b.append(p);
        }
        return b.length() == 0 ? null : b.toString();
    }

    static Rows.Item deviceItem(final Page page, final Registry.Device d) {
        Rows.Item i = new Rows.Item();
        i.primary = deviceName(page.hass, d);
        i.secondary = join(d.manufacturer, d.model, areaName(page.hass, d.areaId));
        i.icon = "mdi:devices";
        i.chevron = true;
        i.onClick = () -> page.host.navigate("/config/devices/device/" + d.id);
        return i;
    }

    /** Rows that follow the states of their entities. */
    static final class LiveRows implements EntityStore.Listener {
        private final Map<String, EntityRowBinder> binders = new LinkedHashMap<>();
        private final Hass hass = App.get().hass;
        final CardContext ctx;

        LiveRows(Context c, CardContext.Host host) {
            ctx = new CardContext(c, host, (int) (c.getResources().getDisplayMetrics().widthPixels / Theme.density));
        }

        View add(String entityId, JSONObject cfg) {
            EntityRowBinder b = new EntityRowBinder(ctx, cfg, entityId, true);
            binders.put(entityId, b);
            Entity e = hass.entity(entityId);
            if (e == null) {
                e = new Entity(entityId);
                e.state = Entity.UNAVAILABLE;
            }
            b.bind(e);
            hass.states.listen(entityId, this);
            return b.view();
        }

        @Override
        public void onEntityChanged(Entity e) {
            EntityRowBinder b = binders.get(e.id);
            if (b != null) b.bind(e);
        }

        void destroy() {
            hass.states.unlistenAll(this);
        }
    }

    // ------------------------------------------------------------------ integrations

    static final class Integrations extends Page {
        private Rows rows;

        Integrations(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.dashboard.devices.main");
        }

        @Override
        public Tab[] tabs() {
            return DevicePages.tabs(l);
        }

        @Override
        public String tabPath() {
            return "/config/integrations/dashboard";
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        public boolean onBack() {
            return rows.clearSearch();
        }

        @Override
        protected View build() {
            rows = new Rows(context, l.t("ui.panel.config.integrations.search"));
            rows.setEmptyText(l.t("ui.common.loading"));
            rows.setItems(new ArrayList<>());
            loadEntries(this::fill);
            return rows.view();
        }

        private void fill(JSONArray list) {
            if (destroyed) return;
            Map<String, String> domains = entryDomains(list);
            Map<String, int[]> counts = new LinkedHashMap<>();
            Map<String, Boolean> failed = new HashMap<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                String domain = J.str(o, "domain");
                if (!counts.containsKey(domain)) counts.put(domain, new int[2]);
                String state = J.str(o, "state", "loaded");
                if (state.contains("error") || "setup_retry".equals(state) || "failed_unload".equals(state)) {
                    failed.put(domain, true);
                }
            }
            for (Registry.Device d : hass.registry.devices.values()) {
                if (d.entryType != null && !"service".equals(d.entryType) && d.configEntries.isEmpty()) continue;
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (String entry : d.configEntries) {
                    String domain = domains.get(entry);
                    if (domain != null && counts.containsKey(domain) && seen.add(domain)) counts.get(domain)[0]++;
                }
            }
            for (Registry.EntityEntry e : hass.registry.entities.values()) {
                if (e.platform != null && counts.containsKey(e.platform)) counts.get(e.platform)[1]++;
            }
            List<Rows.Item> items = new ArrayList<>();
            for (final Map.Entry<String, int[]> c : counts.entrySet()) {
                Rows.Item i = new Rows.Item();
                i.primary = hass.domainName(c.getKey());
                String devices = c.getValue()[0] > 0
                        ? l.t("ui.panel.config.integrations.config_entry.devices", "count", c.getValue()[0]) : null;
                String ents = c.getValue()[1] > 0
                        ? l.t("ui.panel.config.integrations.config_entry.entities", "count", c.getValue()[1]) : null;
                i.secondary = join(devices, ents);
                boolean error = failed.containsKey(c.getKey());
                i.icon = error ? "mdi:alert-circle" : "mdi:puzzle";
                i.iconColor = error ? Theme.RED : Theme.primary;
                i.chevron = true;
                i.searchable(c.getKey());
                i.onClick = () -> host.navigate("/config/integrations/integration/" + c.getKey());
                items.add(i);
            }
            ConfigPages.sortByPrimary(items);
            rows.setEmptyText(l.t("ui.panel.config.devices.data_table.no_devices"));
            rows.setItems(items);
        }
    }

    /** One integration: its entries, devices and a link to its entities. */
    static final class Integration extends Page {
        private final String domain;
        private Rows rows;

        Integration(Host host, Context c, String path, String domain) {
            super(host, c, path);
            this.domain = domain;
        }

        @Override
        public String title() {
            return hass.domainName(domain);
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        protected View build() {
            rows = new Rows(context, null);
            rows.setItems(new ArrayList<>());
            loadEntries(this::fill);
            return rows.view();
        }

        private void fill(JSONArray list) {
            if (destroyed) return;
            List<Rows.Item> items = new ArrayList<>();
            java.util.Set<String> ids = new java.util.HashSet<>();
            items.add(Rows.Item.header(l.t("ui.panel.config.integrations.caption")));
            for (int n = 0; n < list.length(); n++) {
                JSONObject o = list.optJSONObject(n);
                if (o == null || !domain.equals(J.str(o, "domain"))) continue;
                ids.add(J.str(o, "entry_id"));
                Rows.Item i = new Rows.Item();
                i.primary = J.str(o, "title", domain);
                String state = J.str(o, "state", "loaded");
                boolean ok = "loaded".equals(state);
                i.icon = ok ? "mdi:check-circle-outline" : "mdi:alert-circle";
                i.iconColor = ok ? Theme.GREEN : Theme.RED;
                i.secondary = J.str(o, "disabled_by") != null ? "disabled" : ok ? null : state;
                items.add(i);
            }
            List<Rows.Item> devices = new ArrayList<>();
            for (Registry.Device d : hass.registry.devices.values()) {
                for (String entry : d.configEntries) {
                    if (ids.contains(entry)) {
                        devices.add(deviceItem(this, d));
                        break;
                    }
                }
            }
            if (!devices.isEmpty()) {
                ConfigPages.sortByPrimary(devices);
                items.add(Rows.Item.header(l.t("ui.panel.config.devices.caption")));
                items.addAll(devices);
            }
            int entities = 0;
            for (Registry.EntityEntry e : hass.registry.entities.values()) if (domain.equals(e.platform)) entities++;
            if (entities > 0) {
                items.add(Rows.Item.header(l.t("ui.panel.config.entities.caption")));
                Rows.Item i = new Rows.Item();
                i.primary = l.t("ui.panel.config.integrations.config_entry.entities", "count", entities);
                i.icon = "mdi:shape";
                i.chevron = true;
                i.onClick = () -> host.navigate("/config/entities?domain=" + domain);
                items.add(i);
            }
            rows.setItems(items);
        }
    }

    // ------------------------------------------------------------------ devices

    static final class Devices extends Page {
        private Rows rows;

        Devices(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            String domain = query("domain");
            return domain != null ? hass.domainName(domain) : l.t("ui.panel.config.dashboard.devices.main");
        }

        @Override
        public Tab[] tabs() {
            return query("domain") == null ? DevicePages.tabs(l) : null;
        }

        @Override
        public String tabPath() {
            return "/config/devices/dashboard";
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        public boolean onBack() {
            return rows.clearSearch();
        }

        @Override
        protected View build() {
            int n = hass.registry.devices.size();
            rows = new Rows(context, l.t("ui.panel.config.devices.picker.search", "number", n));
            rows.setEmptyText(l.t("ui.panel.config.devices.data_table.no_devices"));
            fill();
            return rows.view();
        }

        private void fill() {
            List<Rows.Item> items = new ArrayList<>();
            for (Registry.Device d : hass.registry.devices.values()) {
                if ("service".equals(d.entryType)) continue;
                Rows.Item i = deviceItem(this, d);
                i.searchable(d.manufacturer, d.model);
                items.add(i);
            }
            ConfigPages.sortByPrimary(items);
            rows.setItems(items);
        }

        @Override
        public void onHassChanged(int what) {
            if ((what & Hass.CHANGED_REGISTRIES) != 0 && rows != null) fill();
        }
    }

    // ------------------------------------------------------------------ entities

    static final class Entities extends Page {
        private Rows rows;

        Entities(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            String domain = query("domain");
            return domain != null ? hass.domainName(domain) : l.t("ui.panel.config.dashboard.devices.main");
        }

        @Override
        public Tab[] tabs() {
            return query("domain") == null ? DevicePages.tabs(l) : null;
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        public boolean onBack() {
            return rows.clearSearch();
        }

        @Override
        protected View build() {
            rows = new Rows(context, l.t("ui.panel.config.entities.picker.search", "number",
                    hass.states.all().size()));
            fill();
            return rows.view();
        }

        private void fill() {
            String domain = query("domain");
            List<Rows.Item> items = new ArrayList<>();
            for (Entity e : hass.states.all()) {
                Registry.EntityEntry reg = hass.registry.entity(e.id);
                if (domain != null && (reg == null || !domain.equals(reg.platform))) continue;
                final String id = e.id;
                Rows.Item i = new Rows.Item();
                i.primary = format.entityName(e);
                i.secondary = e.id;
                i.searchable(reg == null ? null : reg.platform, areaName(hass, hass.registry.areaIdOf(e.id)));
                i.binder = (row, item) -> {
                    Entity x = hass.entity(id);
                    if (x == null) return;
                    row.setIcon(app.icons.entityIcon(x), x.isUnavailable() ? Theme.stateUnavailable
                            : Theme.rowIconColor(x));
                    row.setTrailingText(format.state(x));
                };
                i.onClick = () -> host.openMoreInfo(id);
                items.add(i);
            }
            ConfigPages.sortByPrimary(items);
            rows.setItems(items);
        }
    }

    // ------------------------------------------------------------------ device

    static final class Device extends Page {
        private final String deviceId;
        private LiveRows live;

        Device(Host host, Context c, String path, String deviceId) {
            super(host, c, path);
            this.deviceId = deviceId;
        }

        @Override
        public String title() {
            Registry.Device d = hass.registry.devices.get(deviceId);
            return d == null ? l.t("ui.panel.config.devices.caption") : deviceName(hass, d);
        }

        @Override
        protected View build() {
            LinearLayout content = ConfigPages.scrollContent(context);
            final Registry.Device d = hass.registry.devices.get(deviceId);
            if (d == null) {
                content.addView(emptyText(l.t("ui.panel.config.devices.device_not_found")));
                return content;
            }
            live = new LiveRows(context, host);
            // Device information.
            LinearLayout info = ConfigPages.card(context, content);
            info.setPadding(Theme.dp(16), Theme.dp(12), Theme.dp(16), Theme.dp(8));
            info.addView(Ui.title(context, l.t("ui.panel.config.devices.device_info_heading"), 16));
            infoLine(info, l.t("ui.panel.config.devices.data_table.model"), d.model, null);
            infoLine(info, l.t("ui.panel.config.devices.data_table.manufacturer"), d.manufacturer, null);
            infoLine(info, l.t("ui.panel.config.devices.data_table.firmware_version"), d.swVersion, null);
            infoLine(info, l.t("ui.dialogs.quick-bar.commands.navigation.hardware"), d.hwVersion, null);
            if (d.viaDeviceId != null && hass.registry.devices.containsKey(d.viaDeviceId)) {
                infoLine(info, l.t("ui.panel.config.devices.data_table.parent_device"),
                        deviceName(hass, hass.registry.devices.get(d.viaDeviceId)),
                        "/config/devices/device/" + d.viaDeviceId);
            }
            String area = areaName(hass, d.areaId);
            if (area != null) infoLine(info, l.t("ui.components.area-picker.area"), area, "/config/areas/area/" + d.areaId);
            loadEntries(list -> {
                if (destroyed) return;
                Map<String, String> domains = entryDomains(list);
                for (String entry : d.configEntries) {
                    String domain = domains.get(entry);
                    if (domain != null) {
                        infoLine(info, l.t("ui.panel.config.devices.data_table.integration"), hass.domainName(domain),
                                "/config/integrations/integration/" + domain);
                    }
                }
            });
            // Entities by category, like the device page.
            Map<String, List<String>> groups = new LinkedHashMap<>();
            for (String g : new String[]{"control", "sensor", "event", "config", "diagnostic"}) {
                groups.put(g, new ArrayList<>());
            }
            int hidden = 0;
            for (Registry.EntityEntry e : hass.registry.entities.values()) {
                if (!deviceId.equals(e.deviceId)) continue;
                if (hass.entity(e.entityId) == null) {
                    hidden++;
                    continue;
                }
                String domain = Entity.domainOf(e.entityId);
                String g = e.entityCategory != null ? e.entityCategory
                        : "sensor".equals(domain) || "binary_sensor".equals(domain) ? "sensor"
                        : "event".equals(domain) ? "event" : "control";
                List<String> list = groups.get(g);
                if (list != null) list.add(e.entityId);
            }
            boolean any = false;
            for (Map.Entry<String, List<String>> g : groups.entrySet()) {
                if (g.getValue().isEmpty()) continue;
                any = true;
                java.util.Collections.sort(g.getValue(), (a, b) -> format.entityName(hass.entity(a))
                        .compareToIgnoreCase(format.entityName(hass.entity(b))));
                LinearLayout card = ConfigPages.card(context, content);
                TextView t = Ui.title(context, l.t("ui.panel.config.devices.entities." + g.getKey()), 16);
                t.setPadding(Theme.dp(16), Theme.dp(10), Theme.dp(16), Theme.dp(4));
                card.addView(t);
                for (String id : g.getValue()) {
                    View row = live.add(id, J.obj("name", J.obj("type", "entity")));
                    row.setPadding(Theme.dp(8), 0, Theme.dp(16), 0);
                    card.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
                }
            }
            if (!any) content.addView(emptyText(l.t("ui.panel.config.devices.entities.none")));
            if (hidden > 0) {
                TextView t = Ui.text(context, l.t("ui.panel.config.devices.entities.disabled_entities", "count",
                        hidden), 13, Theme.textSecondary);
                t.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(16), 0);
                content.addView(t);
            }
            return content;
        }

        private void infoLine(LinearLayout parent, String k, String v, final String link) {
            if (v == null || v.isEmpty()) return;
            LinearLayout row = Ui.horizontal(context);
            row.setPadding(0, Theme.dp(6), 0, Theme.dp(6));
            row.addView(Ui.text(context, k, 14, Theme.textSecondary), Ui.lp(0, Ui.WRAP, 1));
            TextView value = Ui.text(context, v, 14, link != null ? Theme.primary : Theme.textPrimary);
            value.setGravity(android.view.Gravity.RIGHT);
            row.addView(value, Ui.lp(0, Ui.WRAP, 1));
            if (link != null) {
                row.setBackgroundDrawable(Ui.pressableRect());
                row.setClickable(true);
                row.setOnClickListener(x -> host.navigate(link));
            }
            parent.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
        }

        @Override
        public void destroy() {
            super.destroy();
            if (live != null) live.destroy();
        }
    }

    // ------------------------------------------------------------------ areas

    static final class Areas extends Page {
        private Rows rows;

        Areas(Host host, Context c, String path) {
            super(host, c, path);
        }

        @Override
        public String title() {
            return l.t("ui.panel.config.dashboard.areas.main");
        }

        @Override
        public boolean scrolls() {
            return false;
        }

        @Override
        protected View build() {
            rows = new Rows(context, null);
            fill();
            return rows.view();
        }

        private Rows.Item item(final Registry.Area a) {
            Rows.Item i = new Rows.Item();
            i.primary = a.name;
            i.icon = a.icon != null ? a.icon : "mdi:texture-box";
            i.iconColor = Theme.primary;
            i.picture = a.picture;
            int devices = 0, entities = 0;
            for (Registry.Device d : hass.registry.devices.values()) if (a.id.equals(d.areaId)) devices++;
            for (Registry.EntityEntry e : hass.registry.entities.values()) {
                if (a.id.equals(hass.registry.areaIdOf(e.entityId)) && hass.entity(e.entityId) != null) entities++;
            }
            i.secondary = join(devices > 0 ? l.t("ui.panel.config.integrations.config_entry.devices", "count", devices)
                    : null, entities > 0 ? l.t("ui.panel.config.integrations.config_entry.entities", "count", entities)
                    : null);
            i.chevron = true;
            i.onClick = () -> host.navigate("/config/areas/area/" + a.id);
            return i;
        }

        private void fill() {
            List<Rows.Item> items = new ArrayList<>();
            java.util.Set<String> placed = new java.util.HashSet<>();
            for (Registry.Floor f : hass.registry.floorOrder) {
                List<Rows.Item> floor = new ArrayList<>();
                for (Registry.Area a : hass.registry.areaOrder) {
                    if (f.id.equals(a.floorId)) {
                        floor.add(item(a));
                        placed.add(a.id);
                    }
                }
                if (floor.isEmpty()) continue;
                items.add(Rows.Item.header(f.name));
                items.addAll(floor);
            }
            List<Rows.Item> rest = new ArrayList<>();
            for (Registry.Area a : hass.registry.areaOrder) if (!placed.contains(a.id)) rest.add(item(a));
            if (!rest.isEmpty()) {
                if (!items.isEmpty()) items.add(Rows.Item.header(l.t("ui.panel.config.areas.caption")));
                items.addAll(rest);
            }
            rows.setItems(items);
        }

        @Override
        public void onHassChanged(int what) {
            if ((what & Hass.CHANGED_REGISTRIES) != 0 && rows != null) fill();
        }
    }

    /** One area: its devices, then its entities that have no device. */
    static final class Area extends Page {
        private final String areaId;
        private LiveRows live;

        Area(Host host, Context c, String path, String areaId) {
            super(host, c, path);
            this.areaId = areaId;
        }

        @Override
        public String title() {
            String n = areaName(hass, areaId);
            return n == null ? l.t("ui.panel.config.areas.caption") : n;
        }

        @Override
        protected View build() {
            LinearLayout content = ConfigPages.scrollContent(context);
            live = new LiveRows(context, host);
            List<Rows.Item> devices = new ArrayList<>();
            for (Registry.Device d : hass.registry.devices.values()) {
                if (areaId.equals(d.areaId)) devices.add(deviceItem(this, d));
            }
            ConfigPages.sortByPrimary(devices);
            if (!devices.isEmpty()) {
                LinearLayout card = ConfigPages.card(context, content);
                TextView t = Ui.title(context, l.t("ui.panel.config.devices.caption"), 16);
                t.setPadding(Theme.dp(16), Theme.dp(10), Theme.dp(16), Theme.dp(4));
                card.addView(t);
                for (Rows.Item i : devices) {
                    io.homeassistant.legacy.ui.widget.EntityRowView row =
                            new io.homeassistant.legacy.ui.widget.EntityRowView(context);
                    row.setTag(i);
                    final Rows.Item item = i;
                    row.setListener(new io.homeassistant.legacy.ui.widget.EntityRowView.Listener() {
                        @Override
                        public void onRowClick(io.homeassistant.legacy.ui.widget.EntityRowView r) {
                            item.onClick.run();
                        }

                        @Override
                        public boolean onRowLongClick(io.homeassistant.legacy.ui.widget.EntityRowView r) {
                            return false;
                        }

                        @Override
                        public void onTrailing(io.homeassistant.legacy.ui.widget.EntityRowView r, int index) {
                            item.onClick.run();
                        }

                        @Override
                        public void onSlider(io.homeassistant.legacy.ui.widget.EntityRowView r, double value) {
                        }
                    });
                    Rows.bindRow(row, i, true);
                    row.setPadding(Theme.dp(8), 0, Theme.dp(16), 0);
                    card.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
                }
            }
            List<String> loose = new ArrayList<>();
            for (Registry.EntityEntry e : hass.registry.entities.values()) {
                if (areaId.equals(e.areaId) && (e.deviceId == null || !hass.registry.devices.containsKey(e.deviceId)
                        || !areaId.equals(hass.registry.devices.get(e.deviceId).areaId))
                        && hass.entity(e.entityId) != null) {
                    loose.add(e.entityId);
                }
            }
            if (!loose.isEmpty()) {
                LinearLayout card = ConfigPages.card(context, content);
                TextView t = Ui.title(context, l.t("ui.panel.config.entities.caption"), 16);
                t.setPadding(Theme.dp(16), Theme.dp(10), Theme.dp(16), Theme.dp(4));
                card.addView(t);
                for (String id : loose) {
                    View row = live.add(id, null);
                    row.setPadding(Theme.dp(8), 0, Theme.dp(16), 0);
                    card.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
                }
            }
            if (devices.isEmpty() && loose.isEmpty()) {
                content.addView(emptyText(l.t("ui.panel.config.devices.data_table.no_devices")));
            }
            return content;
        }

        @Override
        public void destroy() {
            super.destroy();
            if (live != null) live.destroy();
        }
    }
}
