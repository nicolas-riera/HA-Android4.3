package io.homeassistant.legacy.companion;

import android.app.AlarmManager;
import android.app.IntentService;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.Prefs;
import io.homeassistant.legacy.core.Auth;
import io.homeassistant.legacy.net.Http;
import io.homeassistant.legacy.widget.EntityWidgetProvider;

/**
 * Periodic refresh of the home screen widgets and of the sensors sent to Home Assistant, without keeping a
 * connection open: an inexact alarm (every 15 minutes by default) wakes the device, checks that the
 * network and the server are reachable (reconnecting the Wi-Fi, which these devices tend to drop), then
 * updates through the REST and webhook APIs. By default this only runs while the device is charging, which
 * for a cordless phone means sitting on its base.
 */
public final class BackgroundUpdate {
    private static final String TAG = "BackgroundUpdate";
    static final String ACTION_ALARM = "io.homeassistant.legacy.BACKGROUND_UPDATE";
    private static final long NETWORK_WAIT = 25000;
    private static PowerManager.WakeLock wakeLock;

    private BackgroundUpdate() {
    }

    public static boolean isCharging(Context c) {
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return false;
        int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    private static PendingIntent alarmIntent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Receiver.class).setAction(ACTION_ALARM),
                PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Sets or cancels the alarm according to the settings and the charging state. */
    public static void schedule(Context c) {
        App app = App.get();
        Prefs p = app.prefs;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = alarmIntent(c);
        boolean wanted = p.isLoggedIn() && p.backgroundUpdates() && (!p.updateOnlyWhenCharging() || isCharging(c));
        am.cancel(pi);
        if (!wanted) return;
        long interval = p.updateIntervalMinutes() * 60000L;
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + interval,
                interval, pi);
    }

    /** Runs an update now (in the background). {@code force} ignores the charging condition. */
    public static void runNow(Context c, boolean force) {
        acquire(c);
        c.startService(new Intent(c, Worker.class).putExtra("force", force));
    }

    private static synchronized void acquire(Context c) {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ha:update");
            wakeLock.setReferenceCounted(false);
        }
        // Safety net: never hold it more than two minutes.
        wakeLock.acquire(120000);
    }

    private static synchronized void release() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
    }

    /** Alarm, charger and boot events. */
    public static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            App app = App.get();
            if (!app.prefs.isLoggedIn()) return;
            String action = intent.getAction();
            schedule(c);
            if (!app.prefs.backgroundUpdates()) return;
            if (ACTION_ALARM.equals(action)) {
                runNow(c, false);
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)
                    || Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                // Placed on / taken off the charger: one update so that the charging state is right in
                // Home Assistant (the periodic updates stop with the charger).
                runNow(c, true);
            }
        }
    }

    /** Does the work off the main thread, holding a wake lock. */
    public static final class Worker extends IntentService {
        public Worker() {
            super("BackgroundUpdate");
        }

        @Override
        protected void onHandleIntent(Intent intent) {
            try {
                boolean force = intent != null && intent.getBooleanExtra("force", false);
                work(force);
            } catch (RuntimeException e) {
                Log.w(TAG, "update failed", e);
            } finally {
                release();
            }
        }

        private void work(boolean force) {
            App app = App.get();
            Prefs p = app.prefs;
            if (!p.isLoggedIn()) return;
            if (!force && p.updateOnlyWhenCharging() && !isCharging(this)) {
                schedule(this);
                return;
            }
            String error = null;
            if (!waitForNetwork(p.reconnectWifi())) {
                error = "network";
            } else {
                String base = reachableServer();
                if (base == null && p.reconnectWifi() && reconnectWifi()) base = reachableServer();
                if (base == null) {
                    error = "server";
                } else {
                    if (p.webhookId() != null) Sensors.update(app);
                    EntityWidgetProvider.refreshAllBlocking(this, base);
                }
            }
            p.setLastUpdate(System.currentTimeMillis(), error);
            Log.i(TAG, "update done" + (error == null ? "" : ": " + error));
        }

        private boolean connected() {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        }

        /** Waits for a network, asking the Wi-Fi to reconnect when it dropped. */
        private boolean waitForNetwork(boolean reconnect) {
            if (connected()) return true;
            if (!reconnect) return false;
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm == null || !wm.isWifiEnabled()) return false;
            Log.i(TAG, "no network: reconnecting the Wi-Fi");
            wm.reconnect();
            long end = SystemClock.elapsedRealtime() + NETWORK_WAIT;
            while (SystemClock.elapsedRealtime() < end) {
                SystemClock.sleep(1000);
                if (connected()) {
                    // Let DHCP and routes settle.
                    SystemClock.sleep(1500);
                    return true;
                }
            }
            return false;
        }

        /** The Wi-Fi says connected but the server cannot be reached: force a reassociation. */
        private boolean reconnectWifi() {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm == null || !wm.isWifiEnabled()) return false;
            Log.i(TAG, "server unreachable: reassociating the Wi-Fi");
            wm.reassociate();
            SystemClock.sleep(3000);
            return waitForNetwork(true);
        }

        /** The first server URL (internal, then external) that answers the API. */
        private String reachableServer() {
            Prefs p = App.get().prefs;
            for (String base : new String[]{p.internalUrl(), p.externalUrl()}) {
                if (base == null || base.isEmpty()) continue;
                try {
                    String token = Auth.accessToken(base);
                    Http.Response r = Http.get(base + "/api/", token);
                    if (r.ok()) return base;
                } catch (Exception e) {
                    Log.w(TAG, base + " unreachable: " + e);
                }
            }
            return null;
        }
    }
}
