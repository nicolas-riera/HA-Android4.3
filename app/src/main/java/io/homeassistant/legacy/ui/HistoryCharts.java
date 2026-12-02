package io.homeassistant.legacy.ui;

import android.content.Context;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.History;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.ui.widget.LineChartView;
import io.homeassistant.legacy.ui.widget.TimelineView;

/**
 * History charts for a set of entities (like the frontend's state-history-charts): numeric entities as
 * line charts grouped by unit, the others as one timeline.
 */
public final class HistoryCharts {
    /** The frontend's chart palette. */
    public static final int[] PALETTE = {0xFF4269D0, 0xFFF4BD4A, 0xFFFF725C, 0xFF6CC5B0, 0xFFA463F2, 0xFFFF8AB7,
            0xFF9C6B4E, 0xFF97BBF5, 0xFF01AB63, 0xFF094BAD};

    private final Context context;
    private final App app = App.get();
    private final Format format = app.format;
    private final Localize l = app.hass.localize;
    private final LinearLayout root;
    private boolean cancelled;
    private int generation;

    public HistoryCharts(Context c) {
        context = c;
        root = Ui.vertical(c);
    }

    public View view() {
        return root;
    }

    /** Stops updating the view (dialog closed, page left). */
    public void cancel() {
        cancelled = true;
    }

    /** Drops the charts (and any pending load); returns the empty container. */
    public LinearLayout clear() {
        generation++;
        root.removeAllViews();
        return root;
    }

    public void load(final List<String> entityIds, final long start, final long end) {
        final int gen = ++generation;
        root.removeAllViews();
        root.addView(message(l.t("ui.components.history_charts.loading_history")));
        History.load(app.hass, entityIds, start, end, (series, error) -> {
            if (cancelled || gen != generation) return;
            root.removeAllViews();
            if (series.isEmpty()) {
                root.addView(message(error != null ? l.t("ui.components.history_charts.error")
                        : l.t("ui.components.history_charts.no_history_found")));
                return;
            }
            render(series, start, end);
            root.setAlpha(0);
            root.animate().alpha(1).setDuration(200);
        });
    }

    private TextView message(String s) {
        TextView t = Ui.text(context, s, 14, Theme.textSecondary);
        t.setPadding(0, Theme.dp(12), 0, Theme.dp(12));
        return t;
    }

    private Entity entity(String id) {
        Entity e = app.hass.entity(id);
        if (e == null) e = new Entity(id);
        return e;
    }

    private void render(Map<String, History.Series> series, long start, long end) {
        Map<String, List<History.Series>> byUnit = new LinkedHashMap<>();
        List<History.Series> timelines = new ArrayList<>();
        for (History.Series s : series.values()) {
            Entity e = entity(s.entityId);
            if (History.isNumeric(e) && hasNumbers(s)) {
                String unit = e.unit() == null ? "" : e.unit();
                List<History.Series> list = byUnit.get(unit);
                if (list == null) byUnit.put(unit, list = new ArrayList<>());
                list.add(s);
            } else if (s.states != null) {
                timelines.add(s);
            }
        }
        int colorIndex = 0;
        for (Map.Entry<String, List<History.Series>> group : byUnit.entrySet()) {
            final String unit = group.getKey();
            List<LineChartView.Line> lines = new ArrayList<>();
            int precision = -1;
            for (History.Series s : group.getValue()) {
                Entity e = entity(s.entityId);
                if (precision < 0) precision = format.precision(e);
                int color = PALETTE[colorIndex++ % PALETTE.length];
                lines.add(new LineChartView.Line(format.entityName(e), color, s.times, s.values, s.min, s.max));
            }
            if (lines.size() > 1) root.addView(legend(lines));
            LineChartView chart = new LineChartView(context);
            final int digits = precision;
            final long range = end - start;
            chart.setData(lines, start, end, new LineChartView.Formatter() {
                @Override
                public String value(double v) {
                    return format.withUnit(format.number(v, digits), unit.isEmpty() ? null : unit);
                }

                @Override
                public String time(long t) {
                    return format.dateTime(t);
                }

                @Override
                public String axisTime(long t, long r) {
                    return axisLabel(t, range);
                }
            });
            LinearLayout.LayoutParams lp = Ui.lp(Ui.MATCH, Ui.WRAP);
            lp.bottomMargin = Theme.dp(8);
            root.addView(chart, lp);
        }
        if (!timelines.isEmpty()) {
            long now = System.currentTimeMillis();
            long stop = Math.min(end, now);
            List<TimelineView.Row> rows = new ArrayList<>();
            for (History.Series s : timelines) {
                Entity e = entity(s.entityId);
                Map<String, Integer> distinct = new HashMap<>();
                List<TimelineView.Segment> segs = new ArrayList<>();
                for (int i = 0; i < s.size(); i++) {
                    long a = Math.max(start, s.times[i]);
                    long b = i + 1 < s.size() ? s.times[i + 1] : stop;
                    if (b <= a) continue;
                    Entity at = at(e, s.states[i]);
                    segs.add(new TimelineView.Segment(a, b, format.state(at), timelineColor(at, distinct)));
                }
                rows.add(new TimelineView.Row(format.entityName(e), segs));
            }
            TimelineView t = new TimelineView(context);
            t.setData(rows, start, end, new TimelineView.Formatter() {
                @Override
                public String time(long ms) {
                    return end - start > DateUtils.DAY_IN_MILLIS ? format.dateTime(ms) : format.time(ms);
                }

                @Override
                public String duration(long millis) {
                    return durationText(millis);
                }
            });
            root.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
    }

    private static boolean hasNumbers(History.Series s) {
        for (double v : s.values) if (!Double.isNaN(v)) return true;
        return false;
    }

    private static Entity at(Entity e, String state) {
        Entity x = new Entity(e.id);
        x.attributes = e.attributes;
        x.state = state == null ? Entity.UNKNOWN : state;
        return x;
    }

    /** Active states use the entity's state color, off ones grey; plain text states get palette colors. */
    private static int timelineColor(Entity at, Map<String, Integer> distinct) {
        if (at.isUnavailable() || at.isUnknown()) return 0;
        int c = Theme.stateColor(at);
        if (c != Theme.stateIcon) return c;
        Integer index = distinct.get(at.state);
        if (index == null) distinct.put(at.state, index = distinct.size());
        return PALETTE[index % PALETTE.length];
    }

    private View legend(List<LineChartView.Line> lines) {
        io.homeassistant.legacy.ui.widget.WrapLayout w = new io.homeassistant.legacy.ui.widget.WrapLayout(context, 0, 0);
        for (LineChartView.Line line : lines) {
            LinearLayout item = Ui.horizontal(context);
            item.setPadding(0, Theme.dp(2), Theme.dp(12), Theme.dp(2));
            View dot = new View(context);
            dot.setBackgroundDrawable(Ui.round(line.color, 5));
            item.addView(dot, Ui.lp(Theme.dp(10), Theme.dp(10)));
            TextView t = Ui.text(context, line.name, 12, Theme.textSecondary);
            t.setPadding(Theme.dp(6), 0, 0, 0);
            item.addView(t);
            w.addView(item);
        }
        return w;
    }

    private String axisLabel(long t, long range) {
        if (range <= 36 * 3600000L) return format.time(t);
        return DateUtils.formatDateTime(context, t, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_NO_YEAR
                | DateUtils.FORMAT_ABBREV_MONTH);
    }

    String durationText(long millis) {
        long s = millis / 1000;
        long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
        if (d > 0) return d + ("fr".equals(app.hass.language()) ? " j " : " d ") + h + " h";
        if (h > 0) return h + " h " + m + " min";
        if (m > 0) return m + " min";
        return s + " s";
    }
}
