package io.homeassistant.legacy.ui.widget;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;

import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/** Shared drawing routines for the custom views. */
public final class Draw {
    private static final RectF rect = new RectF();

    private Draw() {
    }

    public static TextPaint textPaint(float sp, int color, boolean medium) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTextSize(Theme.sp(sp));
        p.setColor(color);
        p.setTypeface(medium ? Ui.MEDIUM : Ui.REGULAR);
        return p;
    }

    public static Paint fill(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        return p;
    }

    public static String ellipsize(String s, TextPaint p, float width) {
        if (s == null) return "";
        if (width <= 0) return "";
        if (p.measureText(s) <= width) return s;
        return TextUtils.ellipsize(s, p, width, TextUtils.TruncateAt.END).toString();
    }

    /** Baseline to vertically center a single line of text on cy. */
    public static float baseline(Paint p, float cy) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return cy - (fm.ascent + fm.descent) / 2f;
    }

    /**
     * Material switch like ha-switch: 36x14dp track, 20dp thumb.
     *
     * @param progress 0 = off, 1 = on (animated in between)
     */
    public static void switchControl(Canvas c, float cx, float cy, float progress, boolean enabled, Paint p) {
        float trackW = Theme.dpf(34), trackH = Theme.dpf(14);
        float thumbR = Theme.dpf(10);
        int onColor = Theme.primary;
        int trackColor = blendColor(Theme.switchTrackOff, Theme.alpha(onColor, 0.5f), progress);
        int thumbColor = blendColor(Theme.switchThumbOff, onColor, progress);
        if (!enabled) {
            trackColor = Theme.alpha(Theme.switchTrackOff, 0.3f);
            thumbColor = Theme.dark ? 0xFF424242 : 0xFFBDBDBD;
        } else if (progress < 0.5f) {
            trackColor = Theme.alpha(Theme.switchTrackOff, 0.5f);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(trackColor);
        rect.set(cx - trackW / 2, cy - trackH / 2, cx + trackW / 2, cy + trackH / 2);
        c.drawRoundRect(rect, trackH / 2, trackH / 2, p);
        float tx = cx - trackW / 2 + thumbR - Theme.dpf(3) + progress * (trackW - 2 * thumbR + Theme.dpf(6));
        // Cheap shadow: a translucent circle slightly below the thumb.
        p.setColor(0x33000000);
        c.drawCircle(tx, cy + Theme.dpf(1), thumbR + Theme.dpf(0.5f), p);
        p.setColor(thumbColor);
        c.drawCircle(tx, cy, thumbR, p);
    }

    public static int blendColor(int from, int to, float t) {
        if (t <= 0) return from;
        if (t >= 1) return to;
        int a = (int) (((from >>> 24) & 0xFF) * (1 - t) + ((to >>> 24) & 0xFF) * t);
        int r = (int) (((from >> 16) & 0xFF) * (1 - t) + ((to >> 16) & 0xFF) * t);
        int g = (int) (((from >> 8) & 0xFF) * (1 - t) + ((to >> 8) & 0xFF) * t);
        int b = (int) ((from & 0xFF) * (1 - t) + (to & 0xFF) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static void roundRect(Canvas c, float l, float t, float r, float b, float radius, Paint p) {
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, radius, radius, p);
    }
}
