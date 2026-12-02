package io.homeassistant.legacy.ui;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import io.homeassistant.legacy.App;
import io.homeassistant.legacy.R;
import io.homeassistant.legacy.core.HaClient;
import io.homeassistant.legacy.util.J;

/** Assist: a conversation with Home Assistant's conversation agent. */
public final class AssistActivity extends Activity {
    private App app;
    private LinearLayout messages;
    private ScrollView scroll;
    private EditText input;
    private String conversationId;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = App.get();
        if (!app.prefs.isLoggedIn()) {
            finish();
            return;
        }
        LinearLayout outer = Ui.vertical(this);
        outer.setGravity(Gravity.BOTTOM);
        outer.setOnClickListener(v -> finish());
        LinearLayout sheet = Ui.vertical(this);
        sheet.setClickable(true);
        android.graphics.drawable.GradientDrawable bg = Ui.round(Theme.dialogBg, 16);
        float r = Theme.dpf(16);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackgroundDrawable(bg);

        LinearLayout head = Ui.horizontal(this);
        head.setPadding(Theme.dp(4), 0, Theme.dp(4), 0);
        TextView close = Ui.iconButton(this, "mdi:close", Theme.textPrimary);
        close.setOnClickListener(v -> finish());
        head.addView(close, Ui.lp(Theme.dp(48), Theme.dp(48)));
        TextView title = Ui.title(this, getString(R.string.assist), 18);
        head.addView(title, Ui.lp(0, Ui.WRAP, 1));
        sheet.addView(head, Ui.lp(Ui.MATCH, Theme.dp(48)));

        scroll = new ScrollView(this);
        messages = Ui.vertical(this);
        messages.setPadding(Theme.dp(12), Theme.dp(4), Theme.dp(12), Theme.dp(8));
        scroll.addView(messages);
        int maxHeight = getResources().getDisplayMetrics().heightPixels / 2;
        sheet.addView(scroll, Ui.lp(Ui.MATCH, maxHeight));

        LinearLayout bar = Ui.horizontal(this);
        bar.setPadding(Theme.dp(12), Theme.dp(4), Theme.dp(4), Theme.dp(8));
        input = Ui.edit(this, getString(R.string.assist_hint), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEND || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                send();
                return true;
            }
            return false;
        });
        bar.addView(input, Ui.lp(0, Ui.WRAP, 1));
        TextView sendButton = Ui.iconButton(this, "mdi:send", Theme.primary);
        sendButton.setOnClickListener(v -> send());
        bar.addView(sendButton, Ui.lp(Theme.dp(48), Theme.dp(48)));
        sheet.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP));

        outer.addView(sheet, Ui.lp(Ui.MATCH, Ui.WRAP));
        setContentView(outer);
        bubble(getString(R.string.assist_welcome), false);
        app.client.acquire(this);
    }

    @Override
    protected void onDestroy() {
        if (app != null) app.client.release(this);
        super.onDestroy();
    }

    private void bubble(CharSequence text, boolean mine) {
        TextView t = Ui.text(this, text, 15, mine ? 0xFFFFFFFF : Theme.textPrimary);
        t.setPadding(Theme.dp(12), Theme.dp(8), Theme.dp(12), Theme.dp(8));
        android.graphics.drawable.GradientDrawable bg = Ui.round(mine ? Theme.primary
                : Ui.blend(Theme.dialogBg, Theme.alpha(Theme.textPrimary, 0.08f)), 12);
        float r = Theme.dpf(12), s = Theme.dpf(2);
        bg.setCornerRadii(mine ? new float[]{r, r, r, r, s, s, r, r} : new float[]{r, r, r, r, r, r, s, s});
        t.setBackgroundDrawable(bg);
        LinearLayout.LayoutParams lp = Ui.lpMargins(Ui.WRAP, Ui.WRAP, mine ? Theme.dp(40) : 0, Theme.dp(4),
                mine ? 0 : Theme.dp(40), Theme.dp(4));
        lp.gravity = mine ? Gravity.RIGHT : Gravity.LEFT;
        messages.addView(t, lp);
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void send() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        bubble(text, true);
        HaClient.Command cmd = HaClient.newCommand("conversation/process").putSafe("text", text)
                .putSafe("language", app.hass.language());
        if (conversationId != null) cmd.putSafe("conversation_id", conversationId);
        app.client.send(cmd, (ok, r, e) -> {
            if (!ok || !(r instanceof JSONObject)) {
                bubble(getString(R.string.assist_error, e == null ? "?" : J.str(e, "message", "?")), false);
                return;
            }
            JSONObject res = (JSONObject) r;
            conversationId = J.str(res, "conversation_id", conversationId);
            JSONObject response = res.optJSONObject("response");
            JSONObject speech = response == null ? null : response.optJSONObject("speech");
            JSONObject plain = speech == null ? null : speech.optJSONObject("plain");
            String answer = plain == null ? null : J.str(plain, "speech");
            bubble(answer == null || answer.isEmpty() ? "…" : answer, false);
        });
    }
}
