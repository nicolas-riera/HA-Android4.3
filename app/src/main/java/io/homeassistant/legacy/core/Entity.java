package io.homeassistant.legacy.core;

import org.json.JSONArray;
import org.json.JSONObject;

import io.homeassistant.legacy.util.J;

/** State of one entity. Mutated in place on the main thread by {@link EntityStore}. */
public final class Entity {
    public static final String UNAVAILABLE = "unavailable";
    public static final String UNKNOWN = "unknown";

    public final String id;
    public final String domain;
    public String state = UNKNOWN;
    public JSONObject attributes = new JSONObject();
    /** Seconds since epoch. */
    public double lastChanged;
    public double lastUpdated;
    public String contextUserId;
    public boolean removed;

    public Entity(String id) {
        this.id = id;
        int dot = id.indexOf('.');
        this.domain = dot > 0 ? id.substring(0, dot) : id;
    }

    public static String domainOf(String entityId) {
        int dot = entityId.indexOf('.');
        return dot > 0 ? entityId.substring(0, dot) : entityId;
    }

    public String objectId() {
        return id.substring(id.indexOf('.') + 1);
    }

    public String attr(String key) {
        return J.str(attributes, key);
    }

    public double num(String key, double def) {
        return J.num(attributes.opt(key), def);
    }

    public boolean hasAttr(String key) {
        return J.has(attributes, key);
    }

    public JSONArray list(String key) {
        return attributes.optJSONArray(key);
    }

    public int features() {
        return attributes.optInt("supported_features", 0);
    }

    public boolean supports(int feature) {
        return (features() & feature) != 0;
    }

    public String deviceClass() {
        return attr("device_class");
    }

    public String unit() {
        return attr("unit_of_measurement");
    }

    public boolean isUnavailable() {
        return UNAVAILABLE.equals(state);
    }

    public boolean isUnknown() {
        return UNKNOWN.equals(state);
    }

    /** Raw friendly name; use {@link Hass#entityName} for display. */
    public String friendlyName() {
        String n = attr("friendly_name");
        return n != null ? n : objectId().replace('_', ' ');
    }

    public boolean isNumeric() {
        if (isUnavailable() || isUnknown()) return false;
        try {
            Double.parseDouble(state);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public double numState(double def) {
        return J.num(state, def);
    }

    /** "Active" in the frontend sense: drives icon colors and toggles. */
    public boolean isActive() {
        if (isUnavailable() || isUnknown()) return false;
        switch (domain) {
            case "alarm_control_panel":
                return !"disarmed".equals(state);
            case "alert":
                return !"idle".equals(state) && !"off".equals(state);
            case "cover":
            case "valve":
                return !"closed".equals(state);
            case "device_tracker":
            case "person":
                return !"not_home".equals(state);
            case "lawn_mower":
                return "mowing".equals(state) || "error".equals(state);
            case "lock":
                return !"locked".equals(state);
            case "media_player":
                return !"off".equals(state) && !"standby".equals(state) && !"idle".equals(state);
            case "vacuum":
                return !"idle".equals(state) && !"docked".equals(state) && !"paused".equals(state);
            case "plant":
                return "problem".equals(state);
            case "group":
                return "on".equals(state) || "home".equals(state) || "open".equals(state) || "locked".equals(state)
                        || "problem".equals(state);
            case "timer":
                return "active".equals(state);
            case "camera":
                return "streaming".equals(state);
            case "climate":
            case "water_heater":
            case "humidifier":
            case "fan":
            case "light":
            case "switch":
            case "input_boolean":
            case "automation":
            case "script":
            case "siren":
            case "remote":
            case "binary_sensor":
                return !"off".equals(state);
            default:
                return true;
        }
    }

    /** True when a plain toggle (homeassistant.toggle) makes sense. */
    public boolean canToggle() {
        switch (domain) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "automation":
            case "siren":
            case "humidifier":
            case "remote":
            case "group":
            case "cover":
            case "valve":
            case "lock":
            case "media_player":
            case "climate":
            case "water_heater":
            case "vacuum":
                return true;
            default:
                return false;
        }
    }

    /** Domains whose rows show a toggle switch. */
    public boolean hasToggleSwitch() {
        switch (domain) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "automation":
            case "siren":
            case "humidifier":
            case "remote":
                return true;
            case "group":
                return "on".equals(state) || "off".equals(state);
            default:
                return false;
        }
    }
}
