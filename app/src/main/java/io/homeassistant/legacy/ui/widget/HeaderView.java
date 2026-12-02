package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;

/** Card header: title, optional icon and optional "toggle all" switch. */
public final class HeaderView extends View {
    private final TextPaint titlePaint = Draw.textPaint(Theme.CARD_TITLE_SP, Theme.textPrimary, false);
    private final Paint iconPaint = Mdi.paint();
    private final Paint fill = Draw.fill(0);
    private final String title;
    private final String glyph;
    private String drawTitle;
    private boolean hasToggle;
    private boolean toggleOn;
    private Runnable onToggle;

    public HeaderView(Context c, String title, String icon) {
        super(c);
        this.title = title == null ? "" : title;
        this.glyph = icon == null ? null : Mdi.glyph(icon);
    }

    public void setToggle(boolean on, Runnable onToggle) {
        hasToggle = true;
        toggleOn = on;
        this.onToggle = onToggle;
        invalidate();
    }

    public void setToggleState(boolean on) {
        if (toggleOn != on) {
            toggleOn = on;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Theme.dp(48));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        drawTitle = null;
    }

    @Override
    protected void onDraw(Canvas c) {
        float pad = Theme.dpf(Theme.CARD_PADDING);
        float cy = getHeight() / 2f + Theme.dpf(2);
        float x = pad;
        if (glyph != null) {
            Mdi.draw(c, glyph, x + Theme.dpf(12), cy, Theme.dpf(24), Theme.stateIcon, iconPaint);
            x += Theme.dpf(36);
        }
        if (drawTitle == null) {
            float avail = getWidth() - x - pad - (hasToggle ? Theme.dpf(48) : 0);
            drawTitle = Draw.ellipsize(title, titlePaint, avail);
        }
        titlePaint.setColor(Theme.textPrimary);
        c.drawText(drawTitle, x, Draw.baseline(titlePaint, cy), titlePaint);
        if (hasToggle) {
            Draw.switchControl(c, getWidth() - pad - Theme.dpf(18), cy, toggleOn ? 1 : 0, true, fill);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!hasToggle) return false;
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            return ev.getX() > getWidth() - Theme.dpf(64);
        }
        if (ev.getAction() == MotionEvent.ACTION_UP && ev.getX() > getWidth() - Theme.dpf(64)) {
            toggleOn = !toggleOn;
            invalidate();
            playSoundEffect(android.view.SoundEffectConstants.CLICK);
            if (onToggle != null) onToggle.run();
        }
        return true;
    }
}
