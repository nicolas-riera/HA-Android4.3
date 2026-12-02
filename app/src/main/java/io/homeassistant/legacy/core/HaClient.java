package io.homeassistant.legacy.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.Prefs;
import io.homeassistant.legacy.net.WebSocket;

/**
 * Home Assistant WebSocket API client.
 *
 * <p>JSON is parsed on the socket reader thread; every callback is delivered on the main thread. Sending goes
 * through a dedicated I/O thread. Subscriptions survive reconnections: they are sent again automatically.</p>
 */
public final class HaClient {
    private static final String TAG = "HaClient";
    private static final long PING_INTERVAL = 40000;
    private static final long PONG_TIMEOUT = 15000;
    private static final long IDLE_DISCONNECT_DELAY = 20000;
    private static final long[] BACKOFF = {500, 2000, 5000, 10000, 20000, 30000};

    public enum State {DISCONNECTED, CONNECTING, CONNECTED, AUTH_FAILED}

    public interface Callback {
        /** @param result the "result" field (JSONObject, JSONArray or null) when successful. */
        void onResult(boolean success, Object result, JSONObject error);
    }

    public interface EventListener {
        void onEvent(JSONObject event);
    }

    public interface StateListener {
        void onStateChanged(State state);
    }

    public final class Subscription {
        final JSONObject command;
        final EventListener listener;
        final Callback onSubscribed;
        int id;

        Subscription(JSONObject command, EventListener listener, Callback onSubscribed) {
            this.command = command;
            this.listener = listener;
            this.onSubscribed = onSubscribed;
        }
    }

    private static final class Pending {
        final Callback callback;
        final JSONObject command;

        Pending(Callback callback, JSONObject command) {
            this.callback = callback;
            this.command = command;
        }
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler ioHandler;
    private final SparseArray<Pending> pending = new SparseArray<>();
    private final SparseArray<Subscription> subscriptionsById = new SparseArray<>();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final List<StateListener> stateListeners = new ArrayList<>();
    private final Set<Object> users = new HashSet<>();

    private volatile WebSocket ws;
    private volatile State state = State.DISCONNECTED;
    private int nextId = 1;
    private int attempt;
    private boolean preferExternal;
    private String currentBase;
    private String haVersion;
    private long lastPong;
    private boolean receiverRegistered;

    public HaClient(Context context) {
        this.context = context.getApplicationContext();
        HandlerThread t = new HandlerThread("ha-io");
        t.start();
        ioHandler = new Handler(t.getLooper());
    }

    // ------------------------------------------------------------------ lifecycle

    /** Registers a user of the connection: connected while at least one user is registered. Main thread. */
    public void acquire(Object user) {
        users.add(user);
        main.removeCallbacks(idleDisconnect);
        if (state == State.DISCONNECTED) connectNow();
    }

    public void release(Object user) {
        users.remove(user);
        if (users.isEmpty()) {
            main.removeCallbacks(idleDisconnect);
            main.postDelayed(idleDisconnect, IDLE_DISCONNECT_DELAY);
        }
    }

    private final Runnable idleDisconnect = () -> {
        if (users.isEmpty()) disconnect();
    };

    public State state() {
        return state;
    }

    public boolean isConnected() {
        return state == State.CONNECTED;
    }

    public String haVersion() {
        return haVersion;
    }

    /** Base URL currently in use, e.g. http://192.168.0.10:8123 */
    public String baseUrl() {
        return currentBase != null ? currentBase : App.get().prefs.internalUrl();
    }

    public void addStateListener(StateListener l) {
        stateListeners.add(l);
    }

    public void removeStateListener(StateListener l) {
        stateListeners.remove(l);
    }

    private void setState(State s) {
        if (state == s) return;
        state = s;
        for (StateListener l : new ArrayList<>(stateListeners)) l.onStateChanged(s);
    }

    /** Reconnects now, e.g. after the server settings changed or the network came back. */
    public void reconnect() {
        main.removeCallbacks(reconnectRunnable);
        attempt = 0;
        WebSocket w = ws;
        if (w != null) {
            ws = null;
            w.close();
        }
        failPending();
        setState(State.DISCONNECTED);
        if (!users.isEmpty()) connectNow();
    }

    public void disconnect() {
        main.removeCallbacks(reconnectRunnable);
        main.removeCallbacks(pingRunnable);
        WebSocket w = ws;
        ws = null;
        if (w != null) w.close();
        failPending();
        if (state != State.AUTH_FAILED) setState(State.DISCONNECTED);
        unregisterNetworkReceiver();
    }

    private final Runnable reconnectRunnable = this::connectNow;

    private void connectNow() {
        Prefs prefs = App.get().prefs;
        if (!prefs.isLoggedIn()) return;
        if (ws != null) return;
        registerNetworkReceiver();
        setState(State.CONNECTING);
        final String base = chooseBase(prefs);
        currentBase = base;
        ioHandler.post(() -> {
            String token;
            try {
                token = Auth.accessToken(base);
            } catch (Auth.AuthException e) {
                Log.w(TAG, "auth failed: " + e.getMessage());
                main.post(() -> setState(State.AUTH_FAILED));
                return;
            } catch (IOException e) {
                Log.w(TAG, "token refresh failed on " + base + ": " + e);
                main.post(() -> scheduleReconnect(true));
                return;
            }
            final String accessToken = token;
            String wsUrl = base.replaceFirst("^http", "ws") + "/api/websocket";
            WebSocket socket = new WebSocket(context, wsUrl, new SocketListener(accessToken));
            main.post(() -> {
                if (state != State.CONNECTING || ws != null) return;
                ws = socket;
                socket.connect();
            });
        });
    }

    private String chooseBase(Prefs prefs) {
        String internal = prefs.internalUrl();
        String external = prefs.externalUrl();
        if (external == null || external.isEmpty()) return internal;
        if (internal == null || internal.isEmpty()) return external;
        boolean home = isOnHomeNetwork(prefs.homeSsids());
        boolean useExternal = !home || preferExternal;
        return useExternal ? external : internal;
    }

    private boolean isOnHomeNetwork(String ssids) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm.getActiveNetworkInfo();
        if (ni == null || ni.getType() != ConnectivityManager.TYPE_WIFI) return false;
        if (ssids == null || ssids.trim().isEmpty()) return true;
        WifiInfo wi = ((WifiManager) context.getSystemService(Context.WIFI_SERVICE)).getConnectionInfo();
        String ssid = wi == null ? null : wi.getSSID();
        if (ssid == null) return true;
        ssid = ssid.replace("\"", "");
        for (String s : ssids.split(",")) if (s.trim().equals(ssid)) return true;
        return false;
    }

    private void scheduleReconnect(boolean failedBeforeOpen) {
        main.removeCallbacks(pingRunnable);
        if (state == State.AUTH_FAILED) return;
        setState(State.DISCONNECTED);
        if (users.isEmpty()) return;
        // Alternate between internal and external URL when one of them does not answer.
        if (failedBeforeOpen) preferExternal = !preferExternal;
        long delay = BACKOFF[Math.min(attempt, BACKOFF.length - 1)];
        attempt++;
        main.removeCallbacks(reconnectRunnable);
        main.postDelayed(reconnectRunnable, delay);
    }

    private void failPending() {
        SparseArray<Pending> copy = pending.clone();
        pending.clear();
        for (int i = 0; i < copy.size(); i++) {
            Callback cb = copy.valueAt(i).callback;
            if (cb != null) cb.onResult(false, null, error("not_connected", "Connection lost"));
        }
        subscriptionsById.clear();
        for (Subscription s : subscriptions) s.id = 0;
    }

    private static JSONObject error(String code, String message) {
        try {
            return new JSONObject().put("code", code).put("message", message);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    // ------------------------------------------------------------------ socket events (reader thread)

    private final class SocketListener implements WebSocket.Listener {
        private final String accessToken;
        private boolean opened;
        private boolean retriedAuth;

        SocketListener(String accessToken) {
            this.accessToken = accessToken;
        }

        @Override
        public void onOpen(WebSocket socket) {
            opened = true;
        }

        @Override
        public void onText(WebSocket socket, String text) {
            if (socket != ws) return;
            try {
                if (text.startsWith("[")) {
                    // Coalesced messages.
                    JSONArray arr = new JSONArray(text);
                    for (int i = 0; i < arr.length(); i++) handle(socket, arr.getJSONObject(i));
                } else {
                    handle(socket, new JSONObject(text));
                }
            } catch (JSONException e) {
                Log.w(TAG, "bad message", e);
            }
        }

        private void handle(WebSocket socket, JSONObject msg) {
            String type = msg.optString("type");
            switch (type) {
                case "auth_required":
                    haVersion = msg.optString("ha_version", null);
                    socket.sendText("{\"type\":\"auth\",\"access_token\":" + JSONObject.quote(accessToken) + "}");
                    break;
                case "auth_ok":
                    haVersion = msg.optString("ha_version", haVersion);
                    main.post(() -> onAuthenticated(socket));
                    break;
                case "auth_invalid":
                    // The access token may have been revoked early: refresh once before giving up.
                    if (!retriedAuth) {
                        retriedAuth = true;
                        try {
                            String fresh = Auth.refresh(currentBase);
                            socket.sendText("{\"type\":\"auth\",\"access_token\":" + JSONObject.quote(fresh) + "}");
                            break;
                        } catch (Auth.AuthException e) {
                            // fall through to failure
                        } catch (IOException e) {
                            socket.close();
                            break;
                        }
                    }
                    main.post(() -> {
                        setState(State.AUTH_FAILED);
                        socket.close();
                    });
                    break;
                case "result":
                case "pong": {
                    final int id = msg.optInt("id");
                    main.post(() -> onResult(id, msg));
                    break;
                }
                case "event": {
                    final int id = msg.optInt("id");
                    final JSONObject event = msg.optJSONObject("event");
                    main.post(() -> {
                        Subscription s = subscriptionsById.get(id);
                        if (s != null && event != null) s.listener.onEvent(event);
                    });
                    break;
                }
                default:
                    break;
            }
        }

        @Override
        public void onClosed(WebSocket socket, Throwable error) {
            if (error != null) Log.w(TAG, "socket closed: " + error);
            main.post(() -> {
                if (socket != ws) return;
                ws = null;
                failPending();
                scheduleReconnect(!opened);
            });
        }
    }

    private void onAuthenticated(WebSocket socket) {
        if (socket != ws) return;
        attempt = 0;
        lastPong = SystemClock.elapsedRealtime();
        sendRaw(newCommand("supported_features")
                .putSafe("features", io.homeassistant.legacy.util.J.obj("coalesce_messages", 1)), null);
        for (Subscription s : subscriptions) sendSubscription(s);
        setState(State.CONNECTED);
        main.removeCallbacks(pingRunnable);
        main.postDelayed(pingRunnable, PING_INTERVAL);
    }

    private final Runnable pingRunnable = new Runnable() {
        @Override
        public void run() {
            if (state != State.CONNECTED) return;
            if (SystemClock.elapsedRealtime() - lastPong > PING_INTERVAL + PONG_TIMEOUT) {
                Log.w(TAG, "pong timeout, reconnecting");
                WebSocket w = ws;
                if (w != null) w.close();
                return;
            }
            send(new Command("ping"), (ok, r, e) -> {
                if (ok) lastPong = SystemClock.elapsedRealtime();
            });
            main.postDelayed(this, PING_INTERVAL);
        }
    };

    private void onResult(int id, JSONObject msg) {
        Pending p = pending.get(id);
        if (p == null) return;
        pending.remove(id);
        if (p.callback == null) return;
        if ("pong".equals(msg.optString("type"))) {
            p.callback.onResult(true, null, null);
            return;
        }
        boolean success = msg.optBoolean("success");
        p.callback.onResult(success, success ? msg.opt("result") : null, msg.optJSONObject("error"));
    }

    // ------------------------------------------------------------------ commands

    /** Small builder that never throws. */
    public static final class Command extends JSONObject {
        public Command(String type) {
            putSafe("type", type);
        }

        public Command putSafe(String key, Object value) {
            io.homeassistant.legacy.util.J.put(this, key, value);
            return this;
        }
    }

    public static Command newCommand(String type) {
        return new Command(type);
    }

    /** Sends a command; the callback (main thread) receives the result. Fails immediately when disconnected. */
    public void send(JSONObject command, Callback callback) {
        if (state != State.CONNECTED) {
            if (callback != null) main.post(() -> callback.onResult(false, null, error("not_connected", "Not connected")));
            return;
        }
        sendRaw(command, callback);
    }

    private void sendRaw(JSONObject command, Callback callback) {
        final WebSocket socket = ws;
        if (socket == null) return;
        int id = nextId++;
        try {
            command.put("id", id);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        pending.put(id, new Pending(callback, command));
        final String text = command.toString();
        ioHandler.post(() -> socket.sendText(text));
    }

    /** Sends raw binary data (assist audio). */
    public void sendBinary(byte[] data, int len) {
        final WebSocket socket = ws;
        if (socket == null) return;
        final byte[] copy = new byte[len];
        System.arraycopy(data, 0, copy, 0, len);
        ioHandler.post(() -> socket.sendBinary(copy, 0, copy.length));
    }

    /**
     * Subscribes; the subscription is sent again after every reconnection until {@link #unsubscribe}.
     * {@code onSubscribed} (optional) receives the result of each subscribe command.
     */
    public Subscription subscribe(JSONObject command, EventListener listener, Callback onSubscribed) {
        Subscription s = new Subscription(command, listener, onSubscribed);
        subscriptions.add(s);
        if (state == State.CONNECTED) sendSubscription(s);
        return s;
    }

    public Subscription subscribe(JSONObject command, EventListener listener) {
        return subscribe(command, listener, null);
    }

    private void sendSubscription(final Subscription s) {
        JSONObject cmd;
        try {
            cmd = new JSONObject(s.command.toString());
        } catch (JSONException e) {
            return;
        }
        final int id = nextId;
        s.id = id;
        subscriptionsById.put(id, s);
        sendRaw(cmd, (ok, result, err) -> {
            if (!ok) {
                Log.w(TAG, "subscription failed: " + s.command.optString("type") + " " + err);
                if (s.id == id) subscriptionsById.remove(id);
            }
            if (s.onSubscribed != null) s.onSubscribed.onResult(ok, result, err);
        });
    }

    public void unsubscribe(Subscription s) {
        if (s == null) return;
        subscriptions.remove(s);
        if (s.id != 0) {
            subscriptionsById.remove(s.id);
            if (state == State.CONNECTED) {
                send(new Command("unsubscribe_events").putSafe("subscription", s.id), null);
            }
            s.id = 0;
        }
    }

    // ------------------------------------------------------------------ helpers for common commands

    public void callService(String domain, String service, JSONObject data, JSONObject target, Callback cb) {
        Command c = new Command("call_service").putSafe("domain", domain).putSafe("service", service);
        if (data != null && data.length() > 0) c.putSafe("service_data", data);
        if (target != null && target.length() > 0) c.putSafe("target", target);
        send(c, cb);
    }

    public void callService(String domain, String service, String entityId, JSONObject data) {
        JSONObject target = new JSONObject();
        try {
            if (entityId != null) target.put("entity_id", entityId);
        } catch (JSONException ignored) {
        }
        callService(domain, service, data, target, (ok, r, e) -> {
            if (!ok) App.get().toastError(e);
        });
    }

    // ------------------------------------------------------------------ network changes

    private final BroadcastReceiver networkReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni != null && ni.isConnected() && state == State.DISCONNECTED && !users.isEmpty()) {
                attempt = 0;
                preferExternal = false;
                main.removeCallbacks(reconnectRunnable);
                main.postDelayed(reconnectRunnable, 300);
            }
        }
    };

    private void registerNetworkReceiver() {
        if (receiverRegistered) return;
        receiverRegistered = true;
        context.registerReceiver(networkReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
    }

    private void unregisterNetworkReceiver() {
        if (!receiverRegistered) return;
        receiverRegistered = false;
        try {
            context.unregisterReceiver(networkReceiver);
        } catch (IllegalArgumentException ignored) {
        }
    }

    public void clearAuthFailure() {
        if (state == State.AUTH_FAILED) state = State.DISCONNECTED;
    }
}
