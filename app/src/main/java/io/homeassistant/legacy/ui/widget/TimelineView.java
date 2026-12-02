package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.ui.Theme;

/**
 * A state timeline (like the frontend's state-history-chart-timeline): one bar per entity, split into
 * colored segments for each state, the entity name above it. Touching a segment shows its state and times.
 */
public final class TimelineView extends View {
    public interface Formatter {
        String time(long t);

        String duration(long millis);
    }

    public static final class Segment {
        public final long start, end;
        public final String label;
        /** 0 for no data (unavailable / unknown): only the track shows. */
        public final int color;

        public Segment(long start, long end, String label, int color) {
            this.start = start;
            this.end = end;
            this.label = label;
            this.color = color;
        }
    }

    public static final class Row {
        public final String name;
        public final List<Segment> segments;

        public Row(String name, List<Segment> segments) {
            this.name = name;
            this.segments = segments;
        }
    }

    private static final float NAME_H = 18, BAR_H = 26, GAP = 8;

    private final List<Row> rows = new ArrayList<>();
    private final TextPaint namePaint = Draw.textPaint(12, Theme.textSecondary, false);
    private final TextPaint labelPaint = Draw.textPaint(12, 0xFFFFFFFF, true);
    private final TextPaint tipPaint = Draw.textPaint(12, Theme.textPrimary, false);
    private final TextPaint tipTitlePaint = Draw.textPaint(12, Theme.textPrimary, true);
    private final Paint fill = Draw.fill(0);
    private final Paint tipBg = Draw.fill(0);
    private final RectF r = new RectF();
    private Formatter formatter;
    private long start, end;
    private Row touchRow;
    private Segment touchSeg;
    private float touchX, touchY;

    public TimelineView(Context c) {
        super(c);
        tipBg.setColor(Theme.dark ? 0xF0303030 : 0xF0FFFFFF);
    }

    public void setData(List<Row> data, long start, long end, Formatter f) {
        rows.clear();
        rows.addAll(data);
        this.start = start;
        this.end = Math.max(start + 1, end);
        formatter = f;
        touchSeg = null;
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int h = Math.round(rows.size() * Theme.dpf(NAME_H + BAR_H + GAP));
        setMeasuredDimension(MeasureSpec.getSize(wSpec), Math.max(h, 1));
    }

    private float x(long t) {
        return getWidth() * (t - start) / (float) (end - start);
    }

    @Override
    protected void onDraw(Canvas c) {
        float rowH = Theme.dpf(NAME_H + BAR_H + GAP);
        float radius = Theme.dpf(6);
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float top = i * rowH;
            c.drawText(Draw.ellipsize(row.name, namePaint, getWidth()), 0, top + Theme.dpf(13), namePaint);
            float barTop = top + Theme.dpf(NAME_H), barBottom = barTop + Theme.dpf(BAR_H);
            r.set(0, barTop, getWidth(), barBottom);
            fill.setColor(Theme.alpha(Theme.textSecondary, 0.12f));
            c.drawRoundRect(r, radius, radius, fill);
            c.save();
            c.clipRect(0, barTop, getWidth(), barBottom);
            for (Segment s : row.segments) {
                if (s.color == 0) continue;
                float l = Math.max(0, x(s.start)), rr = Math.min(getWidth(), x(s.end));
                if (rr - l < 0.5f) continue;
                fill.setColor(s == touchSeg ? Draw.blendColor(s.color, 0xFFFFFFFF, 0.25f) : s.color);
                c.drawRect(l, barTop, rr, barBottom, fill);
                float avail = rr - l - Theme.dpf(8);
                if (avail > Theme.dpf(20) && s.label != null) {
                    String t = Draw.ellipsize(s.label, labelPaint, avail);
                    labelPaint.setColor(contrast(s.color));
                    c.drawText(t, l + Theme.dpf(4), Draw.baseline(labelPaint, (barTop + barBottom) / 2f), labelPaint);
                }
            }
            c.restore();
        }
        if (touchSeg != null) drawTip(c);
    }

    private static int contrast(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000 > 150 ? 0xDD000000 : 0xFFFFFFFF;
    }

    private void drawTip(Canvas c) {
        String title = touchSeg.label == null ? "" : touchSeg.label;
        String line1 = formatter.time(touchSeg.start) + " – " + formatter.time(touchSeg.end);
        String line2 = formatter.duration(touchSeg.end - touchSeg.start);
        float pad = Theme.dpf(8), lh = Theme.dpf(16);
        float w = Math.max(tipTitlePaint.measureText(title), Math.max(tipPaint.measureText(line1),
                tipPaint.measureText(line2)));
        float h = pad * 2 + lh * 3;
        float left = Math.max(0, Math.min(getWidth() - w - pad * 2, touchX - (w + pad * 2) / 2));
        int index = rows.indexOf(touchRow);
        float rowTop = index * Theme.dpf(NAME_H + BAR_H + GAP);
        float top = rowTop - h - Theme.dpf(2);
        if (top < 0) top = rowTop + Theme.dpf(NAME_H + BAR_H + 4);
        r.set(left, top, left + w + pad * 2, top + h);
        c.drawRoundRect(r, Theme.dpf(6), Theme.dpf(6), tipBg);
        float base = top + pad - tipTitlePaint.ascent();
        c.drawText(title, left + pad, base, tipTitlePaint);
        c.drawText(line1, left + pad, base + lh, tipPaint);
        c.drawText(line2, left + pad, base + lh * 2, tipPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            touchX = ev.getX();
            touchY = ev.getY();
            int index = (int) (touchY / Theme.dpf(NAME_H + BAR_H + GAP));
            touchRow = index >= 0 && index < rows.size() ? rows.get(index) : null;
            touchSeg = null;
            if (touchRow != null) {
                long t = start + (long) (touchX / getWidth() * (end - start));
                for (Segment s : touchRow.segments) {
                    if (s.color != 0 && t >= s.start && t < s.end) touchSeg = s;
                }
            }
            invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            touchSeg = null;
            invalidate();
        }
        return true;
    }
}
