package io.homeassistant.legacy.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.AlertDialog;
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

import java.util.ArrayList;
import java.util.List;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.companion.HaService;
import io.homeassistant.legacy.core.EntityStore;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.lovelace.Dashboard;
import io.homeassistant.legacy.lovelace.Generator;
import io.homeassistant.legacy.lovelace.Ticker;
import io.homeassistant.legacy.lovelace.ViewRenderer;
import io.homeassistant.legacy.util.J;

/**
 * The main screen: toolbar, view tabs, the current Lovelace view, and the sidebar drawer with dashboards,
 * notifications and settings.
 */
public final class MainActivity extends Activity implements CardContext.Host, Hass.Listener,
        HaClient.StateListener, EntityStore.SetListener {
    public static final String EXTRA_PATH = "path";

    private App app;
    private Hass hass;
    private FrameLayout root;
    private LinearLayout toolbar;
    private TextView titleView, menuButton, notificationDot;
    private HorizontalScrollView tabsScroll;
    private LinearLayout tabs;
    private TextView banner;
    private ScrollView scroll;
    private View scrim;
    private LinearLayout drawer;
    private LinearLayout drawerItems;
    private boolean drawerOpen;

    /** Current dashboard (null = default) and its config. */
    private String dashboardPath;
    private JSONObject config;
    private int viewIndex = -1;
    /** Parent view index when showing a subview. */
    private final List<Integer> viewStack = new ArrayList<>();
    private ViewRenderer renderer;
    private CardContext cardContext;
    private HaClient.Subscription lovelaceUpdates;
    private String pendingPath;
    private boolean started;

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
        dashboardPath = app.prefs.lastDashboard();
        pendingPath = getIntent().getStringExtra(EXTRA_PATH);
        hass.addListener(this);
        hass.states.addSetListener(this);
        app.client.addStateListener(this);
        hass.start();
        hass.loadCache(() -> {
            rebuildDrawer();
            loadDashboard(dashboardPath);
        });
        lovelaceUpdates = app.client.subscribe(HaClient.newCommand("subscribe_events")
                .putSafe("event_type", "lovelace_updated"), ev -> {
            JSONObject data = ev.optJSONObject("data");
            String path = data == null ? null : J.str(data, "url_path");
            if (TextUtils.equals(path, dashboardPath)) Dashboard.fetch(dashboardPath, config, this::onConfig);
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
        if (hass != null) {
            hass.removeListener(this);
            hass.states.removeSetListener(this);
            app.client.removeStateListener(this);
            app.client.unsubscribe(lovelaceUpdates);
        }
        if (renderer != null) renderer.destroy();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Width changed: lay the view out again.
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

        toolbar = Ui.horizontal(this);
        toolbar.setBackgroundColor(Theme.headerBg);
        FrameLayout menuWrap = new FrameLayout(this);
        menuButton = Ui.iconButton(this, "mdi:menu", Theme.headerText);
        menuButton.setOnClickListener(v -> {
            if (!viewStack.isEmpty()) goBackFromSubview();
            else openDrawer(true);
        });
        menuWrap.addView(menuButton, new FrameLayout.LayoutParams(Theme.dp(48), Theme.dp(48)));
        notificationDot = new TextView(this);
        notificationDot.setBackgroundDrawable(Ui.round(Theme.accent, 5));
        notificationDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(Theme.dp(10), Theme.dp(10), Gravity.TOP | Gravity.RIGHT);
        dlp.topMargin = Theme.dp(10);
        dlp.rightMargin = Theme.dp(10);
        menuWrap.addView(notificationDot, dlp);
        toolbar.addView(menuWrap, Ui.lp(Theme.dp(48), Theme.dp(48)));
        titleView = Ui.singleLine(Ui.title(this, getString(R.string.app_name), 18));
        titleView.setTextColor(Theme.headerText);
        titleView.setPadding(Theme.dp(4), 0, 0, 0);
        toolbar.addView(titleView, Ui.lp(0, Ui.WRAP, 1));
        TextView search = Ui.iconButton(this, "mdi:magnify", Theme.headerText);
        search.setOnClickListener(v -> EntityPicker.show(this, getString(R.string.search_entities), null,
                this::openMoreInfo, null));
        toolbar.addView(search, Ui.lp(Theme.dp(44), Theme.dp(48)));
        TextView assist = Ui.iconButton(this, "mdi:comment-processing-outline", Theme.headerText);
        assist.setOnClickListener(v -> openAssist());
        toolbar.addView(assist, Ui.lp(Theme.dp(44), Theme.dp(48)));
        main.addView(toolbar, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));

        tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setBackgroundColor(Theme.headerBg);
        tabsScroll.setFillViewport(true);
        tabs = Ui.horizontal(this);
        tabsScroll.addView(tabs, new FrameLayout.LayoutParams(Ui.WRAP, Ui.MATCH));
        tabsScroll.setVisibility(View.GONE);
        main.addView(tabsScroll, Ui.lp(Ui.MATCH, Theme.dp(Theme.TABS_HEIGHT)));

        banner = Ui.text(this, "", 12, 0xFFFFFFFF);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(Theme.dp(8), Theme.dp(4), Theme.dp(8), Theme.dp(4));
        banner.setBackgroundColor(0xFF616161);
        banner.setVisibility(View.GONE);
        main.addView(banner, Ui.lp(Ui.MATCH, Ui.WRAP));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        main.addView(scroll, Ui.lp(Ui.MATCH, 0, 1));

        scrim = new View(this);
        scrim.setBackgroundColor(0x80000000);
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
        head.setPadding(Theme.dp(12), 0, Theme.dp(12), 0);
        TextView close = Ui.iconButton(this, "mdi:menu-open", Theme.sidebarIcon);
        close.setOnClickListener(v -> closeDrawer(true));
        head.addView(close, Ui.lp(Theme.dp(40), Theme.dp(48)));
        TextView t = Ui.title(this, getString(R.string.app_name), 18);
        t.setTextColor(Theme.sidebarText);
        t.setPadding(Theme.dp(8), 0, 0, 0);
        head.addView(t, Ui.lp(0, Ui.WRAP, 1));
        drawer.addView(head, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));
        drawer.addView(Ui.divider(this));
        ScrollView sv = new ScrollView(this);
        drawerItems = Ui.vertical(this);
        drawerItems.setPadding(0, Theme.dp(4), 0, Theme.dp(4));
        sv.addView(drawerItems);
        drawer.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
    }

    private View drawerItem(String icon, String label, boolean selected, String badge, View.OnClickListener l) {
        LinearLayout row = Ui.horizontal(this);
        row.setPadding(Theme.dp(12), 0, Theme.dp(12), 0);
        row.setBackgroundDrawable(Ui.pressable(selected ? Ui.round(Theme.sidebarSelectedBg, 4)
                : new android.graphics.drawable.ColorDrawable(0), Ui.round(Theme.rippleColor, 4)));
        row.addView(Ui.icon(this, icon, 22, selected ? Theme.primary : Theme.sidebarIcon),
                Ui.lp(Theme.dp(40), Theme.dp(44)));
        TextView t = Ui.singleLine(Ui.text(this, label, 14, selected ? Theme.primary : Theme.sidebarText));
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(Theme.dp(8), 0, 0, 0);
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
        LinearLayout.LayoutParams lp = Ui.lpMargins(Ui.MATCH, Theme.dp(44), Theme.dp(4), 0, Theme.dp(4), 0);
        row.setLayoutParams(lp);
        return row;
    }

    private void rebuildDrawer() {
        drawerItems.removeAllViews();
        // Default dashboard, then the dashboards shown in the sidebar.
        String defaultTitle = getString(R.string.overview);
        drawerItems.addView(drawerItem("mdi:view-dashboard", defaultTitle, dashboardPath == null, null,
                v -> selectDashboard(null)));
        JSONArray dashboards = hass.dashboards;
        for (int i = 0; i < dashboards.length(); i++) {
            final JSONObject d = dashboards.optJSONObject(i);
            if (d == null || !d.optBoolean("show_in_sidebar", true)) continue;
            if (d.optBoolean("require_admin", false) && !hass.isAdmin()) continue;
            final String path = J.str(d, "url_path");
            drawerItems.addView(drawerItem(J.str(d, "icon", "mdi:view-dashboard"), J.str(d, "title", path),
                    TextUtils.equals(path, dashboardPath), null, v -> selectDashboard(path)));
        }
        View sep = Ui.divider(this);
        LinearLayout.LayoutParams slp = Ui.lpMargins(Ui.MATCH, 1, 0, Theme.dp(4), 0, Theme.dp(4));
        drawerItems.addView(sep, slp);
        int n = hass.notifications.size();
        drawerItems.addView(drawerItem("mdi:bell-outline", getString(R.string.notifications), false,
                n > 0 ? String.valueOf(n) : null, v -> {
                    closeDrawer(false);
                    showNotifications();
                }));
        drawerItems.addView(drawerItem("mdi:cog", getString(R.string.settings), false, null, v -> {
            closeDrawer(false);
            startActivity(new Intent(this, SettingsActivity.class));
        }));
        notificationDot.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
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
        } else if (!viewStack.isEmpty()) {
            goBackFromSubview();
        } else {
            // Keep the activity (and its state) like a home screen app.
            moveTaskToBack(true);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        // Swipe from the left edge opens the drawer.
        if (!drawerOpen && ev.getActionMasked() == MotionEvent.ACTION_DOWN && ev.getX() < Theme.dp(12)
                && viewStack.isEmpty()) {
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

    private float edgeStartX;
    private boolean edgeTracking;

    // ------------------------------------------------------------------ dashboards

    private void selectDashboard(String path) {
        closeDrawer(true);
        if (TextUtils.equals(path, dashboardPath) && config != null) {
            if (viewIndex != 0 || !viewStack.isEmpty()) {
                viewStack.clear();
                showView(0, true);
            }
            return;
        }
        loadDashboard(path);
    }

    private void loadDashboard(String path) {
        dashboardPath = path;
        config = null;
        viewIndex = -1;
        viewStack.clear();
        rebuildDrawer();
        updateTitle();
        Dashboard.load(path, (cfg, fromCache) -> {
            if (!TextUtils.equals(path, dashboardPath)) return;
            onConfig(cfg, fromCache);
        });
    }

    private void onConfig(JSONObject cfg, boolean fromCache) {
        boolean first = config == null;
        String currentViewPath = first ? null : viewPath(viewIndex);
        config = cfg;
        int index = 0;
        if (pendingPath != null) {
            String p = pendingPath;
            pendingPath = null;
            navigate(p);
            if (viewIndex >= 0) return;
        }
        String wanted = currentViewPath != null ? currentViewPath
                : TextUtils.equals(dashboardPath, app.prefs.lastDashboard()) ? app.prefs.lastView() : null;
        if (wanted != null) {
            int i = findView(wanted);
            if (i >= 0) index = i;
        }
        showView(index, first);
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
        if (resetScroll || oldIndex != index) scroll.scrollTo(0, 0);
        else scroll.post(() -> scroll.scrollTo(0, scrollY));
        android.util.Log.d("Main", "view rendered in " + (System.nanoTime() - t0) / 1000000 + " ms");
        if (!started) renderer.setActive(false);
        if (!view.optBoolean("subview", false)) app.prefs.setLast(dashboardPath, viewPath(index));
        updateTitle();
        updateTabs();
    }

    private void updateTitle() {
        JSONObject view = views().optJSONObject(Math.max(0, viewIndex));
        String title = null;
        boolean sub = view != null && view.optBoolean("subview", false) && !viewStack.isEmpty();
        if (sub) title = J.str(view, "title");
        if (title == null && config != null) title = J.str(config, "title");
        if (title == null) {
            if (dashboardPath == null) {
                title = J.str(hass.config, "location_name", getString(R.string.overview));
            } else {
                for (int i = 0; i < hass.dashboards.length(); i++) {
                    JSONObject d = hass.dashboards.optJSONObject(i);
                    if (d != null && dashboardPath.equals(J.str(d, "url_path"))) title = J.str(d, "title");
                }
            }
        }
        // Single view: the view title is more specific.
        if (!sub && views().length() == 1 && view != null && J.str(view, "title") != null && config != null
                && J.str(config, "title") == null) {
            title = J.str(view, "title");
        }
        titleView.setText(title == null ? getString(R.string.app_name) : title);
        menuButton.setText(Mdi.glyph(sub ? "mdi:arrow-left" : "mdi:menu"));
    }

    private void updateTabs() {
        tabs.removeAllViews();
        JSONArray v = views();
        boolean sub = !viewStack.isEmpty();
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
        int color = selected ? Theme.headerText : Theme.alpha(Theme.headerText, 0.7f);
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundDrawable(Ui.pressableRect());
        f.setClickable(true);
        String icon = J.str(view, "icon");
        View content;
        if (icon != null) {
            content = Ui.icon(this, icon, 22, color);
            f.setMinimumWidth(Theme.dp(52));
        } else {
            TextView t = Ui.singleLine(Ui.text(this, J.str(view, "title", J.str(view, "path", "?")).toUpperCase(),
                    13, color));
            t.setTypeface(Ui.MEDIUM);
            t.setGravity(Gravity.CENTER);
            content = t;
            f.setMinimumWidth(Theme.dp(64));
        }
        f.setPadding(Theme.dp(12), 0, Theme.dp(12), 0);
        f.addView(content, new FrameLayout.LayoutParams(Ui.WRAP, Ui.MATCH, Gravity.CENTER));
        if (selected) {
            View line = new View(this);
            line.setBackgroundColor(Theme.headerText);
            f.addView(line, new FrameLayout.LayoutParams(Ui.MATCH, Theme.dp(2), Gravity.BOTTOM));
        }
        return f;
    }

    private void goBackFromSubview() {
        if (viewStack.isEmpty()) return;
        JSONObject view = views().optJSONObject(viewIndex);
        String back = view == null ? null : J.str(view, "back_path");
        int parent = viewStack.remove(viewStack.size() - 1);
        if (back != null) {
            viewStack.clear();
            navigate(back);
            return;
        }
        showView(parent, true);
    }

    // ------------------------------------------------------------------ CardContext.Host

    @Override
    public void openMoreInfo(String entityId) {
        if (entityId == null) return;
        MoreInfo.show(this, this, entityId);
    }

    @Override
    public void navigate(String path) {
        if (path == null) return;
        if (path.startsWith("entityId:")) {
            openMoreInfo(path.substring("entityId:".length()));
            return;
        }
        // Strip query and hash ("?edit=1", "#...").
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        int h = path.indexOf('#');
        if (h >= 0) path = path.substring(0, h);
        if (path.startsWith("/")) path = path.substring(1);
        String[] parts = path.split("/");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        String dash = parts[0];
        String view = parts.length > 1 ? parts[1] : null;
        String target = "lovelace".equals(dash) ? null : dash;
        boolean isDashboard = target == null;
        for (int i = 0; !isDashboard && i < hass.dashboards.length(); i++) {
            JSONObject d = hass.dashboards.optJSONObject(i);
            if (d != null && dash.equals(J.str(d, "url_path"))) isDashboard = true;
        }
        if (!isDashboard) {
            app.toast(getString(R.string.unsupported_card, "/" + path));
            return;
        }
        if (!TextUtils.equals(target, dashboardPath) || config == null) {
            pendingPath = "/" + path;
            if (!TextUtils.equals(target, dashboardPath)) loadDashboard(target);
            return;
        }
        int index = view == null ? 0 : findView(view);
        if (index < 0) index = 0;
        JSONObject v = views().optJSONObject(index);
        if (v != null && v.optBoolean("subview", false) && viewIndex >= 0) {
            viewStack.add(viewIndex);
        } else {
            viewStack.clear();
        }
        showView(index, true);
    }

    @Override
    public void openAssist() {
        startActivity(new Intent(this, AssistActivity.class));
    }

    // ------------------------------------------------------------------ listeners

    @Override
    public void onHassChanged(int what) {
        if ((what & (Hass.CHANGED_DASHBOARDS | Hass.CHANGED_NOTIFICATIONS | Hass.CHANGED_USER)) != 0) {
            rebuildDrawer();
            updateTitle();
        }
        if ((what & (Hass.CHANGED_TRANSLATIONS | Hass.CHANGED_ICONS | Hass.CHANGED_USER)) != 0 && config != null) {
            // Texts and icons come from these: redraw the current view.
            showView(viewIndex, false);
        }
        if ((what & Hass.CHANGED_REGISTRIES) != 0 && config != null && Dashboard.isGenerated(config)) {
            regenerate();
        }
    }

    @Override
    public void onEntitySetChanged() {
        if (config != null && Dashboard.isGenerated(config)) {
            root.removeCallbacks(regenerateRunnable);
            root.postDelayed(regenerateRunnable, 1000);
        }
    }

    private final Runnable regenerateRunnable = this::regenerate;

    private void regenerate() {
        JSONObject cfg = Generator.generate(hass);
        if (cfg.toString().equals(config.toString())) return;
        onConfig(cfg, false);
    }

    @Override
    public void onStateChanged(HaClient.State state) {
        updateBanner(state);
        if (state == HaClient.State.CONNECTED) {
            Dashboard.fetch(dashboardPath, config, this::onConfig);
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
        LinearLayout list = Ui.vertical(this);
        list.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(16), Theme.dp(8));
        if (hass.notifications.isEmpty()) {
            list.addView(Ui.text(this, getString(R.string.no_notifications), 14, Theme.textSecondary));
        }
        for (final JSONObject n : hass.notifications.values()) {
            if (n == null) continue;
            LinearLayout item = Ui.vertical(this);
            item.setPadding(0, Theme.dp(8), 0, Theme.dp(8));
            String title = J.str(n, "title");
            if (title != null) item.addView(Ui.title(this, title, 15));
            TextView msg = Ui.text(this, Markdown.toSpanned(J.str(n, "message", "")), 14, Theme.textPrimary);
            msg.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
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
                .setTitle(R.string.notifications)
                .setView(sv)
                .setPositiveButton(R.string.close, null);
        if (hass.notifications.size() > 1) {
            b.setNeutralButton(R.string.dismiss_all, (d, w) -> {
                for (JSONObject n : new ArrayList<>(hass.notifications.values())) {
                    app.client.callService("persistent_notification", "dismiss", null,
                            J.obj("notification_id", J.str(n, "notification_id")));
                }
            });
        }
        b.show();
    }
}
