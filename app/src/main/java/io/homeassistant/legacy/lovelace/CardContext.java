package io.homeassistant.legacy.lovelace;

import android.content.Context;

/** What cards need from the hosting screen. */
public final class CardContext {
    public interface Host {
        void openMoreInfo(String entityId);

        void navigate(String path);

        void openAssist();
    }

    public final Context context;
    public final Host host;
    /** Width available to the card, in dp (used to pick layouts on narrow screens). */
    public int widthDp;
    /** Number of columns of the current view (the "view_columns" visibility condition). */
    public int viewColumns = 1;

    public CardContext(Context context, Host host, int widthDp) {
        this.context = context;
        this.host = host;
        this.widthDp = widthDp;
    }
}
