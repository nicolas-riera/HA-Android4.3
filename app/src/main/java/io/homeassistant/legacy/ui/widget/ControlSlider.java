package io.homeassistant.legacy.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import io.homeassistant.legacy.ui.Theme;

/**
 * A large horizontal slider like the frontend's ha-control-slider: a rounded track that is either filled up
 * to the value with a color (brightness, position) or painted with a gradient (hue, color temperature), with
 * a small handle. Values are 0..1; external changes are animated.
 */
public final class ControlSlider extends View {
    public interface Listener {
        /** While dragging. */
        void onPreview(float value);

        /** Released. */
        void onChange(float value);
    }

    private final Paint track = Draw.fill(0);
    private final Paint handle = Draw.fill(0xFFFFFFFF);
    private final Paint handleShadow = Draw.fill(0x55000000);
    private final RectF r = new RectF();
    private int[] gradient;
    private int color = Theme.AMBER;
    private float value;
    private boolean dragging;
    private boolean sliderEnabled = true;
    private Listener listener;
    private ValueAnimator anim;
    private float downX;
    private boolean moved;
    /** After a release, the value is kept until the server reports a close one (or a few seconds pass). */
    private float held;
    private long holdUntil;
    private static final long HOLD = 4000;
    private static final float TOLERANCE = 0.04f;

    public ControlSlider(Context c) {
        super(c);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** Fill mode: the track is filled with {@code color} up to the value. */
    public void setColor(int color) {
        if (this.color == color && gradient == null) return;
        this.color = color;
        gradient = null;
        track.setShader(null);
        invalidate();
    }

    /** Gradient mode: the whole track shows these colors, left to right. */
    public void setGradient(int[] colors) {
        gradient = colors;
        track.setShader(null);
        invalidate();
    }

    public void setSliderEnabled(boolean e) {
        if (sliderEnabled == e) return;
        sliderEnabled = e;
        invalidate();
    }

    /** Dragging, or holding a released value that the server has not confirmed yet. */
    public boolean isDragging() {
        return dragging || android.os.SystemClock.uptimeMillis() < holdUntil;
    }

    public void setValue(float v, boolean animate) {
        v = Math.max(0, Math.min(1, v));
        if (dragging) return;
        if (android.os.SystemClock.uptimeMillis() < holdUntil) {
            // Intermediate states (transitions, the previous value) do not move the handle back.
            if (Math.abs(v - held) > TOLERANCE) return;
            holdUntil = 0;
        }
        if (anim != null) anim.cancel();
        if (!animate || getWindowToken() == null || Math.abs(v - value) < 0.002f) {
            value = v;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(value, v);
        anim.setDuration(260);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> {
            value = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        track.setShader(null);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float radius = Theme.dpf(12);
        r.set(0, 0, w, h);
        int saved = sliderEnabled ? -1 : c.saveLayerAlpha(r, 110, Canvas.ALL_SAVE_FLAG);
        float x = w * value;
        float hw = Theme.dpf(2);
        float inset = Theme.dpf(8);
        if (gradient != null) {
            if (track.getShader() == null) {
                track.setShader(new LinearGradient(0, 0, w, 0, gradient, null, Shader.TileMode.CLAMP));
            }
            // The paint's alpha also applies to the shader.
            track.setColor(0xFF000000);
            c.drawRoundRect(r, radius, radius, track);
        } else {
            track.setColor(Theme.alpha(color, 0.2f));
            c.drawRoundRect(r, radius, radius, track);
            if (value > 0) {
                c.save();
                // The fill keeps a minimum width so the handle always sits on it.
                c.clipRect(0, 0, Math.max(x, inset * 2 + hw * 2), h);
                track.setColor(color);
                c.drawRoundRect(r, radius, radius, track);
                c.restore();
            }
        }
        // Handle: a short rounded bar.
        float hx = gradient != null ? Math.max(inset, Math.min(w - inset, x))
                : Math.max(inset + hw, Math.min(w - inset, x - inset));
        float top = h * 0.25f, bottom = h * 0.75f;
        if (gradient != null) {
            r.set(hx - hw * 2 - 1, top - 1, hx + hw * 2 + 1, bottom + 1);
            c.drawRoundRect(r, hw * 2, hw * 2, handleShadow);
            r.set(hx - hw * 2, top, hx + hw * 2, bottom);
        } else {
            r.set(hx - hw, top, hx + hw, bottom);
        }
        c.drawRoundRect(r, hw * 2, hw * 2, handle);
        if (saved >= 0) c.restoreToCount(saved);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!sliderEnabled) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (anim != null) anim.cancel();
                downX = ev.getX();
                moved = false;
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!moved && Math.abs(ev.getX() - downX) < Theme.dp(4)) return true;
                moved = true;
                value = clamp(ev.getX());
                invalidate();
                if (listener != null) listener.onPreview(value);
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false;
                value = clamp(ev.getX());
                held = value;
                holdUntil = android.os.SystemClock.uptimeMillis() + HOLD;
                invalidate();
                if (listener != null) {
                    listener.onPreview(value);
                    listener.onChange(value);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private float clamp(float x) {
        return Math.max(0, Math.min(1, x / Math.max(1, getWidth())));
    }
}
