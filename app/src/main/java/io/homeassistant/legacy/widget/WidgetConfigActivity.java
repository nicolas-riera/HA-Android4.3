package io.homeassistant.legacy.widget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;

import org.json.JSONObject;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.ui.Dialogs;
import io.homeassistant.legacy.ui.EntityPicker;

/** Configures an entity widget: entity, then tap action. */
public final class WidgetConfigActivity extends Activity {
    private int widgetId;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        setResult(RESULT_CANCELED, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        App app = App.get();
        if (!app.prefs.isLoggedIn() || widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        app.client.acquire(this);
        app.hass.start();
        app.hass.loadCache(() -> EntityPicker.show(this, getString(R.string.widget_pick_entity), null, this::onPicked,
                this::finish));
    }

    @Override
    protected void onDestroy() {
        App.get().client.release(this);
        super.onDestroy();
    }

    private void onPicked(final String entityId) {
        String[] labels = {getString(R.string.widget_action_toggle), getString(R.string.widget_action_refresh),
                getString(R.string.widget_action_open)};
        final String[] values = {EntityWidgetProvider.TAP_TOGGLE, EntityWidgetProvider.TAP_REFRESH,
                EntityWidgetProvider.TAP_OPEN};
        int def = Entity.domainOf(entityId).matches("sensor|binary_sensor|weather|sun|person|device_tracker") ? 1 : 0;
        Dialogs.select(this, getString(R.string.widget_tap_action), labels, def, which -> {
            EntityWidgetProvider.save(this, widgetId, entityId, values[which]);
            JSONObject cfg = EntityWidgetProvider.config(this, widgetId);
            Entity e = App.get().hass.entity(entityId);
            if (e != null) EntityWidgetProvider.render(this, widgetId, cfg, e);
            else EntityWidgetProvider.refreshAll(this);
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
            finish();
        });
    }
}
