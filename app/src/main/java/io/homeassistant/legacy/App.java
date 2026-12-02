package io.homeassistant.legacy;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

import io.homeassistant.legacy.core.Format;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.core.Hass;
import io.homeassistant.legacy.core.Icons;
import io.homeassistant.legacy.net.Http;
import io.homeassistant.legacy.ui.Mdi;
import io.homeassistant.legacy.ui.Theme;

public final class App extends Application {
    private static App instance;

    public Prefs prefs;
    public HaClient client;
    public Hass hass;
    public Icons icons;
    public Format format;
    public final Handler main = new Handler(Looper.getMainLooper());

    public static App get() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new Prefs(this);
        Http.init(this);
        Theme.init(this, prefs);
        Mdi.init(this);
        io.homeassistant.legacy.ui.Ui.initFonts(this);
        client = new HaClient(this);
        hass = new Hass(this, client);
        icons = new Icons(hass);
        format = new Format(this, hass);
        io.homeassistant.legacy.companion.BackgroundUpdate.schedule(this);
    }

    public void toast(String message) {
        main.post(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    public void toastError(JSONObject error) {
        String msg = error == null ? getString(R.string.error_generic) : error.optString("message",
                getString(R.string.error_generic));
        toast(getString(R.string.error_action_failed, msg));
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        io.homeassistant.legacy.ui.ImageLoader.trim(level);
    }
}
