package io.homeassistant.legacy.core;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All entity states, fed by the compressed "subscribe_entities" stream used by the official frontend.
 *
 * <p>Change notifications are coalesced: a burst of updates (power sensors, media positions...) is delivered
 * to the views at most every {@link #FLUSH_DELAY} ms, which matters a lot on a single slow core.</p>
 */
public final class EntityStore {
    private static final long FLUSH_DELAY = 80;

    public interface Listener {
        void onEntityChanged(Entity entity);
    }

    /** Notified once per flush when entities were added or removed (lists that depend on the entity set). */
    public interface SetListener {
        void onEntitySetChanged();
    }

    private final Map<String, Entity> entities = new java.util.LinkedHashMap<>(512);
    private final Map<String, List<Listener>> listeners = new HashMap<>();
    private final List<Listener> globalListeners = new ArrayList<>();
    private final List<SetListener> setListeners = new ArrayList<>();
    private final Set<String> dirty = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean flushScheduled;
    private boolean setChanged;
    private boolean loaded;
    /** Entities showing an expected state (optimistic update): the state the server last sent. */
    private final Map<String, String> expected = new HashMap<>();
    private static final long EXPECT_TIMEOUT = 5000;

    public Entity get(String entityId) {
        return entityId == null ? null : entities.get(entityId);
    }

    public Collection<Entity> all() {
        return entities.values();
    }

    public boolean isLoaded() {
        return loaded;
    }

    public List<Entity> ofDomain(String domain) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : entities.values()) if (e.domain.equals(domain)) out.add(e);
        return out;
    }

    // ------------------------------------------------------------------ listeners

    public void listen(String entityId, Listener l) {
        List<Listener> list = listeners.get(entityId);
        if (list == null) {
            list = new ArrayList<>(2);
            listeners.put(entityId, list);
        }
        if (!list.contains(l)) list.add(l);
    }

    public void unlisten(String entityId, Listener l) {
        List<Listener> list = listeners.get(entityId);
        if (list != null) {
            list.remove(l);
            if (list.isEmpty()) listeners.remove(entityId);
        }
    }

    /** Removes the listener from every entity. */
    public void unlistenAll(Listener l) {
        Iterator<Map.Entry<String, List<Listener>>> it = listeners.entrySet().iterator();
        while (it.hasNext()) {
            List<Listener> list = it.next().getValue();
            list.remove(l);
            if (list.isEmpty()) it.remove();
        }
        globalListeners.remove(l);
    }

    public void listenAll(Listener l) {
        if (!globalListeners.contains(l)) globalListeners.add(l);
    }

    public void addSetListener(SetListener l) {
        if (!setListeners.contains(l)) setListeners.add(l);
    }

    public void removeSetListener(SetListener l) {
        setListeners.remove(l);
    }

    // ------------------------------------------------------------------ optimistic updates

    /**
     * Shows {@code state} right away, like the frontend does when a toggle is clicked: a second click then
     * starts from it. The next update from the server replaces it; without one, the server's state comes back
     * after a few seconds.
     */
    public void expect(final String entityId, String state) {
        final Entity e = entities.get(entityId);
        if (e == null || state.equals(e.state)) return;
        if (!expected.containsKey(entityId)) expected.put(entityId, e.state);
        e.state = state;
        markDirty(entityId);
        flush();
        final Object token = new Object();
        expectTokens.put(entityId, token);
        handler.postDelayed(() -> {
            if (expectTokens.get(entityId) == token) undoExpected(entityId);
        }, EXPECT_TIMEOUT);
    }

    /** Puts back the server's state (the action failed). */
    public void undoExpected(String entityId) {
        expectTokens.remove(entityId);
        String original = expected.remove(entityId);
        Entity e = entities.get(entityId);
        if (original == null || e == null) return;
        e.state = original;
        markDirty(entityId);
        flush();
    }

    private final Map<String, Object> expectTokens = new HashMap<>();

    /** The server sent this entity: what it says replaces an expected state. */
    private void confirmed(String entityId) {
        if (expected.remove(entityId) != null) expectTokens.remove(entityId);
    }

    // ------------------------------------------------------------------ updates

    /** Applies one "subscribe_entities" event (main thread). */
    public void apply(JSONObject event) {
        JSONObject added = event.optJSONObject("a");
        if (added != null) {
            Iterator<String> keys = added.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                JSONObject s = added.optJSONObject(id);
                if (s == null) continue;
                Entity e = entities.get(id);
                if (e == null) {
                    e = new Entity(id);
                    entities.put(id, e);
                    setChanged = true;
                }
                e.removed = false;
                confirmed(id);
                e.state = s.optString("s", Entity.UNKNOWN);
                JSONObject a = s.optJSONObject("a");
                e.attributes = a != null ? a : new JSONObject();
                e.lastChanged = s.optDouble("lc", 0);
                e.lastUpdated = s.has("lu") ? s.optDouble("lu", e.lastChanged) : e.lastChanged;
                e.contextUserId = contextUser(s.opt("c"));
                markDirty(id);
            }
        }
        JSONObject changed = event.optJSONObject("c");
        if (changed != null) {
            Iterator<String> keys = changed.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                Entity e = entities.get(id);
                JSONObject diff = changed.optJSONObject(id);
                if (e == null || diff == null) continue;
                JSONObject plus = diff.optJSONObject("+");
                if (plus != null) {
                    if (plus.has("s")) {
                        confirmed(id);
                        e.state = plus.optString("s");
                    }
                    JSONObject a = plus.optJSONObject("a");
                    if (a != null) {
                        Iterator<String> ak = a.keys();
                        while (ak.hasNext()) {
                            String k = ak.next();
                            try {
                                e.attributes.put(k, a.get(k));
                            } catch (org.json.JSONException ignored) {
                            }
                        }
                    }
                    if (plus.has("lc")) {
                        e.lastChanged = plus.optDouble("lc");
                        e.lastUpdated = e.lastChanged;
                    }
                    if (plus.has("lu")) e.lastUpdated = plus.optDouble("lu");
                    if (plus.has("c")) e.contextUserId = contextUser(plus.opt("c"));
                }
                JSONObject minus = diff.optJSONObject("-");
                if (minus != null) {
                    JSONArray ra = minus.optJSONArray("a");
                    if (ra != null) for (int i = 0; i < ra.length(); i++) e.attributes.remove(ra.optString(i));
                }
                markDirty(id);
            }
        }
        JSONArray removed = event.optJSONArray("r");
        if (removed != null) {
            for (int i = 0; i < removed.length(); i++) {
                String id = removed.optString(i);
                Entity e = entities.remove(id);
                if (e != null) {
                    e.removed = true;
                    e.state = Entity.UNAVAILABLE;
                    setChanged = true;
                    markDirty(id);
                }
            }
        }
        if (!loaded) {
            loaded = true;
            setChanged = true;
            flush();
        }
    }

    /** Called on (re)subscription: the next "a" event is a full snapshot, entities missing from it are gone. */
    public void beginSnapshot(JSONObject snapshot) {
        JSONObject added = snapshot.optJSONObject("a");
        if (added == null) return;
        Iterator<Map.Entry<String, Entity>> it = entities.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Entity> en = it.next();
            if (!added.has(en.getKey())) {
                en.getValue().removed = true;
                en.getValue().state = Entity.UNAVAILABLE;
                markDirty(en.getKey());
                it.remove();
                setChanged = true;
            }
        }
    }

    private static String contextUser(Object c) {
        if (c instanceof JSONObject) {
            Object u = ((JSONObject) c).opt("user_id");
            return u instanceof String ? (String) u : null;
        }
        return null;
    }

    private void markDirty(String id) {
        dirty.add(id);
        if (!flushScheduled && loaded) {
            flushScheduled = true;
            handler.postDelayed(flushRunnable, FLUSH_DELAY);
        }
    }

    private final Runnable flushRunnable = this::flush;

    private void flush() {
        flushScheduled = false;
        handler.removeCallbacks(flushRunnable);
        if (setChanged) {
            setChanged = false;
            for (SetListener l : new ArrayList<>(setListeners)) l.onEntitySetChanged();
        }
        if (dirty.isEmpty()) return;
        String[] ids = dirty.toArray(new String[0]);
        dirty.clear();
        for (String id : ids) {
            Entity e = entities.get(id);
            if (e == null) {
                e = new Entity(id);
                e.state = Entity.UNAVAILABLE;
                e.removed = true;
            }
            List<Listener> list = listeners.get(id);
            if (list != null) {
                // Copy: a listener may unregister (view rebuilt) while being notified.
                for (Listener l : list.toArray(new Listener[0])) l.onEntityChanged(e);
            }
            if (!globalListeners.isEmpty()) {
                for (Listener l : globalListeners.toArray(new Listener[0])) l.onEntityChanged(e);
            }
        }
    }

    /** Forgets everything (logout). */
    public void clear() {
        entities.clear();
        dirty.clear();
        loaded = false;
    }
}
