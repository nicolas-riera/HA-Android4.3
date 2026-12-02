package io.homeassistant.legacy.lovelace.cards;

import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.ui.ImageLoader;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.ui.widget.GlanceItemView;
import io.homeassistant.legacy.ui.widget.HeaderView;
import io.homeassistant.legacy.util.J;

/** The "glance" card: a grid of small entity items. */
public final class GlanceCard extends Card {
    public GlanceCard(CardContext ctx, JSONObject config) {
        super(ctx, config);
    }

    @Override
    public int size() {
        JSONArray e = config.optJSONArray("entities");
        int n = e == null ? 0 : e.length();
        int cols = config.optInt("columns", Math.min(Math.max(n, 1), 5));
        return (J.has(config, "title") ? 1 : 0) + 2 * ((n + cols - 1) / Math.max(1, cols));
    }

    @Override
    protected View build() {
        LinearLayout card = Cards.container(context);
        String title = str("title");
        if (title != null) card.addView(new HeaderView(context, title, null));
        JSONArray entities = config.optJSONArray("entities");
        int n = entities == null ? 0 : entities.length();
        // Small screens: at most 4 columns below 360 dp.
        int maxCols = ctx.widthDp < 360 ? 4 : 5;
        int cols = config.optInt("columns", Math.min(Math.max(n, 1), maxCols));
        boolean showName = bool("show_name", true), showIcon = bool("show_icon", true),
                showState = bool("show_state", true);
        boolean stateColor = bool("state_color", true);
        LinearLayout grid = Ui.vertical(context);
        int pad = Theme.dp(8);
        grid.setPadding(pad, title != null ? 0 : pad, pad, pad);
        LinearLayout line = null;
        int count = 0;
        for (int i = 0; i < n; i++) {
            Object o = entities.opt(i);
            final JSONObject ec = o instanceof String ? J.obj("entity", o) : (JSONObject) o;
            if (ec == null || J.str(ec, "entity") == null) continue;
            if (count % cols == 0) {
                line = Ui.horizontal(context);
                grid.addView(line, Ui.lp(Ui.MATCH, Ui.WRAP));
            }
            count++;
            final String id = J.str(ec, "entity");
            final GlanceItemView item = new GlanceItemView(context);
            item.setShow(ec.optBoolean("show_name", showName), ec.optBoolean("show_icon", showIcon),
                    ec.optBoolean("show_state", showState));
            line.addView(item, Ui.lp(0, Ui.WRAP, 1));
            final boolean sc = ec.optBoolean("state_color", stateColor);
            final String[] pic = {null};
            bind(id, e -> {
                int color = sc ? Theme.rowIconColor(e) : Theme.stateIcon;
                if (e.isUnavailable()) color = Theme.stateUnavailable;
                item.set(nameOf(ec, e), J.str(ec, "icon", icons.entityIcon(e)), color, format.state(e));
                String p = J.has(ec, "icon") ? null : J.str(ec, "image", e.attr("entity_picture"));
                if (p != null && !p.equals(pic[0])) {
                    pic[0] = p;
                    ImageLoader.load(p, Theme.dp(32), Theme.dp(32), false, item::setPicture);
                }
            });
            item.setOnClickListener(v -> Actions.run(ctx, ec, "tap_action", id,
                    J.str(config.optJSONObject("tap_action"), "action", Actions.MORE_INFO)));
            item.setOnLongClickListener(v -> {
                Actions.run(ctx, ec, "hold_action", id, Actions.MORE_INFO);
                return true;
            });
        }
        // Keep the grid aligned when the last line is not full.
        if (line != null && count % cols != 0) {
            for (int i = count % cols; i < cols; i++) line.addView(new View(context), Ui.lp(0, 1, 1));
        }
        card.addView(grid);
        return card;
    }

    /** A row of entity buttons (entities card "buttons" row and footer). */
    public static View buttonsRow(Card card, CardContext ctx, JSONArray entities) {
        LinearLayout line = Ui.horizontal(ctx.context);
        line.setPadding(Theme.dp(4), Theme.dp(4), Theme.dp(4), Theme.dp(4));
        if (entities == null) return line;
        App app = App.get();
        for (int i = 0; i < entities.length(); i++) {
            Object o = entities.opt(i);
            final JSONObject ec = o instanceof String ? J.obj("entity", o) : (JSONObject) o;
            if (ec == null) continue;
            final String id = J.str(ec, "entity");
            final GlanceItemView item = new GlanceItemView(ctx.context);
            boolean showName = ec.optBoolean("show_name", J.has(ec, "name"));
            item.setShow(showName, ec.optBoolean("show_icon", true), false);
            line.addView(item, Ui.lp(0, Ui.WRAP, 1));
            if (id != null) {
                card.bind(id, e -> item.set(J.str(ec, "name", app.format.entityName(e)),
                        J.str(ec, "icon", app.icons.entityIcon(e)), Theme.rowIconColor(e), null));
            } else {
                item.set(J.str(ec, "name", ""), J.str(ec, "icon", "mdi:gesture-tap"), Theme.stateIcon, null);
            }
            item.setOnClickListener(v -> Actions.run(ctx, ec, "tap_action", id,
                    Actions.defaultToggleOrMoreInfo(id)));
            item.setOnLongClickListener(v -> {
                Actions.run(ctx, ec, "hold_action", id, Actions.MORE_INFO);
                return true;
            });
        }
        return line;
    }

}
