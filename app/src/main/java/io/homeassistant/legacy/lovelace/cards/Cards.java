package io.homeassistant.legacy.lovelace.cards;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/** Helpers shared by the card implementations. */
public final class Cards {
    private Cards() {
    }

    /** A vertical ha-card container. */
    public static LinearLayout container(Context c) {
        LinearLayout l = Ui.vertical(c);
        l.setBackgroundDrawable(Ui.cardBackground());
        return l;
    }

    public static View divider(Context c) {
        return Ui.divider(c);
    }

    public static int pad() {
        return Theme.dp(Theme.CARD_PADDING);
    }
}
