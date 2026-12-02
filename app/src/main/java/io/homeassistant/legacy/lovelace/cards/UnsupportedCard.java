package io.homeassistant.legacy.lovelace.cards;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import io.homeassistant.legacy.R;
import io.homeassistant.legacy.lovelace.Card;
import io.homeassistant.legacy.lovelace.CardContext;
import io.homeassistant.legacy.ui.Theme;
import io.homeassistant.legacy.ui.Ui;

/** Placeholder for card types this client cannot render (custom web components, iframes...). */
public final class UnsupportedCard extends Card {
    private final String type;

    public UnsupportedCard(CardContext ctx, JSONObject config, String type) {
        super(ctx, config);
        this.type = type;
    }

    @Override
    protected View build() {
        LinearLayout l = Ui.horizontal(context);
        l.setBackgroundDrawable(Ui.round(Theme.alpha(Theme.warning, 0.12f), Theme.CARD_RADIUS,
                Theme.alpha(Theme.warning, 0.5f), 1));
        l.setPadding(Theme.dp(12), Theme.dp(10), Theme.dp(12), Theme.dp(10));
        l.addView(Ui.icon(context, "mdi:puzzle-remove-outline", 20, Theme.warning), Ui.lp(Theme.dp(24), Theme.dp(24)));
        TextView t = Ui.text(context, context.getString(R.string.unsupported_card, type.isEmpty() ? "?" : type),
                13, Theme.textSecondary);
        t.setPadding(Theme.dp(10), 0, 0, 0);
        l.addView(t, Ui.lp(0, Ui.WRAP, 1));
        return l;
    }
}
