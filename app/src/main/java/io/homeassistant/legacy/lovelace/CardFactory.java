package io.homeassistant.legacy.lovelace;

import android.view.View;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.lovelace.cards.EntitiesCard;
import io.homeassistant.legacy.lovelace.cards.GlanceCard;
import io.homeassistant.legacy.lovelace.cards.HeadingCard;
import io.homeassistant.legacy.lovelace.cards.HomeCards;
import io.homeassistant.legacy.lovelace.cards.LayoutCards;
import io.homeassistant.legacy.lovelace.cards.TileCard;
import io.homeassistant.legacy.lovelace.cards.UnsupportedCard;
import io.homeassistant.legacy.util.J;

/** Creates cards from their config, mapping popular custom cards to the closest built-in one. */
public final class CardFactory {
    private CardFactory() {
    }

    public static Card create(CardContext ctx, JSONObject cfg) {
        return wrapVisibility(ctx, cfg, createRaw(ctx, cfg));
    }

    /** Wraps a card (or a section) so that it follows the "visibility" conditions of its config, if any. */
    public static Card wrapVisibility(CardContext ctx, JSONObject cfg, Card card) {
        JSONArray visibility = cfg.optJSONArray("visibility");
        if (visibility != null && visibility.length() > 0) return new VisibilityWrapper(ctx, cfg, card, visibility);
        return card;
    }

    private static Card createRaw(CardContext ctx, JSONObject cfg) {
        String type = J.str(cfg, "type", "");
        switch (type) {
            case "entities":
                return new EntitiesCard(ctx, cfg);
            case "glance":
                return new GlanceCard(ctx, cfg);
            case "vertical-stack":
                return new LayoutCards.Stack(ctx, cfg, true);
            case "horizontal-stack":
                return new LayoutCards.Stack(ctx, cfg, false);
            case "grid":
                return new LayoutCards.Grid(ctx, cfg);
            case "tile":
            case "picture-entity":
                return new TileCard(ctx, cfg);
            case "heading":
                return new HeadingCard(ctx, cfg);
            case "area":
                return new HomeCards.AreaCard(ctx, cfg);
            case "home-summary":
                return new HomeCards.SummaryCard(ctx, cfg);
            case "repairs":
                return new HomeCards.AdminCard(ctx, cfg, false);
            case "updates":
                return new HomeCards.AdminCard(ctx, cfg, true);
            case "shortcut":
                return new HomeCards.ShortcutCard(ctx, cfg);
            case "empty-state":
                return new HomeCards.EmptyStateCard(ctx, cfg);
            case "markdown":
                return new HomeCards.MarkdownCard(ctx, cfg);
            case "discovered-devices":
                return new LayoutCards.Stack(ctx, J.obj("cards", new JSONArray()), true);
            default:
                return new UnsupportedCard(ctx, cfg, type);
        }
    }

    /** Shows or hides a card according to its "visibility" conditions. */
    private static final class VisibilityWrapper extends Card {
        private final Card inner;
        private final JSONArray conditions;
        private FrameLayout frame;

        VisibilityWrapper(CardContext ctx, JSONObject cfg, Card inner, JSONArray conditions) {
            super(ctx, cfg);
            this.inner = inner;
            this.conditions = conditions;
        }

        @Override
        public int size() {
            return inner.size();
        }

        @Override
        public int gridColumns() {
            return inner.gridColumns();
        }

        @Override
        protected View build() {
            frame = new FrameLayout(context);
            frame.addView(inner.view());
            List<String> ids = new ArrayList<>();
            Conditions.collectEntities(conditions, ids);
            for (String id : ids) watch(id);
            apply();
            return frame;
        }

        @Override
        protected void update(Entity e) {
            apply();
        }

        private void apply() {
            if (frame != null) frame.setVisibility(Conditions.check(conditions, ctx) ? View.VISIBLE : View.GONE);
        }

        @Override
        public void destroy() {
            inner.destroy();
            super.destroy();
        }

        @Override
        public void setActive(boolean active) {
            inner.setActive(active);
        }
    }
}
