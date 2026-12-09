package au.jaso.naglab;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Driver profiles, the parts with no Android in them (tested on the Mac by DriversTest).
 *
 * The app keeps every setting in one prefs file, and the code reads that file everywhere. A
 * driver profile is the set of keys below that belong to a person. The live prefs ARE the
 * current driver's settings, so a change made in the app is saved to the current driver
 * without anything extra. Each driver also has a copy in their own small file, and switching
 * driver swaps the copies:
 *   1. the live per-driver keys are written to the outgoing driver's copy,
 *   2. those keys are cleared from the live prefs,
 *   3. the incoming driver's copy is written into the live prefs.
 * A key that is missing from a copy falls back to the app's default, as it did before profiles.
 * Everything not listed here is car-wide: prices, the battery test, the passenger and rear seats,
 * the wheel, sharing, updates.
 */
final class DriverKeys {
    private DriverKeys() {
    }

    /** At most two: the car has two seat memory positions. */
    static final int MAX = 2;

    /** Keys that belong to the driver (exact names). "btn_" keys (the button set) too. */
    static final String[] KEYS = {
            // kept off, safety systems included (docs/adr/0002)
            "dms_off", "lane_off", "tone_off", "cpd_off", "fctb_off", "elka_off", "aeb_off",
            // the driver's seat: fan / heat pick and the Auto temperatures
            "seat_driver", "seat_heat_below", "seat_fan_above", "seat_auto_level",
            // open at start + the background app
            "open_first", "open_second", "open_media",
            // sunshade, keep Wi-Fi on, preferred regen & drive mode (#29)
            "sunshade_mode", "sunshade_below", "sunshade_pct", "keep_wifi_on", "regen_mode", "drive_mode",
    };
    static final String BUTTON_PREFIX = "btn_";

    static boolean owned(String key) {
        if (key == null) return false;
        if (key.startsWith(BUTTON_PREFIX)) return true;
        for (String k : KEYS) if (k.equals(key)) return true;
        return false;
    }

    /** Keep-off and button-set keys of the safety systems. A new driver never inherits these:
     *  each driver confirms a safety system for themselves (docs/adr/0002). */
    static final String[] SAFETY_KEYS = {
            "cpd_off", "fctb_off", "elka_off", "aeb_off",
            BUTTON_PREFIX + "cpd", BUTTON_PREFIX + "fctb", BUTTON_PREFIX + "elka", BUTTON_PREFIX + "aeb",
    };

    /** What a new driver starts with: the current driver's settings minus the safety ones
     *  (missing keys fall back to the defaults: safety systems on, off the buttons). */
    static Map<String, Object> forNewDriver(Map<String, ?> all) {
        Map<String, Object> out = pick(all);
        for (String k : SAFETY_KEYS) out.remove(k);
        return out;
    }

    /** The per-driver entries of a prefs map. */
    static Map<String, Object> pick(Map<String, ?> all) {
        Map<String, Object> out = new HashMap<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (owned(e.getKey()) && e.getValue() != null) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /**
     * Swap drivers on plain maps: live = the app's prefs (changed in place), outgoing = the
     * outgoing driver's copy (replaced with what's live now), incoming = the copy to load.
     */
    static void swap(Map<String, Object> live, Map<String, Object> outgoing, Map<String, ?> incoming) {
        Map<String, Object> now = pick(live);
        outgoing.clear();
        outgoing.putAll(now);
        for (String k : now.keySet()) live.remove(k);
        live.putAll(pick(incoming));
    }

    // ---- Names, colours, initials

    /** 16 profile colours (first 8 preserved for backward compatibility; all live-verified on AU Sealion 7). */
    static final int[] COLOURS = {
            0xFF3E7BFA, 0xFF1FB5A8, 0xFF8C6CF2, 0xFFE35D9C,
            0xFF22C55E, 0xFF06B6D4, 0xFFEF4444, 0xFFEAB308,
            0xFFC084FC, 0xFF6366F1, 0xFF38BDF8, 0xFF4ADE80,
            0xFFA3E635, 0xFFFB923C, 0xFFFFEDD5, 0xFFE0F2FE
    };
    static final String[] COLOUR_NAMES = {
            "Blue", "Teal", "Purple", "Pink",
            "Emerald", "Cyan", "Red", "Gold",
            "Lavender", "Indigo", "Sky Blue", "Mint",
            "Lime", "Orange", "Warm White", "Cool White"
    };
    /** Calibrated BYD DiLink 5 IAL colour indices (1..127) matching COLOURS[0..15] on AU Sealion 7:
     *  Blue=12, Teal=36, Purple=5, Pink=108, Emerald=58, Cyan=127, Red=104, Gold=85,
     *  Lavender=1, Indigo=8, Sky Blue=22, Mint=46, Lime=68, Orange=99, Warm White=116, Cool White=122. */
    static final int[] IAL_COLOURS = {
            12, 36, 5, 108, 58, 127, 104, 85,
            1, 8, 22, 46, 68, 99, 116, 122
    };

    static int ialForIndex(int idx) {
        return idx >= 0 && idx < IAL_COLOURS.length ? IAL_COLOURS[idx] : IAL_COLOURS[0];
    }
    /** Driver 1 before anyone has named them. */
    static final int UNNAMED = 0xFF5D6066;

    /** Normalize a custom hex colour to "#RRGGBB" (uppercase), or "" if empty/invalid. */
    static String cleanHex(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() != 6) return "";
        for (int i = 0; i < 6; i++) {
            char ch = s.charAt(i);
            boolean ok = (ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F');
            if (!ok) return "";
        }
        return "#" + s;
    }

    /** Parse a clean "#RRGGBB" colour into 0xFFRRGGBB, or 0 if invalid. */
    static int parseHex(String hex) {
        String clean = cleanHex(hex);
        if (clean.isEmpty()) return 0;
        return 0xFF000000 | Integer.parseInt(clean.substring(1), 16);
    }

    static String defaultName(int n) {
        return "Driver " + n;
    }

    /** A name as typed: trimmed, at most 16 characters, never empty. */
    static String clean(String typed, int n) {
        String s = typed == null ? "" : typed.trim().replaceAll("\\s+", " ");
        if (s.length() > 16) s = s.substring(0, 16).trim();
        return s.isEmpty() ? defaultName(n) : s;
    }

    /** What goes in the round badge: one letter, or two when both drivers start with the same
     *  letter (Jaso and Jess = "Ja" and "Je"). "Driver 1" shows its number. */
    static String initials(String name, String other) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) return "?";
        if (n.matches("Driver [12]")) return n.substring(7);
        String a = n.substring(0, 1).toUpperCase(Locale.ROOT);
        String o = other == null ? "" : other.trim();
        if (o.isEmpty() || !o.substring(0, 1).equalsIgnoreCase(a) || n.length() < 2) return a;
        return a + n.substring(1, 2).toLowerCase(Locale.ROOT);
    }

    /** "Jaso's settings" (Australian English: names ending in s still take 's). */
    static String possessive(String name) {
        return name + "'s";
    }

    // ---- Words for the driver notice and the switch card

    /** The safety systems a set of kept-off nags includes, in screen order, as the car menu
     *  names them. */
    static List<String> safetyOff(Map<String, ?> settings) {
        List<String> out = new ArrayList<>();
        if (on(settings, "elka_off")) out.add("Emergency lane keeping");
        if (on(settings, "fctb_off")) out.add("Cross traffic brake");
        if (on(settings, "aeb_off")) out.add("Emergency braking");
        if (on(settings, "cpd_off")) out.add("Child detection");
        return out;
    }

    private static boolean on(Map<String, ?> m, String k) {
        Object v = m.get(k);
        return v instanceof Boolean && (Boolean) v;
    }

    /** "Emergency braking off", "Emergency braking and cross traffic brake off",
     *  "Emergency lane keeping, cross traffic brake and emergency braking off". Always names
     *  every one: the driver must know which safety systems are off (docs/adr/0002).
     *  Empty when none. */
    static String safetyLine(List<String> off, String tail) {
        if (off.isEmpty()) return "";
        StringBuilder s = new StringBuilder(off.get(0));
        for (int i = 1; i < off.size(); i++) {
            s.append(i == off.size() - 1 ? " and " : ", ").append(lower(off.get(i)));
        }
        return s.append(' ').append(tail).toString();
    }

    private static String lower(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toLowerCase(Locale.ROOT) + s.substring(1);
    }

    /** Auto-select driver from connected Bluetooth MAC addresses.
     *  Returns 1 if only Driver 1's phone is connected, 2 if only Driver 2's phone is connected,
     *  or 0 if neither or BOTH phones are connected (ambiguous: never fight over the seat). */
    static int matchBluetooth(String addr1, String addr2, java.util.Set<String> connectedAddrs) {
        if (connectedAddrs == null || connectedAddrs.isEmpty()) return 0;
        boolean m1 = containsIgnoreCase(connectedAddrs, addr1);
        boolean m2 = containsIgnoreCase(connectedAddrs, addr2);
        if (m1 && !m2) return 1;
        if (m2 && !m1) return 2;
        return 0;
    }

    private static boolean containsIgnoreCase(java.util.Set<String> set, String target) {
        if (target == null) return false;
        String t = target.trim();
        if (t.isEmpty()) return false;
        for (String s : set) {
            if (s != null && t.equalsIgnoreCase(s.trim())) return true;
        }
        return false;
    }

    /**
     * Where the driver button goes when nobody has dragged it: under the quick button and
     * centred on it, or above it when there is no room below, or beside it (towards the middle
     * of the screen) when there is no room either way. All in px; returns top-left {x, y}.
     */
    static int[] besideQuick(int qx, int qy, int quick, int size, int gap, int w, int h) {
        int x = qx + (quick - size) / 2, y;
        if (qy + quick + gap + size <= h) {
            y = qy + quick + gap;
        } else if (qy - gap - size >= 0) {
            y = qy - gap - size;
        } else {
            y = qy + (quick - size) / 2;
            x = qx + quick / 2 > w / 2 ? qx - gap - size : qx + quick + gap;
        }
        x = Math.max(0, Math.min(x, w - size));
        y = Math.max(0, Math.min(y, h - size));
        return new int[]{x, y};
    }
}
