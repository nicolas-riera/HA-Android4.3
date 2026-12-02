package io.homeassistant.legacy.ui.page;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.ui.EntityPicker;
import io.homeassistant.legacy.ui.HistoryCharts;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/** The history panel: a time range, the chosen entities and their charts. */
final class HistoryPage extends Page {
    /** Time ranges of the frontend's date range picker. */
    static final String[] RANGES = {"now-1h", "now-12h", "now-24h", "today", "yesterday", "this_week", "now-7d",
            "now-30d"};
    private static final String PREFS = "history_page";

    private final List<String> entityIds = new ArrayList<>();
    private String range = "now-24h";
    private HistoryCharts charts;
    private TextView rangeButton, sourcesButton;
    private LinearLayout content;

    HistoryPage(Host host, Context c, String path) {
        super(host, c, path);
        String ids = query("entity_id");
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (ids == null) ids = p.getString("entities", "");
        for (String id : ids.split(",")) if (!id.trim().isEmpty()) entityIds.add(id.trim());
        range = p.getString("range", range);
    }

    @Override
    public String title() {
        return l.t("panel.history");
    }

    /** Start and end of a range, in milliseconds. */
    static long[] bounds(String range) {
        long now = System.currentTimeMillis();
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long today = c.getTimeInMillis();
        switch (range) {
            case "now-1h":
                return new long[]{now - 3600000L, now};
            case "now-12h":
                return new long[]{now - 12 * 3600000L, now};
            case "today":
                return new long[]{today, now};
            case "yesterday":
                c.add(Calendar.DAY_OF_MONTH, -1);
                return new long[]{c.getTimeInMillis(), today};
            case "this_week":
                while (c.get(Calendar.DAY_OF_WEEK) != c.getFirstDayOfWeek()) c.add(Calendar.DAY_OF_MONTH, -1);
                return new long[]{c.getTimeInMillis(), now};
            case "now-7d":
                return new long[]{now - 7 * 86400000L, now};
            case "now-30d":
                return new long[]{now - 30 * 86400000L, now};
            default:
                return new long[]{now - 24 * 3600000L, now};
        }
    }

    static String rangeLabel(Localize l, String range) {
        return l.t("ui.components.date-range-picker.ranges." + range);
    }

    interface OnRange {
        void on(String range);
    }

    static void pickRange(Context c, Localize l, String current, final OnRange cb) {
        String[] labels = new String[RANGES.length];
        for (int i = 0; i < RANGES.length; i++) labels[i] = rangeLabel(l, RANGES[i]);
        io.homeassistant.legacy.ui.Dialogs.select(c, l.t("ui.components.date-range-picker.select_date_range"), labels,
                Arrays.asList(RANGES).indexOf(current), i -> cb.on(RANGES[i]));
    }

    /** An outlined chip button. */
    static TextView chip(Context c, String label) {
        TextView t = Ui.text(c, label, 14, Theme.textPrimary);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(Theme.dp(14), 0, Theme.dp(14), 0);
        t.setBackgroundDrawable(Ui.pressable(Ui.round(0, 18, Theme.divider, 1),
                Ui.round(Theme.rippleColor, 18, Theme.divider, 1)));
        t.setClickable(true);
        return t;
    }

    @Override
    protected View build() {
        content = ConfigPages.scrollContent(context);
        LinearLayout bar = Ui.horizontal(context);
        bar.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), Theme.dp(4));
        rangeButton = chip(context, "");
        rangeButton.setOnClickListener(v -> pickRange(context, l, range, r -> {
            range = r;
            save();
            reload();
        }));
        bar.addView(rangeButton, Ui.lp(0, Theme.dp(36), 1));
        sourcesButton = chip(context, "");
        sourcesButton.setOnClickListener(v -> editSources());
        LinearLayout.LayoutParams lp = Ui.lp(Ui.WRAP, Theme.dp(36));
        lp.leftMargin = Theme.dp(8);
        bar.addView(sourcesButton, lp);
        content.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP));
        charts = new HistoryCharts(context);
        View cv = charts.view();
        cv.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), 0);
        content.addView(cv, Ui.lp(Ui.MATCH, Ui.WRAP));
        reload();
        return content;
    }

    private void save() {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("entities", TextUtils.join(",", entityIds)).putString("range", range).apply();
    }

    private void reload() {
        rangeButton.setText(rangeLabel(l, range));
        sourcesButton.setText(l.t("ui.panel.history.sources_count", "count", entityIds.size()));
        if (entityIds.isEmpty()) {
            LinearLayout v = charts.clear();
            TextView title = Ui.title(context, l.t("ui.panel.history.start_search_title"), 16);
            title.setPadding(0, Theme.dp(24), 0, Theme.dp(6));
            v.addView(title);
            v.addView(Ui.text(context, l.t("ui.panel.history.start_search"), 14, Theme.textSecondary));
            TextView add = Ui.button(context, l.t("ui.panel.history.change_sources"), true);
            add.setOnClickListener(x -> addSource());
            v.addView(add, Ui.lpMargins(Ui.WRAP, Ui.WRAP, 0, Theme.dp(16), 0, 0));
            return;
        }
        long[] b = bounds(range);
        charts.load(new ArrayList<>(entityIds), b[0], b[1]);
    }

    private void addSource() {
        EntityPicker.show(context, l.t("ui.panel.history.sources"), null, id -> {
            if (!entityIds.contains(id)) entityIds.add(id);
            save();
            reload();
        }, null);
    }

    private void editSources() {
        if (entityIds.isEmpty()) {
            addSource();
            return;
        }
        final String[] names = new String[entityIds.size()];
        final boolean[] keep = new boolean[entityIds.size()];
        for (int i = 0; i < names.length; i++) {
            Entity e = hass.entity(entityIds.get(i));
            names[i] = e != null ? format.entityName(e) : entityIds.get(i);
            keep[i] = true;
        }
        new AlertDialog.Builder(context, Theme.dark ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT)
                .setTitle(l.t("ui.panel.history.sources"))
                .setMultiChoiceItems(names, keep, (d, which, checked) -> keep[which] = checked)
                .setNeutralButton("+", (d, w) -> addSource())
                .setNegativeButton(l.t("ui.common.cancel"), null)
                .setPositiveButton("OK", (d, w) -> {
                    List<String> kept = new ArrayList<>();
                    for (int i = 0; i < keep.length; i++) if (keep[i]) kept.add(entityIds.get(i));
                    entityIds.clear();
                    entityIds.addAll(kept);
                    save();
                    reload();
                })
                .show();
    }

    @Override
    public void addActions(LinearLayout bar) {
        actionButton(bar, "mdi:plus", v -> addSource());
        actionButton(bar, "mdi:refresh", v -> reload());
    }

    @Override
    public void destroy() {
        super.destroy();
        if (charts != null) charts.cancel();
    }
}
