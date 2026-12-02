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

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.ui.ImageLoader;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.util.J;

/**
 * The user badge (ha-user-badge): the picture of the person linked to the user, or their initials in a
 * colored circle.
 */
public final class AvatarView extends View {
    private final Paint circle = Draw.fill(Theme.primary);
    private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text;
    private String initials = "";
    private Bitmap bitmap;

    public AvatarView(Context c, float textSp) {
        super(c);
        text = Draw.textPaint(textSp, 0xFFFFFFFF, true);
    }

    /** The current user: their person's picture when there is one. */
    public void setCurrentUser() {
        Hass hass = App.get().hass;
        setName(J.str(hass.user, "name", ""));
        String url = pictureOf(hass, hass.userId());
        if (url != null) {
            final int size = Math.max(Theme.dp(28), getLayoutParams() == null ? 0 : getLayoutParams().width);
            ImageLoader.load(url, size, size, false, this::setBitmap);
        }
    }

    /** The picture of the person linked to a user, or null. */
    public static String pictureOf(Hass hass, String userId) {
        if (userId == null) return null;
        for (Entity e : hass.states.ofDomain("person")) {
            if (userId.equals(e.attr("user_id"))) return e.attr("entity_picture");
        }
        return null;
    }

    public void setName(String name) {
        StringBuilder b = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && b.length() < 2) b.append(Character.toUpperCase(part.charAt(0)));
        }
        initials = b.toString();
        invalidate();
    }

    public void setBitmap(Bitmap b) {
        bitmap = b;
        if (b != null) {
            BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            picture.setShader(s);
        }
        updateMatrix();
        invalidate();
    }

    private void updateMatrix() {
        if (bitmap == null || getWidth() == 0) return;
        float size = Math.min(getWidth(), getHeight());
        float scale = size / Math.min(bitmap.getWidth(), bitmap.getHeight());
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate((getWidth() - bitmap.getWidth() * scale) / 2f, (getHeight() - bitmap.getHeight() * scale) / 2f);
        picture.getShader().setLocalMatrix(m);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        updateMatrix();
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
        if (bitmap != null) {
            c.drawCircle(cx, cy, r, picture);
            return;
        }
        c.drawCircle(cx, cy, r, circle);
        c.drawText(initials, cx - text.measureText(initials) / 2f, Draw.baseline(text, cy), text);
    }
}
