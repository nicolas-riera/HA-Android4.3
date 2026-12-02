package io.homeassistant.legacy.ui;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.Entity;
import io.homeassistant.legacy.core.Registry;
import io.homeassistant.legacy.ui.widget.EntityRowView;

/** Full screen entity search (quick bar), used by the main screen and the widget configuration. */
public final class EntityPicker {
    public interface OnPick {
        void onPick(String entityId);
    }

    private EntityPicker() {
    }

    private static final class Item {
        final Entity entity;
        final String name, secondary, haystack;

        Item(Entity e, String name, String secondary) {
            entity = e;
            this.name = name;
            this.secondary = secondary;
            haystack = (name + " " + e.id + " " + (secondary == null ? "" : secondary)).toLowerCase(Locale.ROOT);
        }
    }

    /** @param domains optional domain filter (null for all). */
    public static void show(Context c, String title, String[] domains, final OnPick onPick, final Runnable onCancel) {
        final App app = App.get();
        final Dialog d = new Dialog(c, R.style.FullDialog);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = Ui.vertical(c);
        root.setBackgroundColor(Theme.background);
        LinearLayout bar = Ui.horizontal(c);
        bar.setBackgroundColor(Theme.headerBg);
        android.widget.TextView back = Ui.iconButton(c, "mdi:arrow-left", Theme.headerText);
        bar.addView(back, Ui.lp(Theme.dp(Theme.TOOLBAR_HEIGHT), Theme.dp(Theme.TOOLBAR_HEIGHT)));
        final android.widget.EditText search = new android.widget.EditText(c);
        search.setHint(title);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setTextColor(Theme.headerText);
        search.setHintTextColor(Theme.alpha(Theme.headerText, 0.7f));
        search.setBackgroundDrawable(null);
        search.setTextSize(16);
        bar.addView(search, Ui.lp(0, Ui.MATCH, 1));
        root.addView(bar, Ui.lp(Ui.MATCH, Theme.dp(Theme.TOOLBAR_HEIGHT)));

        // Build the searchable list once.
        final List<Item> all = new ArrayList<>();
        for (Entity e : app.hass.states.all()) {
            if (domains != null) {
                boolean ok = false;
                for (String dom : domains) if (dom.equals(e.domain)) ok = true;
                if (!ok) continue;
            }
            String areaId = app.hass.registry.areaIdOf(e.id);
            Registry.Area area = areaId == null ? null : app.hass.registry.areas.get(areaId);
            all.add(new Item(e, app.format.entityName(e), area == null ? e.id : area.name + " · " + e.id));
        }
        final Collator collator = Collator.getInstance();
        Collections.sort(all, (a, b) -> collator.compare(a.name, b.name));
        final List<Item> shown = new ArrayList<>(all);

        final ListView list = new ListView(c);
        list.setDivider(null);
        list.setCacheColorHint(0);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        final BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int i) {
                return shown.get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                EntityRowView row = convert instanceof EntityRowView ? (EntityRowView) convert
                        : new EntityRowView(parent.getContext());
                Item it = shown.get(i);
                row.setIcon(app.icons.entityIcon(it.entity), Theme.rowIconColor(it.entity));
                row.setName(it.name);
                row.setSecondary(it.secondary);
                row.setTrailingText(app.format.state(it.entity));
                row.setRowClickable(false);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            String entityId = shown.get(pos).entity.id;
            d.setOnDismissListener(null);
            d.dismiss();
            onPick.onPick(entityId);
        });
        root.addView(list, Ui.lp(Ui.MATCH, 0, 1));

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c2) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c2) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String[] terms = s.toString().toLowerCase(Locale.ROOT).trim().split("\\s+");
                shown.clear();
                for (Item it : all) {
                    boolean ok = true;
                    for (String t : terms) {
                        if (!t.isEmpty() && !it.haystack.contains(t)) {
                            ok = false;
                            break;
                        }
                    }
                    if (ok) shown.add(it);
                }
                adapter.notifyDataSetChanged();
            }
        });
        back.setOnClickListener(v -> d.cancel());
        if (onCancel != null) d.setOnDismissListener(di -> onCancel.run());
        d.setContentView(root);
        Window w = d.getWindow();
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.show();
        search.requestFocus();
    }
}
