package io.homeassistant.legacy.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.companion.HaService;
import io.homeassistant.legacy.core.EntityStore;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Localize;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.Dashboard;
import io.homeassistant.legacy.lovelace.Generator;
import io.homeassistant.legacy.lovelace.HomeStrategy;
import io.homeassistant.legacy.lovelace.Ticker;
import io.homeassistant.legacy.lovelace.ViewRenderer;
import io.homeassistant.legacy.ui.page.ConfigPages;
import io.homeassistant.legacy.ui.page.Page;
import io.homeassistant.legacy.ui.widget.AvatarView;
import io.homeassistant.legacy.util.J;

/**
 * The main screen, like the frontend's shell: toolbar, view tabs, the current panel (the home overview,
 * a Lovelace dashboard or a summary panel) and the sidebar drawer.
 */
public final class MainActivity extends Activity implements Page.Host, Hass.Listener,
        HaClient.StateListener, EntityStore.SetListener {
    public static final String EXTRA_PATH = "path";
    private static final String TAG = "Main";

    private App app;
    private Hass hass;
    private FrameLayout root;
    private TextView titleView, menuButton, notificationDot;
    private HorizontalScrollView tabsScroll;
    private LinearLayout tabs;
    private TextView banner;
    private ScrollView scroll;
    /** Holds the native page (history, logbook, settings) and its bottom tabs, in place of the scroll. */
    private LinearLayout pageHolder;
    private FrameLayout pageFrame;
    private LinearLayout bottomTabs;
    private LinearLayout toolbarActions;
    private Page page;
    /** Direction of the next content transition: 1 forward, -1 back, 0 fade. */
    private int transition;
    private View scrim;
    private LinearLayout drawer;
    private LinearLayout drawerItems, drawerFixed;
    private boolean drawerOpen;

    /** Current panel url path ("home", "lovelace", a dashboard, "light"...). */
    private String panel;
    private JSONObject config;
    private int viewIndex = -1;
    /** Paths to go back to ("/home/overview"...), for subviews and "historyBack" links. */
    private final List<String> backStack = new ArrayList<>();
    private ViewRenderer renderer;
    private CardContext cardContext;
    private HaClient.Subscription lovelaceUpdates;
    private String pendingView;
    private boolean started;
    private Dialog moreInfo;
    /** A generated panel waits for the states (it would first show up almost empty), at most a few seconds. */
    private boolean waitingForStates, statesWaitOver;
    private final Runnable statesTimeout = () -> {
        statesWaitOver = true;
        if (waitingForStates) {
            waitingForStates = false;
            openPanel(panel, pendingView);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get();
        hass = app.hass;
        if (!app.prefs.isLoggedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        buildUi();
        final String startPath = getIntent().getStringExtra(EXTRA_PATH);
        hass.addListener(this);
        hass.states.addSetListener(this);
        app.client.addStateListener(this);
        hass.start();
        hass.loadCache(() -> {
            rebuildDrawer();
            String last = app.prefs.lastDashboard();
            if (last == null || "lovelace".equals(last) && hass.panels.has(HomeStrategy.HOME_PANEL)) {
                last = defaultPanel();
            }
            if (isNativePanel(last)) last = defaultPanel();
            openPanel(last, app.prefs.lastView());
            if (startPath != null) navigate(startPath);
        });
        lovelaceUpdates = app.client.subscribe(HaClient.newCommand("subscribe_events")
                .putSafe("event_type", "lovelace_updated"), ev -> {
            JSONObject data = ev.optJSONObject("data");
            String path = data == null ? null : J.str(data, "url_path");
            if (isLovelacePanel(panel) && TextUtils.equals(path, dashboardUrl(panel))) {
                Dashboard.fetch(dashboardUrl(panel), config, this::onConfig);
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String path = intent.getStringExtra(EXTRA_PATH);
        if (path != null) navigate(path);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (app == null || !app.prefs.isLoggedIn()) return;
        started = true;
        app.client.acquire(this);
        HaService.start(this, HaService.ACTION_FOREGROUND);
        Ticker.start();
        if (renderer != null) renderer.setActive(true);
        updateBanner(app.client.state());
        if (app.prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (app.client.isConnected()) {
            // Suggestions and today's energy change over time.
            hass.loadCommonControls();
            hass.loadEnergyToday();
        }
    }

    @Override
    protected void onStop() {
        if (started) {
            started = false;
            app.client.release(this);
            HaService.start(this, HaService.ACTION_BACKGROUND);
            Ticker.stop();
            if (renderer != null) renderer.setActive(false);
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (moreInfo != null && moreInfo.isShowing()) moreInfo.dismiss();
        if (hass != null) {
            hass.removeListener(this);
            hass.states.removeSetListener(this);
            app.client.removeStateListener(this);
            app.client.unsubscribe(lovelaceUpdates);
        }
        if (renderer != null) renderer.destroy();
        if (page != null) page.destroy();
        if (root != null) root.removeCallbacks(statesTimeout);
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (config != null) showView(viewIndex, false);
    }

    // ------------------------------------------------------------------ UI

    private int screenWidthDp() {
        return (int) (getResources().getDisplayMetrics().widthPixels / Theme.density);
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Theme.background);
        LinearLayout main = Ui.vertical(this);
        root.addView(main, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        LinearLayout toolbar = Ui.horizontal(this);
        toolbar.setBackgroundColor(Theme.headerBg);
        FrameLayout menuWrap = new FrameLayout(this);
        menuButton = Ui.iconButton(this, "mdi:menu", Theme.headerText);
        menuButton.setOnClickListener(v -> {
            if (!backStack.isEmpty()) goBack();
            else openDrawer(true);
        });
        menuWrap.addView(menuButton, new FrameLayout.LayoutParams(Theme.dp(48), Theme.dp(48)));
        notificationDot = new TextView(this);
        notificationDot.setBackgroundDrawable(Ui.round(Theme.accent, 5));
        notificationDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(Theme.dp(10), Theme.dp(10),
                Gravity.TOP | Gravity.RIGHT);
        dlp.topMargin = Theme.dp(10);
        dlp.rightMargin = Theme.dp(10);
        menuWrap.addView(notificationDot, dlp);
        toolbar.addView(menuWrap, Ui.lp(Theme.dp(48), Theme.dp(48)));
        titleView = Ui.singleLine(Ui.text(this, getString(R.string.app_name), 19, Theme.headerText));
        titleView.setPadding(Theme.dp(6), 0, 0, 0);
        toolbar.addView(titleView, Ui.lp(0, Ui.WRAP, 1));
        toolbarActions = Ui.horizontal(this);
        toolbar.addView(toolbarActions, Ui.lp(Ui.WRAP, Theme.dp(48)));
        main.addView(toolbar, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));

        tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setBackgroundColor(Theme.headerBg);
        tabsScroll.setFillViewport(true);
        tabs = Ui.horizontal(this);
        tabsScroll.addView(tabs, new FrameLayout.LayoutParams(Ui.WRAP, Ui.MATCH));
        tabsScroll.setVisibility(View.GONE);
        main.addView(tabsScroll, Ui.lp(Ui.MATCH, Theme.dp(Theme.TABS_HEIGHT)));
        main.addView(Ui.divider(this));

        banner = Ui.text(this, "", 12, 0xFFFFFFFF);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(Theme.dp(8), Theme.dp(4), Theme.dp(8), Theme.dp(4));
        banner.setBackgroundColor(0xFF616161);
        banner.setVisibility(View.GONE);
        main.addView(banner, Ui.lp(Ui.MATCH, Ui.WRAP));

        FrameLayout contentFrame = new FrameLayout(this);
        main.addView(contentFrame, Ui.lp(Ui.MATCH, 0, 1));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        contentFrame.addView(scroll, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        pageHolder = Ui.vertical(this);
        pageFrame = new FrameLayout(this);
        pageHolder.addView(pageFrame, Ui.lp(Ui.MATCH, 0, 1));
        bottomTabs = Ui.horizontal(this);
        bottomTabs.setBackgroundColor(Theme.headerBg);
        pageHolder.addView(bottomTabs, Ui.lp(Ui.MATCH, Theme.dp(56)));
        pageHolder.setVisibility(View.GONE);
        contentFrame.addView(pageHolder, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        updateActions();

        scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer(true));
        root.addView(scrim, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        drawer = Ui.vertical(this);
        drawer.setBackgroundColor(Theme.sidebarBg);
        drawer.setClickable(true);
        int drawerWidth = Math.min(Theme.dp(256), getResources().getDisplayMetrics().widthPixels - Theme.dp(56));
        root.addView(drawer, new FrameLayout.LayoutParams(drawerWidth, Ui.MATCH, Gravity.LEFT));
        drawer.setVisibility(View.INVISIBLE);
        buildDrawerFrame();

        setContentView(root);
    }

    private void buildDrawerFrame() {
        LinearLayout head = Ui.horizontal(this);
        head.setPadding(Theme.dp(4), 0, Theme.dp(12), 0);
        TextView close = Ui.iconButton(this, "mdi:menu-open", Theme.sidebarIcon);
        close.setOnClickListener(v -> closeDrawer(true));
        head.addView(close, Ui.lp(Theme.dp(48), Theme.dp(48)));
        TextView t = Ui.text(this, getString(R.string.app_name), 19, Theme.sidebarText);
        t.setPadding(Theme.dp(6), 0, 0, 0);
        head.addView(t, Ui.lp(0, Ui.WRAP, 1));
        drawer.addView(head, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));
        drawer.addView(Ui.divider(this));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        drawerItems = Ui.vertical(this);
        drawerItems.setPadding(0, Theme.dp(4), 0, Theme.dp(4));
        sv.addView(drawerItems);
        drawer.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        drawerFixed = Ui.vertical(this);
        drawerFixed.setPadding(0, Theme.dp(4), 0, Theme.dp(4));
        drawer.addView(drawerFixed, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private View drawerItem(View icon, String label, boolean selected, String badge, View.OnClickListener l) {
        LinearLayout row = Ui.horizontal(this);
        row.setPadding(Theme.dp(12), 0, Theme.dp(12), 0);
        row.setBackgroundDrawable(Ui.pressable(selected ? Ui.round(Theme.sidebarSelectedBg, 8)
                : new android.graphics.drawable.ColorDrawable(0), Ui.round(Theme.rippleColor, 8)));
        row.addView(icon, Ui.lp(Theme.dp(32), Theme.dp(40)));
        TextView t = Ui.singleLine(Ui.text(this, label, 14, selected ? Theme.primary : Theme.sidebarText));
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(Theme.dp(12), 0, 0, 0);
        row.addView(t, Ui.lp(0, Ui.WRAP, 1));
        if (badge != null) {
            TextView b = Ui.text(this, badge, 12, 0xFFFFFFFF);
            b.setGravity(Gravity.CENTER);
            b.setMinWidth(Theme.dp(20));
            b.setPadding(Theme.dp(6), Theme.dp(1), Theme.dp(6), Theme.dp(1));
            b.setBackgroundDrawable(Ui.round(Theme.accent, 10));
            row.addView(b, Ui.lp(Ui.WRAP, Ui.WRAP));
        }
        row.setClickable(true);
        row.setOnClickListener(l);
        row.setLayoutParams(Ui.lpMargins(Ui.MATCH, Theme.dp(40), Theme.dp(4), Theme.dp(1), Theme.dp(4), Theme.dp(1)));
        return row;
    }

    private View drawerItem(String icon, String label, boolean selected, String badge, View.OnClickListener l) {
        return drawerItem(Ui.icon(this, icon, 22, selected ? Theme.primary : Theme.sidebarIcon), label, selected,
                badge, l);
    }

    // ------------------------------------------------------------------ panels (ha-sidebar.ts)

    private String defaultPanel() {
        return hass.panels.has(HomeStrategy.HOME_PANEL) || hass.panels.length() == 0 ? HomeStrategy.HOME_PANEL
                : "lovelace";
    }

    private String panelTitle(JSONObject p) {
        String urlPath = J.str(p, "url_path", "");
        String title = "profile".equals(urlPath) ? "profile" : J.str(p, "title");
        if (title == null) return null;
        String t = hass.localize.opt("panel." + title);
        return t != null ? t : title;
    }

    private String panelTitle(String urlPath) {
        JSONObject p = hass.panels.optJSONObject(urlPath);
        String t = p == null ? null : panelTitle(p);
        if (t == null && HomeStrategy.HOME_PANEL.equals(urlPath)) t = hass.localize.t("panel.home");
        return t;
    }

    private static String panelIcon(JSONObject p) {
        String icon = J.str(p, "icon");
        if (icon != null) return icon;
        if ("profile".equals(J.str(p, "component_name"))) return "mdi:account";
        return "mdi:view-dashboard";
    }

    /** The sidebar panels, sorted like the frontend (default first, dashboards, built-ins, then by title). */
    private List<JSONObject> sidebarPanels() {
        final String def = defaultPanel();
        List<String> order = J.strings(hass.sidebarData.opt("panelOrder"));
        List<String> hidden = J.strings(hass.sidebarData.opt("hiddenPanels"));
        List<JSONObject> list = new ArrayList<>();
        Iterator<String> it = hass.panels.keys();
        while (it.hasNext()) {
            JSONObject p = hass.panels.optJSONObject(it.next());
            if (p == null) continue;
            String url = J.str(p, "url_path", "");
            if ("profile".equals(url) || "config".equals(url) || "notfound".equals(url)) continue;
            boolean isDefault = url.equals(def);
            // Panels this app cannot show natively (map, energy, add-ons...) are left out.
            if (!isDefault && !isLovelacePanel(url) && !"history".equals(url) && !"logbook".equals(url)) continue;
            // The map dashboard is a single map card, which needs the web interface.
            if ("map".equals(url)) continue;
            if (!isDefault && (J.str(p, "title") == null || !p.optBoolean("show_in_sidebar", true)
                    || hidden.contains(url) || (!p.optBoolean("default_visible", true) && !order.contains(url)))) {
                continue;
            }
            list.add(p);
        }
        final List<String> reverse = new ArrayList<>(order);
        Collections.reverse(reverse);
        final Collator collator = Collator.getInstance();
        final String[] builtIn = {"energy", "map", "logbook", "history"};
        Collections.sort(list, (a, b) -> {
            String ua = J.str(a, "url_path", ""), ub = J.str(b, "url_path", "");
            int ia = reverse.indexOf(ua), ib = reverse.indexOf(ub);
            if (ia != ib) return ia < ib ? 1 : -1;
            if (ua.equals(def)) return -1;
            if (ub.equals(def)) return 1;
            boolean la = "lovelace".equals(J.str(a, "component_name")), lb = "lovelace".equals(J.str(b, "component_name"));
            if (la && lb) return collator.compare(J.str(a, "title", ""), J.str(b, "title", ""));
            if (la) return -1;
            if (lb) return 1;
            int sa = indexOf(builtIn, ua), sb = indexOf(builtIn, ub);
            if (sa >= 0 && sb >= 0) return sa - sb;
            if (sa >= 0) return -1;
            if (sb >= 0) return 1;
            return collator.compare(J.str(a, "title", ""), J.str(b, "title", ""));
        });
        return list;
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return -1;
    }

    private void rebuildDrawer() {
        drawerItems.removeAllViews();
        drawerFixed.removeAllViews();
        String current = panel;
        for (final JSONObject p : sidebarPanels()) {
            final String url = J.str(p, "url_path", "");
            String title = panelTitle(p);
            if (title == null) title = hass.localize.t("panel.home");
            drawerItems.addView(drawerItem(panelIcon(p), title, url.equals(current), null, v -> {
                closeDrawer(true);
                backStack.clear();
                transition = 0;
                if (isNativePanel(url)) go("/" + url);
                else openPanel(url, null);
            }));
        }
        if (hass.panels.length() == 0) {
            drawerItems.addView(drawerItem("mdi:home", hass.localize.t("panel.home"), true, null,
                    v -> closeDrawer(true)));
        }
        drawerFixed.addView(Ui.divider(this), Ui.lpMargins(Ui.MATCH, 1, 0, 0, 0, Theme.dp(4)));
        drawerFixed.addView(drawerItem("mdi:cog", hass.localize.t("panel.config"), "config".equals(current), null, v -> {
            closeDrawer(true);
            backStack.clear();
            transition = 0;
            go("/config");
        }));
        int n = hass.notifications.size();
        drawerFixed.addView(drawerItem("mdi:bell", hass.localize.t("ui.notification_drawer.title"), false,
                n > 0 ? String.valueOf(n) : null, v -> {
                    closeDrawer(false);
                    showNotifications();
                }));
        String user = J.str(hass.user, "name", "");
        drawerFixed.addView(drawerItem(userBadge(user), user, false, null, v -> {
            closeDrawer(false);
            startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_PROFILE, true));
            overridePendingTransition(R.anim.slide_in_right, R.anim.hold);
        }));
        notificationDot.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
    }

    /** The user's picture, or initials in a colored circle (ha-user-badge). */
    private View userBadge(String name) {
        AvatarView a = new AvatarView(this, 12);
        FrameLayout f = new FrameLayout(this);
        f.addView(a, new FrameLayout.LayoutParams(Theme.dp(28), Theme.dp(28), Gravity.CENTER));
        a.setCurrentUser();
        return f;
    }

    private void openDrawer(boolean animate) {
        if (drawerOpen) return;
        drawerOpen = true;
        drawer.setVisibility(View.VISIBLE);
        scrim.setVisibility(View.VISIBLE);
        int w = drawer.getLayoutParams().width;
        drawer.setTranslationX(-w);
        scrim.setAlpha(0);
        drawer.animate().translationX(0).setDuration(animate ? 200 : 0).setListener(null);
        scrim.animate().alpha(1).setDuration(animate ? 200 : 0);
    }

    private void closeDrawer(boolean animate) {
        if (!drawerOpen) return;
        drawerOpen = false;
        int w = drawer.getLayoutParams().width;
        scrim.animate().alpha(0).setDuration(animate ? 180 : 0);
        drawer.animate().translationX(-w).setDuration(animate ? 180 : 0).setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                if (!drawerOpen) {
                    drawer.setVisibility(View.INVISIBLE);
                    scrim.setVisibility(View.GONE);
                }
            }
        });
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (drawerOpen) closeDrawer(true);
            else openDrawer(true);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer(true);
        } else if (page != null && page.onBack()) {
            return;
        } else if (!backStack.isEmpty()) {
            goBack();
        } else if (!TextUtils.equals(panel, defaultPanel())) {
            transition = -1;
            openPanel(defaultPanel(), null);
        } else {
            // Keep the activity (and its state) like a home screen app.
            moveTaskToBack(true);
        }
    }

    private float edgeStartX;
    private boolean edgeTracking;

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        // Swipe from the left edge opens the drawer.
        if (!drawerOpen && ev.getActionMasked() == MotionEvent.ACTION_DOWN && ev.getX() < Theme.dp(12)
                && backStack.isEmpty()) {
            edgeStartX = ev.getX();
            edgeTracking = true;
        } else if (edgeTracking && ev.getActionMasked() == MotionEvent.ACTION_MOVE) {
            if (ev.getX() - edgeStartX > Theme.dp(40)) {
                edgeTracking = false;
                openDrawer(true);
                MotionEvent cancel = MotionEvent.obtain(ev);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                return true;
            }
        } else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            edgeTracking = false;
        }
        return super.dispatchTouchEvent(ev);
    }

    // ------------------------------------------------------------------ panel loading

    private boolean isLovelacePanel(String p) {
        if (p == null) return false;
        if ("lovelace".equals(p)) return true;
        JSONObject info = hass.panels.optJSONObject(p);
        if (info != null) return "lovelace".equals(J.str(info, "component_name"));
        for (int i = 0; i < hass.dashboards.length(); i++) {
            JSONObject d = hass.dashboards.optJSONObject(i);
            if (d != null && p.equals(J.str(d, "url_path"))) return true;
        }
        return false;
    }

    private static String dashboardUrl(String p) {
        return "lovelace".equals(p) ? null : p;
    }

    private boolean isGeneratedPanel(String p) {
        return HomeStrategy.HOME_PANEL.equals(p) || HomeStrategy.isSummaryPanel(p);
    }

    /** Shows a panel, then the given view of it (path or index, null for the first one). */
    private void openPanel(String p, String view) {
        if (p == null) p = defaultPanel();
        closePage();
        if (p.equals(panel) && config != null) {
            int index = view == null ? 0 : findView(view);
            showView(index < 0 ? 0 : index, true);
            return;
        }
        panel = p;
        config = null;
        viewIndex = -1;
        pendingView = view;
        rebuildDrawer();
        updateTitle();
        final String target = p;
        if (isGeneratedPanel(p) && !hass.states.isLoaded() && !statesWaitOver) {
            waitingForStates = true;
            showLoading();
            root.removeCallbacks(statesTimeout);
            root.postDelayed(statesTimeout, 8000);
            return;
        }
        waitingForStates = false;
        if (HomeStrategy.HOME_PANEL.equals(p)) {
            onConfig(HomeStrategy.dashboard(hass), false);
        } else if (HomeStrategy.isSummaryPanel(p)) {
            onConfig(HomeStrategy.panel(hass, p), false);
        } else if (isLovelacePanel(p)) {
            Dashboard.load(dashboardUrl(p), (cfg, fromCache) -> {
                if (TextUtils.equals(target, panel)) onConfig(cfg, fromCache);
            });
        } else {
            onConfig(unavailablePanel(p), false);
        }
    }

    /** Panels this app does not draw natively (energy, history, add-ons...). */
    private JSONObject unavailablePanel(String p) {
        JSONObject info = hass.panels.optJSONObject(p);
        String icon = info == null ? "mdi:application-outline" : panelIcon(info);
        JSONObject card = J.obj("type", "empty-state", "icon", icon, "content_only", true,
                "title", getString(R.string.panel_unavailable_title),
                "content", getString(R.string.panel_unavailable_content));
        return J.obj("views", J.arr(J.obj("type", "panel", "cards", J.arr(card))));
    }

    private void onConfig(JSONObject cfg, boolean fromCache) {
        boolean first = config == null;
        String currentViewPath = first ? null : viewPath(viewIndex);
        config = cfg;
        int index = 0;
        String wanted = pendingView != null ? pendingView : currentViewPath;
        pendingView = null;
        if (wanted != null) {
            int i = findView(wanted);
            if (i >= 0) index = i;
        }
        JSONObject v = views().optJSONObject(index);
        // A subview restored without its parent: start from the main view.
        if (first && v != null && v.optBoolean("subview", false) && backStack.isEmpty()) {
            backStack.add("/" + panel + "/" + viewPath(firstMainView()));
        }
        showView(index, first);
    }

    private int firstMainView() {
        JSONArray v = views();
        for (int i = 0; i < v.length(); i++) {
            JSONObject o = v.optJSONObject(i);
            if (o != null && !o.optBoolean("subview", false)) return i;
        }
        return 0;
    }

    private JSONArray views() {
        JSONArray v = config == null ? null : config.optJSONArray("views");
        return v == null ? new JSONArray() : v;
    }

    private String viewPath(int index) {
        JSONObject v = views().optJSONObject(index);
        if (v == null) return null;
        String p = J.str(v, "path");
        return p != null ? p : String.valueOf(index);
    }

    private int findView(String pathOrIndex) {
        JSONArray v = views();
        for (int i = 0; i < v.length(); i++) {
            JSONObject o = v.optJSONObject(i);
            if (o != null && pathOrIndex.equals(J.str(o, "path"))) return i;
        }
        try {
            int i = Integer.parseInt(pathOrIndex);
            if (i >= 0 && i < v.length()) return i;
        } catch (NumberFormatException ignored) {
        }
        return -1;
    }

    /** Whether a view is visible to the current user (the "visible" option). */
    private boolean viewVisible(JSONObject v) {
        if (v.optBoolean("subview", false)) return false;
        Object vis = v.opt("visible");
        if (vis instanceof Boolean) return (Boolean) vis;
        if (vis instanceof JSONArray) {
            String uid = hass.userId();
            JSONArray arr = (JSONArray) vis;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && TextUtils.equals(uid, J.str(o, "user"))) return true;
            }
            return uid == null;
        }
        return true;
    }

    private void showView(int index, boolean resetScroll) {
        JSONArray v = views();
        if (v.length() == 0) return;
        if (index < 0 || index >= v.length()) index = 0;
        JSONObject view = v.optJSONObject(index);
        if (view == null) return;
        int oldIndex = viewIndex;
        viewIndex = index;
        if (renderer != null) renderer.destroy();
        cardContext = new CardContext(this, this, screenWidthDp());
        renderer = new ViewRenderer(cardContext);
        long t0 = System.nanoTime();
        View content = renderer.render(view);
        int scrollY = scroll.getScrollY();
        scroll.removeAllViews();
        scroll.addView(content, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        if (oldIndex != index || resetScroll) animateIn(content);
        if (resetScroll || oldIndex != index) scroll.scrollTo(0, 0);
        else scroll.post(() -> scroll.scrollTo(0, scrollY));
        android.util.Log.d(TAG, "view rendered in " + (System.nanoTime() - t0) / 1000000 + " ms");
        if (!started) renderer.setActive(false);
        if (!view.optBoolean("subview", false) && !HomeStrategy.isSummaryPanel(panel)) {
            app.prefs.setLast(panel, viewPath(index));
        }
        updateTitle();
        updateTabs();
    }

    private void updateTitle() {
        if (page != null) {
            titleView.setText(page.title());
            menuButton.setText(Mdi.glyph(!backStack.isEmpty() ? "mdi:arrow-left" : "mdi:menu"));
            return;
        }
        JSONObject view = views().optJSONObject(Math.max(0, viewIndex));
        String title = null;
        boolean sub = view != null && view.optBoolean("subview", false);
        if (sub || HomeStrategy.isSummaryPanel(panel)) title = J.str(view, "title");
        if (title == null && config != null && !Dashboard.isGenerated(config)) title = J.str(config, "title");
        if (title == null) title = panelTitle(panel);
        if (title == null && isLovelacePanel(panel)) {
            for (int i = 0; i < hass.dashboards.length(); i++) {
                JSONObject d = hass.dashboards.optJSONObject(i);
                if (d != null && panel.equals(J.str(d, "url_path"))) title = J.str(d, "title");
            }
        }
        titleView.setText(title == null ? getString(R.string.app_name) : title);
        menuButton.setText(Mdi.glyph(!backStack.isEmpty() ? "mdi:arrow-left" : "mdi:menu"));
    }

    private void updateTabs() {
        tabs.removeAllViews();
        JSONArray v = views();
        JSONObject current = v.optJSONObject(Math.max(0, viewIndex));
        boolean sub = current != null && current.optBoolean("subview", false);
        int visible = 0;
        for (int i = 0; i < v.length(); i++) {
            JSONObject o = v.optJSONObject(i);
            if (o != null && viewVisible(o)) visible++;
        }
        if (visible < 2 || sub) {
            tabsScroll.setVisibility(View.GONE);
            return;
        }
        tabsScroll.setVisibility(View.VISIBLE);
        View selectedTab = null;
        for (int i = 0; i < v.length(); i++) {
            JSONObject o = v.optJSONObject(i);
            if (o == null || !viewVisible(o)) continue;
            final int index = i;
            boolean selected = i == viewIndex;
            View tab = tab(o, selected);
            tab.setOnClickListener(x -> {
                if (index != viewIndex) showView(index, true);
            });
            tabs.addView(tab, Ui.lp(Ui.WRAP, Ui.MATCH));
            if (selected) selectedTab = tab;
        }
        final View sel = selectedTab;
        if (sel != null) {
            tabsScroll.post(() -> {
                int x = sel.getLeft() - (tabsScroll.getWidth() - sel.getWidth()) / 2;
                tabsScroll.smoothScrollTo(Math.max(0, x), 0);
            });
        }
    }

    private View tab(JSONObject view, boolean selected) {
        int color = selected ? Theme.primary : Theme.alpha(Theme.headerText, 0.7f);
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundDrawable(Ui.pressableRect());
        f.setClickable(true);
        String icon = J.str(view, "icon");
        View content;
        if (icon != null) {
            content = Ui.icon(this, icon, 22, color);
            f.setMinimumWidth(Theme.dp(52));
        } else {
            TextView t = Ui.singleLine(Ui.text(this, J.str(view, "title", J.str(view, "path", "?")), 14, color));
            t.setTypeface(Ui.MEDIUM);
            t.setGravity(Gravity.CENTER);
            content = t;
            f.setMinimumWidth(Theme.dp(64));
        }
        f.setPadding(Theme.dp(12), 0, Theme.dp(12), 0);
        f.addView(content, new FrameLayout.LayoutParams(Ui.WRAP, Ui.MATCH, Gravity.CENTER));
        if (selected) {
            View line = new View(this);
            line.setBackgroundColor(Theme.primary);
            f.addView(line, new FrameLayout.LayoutParams(Ui.MATCH, Theme.dp(2), Gravity.BOTTOM));
        }
        return f;
    }

    private String currentPath() {
        if (page != null) return page.path;
        return "/" + panel + (viewIndex >= 0 ? "/" + viewPath(viewIndex) : "");
    }

    private void goBack() {
        if (backStack.isEmpty()) return;
        String path = backStack.remove(backStack.size() - 1);
        transition = -1;
        go(path);
    }

    private void showLoading() {
        if (renderer != null) {
            renderer.destroy();
            renderer = null;
        }
        scroll.removeAllViews();
        FrameLayout f = new FrameLayout(this);
        android.widget.ProgressBar spinner = new android.widget.ProgressBar(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Theme.dp(40), Theme.dp(40),
                Gravity.CENTER_HORIZONTAL);
        lp.topMargin = Theme.dp(120);
        f.addView(spinner, lp);
        scroll.addView(f, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
    }

    /** Slides (forward / back) or fades new content in. */
    private void animateIn(View v) {
        int dir = transition;
        transition = 0;
        v.setAlpha(0f);
        v.setTranslationX(dir * Theme.dp(32));
        v.animate().alpha(1f).translationX(0).setDuration(200)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).withLayer();
    }

    // ------------------------------------------------------------------ native pages

    private static boolean isNativePanel(String p) {
        return "config".equals(p) || "history".equals(p) || "logbook".equals(p);
    }

    /** The toolbar buttons: the page's own, or search and Assist on dashboards. */
    private void updateActions() {
        toolbarActions.removeAllViews();
        if (page != null) {
            page.addActions(toolbarActions);
            return;
        }
        TextView search = Ui.iconButton(this, "mdi:magnify", Theme.headerText);
        search.setOnClickListener(v -> EntityPicker.show(this, hass.localize.t("ui.panel.lovelace.menu.search_entities"),
                null, this::openMoreInfo, null));
        toolbarActions.addView(search, Ui.lp(Theme.dp(44), Theme.dp(48)));
        TextView assist = Ui.iconButton(this, "mdi:comment-processing-outline", Theme.headerText);
        assist.setOnClickListener(v -> openAssist());
        toolbarActions.addView(assist, Ui.lp(Theme.dp(44), Theme.dp(48)));
    }

    private void showPage(String path) {
        Page next = ConfigPages.create(this, this, path);
        if (next == null) return;
        if (page != null) page.destroy();
        page = next;
        String p = path.replaceFirst("^/", "").split("[/?]")[0];
        boolean panelChanged = !p.equals(panel);
        panel = p;
        config = null;
        viewIndex = -1;
        if (renderer != null) {
            renderer.destroy();
            renderer = null;
        }
        scroll.removeAllViews();
        scroll.setVisibility(View.GONE);
        tabsScroll.setVisibility(View.GONE);
        pageFrame.removeAllViews();
        View v = page.view();
        if (page.scrolls()) {
            ScrollView sv = new ScrollView(this);
            sv.setFillViewport(true);
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            v = sv;
        }
        pageFrame.addView(v, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        pageHolder.setVisibility(View.VISIBLE);
        animateIn(v);
        updateBottomTabs();
        updateActions();
        updateTitle();
        if (panelChanged) rebuildDrawer();
    }

    private void closePage() {
        if (page == null) return;
        page.destroy();
        page = null;
        pageFrame.removeAllViews();
        pageHolder.setVisibility(View.GONE);
        scroll.setVisibility(View.VISIBLE);
        updateActions();
    }

    /** The page's tabs at the bottom, like hass-tabs-subpage on narrow screens. */
    private void updateBottomTabs() {
        bottomTabs.removeAllViews();
        Page.Tab[] tabs = page == null ? null : page.tabs();
        if (tabs == null || tabs.length < 2) {
            bottomTabs.setVisibility(View.GONE);
            return;
        }
        bottomTabs.setVisibility(View.VISIBLE);
        String selected = page.tabPath();
        for (final Page.Tab t : tabs) {
            boolean sel = t.path.equals(selected);
            int color = sel ? Theme.primary : Theme.alpha(Theme.headerText, 0.7f);
            LinearLayout item = Ui.vertical(this);
            item.setGravity(Gravity.CENTER);
            item.setBackgroundDrawable(Ui.pressableRect());
            item.setClickable(true);
            item.addView(Ui.icon(this, t.icon, 22, color));
            TextView label = Ui.singleLine(Ui.text(this, t.label, 12, color));
            label.setGravity(Gravity.CENTER);
            if (sel) label.setTypeface(Ui.MEDIUM);
            item.addView(label, Ui.lp(Ui.MATCH, Ui.WRAP));
            item.setOnClickListener(v -> {
                if (!t.path.equals(page.tabPath())) replace(t.path);
            });
            bottomTabs.addView(item, Ui.lp(0, Ui.MATCH, 1));
        }
    }

    @Override
    public void replace(String path) {
        transition = 0;
        showPage(path);
    }

    @Override
    public void pageChanged(Page p) {
        if (p != page) return;
        updateTitle();
        updateActions();
        updateBottomTabs();
    }

    // ------------------------------------------------------------------ CardContext.Host

    @Override
    public void openMoreInfo(String entityId) {
        if (entityId == null) return;
        if (moreInfo != null && moreInfo.isShowing()) moreInfo.dismiss();
        moreInfo = MoreInfo.show(this, this, entityId);
    }

    /**
     * Navigates like the frontend: "/panel/view", a view path relative to the current panel, or
     * "entityId:..." (notification links). "historyBack=1" and subviews can be left with the back arrow.
     */
    @Override
    public void navigate(String path) {
        if (path == null || path.isEmpty()) return;
        if (path.startsWith("entityId:")) {
            openMoreInfo(path.substring("entityId:".length()));
            return;
        }
        boolean historyBack = path.contains("historyBack=1");
        int q = path.indexOf('?');
        String query = q >= 0 ? path.substring(q) : "";
        if (q >= 0) path = path.substring(0, q);
        int h = path.indexOf('#');
        if (h >= 0) path = path.substring(0, h);
        if (path.isEmpty()) return;
        String target = path.startsWith("/") ? path : "/" + panel + "/" + path;
        String targetPanel = target.substring(1).split("/")[0];
        if (isNativePanel(targetPanel)) {
            // Deeper settings pages come back to the page they were opened from.
            if (historyBack || page != null && targetPanel.equals(panel)) backStack.add(currentPath());
            else backStack.clear();
            transition = 1;
            go(target + query.replace("&historyBack=1", "").replace("?historyBack=1", ""));
            return;
        }
        boolean intoSubview = false;
        if (targetPanel.equals(panel) && config != null) {
            String[] parts = target.substring(1).split("/");
            int i = parts.length > 1 ? findView(parts[1]) : -1;
            JSONObject v = i >= 0 ? views().optJSONObject(i) : null;
            intoSubview = v != null && v.optBoolean("subview", false);
        }
        if (historyBack || intoSubview) backStack.add(currentPath());
        else backStack.clear();
        transition = historyBack || intoSubview ? 1 : 0;
        go(target);
    }

    /** Opens an absolute path without touching the back stack. */
    private void go(String path) {
        String[] parts = path.replaceFirst("^/", "").split("[/?]");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        String p = parts[0];
        String view = parts.length > 1 ? parts[1] : null;
        if ("profile".equals(p) || path.startsWith("/config/companion")) {
            // The profile and this app's settings are their own screens.
            if (!backStack.isEmpty()) backStack.remove(backStack.size() - 1);
            transition = 0;
            startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_PROFILE,
                    "profile".equals(p)));
            overridePendingTransition(R.anim.slide_in_right, R.anim.hold);
            return;
        }
        if (isNativePanel(p)) {
            if (ConfigPages.create(this, this, path) == null) {
                app.toast(getString(R.string.unsupported_card, path));
                if (!backStack.isEmpty()) backStack.remove(backStack.size() - 1);
                return;
            }
            showPage(path);
            return;
        }
        if (!hass.panels.has(p) && !isLovelacePanel(p) && !isGeneratedPanel(p) && hass.panels.length() > 0) {
            app.toast(getString(R.string.unsupported_card, path));
            if (!backStack.isEmpty()) backStack.remove(backStack.size() - 1);
            return;
        }
        openPanel(p, view);
        updateTitle();
    }

    @Override
    public void openAssist() {
        startActivity(new Intent(this, AssistActivity.class));
    }

    // ------------------------------------------------------------------ listeners

    @Override
    public void onHassChanged(int what) {
        if (page != null) {
            page.onHassChanged(what);
            if ((what & (Hass.CHANGED_TRANSLATIONS | Hass.CHANGED_PANELS)) != 0) updateTitle();
        }
        if ((what & (Hass.CHANGED_DASHBOARDS | Hass.CHANGED_NOTIFICATIONS | Hass.CHANGED_USER
                | Hass.CHANGED_PANELS)) != 0) {
            rebuildDrawer();
            updateTitle();
        }
        if ((what & (Hass.CHANGED_TRANSLATIONS | Hass.CHANGED_ICONS | Hass.CHANGED_USER)) != 0 && config != null
                && page == null) {
            // Texts and icons come from these: redraw the current view.
            showView(viewIndex, false);
        }
        if ((what & (Hass.CHANGED_REGISTRIES | Hass.CHANGED_HOME | Hass.CHANGED_PANELS | Hass.CHANGED_CONFIG)) != 0
                && config != null && Dashboard.isGenerated(config)) {
            scheduleRegenerate();
        }
    }

    @Override
    public void onEntitySetChanged() {
        if (waitingForStates && hass.states.isLoaded()) {
            waitingForStates = false;
            root.removeCallbacks(statesTimeout);
            openPanel(panel, pendingView);
            return;
        }
        if (config != null && Dashboard.isGenerated(config)) scheduleRegenerate();
    }

    private void scheduleRegenerate() {
        root.removeCallbacks(regenerateRunnable);
        root.postDelayed(regenerateRunnable, 600);
    }

    private final Runnable regenerateRunnable = this::regenerate;

    private void regenerate() {
        if (config == null) return;
        JSONObject cfg;
        if (HomeStrategy.HOME_PANEL.equals(panel)) cfg = HomeStrategy.dashboard(hass);
        else if (HomeStrategy.isSummaryPanel(panel)) cfg = HomeStrategy.panel(hass, panel);
        else cfg = Generator.generate(hass);
        if (cfg.toString().equals(config.toString())) return;
        onConfig(cfg, false);
    }

    @Override
    public void onStateChanged(HaClient.State state) {
        updateBanner(state);
        if (state == HaClient.State.CONNECTED) {
            if (isLovelacePanel(panel)) Dashboard.fetch(dashboardUrl(panel), config, this::onConfig);
        } else if (state == HaClient.State.AUTH_FAILED) {
            app.prefs.setTokens(null, null, 0);
            app.client.clearAuthFailure();
            app.toast(getString(R.string.session_expired));
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        }
    }

    private final Runnable showBanner = () -> banner.setVisibility(View.VISIBLE);

    private void updateBanner(HaClient.State state) {
        banner.removeCallbacks(showBanner);
        if (state == HaClient.State.CONNECTED) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setText(state == HaClient.State.CONNECTING ? R.string.connecting : R.string.disconnected);
        // Short reconnections are not worth a banner.
        if (banner.getVisibility() != View.VISIBLE) banner.postDelayed(showBanner, 2500);
    }

    // ------------------------------------------------------------------ notifications

    private void showNotifications() {
        Localize l = hass.localize;
        LinearLayout list = Ui.vertical(this);
        list.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(16), Theme.dp(8));
        if (hass.notifications.isEmpty()) {
            list.addView(Ui.text(this, l.t("ui.notification_drawer.empty"), 14, Theme.textSecondary));
        }
        for (final JSONObject n : hass.notifications.values()) {
            if (n == null) continue;
            final LinearLayout item = Ui.vertical(this);
            item.setPadding(0, Theme.dp(8), 0, Theme.dp(8));
            String title = J.str(n, "title");
            if (title != null) item.addView(Ui.title(this, title, 15));
            TextView msg = Ui.text(this, Markdown.toSpanned(J.str(n, "message", "")), 14, Theme.textPrimary);
            msg.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            msg.setLinkTextColor(Theme.primary);
            item.addView(msg);
            long created = app.format.parseIso(J.str(n, "created_at"));
            LinearLayout foot = Ui.horizontal(this);
            foot.addView(Ui.text(this, created > 0 ? app.format.relative(created) : "", 12, Theme.textSecondary),
                    Ui.lp(0, Ui.WRAP, 1));
            TextView dismiss = Ui.button(this, getString(R.string.dismiss), false);
            dismiss.setOnClickListener(v -> {
                app.client.callService("persistent_notification", "dismiss", null,
                        J.obj("notification_id", J.str(n, "notification_id")));
                ((ViewGroup) item.getParent()).removeView(item);
            });
            foot.addView(dismiss);
            item.addView(foot);
            list.addView(item, Ui.lp(Ui.MATCH, Ui.WRAP));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        AlertDialog.Builder b = new AlertDialog.Builder(this, Theme.dark ? AlertDialog.THEME_HOLO_DARK
                : AlertDialog.THEME_HOLO_LIGHT)
                .setTitle(l.t("ui.notification_drawer.title"))
                .setView(sv)
                .setPositiveButton(l.t("ui.notification_drawer.close"), null);
        if (hass.notifications.size() > 1) {
            b.setNeutralButton(l.t("ui.notification_drawer.dismiss_all"), (d, w) -> {
                for (JSONObject n : new ArrayList<>(hass.notifications.values())) {
                    app.client.callService("persistent_notification", "dismiss", null,
                            J.obj("notification_id", J.str(n, "notification_id")));
                }
            });
        }
        b.show();
    }
}
