package io.homeassistant.legacy.lovelace.cards;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.Conditions;
import io.homeassistant.legacy.lovelace.EntityRowBinder;
import io.homeassistant.legacy.lovelace.Ticker;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.ui.widget.EntityRowView;
import io.homeassistant.legacy.ui.widget.HeaderView;
import io.homeassistant.legacy.util.J;

/** The "entities" card and its special rows. */
public final class EntitiesCard extends Card implements Ticker.Listener {
    private final Map<String, List<EntityRowBinder>> binders = new HashMap<>();
    private final List<EntityRowBinder> allBinders = new ArrayList<>();
    private final List<Object[]> conditionalRows = new ArrayList<>(); // {JSONArray conditions, View}
    private final List<Object[]> attributeRows = new ArrayList<>(); // {JSONObject cfg, EntityRowView}
    private final List<String> toggleable = new ArrayList<>();
    private HeaderView header;
    private boolean ticking;

    public EntitiesCard(CardContext ctx, JSONObject config) {
        super(ctx, config);
    }

    @Override
    public int size() {
        JSONArray e = config.optJSONArray("entities");
        return (J.has(config, "title") ? 2 : 0) + (e == null ? 0 : e.length());
    }

    @Override
    protected View build() {
        LinearLayout card = Cards.container(context);
        int pad = Theme.dp(Theme.CARD_PADDING);
        boolean stateColor = config.optBoolean("state_color", false);
        String title = str("title");
        if (title != null || J.has(config, "icon")) {
            header = new HeaderView(context, title, str("icon"));
            card.addView(header, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        LinearLayout body = Ui.vertical(context);
        body.setPadding(pad, title != null ? 0 : Theme.dp(4), pad, Theme.dp(4));
        card.addView(body, Ui.lp(Ui.MATCH, Ui.WRAP));

        JSONArray rows = config.optJSONArray("entities");
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                Object o = rows.opt(i);
                JSONObject rc = o instanceof String ? J.obj("entity", o) : (o instanceof JSONObject ? (JSONObject) o : null);
                if (rc == null) continue;
                View v = buildRow(rc, stateColor);
                if (v != null) body.addView(v, Ui.lp(Ui.MATCH, Ui.WRAP));
            }
        }

        // Header toggle: when at least two rows can be toggled.
        if (header != null && config.optBoolean("show_header_toggle", true) && toggleable.size() > 1) {
            header.setToggle(false, () -> {
                boolean anyOn = false;
                for (String id : toggleable) {
                    Entity e = hass.entity(id);
                    if (e != null && "on".equals(e.state)) anyOn = true;
                }
                List<String> targets = new ArrayList<>(toggleable);
                Actions.perform("homeassistant." + (anyOn ? "turn_off" : "turn_on"), null, targets);
            });
        }

        JSONObject footer = config.optJSONObject("footer");
        if (footer != null && "buttons".equals(J.str(footer, "type"))) {
            card.addView(Cards.divider(context));
            card.addView(GlanceCard.buttonsRow(this, ctx, footer.optJSONArray("entities")));
        }
        return card;
    }

    private View buildRow(JSONObject rc, boolean stateColor) {
        String type = J.str(rc, "type");
        String entityId = J.str(rc, "entity");
        if (type == null || "simple-entity".equals(type) || "custom:multiple-entity-row".equals(type)
                || "custom:slider-entity-row".equals(type) || "custom:template-entity-row".equals(type)) {
            if (entityId == null) return null;
            EntityRowBinder b = new EntityRowBinder(ctx, rc, entityId, stateColor);
            List<EntityRowBinder> list = binders.get(entityId);
            if (list == null) {
                list = new ArrayList<>(1);
                binders.put(entityId, list);
            }
            list.add(b);
            allBinders.add(b);
            String domain = Entity.domainOf(entityId);
            if (("light".equals(domain) || "switch".equals(domain) || "fan".equals(domain)
                    || "input_boolean".equals(domain) || "automation".equals(domain) || "siren".equals(domain)
                    || "humidifier".equals(domain)) && !toggleable.contains(entityId)) toggleable.add(entityId);
            watch(entityId);
            if ("simple-entity".equals(type)) b.view().setRowClickable(true);
            return b.view();
        }
        switch (type) {
            case "section": {
                LinearLayout l = Ui.vertical(context);
                String label = J.str(rc, "label");
                View line = Ui.divider(context);
                l.addView(line, Ui.lpMargins(Ui.MATCH, 1, -Theme.dp(Theme.CARD_PADDING), Theme.dp(8),
                        -Theme.dp(Theme.CARD_PADDING), Theme.dp(label != null ? 8 : 0)));
                if (label != null) {
                    TextView t = Ui.title(context, label, 15);
                    t.setPadding(0, Theme.dp(4), 0, Theme.dp(4));
                    l.addView(t);
                }
                return l;
            }
            case "divider":
                View d = Ui.divider(context);
                d.setLayoutParams(Ui.lpMargins(Ui.MATCH, 1, -Theme.dp(Theme.CARD_PADDING), Theme.dp(8),
                        -Theme.dp(Theme.CARD_PADDING), Theme.dp(8)));
                LinearLayout w = Ui.vertical(context);
                w.addView(d);
                return w;
            case "weblink": {
                EntityRowView r = new EntityRowView(context);
                String url = J.str(rc, "url", "");
                r.setName(J.str(rc, "name", url));
                r.setIcon(J.str(rc, "icon", "mdi:link"), Theme.stateIcon);
                r.setListener(new SimpleRowListener() {
                    @Override
                    public void onRowClick(EntityRowView row) {
                        try {
                            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(hass.url(url))));
                        } catch (Exception ignored) {
                        }
                    }
                });
                return r;
            }
            case "button":
            case "call-service":
            case "perform-action": {
                EntityRowView r = new EntityRowView(context);
                Entity e = entityId == null ? null : entity(entityId);
                r.setName(J.str(rc, "name", e != null ? format.entityName(e) : ""));
                r.setIcon(J.str(rc, "icon", e != null ? icons.entityIcon(e) : "mdi:remote"), Theme.stateIcon);
                r.setTrailingButton(J.str(rc, "action_name", context.getString(io.homeassistant.legacy.R.string.run)));
                final JSONObject action;
                if ("button".equals(type)) {
                    action = rc.optJSONObject("tap_action") != null ? rc.optJSONObject("tap_action")
                            : J.obj("action", entityId != null ? Actions.TOGGLE : Actions.NONE);
                } else {
                    action = J.obj("action", "perform-action",
                            "perform_action", J.str(rc, "perform_action", J.str(rc, "service")),
                            "data", rc.optJSONObject("data") != null ? rc.optJSONObject("data") : rc.optJSONObject("service_data"),
                            "target", rc.optJSONObject("target"));
                }
                r.setListener(new SimpleRowListener() {
                    @Override
                    public void onTrailing(EntityRowView row, int index) {
                        Actions.run(ctx, action, entityId);
                    }

                    @Override
                    public void onRowClick(EntityRowView row) {
                        Actions.run(ctx, action, entityId);
                    }
                });
                return r;
            }
            case "buttons":
                return GlanceCard.buttonsRow(this, ctx, rc.optJSONArray("entities"));
            case "attribute": {
                if (entityId == null) return null;
                EntityRowView r = new EntityRowView(context);
                attributeRows.add(new Object[]{rc, r});
                r.setListener(new SimpleRowListener() {
                    @Override
                    public void onRowClick(EntityRowView row) {
                        ctx.host.openMoreInfo(entityId);
                    }
                });
                watch(entityId);
                return r;
            }
            case "text": {
                EntityRowView r = new EntityRowView(context);
                r.setName(J.str(rc, "name", ""));
                r.setIcon(J.str(rc, "icon", "mdi:text"), Theme.stateIcon);
                r.setTrailingText(J.str(rc, "text", ""));
                r.setRowClickable(false);
                return r;
            }
            case "conditional": {
                JSONObject inner = rc.optJSONObject("row");
                if (inner == null) return null;
                View v = buildRow(inner, stateColor);
                if (v == null) return null;
                JSONArray conds = rc.optJSONArray("conditions");
                List<String> ids = new ArrayList<>();
                Conditions.collectEntities(conds, ids);
                for (String id : ids) watch(id);
                conditionalRows.add(new Object[]{conds, v});
                v.setVisibility(Conditions.check(conds, ctx) ? View.VISIBLE : View.GONE);
                return v;
            }
            default: {
                if (entityId != null) {
                    // Unknown/custom row with an entity: show it as a normal entity row.
                    JSONObject copy = J.copy(rc);
                    copy.remove("type");
                    return buildRow(copy, stateColor);
                }
                EntityRowView r = new EntityRowView(context);
                r.setName(type);
                r.setIcon("mdi:alert-circle-outline", Theme.warning);
                r.setRowClickable(false);
                return r;
            }
        }
    }

    @Override
    protected void update(Entity e) {
        List<EntityRowBinder> list = binders.get(e.id);
        if (list != null) for (EntityRowBinder b : list) b.bind(e);
        for (Object[] ar : attributeRows) {
            JSONObject rc = (JSONObject) ar[0];
            if (!e.id.equals(J.str(rc, "entity"))) continue;
            EntityRowView r = (EntityRowView) ar[1];
            String attr = J.str(rc, "attribute", "");
            r.setName(J.str(rc, "name", format.attributeName(e, attr)));
            r.setIcon(J.str(rc, "icon", icons.entityIcon(e)), Theme.stateIcon);
            Object v = e.attributes.opt(attr);
            String val = v instanceof Number ? format.number(((Number) v).doubleValue(), -1)
                    : format.attributeValue(e, attr, v);
            r.setTrailingText(J.str(rc, "prefix", "") + val + J.str(rc, "suffix", ""));
        }
        for (Object[] cr : conditionalRows) {
            ((View) cr[1]).setVisibility(Conditions.check((JSONArray) cr[0], ctx) ? View.VISIBLE : View.GONE);
        }
        if (header != null && toggleable.size() > 1) {
            boolean anyOn = false;
            for (String id : toggleable) {
                Entity t = hass.entity(id);
                if (t != null && "on".equals(t.state)) anyOn = true;
            }
            header.setToggleState(anyOn);
        }
        updateTicking();
    }

    private void updateTicking() {
        boolean need = false;
        for (EntityRowBinder b : allBinders) {
            if (b.needsTicks()) {
                need = true;
                break;
            }
        }
        if (need && !ticking) {
            ticking = true;
            boolean timers = false;
            for (String id : binders.keySet()) if (id.startsWith("timer.")) timers = true;
            if (timers) Ticker.addSecond(this);
            else Ticker.addMinute(this);
        }
    }

    @Override
    public void onTick(boolean minute) {
        for (EntityRowBinder b : allBinders) {
            if (!b.needsTicks()) continue;
            Entity e = hass.entity(b.entityId());
            if (e != null) b.bind(e);
        }
    }

    @Override
    protected void onDestroy() {
        Ticker.remove(this);
    }

    /** Listener base with no-op methods. */
    public static class SimpleRowListener implements EntityRowView.Listener {
        @Override
        public void onRowClick(EntityRowView row) {
        }

        @Override
        public boolean onRowLongClick(EntityRowView row) {
            return false;
        }

        @Override
        public void onTrailing(EntityRowView row, int index) {
        }

        @Override
        public void onSlider(EntityRowView row, double value) {
        }
    }
}
