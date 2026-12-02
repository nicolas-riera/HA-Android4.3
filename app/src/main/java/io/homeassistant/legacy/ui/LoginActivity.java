package io.homeassistant.legacy.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.companion.Registration;
import io.homeassistant.legacy.core.Auth;
import io.homeassistant.legacy.util.J;

/** Onboarding: welcome, server discovery or manual URL, native login form, device name. */
public final class LoginActivity extends Activity {
    private static final String SERVICE_TYPE = "_home-assistant._tcp.";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private NsdManager nsd;
    private NsdManager.DiscoveryListener discoveryListener;
    private LinearLayout discoveredList;
    private final Map<String, String> discovered = new LinkedHashMap<>();
    private String baseUrl;
    private String flowId;
    private final List<View> fieldViews = new ArrayList<>();
    private TextView errorView;
    private TextView submit;
    private ProgressBar progress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setBackgroundColor(Theme.background);
        if (App.get().prefs.internalUrl() != null && App.get().prefs.refreshToken() == null) {
            // Session expired: go straight to the login form of the known server.
            connect(App.get().prefs.internalUrl());
        } else {
            showWelcome();
        }
    }

    @Override
    protected void onDestroy() {
        stopDiscovery();
        worker.shutdownNow();
        super.onDestroy();
    }

    private ScrollView page(View content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Theme.background);
        LinearLayout wrap = Ui.vertical(this);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.padding(wrap, 24);
        wrap.addView(content, Ui.lp(Ui.MATCH, Ui.WRAP));
        sv.addView(wrap, new ScrollView.LayoutParams(Ui.MATCH, Ui.MATCH));
        setContentView(sv);
        return sv;
    }

    private ImageView logo(int sizeDp) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ha_logo);
        LinearLayout.LayoutParams lp = Ui.lp(Ui.dp(sizeDp), Ui.dp(sizeDp));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Ui.dp(16);
        iv.setLayoutParams(lp);
        return iv;
    }

    // ------------------------------------------------------------------ welcome

    private void showWelcome() {
        LinearLayout l = Ui.vertical(this);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.addView(logo(120));
        TextView t = Ui.title(this, getString(R.string.welcome_title), 24);
        t.setGravity(Gravity.CENTER);
        l.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView d = Ui.text(this, getString(R.string.welcome_text), 14, Theme.textSecondary);
        d.setGravity(Gravity.CENTER);
        d.setPadding(0, Ui.dp(12), 0, Ui.dp(24));
        l.addView(d, Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView go = Ui.button(this, getString(R.string.continue_), true);
        go.setOnClickListener(v -> showServers());
        l.addView(go, Ui.lp(Ui.MATCH, Ui.WRAP));
        page(l);
    }

    // ------------------------------------------------------------------ server selection

    private void showServers() {
        LinearLayout l = Ui.vertical(this);
        l.addView(Ui.title(this, getString(R.string.servers_title), 20));
        TextView d = Ui.text(this, getString(R.string.servers_text), 14, Theme.textSecondary);
        d.setPadding(0, Ui.dp(8), 0, Ui.dp(12));
        l.addView(d);

        discoveredList = Ui.vertical(this);
        l.addView(discoveredList, Ui.lp(Ui.MATCH, Ui.WRAP));
        LinearLayout searching = Ui.horizontal(this);
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        searching.addView(pb, Ui.lp(Ui.dp(20), Ui.dp(20)));
        TextView st = Ui.text(this, getString(R.string.servers_searching), 14, Theme.textSecondary);
        st.setPadding(Ui.dp(12), 0, 0, 0);
        searching.addView(st);
        searching.setPadding(0, Ui.dp(8), 0, Ui.dp(24));
        l.addView(searching);

        l.addView(Ui.title(this, getString(R.string.server_manual), 16));
        final EditText url = Ui.edit(this, "http://192.168.1.10:8123", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        String known = App.get().prefs.internalUrl();
        if (known != null) url.setText(known);
        url.setImeOptions(EditorInfo.IME_ACTION_GO);
        l.addView(url, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, Ui.dp(16)));
        errorView = Ui.text(this, "", 14, Theme.error);
        errorView.setVisibility(View.GONE);
        l.addView(errorView, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(12)));
        submit = Ui.button(this, getString(R.string.connect), true);
        submit.setOnClickListener(v -> {
            String u = url.getText().toString().trim();
            if (u.isEmpty()) return;
            connect(Auth.normalizeUrl(u));
        });
        url.setOnEditorActionListener((v, actionId, event) -> {
            submit.performClick();
            return true;
        });
        l.addView(submit, Ui.lp(Ui.MATCH, Ui.WRAP));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = Ui.lpMargins(Ui.WRAP, Ui.WRAP, 0, Ui.dp(16), 0, 0);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(progress, plp);
        page(l);
        startDiscovery();
    }

    private void startDiscovery() {
        try {
            nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
            discoveryListener = new NsdManager.DiscoveryListener() {
                @Override
                public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                }

                @Override
                public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                }

                @Override
                public void onDiscoveryStarted(String serviceType) {
                }

                @Override
                public void onDiscoveryStopped(String serviceType) {
                }

                @Override
                public void onServiceFound(NsdServiceInfo info) {
                    nsd.resolveService(info, new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                        }

                        @Override
                        public void onServiceResolved(NsdServiceInfo s) {
                            if (s.getHost() == null) return;
                            String u = "http://" + s.getHost().getHostAddress() + ":" + s.getPort();
                            runOnUiThread(() -> addDiscovered(s.getServiceName(), u));
                        }
                    });
                }

                @Override
                public void onServiceLost(NsdServiceInfo serviceInfo) {
                }
            };
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Throwable t) {
            discoveryListener = null;
        }
    }

    private void stopDiscovery() {
        if (nsd != null && discoveryListener != null) {
            try {
                nsd.stopServiceDiscovery(discoveryListener);
            } catch (Throwable ignored) {
            }
            discoveryListener = null;
        }
    }

    private void addDiscovered(String name, String url) {
        if (discoveredList == null || discovered.containsKey(url)) return;
        discovered.put(url, name);
        LinearLayout row = Ui.horizontal(this);
        row.setBackgroundDrawable(Ui.pressable(Ui.cardBackground(),
                Ui.round(Ui.blend(Theme.card, Theme.rippleColor), 12, Theme.cardBorder, 1)));
        row.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(12), Ui.dp(12));
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ha_logo);
        row.addView(iv, Ui.lp(Ui.dp(32), Ui.dp(32)));
        LinearLayout texts = Ui.vertical(this);
        texts.setPadding(Ui.dp(12), 0, 0, 0);
        texts.addView(Ui.singleLine(Ui.title(this, name, 16)));
        texts.addView(Ui.singleLine(Ui.text(this, url, 13, Theme.textSecondary)));
        row.addView(texts, Ui.lp(0, Ui.WRAP, 1));
        row.setOnClickListener(v -> connect(url));
        discoveredList.addView(row, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(8)));
    }

    // ------------------------------------------------------------------ login flow

    private void setBusy(boolean busy) {
        if (progress != null) progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (submit != null) submit.setEnabled(!busy);
    }

    private void showError(String msg) {
        if (errorView == null) {
            App.get().toast(msg);
            return;
        }
        errorView.setText(msg);
        errorView.setVisibility(msg == null ? View.GONE : View.VISIBLE);
    }

    private void connect(final String url) {
        setBusy(true);
        showError(null);
        worker.execute(() -> {
            try {
                // Check that this is a Home Assistant server, then start a login flow with its provider.
                JSONObject providers = Auth.providers(url);
                JSONArray list = providers.optJSONArray("providers");
                if (list == null || list.length() == 0) throw new Exception(getString(R.string.login_no_provider));
                JSONObject provider = list.getJSONObject(0);
                JSONObject flow = Auth.startFlow(url, provider.optString("type"), J.str(provider, "id"));
                runOnUiThread(() -> {
                    baseUrl = url;
                    stopDiscovery();
                    handleFlow(flow);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    if (errorView == null) showServers();
                    showError(getString(R.string.server_unreachable, e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage()));
                });
            }
        });
    }

    private void handleFlow(JSONObject flow) {
        String type = flow.optString("type");
        if ("create_entry".equals(type)) {
            final String code = flow.optString("result");
            setBusy(true);
            worker.execute(() -> {
                try {
                    Auth.exchangeCode(baseUrl, code);
                    runOnUiThread(this::onLoggedIn);
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        setBusy(false);
                        showError(e.getMessage());
                    });
                }
            });
            return;
        }
        if ("abort".equals(type)) {
            showServers();
            showError(getString(R.string.login_aborted, flow.optString("reason")));
            return;
        }
        if (!"form".equals(type)) {
            // Server-side error message, e.g. {"message": "Invalid client id or redirect url"}.
            showServers();
            showError(flow.optString("message", flow.toString()));
            return;
        }
        flowId = flow.optString("flow_id");
        showForm(flow);
    }

    private void showForm(JSONObject flow) {
        String step = flow.optString("step_id");
        LinearLayout l = Ui.vertical(this);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.addView(logo(72));
        TextView title = Ui.title(this, getString("mfa".equals(step) ? R.string.login_mfa_title
                : R.string.login_title), 20);
        title.setGravity(Gravity.CENTER);
        l.addView(title, Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView sub = Ui.text(this, baseUrl, 13, Theme.textSecondary);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(4), 0, Ui.dp(16));
        l.addView(sub, Ui.lp(Ui.MATCH, Ui.WRAP));
        if ("mfa".equals(step)) {
            TextView d = Ui.text(this, getString(R.string.login_mfa_text), 14, Theme.textSecondary);
            d.setPadding(0, 0, 0, Ui.dp(12));
            l.addView(d, Ui.lp(Ui.MATCH, Ui.WRAP));
        }

        fieldViews.clear();
        JSONArray schema = flow.optJSONArray("data_schema");
        View firstField = null;
        if (schema != null) {
            for (int i = 0; i < schema.length(); i++) {
                JSONObject f = schema.optJSONObject(i);
                if (f == null) continue;
                View v = fieldFor(f);
                v.setTag(f);
                fieldViews.add(v);
                l.addView(v, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(12)));
                if (firstField == null && v instanceof EditText) firstField = v;
            }
        }
        errorView = Ui.text(this, "", 14, Theme.error);
        errorView.setVisibility(View.GONE);
        l.addView(errorView, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(12)));
        JSONObject errors = flow.optJSONObject("errors");
        if (errors != null && errors.length() > 0) {
            String key = errors.keys().next();
            showError(errorMessage(errors.optString(key)));
        }
        submit = Ui.button(this, getString("mfa".equals(step) ? R.string.login_verify : R.string.login_button), true);
        submit.setOnClickListener(v -> submitForm());
        l.addView(submit, Ui.lp(Ui.MATCH, Ui.WRAP));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = Ui.lpMargins(Ui.WRAP, Ui.WRAP, 0, Ui.dp(16), 0, 0);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(progress, plp);
        TextView back = Ui.button(this, getString(R.string.change_server), false);
        back.setOnClickListener(v -> showServers());
        l.addView(back, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, 0));
        page(l);
        if (firstField != null) firstField.requestFocus();
    }

    private View fieldFor(JSONObject f) {
        String name = f.optString("name");
        String type = f.optString("type");
        if ("boolean".equals(type)) {
            CheckBox cb = new CheckBox(this);
            cb.setText(label(name));
            cb.setTextColor(Theme.textPrimary);
            cb.setChecked(f.optBoolean("default", false));
            return cb;
        }
        int input = InputType.TYPE_CLASS_TEXT;
        if (name.contains("password")) input |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        else if ("code".equals(name)) input = InputType.TYPE_CLASS_NUMBER;
        else if ("username".equals(name)) input |= InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        EditText e = Ui.edit(this, label(name), input);
        if (name.contains("password")) {
            e.setImeOptions(EditorInfo.IME_ACTION_DONE);
            e.setOnEditorActionListener((v, a, ev) -> {
                submitForm();
                return true;
            });
        }
        // Select fields (e.g. trusted networks user list) are offered as free text with their options as hint.
        JSONArray options = f.optJSONArray("options");
        if (options != null && options.length() > 0) {
            JSONArray first = options.optJSONArray(0);
            if (first != null) e.setText(first.optString(0));
        }
        return e;
    }

    private String label(String name) {
        switch (name) {
            case "username":
                return getString(R.string.login_username);
            case "password":
                return getString(R.string.login_password);
            case "code":
                return getString(R.string.login_code);
            default:
                return io.homeassistant.legacy.core.Format.capitalize(name.replace('_', ' '));
        }
    }

    private String errorMessage(String key) {
        switch (key) {
            case "invalid_auth":
                return getString(R.string.login_invalid_auth);
            case "invalid_code":
                return getString(R.string.login_invalid_code);
            default:
                return key;
        }
    }

    private void submitForm() {
        JSONObject data = new JSONObject();
        for (View v : fieldViews) {
            JSONObject f = (JSONObject) v.getTag();
            String name = f.optString("name");
            if (v instanceof CheckBox) J.put(data, name, ((CheckBox) v).isChecked());
            else if (v instanceof EditText) J.put(data, name, ((EditText) v).getText().toString());
        }
        setBusy(true);
        showError(null);
        worker.execute(() -> {
            try {
                JSONObject next = Auth.submitStep(baseUrl, flowId, data);
                runOnUiThread(() -> {
                    setBusy(false);
                    handleFlow(next);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    showError(getString(R.string.server_unreachable, String.valueOf(e.getMessage())));
                });
            }
        });
    }

    // ------------------------------------------------------------------ after login

    private void onLoggedIn() {
        App app = App.get();
        String previousUrl = app.prefs.internalUrl();
        if (previousUrl == null || !previousUrl.equals(baseUrl)) {
            app.prefs.setServer(baseUrl, null, null);
            app.hass.reset();
        }
        app.client.clearAuthFailure();
        if (app.prefs.webhookId() != null) {
            // Re-login on the same server: the registration is still valid.
            openMain();
            return;
        }
        showDeviceName();
    }

    private void showDeviceName() {
        LinearLayout l = Ui.vertical(this);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.addView(logo(72));
        TextView t = Ui.title(this, getString(R.string.device_name_title), 20);
        t.setGravity(Gravity.CENTER);
        l.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP));
        TextView d = Ui.text(this, getString(R.string.device_name_text), 14, Theme.textSecondary);
        d.setGravity(Gravity.CENTER);
        d.setPadding(0, Ui.dp(8), 0, Ui.dp(16));
        l.addView(d, Ui.lp(Ui.MATCH, Ui.WRAP));
        final EditText name = Ui.edit(this, getString(R.string.device_name), InputType.TYPE_CLASS_TEXT);
        name.setText(Build.MODEL);
        l.addView(name, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(16)));
        errorView = Ui.text(this, "", 14, Theme.error);
        errorView.setVisibility(View.GONE);
        l.addView(errorView, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(12)));
        submit = Ui.button(this, getString(R.string.save), true);
        l.addView(submit, Ui.lp(Ui.MATCH, Ui.WRAP));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = Ui.lpMargins(Ui.WRAP, Ui.WRAP, 0, Ui.dp(16), 0, 0);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(progress, plp);
        submit.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) n = Build.MODEL;
            final String deviceName = n;
            setBusy(true);
            worker.execute(() -> {
                String err = Registration.register(deviceName);
                runOnUiThread(() -> {
                    setBusy(false);
                    if (err == null) openMain();
                    else showError(getString(R.string.registration_failed, err));
                });
            });
        });
        TextView skip = Ui.button(this, getString(R.string.skip), false);
        skip.setOnClickListener(v -> openMain());
        l.addView(skip, Ui.lpMargins(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, 0));
        page(l);
    }

    private void openMain() {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }
}
