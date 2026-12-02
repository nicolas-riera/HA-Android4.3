package io.homeassistant.legacy.lovelace;

import android.content.Context;
import android.view.View;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.EntityStore;
import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Icons;
import io.homeassistant.legacy.util.J;

/**
 * A Lovelace card. Subclasses build their view once in {@link #build()} and refresh it in
 * {@link #update(Entity)} when one of the entities they {@link #watch} changes: only the affected cards are
 * touched on each state change.
 */
public abstract class Card implements EntityStore.Listener {
    protected final CardContext ctx;
    protected final JSONObject config;
    protected final Context context;
    protected final Hass hass;
    protected final Format format;
    protected final Icons icons;
    private final List<String> watched = new ArrayList<>(4);
    private final List<Card> children = new ArrayList<>(0);
    private java.util.Map<String, List<EntityStore.Listener>> updaters;
    private View view;
    private boolean destroyed;

    protected Card(CardContext ctx, JSONObject config) {
        this.ctx = ctx;
        this.config = config;
        this.context = ctx.context;
        App app = App.get();
        this.hass = app.hass;
        this.format = app.format;
        this.icons = app.icons;
    }

    /** Builds the view; called once. */
    protected abstract View build();

    /** An entity this card watches changed (main thread, coalesced). */
    protected void update(Entity e) {
    }

    /** Estimated height in units of 50 px, used by the masonry layout. */
    public int size() {
        return 1;
    }

    /** Default width in the 12 columns grid of sections views. */
    public int gridColumns() {
        return 12;
    }

    public final View view() {
        if (view == null) {
            view = build();
            // Fill the view with the current states.
            for (String id : watched.toArray(new String[0])) {
                Entity e = hass.entity(id);
                dispatch(e != null ? e : missing(id));
            }
        }
        return view;
    }

    protected Entity missing(String id) {
        Entity e = new Entity(id);
        e.state = Entity.UNAVAILABLE;
        e.removed = true;
        return e;
    }

    /** Starts listening to an entity; its current state is delivered through update() when the view is built. */
    public void watch(String entityId) {
        if (entityId == null || watched.contains(entityId)) return;
        watched.add(entityId);
        hass.states.listen(entityId, this);
        if (view != null) {
            Entity e = hass.entity(entityId);
            dispatch(e != null ? e : missing(entityId));
        }
    }

    /**
     * Binds a sub-component (button row, badge...) to an entity of this card: it is updated with the card and
     * released with it.
     */
    public void bind(String entityId, EntityStore.Listener updater) {
        if (entityId == null) return;
        if (updaters == null) updaters = new java.util.HashMap<>();
        List<EntityStore.Listener> list = updaters.get(entityId);
        if (list == null) {
            list = new ArrayList<>(1);
            updaters.put(entityId, list);
        }
        list.add(updater);
        if (watched.contains(entityId)) {
            Entity e = hass.entity(entityId);
            updater.onEntityChanged(e != null ? e : missing(entityId));
        } else {
            watch(entityId);
            if (view == null) {
                Entity e = hass.entity(entityId);
                updater.onEntityChanged(e != null ? e : missing(entityId));
            }
        }
    }

    private void dispatch(Entity e) {
        if (updaters != null) {
            List<EntityStore.Listener> list = updaters.get(e.id);
            if (list != null) for (EntityStore.Listener l : list) l.onEntityChanged(e);
        }
        update(e);
    }

    protected void unwatchAll() {
        for (String id : watched) hass.states.unlisten(id, this);
        watched.clear();
    }

    protected List<String> watched() {
        return watched;
    }

    @Override
    public final void onEntityChanged(Entity e) {
        if (!destroyed && view != null) dispatch(e);
    }

    public Card child(JSONObject cfg) {
        Card c = CardFactory.create(ctx, cfg);
        children.add(c);
        return c;
    }

    public void destroy() {
        destroyed = true;
        unwatchAll();
        for (Card c : children) c.destroy();
        children.clear();
        onDestroy();
    }

    protected void onDestroy() {
    }

    /** Called when the view becomes visible / hidden (camera refresh, timers). */
    public void setActive(boolean active) {
        for (Card c : children) c.setActive(active);
    }

    // ------------------------------------------------------------------ helpers

    protected String str(String key) {
        return J.str(config, key);
    }

    protected String str(String key, String def) {
        return J.str(config, key, def);
    }

    protected boolean bool(String key, boolean def) {
        return config.optBoolean(key, def);
    }

    protected Entity entity(String id) {
        if (id == null) return null;
        Entity e = hass.entity(id);
        return e != null ? e : missing(id);
    }

    /** Display name: config "name" (string or {type: ...}) or the entity name. */
    protected String nameOf(JSONObject cfg, Entity e) {
        Object n = cfg.opt("name");
        if (n instanceof String) return (String) n;
        if (n instanceof JSONObject) return NameHelper.compose((JSONObject) n, e);
        if (n instanceof org.json.JSONArray) return NameHelper.compose((org.json.JSONArray) n, e);
        return e == null ? "" : format.entityName(e);
    }

    protected String iconOf(JSONObject cfg, Entity e) {
        String i = J.str(cfg, "icon");
        if (i != null) return i;
        return e == null ? "mdi:help-circle-outline" : icons.entityIcon(e);
    }
}
