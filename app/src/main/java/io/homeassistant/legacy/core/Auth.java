package io.homeassistant.legacy.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.Prefs;
import io.homeassistant.legacy.net.Http;

/**
 * Native implementation of the Home Assistant authentication API.
 *
 * <p>The official apps show the web login page, which the Android 4.3 WebView cannot run. The same flow is
 * available as a JSON API (/auth/login_flow) and is rendered natively instead, multi-factor steps included.</p>
 */
public final class Auth {
    /** IndieAuth client id: the redirect URI shares its host, so the server accepts it without fetching it. */
    public static final String CLIENT_ID = "https://legacy-android.home-assistant.local/";
    public static final String REDIRECT_URI = CLIENT_ID + "auth-callback";

    /** The session is gone (refresh token revoked or invalid): the user must log in again. */
    public static final class AuthException extends Exception {
        public AuthException(String message) {
            super(message);
        }
    }

    private Auth() {
    }

    public static String normalizeUrl(String url) {
        url = url.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://" + url;
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url;
    }

    public static JSONObject providers(String base) throws IOException, JSONException {
        Http.Response r = Http.get(base + "/auth/providers", null);
        if (!r.ok()) throw new IOException("HTTP " + r.code);
        String text = r.text().trim();
        // Older servers return a plain array, newer ones an object.
        if (text.startsWith("[")) return new JSONObject().put("providers", new org.json.JSONArray(text));
        return new JSONObject(text);
    }

    public static JSONObject startFlow(String base, String providerType, String providerId)
            throws IOException, JSONException {
        JSONObject body = new JSONObject();
        body.put("client_id", CLIENT_ID);
        body.put("handler", new org.json.JSONArray().put(providerType).put(providerId == null ? JSONObject.NULL : providerId));
        body.put("redirect_uri", REDIRECT_URI);
        Http.Response r = Http.postJson(base + "/auth/login_flow", null, body.toString());
        if (r.code >= 500) throw new IOException("HTTP " + r.code);
        return new JSONObject(r.text());
    }

    public static JSONObject submitStep(String base, String flowId, JSONObject data) throws IOException, JSONException {
        data.put("client_id", CLIENT_ID);
        Http.Response r = Http.postJson(base + "/auth/login_flow/" + flowId, null, data.toString());
        if (r.code >= 500) throw new IOException("HTTP " + r.code);
        return new JSONObject(r.text());
    }

    /** Exchanges the code returned by a finished login flow for tokens and stores them. */
    public static void exchangeCode(String base, String code) throws IOException, JSONException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("client_id", CLIENT_ID);
        Http.Response r = Http.postForm(base + "/auth/token", form);
        if (!r.ok()) throw new IOException("HTTP " + r.code + " " + r.text());
        store(new JSONObject(r.text()));
    }

    private static void store(JSONObject token) {
        long expiry = System.currentTimeMillis() + token.optLong("expires_in", 1800) * 1000L;
        String refresh = token.optString("refresh_token", null);
        App.get().prefs.setTokens(token.optString("access_token"), refresh, expiry);
    }

    /** Returns an access token valid for at least another minute, refreshing it if needed. Blocking. */
    public static synchronized String accessToken(String base) throws IOException, AuthException {
        Prefs p = App.get().prefs;
        String token = p.accessToken();
        if (token != null && p.tokenExpiry() - 60000 > System.currentTimeMillis()) return token;
        return refresh(base);
    }

    /** Forces a token refresh (after the server rejected the current access token). Blocking. */
    public static synchronized String refresh(String base) throws IOException, AuthException {
        Prefs p = App.get().prefs;
        String refresh = p.refreshToken();
        if (refresh == null) throw new AuthException("Not logged in");
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refresh);
        form.put("client_id", CLIENT_ID);
        Http.Response r = Http.postForm(base + "/auth/token", form);
        if (r.code == 400 || r.code == 403) throw new AuthException("Refresh token rejected: " + r.text());
        if (!r.ok()) throw new IOException("HTTP " + r.code);
        try {
            store(new JSONObject(r.text()));
        } catch (JSONException e) {
            throw new IOException("Bad token response");
        }
        return p.accessToken();
    }

    /** Revokes the refresh token on the server (best effort). Blocking. */
    public static void revoke(String base) {
        String refresh = App.get().prefs.refreshToken();
        if (refresh == null || base == null) return;
        Map<String, String> form = new LinkedHashMap<>();
        form.put("action", "revoke");
        form.put("token", refresh);
        try {
            Http.postForm(base + "/auth/token", form);
        } catch (IOException ignored) {
        }
    }
}
