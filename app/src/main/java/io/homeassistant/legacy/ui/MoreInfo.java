package io.homeassistant.legacy.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.EntityStore;
import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.EntityRowBinder;
import io.homeassistant.legacy.lovelace.Ticker;
import io.homeassistant.legacy.ui.widget.ControlSlider;
import io.homeassistant.legacy.ui.widget.EntityRowView;
import io.homeassistant.legacy.util.J;

/** The more-info dialog: state, controls for the entity's domain, attributes. Full screen on small devices. */
public final class MoreInfo implements EntityStore.Listener, Ticker.Listener {
    /** Attributes that are not shown in the attributes list. */
    private static final Set<String> HIDDEN_ATTRIBUTES = new HashSet<>();

    static {
        for (String a : new String[]{"friendly_name", "icon", "entity_picture", "supported_features",
                "unit_of_measurement", "device_class", "state_class", "hidden", "assumed_state", "editable",
                "restored", "supported_color_modes", "color_mode", "min_mireds", "max_mireds", "min_color_temp_kelvin",
                "max_color_temp_kelvin", "brightness", "color_temp", "color_temp_kelvin", "hs_color", "rgb_color",
                "xy_color", "rgbw_color", "rgbww_color", "effect_list", "effect", "options", "min", "max", "step",
                "mode", "hvac_modes", "preset_modes", "fan_modes", "swing_modes", "swing_horizontal_modes",
                "target_temp_step", "min_temp", "max_temp", "min_humidity", "max_humidity", "current_temperature",
                "temperature", "target_temp_high", "target_temp_low", "hvac_action", "preset_mode", "fan_mode",
                "swing_mode", "percentage", "percentage_step", "preset_mode", "oscillating", "direction",
                "current_position", "current_tilt_position", "media_content_id", "media_position_updated_at",
                "entity_id", "available_modes", "source_list", "sound_mode_list", "volume_level", "is_volume_muted",
                "id", "user_id", "device_trackers", "code_format", "changed_by", "code_arm_required",
                "in_progress", "release_url", "skipped_version", "title", "auto_update", "display_precision",
                "installed_version", "latest_version", "release_summary", "update_percentage", "event_types",
                "event_type", "forecast", "attribution", "access_token", "frontend_stream_type", "next_dawn",
                "next_dusk", "next_midnight", "next_noon", "next_rising", "next_setting", "elevation", "azimuth",
                "rising", "editable", "remaining", "duration", "finishes_at", "pattern", "initial", "has_date",
                "has_time", "timestamp", "year", "month", "day", "hour", "minute", "second", "latitude", "longitude",
                "gps_accuracy", "source", "source_type", "radius", "passive", "persons"}) {
            HIDDEN_ATTRIBUTES.add(a);
        }
    }

    private final Context context;
    private final CardContext ctx;
    private final String entityId;
    private final App app = App.get();
    private final Format format = app.format;
    private final List<Updater> updaters = new ArrayList<>();
    private Dialog dialog;
    private TextView title, breadcrumb, stateText, changedText;
    private TextView bigIcon;
    private LinearLayout attributes;
    private Entity entity;
    private HistoryCharts charts;
    private boolean logbookCancelled;

    private interface Updater {
        void update(Entity e);
    }

    public static Dialog show(Context c, CardContext.Host host, String entityId) {
        MoreInfo m = new MoreInfo(c, host, entityId);
        m.open();
        return m.dialog;
    }

    private MoreInfo(Context c, CardContext.Host host, String entityId) {
        this.context = c;
        this.entityId = entityId;
        this.ctx = new CardContext(c, host, (int) (c.getResources().getDisplayMetrics().widthPixels / Theme.density));
    }

    private Entity current() {
        Entity e = app.hass.entity(entityId);
        if (e == null) {
            e = new Entity(entityId);
            e.state = Entity.UNAVAILABLE;
        }
        return e;
    }

    private void open() {
        entity = current();
        dialog = new Dialog(context, R.style.FullDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = Ui.vertical(context);
        root.setBackgroundColor(Theme.dialogBg);

        // Toolbar: close, breadcrumb and name.
        LinearLayout bar = Ui.horizontal(context);
        TextView close = Ui.iconButton(context, "mdi:close", Theme.textPrimary);
        close.setOnClickListener(v -> dialog.dismiss());
        bar.addView(close, Ui.lp(Theme.dp(48), Theme.dp(48)));
        LinearLayout titles = Ui.vertical(context);
        breadcrumb = Ui.singleLine(Ui.text(context, "", 11, Theme.textSecondary));
        title = Ui.singleLine(Ui.title(context, "", 16));
        titles.addView(breadcrumb);
        titles.addView(title);
        bar.addView(titles, Ui.lp(0, Ui.WRAP, 1));
        root.addView(bar, Ui.lp(Ui.MATCH, Theme.dp(52)));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout content = Ui.vertical(context);
        content.setPadding(Theme.dp(12), Theme.dp(4), Theme.dp(12), Theme.dp(16));
        scroll.addView(content);
        root.addView(scroll, Ui.lp(Ui.MATCH, 0, 1));

        // Big icon and state.
        LinearLayout head = Ui.horizontal(context);
        head.setPadding(0, Theme.dp(4), 0, Theme.dp(8));
        bigIcon = Ui.icon(context, "mdi:help", 28, Theme.stateIcon);
        head.addView(bigIcon, Ui.lp(Theme.dp(52), Theme.dp(52)));
        LinearLayout st = Ui.vertical(context);
        st.setPadding(Theme.dp(12), 0, 0, 0);
        stateText = Ui.title(context, "", 22);
        changedText = Ui.text(context, "", 12, Theme.textSecondary);
        st.addView(stateText);
        st.addView(changedText);
        head.addView(st, Ui.lp(0, Ui.WRAP, 1));
        content.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP));

        addControls(content);
        addHistory(content);

        attributes = Ui.vertical(context);
        content.addView(attributes, Ui.lp(Ui.MATCH, Ui.WRAP));

        dialog.setContentView(root);
        Window w = dialog.getWindow();
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        dialog.setOnDismissListener(d -> {
            if (charts != null) charts.cancel();
            logbookCancelled = true;
            app.hass.states.unlisten(entityId, this);
            Ticker.remove(this);
        });
        app.hass.states.listen(entityId, this);
        Ticker.addMinute(this);
        refresh(entity);
        dialog.show();
    }

    @Override
    public void onEntityChanged(Entity e) {
        refresh(e);
    }

    @Override
    public void onTick(boolean minute) {
        refreshChanged(entity);
    }

    private void refresh(Entity e) {
        entity = e;
        title.setText(format.entityName(e));
        Registry.Device dev = app.hass.registry.deviceOf(e.id);
        String areaId = app.hass.registry.areaIdOf(e.id);
        Registry.Area area = areaId == null ? null : app.hass.registry.areas.get(areaId);
        StringBuilder b = new StringBuilder();
        if (area != null) b.append(area.name);
        if (dev != null && dev.displayName() != null) {
            if (b.length() > 0) b.append(" › ");
            b.append(dev.displayName());
        }
        breadcrumb.setText(b);
        breadcrumb.setVisibility(b.length() == 0 ? View.GONE : View.VISIBLE);
        bigIcon.setText(Mdi.glyph(app.icons.entityIcon(e)));
        int color = e.isUnavailable() ? Theme.stateUnavailable : Theme.rowIconColor(e);
        bigIcon.setTextColor(color);
        bigIcon.setBackgroundDrawable(Ui.round(Theme.alpha(color, 0.2f), 26));
        stateText.setText(stateLine(e));
        refreshChanged(e);
        for (Updater u : updaters) u.update(e);
        refreshAttributes(e);
    }

    private String stateLine(Entity e) {
        switch (e.domain) {
            case "climate":
                return EntityRowBinder.climateDisplay(e, format);
            case "weather":
                return EntityRowBinder.weatherDisplay(e, format);
            case "timer":
                return EntityRowBinder.timerDisplay(e, format);
            default:
                return format.state(e);
        }
    }

    private void refreshChanged(Entity e) {
        if (e == null || e.lastChanged <= 0) {
            changedText.setText("");
            return;
        }
        changedText.setText(Format.capitalize(format.relativeSeconds(e.lastChanged)));
    }

    private void refreshAttributes(Entity e) {
        attributes.removeAllViews();
        List<String> keys = new ArrayList<>();
        Iterator<String> it = e.attributes.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (!HIDDEN_ATTRIBUTES.contains(k)) keys.add(k);
        }
        if (keys.isEmpty()) return;
        java.util.Collections.sort(keys);
        attributes.addView(sectionTitle(context.getString(R.string.attributes)));
        for (String k : keys) {
            LinearLayout row = Ui.horizontal(context);
            row.setPadding(0, Theme.dp(6), 0, Theme.dp(6));
            TextView name = Ui.text(context, format.attributeName(e, k), 14, Theme.textPrimary);
            row.addView(name, Ui.lp(0, Ui.WRAP, 1));
            TextView value = Ui.text(context, format.attributeValue(e, k, e.attributes.opt(k)), 14,
                    Theme.textSecondary);
            value.setGravity(Gravity.RIGHT);
            value.setPadding(Theme.dp(8), 0, 0, 0);
            row.addView(value, Ui.lp(0, Ui.WRAP, 1));
            attributes.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
            attributes.addView(Ui.divider(context));
        }
        String attribution = e.attr("attribution");
        if (attribution != null) {
            TextView t = Ui.text(context, attribution, 12, Theme.textSecondary);
            t.setPadding(0, Theme.dp(8), 0, 0);
            attributes.addView(t);
        }
    }

    /** A section title with a "show more" link on the right. */
    private View sectionHeader(String title, final String path) {
        LinearLayout row = Ui.horizontal(context);
        TextView t = sectionTitle(title);
        row.addView(t, Ui.lp(0, Ui.WRAP, 1));
        TextView more = Ui.text(context, app.hass.localize.t("ui.dialogs.more_info_control.show_more"), 13,
                Theme.primary);
        more.setPadding(Theme.dp(8), Theme.dp(16), Theme.dp(4), Theme.dp(4));
        more.setBackgroundDrawable(Ui.pressableRect());
        more.setClickable(true);
        more.setOnClickListener(v -> {
            dialog.dismiss();
            ctx.host.navigate(path + "?entity_id=" + entityId + "&historyBack=1");
        });
        row.addView(more);
        return row;
    }

    /** The last day of history and activity, like the frontend's more-info content. */
    private void addHistory(LinearLayout content) {
        String d = entity.domain;
        if ("scene".equals(d) || "button".equals(d) || "input_button".equals(d) || "event".equals(d)
                || "notify".equals(d) || "tts".equals(d) || "stt".equals(d) || "conversation".equals(d)) {
            return;
        }
        long now = System.currentTimeMillis();
        long start = now - 24 * 3600000L;
        if (app.hass.hasComponent("history")) {
            content.addView(sectionHeader(app.hass.localize.t("ui.dialogs.more_info_control.history"), "/history"));
            charts = new HistoryCharts(context);
            content.addView(charts.view(), Ui.lp(Ui.MATCH, Ui.WRAP));
            charts.load(java.util.Collections.singletonList(entityId), start, now);
        }
        // Numeric sensors are not in the logbook.
        if (app.hass.hasComponent("logbook") && !io.homeassistant.legacy.core.History.isNumeric(entity)) {
            content.addView(sectionHeader(app.hass.localize.t("ui.dialogs.more_info_control.logbook"), "/logbook"));
            final LinearLayout list = Ui.vertical(context);
            content.addView(list, Ui.lp(Ui.MATCH, Ui.WRAP));
            Logbook.load(java.util.Collections.singletonList(entityId), start, now, (entries, error) -> {
                if (logbookCancelled) return;
                if (entries == null || entries.isEmpty()) {
                    TextView t = Ui.text(context, app.hass.localize.t(entries == null
                            ? "ui.components.logbook.retrieval_error" : "ui.components.logbook.entries_not_found"),
                            14, Theme.textSecondary);
                    t.setPadding(0, Theme.dp(8), 0, Theme.dp(8));
                    list.addView(t);
                    return;
                }
                for (int i = 0; i < Math.min(5, entries.size()); i++) {
                    EntityRowView row = new EntityRowView(context);
                    row.setRowClickable(false);
                    Logbook.bind(row, entries.get(i), false);
                    list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
                }
            });
        }
    }

    private TextView sectionTitle(String s) {
        TextView t = Ui.title(context, s, 14);
        t.setTextColor(Theme.primary);
        t.setPadding(0, Theme.dp(16), 0, Theme.dp(4));
        return t;
    }

    // ------------------------------------------------------------------ controls

    /** Adapts an EntityRowView to lambdas. */
    private static class RowAdapter implements EntityRowView.Listener, EntityRowView.SliderPreview {
        interface OnValue {
            void on(double v);
        }

        interface OnIndex {
            void on(int index);
        }

        interface Preview {
            String label(double v);
        }

        OnValue slider;
        OnIndex trailing;
        Preview preview;

        @Override
        public void onRowClick(EntityRowView row) {
            if (trailing != null) trailing.on(0);
        }

        @Override
        public boolean onRowLongClick(EntityRowView row) {
            return false;
        }

        @Override
        public void onTrailing(EntityRowView row, int index) {
            if (trailing != null) trailing.on(index);
        }

        @Override
        public void onSlider(EntityRowView row, double value) {
            if (slider != null) slider.on(value);
        }

        @Override
        public void onSliderPreview(EntityRowView row, double value) {
            if (preview != null) row.setSliderDisplay(preview.label(value));
        }
    }

    private EntityRowView row(LinearLayout parent, String icon, String name, RowAdapter a) {
        EntityRowView r = new EntityRowView(context);
        r.setIcon(icon, Theme.stateIcon);
        r.setName(name);
        r.setListener(a);
        r.setRowClickable(false);
        parent.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP));
        return r;
    }

    private void slider(LinearLayout parent, String icon, int nameRes, double min, double max, double step,
                        final Getter value, final RowAdapter.Preview label, RowAdapter.OnValue set,
                        final Condition visible) {
        RowAdapter a = new RowAdapter();
        a.slider = set;
        a.preview = label;
        final EntityRowView r = row(parent, icon, context.getString(nameRes), a);
        updaters.add(e -> {
            boolean show = visible == null || visible.test(e);
            r.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) return;
            double v = value.get(e);
            r.setTrailingSlider(min, max, step, v, label.label(v));
            r.setRowEnabled(!e.isUnavailable());
        });
    }

    private interface Getter {
        double get(Entity e);
    }

    private interface Condition {
        boolean test(Entity e);
    }

    private interface Options {
        JSONArray get(Entity e);
    }

    private interface Selected {
        String get(Entity e);
    }

    private interface OnOption {
        void set(String option);
    }

    /** A select row for a list attribute (effects, modes, presets...). */
    private void select(LinearLayout parent, String icon, int nameRes, final Options options, final Selected selected,
                        final OnOption set, final TranslateOption translate) {
        RowAdapter a = new RowAdapter();
        final EntityRowView r = row(parent, icon, context.getString(nameRes), a);
        a.trailing = i -> {
            JSONArray opts = options.get(entity);
            if (opts == null || opts.length() == 0) return;
            String[] labels = new String[opts.length()];
            int cur = -1;
            String sel = selected.get(entity);
            for (int j = 0; j < opts.length(); j++) {
                labels[j] = translate.label(entity, opts.optString(j));
                if (opts.optString(j).equals(sel)) cur = j;
            }
            Dialogs.select(context, context.getString(nameRes), labels, cur, idx -> set.set(opts.optString(idx)));
        };
        updaters.add(e -> {
            JSONArray opts = options.get(e);
            boolean show = opts != null && opts.length() > 0;
            r.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) return;
            String s = selected.get(e);
            r.setTrailingSelect(s == null ? "" : translate.label(e, s));
            r.setRowEnabled(!e.isUnavailable());
        });
    }

    private interface TranslateOption {
        String label(Entity e, String option);
    }

    /** Translated attribute value: "component.<domain>.entity_component._.state_attributes.<attr>.state.<v>". */
    private TranslateOption attrOption(final String attribute) {
        return (e, v) -> format.attributeValue(e, attribute, v);
    }

    private void call(String service, Object... data) {
        app.client.callService(entity.domain, service, entityId, J.obj(data));
    }

    private void addControls(LinearLayout content) {
        // Main row: same control as in an entities card, without its tap action.
        final EntityRowBinder main = new EntityRowBinder(ctx, J.obj("tap_action", J.obj("action", "none")),
                entityId, true);
        content.addView(main.view(), Ui.lp(Ui.MATCH, Ui.WRAP));
        updaters.add(main::bind);
        Entity e = entity;
        switch (e.domain) {
            case "light":
                lightControls(content);
                break;
            case "fan":
                slider(content, "mdi:fan", R.string.speed, 0, 100, Math.max(1, e.num("percentage_step", 1)),
                        x -> x.num("percentage", 0), v -> Math.round(v) + " %",
                        v -> call("set_percentage", "percentage", Math.round(v)), x -> x.supports(1));
                select(content, "mdi:fan", R.string.preset, x -> x.list("preset_modes"), x -> x.attr("preset_mode"),
                        o -> call("set_preset_mode", "preset_mode", o), attrOption("preset_mode"));
                break;
            case "cover":
                slider(content, "mdi:arrow-up-down", R.string.position, 0, 100, 1,
                        x -> x.num("current_position", 0), v -> Math.round(v) + " %",
                        v -> call("set_cover_position", "position", Math.round(v)), x -> x.supports(4));
                slider(content, "mdi:arrow-top-right-bottom-left", R.string.tilt_position, 0, 100, 1,
                        x -> x.num("current_tilt_position", 0), v -> Math.round(v) + " %",
                        v -> call("set_cover_tilt_position", "tilt_position", Math.round(v)), x -> x.supports(128));
                break;
            case "climate":
                climateControls(content);
                break;
            case "humidifier":
                slider(content, "mdi:water-percent", R.string.target_humidity, e.num("min_humidity", 0),
                        e.num("max_humidity", 100), 1, x -> x.num("humidity", 50), v -> Math.round(v) + " %",
                        v -> call("set_humidity", "humidity", Math.round(v)), null);
                select(content, "mdi:tune", R.string.mode, x -> x.list("available_modes"), x -> x.attr("mode"),
                        o -> call("set_mode", "mode", o), attrOption("mode"));
                break;
            case "media_player":
                mediaControls(content);
                break;
            case "water_heater":
                slider(content, "mdi:thermometer", R.string.target_temperature, e.num("min_temp", 30),
                        e.num("max_temp", 70), e.num("target_temp_step", 1), x -> x.num("temperature", 50),
                        v -> format.temperature(v, null), v -> call("set_temperature", "temperature", v), null);
                select(content, "mdi:water-boiler", R.string.mode, x -> x.list("operation_list"),
                        x -> x.attr("operation_mode"), o -> call("set_operation_mode", "operation_mode", o),
                        attrOption("operation_mode"));
                break;
            default:
                break;
        }
    }

    private static boolean supportsColorMode(Entity e, String mode) {
        JSONArray modes = e.list("supported_color_modes");
        if (modes == null) return false;
        for (int i = 0; i < modes.length(); i++) if (mode.equals(modes.optString(i))) return true;
        return false;
    }

    private static boolean lightOnOffOnly(Entity e) {
        JSONArray modes = e.list("supported_color_modes");
        if (modes == null || modes.length() == 0) return !e.hasAttr("brightness");
        return modes.length() == 1 && "onoff".equals(modes.optString(0));
    }

    private static boolean supportsAnyColorMode(Entity e, String... modes) {
        for (String m : modes) if (supportsColorMode(e, m)) return true;
        return false;
    }

    private static final String[] COLOR_MODES = {"hs", "xy", "rgb", "rgbw", "rgbww"};

    /** A titled slider: title and value on one line, the slider below. */
    private ControlSlider titledSlider(LinearLayout parent, String title, TextView[] valueOut) {
        LinearLayout head = Ui.horizontal(context);
        head.setPadding(Theme.dp(4), Theme.dp(10), Theme.dp(4), Theme.dp(6));
        TextView t = Ui.title(context, title, 14);
        head.addView(t, Ui.lp(0, Ui.WRAP, 1));
        TextView v = Ui.text(context, "", 14, Theme.textSecondary);
        v.setGravity(Gravity.CENTER);
        head.addView(v, Ui.lp(Ui.WRAP, Ui.WRAP));
        valueOut[0] = v;
        parent.addView(head, Ui.lp(Ui.MATCH, Ui.WRAP));
        ControlSlider s = new ControlSlider(context);
        parent.addView(s, Ui.lp(Ui.MATCH, Theme.dp(44)));
        return s;
    }

    /**
     * Light controls. The frontend switches one big slider between brightness, color and color temperature;
     * on this small screen the three are shown together, each one only when the light supports it.
     */
    private void lightControls(LinearLayout content) {
        final Entity e = entity;
        final io.homeassistant.legacy.core.Localize l = app.hass.localize;
        if (!lightOnOffOnly(e)) {
            final TextView[] value = new TextView[1];
            final ControlSlider s = titledSlider(content, context.getString(R.string.brightness), value);
            s.setListener(new ControlSlider.Listener() {
                @Override
                public void onPreview(float v) {
                    value[0].setText(Math.round(v * 100) + " %");
                }

                @Override
                public void onChange(float v) {
                    int pct = Math.round(v * 100);
                    if (pct <= 0) call("turn_off");
                    else call("turn_on", "brightness_pct", pct);
                }
            });
            updaters.add(x -> {
                boolean on = "on".equals(x.state);
                s.setSliderEnabled(!x.isUnavailable());
                // Turned on optimistically: the brightness is not known until the server answers.
                if (on && !x.hasAttr("brightness")) return;
                int pct =on ? (int) Math.max(1, Math.round(x.num("brightness", 0) * 100 / 255.0)) : 0;
                if (!s.isDragging()) value[0].setText(on ? pct + " %" : format.state(x));
                s.setColor(on ? Theme.stateColor(x) : Theme.stateInactive);
                s.setValue(pct / 100f, true);
                s.setSliderEnabled(!x.isUnavailable());
            });
        }
        if (supportsAnyColorMode(e, COLOR_MODES)) {
            final TextView[] value = new TextView[1];
            final ControlSlider s = titledSlider(content, l.t("ui.dialogs.more_info_control.light.color"), value);
            int[] hues = new int[13];
            for (int i = 0; i < hues.length; i++) {
                hues[i] = android.graphics.Color.HSVToColor(new float[]{i * 30f, 1f, 1f});
            }
            s.setGradient(hues);
            final float[] saturation = {100};
            s.setListener(new ControlSlider.Listener() {
                @Override
                public void onPreview(float v) {
                    swatch(value[0], android.graphics.Color.HSVToColor(new float[]{v * 360f, saturation[0] / 100f, 1f}));
                }

                @Override
                public void onChange(float v) {
                    call("turn_on", "hs_color", J.arr(Math.round(v * 360) % 360, saturation[0]));
                }
            });
            updaters.add(x -> {
                JSONArray hs = x.list("hs_color");
                String mode = x.attr("color_mode");
                boolean colored = hs != null && hs.length() == 2 && mode != null
                        && java.util.Arrays.asList(COLOR_MODES).contains(mode);
                if (colored) {
                    // Keep the light's saturation when only the hue changes (pale colors stay pale).
                    saturation[0] = (float) Math.max(30, hs.optDouble(1, 100));
                    s.setValue((float) (hs.optDouble(0, 0) / 360.0), true);
                    if (!s.isDragging()) swatch(value[0], Theme.stateColor(x));
                } else if (!s.isDragging()) {
                    saturation[0] = 100;
                    value[0].setBackgroundDrawable(null);
                    value[0].setText("");
                }
                s.setSliderEnabled(!x.isUnavailable());
            });
        }
        if (supportsColorMode(e, "color_temp")) {
            final TextView[] value = new TextView[1];
            final ControlSlider s = titledSlider(content, l.t("ui.dialogs.more_info_control.light.color_temp"), value);
            final double min = e.num("min_color_temp_kelvin", 2000), max = e.num("max_color_temp_kelvin", 6500);
            int[] stops = new int[6];
            for (int i = 0; i < stops.length; i++) stops[i] = Theme.kelvinColor(min + (max - min) * i / 5.0);
            s.setGradient(stops);
            s.setListener(new ControlSlider.Listener() {
                @Override
                public void onPreview(float v) {
                    value[0].setBackgroundDrawable(null);
                    value[0].setText(Math.round((min + (max - min) * v) / 10) * 10 + " K");
                }

                @Override
                public void onChange(float v) {
                    call("turn_on", "color_temp_kelvin", Math.round(min + (max - min) * v));
                }
            });
            updaters.add(x -> {
                double k = x.num("color_temp_kelvin", Double.NaN);
                boolean active = "color_temp".equals(x.attr("color_mode")) && !Double.isNaN(k);
                if (active) {
                    s.setValue((float) ((k - min) / Math.max(1, max - min)), true);
                    if (!s.isDragging()) value[0].setText(Math.round(k) + " K");
                } else if (!s.isDragging()) {
                    value[0].setText("");
                }
                s.setSliderEnabled(!x.isUnavailable());
            });
        }
        select(content, "mdi:creation", R.string.effect, x -> x.list("effect_list"), x -> x.attr("effect"),
                o -> call("turn_on", "effect", o), (x, o) -> o);
    }

    private static void swatch(TextView v, int color) {
        v.setText("");
        v.setMinWidth(Theme.dp(18));
        v.setMinHeight(Theme.dp(18));
        v.setBackgroundDrawable(Ui.round(color, 9, 0x66FFFFFF, 1));
    }

    private void climateControls(LinearLayout content) {
        final Entity e = entity;
        final double step = e.num("target_temp_step", "°F".equals(e.attr("temperature_unit")) ? 1 : 0.5);
        RowAdapter a = new RowAdapter();
        final EntityRowView target = row(content, "mdi:thermometer", context.getString(R.string.target_temperature), a);
        a.trailing = i -> {
            Entity x = entity;
            double t = x.num("temperature", Double.NaN);
            if (Double.isNaN(t)) return;
            t += i == 0 ? -step : step;
            t = Math.max(x.num("min_temp", 7), Math.min(x.num("max_temp", 35), t));
            call("set_temperature", "temperature", t);
            // Show the new target immediately.
            target.setSecondary(format.temperature(t, null));
        };
        updaters.add(x -> {
            boolean show = x.hasAttr("temperature") && !x.attributes.isNull("temperature");
            target.setVisibility(show ? View.VISIBLE : View.GONE);
            target.setSecondary(format.temperature(x.num("temperature", 0), null));
            target.setTrailingIcons(new String[]{"mdi:minus", "mdi:plus"}, new boolean[]{true, true});
            target.setRowEnabled(!x.isUnavailable());
        });
        select(content, "mdi:thermostat", R.string.mode, x -> x.list("hvac_modes"), x -> x.state,
                o -> call("set_hvac_mode", "hvac_mode", o), (x, o) -> format.state(x, o));
        select(content, "mdi:tune", R.string.preset, x -> x.list("preset_modes"), x -> x.attr("preset_mode"),
                o -> call("set_preset_mode", "preset_mode", o), attrOption("preset_mode"));
        select(content, "mdi:fan", R.string.fan_mode, x -> x.list("fan_modes"), x -> x.attr("fan_mode"),
                o -> call("set_fan_mode", "fan_mode", o), attrOption("fan_mode"));
        select(content, "mdi:arrow-oscillating", R.string.swing_mode, x -> x.list("swing_modes"),
                x -> x.attr("swing_mode"), o -> call("set_swing_mode", "swing_mode", o), attrOption("swing_mode"));
    }

    private void mediaControls(LinearLayout content) {
        RowAdapter a = new RowAdapter();
        final EntityRowView transport = row(content, "mdi:play-pause", "", a);
        a.trailing = i -> {
            String[] services = {"media_previous_track", "media_play_pause", "media_next_track"};
            if (i >= 0 && i < services.length) call(services[i]);
        };
        updaters.add(x -> {
            transport.setName(x.attr("media_title") == null ? format.state(x) : x.attr("media_title"));
            transport.setSecondary(x.attr("media_artist"));
            boolean playing = "playing".equals(x.state);
            transport.setTrailingIcons(new String[]{"mdi:skip-previous", playing ? "mdi:pause" : "mdi:play",
                    "mdi:skip-next"}, new boolean[]{x.supports(16), x.supports(1) || x.supports(16384), x.supports(32)});
            transport.setVisibility(x.isActive() ? View.VISIBLE : View.GONE);
        });
        slider(content, "mdi:volume-high", R.string.volume, 0, 100, 1, x -> x.num("volume_level", 0) * 100,
                v -> Math.round(v) + " %", v -> call("volume_set", "volume_level", Math.round(v) / 100.0),
                x -> x.supports(4) && x.isActive());
        select(content, "mdi:import", R.string.source, x -> x.list("source_list"), x -> x.attr("source"),
                o -> call("select_source", "source", o), (x, o) -> o);
        select(content, "mdi:surround-sound", R.string.sound_mode, x -> x.list("sound_mode_list"),
                x -> x.attr("sound_mode"), o -> call("select_sound_mode", "sound_mode", o), (x, o) -> o);
    }
}
