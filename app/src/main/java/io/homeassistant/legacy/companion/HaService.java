package io.homeassistant.legacy.companion;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.net.Http;
import io.homeassistant.legacy.ui.MainActivity;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.util.J;
import io.homeassistant.legacy.widget.EntityWidgetProvider;

/**
 * Background connection: receives notifications through the WebSocket push channel (no Firebase on these
 * devices), keeps widgets up to date and reports sensors. Runs in the foreground (minimum priority
 * notification) when the persistent connection is enabled, otherwise only while the app is visible.
 */
public final class HaService extends Service {
    private static final String TAG = "HaService";
    public static final String ACTION_FOREGROUND = "foreground", ACTION_BACKGROUND = "background",
            ACTION_UPDATE_SENSORS = "update_sensors";
    private static final int ONGOING_ID = 1;
    private static final long SENSOR_INTERVAL = 15 * 60 * 1000L;
    private static final long SENSOR_MIN_DELAY = 20 * 1000L;

    private App app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private HaClient.Subscription push;
    private boolean visible;
    private long lastSensorUpdate;

    public static void start(Context c, String action) {
        c.startService(new Intent(c, HaService.class).setAction(action));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        app = App.get();
        app.client.acquire(this);
        app.hass.start();
        subscribePush();
        EntityWidgetProvider.attach(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        f.addAction("android.net.wifi.STATE_CHANGE");
        registerReceiver(sensorReceiver, f);
        main.postDelayed(periodic, 5000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_FOREGROUND.equals(action)) visible = true;
        else if (ACTION_BACKGROUND.equals(action)) visible = false;
        else if (ACTION_UPDATE_SENSORS.equals(action)) scheduleSensors(0);
        if (!app.prefs.isLoggedIn()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (app.prefs.persistentConnection()) {
            startForeground(ONGOING_ID, ongoingNotification());
        } else {
            stopForeground(true);
            if (!visible) {
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(sensorReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        EntityWidgetProvider.detach();
        if (push != null) app.client.unsubscribe(push);
        push = null;
        app.client.release(this);
        worker.shutdown();
        super.onDestroy();
    }

    private Notification ongoingNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), 0);
        return new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_stat_ha)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.persistent_notification_text))
                .setPriority(Notification.PRIORITY_MIN)
                .setOngoing(true)
                .setContentIntent(open)
                .build();
    }

    // ------------------------------------------------------------------ sensors

    private final Runnable periodic = new Runnable() {
        @Override
        public void run() {
            scheduleSensors(0);
            main.postDelayed(this, SENSOR_INTERVAL);
        }
    };

    private final Runnable sensorRunnable = () -> {
        lastSensorUpdate = System.currentTimeMillis();
        worker.execute(() -> Sensors.update(app));
    };

    private void scheduleSensors(long delay) {
        long since = System.currentTimeMillis() - lastSensorUpdate;
        long d = Math.max(delay, SENSOR_MIN_DELAY - since);
        main.removeCallbacks(sensorRunnable);
        main.postDelayed(sensorRunnable, Math.max(0, d));
    }

    private int lastBatteryLevel = -1;
    private int lastPlugged = -1;

    private final BroadcastReceiver sensorReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                // Sent very often: only report actual changes.
                int level = intent.getIntExtra("level", -1);
                int plugged = intent.getIntExtra("plugged", 0);
                if (level == lastBatteryLevel && plugged == lastPlugged) return;
                lastBatteryLevel = level;
                lastPlugged = plugged;
            }
            if (app.prefs.webhookId() != null) scheduleSensors(1000);
        }
    };

    // ------------------------------------------------------------------ notifications

    private void subscribePush() {
        final String webhookId = app.prefs.webhookId();
        if (webhookId == null || push != null) return;
        push = app.client.subscribe(HaClient.newCommand("mobile_app/push_notification_channel")
                .putSafe("webhook_id", webhookId).putSafe("support_confirm", true), event -> {
            String confirmId = J.str(event, "hass_confirm_id");
            if (confirmId != null) {
                app.client.send(HaClient.newCommand("mobile_app/push_notification_confirm")
                        .putSafe("webhook_id", webhookId).putSafe("confirm_id", confirmId), null);
            }
            onPush(event);
        }, (ok, r, e) -> {
            if (!ok) Log.w(TAG, "push channel unavailable: " + e);
        });
    }

    private void onPush(final JSONObject n) {
        String message = J.str(n, "message", "");
        final JSONObject data = n.optJSONObject("data") == null ? new JSONObject() : n.optJSONObject("data");
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        switch (message) {
            case "clear_notification": {
                String tag = J.str(data, "tag");
                if (tag != null) nm.cancel(tag, 0);
                return;
            }
            case "request_location_update":
            case "command_update_sensors":
                scheduleSensors(0);
                return;
            case "command_screen_on": {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                @SuppressWarnings("deprecation")
                PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                        | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "ha:screen");
                wl.acquire(5000);
                return;
            }
            case "command_ringer_mode": {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                String mode = J.str(data, "command", "");
                am.setRingerMode("silent".equals(mode) ? AudioManager.RINGER_MODE_SILENT
                        : "vibrate".equals(mode) ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
                return;
            }
            case "command_volume_level": {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                String stream = J.str(data, "media_stream", "music_stream");
                int s = stream.startsWith("ring") ? AudioManager.STREAM_RING
                        : stream.startsWith("alarm") ? AudioManager.STREAM_ALARM
                        : stream.startsWith("notification") ? AudioManager.STREAM_NOTIFICATION
                        : stream.startsWith("call") ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
                int v = (int) J.num(data.opt("command"), -1);
                if (v >= 0) am.setStreamVolume(s, Math.min(v, am.getStreamMaxVolume(s)), 0);
                return;
            }
            default:
                break;
        }
        final String image = J.str(data, "image");
        if (image != null) {
            // Download the picture first, off the main thread.
            worker.execute(() -> {
                Bitmap b = null;
                try {
                    String url = app.hass.url(image);
                    String token = url.startsWith(app.client.baseUrl())
                            ? io.homeassistant.legacy.core.Auth.accessToken(app.client.baseUrl()) : null;
                    b = Http.bitmap(url, token, 512, 256);
                } catch (Exception e) {
                    Log.w(TAG, "notification image", e);
                }
                final Bitmap pic = b;
                main.post(() -> show(n, data, pic));
            });
        } else {
            show(n, data, null);
        }
    }

    private void show(JSONObject n, JSONObject data, Bitmap picture) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        String title = J.str(n, "title");
        String message = J.str(n, "message", "");
        String tag = J.str(data, "tag");
        int id = tag == null ? (int) (System.currentTimeMillis() & 0x7FFFFFFF) : 0;
        Notification.Builder b = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_stat_ha)
                .setContentTitle(title == null ? getString(R.string.app_name) : title)
                .setContentText(message)
                .setWhen(System.currentTimeMillis())
                .setAutoCancel(!data.optBoolean("sticky", false));
        if (data.optBoolean("persistent", false) && tag != null) b.setOngoing(true);
        if (data.optBoolean("alert_once", false) || data.optBoolean("alertOnce", false)) b.setOnlyAlertOnce(true);
        String subject = J.str(data, "subject");
        if (picture != null) {
            b.setStyle(new Notification.BigPictureStyle().bigPicture(picture).setSummaryText(message));
        } else {
            b.setStyle(new Notification.BigTextStyle().bigText(subject != null ? subject : message));
        }
        String importance = J.str(data, "importance", J.str(data, "priority", "default"));
        b.setPriority("max".equals(importance) ? Notification.PRIORITY_MAX
                : "high".equals(importance) ? Notification.PRIORITY_HIGH
                : "low".equals(importance) ? Notification.PRIORITY_LOW
                : "min".equals(importance) ? Notification.PRIORITY_MIN : Notification.PRIORITY_DEFAULT);
        int defaults = Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE;
        String color = J.str(data, "color");
        if (color != null) {
            // No accent color before Lollipop: used for the LED instead.
            b.setLights(Theme.parseColor(color, 0xFF03A9F4), 1000, 2000);
        } else {
            defaults |= Notification.DEFAULT_LIGHTS;
        }
        if ("TTS".equals(J.str(n, "message"))) defaults = 0;
        b.setDefaults(defaults);
        String click = J.str(data, "clickAction", J.str(data, "url"));
        Intent open = NotificationActionReceiver.intent(this, tag, id, null, click, data);
        b.setContentIntent(PendingIntent.getBroadcast(this, id * 4, open, PendingIntent.FLAG_UPDATE_CURRENT));
        Intent cleared = NotificationActionReceiver.intent(this, tag, id, NotificationActionReceiver.CLEARED, null,
                data);
        b.setDeleteIntent(PendingIntent.getBroadcast(this, id * 4 + 1, cleared, PendingIntent.FLAG_UPDATE_CURRENT));
        JSONArray actions = data.optJSONArray("actions");
        if (actions != null) {
            for (int i = 0; i < actions.length() && i < 3; i++) {
                JSONObject a = actions.optJSONObject(i);
                if (a == null) continue;
                String act = J.str(a, "action", "");
                Intent ai = NotificationActionReceiver.intent(this, tag, id, act,
                        "URI".equals(act) ? J.str(a, "uri") : null, data);
                b.addAction(0, J.str(a, "title", act),
                        PendingIntent.getBroadcast(this, (id * 4 + 2) * 8 + i, ai, PendingIntent.FLAG_UPDATE_CURRENT));
            }
        }
        long timeout = (long) (J.num(data.opt("timeout"), 0) * 1000);
        nm.notify(tag, id, b.build());
        if (timeout > 0) {
            final String t = tag;
            final int nid = id;
            main.postDelayed(() -> nm.cancel(t, nid), timeout);
        }
    }

    /** Opens a notification URL: app path (/lovelace/...), entityId:xxx, or external link. */
    static void openUrl(Context c, String url) {
        Intent i;
        if (url == null || url.startsWith("/") || url.startsWith("entityId:")) {
            i = new Intent(c, MainActivity.class);
            if (url != null) i.putExtra(MainActivity.EXTRA_PATH, url);
        } else {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (RuntimeException e) {
            Log.w(TAG, "cannot open " + url, e);
        }
    }
}
