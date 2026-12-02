package io.homeassistant.legacy.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.homeassistant.legacy.net.Http;
import io.homeassistant.legacy.util.J;

/**
 * Everything the UI needs from the server, like the frontend's "hass" object: states, config, user,
 * registries, translations and icons. Slow-changing data is cached on disk so that the dashboard can be drawn
 * immediately at startup, before the connection is even established.
 */
public final class Hass {
    private static final String TAG = "Hass";

    public static final int CHANGED_CONFIG = 1, CHANGED_REGISTRIES = 2, CHANGED_TRANSLATIONS = 4,
            CHANGED_ICONS = 8, CHANGED_DASHBOARDS = 16, CHANGED_USER = 32, CHANGED_NOTIFICATIONS = 64,
            CHANGED_PANELS = 128, CHANGED_HOME = 256, CHANGED_ENERGY = 512;

    public interface Listener {
        void onHassChanged(int what);
    }

    public final HaClient client;
    public final EntityStore states = new EntityStore();
    public final Registry registry = new Registry();
    public JSONObject config = new JSONObject();
    public JSONObject user = new JSONObject();
    /** Flat translation resources, e.g. "component.light.entity_component._.state.on". */
    public JSONObject translations = new JSONObject();
    /** Icon resources: {"entity_component": {...}, "entity": {...}}. */
    public JSONObject icons = new JSONObject();
    public JSONArray dashboards = new JSONArray();
    public JSONObject panels = new JSONObject();
    public final Map<String, JSONObject> notifications = new LinkedHashMap<>();
    /** Frontend strings (bundled). */
    public final Localize localize;
    /** Home panel settings ("home" system data: favorite_entities, shortcuts...). */
    public JSONObject homeData = new JSONObject();
    /** Security panel settings ("security" system data: alert_entities...). */
    public JSONObject securityData = new JSONObject();
    /** Entities suggested by the usage_prediction integration. */
    public JSONArray commonControls = new JSONArray();
    /** Sidebar order and hidden panels ("sidebar" user data). */
    public JSONObject sidebarData = new JSONObject();
    /** Energy preferences (null when not configured). */
    public JSONObject energyPrefs;
    /** Today's energy consumption in kWh (NaN when unknown). */
    public double energyToday = Double.NaN;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final List<Listener> listeners = new ArrayList<>();
    private final String language;
    private boolean cacheLoaded;
    private boolean started;
    private HaClient.Subscription registryEvents;

    public Hass(Context context, HaClient client) {
        this.context = context.getApplicationContext();
        this.client = client;
        String lang = Locale.getDefault().getLanguage();
        String country = Locale.getDefault().getCountry();
        // Home Assistant uses a few region-specific languages.
        if ("pt".equals(lang) && "BR".equals(country)) lang = "pt-BR";
        else if ("zh".equals(lang)) lang = "TW".equals(country) || "HK".equals(country) ? "zh-Hant" : "zh-Hans";
        language = lang;
        localize = new Localize(this.context, lang);
    }

    public String language() {
        return language;
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyChanged(int what) {
        for (Listener l : new ArrayList<>(listeners)) l.onHassChanged(what);
    }

    // ------------------------------------------------------------------ startup

    /** Starts the subscriptions (once). They are kept and replayed by the client on every reconnection. */
    public void start() {
        if (started) return;
        started = true;
        // The first event after each (re)subscription is a full snapshot: entities missing from it are gone.
        final boolean[] expectSnapshot = {true};
        client.subscribe(HaClient.newCommand("subscribe_entities"), ev -> {
            if (expectSnapshot[0]) {
                expectSnapshot[0] = false;
                states.beginSnapshot(ev);
            }
            states.apply(ev);
        }, (ok, r, e) -> expectSnapshot[0] = true);
        client.subscribe(HaClient.newCommand("persistent_notification/subscribe"), this::onNotifications, null);
        client.addStateListener(s -> {
            if (s == HaClient.State.CONNECTED) onConnected();
        });
        if (client.isConnected()) onConnected();
    }

    /** Loads the disk cache in the background; {@code done} runs on the main thread. */
    public void loadCache(Runnable done) {
        if (cacheLoaded) {
            if (done != null) done.run();
            return;
        }
        disk.execute(() -> {
            final JSONObject cfg = J.parse(readCache("config"));
            final JSONObject usr = J.parse(readCache("user"));
            final JSONArray areas = J.parseArray(readCache("areas"));
            final JSONArray floors = J.parseArray(readCache("floors"));
            final JSONArray devices = J.parseArray(readCache("devices"));
            final JSONObject ents = J.parse(readCache("entities"));
            final JSONObject tr = J.parse(readCache("translations_" + language));
            final JSONObject ic = J.parse(readCache("icons"));
            final JSONArray dash = J.parseArray(readCache("dashboards"));
            final JSONObject pan = J.parse(readCache("panels"));
            final JSONObject home = J.parse(readCache("home"));
            final JSONObject sec = J.parse(readCache("security"));
            final JSONArray cc = J.parseArray(readCache("common_controls"));
            final JSONObject side = J.parse(readCache("sidebar"));
            final JSONObject energy = J.parse(readCache("energy_prefs"));
            final Registry tmp = new Registry();
            tmp.setAreas(areas);
            tmp.setFloors(floors);
            tmp.setDevices(devices);
            tmp.setEntities(ents);
            main.post(() -> {
                if (!cacheLoaded) {
                    cacheLoaded = true;
                    if (cfg != null && config.length() == 0) config = cfg;
                    if (usr != null && user.length() == 0) user = usr;
                    if (registry.entities.isEmpty()) {
                        registry.areas.putAll(tmp.areas);
                        registry.areaOrder.addAll(tmp.areaOrder);
                        registry.floors.putAll(tmp.floors);
                        registry.floorOrder.addAll(tmp.floorOrder);
                        registry.devices.putAll(tmp.devices);
                        registry.entities.putAll(tmp.entities);
                    }
                    if (tr != null && translations.length() == 0) translations = tr;
                    if (ic != null && icons.length() == 0) icons = ic;
                    if (dash != null && dashboards.length() == 0) dashboards = dash;
                    if (pan != null && panels.length() == 0) panels = pan;
                    if (home != null && homeData.length() == 0) homeData = home;
                    if (sec != null && securityData.length() == 0) securityData = sec;
                    if (cc != null && commonControls.length() == 0) commonControls = cc;
                    if (side != null && sidebarData.length() == 0) sidebarData = side;
                    if (energy != null && energyPrefs == null) energyPrefs = energy;
                }
                if (done != null) done.run();
            });
        });
    }

    private void onConnected() {
        client.send(HaClient.newCommand("get_config"), (ok, r, e) -> {
            if (ok && r instanceof JSONObject) {
                config = (JSONObject) r;
                writeCache("config", config.toString());
                notifyChanged(CHANGED_CONFIG);
            }
        });
        client.send(HaClient.newCommand("auth/current_user"), (ok, r, e) -> {
            if (ok && r instanceof JSONObject) {
                user = (JSONObject) r;
                writeCache("user", user.toString());
                notifyChanged(CHANGED_USER);
            }
        });
        loadRegistries();
        loadTranslations();
        loadIcons();
        loadDashboards();
        client.send(HaClient.newCommand("get_panels"), (ok, r, e) -> {
            if (ok && r instanceof JSONObject) {
                panels = (JSONObject) r;
                writeCache("panels", panels.toString());
                notifyChanged(CHANGED_PANELS);
            }
        });
        loadHomeData();
        if (registryEvents == null) {
            // Refresh registries when they change (debounced).
            for (String type : new String[]{"entity_registry_updated", "device_registry_updated",
                    "area_registry_updated", "floor_registry_updated"}) {
                registryEvents = client.subscribe(HaClient.newCommand("subscribe_events").putSafe("event_type", type),
                        ev -> {
                            main.removeCallbacks(reloadRegistries);
                            main.postDelayed(reloadRegistries, 2000);
                        });
            }
        }
    }

    private final Runnable reloadRegistries = this::loadRegistries;

    /** Home panel data: settings, suggested entities, sidebar settings and energy. */
    public void loadHomeData() {
        client.send(HaClient.newCommand("frontend/get_system_data").putSafe("key", "home"), (ok, r, e) -> {
            if (!ok || !(r instanceof JSONObject)) return;
            JSONObject v = ((JSONObject) r).optJSONObject("value");
            homeData = v == null ? new JSONObject() : v;
            writeCache("home", homeData.toString());
            notifyChanged(CHANGED_HOME);
        });
        client.send(HaClient.newCommand("frontend/get_system_data").putSafe("key", "security"), (ok, r, e) -> {
            if (!ok || !(r instanceof JSONObject)) return;
            JSONObject v = ((JSONObject) r).optJSONObject("value");
            securityData = v == null ? new JSONObject() : v;
            writeCache("security", securityData.toString());
            notifyChanged(CHANGED_HOME);
        });
        client.send(HaClient.newCommand("frontend/get_user_data").putSafe("key", "sidebar"), (ok, r, e) -> {
            if (!ok || !(r instanceof JSONObject)) return;
            JSONObject v = ((JSONObject) r).optJSONObject("value");
            sidebarData = v == null ? new JSONObject() : v;
            writeCache("sidebar", sidebarData.toString());
            notifyChanged(CHANGED_PANELS);
        });
        loadCommonControls();
        if (hasComponent("energy")) {
            client.send(HaClient.newCommand("energy/get_prefs"), (ok, r, e) -> {
                energyPrefs = ok && r instanceof JSONObject ? (JSONObject) r : null;
                writeCache("energy_prefs", energyPrefs == null ? "null" : energyPrefs.toString());
                notifyChanged(CHANGED_HOME);
                loadEnergyToday();
            });
        }
    }

    public void loadCommonControls() {
        if (!hasComponent("usage_prediction")) return;
        client.send(HaClient.newCommand("usage_prediction/common_control"), (ok, r, e) -> {
            if (!ok || !(r instanceof JSONObject)) return;
            JSONArray list = ((JSONObject) r).optJSONArray("entities");
            if (list == null) list = new JSONArray();
            if (list.toString().equals(commonControls.toString())) return;
            commonControls = list;
            writeCache("common_controls", list.toString());
            notifyChanged(CHANGED_HOME);
        });
    }

    /** Whether a grid consumption source is configured (the frontend's condition for the energy summary). */
    public boolean hasGridEnergy() {
        JSONArray sources = energyPrefs == null ? null : energyPrefs.optJSONArray("energy_sources");
        if (sources == null) return false;
        for (int i = 0; i < sources.length(); i++) {
            JSONObject s = sources.optJSONObject(i);
            if (s == null || !"grid".equals(J.str(s, "type"))) continue;
            if (J.str(s, "stat_energy_from") != null) return true;
            JSONArray from = s.optJSONArray("flow_from");
            if (from != null && from.length() > 0) return true;
        }
        return false;
    }

    /**
     * Today's home consumption: grid import - grid export + solar production + battery discharge - battery
     * charge, from the long term statistics.
     */
    public void loadEnergyToday() {
        JSONArray sources = energyPrefs == null ? null : energyPrefs.optJSONArray("energy_sources");
        if (sources == null) return;
        final List<String> plus = new ArrayList<>(), minus = new ArrayList<>();
        for (int i = 0; i < sources.length(); i++) {
            JSONObject s = sources.optJSONObject(i);
            if (s == null) continue;
            String type = J.str(s, "type", "");
            if ("grid".equals(type)) {
                addStat(plus, J.str(s, "stat_energy_from"));
                addStat(minus, J.str(s, "stat_energy_to"));
                JSONArray from = s.optJSONArray("flow_from"), to = s.optJSONArray("flow_to");
                for (int j = 0; from != null && j < from.length(); j++)
                    addStat(plus, J.str(from.optJSONObject(j), "stat_energy_from"));
                for (int j = 0; to != null && j < to.length(); j++)
                    addStat(minus, J.str(to.optJSONObject(j), "stat_energy_to"));
            } else if ("solar".equals(type)) {
                addStat(plus, J.str(s, "stat_energy_from"));
            } else if ("battery".equals(type)) {
                addStat(plus, J.str(s, "stat_energy_from"));
                addStat(minus, J.str(s, "stat_energy_to"));
            }
        }
        if (plus.isEmpty()) return;
        final int total = plus.size() + minus.size();
        final double[] sum = {0};
        final int[] remaining = {total};
        final boolean[] failed = {false};
        for (int i = 0; i < total; i++) {
            final boolean positive = i < plus.size();
            String id = positive ? plus.get(i) : minus.get(i - plus.size());
            client.send(HaClient.newCommand("recorder/statistic_during_period").putSafe("statistic_id", id)
                    .putSafe("calendar", J.obj("period", "day")).putSafe("types", J.arr("change"))
                    .putSafe("units", J.obj("energy", "kWh")), (ok, r, e) -> {
                if (ok && r instanceof JSONObject) {
                    double v = ((JSONObject) r).optDouble("change", 0);
                    if (!Double.isNaN(v)) sum[0] += positive ? v : -v;
                } else {
                    failed[0] = true;
                }
                if (--remaining[0] == 0) {
                    energyToday = failed[0] && sum[0] == 0 ? Double.NaN : Math.max(0, sum[0]);
                    notifyChanged(CHANGED_ENERGY);
                }
            });
        }
    }

    private static void addStat(List<String> list, String id) {
        if (id != null && !list.contains(id)) list.add(id);
    }

    public void loadRegistries() {
        final int[] remaining = {4};
        HaClient.Callback done = (ok, r, e) -> {
            if (--remaining[0] == 0) notifyChanged(CHANGED_REGISTRIES);
        };
        client.send(HaClient.newCommand("config/area_registry/list"), (ok, r, e) -> {
            if (ok && r instanceof JSONArray) {
                registry.setAreas((JSONArray) r);
                writeCache("areas", r.toString());
            }
            done.onResult(ok, r, e);
        });
        client.send(HaClient.newCommand("config/floor_registry/list"), (ok, r, e) -> {
            if (ok && r instanceof JSONArray) {
                registry.setFloors((JSONArray) r);
                writeCache("floors", r.toString());
            }
            done.onResult(ok, r, e);
        });
        client.send(HaClient.newCommand("config/device_registry/list"), (ok, r, e) -> {
            if (ok && r instanceof JSONArray) {
                // Keep only what the app uses: the full device registry is big.
                JSONArray slim = new JSONArray();
                JSONArray arr = (JSONArray) r;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject d = arr.optJSONObject(i);
                    if (d == null) continue;
                    slim.put(J.obj("id", d.opt("id"), "name", d.opt("name"), "name_by_user", d.opt("name_by_user"),
                            "area_id", d.opt("area_id"), "manufacturer", d.opt("manufacturer"),
                            "model", d.opt("model"), "entry_type", d.opt("entry_type"),
                            "sw_version", d.opt("sw_version"), "hw_version", d.opt("hw_version"),
                            "via_device_id", d.opt("via_device_id"), "disabled_by", d.opt("disabled_by"),
                            "primary_config_entry", d.opt("primary_config_entry"),
                            "config_entries", d.opt("config_entries")));
                }
                registry.setDevices(slim);
                writeCache("devices", slim.toString());
            }
            done.onResult(ok, r, e);
        });
        client.send(HaClient.newCommand("config/entity_registry/list_for_display"), (ok, r, e) -> {
            if (ok && r instanceof JSONObject) {
                registry.setEntities((JSONObject) r);
                writeCache("entities", r.toString());
            }
            done.onResult(ok, r, e);
        });
    }

    private void loadTranslations() {
        final JSONObject merged = new JSONObject();
        final String[] categories = {"entity_component", "entity", "title", "state"};
        final int[] remaining = {categories.length};
        for (String category : categories) {
            client.send(HaClient.newCommand("frontend/get_translations").putSafe("language", language)
                    .putSafe("category", category), (ok, r, e) -> {
                if (ok && r instanceof JSONObject) {
                    JSONObject res = ((JSONObject) r).optJSONObject("resources");
                    if (res != null) {
                        Iterator<String> it = res.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            J.put(merged, k, res.opt(k));
                        }
                    }
                }
                if (--remaining[0] == 0 && merged.length() > 0) {
                    translations = merged;
                    writeCache("translations_" + language, merged.toString());
                    notifyChanged(CHANGED_TRANSLATIONS);
                }
            });
        }
    }

    private void loadIcons() {
        final JSONObject merged = new JSONObject();
        final int[] remaining = {2};
        for (String category : new String[]{"entity_component", "entity"}) {
            client.send(HaClient.newCommand("frontend/get_icons").putSafe("category", category), (ok, r, e) -> {
                if (ok && r instanceof JSONObject) {
                    JSONObject res = ((JSONObject) r).optJSONObject("resources");
                    if (res != null) J.put(merged, category, res);
                }
                if (--remaining[0] == 0 && merged.length() > 0) {
                    icons = merged;
                    writeCache("icons", merged.toString());
                    notifyChanged(CHANGED_ICONS);
                }
            });
        }
    }

    public void loadDashboards() {
        client.send(HaClient.newCommand("lovelace/dashboards/list"), (ok, r, e) -> {
            if (ok && r instanceof JSONArray) {
                dashboards = (JSONArray) r;
                writeCache("dashboards", r.toString());
                notifyChanged(CHANGED_DASHBOARDS);
            }
        });
    }

    private void onNotifications(JSONObject event) {
        String type = event.optString("type");
        JSONObject list = event.optJSONObject("notifications");
        if ("current".equals(type)) notifications.clear();
        if (list != null) {
            Iterator<String> it = list.keys();
            while (it.hasNext()) {
                String id = it.next();
                if ("removed".equals(type)) notifications.remove(id);
                else notifications.put(id, list.optJSONObject(id));
            }
        }
        notifyChanged(CHANGED_NOTIFICATIONS);
    }

    // ------------------------------------------------------------------ accessors

    public Entity entity(String id) {
        return states.get(id);
    }

    public String userId() {
        return J.str(user, "id");
    }

    public boolean isAdmin() {
        return user.optBoolean("is_admin", false);
    }

    public String tr(String key) {
        return J.str(translations, key);
    }

    public boolean hasComponent(String component) {
        JSONArray c = config.optJSONArray("components");
        if (c == null) return false;
        for (int i = 0; i < c.length(); i++) if (component.equals(c.optString(i))) return true;
        return false;
    }

    /** Absolute URL for a path returned by the server (entity_picture, media...). */
    public String url(String pathOrUrl) {
        if (pathOrUrl == null) return null;
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) return pathOrUrl;
        return client.baseUrl() + (pathOrUrl.startsWith("/") ? "" : "/") + pathOrUrl;
    }

    /** Translated domain name ("Light" -> "Lumière"). */
    public String domainName(String domain) {
        String t = tr("component." + domain + ".title");
        if (t != null) return t;
        return Character.toUpperCase(domain.charAt(0)) + domain.substring(1).replace('_', ' ');
    }

    // ------------------------------------------------------------------ disk cache

    private File cacheFile(String name) {
        return new File(context.getFilesDir(), "cache_" + name + ".json");
    }

    private String readCache(String name) {
        File f = cacheFile(name);
        if (!f.exists()) return null;
        try {
            return new String(Http.readAll(new FileInputStream(f)), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    public void writeCache(final String name, final String data) {
        disk.execute(() -> {
            File tmp = new File(context.getFilesDir(), "cache_" + name + ".tmp");
            try {
                FileOutputStream out = new FileOutputStream(tmp);
                out.write(data.getBytes("UTF-8"));
                out.close();
                if (!tmp.renameTo(cacheFile(name))) Log.w(TAG, "cache rename failed: " + name);
            } catch (Exception e) {
                Log.w(TAG, "cache write failed: " + name, e);
            }
        });
    }

    public String readCacheBlocking(String name) {
        return readCache(name);
    }

    public void clearCache() {
        File[] files = context.getFilesDir().listFiles();
        if (files == null) return;
        for (File f : files) if (f.getName().startsWith("cache_")) f.delete();
    }

    /** Forgets all session data (logout). */
    public void reset() {
        states.clear();
        config = new JSONObject();
        user = new JSONObject();
        dashboards = new JSONArray();
        panels = new JSONObject();
        homeData = new JSONObject();
        securityData = new JSONObject();
        commonControls = new JSONArray();
        sidebarData = new JSONObject();
        energyPrefs = null;
        energyToday = Double.NaN;
        notifications.clear();
        registry.entities.clear();
        registry.devices.clear();
        registry.areas.clear();
        registry.areaOrder.clear();
        registry.floors.clear();
        registry.floorOrder.clear();
        cacheLoaded = false;
        clearCache();
    }
}
