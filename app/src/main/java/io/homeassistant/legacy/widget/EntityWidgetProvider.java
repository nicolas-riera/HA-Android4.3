package io.homeassistant.legacy.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.RemoteViews;

import org.json.JSONObject;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Auth;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.EntityStore;
import io.homeassistant.legacy.lovelace.Actions;
import io.homeassistant.legacy.net.Http;
import io.homeassistant.legacy.ui.MainActivity;
import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.util.J;

/**
 * Home screen widget showing one entity: icon, name and state; tap toggles it, refreshes it or opens the app.
 * Updated live while the background connection runs, otherwise through the REST API.
 */
public final class EntityWidgetProvider extends AppWidgetProvider {
    private static final String TAG = "EntityWidget";
    static final String ACTION_TAP = "io.homeassistant.legacy.widget.TAP";
    static final String TAP_TOGGLE = "toggle", TAP_REFRESH = "refresh", TAP_OPEN = "open";

    private static EntityStore.Listener live;

    static String key(int widgetId) {
        return "widget_" + widgetId;
    }

    static JSONObject config(Context c, int widgetId) {
        return J.parse(App.get().prefs.raw().getString(key(widgetId), null));
    }

    static void save(Context c, int widgetId, String entityId, String tap) {
        App.get().prefs.raw().edit().putString(key(widgetId), J.obj("entity", entityId, "tap", tap).toString())
                .apply();
    }

    private static int[] ids(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, EntityWidgetProvider.class));
    }

    /** Keeps the widgets in sync with the live connection (called by the background service). */
    public static void attach(final Context c) {
        if (live != null) return;
        final Context app = c.getApplicationContext();
        live = e -> {
            for (int id : ids(app)) {
                JSONObject cfg = config(app, id);
                if (cfg != null && e.id.equals(J.str(cfg, "entity"))) render(app, id, cfg, e);
            }
        };
        App.get().hass.states.listenAll(live);
        refreshAll(app);
    }

    public static void detach() {
        if (live == null) return;
        App.get().hass.states.unlistenAll(live);
        live = null;
    }

    /**
     * Fetches the state of every widget's entity through the REST API and redraws them. Blocking: called by
     * the background update, off the main thread.
     */
    public static void refreshAllBlocking(Context c, String base) {
        int[] widgetIds = ids(c);
        if (widgetIds.length == 0) return;
        String token;
        try {
            token = Auth.accessToken(base);
        } catch (Exception e) {
            Log.w(TAG, "no token", e);
            return;
        }
        for (int id : widgetIds) {
            JSONObject cfg = config(c, id);
            if (cfg == null) continue;
            String entityId = J.str(cfg, "entity");
            Entity e = new Entity(entityId);
            e.state = Entity.UNAVAILABLE;
            try {
                Http.Response r = Http.get(base + "/api/states/" + entityId, token);
                if (r.ok()) {
                    JSONObject o = new JSONObject(r.text());
                    e.state = J.str(o, "state", Entity.UNKNOWN);
                    JSONObject a = o.optJSONObject("attributes");
                    if (a != null) e.attributes = a;
                }
            } catch (Exception ex) {
                Log.w(TAG, "fetch failed: " + entityId, ex);
            }
            render(c, id, cfg, e);
        }
    }

    public static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        new EntityWidgetProvider().onUpdate(c, m, ids(c));
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager manager, int[] widgetIds) {
        for (int id : widgetIds) {
            JSONObject cfg = config(c, id);
            if (cfg == null) continue;
            Entity e = App.get().hass.entity(J.str(cfg, "entity"));
            if (e != null) render(c, id, cfg, e);
            else fetch(c, id, cfg);
        }
    }

    @Override
    public void onDeleted(Context c, int[] widgetIds) {
        for (int id : widgetIds) App.get().prefs.raw().edit().remove(key(id)).apply();
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (ACTION_TAP.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0);
            JSONObject cfg = config(c, id);
            if (cfg == null) return;
            String tap = J.str(cfg, "tap", TAP_TOGGLE);
            String entityId = J.str(cfg, "entity");
            if (TAP_OPEN.equals(tap)) {
                c.startActivity(new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_PATH,
                        "entityId:" + entityId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (TAP_TOGGLE.equals(tap)) {
                toggle(c, id, cfg, entityId);
            } else {
                fetch(c, id, cfg);
            }
            return;
        }
        super.onReceive(c, intent);
    }

    private static void toggle(final Context c, final int id, final JSONObject cfg, final String entityId) {
        App app = App.get();
        if (app.client.isConnected()) {
            Actions.toggle(entityId);
            return;
        }
        final String domain = Entity.domainOf(entityId);
        final String service = "lock".equals(domain) || "cover".equals(domain) || "scene".equals(domain)
                || "script".equals(domain) || "button".equals(domain) ? null : "toggle";
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                String base = app.prefs.internalUrl();
                String token = Auth.accessToken(base);
                String d = domain, s = service;
                if (s == null) {
                    // Domains without a toggle service.
                    if ("scene".equals(domain)) s = "turn_on";
                    else if ("script".equals(domain)) s = "turn_on";
                    else if ("button".equals(domain)) s = "press";
                    else s = "toggle";
                }
                if ("group".equals(domain)) d = "homeassistant";
                Http.postJson(base + "/api/services/" + d + "/" + s, token, J.obj("entity_id", entityId).toString());
            } catch (Exception ex) {
                Log.w(TAG, "toggle failed", ex);
            }
            h.postDelayed(() -> fetch(c, id, cfg), 800);
        }, "widget").start();
    }

    private static void fetch(final Context c, final int id, final JSONObject cfg) {
        final String entityId = J.str(cfg, "entity");
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Entity e = null;
            try {
                String base = App.get().prefs.internalUrl();
                String token = Auth.accessToken(base);
                Http.Response r = Http.get(base + "/api/states/" + entityId, token);
                if (r.ok()) {
                    JSONObject o = new JSONObject(r.text());
                    e = new Entity(entityId);
                    e.state = J.str(o, "state", Entity.UNKNOWN);
                    JSONObject a = o.optJSONObject("attributes");
                    if (a != null) e.attributes = a;
                }
            } catch (Exception ex) {
                Log.w(TAG, "fetch failed", ex);
            }
            final Entity result = e;
            h.post(() -> {
                Entity show = result;
                if (show == null) {
                    show = new Entity(entityId);
                    show.state = Entity.UNAVAILABLE;
                }
                render(c, id, cfg, show);
            });
        }, "widget").start();
    }

    static void render(Context c, int widgetId, JSONObject cfg, Entity e) {
        App app = App.get();
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_entity);
        String name = J.str(cfg, "name", app.format.entityName(e));
        v.setTextViewText(R.id.widget_name, name);
        v.setTextViewText(R.id.widget_state, app.format.state(e));
        int color = e.isUnavailable() ? Theme.stateUnavailable : Theme.rowIconColor(e);
        v.setImageViewBitmap(R.id.widget_icon, iconBitmap(app.icons.entityIcon(e), color));
        Intent tap = new Intent(c, EntityWidgetProvider.class).setAction(ACTION_TAP)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        v.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getBroadcast(c, widgetId, tap, PendingIntent.FLAG_UPDATE_CURRENT));
        AppWidgetManager.getInstance(c).updateAppWidget(widgetId, v);
    }

    private static Bitmap iconBitmap(String icon, int color) {
        int size = Theme.dp(28);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = Mdi.paint();
        Mdi.draw(canvas, Mdi.glyph(icon), size / 2f, size / 2f, size, color, p);
        return b;
    }
}
