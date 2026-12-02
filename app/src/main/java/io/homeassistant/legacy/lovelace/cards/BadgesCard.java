package io.homeassistant.legacy.lovelace.cards;

import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.Conditions;
import io.homeassistant.legacy.ui.ImageLoader;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.widget.BadgeView;
import io.homeassistant.legacy.ui.widget.WrapLayout;
import io.homeassistant.legacy.util.J;

/** The badges of a view (entity badges, legacy state badges), centered and wrapped. */
public final class BadgesCard extends Card {
    private final List<Runnable> visibilityChecks = new ArrayList<>();

    public BadgesCard(CardContext ctx, JSONObject config) {
        super(ctx, config);
    }

    @Override
    protected View build() {
        WrapLayout wrap = new WrapLayout(context, Theme.dp(6), Theme.dp(6));
        JSONArray badges = config.optJSONArray("badges");
        if (badges == null) return wrap;
        for (int i = 0; i < badges.length(); i++) {
            Object o = badges.opt(i);
            final JSONObject b = o instanceof String ? J.obj("entity", o) : (JSONObject) o;
            if (b == null) continue;
            String type = J.str(b, "type", "entity");
            if (!"entity".equals(type) && !"state-label".equals(type)) continue;
            final String id = J.str(b, "entity");
            final BadgeView v = new BadgeView(context);
            wrap.addView(v);
            final boolean showName = b.optBoolean("show_name", false);
            final boolean showState = b.optBoolean("show_state", true);
            final boolean showIcon = b.optBoolean("show_icon", true);
            final String[] pic = {null};
            if (id != null) {
                bind(id, e -> {
                    int color = b.optBoolean("state_color", true) ? Theme.rowIconColor(e) : Theme.stateIcon;
                    String colorName = J.str(b, "color");
                    if (colorName != null) color = Theme.namedColor(colorName, color);
                    if (e.isUnavailable()) color = Theme.stateUnavailable;
                    String state = showState ? stateContent(b, e) : null;
                    v.set(showName || !showState ? nameOf(b, e) : null, showIcon ? iconOf(b, e) : null, color, state);
                    String p = b.optBoolean("show_entity_picture", false) ? e.attr("entity_picture") : null;
                    if (p == null) {
                        if (pic[0] != null) {
                            pic[0] = null;
                            v.setPicture(null);
                        }
                    } else if (!p.equals(pic[0])) {
                        pic[0] = p;
                        ImageLoader.load(p, Theme.dp(24), Theme.dp(24), false, v::setPicture);
                    }
                });
            } else {
                v.set(J.str(b, "name"), J.str(b, "icon"), Theme.stateIcon, null);
            }
            v.setOnClickListener(x -> Actions.run(ctx, b, "tap_action", id, Actions.MORE_INFO));
            v.setOnLongClickListener(x -> {
                Actions.run(ctx, b, "hold_action", id, Actions.MORE_INFO);
                return true;
            });
            final JSONArray visibility = b.optJSONArray("visibility");
            if (visibility != null) {
                List<String> ids = new ArrayList<>();
                Conditions.collectEntities(visibility, ids);
                Runnable check = () -> v.setVisibility(Conditions.check(visibility, ctx) ? View.VISIBLE : View.GONE);
                visibilityChecks.add(check);
                for (String w : ids) watch(w);
                check.run();
            }
        }
        return wrap;
    }

    private String stateContent(JSONObject b, Entity e) {
        Object sc = b.opt("state_content");
        if (sc == null) return format.state(e);
        List<String> keys = J.strings(sc);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            String part;
            if ("state".equals(k)) part = format.state(e);
            else if ("last_changed".equals(k)) part = format.relativeSeconds(e.lastChanged);
            else if ("last_updated".equals(k)) part = format.relativeSeconds(e.lastUpdated);
            else if ("name".equals(k)) part = format.entityName(e);
            else part = e.hasAttr(k) ? format.attributeValue(e, k, e.attributes.opt(k)) : null;
            if (part == null || part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(part);
        }
        return sb.toString();
    }

    @Override
    protected void update(Entity e) {
        for (Runnable r : visibilityChecks) r.run();
    }
}
