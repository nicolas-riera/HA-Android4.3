package io.homeassistant.legacy.lovelace;

import org.json.JSONArray;
import org.json.JSONObject;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.util.J;

/** Structured entity names (2025 "name" selector): [{type: entity|device|area|floor|text}]. */
final class NameHelper {
    private NameHelper() {
    }

    static String compose(JSONObject spec, Entity e) {
        String type = J.str(spec, "type");
        if (type == null) return e == null ? "" : e.friendlyName();
        return part(type, J.str(spec, "text"), e);
    }

    static String compose(JSONArray parts, Entity e) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject p = parts.optJSONObject(i);
            if (p == null) continue;
            String s = part(J.str(p, "type"), J.str(p, "text"), e);
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(s);
        }
        return sb.toString();
    }

    private static String part(String type, String text, Entity e) {
        App app = App.get();
        Registry reg = app.hass.registry;
        if (type == null) return "";
        switch (type) {
            case "text":
                return text;
            case "device": {
                Registry.Device d = e == null ? null : reg.deviceOf(e.id);
                return d == null ? "" : d.displayName();
            }
            case "area": {
                String a = e == null ? null : reg.areaIdOf(e.id);
                Registry.Area area = a == null ? null : reg.areas.get(a);
                return area == null ? "" : area.name;
            }
            case "floor": {
                String a = e == null ? null : reg.areaIdOf(e.id);
                Registry.Area area = a == null ? null : reg.areas.get(a);
                Registry.Floor f = area == null || area.floorId == null ? null : reg.floors.get(area.floorId);
                return f == null ? "" : f.name;
            }
            case "entity":
            default:
                return e == null ? "" : entityOnlyName(e);
        }
    }

    /** Entity name without the device name prefix, when the entity uses has_entity_name. */
    static String entityOnlyName(Entity e) {
        Registry reg = App.get().hass.registry;
        Registry.EntityEntry en = reg.entity(e.id);
        String full = e.friendlyName();
        Registry.Device d = reg.deviceOf(e.id);
        if (en != null && en.hasEntityName && en.name != null && !en.name.isEmpty()) return en.name;
        if (en != null && en.hasEntityName && d != null) {
            String dn = d.displayName();
            if (dn != null && full.startsWith(dn + " ") && full.length() > dn.length() + 1) {
                return full.substring(dn.length() + 1);
            }
        }
        return full;
    }
}
