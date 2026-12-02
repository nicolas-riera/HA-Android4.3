package io.homeassistant.legacy.lovelace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.util.J;

/** The frontend's state-display: what tiles show under the name ("state_content"). */
public final class StateDisplay {
    public static final String SEPARATOR = " · ";

    private StateDisplay() {
    }

    /** Default contents per domain (DEFAULT_STATE_CONTENT_DOMAINS). */
    private static List<String> defaults(String domain) {
        List<String> l = new ArrayList<>(2);
        switch (domain) {
            case "climate":
                l.add("state");
                l.add("current_temperature");
                break;
            case "cover":
            case "valve":
                l.add("state");
                l.add("current_position");
                break;
            case "fan":
                l.add("percentage");
                break;
            case "humidifier":
                l.add("state");
                l.add("current_humidity");
                break;
            case "light":
                l.add("brightness");
                break;
            default:
                l.add("state");
                break;
        }
        return l;
    }

    public static String compute(Entity e, Object content) {
        Format f = App.get().format;
        List<String> contents;
        if (content instanceof JSONArray) contents = J.strings(content);
        else if (content instanceof String) {
            contents = new ArrayList<>();
            contents.add((String) content);
        } else contents = defaults(e.domain);
        StringBuilder sb = new StringBuilder();
        for (String c : contents) {
            String v = part(e, c.replace('-', '_'), f);
            if (v == null || v.isEmpty()) continue;
            if (sb.length() > 0) sb.append(SEPARATOR);
            sb.append(v);
        }
        return sb.length() > 0 ? sb.toString() : f.state(e);
    }

    private static String part(Entity e, String c, Format f) {
        Registry reg = App.get().hass.registry;
        switch (c) {
            case "state":
                return f.state(e);
            case "name":
                return f.entityName(e);
            case "entity_id":
                return e.id;
            case "area_name": {
                String a = reg.areaIdOf(e.id);
                Registry.Area area = a == null ? null : reg.areas.get(a);
                return area == null ? null : area.name;
            }
            case "device_name": {
                Registry.Device d = reg.deviceOf(e.id);
                return d == null ? null : d.displayName();
            }
            case "floor_name": {
                String a = reg.areaIdOf(e.id);
                Registry.Area area = a == null ? null : reg.areas.get(a);
                Registry.Floor fl = area == null || area.floorId == null ? null : reg.floors.get(area.floorId);
                return fl == null ? null : fl.name;
            }
            case "last_changed":
                return e.lastChanged > 0 ? Format.capitalize(f.relativeSeconds(e.lastChanged)) : null;
            case "last_updated":
                return e.lastUpdated > 0 ? Format.capitalize(f.relativeSeconds(e.lastUpdated)) : null;
            default:
                return attribute(e, c, f);
        }
    }

    /** An attribute value with its unit (formatEntityAttributeValue), or null when not set. */
    public static String attribute(Entity e, String name, Format f) {
        Object v = e.attributes.opt(name);
        if (v == null || v == JSONObject.NULL) return null;
        boolean zeroHidden = ("brightness".equals(name) && "light".equals(e.domain))
                || ("percentage".equals(name) && "fan".equals(e.domain))
                || ("current_position".equals(name) && ("cover".equals(e.domain) || "valve".equals(e.domain)));
        if (zeroHidden && J.num(v, 0) == 0) return null;
        if (!(v instanceof Number)) {
            if ("last_triggered".equals(name)) {
                long t = f.parseIso(v.toString());
                return t > 0 ? Format.capitalize(f.relative(t)) : null;
            }
            return f.attributeValue(e, name, v);
        }
        double d = ((Number) v).doubleValue();
        switch (name) {
            case "brightness":
                return f.withUnit(f.number(Math.round(d / 255.0 * 100), 0), "%");
            case "temperature":
            case "current_temperature":
            case "target_temp_high":
            case "target_temp_low":
            case "apparent_temperature":
            case "dew_point": {
                String unit = J.str(e.attributes, "temperature_unit");
                if (unit == null) unit = f.temperatureUnit();
                return f.temperature(d, unit);
            }
            case "humidity":
            case "current_humidity":
            case "target_humidity":
            case "current_position":
            case "current_tilt_position":
            case "percentage":
            case "battery_level":
            case "cloud_coverage":
                return f.withUnit(f.number(d, 0), "%");
            default:
                return f.attributeValue(e, name, v);
        }
    }
}
