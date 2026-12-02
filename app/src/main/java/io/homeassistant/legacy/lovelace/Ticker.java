package io.homeassistant.legacy.lovelace;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * One shared timer for everything time based (relative dates, timers countdown), running only while a
 * dashboard is on screen. Listeners ask for second or minute resolution.
 */
public final class Ticker {
    public interface Listener {
        void onTick(boolean minute);
    }

    private static final List<Listener> perSecond = new ArrayList<>();
    private static final List<Listener> perMinute = new ArrayList<>();
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static boolean running;
    private static int seconds;

    private Ticker() {
    }

    public static void addSecond(Listener l) {
        if (!perSecond.contains(l)) perSecond.add(l);
    }

    public static void addMinute(Listener l) {
        if (!perMinute.contains(l)) perMinute.add(l);
    }

    public static void remove(Listener l) {
        perSecond.remove(l);
        perMinute.remove(l);
    }

    public static void start() {
        if (running) return;
        running = true;
        handler.postDelayed(tick, 1000);
    }

    public static void stop() {
        running = false;
        handler.removeCallbacks(tick);
    }

    private static final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            boolean fast = !perSecond.isEmpty();
            boolean minute;
            if (fast) {
                seconds++;
                for (Listener l : perSecond.toArray(new Listener[0])) l.onTick(false);
                minute = seconds % 30 == 0;
            } else {
                seconds = 0;
                minute = true;
            }
            if (minute) {
                for (Listener l : perMinute.toArray(new Listener[0])) l.onTick(true);
            }
            // Relative times only need a refresh every 30 s: do not wake up every second for nothing.
            handler.postDelayed(this, fast ? 1000 : 30000);
        }
    };
}
