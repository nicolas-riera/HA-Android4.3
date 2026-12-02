package io.homeassistant.legacy.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import io.homeassistant.legacy.util.J;

/**
 * Entity history from the recorder: state changes ("history/history_during_period", compressed format) or,
 * for numeric sensors with a state class, long-term statistics ("recorder/statistics_during_period"), which
 * are much smaller and what the frontend draws for them too.
 */
public final class History {
    private History() {
    }

    /** History of one entity: parallel arrays sorted by time. */
    public static final class Series {
        public final String entityId;
        public final long[] times;
        /** State strings (history) or null (statistics). */
        public final String[] states;
        /** Numeric values: the state, or the statistics mean; NaN when not a number. */
        public final double[] values;
        /** Statistics minimum and maximum, or null. */
        public final double[] min, max;

        Series(String entityId, long[] times, String[] states, double[] values, double[] min, double[] max) {
            this.entityId = entityId;
            this.times = times;
            this.states = states;
            this.values = values;
            this.min = min;
            this.max = max;
        }

        public int size() {
            return times.length;
        }
    }

    public interface Callback {
        /** Main thread; {@code error} non-null on failure. */
        void onHistory(Map<String, Series> series, String error);
    }

    public static String iso(long millis) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(millis));
    }

    /** Whether an entity is drawn as a line (numeric) rather than a timeline. */
    public static boolean isNumeric(Entity e) {
        if (e == null) return false;
        if (!"sensor".equals(e.domain) && !"number".equals(e.domain) && !"input_number".equals(e.domain)
                && !"counter".equals(e.domain)) {
            return false;
        }
        return e.hasAttr("unit_of_measurement") || e.hasAttr("state_class") || e.isNumeric();
    }

    /** Whether long-term statistics exist for an entity (sensors with a state class). */
    public static boolean hasStatistics(Entity e) {
        return e != null && "sensor".equals(e.domain) && e.hasAttr("state_class");
    }

    /**
     * Loads the history of the given entities between two times. Numeric sensors with statistics use them
     * (5-minute periods up to a day, hourly up to two weeks, daily beyond).
     */
    public static void load(final Hass hass, List<String> entityIds, long start, long end, final Callback cb) {
        final List<String> stats = new ArrayList<>();
        final List<String> states = new ArrayList<>();
        for (String id : entityIds) {
            if (hasStatistics(hass.entity(id))) stats.add(id);
            else states.add(id);
        }
        final Map<String, Series> out = new LinkedHashMap<>();
        final int[] remaining = {(stats.isEmpty() ? 0 : 1) + (states.isEmpty() ? 0 : 1)};
        final String[] error = {null};
        if (remaining[0] == 0) {
            cb.onHistory(out, null);
            return;
        }
        final Runnable done = () -> {
            if (--remaining[0] > 0) return;
            // Keep the requested order.
            Map<String, Series> ordered = new LinkedHashMap<>();
            for (String id : entityIds) if (out.containsKey(id)) ordered.put(id, out.get(id));
            cb.onHistory(ordered, ordered.isEmpty() ? error[0] : null);
        };
        if (!states.isEmpty()) {
            hass.client.send(HaClient.newCommand("history/history_during_period")
                    .putSafe("start_time", iso(start)).putSafe("end_time", iso(end))
                    .putSafe("entity_ids", new JSONArray(states))
                    .putSafe("include_start_time_state", true)
                    .putSafe("significant_changes_only", false)
                    .putSafe("minimal_response", true)
                    .putSafe("no_attributes", true), (ok, r, e) -> {
                if (ok && r instanceof JSONObject) parseHistory((JSONObject) r, out);
                else error[0] = e == null ? "error" : J.str(e, "message", "error");
                done.run();
            });
        }
        if (!stats.isEmpty()) {
            long range = end - start;
            String period = range <= 26 * 3600000L ? "5minute" : range <= 15 * 86400000L ? "hour" : "day";
            hass.client.send(HaClient.newCommand("recorder/statistics_during_period")
                    .putSafe("start_time", iso(start)).putSafe("end_time", iso(end))
                    .putSafe("statistic_ids", new JSONArray(stats))
                    .putSafe("period", period)
                    .putSafe("types", J.arr("mean", "min", "max", "state")), (ok, r, e) -> {
                if (ok && r instanceof JSONObject) parseStatistics((JSONObject) r, out);
                else error[0] = e == null ? "error" : J.str(e, "message", "error");
                done.run();
            });
        }
    }

    private static void parseHistory(JSONObject r, Map<String, Series> out) {
        Iterator<String> it = r.keys();
        while (it.hasNext()) {
            String id = it.next();
            JSONArray arr = r.optJSONArray(id);
            if (arr == null) continue;
            int n = arr.length();
            long[] t = new long[n];
            String[] s = new String[n];
            double[] v = new double[n];
            int k = 0;
            for (int i = 0; i < n; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String state = J.str(o, "s");
                // "lc" (last changed) is only sent when it differs from "lu".
                double when = o.has("lc") ? o.optDouble("lc", 0) : o.optDouble("lu", 0);
                if (k > 0 && state != null && state.equals(s[k - 1])) continue;
                t[k] = (long) (when * 1000);
                s[k] = state;
                v[k] = parse(state);
                k++;
            }
            out.put(id, new Series(id, trim(t, k), trim(s, k), trim(v, k), null, null));
        }
    }

    private static void parseStatistics(JSONObject r, Map<String, Series> out) {
        Iterator<String> it = r.keys();
        while (it.hasNext()) {
            String id = it.next();
            JSONArray arr = r.optJSONArray(id);
            if (arr == null) continue;
            int n = arr.length();
            long[] t = new long[n];
            double[] v = new double[n], min = new double[n], max = new double[n];
            for (int i = 0; i < n; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Object start = o.opt("start");
                t[i] = start instanceof Number ? ((Number) start).longValue() : 0;
                double mean = o.optDouble("mean", Double.NaN);
                if (Double.isNaN(mean)) mean = o.optDouble("state", Double.NaN);
                v[i] = mean;
                min[i] = o.optDouble("min", mean);
                max[i] = o.optDouble("max", mean);
            }
            out.put(id, new Series(id, t, null, v, min, max));
        }
    }

    private static double parse(String s) {
        if (s == null) return Double.NaN;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static long[] trim(long[] a, int n) {
        if (n == a.length) return a;
        long[] b = new long[n];
        System.arraycopy(a, 0, b, 0, n);
        return b;
    }

    private static double[] trim(double[] a, int n) {
        if (n == a.length) return a;
        double[] b = new double[n];
        System.arraycopy(a, 0, b, 0, n);
        return b;
    }

    private static String[] trim(String[] a, int n) {
        if (n == a.length) return a;
        String[] b = new String[n];
        System.arraycopy(a, 0, b, 0, n);
        return b;
    }
}
