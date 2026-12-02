package io.homeassistant.legacy.lovelace.cards;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.EntityFilter;
import io.homeassistant.legacy.lovelace.HomeStrategy;
import io.homeassistant.legacy.ui.Markdown;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.ui.widget.TileView;
import io.homeassistant.legacy.util.J;

/** The cards of the home dashboard: area, summary, repairs/updates, shortcut, empty state and markdown. */
public final class HomeCards {
    private HomeCards() {
    }

    /** A tile without entity (area, summaries): only a tap action. */
    private abstract static class StaticTile extends Card {
        protected TileView tile;
        protected View root;

        StaticTile(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        public int gridColumns() {
            return 6;
        }

        @Override
        protected View build() {
            tile = new TileView(context);
            tile.setVertical(bool("vertical", false));
            tile.setBackgroundDrawable(Ui.cardBackground());
            tile.setListener(new TileView.OnTileAction() {
                @Override
                public void onTap() {
                    Actions.run(ctx, config, "tap_action", null, Actions.NONE);
                }

                @Override
                public void onIconTap() {
                    onTap();
                }

                @Override
                public void onHold() {
                    if (config.has("hold_action")) Actions.run(ctx, config, "hold_action", null, Actions.NONE);
                }
            });
            root = tile;
            init();
            refresh();
            return root;
        }

        protected void init() {
        }

        protected abstract void refresh();

        @Override
        protected void update(Entity e) {
            refresh();
        }
    }

    // ------------------------------------------------------------------ area

    /** The area card, "compact" display (the only one the home dashboard uses). */
    public static final class AreaCard extends StaticTile {
        public AreaCard(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        public int gridColumns() {
            return 4;
        }

        private Registry.Area area() {
            return hass.registry.areas.get(str("area"));
        }

        @Override
        protected void init() {
            Registry.Area a = area();
            if (a != null && a.temperatureEntityId != null && J.strings(config.opt("sensor_classes"))
                    .contains("temperature")) {
                watch(a.temperatureEntityId);
            }
        }

        @Override
        protected void refresh() {
            Registry.Area a = area();
            String name = str("name", a == null ? str("area", "?") : a.name);
            String icon = a != null && a.icon != null ? a.icon : "mdi:texture-box";
            String secondary = null;
            if (a != null && a.temperatureEntityId != null
                    && J.strings(config.opt("sensor_classes")).contains("temperature")) {
                Entity t = hass.entity(a.temperatureEntityId);
                if (t != null && t.isNumeric()) secondary = format.state(t);
            }
            int color = Theme.namedColor(str("color"), Theme.stateIcon);
            tile.set(icon, color, name, secondary, false, false);
        }
    }

    // ------------------------------------------------------------------ summaries

    /** hui-home-summary-card: a summary of a kind of devices, linking to its panel. */
    public static final class SummaryCard extends StaticTile implements Hass.Listener {
        private String summary;

        public SummaryCard(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        protected void init() {
            summary = str("summary", "light");
            if ("energy".equals(summary)) {
                hass.addListener(this);
                return;
            }
            if ("climate".equals(summary)) {
                for (Registry.Area a : hass.registry.areaOrder) {
                    if (a.temperatureEntityId != null) watch(a.temperatureEntityId);
                }
                return;
            }
            List<Entity> list = EntityFilter.find(hass, hass.states.all(), HomeStrategy.summaryFilters(summary));
            for (Entity e : list) watch(e.id);
        }

        @Override
        public void onHassChanged(int what) {
            if ((what & Hass.CHANGED_ENERGY) != 0) refresh();
        }

        @Override
        protected void onDestroy() {
            hass.removeListener(this);
        }

        @Override
        protected void refresh() {
            if (tile == null) return;
            String state = HomeStrategy.summaryState(hass, summary, config.optJSONArray("alert_entities"));
            tile.set(HomeStrategy.summaryIcon(summary), Theme.namedColor(HomeStrategy.summaryColor(summary),
                    Theme.stateIcon), HomeStrategy.summaryLabel(hass.localize, summary),
                    state == null || state.isEmpty() ? null : state, false, false);
        }
    }

    /** Repairs and updates cards: admin only, hidden when there is nothing to show (hide_empty). */
    public static final class AdminCard extends StaticTile {
        private final boolean updates;
        private int repairs = -1;

        public AdminCard(CardContext ctx, JSONObject config, boolean updates) {
            super(ctx, config);
            this.updates = updates;
        }

        @Override
        protected void init() {
            if (updates) {
                for (Entity e : hass.states.ofDomain("update")) watch(e.id);
            } else if (hass.isAdmin()) {
                hass.client.send(io.homeassistant.legacy.core.HaClient.newCommand("repairs/list_issues"),
                        (ok, r, e) -> {
                            int n = 0;
                            JSONArray issues = ok && r instanceof JSONObject
                                    ? ((JSONObject) r).optJSONArray("issues") : null;
                            for (int i = 0; issues != null && i < issues.length(); i++) {
                                JSONObject o = issues.optJSONObject(i);
                                if (o != null && !o.optBoolean("ignored", false) && o.isNull("dismissed_version")) {
                                    n++;
                                }
                            }
                            repairs = n;
                            refresh();
                        });
            }
        }

        @Override
        protected void refresh() {
            if (tile == null) return;
            String C = "ui.card." + (updates ? "updates." : "repairs.");
            int count;
            if (updates) {
                count = 0;
                for (Entity e : hass.states.ofDomain("update")) {
                    if ("on".equals(e.state) && !e.attributes.optBoolean("in_progress", false)) count++;
                }
            } else {
                count = Math.max(0, repairs);
            }
            boolean hide = !hass.isAdmin() || (bool("hide_empty", false) && count == 0);
            root.setVisibility(hide ? View.GONE : View.VISIBLE);
            String secondary = count > 0 ? hass.localize.t(C + (updates ? "count_updates" : "count_issues"),
                    "count", count) : hass.localize.t(C + (updates ? "no_updates" : "no_issues"));
            tile.set(updates ? "mdi:package-up" : "mdi:wrench", updates ? Theme.info : Theme.warning,
                    hass.localize.t(C + "title"), secondary, false, false);
        }
    }

    /** A custom shortcut of the home dashboard. */
    public static final class ShortcutCard extends StaticTile {
        public ShortcutCard(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        protected void refresh() {
            String label = str("label");
            if (label == null) {
                JSONObject a = config.optJSONObject("tap_action");
                label = a == null ? "" : J.str(a, "navigation_path", "");
            }
            tile.set(str("icon", "mdi:link"), Theme.namedColor(str("color"), Theme.primary), label, null, false,
                    false);
        }
    }

    // ------------------------------------------------------------------ empty state and markdown

    public static final class EmptyStateCard extends Card {
        public EmptyStateCard(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        protected View build() {
            LinearLayout box = Ui.vertical(context);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(Theme.dp(24), Theme.dp(40), Theme.dp(24), Theme.dp(24));
            box.addView(Ui.icon(context, str("icon", "mdi:home-assistant"), 64, Theme.textSecondary),
                    Ui.lp(Ui.WRAP, Ui.WRAP));
            TextView title = Ui.title(context, str("title", ""), 18);
            title.setGravity(Gravity.CENTER);
            title.setPadding(0, Theme.dp(12), 0, Theme.dp(6));
            box.addView(title, Ui.lp(Ui.MATCH, Ui.WRAP));
            TextView content = Ui.text(context, str("content", ""), 14, Theme.textSecondary);
            content.setGravity(Gravity.CENTER);
            box.addView(content, Ui.lp(Ui.MATCH, Ui.WRAP));
            if (!bool("content_only", false)) box.setBackgroundDrawable(Ui.cardBackground());
            return box;
        }
    }

    /**
     * The markdown card. Templates are rendered by the server (render_template subscription); the
     * "{{ user }}" variable of the home dashboard header is resolved locally.
     */
    public static final class MarkdownCard extends Card {
        private TextView text;
        private io.homeassistant.legacy.core.HaClient.Subscription template;

        public MarkdownCard(CardContext ctx, JSONObject config) {
            super(ctx, config);
        }

        @Override
        protected View build() {
            text = Ui.text(context, "", 14, Theme.textPrimary);
            text.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            text.setLinkTextColor(Theme.primary);
            boolean textOnly = bool("text_only", false);
            if (!textOnly) {
                text.setBackgroundDrawable(Ui.cardBackground());
                text.setPadding(Theme.dp(Theme.CARD_PADDING), Theme.dp(10), Theme.dp(Theme.CARD_PADDING),
                        Theme.dp(10));
            } else {
                text.setPadding(Theme.dp(4), Theme.dp(4), Theme.dp(4), 0);
            }
            String content = str("content", "");
            String user = J.str(hass.user, "name", "");
            content = content.replaceAll("\\{\\{\\s*user\\s*\\}\\}", java.util.regex.Matcher.quoteReplacement(user));
            if (content.contains("{{") || content.contains("{%")) {
                show(content.replaceAll("\\{[{%][^}]*[}%]\\}", ""));
                template = hass.client.subscribe(io.homeassistant.legacy.core.HaClient.newCommand("render_template")
                        .putSafe("template", content).putSafe("strict", false).putSafe("report_errors", false),
                        ev -> show(J.str(ev, "result", "")));
            } else {
                show(content);
            }
            return text;
        }

        private void show(String md) {
            String html = Markdown.toHtml(md);
            boolean textOnly = bool("text_only", false);
            if (textOnly && md.trim().startsWith("## ")) {
                // The home dashboard welcome header: a large title.
                text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22);
                text.setTypeface(Ui.MEDIUM);
                text.setText(md.trim().substring(3));
                return;
            }
            text.setText(android.text.Html.fromHtml(html));
        }

        @Override
        protected void onDestroy() {
            if (template != null) App.get().client.unsubscribe(template);
            template = null;
        }
    }
}
