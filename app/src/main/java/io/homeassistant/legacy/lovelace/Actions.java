package io.homeassistant.legacy.lovelace;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONObject;

import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.util.J;

/** Lovelace actions: tap_action, hold_action, icon_tap_action... */
public final class Actions {
    public static final String MORE_INFO = "more-info", TOGGLE = "toggle", NONE = "none";

    private Actions() {
    }

    /**
     * Runs the action configured under {@code key} ("tap_action"...) in a card or row config, or the default
     * action when it is not configured.
     */
    public static void run(CardContext ctx, JSONObject cfg, String key, String entityId, String defaultAction) {
        JSONObject action = cfg == null ? null : cfg.optJSONObject(key);
        if (action == null) action = J.obj("action", defaultAction);
        run(ctx, action, entityId);
    }

    /** True if the action under {@code key} does something (to decide whether a view is clickable). */
    public static boolean hasAction(JSONObject cfg, String key, String defaultAction) {
        JSONObject action = cfg == null ? null : cfg.optJSONObject(key);
        String a = action == null ? defaultAction : J.str(action, "action", defaultAction);
        return a != null && !NONE.equals(a);
    }

    public static void run(final CardContext ctx, final JSONObject action, final String entityId) {
        Object confirmation = action.opt("confirmation");
        if (confirmation != null && confirmation != JSONObject.NULL && !Boolean.FALSE.equals(confirmation)) {
            String text = confirmation instanceof JSONObject ? J.str((JSONObject) confirmation, "text") : null;
            if (text == null) text = ctx.context.getString(R.string.ok) + " ?";
            new AlertDialog.Builder(ctx.context)
                    .setMessage(text)
                    .setPositiveButton(R.string.ok, (d, w) -> execute(ctx, action, entityId))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        execute(ctx, action, entityId);
    }

    private static void execute(CardContext ctx, JSONObject action, String entityId) {
        App app = App.get();
        String type = J.str(action, "action", MORE_INFO);
        String target = J.str(action, "entity", entityId);
        switch (type) {
            case MORE_INFO:
                if (target != null) ctx.host.openMoreInfo(target);
                break;
            case TOGGLE:
                if (target != null) toggle(target);
                break;
            case "navigate": {
                String path = J.str(action, "navigation_path");
                if (path != null) ctx.host.navigate(path);
                break;
            }
            case "url": {
                String url = J.str(action, "url_path");
                if (url != null) {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(app.hass.url(url)));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.context.startActivity(i);
                    } catch (Exception ignored) {
                    }
                }
                break;
            }
            case "assist":
                ctx.host.openAssist();
                break;
            case "call-service":
            case "perform-action": {
                String svc = J.str(action, "perform_action", J.str(action, "service"));
                if (svc == null || svc.indexOf('.') < 0) break;
                JSONObject data = action.optJSONObject("data");
                if (data == null) data = action.optJSONObject("service_data");
                JSONObject t = action.optJSONObject("target");
                String[] parts = svc.split("\\.", 2);
                app.client.callService(parts[0], parts[1], data, t, (ok, r, e) -> {
                    if (!ok) app.toastError(e);
                });
                break;
            }
            default:
                break;
        }
    }

    /** Toggles an entity with the right service for its domain. */
    public static void toggle(String entityId) {
        App app = App.get();
        Entity e = app.hass.entity(entityId);
        String domain = Entity.domainOf(entityId);
        String state = e == null ? "off" : e.state;
        String d = domain;
        String service;
        switch (domain) {
            case "lock":
                service = "locked".equals(state) ? "unlock" : "lock";
                break;
            case "cover":
                service = "closed".equals(state) || "closing".equals(state) ? "open_cover" : "close_cover";
                break;
            case "valve":
                service = "closed".equals(state) || "closing".equals(state) ? "open_valve" : "close_valve";
                break;
            case "button":
            case "input_button":
                service = "press";
                break;
            case "scene":
                service = "turn_on";
                break;
            case "script":
                service = "on".equals(state) ? "turn_off" : "turn_on";
                break;
            case "media_player":
                service = "off".equals(state) || "standby".equals(state) ? "turn_on" : "turn_off";
                break;
            case "group":
                d = "homeassistant";
                service = e != null && e.isActive() ? "turn_off" : "turn_on";
                break;
            case "climate":
            case "water_heater":
                service = "off".equals(state) ? "turn_on" : "turn_off";
                break;
            case "vacuum":
                service = e != null && e.isActive() ? "return_to_base" : "start";
                break;
            default:
                service = e != null && "on".equals(state) ? "turn_off" : "turn_on";
                break;
        }
        final String expectedState = expectedState(domain, service);
        if (expectedState != null) app.hass.states.expect(entityId, expectedState);
        app.client.callService(d, service, J.obj(), J.obj("entity_id", entityId), (ok, r, err) -> {
            if (!ok) {
                if (expectedState != null) app.hass.states.undoExpected(entityId);
                app.toastError(err);
            }
        });
    }

    /** The state a toggle leads to, shown before the server confirms it; null when not predictable. */
    static String expectedState(String domain, String service) {
        switch (domain) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "automation":
            case "siren":
            case "humidifier":
            case "remote":
                return "turn_on".equals(service) ? "on" : "turn_off".equals(service) ? "off" : null;
            case "cover":
                return "open_cover".equals(service) ? "opening" : "close_cover".equals(service) ? "closing" : null;
            case "lock":
                return "lock".equals(service) ? "locking" : "unlock".equals(service) ? "unlocking" : null;
            default:
                return null;
        }
    }

    /** Default tap action of a button/tile for an entity. */
    public static String defaultToggleOrMoreInfo(String entityId) {
        if (entityId == null) return NONE;
        String d = Entity.domainOf(entityId);
        switch (d) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "cover":
            case "valve":
            case "lock":
            case "automation":
            case "group":
            case "siren":
            case "humidifier":
            case "media_player":
            case "climate":
            case "water_heater":
            case "vacuum":
            case "remote":
            case "button":
            case "input_button":
            case "scene":
            case "script":
                return TOGGLE;
            default:
                return MORE_INFO;
        }
    }

    /** Runs a "perform-action" like command quickly from code. */
    public static void perform(String service, JSONObject data, List<String> entityIds) {
        App app = App.get();
        String[] parts = service.split("\\.", 2);
        JSONObject target = new JSONObject();
        if (entityIds != null && !entityIds.isEmpty()) J.put(target, "entity_id", new org.json.JSONArray(entityIds));
        app.client.callService(parts[0], parts[1], data, target, (ok, r, e) -> {
            if (!ok) app.toastError(e);
        });
    }
}
