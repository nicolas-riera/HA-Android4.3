package io.homeassistant.legacy.lovelace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Registry;

/** The frontend's entity filter (common/entity/entity_filter.ts), used by the generated dashboards. */
public final class EntityFilter {
    /** Assist entities, hidden from generated dashboards. */
    static final String[] ASSIST_DOMAINS = {"assist_satellite", "conversation", "stt", "tts", "wake_word"};

    private Set<String> domains, hiddenDomains, deviceClasses, categories, hiddenPlatforms;
    private boolean filterArea;
    private String area;
    private boolean filterFloor;
    private String floor;

    public static EntityFilter domain(String... d) {
        EntityFilter f = new EntityFilter();
        f.domains = set(d);
        return f;
    }

    public static EntityFilter any() {
        return new EntityFilter();
    }

    public EntityFilter deviceClass(String... dc) {
        deviceClasses = set(dc);
        return this;
    }

    /** Entity categories: "none", "config", "diagnostic". */
    public EntityFilter category(String... c) {
        categories = set(c);
        return this;
    }

    /** Area id, or null for the entities without an area. */
    public EntityFilter area(String areaId) {
        filterArea = true;
        area = areaId;
        return this;
    }

    public EntityFilter floor(String floorId) {
        filterFloor = true;
        floor = floorId;
        return this;
    }

    public EntityFilter hiddenPlatforms(String... p) {
        hiddenPlatforms = set(p);
        return this;
    }

    public EntityFilter hiddenDomains(String... d) {
        hiddenDomains = set(d);
        return this;
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    public boolean test(Hass hass, Entity e) {
        if (e == null) return false;
        if (domains != null && !domains.contains(e.domain)) return false;
        if (hiddenDomains != null && hiddenDomains.contains(e.domain)) return false;
        if (deviceClasses != null) {
            String dc = e.deviceClass();
            if (!deviceClasses.contains(dc == null ? "none" : dc)) return false;
        }
        Registry.EntityEntry entry = hass.registry.entity(e.id);
        if (entry != null && entry.hidden) return false;
        if (filterArea || filterFloor) {
            String areaId = hass.registry.areaIdOf(e.id);
            if (filterArea && !eq(area, areaId)) return false;
            if (filterFloor) {
                Registry.Area a = areaId == null ? null : hass.registry.areas.get(areaId);
                if (!eq(floor, a == null ? null : a.floorId)) return false;
            }
        }
        if (categories != null) {
            String c = entry == null || entry.entityCategory == null ? "none" : entry.entityCategory;
            if (!categories.contains(c)) return false;
        }
        if (hiddenPlatforms != null) {
            if (entry == null) return false;
            if (entry.platform != null && hiddenPlatforms.contains(entry.platform)) return false;
        }
        return true;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** Entities matching any of the filters, in filter order then state order, without duplicates. */
    public static List<Entity> find(Hass hass, Iterable<Entity> entities, EntityFilter... filters) {
        List<Entity> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (EntityFilter f : filters) {
            for (Entity e : entities) {
                if (!seen.contains(e.id) && f.test(hass, e)) {
                    seen.add(e.id);
                    out.add(e);
                }
            }
        }
        return out;
    }

    public static boolean matchesAny(Hass hass, Entity e, EntityFilter... filters) {
        for (EntityFilter f : filters) if (f.test(hass, e)) return true;
        return false;
    }

    // ------------------------------------------------------------------ the home summaries filters

    public static EntityFilter[] light() {
        return new EntityFilter[]{domain("light").category("none")};
    }

    public static EntityFilter[] climate() {
        return new EntityFilter[]{
                domain("climate").category("none"),
                domain("humidifier").category("none"),
                domain("fan").category("none"),
                domain("water_heater").category("none"),
                domain("cover").deviceClass("awning", "blind", "curtain", "shade", "shutter", "window",
                        "none").category("none"),
                domain("binary_sensor").deviceClass("window").category("none"),
        };
    }

    public static EntityFilter[] security() {
        return new EntityFilter[]{
                domain("camera").category("none"),
                domain("alarm_control_panel").category("none"),
                domain("lock").category("none"),
                domain("cover").deviceClass("door", "garage", "gate", "window").category("none"),
                domain("binary_sensor").deviceClass("lock", "door", "window", "garage_door", "opening",
                        "carbon_monoxide", "gas", "glass_break", "moisture", "safety", "smoke", "tamper")
                        .category("none"),
                domain("binary_sensor").deviceClass("tamper").category("diagnostic"),
        };
    }

    public static EntityFilter[] mediaPlayers() {
        return new EntityFilter[]{domain("media_player").category("none")};
    }

    public static EntityFilter[] maintenance() {
        return new EntityFilter[]{
                domain("sensor").deviceClass("battery"),
                domain("binary_sensor").deviceClass("battery", "problem"),
        };
    }

    public static EntityFilter[] otherDevices() {
        List<String> hidden = new ArrayList<>(Arrays.asList("ai_task", "automation", "configurator",
                "device_tracker", "event", "geo_location", "notify", "persistent_notification", "script", "sun",
                "tag", "todo", "zone"));
        hidden.addAll(Arrays.asList(ASSIST_DOMAINS));
        return new EntityFilter[]{any().area(null).hiddenPlatforms("automation", "script", "hassio", "backup",
                "mobile_app", "zone", "person").hiddenDomains(hidden.toArray(new String[0]))};
    }
}
