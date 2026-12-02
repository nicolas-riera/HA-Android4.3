package io.homeassistant.legacy.lovelace;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.R;
import io.homeassistant.legacy.lovelace.cards.BadgesCard;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.ui.widget.GridFlowLayout;
import io.homeassistant.legacy.util.J;

/**
 * Renders one Lovelace view: masonry (default), sections, panel or sidebar. On a narrow screen every layout
 * collapses to a single column, like the frontend does.
 */
public final class ViewRenderer {
    private final CardContext ctx;
    private final List<Card> cards = new ArrayList<>();

    public ViewRenderer(CardContext ctx) {
        this.ctx = ctx;
    }

    public View render(JSONObject view) {
        String type = J.str(view, "type", "masonry");
        LinearLayout root = Ui.vertical(ctx.context);
        int pad = Theme.dp(Theme.SCREEN_PADDING);
        root.setPadding(pad, pad, pad, pad + Theme.dp(8));
        int savedWidth = ctx.widthDp;
        ctx.widthDp = savedWidth - 2 * Theme.SCREEN_PADDING;
        // Sections views: one column per 320 dp, like the frontend's column min width.
        int maxColumns = Math.max(1, view.optInt("max_columns", 4));
        ctx.viewColumns = "sections".equals(type)
                ? Math.max(1, Math.min(maxColumns, (ctx.widthDp + 8) / (320 + 8))) : 1;

        JSONObject header = view.optJSONObject("header");
        JSONObject headerCard = header == null ? null : header.optJSONObject("card");
        if (headerCard != null && "sections".equals(type)) {
            Card h = add(CardFactory.create(ctx, headerCard));
            root.addView(h.view(), Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, Theme.dp(4), 0, Theme.dp(10)));
        }
        JSONArray badges = view.optJSONArray("badges");
        if (badges != null && badges.length() > 0 && !"panel".equals(type)) {
            Card b = add(new BadgesCard(ctx, J.obj("badges", badges)));
            root.addView(b.view(), Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, Theme.dp(2), 0, Theme.dp(10)));
        }
        switch (type) {
            case "sections":
                renderSections(root, view);
                break;
            case "panel":
                root.setPadding(0, 0, 0, 0);
                JSONArray pc = view.optJSONArray("cards");
                JSONObject first = pc == null ? null : pc.optJSONObject(0);
                if (first != null) root.addView(add(CardFactory.create(ctx, first)).view(), Ui.lp(Ui.MATCH, Ui.WRAP));
                break;
            case "sidebar": {
                // Main cards first, then the sidebar cards, in a single column.
                JSONArray all = view.optJSONArray("cards");
                List<JSONObject> main = new ArrayList<>(), side = new ArrayList<>();
                if (all != null) {
                    for (int i = 0; i < all.length(); i++) {
                        JSONObject c = all.optJSONObject(i);
                        if (c == null) continue;
                        JSONObject vl = c.optJSONObject("view_layout");
                        if (vl != null && "sidebar".equals(J.str(vl, "position"))) side.add(c);
                        else main.add(c);
                    }
                }
                main.addAll(side);
                renderColumn(root, main);
                break;
            }
            default:
                renderMasonry(root, view);
                break;
        }
        if (cards.isEmpty() || (root.getChildCount() == 0)) {
            TextView empty = Ui.text(ctx.context, ctx.context.getString(R.string.empty_dashboard), 14,
                    Theme.textSecondary);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Theme.dp(48), 0, Theme.dp(48));
            root.addView(empty, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        ctx.widthDp = savedWidth;
        return root;
    }

    private Card add(Card c) {
        cards.add(c);
        return c;
    }

    private void renderColumn(LinearLayout root, List<JSONObject> list) {
        int gap = Theme.dp(Theme.CARD_GAP);
        boolean first = true;
        for (JSONObject cfg : list) {
            Card c = add(CardFactory.create(ctx, cfg));
            LinearLayout.LayoutParams lp = Ui.lp(Ui.MATCH, Ui.WRAP);
            if (!first) lp.topMargin = gap;
            first = false;
            root.addView(c.view(), lp);
        }
    }

    private void renderMasonry(LinearLayout root, JSONObject view) {
        JSONArray arr = view.optJSONArray("cards");
        List<JSONObject> list = new ArrayList<>();
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            JSONObject c = arr.optJSONObject(i);
            if (c != null) list.add(c);
        }
        int columns = Math.max(1, Math.min(view.optInt("max_columns", 4), ctx.widthDp / 300));
        if (columns <= 1 || list.size() <= 1) {
            renderColumn(root, list);
            return;
        }
        // Distribute cards to the shortest column, like the frontend.
        LinearLayout row = Ui.horizontal(ctx.context);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.TOP);
        LinearLayout[] cols = new LinearLayout[columns];
        int[] heights = new int[columns];
        int gap = Theme.dp(Theme.CARD_GAP);
        int saved = ctx.widthDp;
        ctx.widthDp = saved / columns;
        for (int i = 0; i < columns; i++) {
            cols[i] = Ui.vertical(ctx.context);
            LinearLayout.LayoutParams lp = Ui.lp(0, Ui.WRAP, 1);
            if (i > 0) lp.leftMargin = gap;
            row.addView(cols[i], lp);
        }
        for (JSONObject cfg : list) {
            Card c = add(CardFactory.create(ctx, cfg));
            // Same rule as the frontend: first column under 5 units, else the shortest one.
            int target = 0;
            for (int i = 0; i < columns; i++) {
                if (heights[i] < 5) {
                    target = i;
                    break;
                }
                if (heights[i] < heights[target]) target = i;
            }
            LinearLayout.LayoutParams lp = Ui.lp(Ui.MATCH, Ui.WRAP);
            if (cols[target].getChildCount() > 0) lp.topMargin = gap;
            cols[target].addView(c.view(), lp);
            heights[target] += Math.max(1, c.size());
        }
        ctx.widthDp = saved;
        root.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private void renderSections(LinearLayout root, JSONObject view) {
        JSONArray sections = view.optJSONArray("sections");
        if (sections == null) return;
        // Cards placed directly in a sections view (from older configs) come first.
        JSONArray loose = view.optJSONArray("cards");
        if (loose != null && loose.length() > 0) {
            List<JSONObject> list = new ArrayList<>();
            for (int i = 0; i < loose.length(); i++) if (loose.optJSONObject(i) != null) list.add(loose.optJSONObject(i));
            renderColumn(root, list);
        }
        for (int i = 0; i < sections.length(); i++) {
            JSONObject s = sections.optJSONObject(i);
            if (s == null) continue;
            addSection(root, s);
        }
        // The sidebar (wide screens only, through its visibility conditions).
        JSONObject sidebar = view.optJSONObject("sidebar");
        if (sidebar != null && Conditions.check(sidebar.optJSONArray("visibility"), ctx)) {
            JSONArray side = sidebar.optJSONArray("sections");
            for (int i = 0; side != null && i < side.length(); i++) {
                JSONObject s = side.optJSONObject(i);
                if (s != null) addSection(root, s);
            }
        }
    }

    private void addSection(LinearLayout root, JSONObject s) {
        if (s.optBoolean("disabled", false)) return;
        JSONArray visibility = s.optJSONArray("visibility");
        // Screen size conditions do not change on this device: skip hidden sections entirely.
        if (visibility != null && onlyLayoutConditions(visibility) && !Conditions.check(visibility, ctx)) return;
        Card section = CardFactory.wrapVisibility(ctx, s, new Section(ctx, s));
        add(section);
        LinearLayout.LayoutParams lp = Ui.lp(Ui.MATCH, Ui.WRAP);
        if (root.getChildCount() > 0) lp.topMargin = Theme.dp(12);
        root.addView(section.view(), lp);
    }

    private static boolean onlyLayoutConditions(JSONArray conditions) {
        for (int i = 0; i < conditions.length(); i++) {
            JSONObject c = conditions.optJSONObject(i);
            String type = c == null ? null : J.str(c, "condition");
            if (!"view_columns".equals(type) && !"screen".equals(type)) return false;
        }
        return true;
    }

    /** A section of a sections view: a 12 column grid of cards. */
    static final class Section extends Card {
        Section(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        protected View build() {
            GridFlowLayout grid = new GridFlowLayout(context, 12, Theme.dp(Theme.CARD_GAP));
            JSONArray list = config.optJSONArray("cards");
            if (list == null) return grid;
            int saved = ctx.widthDp;
            for (int i = 0; i < list.length(); i++) {
                JSONObject cfg = list.optJSONObject(i);
                if (cfg == null) continue;
                JSONArray visibility = cfg.optJSONArray("visibility");
                if (visibility != null && onlyLayoutConditions(visibility) && !Conditions.check(visibility, ctx)) {
                    continue;
                }
                Card c = child(cfg);
                int span = span(cfg, c);
                ctx.widthDp = saved * span / 12;
                grid.addView(c.view(), new GridFlowLayout.LayoutParams(span));
            }
            ctx.widthDp = saved;
            return grid;
        }

        /** Card width in grid columns: grid_options.columns, layout_options.grid_columns (4 based), default. */
        private static int span(JSONObject cfg, Card c) {
            JSONObject go = cfg.optJSONObject("grid_options");
            if (go != null && go.has("columns")) {
                Object v = go.opt("columns");
                if ("full".equals(v)) return 12;
                if (v instanceof Number) return clamp(((Number) v).intValue());
            }
            JSONObject lo = cfg.optJSONObject("layout_options");
            if (lo != null && lo.has("grid_columns")) {
                Object v = lo.opt("grid_columns");
                if ("full".equals(v)) return 12;
                if (v instanceof Number) return clamp(((Number) v).intValue() * 3);
            }
            return clamp(c.gridColumns());
        }

        private static int clamp(int v) {
            return Math.max(1, Math.min(12, v));
        }
    }

    public void setActive(boolean active) {
        for (Card c : cards) c.setActive(active);
    }

    public void destroy() {
        for (Card c : cards) c.destroy();
        cards.clear();
    }
}
