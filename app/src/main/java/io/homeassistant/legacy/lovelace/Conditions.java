package io.homeassistant.legacy.lovelace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.util.J;

/** Card/row visibility conditions (legacy and current formats). */
public final class Conditions {
    private static final Pattern MEDIA = Pattern.compile("\\(\\s*(min|max)-width\\s*:\\s*(\\d+)px\\s*\\)");
    private static final Pattern ORIENTATION = Pattern.compile("\\(\\s*orientation\\s*:\\s*(portrait|landscape)\\s*\\)");

    private Conditions() {
    }

    /** Collects every entity referenced by the conditions (to watch them). */
    public static void collectEntities(JSONArray conditions, List<String> out) {
        if (conditions == null) return;
        for (int i = 0; i < conditions.length(); i++) {
            JSONObject c = conditions.optJSONObject(i);
            if (c == null) continue;
            String e = J.str(c, "entity");
            if (e != null && !out.contains(e)) out.add(e);
            collectEntities(c.optJSONArray("conditions"), out);
        }
    }

    public static boolean check(JSONArray conditions, CardContext ctx) {
        if (conditions == null) return true;
        for (int i = 0; i < conditions.length(); i++) {
            JSONObject c = conditions.optJSONObject(i);
            if (c != null && !check(c, ctx)) return false;
        }
        return true;
    }

    public static boolean check(JSONObject c, CardContext ctx) {
        Hass hass = App.get().hass;
        String type = J.str(c, "condition");
        if (type == null) type = c.has("entity") ? (c.has("above") || c.has("below") ? "numeric_state" : "state") : "";
        switch (type) {
            case "state": {
                Entity e = hass.entity(J.str(c, "entity"));
                String state = e == null ? Entity.UNAVAILABLE : e.state;
                if (c.has("state")) return matches(c.opt("state"), state);
                if (c.has("state_not")) return !matches(c.opt("state_not"), state);
                return true;
            }
            case "numeric_state": {
                Entity e = hass.entity(J.str(c, "entity"));
                if (e == null || !e.isNumeric()) return false;
                double v = e.numState(0);
                if (c.has("above") && !(v > numOrState(c.opt("above"), hass))) return false;
                if (c.has("below") && !(v < numOrState(c.opt("below"), hass))) return false;
                return true;
            }
            case "screen":
                return mediaQuery(J.str(c, "media_query"), ctx);
            case "view_columns": {
                int columns = ctx == null ? 1 : ctx.viewColumns;
                if (c.has("min") && columns < c.optInt("min")) return false;
                if (c.has("max") && columns > c.optInt("max")) return false;
                return true;
            }
            case "user": {
                List<String> users = J.strings(c.opt("users"));
                return users.contains(hass.userId());
            }
            case "and":
                return check(c.optJSONArray("conditions"), ctx);
            case "or": {
                JSONArray arr = c.optJSONArray("conditions");
                if (arr == null) return true;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject sub = arr.optJSONObject(i);
                    if (sub != null && check(sub, ctx)) return true;
                }
                return false;
            }
            case "not": {
                JSONArray arr = c.optJSONArray("conditions");
                return arr == null || !check(arr, ctx);
            }
            case "location":
                // No location tracking for this device: treat as home.
                return J.strings(c.opt("locations")).contains("home");
            default:
                return true;
        }
    }

    private static boolean matches(Object expected, String state) {
        if (expected instanceof JSONArray) {
            JSONArray a = (JSONArray) expected;
            for (int i = 0; i < a.length(); i++) if (resolve(a.optString(i)).equals(state)) return true;
            return false;
        }
        return expected != null && resolve(expected.toString()).equals(state);
    }

    /** A condition value may be an entity id whose state is used. */
    private static String resolve(String v) {
        if (v.indexOf('.') > 0 && !v.contains(" ")) {
            Entity e = App.get().hass.entity(v);
            if (e != null) return e.state;
        }
        return v;
    }

    private static double numOrState(Object v, Hass hass) {
        if (v instanceof String && ((String) v).indexOf('.') > 0) {
            Entity e = hass.entity((String) v);
            if (e != null) return e.numState(Double.NaN);
        }
        return J.num(v, Double.NaN);
    }

    /** Minimal media query support: min-width / max-width (CSS px = dp) and orientation, joined with "and". */
    public static boolean mediaQuery(String q, CardContext ctx) {
        if (q == null || q.trim().isEmpty()) return true;
        int width = ctx == null ? 320 : ctx.widthDp;
        for (String alt : q.split(",")) {
            boolean ok = true;
            Matcher m = MEDIA.matcher(alt);
            while (m.find()) {
                int px = Integer.parseInt(m.group(2));
                if ("min".equals(m.group(1)) ? width < px : width > px) ok = false;
            }
            Matcher o = ORIENTATION.matcher(alt);
            if (o.find()) {
                boolean portrait = App.get().getResources().getConfiguration().orientation
                        == android.content.res.Configuration.ORIENTATION_PORTRAIT;
                if ("portrait".equals(o.group(1)) != portrait) ok = false;
            }
            if (ok) return true;
        }
        return false;
    }
}
