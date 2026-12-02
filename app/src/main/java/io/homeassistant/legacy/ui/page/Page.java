package io.homeassistant.legacy.ui.page;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/**
 * A native screen of the main activity that is not a dashboard: the history, the logbook and the settings
 * pages. Identified by its path ("/config/devices/dashboard"...), built once, destroyed when left.
 */
public abstract class Page {
    public interface Host extends CardContext.Host {
        /** The title, toolbar actions or tabs changed. */
        void pageChanged(Page page);

        /** Shows another page in place of this one (tabs), without adding to the back stack. */
        void replace(String path);
    }

    /** A bottom tab (hass-tabs-subpage on narrow screens). */
    public static final class Tab {
        public final String path, icon, label;

        public Tab(String path, String icon, String label) {
            this.path = path;
            this.icon = icon;
            this.label = label;
        }
    }

    protected final Host host;
    protected final Context context;
    protected final App app = App.get();
    protected final Hass hass = app.hass;
    protected final Localize l = hass.localize;
    protected final Format format = app.format;
    /** The full path, with its query. */
    public final String path;
    protected final Uri uri;
    private View view;
    protected boolean destroyed;

    protected Page(Host host, Context context, String path) {
        this.host = host;
        this.context = context;
        this.path = path;
        this.uri = Uri.parse("http://x" + path);
    }

    public final View view() {
        if (view == null) view = build();
        return view;
    }

    protected abstract View build();

    public abstract String title();

    /** Adds toolbar buttons, right of the title. */
    public void addActions(LinearLayout bar) {
    }

    /** Bottom tabs, or null. */
    public Tab[] tabs() {
        return null;
    }

    /** The tab path this page belongs to (selected in the tab bar). */
    public String tabPath() {
        return uri.getPath();
    }

    /** Whether the host wraps the view in a ScrollView (false for pages with their own list). */
    public boolean scrolls() {
        return true;
    }

    /** Hass data (registries, panels...) changed. */
    public void onHassChanged(int what) {
    }

    /** Back pressed; true when handled (a search field cleared...). */
    public boolean onBack() {
        return false;
    }

    public void destroy() {
        destroyed = true;
    }

    // ------------------------------------------------------------------ helpers

    protected String query(String name) {
        return uri.getQueryParameter(name);
    }

    protected TextView emptyText(String s) {
        TextView t = Ui.text(context, s, 14, Theme.textSecondary);
        t.setPadding(Theme.dp(16), Theme.dp(24), Theme.dp(16), Theme.dp(24));
        t.setGravity(android.view.Gravity.CENTER);
        return t;
    }

    protected TextView actionButton(LinearLayout bar, String icon, View.OnClickListener l) {
        TextView b = Ui.iconButton(context, icon, Theme.headerText);
        b.setOnClickListener(l);
        bar.addView(b, Ui.lp(Theme.dp(44), Theme.dp(48)));
        return b;
    }
}
