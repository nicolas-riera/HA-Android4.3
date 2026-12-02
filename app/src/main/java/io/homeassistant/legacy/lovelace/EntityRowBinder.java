package io.homeassistant.legacy.lovelace;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.ui.Dialogs;
import io.homeassistant.legacy.ui.ImageLoader;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.widget.EntityRowView;
import io.homeassistant.legacy.util.J;

/**
 * Binds an entity to an {@link EntityRowView}, choosing the trailing control from the domain like the
 * frontend's entity rows, and performs the row actions.
 */
public final class EntityRowBinder implements EntityRowView.Listener, EntityRowView.SliderPreview {
    private final CardContext ctx;
    private final JSONObject cfg;
    private final EntityRowView row;
    private final boolean stateColor;
    private final String entityId;
    private Entity entity;
    private String pictureUrl;

    public EntityRowBinder(CardContext ctx, JSONObject cfg, String entityId, boolean cardStateColor) {
        this.ctx = ctx;
        this.cfg = cfg == null ? new JSONObject() : cfg;
        this.entityId = entityId;
        this.row = new EntityRowView(ctx.context);
        this.stateColor = this.cfg.optBoolean("state_color", cardStateColor);
        row.setListener(this);
        row.setRowClickable(Actions.hasAction(this.cfg, "tap_action", Actions.MORE_INFO));
    }

    public EntityRowView view() {
        return row;
    }

    public String entityId() {
        return entityId;
    }

    /** True if the row text depends on the clock (relative times, timers). */
    public boolean needsTicks() {
        String si = J.str(cfg, "secondary_info");
        return "last-changed".equals(si) || "last-updated".equals(si) || "last-triggered".equals(si)
                || (entity != null && ("timer".equals(entity.domain) || isTimestamp(entity)));
    }

    private static boolean isTimestamp(Entity e) {
        return "timestamp".equals(e.deviceClass()) || "button".equals(e.domain) || "input_button".equals(e.domain)
                || "scene".equals(e.domain) || "event".equals(e.domain);
    }

    public void bind(Entity e) {
        entity = e;
        App app = App.get();
        Format f = app.format;
        Context c = ctx.context;
        boolean unavailable = e.isUnavailable();
        row.setRowEnabled(!unavailable);

        Object n = cfg.opt("name");
        String name;
        if (n instanceof String) name = (String) n;
        else if (n instanceof JSONObject) name = NameHelper.compose((JSONObject) n, e);
        else if (n instanceof JSONArray) name = NameHelper.compose((JSONArray) n, e);
        else name = f.entityName(e);
        row.setName(name);

        String icon = J.str(cfg, "icon");
        if (icon == null) icon = app.icons.entityIcon(e);
        int color = stateColor || "light".equals(e.domain) ? Theme.rowIconColor(e) : Theme.stateIcon;
        if (unavailable) color = Theme.stateUnavailable;
        row.setIcon(icon, color);

        // Entity picture (persons, media players) unless an icon is forced.
        String pic = J.str(cfg, "image", J.has(cfg, "icon") ? null : e.attr("entity_picture"));
        if (pic != null && !pic.equals(pictureUrl)) {
            pictureUrl = pic;
            int size = Theme.dp(40);
            ImageLoader.load(pic, size, size, false, row::setPicture);
        } else if (pic == null && pictureUrl != null) {
            pictureUrl = null;
            row.setPicture(null);
        }

        row.setSecondary(secondary(e));
        bindTrailing(e, f, c);
    }

    private String secondary(Entity e) {
        String si = J.str(cfg, "secondary_info");
        if (si == null || "none".equals(si)) return null;
        Format f = App.get().format;
        switch (si) {
            case "entity-id":
                return e.id;
            case "last-changed":
                return f.relativeSeconds(e.lastChanged);
            case "last-updated":
                return f.relativeSeconds(e.lastUpdated);
            case "last-triggered": {
                long t = f.parseIso(e.attr("last_triggered"));
                return t > 0 ? f.relative(t) : ctx.context.getString(R.string.state_unknown);
            }
            case "brightness":
                return e.hasAttr("brightness")
                        ? f.withUnit(String.valueOf(Math.round(e.num("brightness", 0) / 2.55)), "%") : null;
            case "position":
                return e.hasAttr("current_position")
                        ? f.withUnit(String.valueOf(Math.round(e.num("current_position", 0))), "%") : null;
            case "tilt-position":
                return e.hasAttr("current_tilt_position")
                        ? f.withUnit(String.valueOf(Math.round(e.num("current_tilt_position", 0))), "%") : null;
            case "state":
                return f.state(e);
            default:
                return null;
        }
    }

    private void bindTrailing(Entity e, Format f, Context c) {
        boolean unavailable = e.isUnavailable();
        switch (e.domain) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "automation":
            case "siren":
            case "humidifier":
            case "remote":
                if (unavailable || e.isUnknown()) row.setTrailingText(f.state(e));
                else if (e.attributes.optBoolean("assumed_state", false)) {
                    row.setTrailingIcons(new String[]{"mdi:flash-off", "mdi:flash"}, null);
                } else row.setTrailingSwitch("on".equals(e.state), true);
                return;
            case "group":
                if ("on".equals(e.state) || "off".equals(e.state)) row.setTrailingSwitch("on".equals(e.state), true);
                else row.setTrailingText(f.state(e));
                return;
            case "button":
            case "input_button":
                row.setTrailingButton(c.getString(R.string.press));
                return;
            case "scene":
                row.setTrailingButton(c.getString(R.string.activate));
                return;
            case "script":
                if ("on".equals(e.state)) row.setTrailingButton(c.getString(R.string.stop));
                else row.setTrailingButton(J.str(cfg, "action_name", c.getString(R.string.run)));
                return;
            case "lock":
                if (unavailable) row.setTrailingText(f.state(e));
                else row.setTrailingButton(c.getString("locked".equals(e.state) ? R.string.unlock : R.string.lock));
                return;
            case "cover":
            case "valve": {
                if (unavailable) {
                    row.setTrailingText(f.state(e));
                    return;
                }
                boolean cover = "cover".equals(e.domain);
                // Feature bits: open 1, close 2, stop 8 (cover); open 1, close 2, stop 8 (valve).
                int feat = e.features();
                boolean canOpen = (feat & 1) != 0, canClose = (feat & 2) != 0, canStop = (feat & 8) != 0;
                if (!canOpen && !canClose && cover && (feat & 128) != 0) {
                    // Tilt only.
                    row.setTrailingIcons(new String[]{"mdi:arrow-top-right", "mdi:stop", "mdi:arrow-bottom-left"},
                            null);
                    return;
                }
                boolean fullyOpen = "open".equals(e.state) && e.num("current_position", 100) >= 100;
                boolean closed = "closed".equals(e.state);
                String up = cover ? coverUpIcon(e) : "mdi:valve-open";
                String down = cover ? coverDownIcon(e) : "mdi:valve-closed";
                row.setTrailingIcons(new String[]{up, "mdi:stop", down},
                        new boolean[]{canOpen && !fullyOpen && !"opening".equals(e.state), canStop,
                                canClose && !closed && !"closing".equals(e.state)});
                return;
            }
            case "input_number":
            case "number": {
                if (unavailable) {
                    row.setTrailingText(f.state(e));
                    return;
                }
                String mode = e.attr("mode");
                double min = e.num("min", 0), max = e.num("max", 100), step = e.num("step", 1);
                boolean slider = "slider".equals(mode) || ("auto".equals(mode) && (max - min) / step <= 256)
                        || (mode == null && "input_number".equals(e.domain));
                if (slider) {
                    row.setTrailingSlider(min, max, step, e.numState(min), f.state(e));
                } else {
                    row.setTrailingSelect(f.state(e));
                }
                return;
            }
            case "input_select":
            case "select":
                if (unavailable) row.setTrailingText(f.state(e));
                else row.setTrailingSelect(f.state(e));
                return;
            case "input_text":
            case "text":
            case "input_datetime":
            case "date":
            case "time":
            case "datetime":
                if (unavailable) row.setTrailingText(f.state(e));
                else row.setTrailingSelect(f.state(e));
                return;
            case "timer":
                row.setTrailingText(timerDisplay(e, f));
                return;
            case "climate":
                row.setTrailingText(climateDisplay(e, f));
                return;
            case "media_player":
                row.setTrailingText(f.state(e));
                return;
            case "weather":
                row.setTrailingText(weatherDisplay(e, f));
                return;
            default:
                row.setTrailingText(stateDisplay(e, f));
        }
    }

    private String stateDisplay(Entity e, Format f) {
        String fmt = J.str(cfg, "format");
        if (fmt != null && "timestamp".equals(e.deviceClass())) {
            long t = f.parseIso(e.state);
            if (t > 0) {
                switch (fmt) {
                    case "date":
                        return android.text.format.DateUtils.formatDateTime(ctx.context, t,
                                android.text.format.DateUtils.FORMAT_SHOW_DATE);
                    case "time":
                        return f.time(t);
                    case "datetime":
                        return f.dateTime(t);
                    case "total": {
                        long secs = Math.abs(System.currentTimeMillis() - t) / 1000;
                        return f.duration(secs);
                    }
                    default:
                        break;
                }
            }
        }
        return f.state(e);
    }

    static String coverUpIcon(Entity e) {
        String dc = e.deviceClass();
        if ("garage".equals(dc) || "gate".equals(dc) || "door".equals(dc)) return "mdi:arrow-up";
        if ("awning".equals(dc)) return "mdi:arrow-expand-horizontal";
        if ("curtain".equals(dc)) return "mdi:arrow-split-vertical";
        return "mdi:arrow-up";
    }

    static String coverDownIcon(Entity e) {
        String dc = e.deviceClass();
        if ("awning".equals(dc)) return "mdi:arrow-collapse-horizontal";
        if ("curtain".equals(dc)) return "mdi:arrow-collapse-horizontal";
        return "mdi:arrow-down";
    }

    public static String climateDisplay(Entity e, Format f) {
        if (e.isUnavailable() || e.isUnknown()) return f.state(e);
        StringBuilder sb = new StringBuilder();
        String action = e.attr("hvac_action");
        if (action != null && !"off".equals(e.state)) sb.append(f.attributeValue(e, "hvac_action", action));
        else sb.append(f.state(e));
        String unit = f.temperatureUnit();
        if (e.hasAttr("target_temp_low") && e.hasAttr("target_temp_high")) {
            sb.append(' ').append(f.temperature(e.num("target_temp_low", 0), unit)).append(" – ")
                    .append(f.temperature(e.num("target_temp_high", 0), unit));
        } else if (e.hasAttr("temperature")) {
            sb.append(' ').append(f.temperature(e.num("temperature", 0), unit));
        }
        return sb.toString();
    }

    public static String weatherDisplay(Entity e, Format f) {
        if (e.isUnavailable()) return f.state(e);
        String s = f.state(e);
        if (e.hasAttr("temperature")) {
            String unit = e.attr("temperature_unit");
            s += " · " + f.temperature(e.num("temperature", 0), unit);
        }
        return s;
    }

    public static String timerDisplay(Entity e, Format f) {
        if ("active".equals(e.state)) {
            long end = f.parseIso(e.attr("finishes_at"));
            if (end > 0) return f.duration(Math.max(0, (end - System.currentTimeMillis() + 999) / 1000));
        }
        if ("paused".equals(e.state)) {
            String rem = e.attr("remaining");
            if (rem != null) return rem + " · " + f.state(e);
        }
        if ("idle".equals(e.state)) {
            String d = e.attr("duration");
            return d != null ? d : f.state(e);
        }
        return f.state(e);
    }

    // ------------------------------------------------------------------ listener

    @Override
    public void onRowClick(EntityRowView v) {
        if (entity == null) return;
        Actions.run(ctx, cfg, "tap_action", entityId, Actions.MORE_INFO);
    }

    @Override
    public boolean onRowLongClick(EntityRowView v) {
        if (!cfg.has("hold_action")) {
            ctx.host.openMoreInfo(entityId);
            return true;
        }
        Actions.run(ctx, cfg, "hold_action", entityId, Actions.MORE_INFO);
        return true;
    }

    @Override
    public void onTrailing(EntityRowView v, int index) {
        Entity e = entity;
        if (e == null) return;
        App app = App.get();
        HaClient client = app.client;
        Hass hass = app.hass;
        switch (e.domain) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "automation":
            case "siren":
            case "humidifier":
            case "remote":
            case "group": {
                boolean turnOn;
                boolean assumed = e.attributes.optBoolean("assumed_state", false) && !"group".equals(e.domain);
                if (assumed) {
                    turnOn = index == 1;
                } else {
                    turnOn = !"on".equals(e.state);
                    // Optimistic: every view shows the new state now, the state update confirms it.
                    if ("group".equals(e.domain)) row.setTrailingSwitch(turnOn, true);
                    else hass.states.expect(e.id, turnOn ? "on" : "off");
                }
                String domain = "group".equals(e.domain) ? "homeassistant" : e.domain;
                client.callService(domain, turnOn ? "turn_on" : "turn_off", J.obj(), J.obj("entity_id", e.id),
                        (ok, r, err) -> {
                            if (!ok) {
                                app.toastError(err);
                                hass.states.undoExpected(entityId);
                                Entity cur = hass.entity(entityId);
                                if (cur != null) bind(cur);
                            }
                        });
                return;
            }
            case "button":
            case "input_button":
                client.callService(e.domain, "press", e.id, null);
                return;
            case "scene":
                client.callService("scene", "turn_on", e.id, null);
                return;
            case "script":
                if ("on".equals(e.state)) client.callService("script", "turn_off", e.id, null);
                else if (hasScriptFields(e)) ctx.host.openMoreInfo(e.id);
                else client.callService("script", "turn_on", e.id, null);
                return;
            case "lock":
                client.callService("lock", "locked".equals(e.state) ? "unlock" : "lock", e.id, null);
                return;
            case "cover": {
                boolean tiltOnly = (e.features() & 3) == 0 && (e.features() & 128) != 0;
                String[] services = tiltOnly ? new String[]{"open_cover_tilt", "stop_cover_tilt", "close_cover_tilt"}
                        : new String[]{"open_cover", "stop_cover", "close_cover"};
                client.callService("cover", services[index], e.id, null);
                return;
            }
            case "valve":
                client.callService("valve", new String[]{"open_valve", "stop_valve", "close_valve"}[index], e.id, null);
                return;
            case "input_number":
            case "number": {
                Dialogs.text(ctx.context, row.getContext().getString(R.string.set) + " – " + e.friendlyName(),
                        e.state, false, text -> {
                            try {
                                double val = Double.parseDouble(text.replace(',', '.'));
                                client.callService(e.domain, "set_value", e.id, J.obj("value", val));
                            } catch (NumberFormatException ignored) {
                            }
                        });
                return;
            }
            case "input_select":
            case "select": {
                JSONArray opts = e.list("options");
                if (opts == null) return;
                String[] labels = new String[opts.length()];
                int current = -1;
                for (int i = 0; i < opts.length(); i++) {
                    String o = opts.optString(i);
                    labels[i] = app.format.state(e, o);
                    if (o.equals(e.state)) current = i;
                }
                Dialogs.select(ctx.context, e.friendlyName(), labels, current,
                        i -> client.callService(e.domain, "select_option", e.id, J.obj("option", opts.optString(i))));
                return;
            }
            case "input_text":
            case "text":
                Dialogs.text(ctx.context, e.friendlyName(), e.state, "password".equals(e.attr("mode")),
                        text -> client.callService(e.domain, "set_value", e.id, J.obj("value", text)));
                return;
            case "input_datetime":
            case "date":
            case "time":
            case "datetime":
                pickDateTime(e);
                return;
            default:
                ctx.host.openMoreInfo(e.id);
        }
    }

    private static boolean hasScriptFields(Entity e) {
        JSONObject fields = e.attributes.optJSONObject("fields");
        return fields != null && fields.length() > 0;
    }

    private void pickDateTime(Entity e) {
        boolean hasDate, hasTime;
        switch (e.domain) {
            case "date":
                hasDate = true;
                hasTime = false;
                break;
            case "time":
                hasDate = false;
                hasTime = true;
                break;
            case "datetime":
                hasDate = true;
                hasTime = true;
                break;
            default:
                hasDate = e.attributes.optBoolean("has_date", false);
                hasTime = e.attributes.optBoolean("has_time", false);
        }
        final Calendar cal = Calendar.getInstance();
        if (e.hasAttr("timestamp")) cal.setTimeInMillis((long) (e.num("timestamp", 0) * 1000));
        final boolean wantTime = hasTime;
        final String domain = e.domain;
        if (hasDate) {
            Dialogs.date(ctx.context, cal, (y, m, d) -> {
                if (wantTime) {
                    Dialogs.time(ctx.context, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE),
                            (h, min) -> sendDateTime(domain, e.id, y, m, d, h, min, true, true));
                } else {
                    sendDateTime(domain, e.id, y, m, d, 0, 0, true, false);
                }
            });
        } else if (hasTime) {
            Dialogs.time(ctx.context, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE),
                    (h, min) -> sendDateTime(domain, e.id, 0, 0, 0, h, min, false, true));
        }
    }

    private static void sendDateTime(String domain, String id, int y, int m, int d, int h, int min,
                                     boolean date, boolean time) {
        HaClient client = App.get().client;
        String ds = String.format(Locale.US, "%04d-%02d-%02d", y, m, d);
        String ts = String.format(Locale.US, "%02d:%02d:00", h, min);
        switch (domain) {
            case "date":
                client.callService("date", "set_value", id, J.obj("date", ds));
                break;
            case "time":
                client.callService("time", "set_value", id, J.obj("time", ts));
                break;
            case "datetime": {
                // Local time with offset.
                Calendar c = Calendar.getInstance();
                c.set(y, m - 1, d, h, min, 0);
                java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US);
                client.callService("datetime", "set_value", id, J.obj("datetime", iso.format(c.getTime())));
                break;
            }
            default: {
                JSONObject data = new JSONObject();
                if (date && time) J.put(data, "datetime", ds + " " + ts);
                else if (date) J.put(data, "date", ds);
                else J.put(data, "time", ts);
                client.callService("input_datetime", "set_datetime", id, data);
            }
        }
    }

    @Override
    public void onSlider(EntityRowView v, double value) {
        if (entity == null) return;
        App.get().client.callService(entity.domain, "set_value", entity.id, J.obj("value", value));
    }

    @Override
    public void onSliderPreview(EntityRowView v, double value) {
        if (entity == null) return;
        Format f = App.get().format;
        String step = entity.attr("step");
        int decimals = step == null || !step.contains(".") ? 0 : step.length() - step.indexOf('.') - 1;
        v.setSliderDisplay(f.withUnit(f.number(value, decimals), entity.unit()));
    }
}
