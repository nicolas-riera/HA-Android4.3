package io.homeassistant.legacy.ui.page;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.lovelace.Ticker;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.util.J;

/**
 * "Automations & scenes": the automations (with their on/off switch), scenes (activate) and scripts (run),
 * with when they last ran. Editing them needs the web interface: a row opens the entity.
 */
final class AutomationPages extends Page implements Ticker.Listener {
    private final String domain;
    private DevicePages.LiveRows live;

    AutomationPages(Host host, Context c, String path, String domain) {
        super(host, c, path);
        this.domain = domain;
    }

    @Override
    public String title() {
        return l.t("ui.panel.config.dashboard.automations.main");
    }

    @Override
    public Tab[] tabs() {
        return new Tab[]{
                new Tab("/config/automation/dashboard", "mdi:robot", l.t("ui.panel.config.automation.caption")),
                new Tab("/config/scene/dashboard", "mdi:palette", l.t("ui.panel.config.scene.caption")),
                new Tab("/config/script/dashboard", "mdi:script-text", l.t("ui.panel.config.script.caption"))};
    }

    @Override
    public String tabPath() {
        return "/config/" + domain + "/dashboard";
    }

    @Override
    protected View build() {
        LinearLayout content = ConfigPages.scrollContent(context);
        live = new DevicePages.LiveRows(context, host);
        List<Entity> list = new ArrayList<>(hass.states.ofDomain(domain));
        final java.text.Collator collator = java.text.Collator.getInstance();
        java.util.Collections.sort(list, (a, b) -> collator.compare(format.entityName(a), format.entityName(b)));
        if (list.isEmpty()) {
            content.addView(emptyText(l.t("ui.panel.config." + domain + ".picker.no_" + domain + "s")));
            return content;
        }
        LinearLayout card = ConfigPages.card(context, content);
        for (Entity e : list) {
            // Scenes show when they were last activated (their state); the others when they last ran.
            String secondary = "scene".equals(domain) ? "last-changed" : "last-triggered";
            View row = live.add(e.id, J.obj("secondary_info", secondary));
            row.setPadding(Theme.dp(8), 0, Theme.dp(16), 0);
            card.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        Ticker.addMinute(this);
        return content;
    }

    @Override
    public void onTick(boolean minute) {
        // Relative times ("il y a 5 minutes").
        for (Entity e : hass.states.ofDomain(domain)) live.onEntityChanged(e);
    }

    @Override
    public void destroy() {
        super.destroy();
        Ticker.remove(this);
        if (live != null) live.destroy();
    }
}
