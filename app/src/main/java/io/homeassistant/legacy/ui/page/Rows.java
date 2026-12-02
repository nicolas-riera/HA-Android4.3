package io.homeassistant.legacy.ui.page;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.homeassistant.legacy.ui.ImageLoader;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;
import io.homeassistant.legacy.ui.widget.EntityRowView;

/** A searchable, recycled list of rows and section headers, for the long lists of the settings pages. */
public final class Rows {
    public interface Binder {
        /** Fills a row for an item, every time it is shown (live states). */
        void bind(EntityRowView row, Item item);
    }

    public static class Item {
        public String header;
        public String icon = "mdi:help-circle-outline";
        public int iconColor = Theme.stateIcon;
        public String picture;
        public String primary = "", secondary, trailingText;
        public boolean chevron;
        public Binder binder;
        public Runnable onClick;
        /** Trailing switch / button / icon; the row click when null. */
        public Runnable onTrailing;
        public Object data;
        String searchText = "";

        public static Item header(String text) {
            Item i = new Item();
            i.header = text;
            return i;
        }

        /** Text the search field matches, besides the primary and secondary texts. */
        public Item searchable(String... extra) {
            StringBuilder b = new StringBuilder();
            for (String s : extra) if (s != null) b.append(s).append(' ');
            searchText = b.toString();
            return this;
        }
    }

    private final Context context;
    private final LinearLayout root;
    private final ListView list;
    private final TextView empty;
    private EditText search;
    private final List<Item> all = new ArrayList<>();
    private final List<Item> shown = new ArrayList<>();
    private String filter = "";

    public Rows(Context c, String searchHint) {
        context = c;
        root = Ui.vertical(c);
        if (searchHint != null) {
            search = Ui.edit(c, searchHint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            search.setTextSize(15);
            LinearLayout.LayoutParams lp = Ui.lpMargins(Ui.MATCH, Ui.WRAP, Theme.dp(12), Theme.dp(8), Theme.dp(12),
                    Theme.dp(4));
            root.addView(search, lp);
            search.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c2) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c2) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    filter = normalize(s.toString().trim());
                    apply();
                }
            });
        }
        FrameLayout frame = new FrameLayout(c);
        list = new ListView(c);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0));
        list.setCacheColorHint(0);
        list.setVerticalScrollBarEnabled(false);
        list.setPadding(0, Theme.dp(4), 0, Theme.dp(16));
        list.setClipToPadding(false);
        list.setAdapter(adapter);
        frame.addView(list, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        empty = Ui.text(c, "", 14, Theme.textSecondary);
        empty.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        empty.setPadding(Theme.dp(16), Theme.dp(32), Theme.dp(16), 0);
        empty.setVisibility(View.GONE);
        frame.addView(empty, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        root.addView(frame, Ui.lp(Ui.MATCH, 0, 1));
    }

    public View view() {
        return root;
    }

    public ListView listView() {
        return list;
    }

    public void setEmptyText(String s) {
        empty.setText(s);
    }

    /** Clears the search; true if there was one. */
    public boolean clearSearch() {
        if (search == null || search.getText().length() == 0) return false;
        search.setText("");
        return true;
    }

    public void setItems(List<Item> items) {
        all.clear();
        all.addAll(items);
        for (Item i : all) {
            if (i.header == null) {
                i.searchText = normalize(i.primary + " " + (i.secondary == null ? "" : i.secondary) + " "
                        + i.searchText);
            }
        }
        apply();
    }

    /** Rebinds the visible rows (states changed). */
    public void refresh() {
        adapter.notifyDataSetChanged();
    }

    private static String normalize(String s) {
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "");
    }

    private void apply() {
        shown.clear();
        Item pendingHeader = null;
        for (Item i : all) {
            if (i.header != null) {
                pendingHeader = i;
                continue;
            }
            if (!filter.isEmpty() && !i.searchText.contains(filter)) continue;
            if (pendingHeader != null) {
                shown.add(pendingHeader);
                pendingHeader = null;
            }
            shown.add(i);
        }
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private final EntityRowView.Listener rowListener = new EntityRowView.Listener() {
        @Override
        public void onRowClick(EntityRowView row) {
            Item i = (Item) row.getTag();
            if (i != null && i.onClick != null) i.onClick.run();
        }

        @Override
        public boolean onRowLongClick(EntityRowView row) {
            return false;
        }

        @Override
        public void onTrailing(EntityRowView row, int index) {
            Item i = (Item) row.getTag();
            if (i == null) return;
            if (i.onTrailing != null) i.onTrailing.run();
            else if (i.onClick != null) i.onClick.run();
        }

        @Override
        public void onSlider(EntityRowView row, double value) {
        }
    };

    private final BaseAdapter adapter = new BaseAdapter() {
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int i) {
            return shown.get(i).header != null ? 0 : 1;
        }

        @Override
        public boolean isEnabled(int position) {
            return false;
        }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Item item = shown.get(i);
            if (item.header != null) {
                TextView t = convert instanceof TextView ? (TextView) convert : header(context);
                t.setText(item.header);
                return t;
            }
            EntityRowView row = convert instanceof EntityRowView ? (EntityRowView) convert : newRow();
            boolean same = row.getTag() == item;
            row.setTag(item);
            bindRow(row, item, same);
            return row;
        }
    };

    private EntityRowView newRow() {
        EntityRowView row = new EntityRowView(context);
        row.setListener(rowListener);
        row.setLayoutParams(new AbsListView.LayoutParams(Ui.MATCH, Ui.WRAP));
        row.setPadding(Theme.dp(12), 0, Theme.dp(16), 0);
        return row;
    }

    static TextView header(Context c) {
        TextView t = Ui.title(c, "", 14);
        t.setTextColor(Theme.textSecondary);
        t.setPadding(Theme.dp(16), Theme.dp(16), Theme.dp(16), Theme.dp(6));
        t.setLayoutParams(new AbsListView.LayoutParams(Ui.MATCH, Ui.WRAP));
        return t;
    }

    /** Default binding: icon or picture, texts, trailing text or chevron, then the item's own binder. */
    static void bindRow(final EntityRowView row, final Item item, boolean same) {
        row.setRowClickable(item.onClick != null);
        row.setIcon(item.icon, item.iconColor);
        row.setName(item.primary);
        row.setSecondary(item.secondary);
        if (item.chevron) row.setTrailingIcons(new String[]{"mdi:chevron-right"}, new boolean[]{true});
        else if (item.trailingText != null) row.setTrailingText(item.trailingText);
        else row.setTrailingNone();
        if (!same) row.setPicture(null);
        if (item.picture != null) {
            final int size = Theme.dp(40);
            ImageLoader.load(item.picture, size, size, false, b -> {
                if (row.getTag() == item) row.setPicture(b);
            });
        }
        if (item.binder != null) item.binder.bind(row, item);
    }
}
