package io.homeassistant.legacy.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.util.DisplayMetrics;

import io.homeassistant.legacy.Prefs;
import io.homeassistant.legacy.core.Entity;

/** Home Assistant default theme colors (light and dark) and dimension helpers. */
public final class Theme {
    public static boolean dark;
    public static float density = 1f;
    public static float scaledDensity = 1f;

    public static int primary, primaryDark, accent;
    public static int background, card, cardBorder, divider;
    public static int headerBg, headerText;
    public static int textPrimary, textSecondary, textDisabled;
    public static int sidebarBg, sidebarText, sidebarSelectedBg, sidebarIcon;
    public static int stateIcon, stateActive, stateInactive, stateUnavailable;
    public static int switchTrackOff, switchThumbOff;
    public static int dialogBg, rippleColor, inputBg, error, warning, success, info;

    // State colors from the frontend's default theme.
    public static final int AMBER = 0xFFFFC107, ORANGE = 0xFFFF9800, DEEP_ORANGE = 0xFFFF6F22, RED = 0xFFF44336,
            GREEN = 0xFF4CAF50, LIGHT_GREEN = 0xFF8BC34A, BLUE = 0xFF2196F3, LIGHT_BLUE = 0xFF03A9F4,
            CYAN = 0xFF00BCD4, TEAL = 0xFF009688, PURPLE = 0xFF926BC7, DEEP_PURPLE = 0xFF6E41AB,
            INDIGO = 0xFF3F51B5, PINK = 0xFFE91E63, BROWN = 0xFF795548, GREY = 0xFF9E9E9E, YELLOW = 0xFFFFEB3B,
            LIME = 0xFFCDDC39, BLUE_GREY = 0xFF607D8B;

    /**
     * Compact dimensions (dp/sp): the frontend's sizes are scaled down for small low resolution screens
     * (320x480 dp on the Gigaset SL930), keeping touch targets usable.
     */
    public static final int TOOLBAR_HEIGHT = 48, TABS_HEIGHT = 40, CARD_PADDING = 12, CARD_GAP = 6,
            SCREEN_PADDING = 6, ROW_HEIGHT = 44, TILE_HEIGHT = 52, CARD_RADIUS = 10;
    public static final float CARD_TITLE_SP = 18, TEXT_SP = 14, SMALL_SP = 12;

    private Theme() {
    }

    public static void init(Context context, Prefs prefs) {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        density = dm.density;
        scaledDensity = dm.scaledDensity;
        String mode = prefs.theme();
        boolean d;
        if (Prefs.THEME_DARK.equals(mode)) d = true;
        else if (Prefs.THEME_LIGHT.equals(mode)) d = false;
        else {
            int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            d = night == Configuration.UI_MODE_NIGHT_YES;
        }
        apply(d);
    }

    public static void apply(boolean darkMode) {
        dark = darkMode;
        // Home Assistant 2026 brand colors.
        primary = 0xFF009AC7;
        primaryDark = 0xFF007FA6;
        accent = 0xFFFF9800;
        error = 0xFFDB4437;
        warning = 0xFFFFA600;
        success = 0xFF43A047;
        info = 0xFF039BE5;
        stateActive = AMBER;
        stateUnavailable = 0xFFBDBDBD;
        if (!darkMode) {
            background = 0xFFFAFAFA;
            card = 0xFFFFFFFF;
            cardBorder = 0xFFE0E0E0;
            divider = 0x1F000000;
            headerBg = 0xFFFFFFFF;
            headerText = 0xFF212121;
            textPrimary = 0xFF212121;
            textSecondary = 0xFF727272;
            textDisabled = 0xFFBDBDBD;
            sidebarBg = 0xFFFFFFFF;
            sidebarText = 0xFF212121;
            sidebarIcon = 0xFF727272;
            sidebarSelectedBg = 0x1F009AC7;
            stateIcon = 0xFF44739E;
            stateInactive = 0xFF727272;
            switchTrackOff = 0xFF9E9E9E;
            switchThumbOff = 0xFFFAFAFA;
            dialogBg = 0xFFFFFFFF;
            rippleColor = 0x1F000000;
            inputBg = 0xFFF5F5F5;
        } else {
            // Measured on the frontend 2026.11 dark theme.
            background = 0xFF111111;
            card = 0xFF1C1C1C;
            cardBorder = 0xFF343434;
            divider = 0xFF343434;
            headerBg = 0xFF1C1C1C;
            headerText = 0xFFE1E1E1;
            textPrimary = 0xFFE1E1E1;
            textSecondary = 0xFF9B9B9B;
            textDisabled = 0xFF6F6F6F;
            sidebarBg = 0xFF1C1C1C;
            sidebarText = 0xFFE1E1E1;
            sidebarIcon = 0xFF929292;
            sidebarSelectedBg = 0x1F009AC7;
            stateIcon = 0xFF44739E;
            stateInactive = 0xFF9E9E9E;
            switchTrackOff = 0xFF5C5C5C;
            switchThumbOff = 0xFFBBBBBB;
            dialogBg = 0xFF1C1C1C;
            rippleColor = 0x1FFFFFFF;
            inputBg = 0xFF2A2A2A;
        }
    }

    public static int dp(float v) {
        return Math.round(v * density);
    }

    public static float dpf(float v) {
        return v * density;
    }

    public static float sp(float v) {
        return v * scaledDensity;
    }

    public static int alpha(int color, float a) {
        return (color & 0x00FFFFFF) | (Math.round(a * 255) << 24);
    }

    public static int parseColor(String s, int def) {
        if (s == null) return def;
        try {
            return Color.parseColor(s.trim());
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    /** Named HA colors used in card configs ("color: amber", "primary", "state"...). */
    public static int namedColor(String name, int def) {
        if (name == null) return def;
        switch (name) {
            case "primary":
                return primary;
            case "accent":
                return accent;
            case "red":
                return RED;
            case "pink":
                return PINK;
            case "purple":
                return PURPLE;
            case "deep-purple":
                return DEEP_PURPLE;
            case "indigo":
                return INDIGO;
            case "blue":
                return BLUE;
            case "light-blue":
                return LIGHT_BLUE;
            case "cyan":
                return CYAN;
            case "teal":
                return TEAL;
            case "green":
                return GREEN;
            case "light-green":
                return LIGHT_GREEN;
            case "lime":
                return LIME;
            case "yellow":
                return YELLOW;
            case "amber":
                return AMBER;
            case "orange":
                return ORANGE;
            case "deep-orange":
                return DEEP_ORANGE;
            case "brown":
                return BROWN;
            case "grey":
            case "light-grey":
            case "dark-grey":
                return GREY;
            case "blue-grey":
                return BLUE_GREY;
            case "black":
                return 0xFF000000;
            case "white":
                return 0xFFFFFFFF;
            case "disabled":
                return stateUnavailable;
            default:
                return parseColor(name, def);
        }
    }

    /**
     * Color of an entity in its current state, as used by tiles and active icons.
     * Returns {@link #stateInactive} for inactive states.
     */
    public static int stateColor(Entity e) {
        if (e == null || e.isUnavailable()) return stateUnavailable;
        String s = e.state;
        String dc = e.deviceClass();
        switch (e.domain) {
            case "light":
                if (!"on".equals(s)) return stateInactive;
                return lightColor(e);
            case "switch":
            case "input_boolean":
            case "automation":
            case "siren":
            case "remote":
            case "group":
                return e.isActive() ? AMBER : stateInactive;
            case "fan":
                return "on".equals(s) ? CYAN : stateInactive;
            case "cover":
            case "valve":
                return "closed".equals(s) ? stateInactive : PURPLE;
            case "lock":
                if ("locked".equals(s)) return GREEN;
                if ("unlocked".equals(s) || "open".equals(s)) return RED;
                if ("jammed".equals(s)) return RED;
                return ORANGE;
            case "climate":
                return climateColor(s);
            case "water_heater":
                return "off".equals(s) ? stateInactive : DEEP_ORANGE;
            case "humidifier":
                return "on".equals(s) ? TEAL : stateInactive;
            case "media_player":
                return e.isActive() ? LIGHT_BLUE : stateInactive;
            case "person":
            case "device_tracker":
                return "home".equals(s) ? GREEN : stateInactive;
            case "alarm_control_panel":
                switch (s) {
                    case "disarmed":
                        return GREEN;
                    case "triggered":
                        return RED;
                    case "pending":
                    case "arming":
                        return ORANGE;
                    default:
                        return RED;
                }
            case "binary_sensor":
                if (!"on".equals(s)) return stateInactive;
                if ("battery".equals(dc) || "problem".equals(dc) || "safety".equals(dc) || "smoke".equals(dc)
                        || "gas".equals(dc) || "carbon_monoxide".equals(dc) || "heat".equals(dc)
                        || "moisture".equals(dc) || "tamper".equals(dc)) return RED;
                if ("door".equals(dc) || "window".equals(dc) || "opening".equals(dc) || "garage_door".equals(dc))
                    return PURPLE;
                if ("lock".equals(dc)) return RED;
                return AMBER;
            case "sensor":
                if ("battery".equals(dc) && e.isNumeric()) {
                    double v = e.numState(0);
                    return v >= 70 ? GREEN : v >= 30 ? ORANGE : RED;
                }
                return stateIcon;
            case "sun":
                return "above_horizon".equals(s) ? AMBER : INDIGO;
            case "vacuum":
            case "lawn_mower":
                return e.isActive() ? TEAL : stateInactive;
            case "timer":
                return "active".equals(s) ? AMBER : stateInactive;
            case "update":
                return "on".equals(s) ? ORANGE : stateInactive;
            case "script":
                return "on".equals(s) ? AMBER : stateIcon;
            case "weather":
                return stateIcon;
            default:
                return stateIcon;
        }
    }

    private static int lightColor(Entity e) {
        org.json.JSONArray rgb = e.list("rgb_color");
        if (rgb != null && rgb.length() == 3) {
            // Same contrast fix as the tile card: pale colors are saturated, white becomes light grey.
            float[] hsv = new float[3];
            Color.RGBToHSV(rgb.optInt(0), rgb.optInt(1), rgb.optInt(2), hsv);
            if (hsv[1] < 0.4f) {
                if (hsv[1] < 0.1f) hsv[2] = 225 / 255f;
                else hsv[1] = 0.4f;
            }
            return Color.HSVToColor(hsv);
        }
        return AMBER;
    }

    private static int climateColor(String s) {
        switch (s) {
            case "heat":
                return DEEP_ORANGE;
            case "cool":
                return BLUE;
            case "heat_cool":
                return AMBER;
            case "auto":
                return GREEN;
            case "dry":
                return ORANGE;
            case "fan_only":
                return CYAN;
            default:
                return stateInactive;
        }
    }

    /** Icon color in entity rows (state-badge): inactive states use the generic state icon color. */
    public static int rowIconColor(Entity e) {
        if (e == null || e.isUnavailable()) return stateUnavailable;
        int c = stateColor(e);
        if (c == stateInactive) return stateIcon;
        return c;
    }

    /** Approximate color of a white light at a color temperature (Tanner Helland's fit), opaque ARGB. */
    public static int kelvinColor(double kelvin) {
        double t = kelvin / 100.0;
        double r, g, b;
        if (t <= 66) {
            r = 255;
            g = 99.4708025861 * Math.log(t) - 161.1195681661;
            b = t <= 19 ? 0 : 138.5177312231 * Math.log(t - 10) - 305.0447927307;
        } else {
            r = 329.698727446 * Math.pow(t - 60, -0.1332047592);
            g = 288.1221695283 * Math.pow(t - 60, -0.0755148492);
            b = 255;
        }
        return Color.rgb(clamp255(r), clamp255(g), clamp255(b));
    }

    private static int clamp255(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
