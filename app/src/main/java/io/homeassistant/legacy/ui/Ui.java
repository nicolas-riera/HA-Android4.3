package io.homeassistant.legacy.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Programmatic view builders: inflating XML is noticeably slower on the target devices. */
public final class Ui {
    public static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    public static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    /** Roboto Medium (weight 500), bundled: Android 4.x only ships Regular, Bold and Light. */
    public static Typeface MEDIUM = Typeface.DEFAULT;
    public static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    private Ui() {
    }

    public static void initFonts(Context c) {
        try {
            MEDIUM = Typeface.createFromAsset(c.getAssets(), "roboto_medium.ttf");
        } catch (RuntimeException e) {
            MEDIUM = Typeface.DEFAULT_BOLD;
        }
    }

    public static int dp(float v) {
        return Theme.dp(v);
    }

    public static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(true);
        return t;
    }

    public static TextView title(Context c, CharSequence s, float sp) {
        TextView t = text(c, s, sp, Theme.textPrimary);
        t.setTypeface(MEDIUM);
        return t;
    }

    public static TextView singleLine(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    public static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout horizontal(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams lpMargins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    public static FrameLayout.LayoutParams flp(int w, int h, int gravity) {
        return new FrameLayout.LayoutParams(w, h, gravity);
    }

    public static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(Theme.dpf(radiusDp));
        return g;
    }

    public static GradientDrawable round(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = round(color, radiusDp);
        g.setStroke(Math.max(1, Math.round(Theme.dpf(strokeDp))), strokeColor);
        return g;
    }

    /** Card background: rounded, 1px border, like ha-card. */
    public static Drawable cardBackground() {
        return round(Theme.card, Theme.CARD_RADIUS, Theme.cardBorder, 1);
    }

    /** Background with a pressed highlight. */
    public static Drawable pressable(Drawable normal, Drawable pressed) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, pressed);
        s.addState(new int[]{}, normal);
        // Fade the highlight in and out, like the frontend's ripple, instead of switching it on and off.
        s.setEnterFadeDuration(60);
        s.setExitFadeDuration(220);
        return s;
    }

    public static Drawable pressableRect() {
        return pressable(new ColorDrawable(0), new ColorDrawable(Theme.rippleColor));
    }

    public static Drawable pressableRound(int color, float radius) {
        GradientDrawable pressed = round(blend(color, Theme.rippleColor), radius);
        return pressable(round(color, radius), pressed);
    }

    /** Overlays a translucent color on an opaque one. */
    public static int blend(int base, int overlay) {
        float a = ((overlay >>> 24) & 0xFF) / 255f;
        int r = Math.round(((base >> 16) & 0xFF) * (1 - a) + ((overlay >> 16) & 0xFF) * a);
        int g = Math.round(((base >> 8) & 0xFF) * (1 - a) + ((overlay >> 8) & 0xFF) * a);
        int b = Math.round((base & 0xFF) * (1 - a) + (overlay & 0xFF) * a);
        return (base & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** HA style filled button. */
    public static TextView button(Context c, CharSequence label, boolean filled) {
        TextView b = text(c, label, 14, filled ? 0xFFFFFFFF : Theme.primary);
        b.setTypeface(MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setAllCaps(false);
        b.setMinHeight(dp(40));
        b.setPadding(dp(16), dp(8), dp(16), dp(8));
        b.setBackgroundDrawable(filled ? pressableRound(Theme.primary, 20)
                : pressable(round(0, 20), round(Theme.alpha(Theme.primary, 0.15f), 20)));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    public static EditText edit(Context c, CharSequence hint, int inputType) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTextColor(Theme.textPrimary);
        e.setHintTextColor(Theme.textSecondary);
        e.setSingleLine(inputType != (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        e.setInputType(inputType);
        GradientDrawable bg = round(Theme.inputBg, 4);
        bg.setCornerRadii(new float[]{dp(4), dp(4), dp(4), dp(4), 0, 0, 0, 0});
        e.setBackgroundDrawable(new android.graphics.drawable.LayerDrawable(new Drawable[]{bg, underline()}));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    private static Drawable underline() {
        return new BottomLine(Theme.textSecondary);
    }

    /** A 1dp bottom border. */
    private static final class BottomLine extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint();

        BottomLine(int color) {
            p.setColor(color);
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            canvas.drawRect(b.left, b.bottom - Math.max(1, dp(1)), b.right, b.bottom, p);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(Theme.divider);
        v.setLayoutParams(lp(MATCH, 1));
        return v;
    }

    public static void padding(View v, float dp) {
        int p = dp(dp);
        v.setPadding(p, p, p, p);
    }

    /** An icon in a TextView, using the MDI font. */
    public static TextView icon(Context c, String icon, float sizeDp, int color) {
        TextView t = new TextView(c);
        t.setTypeface(Mdi.typeface());
        t.setText(Mdi.glyph(icon));
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, Theme.dpf(sizeDp));
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A round touchable icon button (48dp touch target). */
    public static TextView iconButton(Context c, String icon, int color) {
        TextView t = icon(c, icon, 24, color);
        t.setBackgroundDrawable(pressable(new ColorDrawable(0), round(Theme.rippleColor, 24)));
        t.setClickable(true);
        t.setLayoutParams(lp(dp(48), dp(48)));
        return t;
    }
}
