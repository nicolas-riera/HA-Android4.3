package io.homeassistant.legacy.ui;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.History;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.ui.widget.EntityRowView;
import io.homeassistant.legacy.util.J;

/** The activity log ("logbook/get_events") and how its entries are shown (like ha-logbook-renderer). */
public final class Logbook {
    private Logbook() {
    }

    public static final class Entry {
        public long when;
        public String entityId, name, state, message, icon, domain, source;
        public String contextUserId, contextEventType, contextEntityId, contextEntityIdName, contextName,
                contextDomain, contextService;
    }

    public interface Callback {
        /** Newest first; {@code entries} null on error, with the error code ("too_large"...). */
        void onEntries(List<Entry> entries, String error);
    }

    /** Loads the entries between two times, for some entities or (null) everything. */
    public static void load(List<String> entityIds, long start, long end, final Callback cb) {
        HaClient.Command c = HaClient.newCommand("logbook/get_events")
                .putSafe("start_time", History.iso(start)).putSafe("end_time", History.iso(end));
        if (entityIds != null) c.putSafe("entity_ids", new JSONArray(entityIds));
        App.get().client.send(c, (ok, r, e) -> {
            if (!ok || !(r instanceof JSONArray)) {
                cb.onEntries(null, e == null ? "error" : J.str(e, "code", "error"));
                return;
            }
            JSONArray arr = (JSONArray) r;
            List<Entry> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Entry x = new Entry();
                x.when = (long) (o.optDouble("when", 0) * 1000);
                x.entityId = J.str(o, "entity_id");
                x.name = J.str(o, "name");
                x.state = J.str(o, "state");
                x.message = J.str(o, "message");
                x.icon = J.str(o, "icon");
                x.domain = J.str(o, "domain");
                x.source = J.str(o, "source");
                x.contextUserId = J.str(o, "context_user_id");
                x.contextEventType = J.str(o, "context_event_type");
                x.contextEntityId = J.str(o, "context_entity_id");
                x.contextEntityIdName = J.str(o, "context_entity_id_name");
                x.contextName = J.str(o, "context_name");
                x.contextDomain = J.str(o, "context_domain");
                x.contextService = J.str(o, "context_service");
                out.add(x);
            }
            Collections.reverse(out);
            cb.onEntries(out, null);
        });
    }

    private static Entity at(Entry x) {
        App app = App.get();
        Entity current = x.entityId == null ? null : app.hass.entity(x.entityId);
        Entity e = new Entity(x.entityId != null ? x.entityId : (x.domain != null ? x.domain : "event") + ".x");
        if (current != null) e.attributes = current.attributes;
        e.state = x.state != null ? x.state : current != null ? current.state : Entity.UNKNOWN;
        return e;
    }

    public static String name(Entry x) {
        if (x.name != null) return x.name;
        Entity e = x.entityId == null ? null : App.get().hass.entity(x.entityId);
        if (e != null) return App.get().format.entityName(e);
        return x.entityId != null ? x.entityId : x.domain != null ? App.get().hass.domainName(x.domain) : "";
    }

    public static String message(Entry x) {
        App app = App.get();
        Localize l = app.hass.localize;
        if (x.state != null && x.entityId != null) return app.format.state(at(x));
        String domain = x.domain != null ? x.domain : x.entityId != null ? Entity.domainOf(x.entityId) : null;
        String m = x.message == null ? "" : x.message;
        if ("automation".equals(domain) && m.startsWith("triggered")) {
            return l.t("ui.components.logbook.automation_triggered");
        }
        if ("script".equals(domain) && m.startsWith("started")) return l.t("ui.components.logbook.script_ran");
        if ("homeassistant".equals(domain)) {
            if ("started".equals(m)) return l.t("ui.components.logbook.homeassistant_starting");
            if ("stopped".equals(m)) return l.t("ui.components.logbook.homeassistant_stopping");
        }
        return m;
    }

    /** What caused the entry ("Par l'automatisation : ..."), or null. */
    public static String cause(Entry x) {
        Localize l = App.get().hass.localize;
        String ctxName = x.contextEntityIdName != null ? x.contextEntityIdName : x.contextName;
        if ("automation_triggered".equals(x.contextEventType) && ctxName != null) {
            return l.t("ui.components.logbook.cause.by_automation", "name", ctxName);
        }
        if ("script_started".equals(x.contextEventType) && ctxName != null) {
            return l.t("ui.components.logbook.cause.by_script", "name", ctxName);
        }
        if (x.contextUserId != null) {
            String user = userName(x.contextUserId);
            if (user != null) return l.t("ui.components.logbook.cause.by", "name", user);
        }
        if ("state_changed".equals(x.contextEventType) && x.contextEntityIdName != null) {
            return l.t("ui.components.logbook.cause.by_state_change", "name", x.contextEntityIdName);
        }
        if ("call_service".equals(x.contextEventType) && x.contextDomain != null) {
            return l.t("ui.components.logbook.cause.via", "name", x.contextDomain + "." + x.contextService);
        }
        return null;
    }

    /** A user's name, from the person linked to them. */
    public static String userName(String userId) {
        App app = App.get();
        if (userId.equals(app.hass.userId())) return J.str(app.hass.user, "name");
        for (Entity e : app.hass.states.all()) {
            if ("person".equals(e.domain) && userId.equals(e.attr("user_id"))) return app.format.entityName(e);
        }
        return null;
    }

    /** Fills a row: name (unless {@code showName} is false), message and cause, time on the right. */
    public static void bind(EntityRowView row, Entry x, boolean showName) {
        App app = App.get();
        Entity e = at(x);
        String icon = x.icon != null ? x.icon : app.icons.entityIcon(e);
        row.setIcon(icon, x.state != null ? Theme.rowIconColor(e) : Theme.stateIcon);
        String msg = message(x);
        String cause = cause(x);
        if (showName) {
            row.setName(name(x));
            row.setSecondary(cause == null ? msg : msg + " · " + cause);
        } else {
            row.setName(msg);
            row.setSecondary(cause);
        }
        row.setTrailingText(app.format.time(x.when));
    }
}
