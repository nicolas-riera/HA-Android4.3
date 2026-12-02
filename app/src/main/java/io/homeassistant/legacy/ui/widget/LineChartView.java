package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.ui.Theme;

/**
 * A history line chart (like the frontend's state-history-chart-line): one or more series sharing a unit,
 * time on the x axis, a light grid, an optional min/max band (statistics) and a crosshair with the values
 * under the finger.
 */
public final class LineChartView extends View {
    public interface Formatter {
        String value(double v);

        String time(long t);

        String axisTime(long t, long range);
    }

    public static final class Line {
        public final String name;
        public final int color;
        public final long[] times;
        public final double[] values;
        public final double[] min, max;

        public Line(String name, int color, long[] times, double[] values, double[] min, double[] max) {
            this.name = name;
            this.color = color;
            this.times = times;
            this.values = values;
            this.min = min;
            this.max = max;
        }
    }

    private final List<Line> lines = new ArrayList<>();
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = Draw.fill(0);
    private final Paint gridPaint = Draw.fill(Theme.divider);
    private final TextPaint axisPaint = Draw.textPaint(10, Theme.textSecondary, false);
    private final TextPaint tipPaint = Draw.textPaint(12, Theme.textPrimary, false);
    private final TextPaint tipTitlePaint = Draw.textPaint(12, Theme.textPrimary, true);
    private final Paint tipBg = Draw.fill(0);
    private final RectF r = new RectF();
    private final List<Path> paths = new ArrayList<>();
    private final List<Path> bands = new ArrayList<>();
    private Formatter formatter;
    private long start, end;
    private double yMin, yMax, yStep;
    private float plotLeft, plotRight, plotTop, plotBottom;
    private float touchX = -1;
    private boolean dirty = true;

    public LineChartView(Context c) {
        super(c);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Theme.dpf(1.5f));
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        gridPaint.setStrokeWidth(1);
        tipBg.setColor(Theme.dark ? 0xF0303030 : 0xF0FFFFFF);
    }

    public void setData(List<Line> data, long start, long end, Formatter f) {
        lines.clear();
        lines.addAll(data);
        this.start = start;
        this.end = Math.max(start + 1, end);
        this.formatter = f;
        computeRange();
        dirty = true;
        invalidate();
    }

    private void computeRange() {
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (Line l : lines) {
            for (int i = 0; i < l.values.length; i++) {
                double v = l.values[i];
                double a = l.min != null ? l.min[i] : v, b = l.max != null ? l.max[i] : v;
                if (!Double.isNaN(a)) lo = Math.min(lo, a);
                if (!Double.isNaN(b)) hi = Math.max(hi, b);
            }
        }
        if (lo == Double.POSITIVE_INFINITY) {
            lo = 0;
            hi = 1;
        }
        if (hi - lo < 1e-9) {
            double d = Math.abs(hi) > 1 ? Math.abs(hi) * 0.05 : 1;
            lo -= d;
            hi += d;
        }
        yStep = niceStep((hi - lo) / 4);
        yMin = Math.floor(lo / yStep) * yStep;
        yMax = Math.ceil(hi / yStep) * yStep;
        if (yMax - yMin < yStep) yMax = yMin + yStep;
    }

    private static double niceStep(double raw) {
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double n = raw / mag;
        double nice = n <= 1 ? 1 : n <= 2 ? 2 : n <= 2.5 ? 2.5 : n <= 5 ? 5 : 10;
        return nice * mag;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), Theme.dp(170));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        dirty = true;
    }

    private float x(long t) {
        return plotLeft + (plotRight - plotLeft) * (t - start) / (float) (end - start);
    }

    private float y(double v) {
        return (float) (plotBottom - (plotBottom - plotTop) * (v - yMin) / (yMax - yMin));
    }

    private void layoutPlot() {
        dirty = false;
        float labelW = 0;
        for (double v = yMin; v <= yMax + yStep / 2; v += yStep) {
            labelW = Math.max(labelW, axisPaint.measureText(formatter.value(v)));
        }
        plotLeft = labelW + Theme.dpf(6);
        plotRight = getWidth() - Theme.dpf(4);
        plotTop = Theme.dpf(8);
        plotBottom = getHeight() - Theme.dpf(18);
        paths.clear();
        bands.clear();
        long now = System.currentTimeMillis();
        for (Line l : lines) {
            Path p = new Path();
            boolean pen = false;
            int n = l.times.length;
            boolean stats = l.min != null;
            for (int i = 0; i < n; i++) {
                double v = l.values[i];
                if (Double.isNaN(v)) {
                    pen = false;
                    continue;
                }
                float px = x(Math.max(start, l.times[i])), py = y(v);
                if (!pen) {
                    p.moveTo(px, py);
                    pen = true;
                } else if (!stats) {
                    // A state holds until the next change: draw steps.
                    p.lineTo(px, p.isEmpty() ? py : lastY);
                    p.lineTo(px, py);
                } else {
                    p.lineTo(px, py);
                }
                lastY = py;
                if (i == n - 1 && !stats) p.lineTo(x(Math.min(end, now)), py);
            }
            paths.add(p);
            if (stats && l.min != null) {
                Path b = new Path();
                boolean started = false;
                for (int i = 0; i < n; i++) {
                    if (Double.isNaN(l.max[i])) continue;
                    float px = x(l.times[i]);
                    if (!started) b.moveTo(px, y(l.max[i]));
                    else b.lineTo(px, y(l.max[i]));
                    started = true;
                }
                for (int i = n - 1; i >= 0; i--) {
                    if (Double.isNaN(l.min[i])) continue;
                    b.lineTo(x(l.times[i]), y(l.min[i]));
                }
                if (started) b.close();
                bands.add(b);
            } else {
                bands.add(null);
            }
        }
    }

    private float lastY;

    @Override
    protected void onDraw(Canvas c) {
        if (formatter == null) return;
        if (dirty) layoutPlot();
        // Horizontal grid and value labels.
        for (double v = yMin; v <= yMax + yStep / 2; v += yStep) {
            float py = y(v);
            c.drawLine(plotLeft, py, plotRight, py, gridPaint);
            String s = formatter.value(v);
            c.drawText(s, plotLeft - Theme.dpf(4) - axisPaint.measureText(s), py - axisPaint.ascent() / 2.5f,
                    axisPaint);
        }
        // Time labels.
        long range = end - start;
        int ticks = 4;
        for (int i = 0; i <= ticks; i++) {
            long t = start + range * i / ticks;
            String s = formatter.axisTime(t, range);
            float tw = axisPaint.measureText(s);
            float px = x(t) - tw / 2;
            px = Math.max(plotLeft, Math.min(plotRight - tw, px));
            c.drawText(s, px, getHeight() - Theme.dpf(4), axisPaint);
        }
        c.save();
        c.clipRect(plotLeft, 0, plotRight, plotBottom + 1);
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            Path band = bands.get(i);
            if (band != null) {
                fillPaint.setColor(Theme.alpha(l.color, 0.18f));
                c.drawPath(band, fillPaint);
            }
            linePaint.setColor(l.color);
            c.drawPath(paths.get(i), linePaint);
        }
        c.restore();
        if (touchX >= 0) drawTip(c);
    }

    private void drawTip(Canvas c) {
        long t = start + (long) ((touchX - plotLeft) / (plotRight - plotLeft) * (end - start));
        c.drawLine(touchX, plotTop, touchX, plotBottom, axisPaint);
        List<String> rows = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        for (Line l : lines) {
            int idx = indexAt(l.times, t);
            if (idx < 0 || Double.isNaN(l.values[idx])) continue;
            rows.add((lines.size() > 1 ? l.name + " : " : "") + formatter.value(l.values[idx]));
            colors.add(l.color);
            fillPaint.setColor(l.color);
            c.drawCircle(touchX, y(l.values[idx]), Theme.dpf(3.5f), fillPaint);
        }
        String title = formatter.time(t);
        float w = tipTitlePaint.measureText(title);
        for (String s : rows) w = Math.max(w, tipPaint.measureText(s) + Theme.dpf(14));
        float lh = Theme.dpf(16), pad = Theme.dpf(8);
        float h = pad * 2 + lh * (1 + rows.size());
        float left = touchX + Theme.dpf(10);
        if (left + w + pad * 2 > getWidth()) left = touchX - Theme.dpf(10) - w - pad * 2;
        left = Math.max(0, left);
        r.set(left, plotTop, left + w + pad * 2, plotTop + h);
        c.drawRoundRect(r, Theme.dpf(6), Theme.dpf(6), tipBg);
        float baseline = plotTop + pad - tipTitlePaint.ascent();
        c.drawText(title, left + pad, baseline, tipTitlePaint);
        for (int i = 0; i < rows.size(); i++) {
            baseline += lh;
            fillPaint.setColor(colors.get(i));
            c.drawCircle(left + pad + Theme.dpf(4), baseline + tipPaint.ascent() / 2.8f, Theme.dpf(4), fillPaint);
            c.drawText(rows.get(i), left + pad + Theme.dpf(14), baseline, tipPaint);
        }
    }

    /** Index of the last point at or before t. */
    private static int indexAt(long[] times, long t) {
        int lo = 0, hi = times.length - 1, res = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= t) {
                res = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return res;
    }

    private float downX, downY;

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                touchX = clampX(ev.getX());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                // Horizontal moves explore the chart; vertical ones scroll the page.
                if (Math.abs(ev.getX() - downX) > Math.abs(ev.getY() - downY)) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                touchX = clampX(ev.getX());
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                // The tooltip stays until the next touch, to be read without a finger in the way.
                return true;
            case MotionEvent.ACTION_CANCEL:
                touchX = -1;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private float clampX(float x) {
        return Math.max(plotLeft, Math.min(plotRight, x));
    }
}
