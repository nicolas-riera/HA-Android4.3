package io.homeassistant.legacy.core;

import android.content.Context;
import android.text.format.DateUtils;

import java.text.DateFormat;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import io.homeassistant.legacy.R;
import io.homeassistant.legacy.util.J;

/** Display strings for states and attributes, like the frontend's computeStateDisplay. */
public final class Format {
    private final Hass hass;
    private final Context context;
    private final Locale locale = Locale.getDefault();
    private final NumberFormat[] numberFormats = new NumberFormat[8];
    private final boolean blankBeforePercent;

    public Format(Context context, Hass hass) {
        this.context = context.getApplicationContext();
        this.hass = hass;
        String l = locale.getLanguage();
        blankBeforePercent = "fr".equals(l) || "de".equals(l) || "cs".equals(l) || "fi".equals(l)
                || "sk".equals(l) || "sv".equals(l) || "nb".equals(l) || "da".equals(l);
    }

    public String entityName(Entity e) {
        return e.friendlyName();
    }

    public String state(Entity e) {
        return state(e, e.state);
    }

    public String state(Entity e, String state) {
        if (Entity.UNAVAILABLE.equals(state)) return context.getString(R.string.state_unavailable);
        if (Entity.UNKNOWN.equals(state)) return context.getString(R.string.state_unknown);
        String domain = e.domain;
        String dc = e.deviceClass();

        if ("sensor".equals(domain) || "input_number".equals(domain) || "number".equals(domain)
                || "counter".equals(domain)) {
            if ("timestamp".equals(dc)) return relativeOrDate(state);
            if ("date".equals(dc)) return formatDateString(state, true, false);
            if (isNumber(state) && !hasStateOptions(e)) {
                return withUnit(number(state, precision(e)), e.unit());
            }
        }
        switch (domain) {
            case "input_datetime":
                return formatInputDatetime(e, state);
            case "date":
                return formatDateString(state, true, false);
            case "datetime":
                return formatDateString(state, true, true);
            case "time":
                return formatTime(state);
            case "button":
            case "input_button":
            case "scene":
            case "event":
            case "notify":
            case "conversation":
            case "image":
            case "stt":
            case "tts":
            case "wake_word":
                return relativeOrDate(state);
            default:
                break;
        }
        String t = translatedState(e, state);
        if (t != null) return t;
        if ("weather".equals(domain) || "climate".equals(domain) || "humidifier".equals(domain)) {
            return capitalize(state.replace('_', ' '));
        }
        return state;
    }

    private boolean hasStateOptions(Entity e) {
        return "enum".equals(e.deviceClass());
    }

    private String translatedState(Entity e, String state) {
        Registry.EntityEntry reg = hass.registry.entity(e.id);
        if (reg != null && reg.translationKey != null && reg.platform != null) {
            String t = hass.tr("component." + reg.platform + ".entity." + e.domain + "." + reg.translationKey
                    + ".state." + state);
            if (t != null) return t;
        }
        String dc = e.deviceClass();
        if (dc != null) {
            String t = hass.tr("component." + e.domain + ".entity_component." + dc + ".state." + state);
            if (t != null) return t;
        }
        String t = hass.tr("component." + e.domain + ".entity_component._.state." + state);
        if (t != null) return t;
        // Legacy "state" category.
        if (dc != null) {
            t = hass.tr("component." + e.domain + ".state." + dc + "." + state);
            if (t != null) return t;
        }
        return hass.tr("component." + e.domain + ".state._." + state);
    }

    /** Translated value of an attribute that holds an enum (hvac_action, fan_mode, preset_mode...). */
    public String attributeValue(Entity e, String attribute, Object value) {
        if (value == null || value == org.json.JSONObject.NULL) return "";
        String v = value.toString();
        Registry.EntityEntry reg = hass.registry.entity(e.id);
        if (reg != null && reg.translationKey != null && reg.platform != null) {
            String t = hass.tr("component." + reg.platform + ".entity." + e.domain + "." + reg.translationKey
                    + ".state_attributes." + attribute + ".state." + v);
            if (t != null) return t;
        }
        String dc = e.deviceClass();
        if (dc != null) {
            String t = hass.tr("component." + e.domain + ".entity_component." + dc + ".state_attributes."
                    + attribute + ".state." + v);
            if (t != null) return t;
        }
        String t = hass.tr("component." + e.domain + ".entity_component._.state_attributes." + attribute
                + ".state." + v);
        if (t != null) return t;
        if (value instanceof Number) return number(((Number) value).doubleValue(), -1);
        if ("hvac_mode".equals(attribute) || "hvac_modes".equals(attribute)) {
            return translatedState(e, v) != null ? translatedState(e, v) : capitalize(v.replace('_', ' '));
        }
        return capitalize(v.replace('_', ' '));
    }

    /** Translated attribute name, e.g. "current_temperature" -> "Température actuelle". */
    public String attributeName(Entity e, String attribute) {
        Registry.EntityEntry reg = hass.registry.entity(e.id);
        if (reg != null && reg.translationKey != null && reg.platform != null) {
            String t = hass.tr("component." + reg.platform + ".entity." + e.domain + "." + reg.translationKey
                    + ".state_attributes." + attribute + ".name");
            if (t != null) return t;
        }
        String t = hass.tr("component." + e.domain + ".entity_component._.state_attributes." + attribute + ".name");
        if (t != null) return t;
        return capitalize(attribute.replace('_', ' '));
    }

    // ------------------------------------------------------------------ numbers

    public int precision(Entity e) {
        Registry.EntityEntry reg = hass.registry.entity(e.id);
        if (reg != null && reg.displayPrecision >= 0) return reg.displayPrecision;
        return -1;
    }

    private static boolean isNumber(String s) {
        if (s == null || s.isEmpty()) return false;
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /** Formats a numeric string; precision -1 keeps the number of decimals of the string. */
    public String number(String raw, int precision) {
        double v;
        try {
            v = Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            return raw;
        }
        if (precision < 0) {
            int dot = raw.indexOf('.');
            int exp = raw.indexOf('e') >= 0 ? raw.indexOf('e') : raw.indexOf('E');
            precision = dot < 0 || exp >= 0 ? 0 : raw.length() - dot - 1;
            if (exp >= 0) precision = 2;
        }
        return number(v, precision);
    }

    public String number(double v, int precision) {
        if (precision < 0) precision = v == Math.rint(v) ? 0 : (Math.abs(v) < 10 ? 2 : 1);
        if (precision > 7) precision = 7;
        NumberFormat nf = numberFormats[precision];
        if (nf == null) {
            nf = NumberFormat.getNumberInstance(locale);
            nf.setMinimumFractionDigits(precision);
            nf.setMaximumFractionDigits(precision);
            numberFormats[precision] = nf;
        }
        return nf.format(v);
    }

    public String withUnit(String value, String unit) {
        if (unit == null || unit.isEmpty()) return value;
        if ("%".equals(unit)) return blankBeforePercent ? value + " %" : value + "%";
        return value + " " + unit;
    }

    public String temperature(double v, String unit) {
        return withUnit(number(v, v == Math.rint(v) ? 0 : 1), unit == null ? temperatureUnit() : unit);
    }

    public String temperatureUnit() {
        org.json.JSONObject us = hass.config.optJSONObject("unit_system");
        String u = us == null ? null : J.str(us, "temperature");
        return u == null ? "°C" : u;
    }

    // ------------------------------------------------------------------ dates

    public long parseIso(String s) {
        if (s == null) return -1;
        // Python isoformat: 2024-01-02T03:04:05.123456+00:00
        try {
            String main = s;
            String tz = "+0000";
            int t = s.indexOf('T');
            if (t < 0) return -1;
            int tzStart = -1;
            for (int i = t; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '+' || c == '-' || c == 'Z') {
                    tzStart = i;
                    break;
                }
            }
            if (tzStart > 0) {
                main = s.substring(0, tzStart);
                String z = s.substring(tzStart);
                tz = "Z".equals(z) ? "+0000" : z.replace(":", "");
            }
            int dot = main.indexOf('.');
            long millis = 0;
            if (dot > 0) {
                String frac = (main.substring(dot + 1) + "000").substring(0, 3);
                millis = Long.parseLong(frac);
                main = main.substring(0, dot);
            }
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US);
            if (main.length() == 16) main += ":00";
            return f.parse(main + tz).getTime() + millis;
        } catch (ParseException | NumberFormatException e) {
            return -1;
        }
    }

    public String relative(long millis) {
        long now = System.currentTimeMillis();
        if (Math.abs(now - millis) < 45000) return context.getString(R.string.now);
        return DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE).toString();
    }

    public String relativeSeconds(double epochSeconds) {
        return relative((long) (epochSeconds * 1000));
    }

    private String relativeOrDate(String state) {
        long t = parseIso(state);
        if (t < 0) return state;
        return relative(t);
    }

    public String dateTime(long millis) {
        return DateUtils.formatDateTime(context, millis,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH);
    }

    public String time(long millis) {
        return DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(new Date(millis));
    }

    private String formatDateString(String s, boolean date, boolean time) {
        if (time) {
            long t = parseIso(s);
            return t < 0 ? s : dateTime(t);
        }
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            f.setTimeZone(TimeZone.getDefault());
            Date d = f.parse(s);
            return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(d);
        } catch (ParseException e) {
            return s;
        }
    }

    private String formatTime(String s) {
        try {
            SimpleDateFormat f = new SimpleDateFormat(s.length() > 5 ? "HH:mm:ss" : "HH:mm", Locale.US);
            return DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(f.parse(s));
        } catch (ParseException e) {
            return s;
        }
    }

    private String formatInputDatetime(Entity e, String state) {
        boolean hasDate = e.attributes.optBoolean("has_date", false);
        boolean hasTime = e.attributes.optBoolean("has_time", false);
        try {
            if (hasDate && hasTime) {
                Date d = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(state);
                return dateTime(d.getTime());
            }
            if (hasDate) return formatDateString(state, true, false);
            if (hasTime) return formatTime(state);
        } catch (ParseException ignored) {
        }
        return state;
    }

    public String duration(long seconds) {
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    public static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
