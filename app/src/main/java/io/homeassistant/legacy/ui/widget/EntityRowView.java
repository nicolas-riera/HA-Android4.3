package io.homeassistant.legacy.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;

/**
 * One row of an entities card, drawn in a single view: state badge, name, secondary info and a trailing
 * control (state text, switch, text button, icon buttons, slider or select).
 */
public final class EntityRowView extends View {
    public static final int TRAIL_NONE = 0, TRAIL_TEXT = 1, TRAIL_SWITCH = 2, TRAIL_BUTTON = 3, TRAIL_ICONS = 4,
            TRAIL_SLIDER = 5, TRAIL_SELECT = 6;

    public interface Listener {
        void onRowClick(EntityRowView row);

        boolean onRowLongClick(EntityRowView row);

        /** Switch toggled, text button pressed (index 0) or icon button pressed (its index). */
        void onTrailing(EntityRowView row, int index);

        /** Slider released at a value. */
        void onSlider(EntityRowView row, double value);
    }

    private static final int ROW_HEIGHT_DP = Theme.ROW_HEIGHT;

    private final TextPaint namePaint = Draw.textPaint(14, Theme.textPrimary, false);
    private final TextPaint secondaryPaint = Draw.textPaint(12, Theme.textSecondary, false);
    private final TextPaint statePaint = Draw.textPaint(14, Theme.textPrimary, false);
    private final TextPaint buttonPaint = Draw.textPaint(14, Theme.primary, true);
    private final Paint iconPaint = Mdi.paint();
    private final Paint fill = Draw.fill(0);
    private final Paint picturePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private Listener listener;
    private String glyph;
    private int iconColor = Theme.stateIcon;
    private Bitmap picture;
    private String name = "";
    private String secondary;
    private int trailing = TRAIL_NONE;
    private String trailingText;
    private String[] trailingIcons;
    private boolean[] iconsEnabled;
    private boolean switchOn;
    private float switchProgress;
    private boolean enabled = true;
    private double sliderMin, sliderMax = 100, sliderStep = 1, sliderValue;
    private boolean dragging;
    private String sliderLabel;
    private boolean clickable = true;

    // Layout cache.
    private String nameDraw = "", secondaryDraw, trailingDraw;
    private float trailingWidth;
    private boolean layoutDirty = true;

    // Touch.
    private int touchRegion = -1; // -1 none, 0 main, 1.. trailing
    private float downX, downY;
    private boolean longPressed;
    private final int touchSlop;
    private ValueAnimator switchAnim;

    public EntityRowView(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setMinimumHeight(Theme.dp(ROW_HEIGHT_DP));
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setRowClickable(boolean c) {
        clickable = c;
    }

    public void setIcon(String icon, int color) {
        String g = Mdi.glyph(icon);
        if (!g.equals(glyph) || color != iconColor) {
            glyph = g;
            iconColor = color;
            invalidate();
        }
    }

    public void setPicture(Bitmap b) {
        if (b == picture) return;
        picture = b;
        if (b != null) {
            BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float size = Theme.dpf(40);
            Matrix m = new Matrix();
            float scale = size / Math.min(b.getWidth(), b.getHeight());
            m.setScale(scale, scale);
            m.postTranslate((size - b.getWidth() * scale) / 2, (size - b.getHeight() * scale) / 2);
            s.setLocalMatrix(m);
            picturePaint.setShader(s);
        } else {
            picturePaint.setShader(null);
        }
        invalidate();
    }

    public boolean hasPicture() {
        return picture != null;
    }

    public void setName(String n) {
        if (n == null) n = "";
        if (!n.equals(name)) {
            name = n;
            layoutDirty = true;
            invalidate();
        }
    }

    public void setSecondary(String s) {
        if (s == null ? secondary != null : !s.equals(secondary)) {
            boolean heightChange = (s == null) != (secondary == null);
            secondary = s;
            layoutDirty = true;
            if (heightChange) requestLayout();
            invalidate();
        }
    }

    public void setRowEnabled(boolean e) {
        if (enabled != e) {
            enabled = e;
            invalidate();
        }
    }

    public void setTrailingNone() {
        setTrailing(TRAIL_NONE, null);
    }

    public void setTrailingText(String text) {
        setTrailing(TRAIL_TEXT, text);
    }

    public void setTrailingButton(String label) {
        setTrailing(TRAIL_BUTTON, label);
    }

    public void setTrailingSelect(String value) {
        setTrailing(TRAIL_SELECT, value);
    }

    private void setTrailing(int kind, String text) {
        if (kind != trailing || (text == null ? trailingText != null : !text.equals(trailingText))) {
            trailing = kind;
            trailingText = text;
            layoutDirty = true;
            invalidate();
        }
    }

    public void setTrailingSwitch(boolean on, boolean animate) {
        boolean kindChanged = trailing != TRAIL_SWITCH;
        trailing = TRAIL_SWITCH;
        if (kindChanged) layoutDirty = true;
        if (on == switchOn && !kindChanged) return;
        switchOn = on;
        if (switchAnim != null) switchAnim.cancel();
        if (animate && !kindChanged && getWindowToken() != null) {
            switchAnim = ValueAnimator.ofFloat(switchProgress, on ? 1f : 0f);
            switchAnim.setDuration(120);
            switchAnim.addUpdateListener(a -> {
                switchProgress = (Float) a.getAnimatedValue();
                invalidate();
            });
            switchAnim.start();
        } else {
            switchProgress = on ? 1f : 0f;
            invalidate();
        }
    }

    public void setTrailingIcons(String[] icons, boolean[] enabledIcons) {
        trailing = TRAIL_ICONS;
        String[] glyphs = new String[icons.length];
        for (int i = 0; i < icons.length; i++) glyphs[i] = Mdi.glyph(icons[i]);
        trailingIcons = glyphs;
        iconsEnabled = enabledIcons;
        layoutDirty = true;
        invalidate();
    }

    public void setTrailingSlider(double min, double max, double step, double value, String label) {
        trailing = TRAIL_SLIDER;
        sliderMin = min;
        sliderMax = max <= min ? min + 1 : max;
        sliderStep = step <= 0 ? 1 : step;
        if (!dragging) sliderValue = value;
        sliderLabel = label;
        layoutDirty = true;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = Theme.dp(secondary != null ? ROW_HEIGHT_DP + 8 : ROW_HEIGHT_DP);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        layoutDirty = true;
    }

    private float textLeft() {
        return Theme.dpf(56);
    }

    private void computeLayout() {
        layoutDirty = false;
        float w = contentWidth();
        float right = w;
        switch (trailing) {
            case TRAIL_TEXT:
            case TRAIL_SELECT: {
                String t = trailingText == null ? "" : trailingText;
                float max = (w - textLeft()) * 0.5f;
                float extra = trailing == TRAIL_SELECT ? Theme.dpf(24) : 0;
                trailingDraw = Draw.ellipsize(t, statePaint, max - extra);
                trailingWidth = statePaint.measureText(trailingDraw) + extra;
                break;
            }
            case TRAIL_BUTTON:
                trailingDraw = trailingText == null ? "" : trailingText;
                trailingWidth = buttonPaint.measureText(trailingDraw) + Theme.dpf(16);
                break;
            case TRAIL_SWITCH:
                trailingWidth = Theme.dpf(48);
                break;
            case TRAIL_ICONS:
                trailingWidth = trailingIcons == null ? 0 : trailingIcons.length * Theme.dpf(40);
                break;
            case TRAIL_SLIDER:
                trailingWidth = Math.min((w - textLeft()) * 0.6f, Theme.dpf(200));
                break;
            default:
                trailingWidth = 0;
        }
        float nameWidth = right - trailingWidth - textLeft() - Theme.dpf(trailing == TRAIL_NONE ? 0 : 8);
        nameDraw = Draw.ellipsize(name, namePaint, nameWidth);
        secondaryDraw = secondary == null ? null : Draw.ellipsize(secondary, secondaryPaint, nameWidth);
    }

    /** Width inside the horizontal padding: rows inside cards are inset from the card's edges. */
    private float contentWidth() {
        return getWidth() - getPaddingLeft() - getPaddingRight();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (getPaddingLeft() != 0) {
            c.save();
            c.translate(getPaddingLeft(), 0);
            drawContent(c);
            c.restore();
        } else {
            drawContent(c);
        }
    }

    private void drawContent(Canvas c) {
        if (layoutDirty) computeLayout();
        float h = getHeight();
        float w = contentWidth();
        float cy = h / 2f;

        if (touchRegion == 0 && isPressed()) {
            fill.setColor(Theme.rippleColor);
            Draw.roundRect(c, -Theme.dpf(8), 0, w - trailingWidth, h, Theme.dpf(8), fill);
        }

        // State badge.
        float iconCx = Theme.dpf(20);
        if (picture != null) {
            c.save();
            c.translate(0, cy - Theme.dpf(20));
            c.drawCircle(Theme.dpf(20), Theme.dpf(20), Theme.dpf(20), picturePaint);
            c.restore();
        } else if (glyph != null) {
            Mdi.draw(c, glyph, iconCx, cy, Theme.dpf(24), enabled ? iconColor : Theme.stateUnavailable, iconPaint);
        }

        // Name and secondary info.
        float x = textLeft();
        namePaint.setColor(enabled ? Theme.textPrimary : Theme.textSecondary);
        if (secondaryDraw != null) {
            c.drawText(nameDraw, x, Draw.baseline(namePaint, cy - Theme.dpf(9)), namePaint);
            c.drawText(secondaryDraw, x, Draw.baseline(secondaryPaint, cy + Theme.dpf(10)), secondaryPaint);
        } else {
            c.drawText(nameDraw, x, Draw.baseline(namePaint, cy), namePaint);
        }

        // Trailing control.
        switch (trailing) {
            case TRAIL_TEXT:
                statePaint.setColor(enabled ? Theme.textPrimary : Theme.textSecondary);
                c.drawText(trailingDraw, w - trailingWidth, Draw.baseline(statePaint, cy), statePaint);
                break;
            case TRAIL_SELECT: {
                statePaint.setColor(enabled ? Theme.textPrimary : Theme.textSecondary);
                c.drawText(trailingDraw, w - trailingWidth, Draw.baseline(statePaint, cy), statePaint);
                Mdi.draw(c, Mdi.glyph("mdi:menu-down"), w - Theme.dpf(10), cy, Theme.dpf(24), Theme.textSecondary,
                        iconPaint);
                break;
            }
            case TRAIL_BUTTON: {
                if (touchRegion == 1 && isPressed()) {
                    fill.setColor(Theme.alpha(Theme.primary, 0.15f));
                    Draw.roundRect(c, w - trailingWidth, cy - Theme.dpf(18), w, cy + Theme.dpf(18), Theme.dpf(18), fill);
                }
                buttonPaint.setColor(enabled ? Theme.primary : Theme.textDisabled);
                c.drawText(trailingDraw, w - trailingWidth + Theme.dpf(8), Draw.baseline(buttonPaint, cy), buttonPaint);
                break;
            }
            case TRAIL_SWITCH:
                Draw.switchControl(c, w - Theme.dpf(20), cy, switchProgress, enabled, fill);
                break;
            case TRAIL_ICONS: {
                if (trailingIcons == null) break;
                float size = Theme.dpf(40);
                for (int i = 0; i < trailingIcons.length; i++) {
                    float bx = w - trailingWidth + i * size + size / 2;
                    boolean en = enabled && (iconsEnabled == null || iconsEnabled[i]);
                    if (touchRegion == i + 1 && isPressed()) {
                        fill.setColor(Theme.rippleColor);
                        c.drawCircle(bx, cy, size / 2, fill);
                    }
                    Mdi.draw(c, trailingIcons[i], bx, cy, Theme.dpf(24),
                            en ? Theme.textPrimary : Theme.textDisabled, iconPaint);
                }
                break;
            }
            case TRAIL_SLIDER:
                drawSlider(c, w - trailingWidth, w, cy);
                break;
            default:
                break;
        }
    }

    private float sliderLabelWidth() {
        return sliderLabel == null ? 0 : Theme.dpf(56);
    }

    private void drawSlider(Canvas c, float left, float right, float cy) {
        float labelW = sliderLabelWidth();
        float l = left + Theme.dpf(8), r = right - labelW - Theme.dpf(8);
        float frac = (float) ((sliderValue - sliderMin) / (sliderMax - sliderMin));
        frac = Math.max(0, Math.min(1, frac));
        float tx = l + frac * (r - l);
        fill.setColor(enabled ? Theme.alpha(Theme.primary, 0.3f) : Theme.alpha(Theme.textDisabled, 0.5f));
        Draw.roundRect(c, l, cy - Theme.dpf(2), r, cy + Theme.dpf(2), Theme.dpf(2), fill);
        fill.setColor(enabled ? Theme.primary : Theme.textDisabled);
        Draw.roundRect(c, l, cy - Theme.dpf(2), tx, cy + Theme.dpf(2), Theme.dpf(2), fill);
        c.drawCircle(tx, cy, Theme.dpf(dragging ? 9 : 7), fill);
        if (sliderLabel != null) {
            statePaint.setColor(Theme.textPrimary);
            String label = Draw.ellipsize(sliderLabel, statePaint, labelW);
            c.drawText(label, right - statePaint.measureText(label), Draw.baseline(statePaint, cy), statePaint);
        }
    }

    public double sliderValue() {
        return sliderValue;
    }

    public void setSliderDisplay(String label) {
        sliderLabel = label;
        invalidate();
    }

    // ------------------------------------------------------------------ touch

    private int regionAt(float x) {
        float w = contentWidth();
        if (trailing == TRAIL_NONE || trailing == TRAIL_TEXT || x < w - trailingWidth) return 0;
        if (trailing == TRAIL_ICONS && trailingIcons != null) {
            int i = (int) ((x - (w - trailingWidth)) / Theme.dpf(40));
            return Math.max(0, Math.min(trailingIcons.length - 1, i)) + 1;
        }
        return 1;
    }

    private final Runnable longPress = () -> {
        if (touchRegion == 0 && listener != null && clickable) {
            longPressed = listener.onRowLongClick(this);
            if (longPressed) {
                setPressed(false);
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            }
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX() - getPaddingLeft(), y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                longPressed = false;
                touchRegion = regionAt(x);
                if (touchRegion == 0 && !clickable) {
                    touchRegion = -1;
                    return false;
                }
                if (touchRegion > 0 && !enabled) {
                    touchRegion = -1;
                    return false;
                }
                if (trailing == TRAIL_SLIDER && touchRegion == 1) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    dragging = true;
                    updateSlider(x);
                    return true;
                }
                setPressed(true);
                if (touchRegion == 0) postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    updateSlider(x);
                    return true;
                }
                if (Math.abs(x - downX) > touchSlop || Math.abs(y - downY) > touchSlop) {
                    removeCallbacks(longPress);
                    setPressed(false);
                    touchRegion = -1;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (dragging) {
                    dragging = false;
                    updateSlider(x);
                    if (listener != null) listener.onSlider(this, sliderValue);
                    invalidate();
                    return true;
                }
                if (touchRegion >= 0 && isPressed() && !longPressed && listener != null) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK);
                    if (touchRegion == 0) listener.onRowClick(this);
                    else listener.onTrailing(this, trailing == TRAIL_ICONS ? touchRegion - 1 : 0);
                }
                setPressed(false);
                touchRegion = -1;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (dragging) {
                    dragging = false;
                }
                setPressed(false);
                touchRegion = -1;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void updateSlider(float x) {
        float w = contentWidth();
        float l = w - trailingWidth + Theme.dpf(8), r = w - sliderLabelWidth() - Theme.dpf(8);
        float frac = Math.max(0, Math.min(1, (x - l) / (r - l)));
        double v = sliderMin + frac * (sliderMax - sliderMin);
        v = Math.round((v - sliderMin) / sliderStep) * sliderStep + sliderMin;
        sliderValue = Math.max(sliderMin, Math.min(sliderMax, v));
        if (listener instanceof SliderPreview) ((SliderPreview) listener).onSliderPreview(this, sliderValue);
        invalidate();
    }

    /** Optional: receives slider values while dragging (to update the label). */
    public interface SliderPreview {
        void onSliderPreview(EntityRowView row, double value);
    }
}
