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
            // sunshade, keep Wi-Fi on, regen braking (#29)
            "sunshade_mode", "sunshade_below", "sunshade_pct", "keep_wifi_on", "regen_mode",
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

    /** Blue, teal, purple, pink. Never orange, green, amber or red: in this app those mean
     *  "needs you", "healthy", "low / can't read" and danger (DESIGN.md). */
    static final int[] COLOURS = {0xFF3E7BFA, 0xFF1FB5A8, 0xFF8C6CF2, 0xFFE35D9C};
    static final String[] COLOUR_NAMES = {"Blue", "Teal", "Purple", "Pink"};
    /** The car's ambient light colour (1-127) nearest each of COLOURS, matched by eye on the AU
     *  Sealion 7 by @m1ckyb (PR #31). */
    static final int[] IAL_COLOURS = {12, 36, 1, 113};

    static int ialForIndex(int idx) {
        return idx >= 0 && idx < IAL_COLOURS.length ? IAL_COLOURS[idx] : IAL_COLOURS[0];
    }
    /** Driver 1 before anyone has named them. */
    static final int UNNAMED = 0xFF5D6066;

    // ---- Regen braking (issue #29), set per driver, only in Park

    static final int REGEN_LEAVE = 0, REGEN_STANDARD = 1, REGEN_HIGH = 2;
    /** By REGEN_*. Not "Off" for the first: regen can't be switched off, the app just doesn't set it. */
    static final String[] REGEN_WORDS = {"Don't set", "Standard", "High"};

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

    /**
     * The driver a connected phone says is driving (0 = leave it alone). Only in Park and
     * standing still, and only until the driver has been settled for this car start (by a phone
     * or by hand): a phone dropping and reconnecting on the road, or a passenger's phone joining
     * later, must never change whose nags and seat are in force.
     */
    static int bluetoothDriver(String addr1, String addr2, java.util.Set<String> connected,
                               int gear, float speed, boolean settledThisStart) {
        if (settledThisStart || gear < 0 || !Seats.mayMove(gear, speed)) return 0;
        return matchBluetooth(addr1, addr2, connected);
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
