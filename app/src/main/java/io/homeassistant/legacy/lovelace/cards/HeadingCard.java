package io.homeassistant.legacy.lovelace.cards;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.Conditions;
import io.homeassistant.legacy.lovelace.StateDisplay;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.util.J;

/** The heading card: a title or subtitle, an optional icon and link, and badges on the right. */
public final class HeadingCard extends Card {
    private final List<Badge> badges = new ArrayList<>();

    private static final class Badge {
        JSONObject config;
        View view;
        TextView icon, text;
        String entity;
    }

    public HeadingCard(CardContext ctx, JSONObject config) {
        super(ctx, config);
    }

    @Override
    public int gridColumns() {
        return 12;
    }

    @Override
    protected View build() {
        boolean subtitle = "subtitle".equals(str("heading_style"));
        LinearLayout row = Ui.horizontal(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Theme.dp(subtitle ? 28 : 32));
        row.setPadding(Theme.dp(4), subtitle ? Theme.dp(2) : Theme.dp(6), Theme.dp(2), 0);
        int color = subtitle ? Theme.textSecondary : Theme.textPrimary;
        LinearLayout title = Ui.horizontal(context);
        title.setGravity(Gravity.CENTER_VERTICAL);
        String icon = str("icon");
        if (icon != null) {
            title.addView(Ui.icon(context, icon, 18, color), Ui.lpMargins(Ui.WRAP, Ui.WRAP, 0, 0, Theme.dp(8), 0));
        }
        TextView text = Ui.singleLine(Ui.text(context, str("heading", ""), subtitle ? 14 : 16, color));
        if (subtitle) text.setTypeface(Ui.MEDIUM);
        title.addView(text, Ui.lp(Ui.WRAP, Ui.WRAP));
        final boolean link = Actions.hasAction(config, "tap_action", Actions.NONE);
        if (link) {
            title.addView(Ui.icon(context, "mdi:chevron-right", 18, color), Ui.lp(Ui.WRAP, Ui.WRAP));
            title.setBackgroundDrawable(Ui.pressableRect());
            title.setClickable(true);
            title.setOnClickListener(v -> Actions.run(ctx, config, "tap_action", null, Actions.NONE));
        }
        // The title takes the remaining width, but only its text is touchable.
        LinearLayout left = Ui.horizontal(context);
        left.addView(title, Ui.lp(Ui.WRAP, Ui.WRAP));
        row.addView(left, Ui.lp(0, Ui.WRAP, 1));
        JSONArray list = config.optJSONArray("badges");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject b = list.optJSONObject(i);
            if (b == null) continue;
            Badge badge = buildBadge(b);
            if (badge == null) continue;
            badges.add(badge);
            row.addView(badge.view, Ui.lpMargins(Ui.WRAP, Theme.dp(28), Theme.dp(6), 0, 0, 0));
        }
        refreshBadges();
        return row;
    }

    private Badge buildBadge(JSONObject b) {
        final Badge badge = new Badge();
        badge.config = b;
        String type = J.str(b, "type", "entity");
        LinearLayout pill = Ui.horizontal(context);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Theme.dp(8), 0, Theme.dp(10), 0);
        badge.icon = Ui.icon(context, J.str(b, "icon", "mdi:help"), 16, Theme.textSecondary);
        pill.addView(badge.icon, Ui.lp(Ui.WRAP, Ui.WRAP));
        badge.text = Ui.singleLine(Ui.text(context, "", 12, Theme.textPrimary));
        badge.text.setTypeface(Ui.MEDIUM);
        badge.text.setPadding(Theme.dp(4), 0, 0, 0);
        pill.addView(badge.text, Ui.lp(Ui.WRAP, Ui.WRAP));
        if ("button".equals(type)) {
            badge.text.setText(J.str(b, "text", ""));
            pill.setClickable(true);
            pill.setOnClickListener(v -> Actions.run(ctx, b, "tap_action", null, Actions.NONE));
        } else {
            badge.entity = J.str(b, "entity");
            if (badge.entity == null) return null;
            watch(badge.entity);
            pill.setClickable(true);
            pill.setOnClickListener(v -> Actions.run(ctx, b, "tap_action", badge.entity, Actions.MORE_INFO));
        }
        List<String> ids = new ArrayList<>();
        Conditions.collectEntities(b.optJSONArray("visibility"), ids);
        for (String id : ids) watch(id);
        badge.view = pill;
        return badge;
    }

    private void refreshBadges() {
        for (Badge b : badges) {
            boolean visible = Conditions.check(b.config.optJSONArray("visibility"), ctx);
            b.view.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (!visible) continue;
            String colorName = J.str(b.config, "color");
            if (b.entity != null) {
                Entity e = entity(b.entity);
                int color = colorName != null && !"state".equals(colorName)
                        ? Theme.namedColor(colorName, Theme.stateIcon) : Theme.rowIconColor(e);
                b.icon.setText(io.homeassistant.legacy.ui.Mdi.glyph(J.str(b.config, "icon", icons.entityIcon(e))));
                b.icon.setTextColor(color);
                b.text.setText(StateDisplay.compute(e, b.config.opt("state_content")));
                b.view.setBackgroundDrawable(Ui.pressableRound(0, 14));
            } else {
                int color = colorName == null ? Theme.textSecondary : Theme.namedColor(colorName, Theme.primary);
                b.icon.setTextColor(color);
                b.text.setTextColor(colorName == null ? Theme.textPrimary : color);
                int bg = colorName == null ? Theme.alpha(Theme.textPrimary, 0.06f) : Theme.alpha(color, 0.2f);
                b.view.setBackgroundDrawable(Ui.pressableRound(Ui.blend(Theme.background, bg), 14));
            }
        }
    }

    @Override
    protected void update(Entity e) {
        refreshBadges();
    }
}
