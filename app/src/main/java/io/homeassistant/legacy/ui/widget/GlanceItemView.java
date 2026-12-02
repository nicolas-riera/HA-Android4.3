package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;

import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/** Vertical item: optional name, icon (or picture), optional state. Used by glance cards and buttons rows. */
public final class GlanceItemView extends View {
    private final TextPaint namePaint = Draw.textPaint(Theme.SMALL_SP, Theme.textSecondary, false);
    private final TextPaint statePaint = Draw.textPaint(Theme.SMALL_SP, Theme.textPrimary, false);
    private final Paint iconPaint = Mdi.paint();
    private final Paint fill = Draw.fill(0);
    private final Paint picturePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private String name, state, glyph;
    private String nameDraw, stateDraw;
    private int iconColor = Theme.stateIcon;
    private boolean showName = true, showState = true, showIcon = true;
    private float iconSize = 24;
    private Bitmap picture;

    public GlanceItemView(Context c) {
        super(c);
        setBackgroundDrawable(Ui.pressable(new android.graphics.drawable.ColorDrawable(0),
                Ui.round(Theme.rippleColor, 8)));
    }

    public void setShow(boolean name, boolean icon, boolean state) {
        showName = name;
        showIcon = icon;
        showState = state;
        requestLayout();
    }

    public void setIconSize(float dp) {
        iconSize = dp;
        requestLayout();
    }

    public void set(String name, String icon, int color, String state) {
        String g = icon == null ? null : Mdi.glyph(icon);
        boolean changed = !eq(name, this.name) || !eq(state, this.state) || !eq(g, glyph) || color != iconColor;
        if (!changed) return;
        this.name = name;
        this.state = state;
        this.glyph = g;
        this.iconColor = color;
        nameDraw = null;
        invalidate();
    }

    public void setPicture(Bitmap b) {
        picture = b;
        if (b != null) {
            float size = Theme.dpf(iconSize + 8);
            BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            float scale = size / Math.min(b.getWidth(), b.getHeight());
            m.setScale(scale, scale);
            s.setLocalMatrix(m);
            picturePaint.setShader(s);
        }
        invalidate();
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override
    protected void onMeasure(int w, int h) {
        int height = Theme.dp(8);
        if (showName) height += Theme.dp(18);
        if (showIcon) height += Theme.dp(iconSize + 12);
        if (showState) height += Theme.dp(18);
        setMeasuredDimension(MeasureSpec.getSize(w), height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        nameDraw = null;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float avail = w - Theme.dpf(4);
        if (nameDraw == null) {
            nameDraw = Draw.ellipsize(name, namePaint, avail);
            stateDraw = Draw.ellipsize(state, statePaint, avail);
        }
        float y = Theme.dpf(4);
        float cx = w / 2;
        namePaint.setColor(Theme.textSecondary);
        statePaint.setColor(Theme.textPrimary);
        if (showName) {
            c.drawText(nameDraw, cx - namePaint.measureText(nameDraw) / 2, Draw.baseline(namePaint, y + Theme.dpf(9)),
                    namePaint);
            y += Theme.dpf(18);
        }
        if (showIcon) {
            float icy = y + Theme.dpf(iconSize + 12) / 2;
            if (picture != null) {
                float r = Theme.dpf(iconSize + 8) / 2;
                c.save();
                c.translate(cx - r, icy - r);
                c.drawCircle(r, r, r, picturePaint);
                c.restore();
            } else if (glyph != null) {
                Mdi.draw(c, glyph, cx, icy, Theme.dpf(iconSize), iconColor, iconPaint);
            }
            y += Theme.dpf(iconSize + 12);
        }
        if (showState && stateDraw != null) {
            c.drawText(stateDraw, cx - statePaint.measureText(stateDraw) / 2,
                    Draw.baseline(statePaint, y + Theme.dpf(9)), statePaint);
        }
    }
}
