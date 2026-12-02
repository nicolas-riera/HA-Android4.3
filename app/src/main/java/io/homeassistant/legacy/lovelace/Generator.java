package io.homeassistant.legacy.lovelace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.util.J;

/**
 * Generates the default dashboard (the "original-states" strategy): one card per area, then one card per
 * domain for the entities without an area, and person badges.
 */
public final class Generator {
    /** Marks generated configs: they are regenerated when entities change. */
    public static final String GENERATED = "_generated";
    private static final Set<String> HIDDEN_DOMAINS = new HashSet<>();

    static {
        for (String d : new String[]{"ai_task", "automation", "configurator", "conversation", "device_tracker",
                "event", "geo_location", "notify", "persistent_notification", "script", "stt", "sun", "tag",
                "todo", "tts", "wake_word", "zone", "update", "image", "assist_satellite", "group"}) {
            HIDDEN_DOMAINS.add(d);
        }
    }

    private Generator() {
    }

    private static boolean visible(Hass hass, Entity e) {
        if (HIDDEN_DOMAINS.contains(e.domain)) return false;
        if (hass.registry.isHiddenOrCategorized(e.id)) return false;
        return !e.attributes.optBoolean("hidden", false);
    }

    public static JSONObject generate(Hass hass) {
        App app = App.get();
        final Collator collator = Collator.getInstance();
        List<Entity> entities = new ArrayList<>();
        JSONArray badges = new JSONArray();
        for (Entity e : hass.states.all()) {
            if ("person".equals(e.domain)) {
                badges.put(J.obj("type", "entity", "entity", e.id));
                continue;
            }
            if (visible(hass, e)) entities.add(e);
        }
        Collections.sort(entities, (a, b) -> collator.compare(app.format.entityName(a), app.format.entityName(b)));

        // Group by area, in the registry order (sorted by name), then by domain.
        Map<String, List<Entity>> byArea = new LinkedHashMap<>();
        List<Registry.Area> areas = new ArrayList<>(hass.registry.areaOrder);
        Collections.sort(areas, (a, b) -> collator.compare(a.name, b.name));
        for (Registry.Area a : areas) byArea.put(a.id, new ArrayList<>());
        Map<String, List<Entity>> byDomain = new LinkedHashMap<>();
        for (Entity e : entities) {
            String area = hass.registry.areaIdOf(e.id);
            List<Entity> list = area == null ? null : byArea.get(area);
            if (list != null) {
                list.add(e);
            } else {
                List<Entity> d = byDomain.get(e.domain);
                if (d == null) {
                    d = new ArrayList<>();
                    byDomain.put(e.domain, d);
                }
                d.add(e);
            }
        }

        JSONArray cards = new JSONArray();
        for (Registry.Area a : areas) {
            List<Entity> list = byArea.get(a.id);
            if (list == null || list.isEmpty()) continue;
            addCards(cards, a.name, list);
        }
        List<String> domains = new ArrayList<>(byDomain.keySet());
        Collections.sort(domains, (a, b) -> collator.compare(hass.domainName(a), hass.domainName(b)));
        for (String d : domains) addCards(cards, hass.domainName(d), byDomain.get(d));

        JSONObject view = J.obj("path", "default_view", "cards", cards);
        if (badges.length() > 0) J.put(view, "badges", badges);
        String title = J.str(hass.config, "location_name", "Home");
        J.put(view, "title", title);
        return J.obj("title", title, "views", J.arr(view), GENERATED, true);
    }

    /** An entities card for a group of entities. */
    private static void addCards(JSONArray cards, String title, List<Entity> list) {
        JSONArray rows = new JSONArray();
        for (Entity e : list) rows.put(e.id);
        cards.put(J.obj("type", "entities", "title", title, "entities", rows));
    }
}
