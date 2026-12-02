package io.homeassistant.legacy.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;

/**
 * The tile of the frontend (ha-tile-container + ha-tile-icon + ha-tile-info), drawn on a single canvas:
 * a colored icon (with a round background when the icon is touchable), a primary and a secondary line,
 * horizontal or vertical. Used by the tile, area and summary cards.
 */
public final class TileView extends View {
    public interface OnTileAction {
        void onTap();

        void onIconTap();

        void onHold();
    }

    private static final float ICON_BOX = 36, ICON_SIZE = 24;

    private final TextPaint primaryPaint = Draw.textPaint(14, Theme.textPrimary, true);
    private final TextPaint secondaryPaint = Draw.textPaint(12, Theme.textSecondary, false);
    private final Paint iconPaint = Mdi.paint();
    private final Paint fill = Draw.fill(0);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final GestureDetector gestures;

    private String icon = "mdi:help-circle-outline";
    private String primary = "", secondary;
    private int color = Theme.stateIcon;
    private android.animation.ValueAnimator colorAnim;
    private int animTarget;
    private boolean iconInteractive;
    private boolean vertical;
    private boolean warningBadge;
    private Bitmap picture;
    private boolean pressed;
    private boolean iconPressed;
    private OnTileAction listener;
    private StaticLayout primaryLayout;
    private int layoutWidth = -1;

    public TileView(Context c) {
        super(c);
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (listener == null) return false;
                if (iconInteractive && inIcon(e.getX(), e.getY())) listener.onIconTap();
                else listener.onTap();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (listener != null) listener.onHold();
            }
        });
        gestures.setIsLongpressEnabled(true);
    }

    public void setListener(OnTileAction l) {
        listener = l;
    }

    public void setVertical(boolean v) {
        if (vertical == v) return;
        vertical = v;
        layoutWidth = -1;
        requestLayout();
    }

    public void set(String icon, int color, String primary, String secondary, boolean iconInteractive,
                    boolean warning) {
        boolean relayout = !TextUtils.equals(this.primary, primary)
                || (this.secondary == null) != (secondary == null);
        this.icon = icon;
        setColorAnimated(color);
        this.primary = primary == null ? "" : primary;
        this.secondary = secondary;
        this.iconInteractive = iconInteractive;
        this.warningBadge = warning;
        if (relayout) {
            layoutWidth = -1;
            requestLayout();
        }
        invalidate();
    }

    /** State changes fade the icon color, like the frontend's tile transitions. */
    private void setColorAnimated(final int target) {
        if (colorAnim != null ? target == animTarget : target == color) return;
        android.animation.ValueAnimator running = colorAnim;
        colorAnim = null;
        // Cancelling calls onAnimationEnd, which ignores animators that are no longer current.
        if (running != null) running.cancel();
        if (getWindowToken() == null || getVisibility() != VISIBLE) {
            color = target;
            return;
        }
        final int from = color;
        animTarget = target;
        colorAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        colorAnim.setDuration(250);
        colorAnim.addUpdateListener(a -> {
            color = Draw.blendColor(from, target, (Float) a.getAnimatedValue());
            invalidate();
        });
        colorAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                if (colorAnim != a) return;
                color = target;
                colorAnim = null;
            }
        });
        colorAnim.start();
    }

    /** A round picture shown instead of the icon (entity_picture), or null. */
    public void setPicture(Bitmap b) {
        picture = b;
        invalidate();
    }

    private float pad() {
        return Theme.dpf(10);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h;
        if (vertical) {
            ensureLayout(w);
            float textH = primaryLayout == null ? 0 : primaryLayout.getHeight();
            if (secondary != null) textH += Theme.dpf(16);
            h = Math.round(pad() * 2 + Theme.dpf(ICON_BOX) + Theme.dpf(6) + textH);
            h = Math.max(h, Theme.dp(2 * Theme.TILE_HEIGHT + Theme.CARD_GAP));
        } else {
            h = Theme.dp(Theme.TILE_HEIGHT);
        }
        int mode = MeasureSpec.getMode(hSpec);
        if (mode == MeasureSpec.EXACTLY) h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
    }

    private void ensureLayout(int width) {
        if (width == layoutWidth && primaryLayout != null) return;
        layoutWidth = width;
        int textWidth = Math.max(1, Math.round(width - 2 * pad()));
        if (vertical) {
            // Two lines at most, centered (the "twoline" area cards).
            StaticLayout full = new StaticLayout(primary, primaryPaint, textWidth, Layout.Alignment.ALIGN_CENTER,
                    1f, 0f, false);
            if (full.getLineCount() > 2) {
                int end = full.getLineEnd(1);
                String two = primary.substring(0, Math.max(0, end - 1)).trim() + "…";
                full = new StaticLayout(two, primaryPaint, textWidth, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false);
            }
            primaryLayout = full;
        } else {
            primaryLayout = null;
        }
    }

    private boolean inIcon(float x, float y) {
        float box = Theme.dpf(ICON_BOX) + Theme.dpf(8);
        float cx = iconCx(), cy = iconCy();
        return Math.abs(x - cx) < box / 2 && Math.abs(y - cy) < box / 2;
    }

    private float iconCx() {
        return vertical ? getWidth() / 2f : pad() + Theme.dpf(ICON_BOX) / 2f;
    }

    private float iconCy() {
        if (!vertical) return getHeight() / 2f;
        float textH = primaryLayout == null ? 0 : primaryLayout.getHeight();
        if (secondary != null) textH += Theme.dpf(16);
        float content = Theme.dpf(ICON_BOX) + Theme.dpf(6) + textH;
        return (getHeight() - content) / 2f + Theme.dpf(ICON_BOX) / 2f;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        ensureLayout(w);
        if (pressed && !iconPressed) {
            fill.setColor(Theme.rippleColor);
            rect.set(0, 0, w, h);
            c.drawRoundRect(rect, Theme.dpf(Theme.CARD_RADIUS), Theme.dpf(Theme.CARD_RADIUS), fill);
        }
        float cx = iconCx(), cy = iconCy();
        float r = Theme.dpf(ICON_BOX) / 2f;
        if (picture != null) {
            drawPicture(c, cx, cy, r);
        } else {
            if (iconInteractive) {
                fill.setColor(Theme.alpha(color, iconPressed ? 0.35f : 0.2f));
                c.drawCircle(cx, cy, r, fill);
            }
            Mdi.draw(c, Mdi.glyph(icon), cx, cy, Theme.dpf(ICON_SIZE), color, iconPaint);
        }
        if (warningBadge) {
            float br = Theme.dpf(8);
            float bx = cx + r * 0.75f, by = cy - r * 0.75f;
            fill.setColor(Theme.ORANGE);
            c.drawCircle(bx, by, br, fill);
            Mdi.draw(c, Mdi.glyph("mdi:exclamation-thick"), bx, by, Theme.dpf(12), 0xFFFFFFFF, iconPaint);
        }
        if (vertical) {
            float top = cy + r + Theme.dpf(6);
            if (primaryLayout != null) {
                c.save();
                c.translate(pad(), top);
                primaryLayout.draw(c);
                c.restore();
                top += primaryLayout.getHeight();
            }
            if (secondary != null) {
                String s = Draw.ellipsize(secondary, secondaryPaint, w - 2 * pad());
                float tw = secondaryPaint.measureText(s);
                c.drawText(s, (w - tw) / 2f, top - secondaryPaint.ascent(), secondaryPaint);
            }
        } else {
            float left = pad() + Theme.dpf(ICON_BOX) + Theme.dpf(10);
            float avail = w - left - pad();
            String p = Draw.ellipsize(primary, primaryPaint, avail);
            if (secondary == null) {
                c.drawText(p, left, Draw.baseline(primaryPaint, h / 2f), primaryPaint);
            } else {
                float gap = Theme.dpf(1);
                float ph = primaryPaint.descent() - primaryPaint.ascent();
                float sh = secondaryPaint.descent() - secondaryPaint.ascent();
                float top = (h - ph - sh - gap) / 2f;
                c.drawText(p, left, top - primaryPaint.ascent(), primaryPaint);
                c.drawText(Draw.ellipsize(secondary, secondaryPaint, avail), left,
                        top + ph + gap - secondaryPaint.ascent(), secondaryPaint);
            }
        }
    }

    private final Matrix matrix = new Matrix();

    private void drawPicture(Canvas c, float cx, float cy, float r) {
        BitmapShader shader = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = 2 * r / Math.min(picture.getWidth(), picture.getHeight());
        matrix.setScale(scale, scale);
        matrix.postTranslate(cx - picture.getWidth() * scale / 2f, cy - picture.getHeight() * scale / 2f);
        shader.setLocalMatrix(matrix);
        bitmapPaint.setShader(shader);
        c.drawCircle(cx, cy, r, bitmapPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (listener == null) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                iconPressed = iconInteractive && inIcon(ev.getX(), ev.getY());
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                iconPressed = false;
                invalidate();
                break;
            default:
                break;
        }
        gestures.onTouchEvent(ev);
        return true;
    }
}
