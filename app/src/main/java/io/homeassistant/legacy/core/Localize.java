package io.homeassistant.legacy.core;

import android.content.Context;

import org.json.JSONObject;

import java.io.InputStream;

import io.homeassistant.legacy.net.Http;

/**
 * Frontend strings ("ui.panel.lovelace.strategy.home.favorites"...), bundled from the frontend release the
 * app targets (tools/gen_frontend_strings.py). Supports the ICU subset the frontend uses: {name} arguments
 * and {count, plural, one {...} other {...}}.
 */
public final class Localize {
    private final JSONObject strings;
    private final JSONObject fallback;
    private final String language;

    public Localize(Context context, String language) {
        this.language = language;
        JSONObject en = load(context, "en");
        JSONObject own = "en".equals(language) ? en : load(context, language);
        fallback = en == null ? new JSONObject() : en;
        strings = own == null ? fallback : own;
    }

    private static JSONObject load(Context c, String lang) {
        try {
            InputStream in = c.getAssets().open("frontend/" + lang + ".json");
            return new JSONObject(new String(Http.readAll(in), "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    /** The translated string, with arguments given as name/value pairs; the key itself when missing. */
    public String t(String key, Object... args) {
        String s = strings.optString(key, null);
        if (s == null) s = fallback.optString(key, null);
        if (s == null) return key;
        return args.length == 0 ? s : format(s, args);
    }

    /** Like {@link #t} but null when missing. */
    public String opt(String key, Object... args) {
        String s = strings.optString(key, null);
        if (s == null) s = fallback.optString(key, null);
        if (s == null) return null;
        return args.length == 0 ? s : format(s, args);
    }

    private Object arg(Object[] args, String name) {
        for (int i = 0; i + 1 < args.length; i += 2) if (name.equals(args[i])) return args[i + 1];
        return null;
    }

    private String format(String s, Object[] args) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c != '{') {
                out.append(c);
                i++;
                continue;
            }
            int end = matching(s, i);
            if (end < 0) {
                out.append(s.substring(i));
                break;
            }
            String inner = s.substring(i + 1, end);
            int comma = inner.indexOf(',');
            if (comma < 0) {
                Object v = arg(args, inner.trim());
                out.append(v == null ? "" : v);
            } else {
                String name = inner.substring(0, comma).trim();
                String rest = inner.substring(comma + 1).trim();
                if (rest.startsWith("plural") || rest.startsWith("select")) {
                    boolean plural = rest.startsWith("plural");
                    int c2 = rest.indexOf(',');
                    String options = c2 < 0 ? "" : rest.substring(c2 + 1);
                    out.append(choose(options, arg(args, name), plural, args));
                }
            }
            i = end + 1;
        }
        return out.toString();
    }

    private String choose(String options, Object value, boolean plural, Object[] args) {
        String wanted;
        if (plural) {
            double n = value instanceof Number ? ((Number) value).doubleValue() : 0;
            wanted = "=" + (n == Math.floor(n) ? String.valueOf((long) n) : String.valueOf(n));
            String exact = option(options, wanted);
            if (exact != null) return format(exact, args);
            // French uses "one" for 0 and 1, English for 1 only.
            boolean one = "fr".equals(language) ? n >= 0 && n < 2 : n == 1;
            String o = option(options, one ? "one" : "other");
            if (o == null) o = option(options, "other");
            return o == null ? "" : format(o, args);
        }
        wanted = String.valueOf(value);
        String o = option(options, wanted);
        if (o == null) o = option(options, "other");
        return o == null ? "" : format(o, args);
    }

    /** Finds "key {text}" in an ICU options list. */
    private static String option(String options, String key) {
        int i = 0;
        while (i < options.length()) {
            while (i < options.length() && Character.isWhitespace(options.charAt(i))) i++;
            int start = i;
            while (i < options.length() && options.charAt(i) != '{' && !Character.isWhitespace(options.charAt(i))) i++;
            String k = options.substring(start, i);
            while (i < options.length() && options.charAt(i) != '{') i++;
            if (i >= options.length()) return null;
            int end = matching(options, i);
            if (end < 0) return null;
            if (k.equals(key)) return options.substring(i + 1, end);
            i = end + 1;
        }
        return null;
    }

    private static int matching(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return -1;
    }
}
