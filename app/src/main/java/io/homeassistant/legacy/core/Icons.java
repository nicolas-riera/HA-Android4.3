package io.homeassistant.legacy.core;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import io.homeassistant.legacy.util.J;

/** Entity icon resolution, following the frontend: explicit icon, icon translations, then built-in defaults. */
public final class Icons {
    private static final Map<String, String> DOMAIN_DEFAULTS = new HashMap<>();

    static {
        String[] d = {
                "air_quality", "air-filter", "alarm_control_panel", "shield", "alert", "alert",
                "automation", "robot", "binary_sensor", "radiobox-blank", "button", "button-pointer",
                "calendar", "calendar", "camera", "video", "climate", "thermostat", "configurator", "cog",
                "conversation", "forum-outline", "counter", "counter", "cover", "window-open",
                "date", "calendar", "datetime", "calendar-clock", "demo", "home-assistant",
                "device_tracker", "account", "event", "eye-check", "fan", "fan", "group", "google-circles-communities",
                "humidifier", "air-humidifier", "image", "image", "image_processing", "image-filter-frames",
                "input_boolean", "toggle-switch-outline", "input_button", "button-pointer",
                "input_datetime", "calendar-clock", "input_number", "ray-vertex", "input_select", "format-list-bulleted",
                "input_text", "form-textbox", "lawn_mower", "robot-mower", "light", "lightbulb", "lock", "lock",
                "mailbox", "mailbox", "media_player", "cast", "notify", "comment-alert", "number", "ray-vertex",
                "persistent_notification", "bell", "person", "account", "plant", "flower", "proximity", "apple-safari",
                "remote", "remote", "scene", "palette", "schedule", "calendar-clock", "script", "script-text",
                "select", "format-list-bulleted", "sensor", "eye", "simple_alarm", "bell", "siren", "bullhorn",
                "stt", "microphone-message", "sun", "white-balance-sunny", "switch", "toggle-switch",
                "text", "form-textbox", "time", "clock", "timer", "timer-outline", "todo", "clipboard-list",
                "tts", "speaker-message", "update", "package-up", "vacuum", "robot-vacuum", "valve", "valve",
                "wake_word", "chat-sleep", "water_heater", "thermometer", "weather", "weather-cloudy",
                "zone", "map-marker-radius", "assist_satellite", "account-voice", "event", "eye-check",
        };
        for (int i = 0; i + 1 < d.length; i += 2) DOMAIN_DEFAULTS.put(d[i], "mdi:" + d[i + 1]);
    }

    private final Hass hass;

    public Icons(Hass hass) {
        this.hass = hass;
    }

    /** Icon name ("mdi:lightbulb") for an entity in its current state. */
    public String entityIcon(Entity e) {
        return entityIcon(e, e.state);
    }

    public String entityIcon(Entity e, String state) {
        String icon = e.attr("icon");
        if (icon != null) return icon;
        Registry.EntityEntry reg = hass.registry.entity(e.id);
        if (reg != null && reg.icon != null) return reg.icon;
        String special = dynamicIcon(e, state);
        if (special != null) return special;
        // Integration-specific icon translations.
        if (reg != null && reg.translationKey != null && reg.platform != null) {
            JSONObject t = path(hass.icons, "entity", reg.platform, e.domain, reg.translationKey);
            String fromTr = fromIconDef(t, e, state);
            if (fromTr != null) return fromTr;
        }
        // Domain icons, by device class.
        JSONObject domainIcons = path(hass.icons, "entity_component", e.domain);
        if (domainIcons != null) {
            String dc = e.deviceClass();
            if (dc != null) {
                String fromDc = fromIconDef(domainIcons.optJSONObject(dc), e, state);
                if (fromDc != null) return fromDc;
            }
            String fromDomain = fromIconDef(domainIcons.optJSONObject("_"), e, state);
            if (fromDomain != null) return fromDomain;
        }
        return fallback(e, state);
    }

    private static JSONObject path(JSONObject root, String... keys) {
        JSONObject o = root;
        for (String k : keys) {
            if (o == null) return null;
            o = o.optJSONObject(k);
        }
        return o;
    }

    private static String fromIconDef(JSONObject def, Entity e, String state) {
        if (def == null) return null;
        JSONObject states = def.optJSONObject("state");
        if (states != null && state != null) {
            String s = J.str(states, state);
            if (s != null) return s;
        }
        JSONObject range = def.optJSONObject("range");
        if (range != null && e.isNumeric()) {
            double v = J.num(state, Double.NaN);
            String best = null;
            double bestKey = -Double.MAX_VALUE;
            Iterator<String> it = range.keys();
            while (it.hasNext()) {
                String k = it.next();
                double kv = J.num(k, Double.NaN);
                if (!Double.isNaN(kv) && kv <= v && kv >= bestKey) {
                    bestKey = kv;
                    best = J.str(range, k);
                }
            }
            if (best != null) return best;
        }
        return J.str(def, "default");
    }

    /** Icons the frontend computes from the state rather than from translations. */
    private String dynamicIcon(Entity e, String state) {
        String dc = e.deviceClass();
        if ("sensor".equals(e.domain) && "battery".equals(dc)) {
            return batteryIcon(J.num(state, -1), false);
        }
        if ("binary_sensor".equals(e.domain) && "battery".equals(dc)) {
            return "on".equals(state) ? "mdi:battery-outline" : "mdi:battery";
        }
        if ("sun".equals(e.domain)) {
            return "above_horizon".equals(state) ? "mdi:white-balance-sunny" : "mdi:weather-night";
        }
        if ("input_datetime".equals(e.domain)) {
            boolean hasDate = e.attributes.optBoolean("has_date", false);
            boolean hasTime = e.attributes.optBoolean("has_time", false);
            if (!hasDate) return "mdi:clock";
            if (!hasTime) return "mdi:calendar";
        }
        return null;
    }

    public static String batteryIcon(double level, boolean charging) {
        if (level < 0) return "mdi:battery-unknown";
        int rounded = (int) (Math.round(level / 10.0) * 10);
        if (charging) {
            if (rounded >= 100) return "mdi:battery-charging-100";
            if (rounded <= 0) return "mdi:battery-charging-outline";
            return "mdi:battery-charging-" + rounded;
        }
        if (rounded >= 100) return "mdi:battery";
        if (rounded <= 0) return "mdi:battery-alert-variant-outline";
        return "mdi:battery-" + rounded;
    }

    /** Built-in defaults, used when the server does not provide icon translations (older versions). */
    private static String fallback(Entity e, String state) {
        String dc = e.deviceClass();
        boolean on = "on".equals(state);
        switch (e.domain) {
            case "light":
                return "mdi:lightbulb";
            case "switch":
                if ("outlet".equals(dc)) return on ? "mdi:power-plug" : "mdi:power-plug-off";
                return on ? "mdi:toggle-switch-variant" : "mdi:toggle-switch-variant-off";
            case "binary_sensor":
                return binarySensorIcon(dc, on);
            case "cover":
                boolean open = !"closed".equals(state);
                if ("garage".equals(dc)) return open ? "mdi:garage-open" : "mdi:garage";
                if ("door".equals(dc)) return open ? "mdi:door-open" : "mdi:door-closed";
                if ("blind".equals(dc) || "shade".equals(dc) || "shutter".equals(dc))
                    return open ? "mdi:window-shutter-open" : "mdi:window-shutter";
                return open ? "mdi:window-open" : "mdi:window-closed";
            case "lock":
                if ("unlocked".equals(state)) return "mdi:lock-open-variant";
                if ("jammed".equals(state)) return "mdi:lock-alert";
                return "mdi:lock";
            case "person":
            case "device_tracker":
                return "not_home".equals(state) ? "mdi:account-arrow-right" : "mdi:account";
            case "media_player":
                if ("tv".equals(dc)) return "off".equals(state) ? "mdi:television-off" : "mdi:television";
                if ("speaker".equals(dc)) return "off".equals(state) ? "mdi:speaker-off" : "mdi:speaker";
                return "off".equals(state) ? "mdi:cast-off" : "mdi:cast";
            case "input_boolean":
                return on ? "mdi:check-circle-outline" : "mdi:close-circle-outline";
            case "sensor":
                if (dc != null) {
                    switch (dc) {
                        case "temperature":
                            return "mdi:thermometer";
                        case "humidity":
                            return "mdi:water-percent";
                        case "power":
                            return "mdi:flash";
                        case "energy":
                            return "mdi:lightning-bolt";
                        case "illuminance":
                            return "mdi:brightness-5";
                        case "pressure":
                            return "mdi:gauge";
                        case "timestamp":
                            return "mdi:clock";
                        case "voltage":
                            return "mdi:sine-wave";
                        case "current":
                            return "mdi:current-ac";
                        case "signal_strength":
                            return "mdi:wifi";
                        case "carbon_dioxide":
                            return "mdi:molecule-co2";
                        default:
                            break;
                    }
                }
                String unit = e.unit();
                if ("°C".equals(unit) || "°F".equals(unit)) return "mdi:thermometer";
                return "mdi:eye";
            case "weather":
                return weatherIcon(state);
            default:
                String d = DOMAIN_DEFAULTS.get(e.domain);
                return d != null ? d : "mdi:bookmark";
        }
    }

    private static String binarySensorIcon(String dc, boolean on) {
        if (dc == null) return on ? "mdi:checkbox-marked-circle" : "mdi:radiobox-blank";
        switch (dc) {
            case "door":
                return on ? "mdi:door-open" : "mdi:door-closed";
            case "garage_door":
                return on ? "mdi:garage-open" : "mdi:garage";
            case "window":
                return on ? "mdi:window-open" : "mdi:window-closed";
            case "opening":
                return on ? "mdi:square-outline" : "mdi:square";
            case "motion":
                return on ? "mdi:motion-sensor" : "mdi:motion-sensor-off";
            case "occupancy":
            case "presence":
                return on ? "mdi:home" : "mdi:home-outline";
            case "moisture":
                return on ? "mdi:water" : "mdi:water-off";
            case "smoke":
                return on ? "mdi:smoke-detector-variant-alert" : "mdi:smoke-detector-variant";
            case "connectivity":
                return on ? "mdi:check-network-outline" : "mdi:close-network-outline";
            case "plug":
            case "power":
                return on ? "mdi:power-plug" : "mdi:power-plug-off";
            case "problem":
            case "safety":
                return on ? "mdi:alert-circle" : "mdi:check-circle";
            case "lock":
                return on ? "mdi:lock-open" : "mdi:lock";
            case "battery_charging":
                return on ? "mdi:battery-charging" : "mdi:battery";
            default:
                return on ? "mdi:checkbox-marked-circle" : "mdi:radiobox-blank";
        }
    }

    public static String weatherIcon(String condition) {
        if (condition == null) return "mdi:weather-cloudy";
        switch (condition) {
            case "clear-night":
                return "mdi:weather-night";
            case "cloudy":
                return "mdi:weather-cloudy";
            case "exceptional":
                return "mdi:alert-circle-outline";
            case "fog":
                return "mdi:weather-fog";
            case "hail":
                return "mdi:weather-hail";
            case "lightning":
                return "mdi:weather-lightning";
            case "lightning-rainy":
                return "mdi:weather-lightning-rainy";
            case "partlycloudy":
                return "mdi:weather-partly-cloudy";
            case "pouring":
                return "mdi:weather-pouring";
            case "rainy":
                return "mdi:weather-rainy";
            case "snowy":
                return "mdi:weather-snowy";
            case "snowy-rainy":
                return "mdi:weather-snowy-rainy";
            case "sunny":
                return "mdi:weather-sunny";
            case "windy":
                return "mdi:weather-windy";
            case "windy-variant":
                return "mdi:weather-windy-variant";
            default:
                return "mdi:weather-cloudy";
        }
    }

    public static String domainIcon(String domain) {
        String d = DOMAIN_DEFAULTS.get(domain);
        return d != null ? d : "mdi:bookmark";
    }
}
