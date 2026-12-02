package io.homeassistant.legacy.ui.page;

import android.content.Context;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.homeassistant.legacy.ui.Logbook;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/**
 * The activity panel (logbook): what happened in a time range, newest first, by day. The range is loaded
 * backwards in slices (an hour at first), the next one when the list is scrolled to its end: a whole day of
 * a busy installation does not fit in this device's memory.
 */
final class LogbookPage extends Page {
    private String range = "today";
    private final String entityId;
    private Rows rows;
    private TextView rangeButton;
    private int generation;
    private final List<Logbook.Entry> loaded = new ArrayList<>();
    private long rangeStart, cursor;
    private long slice;
    private boolean loading;
    private static final long MIN_SLICE = 5 * 60000L, MAX_SLICE = 6 * 3600000L;

    LogbookPage(Host host, Context c, String path) {
        super(host, c, path);
        entityId = query("entity_id");
        if (entityId != null) range = "now-24h";
    }

    @Override
    public String title() {
        return l.t("panel.logbook");
    }

    @Override
    public boolean scrolls() {
        return false;
    }

    @Override
    public boolean onBack() {
        return rows.clearSearch();
    }

    @Override
    public void addActions(LinearLayout bar) {
        actionButton(bar, "mdi:refresh", v -> reload());
    }

    @Override
    protected View build() {
        LinearLayout root = Ui.vertical(context);
        LinearLayout bar = Ui.horizontal(context);
        bar.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), 0);
        rangeButton = HistoryPage.chip(context, "");
        rangeButton.setOnClickListener(v -> HistoryPage.pickRange(context, l, range, r -> {
            range = r;
            reload();
        }));
        bar.addView(rangeButton, Ui.lp(0, Theme.dp(36), 1));
        if (entityId != null) {
            io.homeassistant.legacy.core.Entity e = hass.entity(entityId);
            TextView target = HistoryPage.chip(context, e != null ? format.entityName(e) : entityId);
            target.setOnClickListener(v -> host.openMoreInfo(entityId));
            LinearLayout.LayoutParams lp = Ui.lp(0, Theme.dp(36), 1);
            lp.leftMargin = Theme.dp(8);
            bar.addView(target, lp);
        }
        root.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP));
        rows = new Rows(context, l.t("ui.common.search"));
        rows.listView().setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(android.widget.AbsListView v, int state) {
            }

            @Override
            public void onScroll(android.widget.AbsListView v, int first, int visible, int total) {
                if (total > 0 && first + visible >= total - 5) loadMore();
            }
        });
        root.addView(rows.view(), Ui.lp(Ui.MATCH, 0, 1));
        reload();
        return root;
    }

    private void reload() {
        rangeButton.setText(HistoryPage.rangeLabel(l, range));
        rows.setEmptyText(l.t("ui.common.loading"));
        loaded.clear();
        rows.setItems(new ArrayList<>());
        generation++;
        loading = false;
        long[] b = HistoryPage.bounds(range);
        rangeStart = b[0];
        cursor = b[1];
        slice = entityId != null ? MAX_SLICE : 3600000L;
        loadMore();
    }

    /** Loads the slice before the oldest one loaded. */
    private void loadMore() {
        if (loading || cursor <= rangeStart || destroyed) return;
        loading = true;
        final int gen = generation;
        final long start = Math.max(rangeStart, cursor - slice);
        Logbook.load(entityId == null ? null : Collections.singletonList(entityId), start, cursor,
                (entries, error) -> {
                    if (destroyed || gen != generation) return;
                    loading = false;
                    if (entries == null) {
                        if ("too_large".equals(error) && slice > MIN_SLICE) {
                            // Too much at once: smaller slices.
                            slice = Math.max(MIN_SLICE, slice / 4);
                            loadMore();
                        } else if (loaded.isEmpty()) {
                            rows.setEmptyText(l.t("ui.components.logbook.retrieval_error"));
                        }
                        return;
                    }
                    cursor = start;
                    loaded.addAll(entries);
                    // Quiet slices: take bigger ones next time.
                    if (entries.size() < 30) slice = Math.min(MAX_SLICE, slice * 2);
                    show();
                    // Fill the screen before waiting for scrolls.
                    if (loaded.size() < 30) loadMore();
                });
    }

    private void show() {
        if (cursor <= rangeStart) rows.setEmptyText(l.t("ui.components.logbook.entries_not_found"));
        List<Rows.Item> items = new ArrayList<>();
        String day = null;
        for (final Logbook.Entry x : loaded) {
            String d = DateUtils.formatDateTime(context, x.when, DateUtils.FORMAT_SHOW_DATE
                    | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_NO_YEAR);
            if (!d.equals(day)) {
                day = d;
                items.add(Rows.Item.header(io.homeassistant.legacy.core.Format.capitalize(d)));
            }
            Rows.Item i = new Rows.Item();
            i.primary = Logbook.name(x);
            i.secondary = Logbook.message(x);
            i.searchable(x.entityId);
            i.binder = (row, item) -> Logbook.bind(row, x, true);
            if (x.entityId != null) i.onClick = () -> host.openMoreInfo(x.entityId);
            items.add(i);
        }
        rows.setItems(items);
    }

    @Override
    public void destroy() {
        super.destroy();
        generation++;
    }
}
