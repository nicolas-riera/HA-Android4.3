package io.homeassistant.legacy.lovelace.cards;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.StateDisplay;
import io.homeassistant.legacy.ui.ImageLoader;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.ui.widget.Draw;
import io.homeassistant.legacy.ui.widget.TileView;
import io.homeassistant.legacy.util.J;

/**
 * The tile card: icon, name and state; tapping opens the more-info dialog and tapping the icon toggles the
 * entity. Supports the features the generated dashboards use (brightness, cover, target temperature, lock).
 */
public final class TileCard extends Card {
    private final String entityId;
    private TileView tile;
    private LinearLayout root;
    private Slider brightness;
    private TextView targetValue;
    private TextView lockButton;
    private String pictureUrl;

    public TileCard(CardContext ctx, JSONObject config) {
        super(ctx, config);
        entityId = str("entity");
    }

    @Override
    public int gridColumns() {
        return 6;
    }

    @Override
    public int size() {
        return 1;
    }

    /** Icon tap action, with the frontend default (toggle for toggleable domains, else none). */
    private JSONObject iconAction() {
        JSONObject a = config.optJSONObject("icon_tap_action");
        if (a != null) return a;
        return J.obj("action", defaultIconAction(entityId));
    }

    static String defaultIconAction(String entityId) {
        if (entityId == null) return Actions.NONE;
        switch (Entity.domainOf(entityId)) {
            case "fan":
            case "input_boolean":
            case "light":
            case "switch":
            case "group":
            case "automation":
            case "humidifier":
            case "valve":
            case "cover":
            case "lock":
            case "siren":
            case "media_player":
            case "button":
            case "input_button":
            case "scene":
            case "script":
                return Actions.TOGGLE;
            default:
                return Actions.NONE;
        }
    }

    @Override
    protected View build() {
        root = Ui.vertical(context);
        root.setBackgroundDrawable(Ui.cardBackground());
        tile = new TileView(context);
        tile.setVertical(bool("vertical", false));
        tile.setListener(new TileView.OnTileAction() {
            @Override
            public void onTap() {
                Actions.run(ctx, config, "tap_action", entityId, Actions.MORE_INFO);
            }

            @Override
            public void onIconTap() {
                Actions.run(ctx, iconAction(), entityId);
            }

            @Override
            public void onHold() {
                if (config.has("hold_action")) Actions.run(ctx, config, "hold_action", entityId, Actions.NONE);
                else Actions.run(ctx, J.obj("action", Actions.MORE_INFO), entityId);
            }
        });
        root.addView(tile, Ui.lp(Ui.MATCH, Ui.WRAP, 1));
        JSONArray features = config.optJSONArray("features");
        JSONObject feature = features == null ? null : features.optJSONObject(0);
        if (feature != null) addFeature(J.str(feature, "type", ""));
        watch(entityId);
        return root;
    }

    private void addFeature(String type) {
        LinearLayout row = Ui.horizontal(context);
        row.setPadding(Theme.dp(10), 0, Theme.dp(10), Theme.dp(10));
        int h = Theme.dp(36);
        switch (type) {
            case "light-brightness":
                brightness = new Slider(context);
                row.addView(brightness, Ui.lp(Ui.MATCH, h));
                break;
            case "cover-open-close":
                row.addView(featureButton("mdi:arrow-up", () -> service("cover", "open_cover", null)),
                        Ui.lp(0, h, 1));
                LinearLayout.LayoutParams mid = Ui.lp(0, h, 1);
                mid.leftMargin = mid.rightMargin = Theme.dp(6);
                row.addView(featureButton("mdi:stop", () -> service("cover", "stop_cover", null)), mid);
                row.addView(featureButton("mdi:arrow-down", () -> service("cover", "close_cover", null)),
                        Ui.lp(0, h, 1));
                break;
            case "target-temperature":
                row.addView(featureButton("mdi:minus", () -> stepTemperature(-1)), Ui.lp(0, h, 1));
                targetValue = Ui.title(context, "", 14);
                targetValue.setGravity(Gravity.CENTER);
                row.addView(targetValue, Ui.lp(0, h, 1));
                row.addView(featureButton("mdi:plus", () -> stepTemperature(1)), Ui.lp(0, h, 1));
                break;
            case "lock-commands":
                lockButton = featureButton("mdi:lock", () -> Actions.toggle(entityId));
                row.addView(lockButton, Ui.lp(Ui.MATCH, h));
                break;
            default:
                return;
        }
        root.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private TextView featureButton(String icon, Runnable action) {
        TextView b = Ui.icon(context, icon, 20, Theme.textPrimary);
        b.setBackgroundDrawable(Ui.pressableRound(Theme.alpha(Theme.textPrimary, 0.08f), 10));
        b.setClickable(true);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void service(String domain, String service, JSONObject data) {
        JSONObject d = data == null ? new JSONObject() : data;
        J.put(d, "entity_id", entityId);
        hass.client.callService(domain, service, d, null, null);
    }

    private void stepTemperature(int direction) {
        Entity e = entity(entityId);
        double step = e.num("target_temp_step", "°F".equals(format.temperatureUnit()) ? 1 : 0.5);
        double t = e.num("temperature", Double.NaN);
        if (Double.isNaN(t)) return;
        double v = t + direction * step;
        v = Math.max(e.num("min_temp", -100), Math.min(e.num("max_temp", 100), v));
        service("climate", "set_temperature", J.obj("temperature", v));
    }

    @Override
    protected void update(Entity e) {
        if (!e.id.equals(entityId)) return;
        String name = nameOf(config, e);
        String icon = iconOf(config, e);
        int color = color(e);
        String secondary = bool("hide_state", false) ? null : StateDisplay.compute(e, config.opt("state_content"));
        boolean interactive = !Actions.NONE.equals(J.str(iconAction(), "action", Actions.NONE));
        tile.set(icon, color, name, secondary, interactive, e.isUnavailable() && !e.removed);
        if (bool("show_entity_picture", false)) {
            String pic = J.str(e.attributes, "entity_picture_local", J.str(e.attributes, "entity_picture"));
            if (pic != null && !pic.equals(pictureUrl)) {
                pictureUrl = pic;
                int size = Theme.dp(36);
                ImageLoader.load(pic, size, size, false, b -> {
                    if (pic.equals(pictureUrl)) tile.setPicture(b);
                });
            } else if (pic == null && pictureUrl != null) {
                pictureUrl = null;
                tile.setPicture(null);
            }
        }
        if (brightness != null) {
            brightness.color = color == Theme.stateInactive ? Theme.stateInactive : color;
            boolean on = "on".equals(e.state);
            // Turned on optimistically: the brightness is not known until the server answers.
            if (!on || e.hasAttr("brightness")) {
                brightness.setValue(on ? (int) Math.round(e.num("brightness", 0) / 255.0 * 100) : 0);
            }
            brightness.setEnabled(!e.isUnavailable());
        }
        if (targetValue != null) {
            double t = e.num("temperature", Double.NaN);
            targetValue.setText(Double.isNaN(t) ? "—" : format.temperature(t, null));
        }
        if (lockButton != null) {
            lockButton.setText(io.homeassistant.legacy.ui.Mdi.glyph("locked".equals(e.state) ? "mdi:lock-open-variant"
                    : "mdi:lock"));
        }
    }

    private int color(Entity e) {
        if (e.isUnavailable()) return Theme.stateUnavailable;
        String c = str("color");
        if (c != null && !"state".equals(c)) {
            return e.isActive() ? Theme.namedColor(c, Theme.stateIcon) : Theme.stateInactive;
        }
        if ("person".equals(e.domain) || "device_tracker".equals(e.domain)) return Theme.stateIcon;
        return Theme.stateColor(e);
    }

    /** The light brightness slider (hui-light-brightness-card-feature). */
    private final class Slider extends View {
        int value;
        int color = Theme.AMBER;
        private boolean dragging;
        private final Paint paint = Draw.fill(0);
        private final RectF r = new RectF();
        private final Paint text = Draw.textPaint(12, Theme.textPrimary, true);

        Slider(android.content.Context c) {
            super(c);
        }

        private android.animation.ValueAnimator anim;
        private int target = -1;

        /** After a release, the value is kept until the server reports a close one (or 4 s pass). */
        private int held;
        private long holdUntil;

        void setValue(int v) {
            if (android.os.SystemClock.uptimeMillis() < holdUntil) {
                if (Math.abs(v - held) > 4) return;
                holdUntil = 0;
            }
            if (dragging || (anim != null ? v == target : v == value)) return;
            target = v;
            if (anim != null) anim.cancel();
            anim = null;
            if (getWindowToken() == null) {
                value = v;
                invalidate();
                return;
            }
            anim = android.animation.ValueAnimator.ofInt(value, v);
            anim.setDuration(250);
            anim.setInterpolator(new android.view.animation.DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                value = (Integer) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float radius = Theme.dpf(10);
            r.set(0, 0, getWidth(), getHeight());
            paint.setColor(Theme.alpha(color, 0.2f));
            c.drawRoundRect(r, radius, radius, paint);
            if (value > 0) {
                c.save();
                c.clipRect(0, 0, getWidth() * value / 100f, getHeight());
                paint.setColor(color);
                c.drawRoundRect(r, radius, radius, paint);
                c.restore();
            }
            if (dragging) {
                String s = value + " %";
                c.drawText(s, (getWidth() - text.measureText(s)) / 2f, Draw.baseline(text, getHeight() / 2f), text);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!isEnabled()) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE:
                    value = Math.max(0, Math.min(100, Math.round(ev.getX() / getWidth() * 100)));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    held = value;
                    holdUntil = android.os.SystemClock.uptimeMillis() + 4000;
                    invalidate();
                    if (value <= 0) service("light", "turn_off", null);
                    else service("light", "turn_on", J.obj("brightness_pct", value));
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }
    }
}
