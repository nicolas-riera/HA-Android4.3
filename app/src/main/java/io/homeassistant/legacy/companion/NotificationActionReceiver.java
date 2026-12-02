package io.homeassistant.legacy.companion;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

import java.util.Iterator;

import io.homeassistant.legacy.util.J;

/** Handles notification taps, action buttons and dismissals, and reports them to Home Assistant as events. */
public final class NotificationActionReceiver extends BroadcastReceiver {
    static final String CLEARED = "__cleared";
    private static final String EXTRA_TAG = "tag", EXTRA_ID = "id", EXTRA_ACTION = "action", EXTRA_URL = "url",
            EXTRA_DATA = "data";

    static Intent intent(Context c, String tag, int id, String action, String url, JSONObject data) {
        return new Intent(c, NotificationActionReceiver.class)
                .setAction("ha." + id + "." + action)
                .putExtra(EXTRA_TAG, tag)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_ACTION, action)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_DATA, data.toString());
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        final String action = intent.getStringExtra(EXTRA_ACTION);
        String tag = intent.getStringExtra(EXTRA_TAG);
        int id = intent.getIntExtra(EXTRA_ID, 0);
        String url = intent.getStringExtra(EXTRA_URL);
        final JSONObject data = J.parse(intent.getStringExtra(EXTRA_DATA));
        if (CLEARED.equals(action)) {
            fire("mobile_app_notification_cleared", data, null);
            return;
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (action != null) {
            // Action buttons dismiss the notification, like the official app.
            nm.cancel(tag, id);
            c.sendBroadcast(new Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
            if (!"URI".equals(action)) fire("mobile_app_notification_action", data, action);
        }
        if (url != null || action == null) HaService.openUrl(c, url);
    }

    private static void fire(final String eventType, final JSONObject data, final String action) {
        final JSONObject eventData = new JSONObject();
        if (data != null) {
            Iterator<String> it = data.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (!"actions".equals(k)) J.put(eventData, k, data.opt(k));
            }
        }
        if (action != null) J.put(eventData, "action", action);
        new Thread(() -> Registration.webhook("fire_event",
                J.obj("event_type", eventType, "event_data", eventData)), "ha-event").start();
    }
}
