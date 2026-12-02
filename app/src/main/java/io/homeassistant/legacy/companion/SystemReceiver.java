package io.homeassistant.legacy.companion;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.homeassistant.legacy.App;

/** Starts the persistent connection after boot and after an app update. */
public final class SystemReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        App app = App.get();
        if (app.prefs.isLoggedIn() && app.prefs.persistentConnection()) {
            HaService.start(c, HaService.ACTION_UPDATE_SENSORS);
        }
    }
}
