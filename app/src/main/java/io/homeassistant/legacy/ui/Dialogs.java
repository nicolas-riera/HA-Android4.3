package io.homeassistant.legacy.ui;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;

import java.util.Calendar;

import io.homeassistant.legacy.R;

/** Small platform dialogs (Holo) for selects, text and date inputs. */
public final class Dialogs {
    public interface OnText {
        void onText(String text);
    }

    public interface OnIndex {
        void onIndex(int index);
    }

    private Dialogs() {
    }

    private static int theme() {
        return Theme.dark ? AlertDialog.THEME_HOLO_DARK : AlertDialog.THEME_HOLO_LIGHT;
    }

    public static void select(Context c, String title, String[] options, int current, OnIndex cb) {
        new AlertDialog.Builder(c, theme())
                .setTitle(title)
                .setSingleChoiceItems(options, current, (d, which) -> {
                    d.dismiss();
                    cb.onIndex(which);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    public static void text(Context c, String title, String value, boolean password, OnText cb) {
        final EditText e = new EditText(c);
        e.setText(value);
        e.setSingleLine(true);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (value != null) e.setSelection(value.length());
        FrameLayout wrap = new FrameLayout(c);
        wrap.setPadding(Theme.dp(16), Theme.dp(8), Theme.dp(16), 0);
        wrap.addView(e);
        AlertDialog d = new AlertDialog.Builder(c, theme())
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton(R.string.ok, (dialog, w) -> cb.onText(e.getText().toString()))
                .setNegativeButton(R.string.cancel, null)
                .create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    public static void confirm(Context c, String message, Runnable onOk) {
        new AlertDialog.Builder(c, theme())
                .setMessage(message)
                .setPositiveButton(R.string.ok, (d, w) -> onOk.run())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    public interface OnDate {
        void onDate(int year, int month, int day);
    }

    public interface OnTime {
        void onTime(int hour, int minute);
    }

    public static void date(Context c, Calendar initial, OnDate cb) {
        new DatePickerDialog(c, theme(), (v, y, m, d) -> cb.onDate(y, m + 1, d),
                initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH)).show();
    }

    public static void time(Context c, int hour, int minute, OnTime cb) {
        new TimePickerDialog(c, theme(), (v, h, m) -> cb.onTime(h, m), hour, minute,
                android.text.format.DateFormat.is24HourFormat(c)).show();
    }
}
