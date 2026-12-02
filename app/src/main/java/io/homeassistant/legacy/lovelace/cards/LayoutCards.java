package io.homeassistant.legacy.lovelace.cards;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/** vertical-stack, horizontal-stack and grid cards. */
public final class LayoutCards {
    private LayoutCards() {
    }

    private static List<Card> children(Card parent, JSONObject config) {
        List<Card> out = new ArrayList<>();
        JSONArray cards = config.optJSONArray("cards");
        if (cards == null) return out;
        for (int i = 0; i < cards.length(); i++) {
            JSONObject c = cards.optJSONObject(i);
            if (c != null) out.add(parent.child(c));
        }
        return out;
    }

    private static TextView title(CardContext ctx, String title) {
        TextView t = Ui.title(ctx.context, title, Theme.CARD_TITLE_SP);
        t.setPadding(Theme.dp(4), Theme.dp(8), Theme.dp(4), Theme.dp(6));
        return t;
    }

    public static final class Stack extends Card {
        private final boolean vertical;
        private List<Card> cards;

        public Stack(CardContext ctx, JSONObject config, boolean vertical) {
            super(ctx, config);
            this.vertical = vertical;
        }

        private List<Card> cards() {
            if (cards == null) cards = children(this, config);
            return cards;
        }

        @Override
        public int size() {
            int s = 0;
            for (Card c : cards()) s = vertical ? s + c.size() : Math.max(s, c.size());
            return s;
        }

        @Override
        protected View build() {
            LinearLayout outer = Ui.vertical(context);
            String title = str("title");
            if (title != null) outer.addView(title(ctx, title));
            LinearLayout l = vertical ? Ui.vertical(context) : Ui.horizontal(context);
            if (!vertical) l.setBaselineAligned(false);
            int gap = Theme.dp(Theme.CARD_GAP);
            List<Card> list = cards();
            int saved = ctx.widthDp;
            if (!vertical && !list.isEmpty()) ctx.widthDp = saved / list.size();
            for (int i = 0; i < list.size(); i++) {
                View v = list.get(i).view();
                LinearLayout.LayoutParams lp = vertical ? Ui.lp(Ui.MATCH, Ui.WRAP) : Ui.lp(0, Ui.MATCH, 1);
                if (i > 0) {
                    if (vertical) lp.topMargin = gap;
                    else lp.leftMargin = gap;
                }
                l.addView(v, lp);
            }
            ctx.widthDp = saved;
            outer.addView(l, Ui.lp(Ui.MATCH, Ui.WRAP));
            return outer;
        }
    }

    public static final class Grid extends Card {
        private List<Card> cards;

        public Grid(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        private List<Card> cards() {
            if (cards == null) cards = children(this, config);
            return cards;
        }

        private int columns() {
            int cols = config.optInt("columns", 3);
            // Keep items usable on narrow screens.
            if (ctx.widthDp < 360 && cols > 4) cols = 4;
            return Math.max(1, cols);
        }

        @Override
        public int size() {
            int cols = columns();
            int rows = (cards().size() + cols - 1) / cols;
            int max = 1;
            for (Card c : cards()) max = Math.max(max, c.size());
            return rows * max;
        }

        @Override
        protected View build() {
            LinearLayout outer = Ui.vertical(context);
            String title = str("title");
            if (title != null) outer.addView(title(ctx, title));
            int cols = columns();
            int gap = Theme.dp(Theme.CARD_GAP);
            List<Card> list = cards();
            int saved = ctx.widthDp;
            ctx.widthDp = saved / cols;
            LinearLayout line = null;
            for (int i = 0; i < list.size(); i++) {
                if (i % cols == 0) {
                    line = Ui.horizontal(context);
                    line.setBaselineAligned(false);
                    LinearLayout.LayoutParams lp = Ui.lp(Ui.MATCH, Ui.WRAP);
                    if (i > 0) lp.topMargin = gap;
                    outer.addView(line, lp);
                }
                LinearLayout.LayoutParams lp = Ui.lp(0, Ui.MATCH, 1);
                if (i % cols > 0) lp.leftMargin = gap;
                line.addView(list.get(i).view(), lp);
            }
            if (line != null && list.size() % cols != 0) {
                for (int i = list.size() % cols; i < cols; i++) {
                    LinearLayout.LayoutParams lp = Ui.lp(0, 1, 1);
                    lp.leftMargin = gap;
                    line.addView(new View(context), lp);
                }
            }
            ctx.widthDp = saved;
            return outer;
        }
    }
}
