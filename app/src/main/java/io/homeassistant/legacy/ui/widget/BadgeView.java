package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;

import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;

/** Entity badge (pill): icon or picture, optional name above the state. */
public final class BadgeView extends View {
    private static final float HEIGHT = 32, ICON = 16, MAX_WIDTH = 200;
    private final TextPaint namePaint = Draw.textPaint(10, Theme.textSecondary, true);
    private final TextPaint statePaint = Draw.textPaint(12, Theme.textPrimary, true);
    private final Paint iconPaint = Mdi.paint();
    private final Paint bg = Draw.fill(0);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint picPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private String name, state, glyph;
    private int color = Theme.stateIcon;
    private boolean hasPicture;
    private boolean pressed;

    public BadgeView(Context c) {
        super(c);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Math.max(1, Theme.dpf(1)));
        setClickable(true);
    }

    public void set(String name, String icon, int color, String state) {
        this.name = name == null || name.isEmpty() ? null : name;
        this.state = state == null || state.isEmpty() ? null : state;
        this.glyph = icon == null ? null : Mdi.glyph(icon);
        this.color = color;
        requestLayout();
        invalidate();
    }

    public void setPicture(Bitmap b) {
        hasPicture = b != null;
        if (b != null) {
            float size = Theme.dpf(HEIGHT - 8);
            BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            float scale = size / Math.min(b.getWidth(), b.getHeight());
            m.setScale(scale, scale);
            s.setLocalMatrix(m);
            picPaint.setShader(s);
        }
        invalidate();
    }

    private float textWidth() {
        float w = 0;
        if (name != null) w = namePaint.measureText(name);
        if (state != null) w = Math.max(w, statePaint.measureText(state));
        return w;
    }

    @Override
    protected void onMeasure(int w, int h) {
        boolean icon = glyph != null || hasPicture;
        float tw = textWidth();
        float width = Theme.dpf(icon ? 8 + 24 : 12) + (tw > 0 ? tw + Theme.dpf(icon ? 8 : 0) + Theme.dpf(4) : 0);
        if (!icon && tw > 0) width = tw + Theme.dpf(24);
        if (tw == 0) width = Theme.dpf(HEIGHT);
        width = Math.min(width, Theme.dpf(MAX_WIDTH));
        setMeasuredDimension(Math.round(width), Theme.dp(HEIGHT));
    }

    @Override
    public void setPressed(boolean p) {
        super.setPressed(p);
        if (p != pressed) {
            pressed = p;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float r = h / 2;
        rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        bg.setColor(pressed ? Draw.blendColor(Theme.card, Theme.textPrimary, 0.12f) : Theme.card);
        c.drawRoundRect(rect, r, r, bg);
        border.setColor(Theme.divider);
        c.drawRoundRect(rect, r, r, border);
        boolean icon = glyph != null || hasPicture;
        float x;
        if (icon) {
            float icx = Theme.dpf(4) + Theme.dpf(12);
            if (hasPicture) {
                float pr = Theme.dpf(HEIGHT - 8) / 2;
                c.save();
                c.translate(Theme.dpf(4), (h - pr * 2) / 2);
                c.drawCircle(pr, pr, pr, picPaint);
                c.restore();
            } else {
                Mdi.draw(c, glyph, icx, h / 2, Theme.dpf(ICON), color, iconPaint);
            }
            x = Theme.dpf(4 + 24 + 4);
        } else {
            x = Theme.dpf(12);
        }
        float avail = w - x - Theme.dpf(icon ? 12 : 12);
        if (avail <= 0) return;
        namePaint.setColor(Theme.textSecondary);
        statePaint.setColor(Theme.textPrimary);
        if (name != null && state != null) {
            c.drawText(Draw.ellipsize(name, namePaint, avail), x, Draw.baseline(namePaint, h / 2 - Theme.dpf(6)),
                    namePaint);
            c.drawText(Draw.ellipsize(state, statePaint, avail), x, Draw.baseline(statePaint, h / 2 + Theme.dpf(6)),
                    statePaint);
        } else {
            String s = state != null ? state : name;
            if (s != null) c.drawText(Draw.ellipsize(s, statePaint, avail), x, Draw.baseline(statePaint, h / 2),
                    statePaint);
        }
    }
}
