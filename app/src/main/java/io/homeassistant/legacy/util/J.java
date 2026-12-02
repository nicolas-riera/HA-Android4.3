package io.homeassistant.legacy.util;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** org.json helpers without checked exceptions. */
public final class J {
    private J() {
    }

    /** Builds an object from alternating keys and values: obj("a", 1, "b", "x"). */
    public static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) put(o, (String) kv[i], kv[i + 1]);
        return o;
    }

    public static JSONArray arr(Object... values) {
        JSONArray a = new JSONArray();
        for (Object v : values) a.put(v);
        return a;
    }

    public static JSONObject put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value == null ? JSONObject.NULL : value);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return o;
    }

    public static JSONObject parse(String s) {
        if (s == null) return null;
        try {
            return new JSONObject(s);
        } catch (JSONException e) {
            return null;
        }
    }

    public static JSONArray parseArray(String s) {
        if (s == null) return null;
        try {
            return new JSONArray(s);
        } catch (JSONException e) {
            return null;
        }
    }

    public static JSONObject copy(JSONObject o) {
        if (o == null) return new JSONObject();
        JSONObject c = parse(o.toString());
        return c == null ? new JSONObject() : c;
    }

    /** Returns a string, or null when missing or JSON null (org.json's optString returns "null"). */
    public static String str(JSONObject o, String key) {
        if (o == null) return null;
        Object v = o.opt(key);
        if (v == null || v == JSONObject.NULL) return null;
        return v.toString();
    }

    public static String str(JSONObject o, String key, String def) {
        String s = str(o, key);
        return s == null ? def : s;
    }

    /** A value that may be a single string or a list of strings (e.g. "entity_id"). */
    public static List<String> strings(Object v) {
        List<String> out = new ArrayList<>();
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) {
                Object o = a.opt(i);
                if (o instanceof String) out.add((String) o);
            }
        } else if (v instanceof String) {
            for (String s : ((String) v).split(",")) {
                s = s.trim();
                if (!s.isEmpty()) out.add(s);
            }
        }
        return out;
    }

    public static double num(Object v, double def) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    public static boolean has(JSONObject o, String key) {
        return o != null && o.has(key) && !o.isNull(key);
    }
}
