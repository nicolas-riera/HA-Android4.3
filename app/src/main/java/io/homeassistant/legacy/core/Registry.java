package io.homeassistant.legacy.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.homeassistant.legacy.util.J;

/** Area, floor, device and entity registries (compact versions). */
public final class Registry {
    public static final class Area {
        public String id, name, icon, floorId, picture;
        public List<String> aliases = new ArrayList<>();
        public String temperatureEntityId, humidityEntityId;
    }

    public static final class Floor {
        public String id, name, icon;
        public int level;
    }

    public static final class Device {
        public String id, name, nameByUser, areaId, manufacturer, model, entryType;
        public String swVersion, hwVersion, viaDeviceId, disabledBy, primaryConfigEntry;
        public List<String> configEntries = Collections.emptyList();

        public String displayName() {
            return nameByUser != null ? nameByUser : name;
        }
    }

    public static final class EntityEntry {
        public String entityId, areaId, deviceId, platform, translationKey, icon, name, entityCategory;
        public boolean hidden, hasEntityName;
        /** -1 when not set. */
        public int displayPrecision = -1;
        public List<String> labels = Collections.emptyList();
    }

    public final Map<String, Area> areas = new HashMap<>();
    public final List<Area> areaOrder = new ArrayList<>();
    public final Map<String, Floor> floors = new HashMap<>();
    public final List<Floor> floorOrder = new ArrayList<>();
    public final Map<String, Device> devices = new HashMap<>();
    public final Map<String, EntityEntry> entities = new HashMap<>();

    public void setAreas(JSONArray arr) {
        areas.clear();
        areaOrder.clear();
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Area a = new Area();
            a.id = J.str(o, "area_id");
            a.name = J.str(o, "name", a.id);
            a.icon = J.str(o, "icon");
            a.floorId = J.str(o, "floor_id");
            a.picture = J.str(o, "picture");
            a.temperatureEntityId = J.str(o, "temperature_entity_id");
            a.humidityEntityId = J.str(o, "humidity_entity_id");
            a.aliases = J.strings(o.opt("aliases"));
            areas.put(a.id, a);
            areaOrder.add(a);
        }
    }

    public void setFloors(JSONArray arr) {
        floors.clear();
        floorOrder.clear();
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Floor f = new Floor();
            f.id = J.str(o, "floor_id");
            f.name = J.str(o, "name", f.id);
            f.icon = J.str(o, "icon");
            f.level = o.optInt("level", 0);
            floors.put(f.id, f);
            floorOrder.add(f);
        }
        Collections.sort(floorOrder, (a, b) -> b.level - a.level);
    }

    public void setDevices(JSONArray arr) {
        devices.clear();
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Device d = new Device();
            d.id = J.str(o, "id");
            d.name = J.str(o, "name");
            d.nameByUser = J.str(o, "name_by_user");
            d.areaId = J.str(o, "area_id");
            d.manufacturer = J.str(o, "manufacturer");
            d.model = J.str(o, "model");
            d.entryType = J.str(o, "entry_type");
            d.swVersion = J.str(o, "sw_version");
            d.hwVersion = J.str(o, "hw_version");
            d.viaDeviceId = J.str(o, "via_device_id");
            d.disabledBy = J.str(o, "disabled_by");
            d.primaryConfigEntry = J.str(o, "primary_config_entry");
            d.configEntries = J.strings(o.opt("config_entries"));
            devices.put(d.id, d);
        }
    }

    /** Parses the compact "config/entity_registry/list_for_display" result. */
    public void setEntities(JSONObject result) {
        entities.clear();
        if (result == null) return;
        // {"0": "config", "1": "diagnostic"} (an array in older versions).
        Object categories = result.opt("entity_categories");
        JSONArray arr = result.optJSONArray("entities");
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            EntityEntry e = new EntityEntry();
            e.entityId = J.str(o, "ei");
            e.areaId = J.str(o, "ai");
            e.deviceId = J.str(o, "di");
            e.platform = J.str(o, "pl");
            e.translationKey = J.str(o, "tk");
            e.icon = J.str(o, "ic");
            e.name = J.str(o, "en");
            e.hidden = o.optBoolean("hb", false);
            // "hn" before 2026, then "np" (name prefix): "device" when the device name is prepended.
            e.hasEntityName = o.optBoolean("hn", false) || "device".equals(J.str(o, "np"));
            if (o.has("dp")) e.displayPrecision = o.optInt("dp", -1);
            if (o.has("ec")) {
                Object ec = o.opt("ec");
                if (ec instanceof Number) {
                    int index = ((Number) ec).intValue();
                    if (categories instanceof JSONObject) {
                        e.entityCategory = ((JSONObject) categories).optString(String.valueOf(index), null);
                    } else if (categories instanceof JSONArray) {
                        e.entityCategory = ((JSONArray) categories).optString(index, null);
                    }
                } else if (ec instanceof String) {
                    e.entityCategory = (String) ec;
                }
            }
            if (o.has("lb")) e.labels = J.strings(o.opt("lb"));
            entities.put(e.entityId, e);
        }
    }

    public EntityEntry entity(String entityId) {
        return entities.get(entityId);
    }

    /** Area of an entity: its own, or its device's. */
    public String areaIdOf(String entityId) {
        EntityEntry e = entities.get(entityId);
        if (e == null) return null;
        if (e.areaId != null) return e.areaId;
        if (e.deviceId != null) {
            Device d = devices.get(e.deviceId);
            if (d != null) return d.areaId;
        }
        return null;
    }

    public Device deviceOf(String entityId) {
        EntityEntry e = entities.get(entityId);
        return e == null || e.deviceId == null ? null : devices.get(e.deviceId);
    }

    public boolean isHiddenOrCategorized(String entityId) {
        EntityEntry e = entities.get(entityId);
        return e != null && (e.hidden || e.entityCategory != null);
    }
}
