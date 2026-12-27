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

    /** Keys that belong to the driver (exact names), on top of every nag's own two: its Keep
     *  off key, safety systems included (docs/adr/0002), and its "btn_" key (the button set).
     *  Those come from the Nag rows, so a new nag is per driver without being listed here. */
    static final String[] KEYS = {
            // the driver's seat: fan / heat pick and the Auto temperatures
            "seat_driver", "seat_heat_below", "seat_fan_above", "seat_auto_level",
            // open at start + the background apps (#77)
            "open_first", "open_second", "open_media", "open_media_2",
            // live on the dash (#77)
            "live_dash",
            // sunshade, keep Wi-Fi on, regen braking, drive mode (#29), steering feel and brake feel
            "sunshade_mode", "sunshade_below", "sunshade_pct", "keep_wifi_on", "regen_mode", "drive_mode", "steer_feel",
            "brake_feel",
    };
    static final String BUTTON_PREFIX = Nag.BUTTON_PREFIX;

    static boolean owned(String key) {
        if (key == null) return false;
        if (key.startsWith(BUTTON_PREFIX)) return true;
        for (Nag n : Nag.ALL) if (n.killKey.equals(key)) return true;
        for (String k : KEYS) if (k.equals(key)) return true;
        return false;
    }

    /** What a new driver starts with: the current driver's settings minus the Keep off and
     *  button-set keys of the safety systems. A new driver never inherits those: each driver
     *  confirms a safety system for themselves (docs/adr/0002). Missing keys fall back to the
     *  defaults: safety systems on, off the buttons. */
    static Map<String, Object> forNewDriver(Map<String, ?> all) {
        Map<String, Object> out = pick(all);
        for (Nag n : Nag.ALL) {
            if (!n.safety()) continue;
            out.remove(n.killKey);
            out.remove(n.buttonKey());
        }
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
        // A key that became per-driver after the incoming copy was saved isn't in it: keep what
        // was live, so updating doesn't quietly change it on the first switch (#77: live_dash).
        for (String k : INHERIT) {
            if (!incoming.containsKey(k) && now.containsKey(k)) live.put(k, now.get(k));
        }
    }

    /** Per-driver keys added after drivers existed (0.10.22): a copy without one inherits it. */
    static final String[] INHERIT = {"live_dash"};

    // ---- Names, colours, initials

    /** Blue, teal, purple, pink: the four cabin light colours matched on a car (IAL_COLOURS),
     *  and up to 0.10.25-exp1 each driver's own colour. */
    static final int[] COLOURS = {0xFF3E7BFA, 0xFF1FB5A8, 0xFF8C6CF2, 0xFFE35D9C};
    static final String[] COLOUR_NAMES = {"Blue", "Teal", "Purple", "Pink"};
    /** The car's ambient light colour (1-127) nearest each of COLOURS, matched in the dark on
     *  @m1ckyb's AU Sealion 7 (PR #31, 9 Dec: Purple 1 -> 5, Pink 113 -> 108). */
    static final int[] IAL_COLOURS = {12, 36, 5, 108};

    static int ialForIndex(int idx) {
        return idx >= 0 && idx < IAL_COLOURS.length ? IAL_COLOURS[idx] : IAL_COLOURS[0];
    }
    /** Driver 1 before anyone has named them. */
    static final int UNNAMED = 0xFF5D6066;
    /** The badge behind every driver's initials (the same for both: they're told apart by the
     *  letters, and the cabin light's are the only colours to pick: owner, 25 Dec). */
    static final int BADGE = 0xFF45474D;

    // ---- Regen braking and drive mode (issue #29): per driver, only ever set in Park

    static final String KEY_REGEN = "regen_mode", KEY_DRIVE_MODE = "drive_mode", KEY_STEER_FEEL = "steer_feel",
            KEY_BRAKE_FEEL = "brake_feel";

    /** How many picks KEY_REGEN, KEY_DRIVE_MODE or KEY_STEER_FEEL has. */
    static int pickCount(String key) {
        if (KEY_DRIVE_MODE.equals(key)) return DRIVE_WORDS.length;
        if (KEY_STEER_FEEL.equals(key)) return STEER_WORDS.length;
        if (KEY_BRAKE_FEEL.equals(key)) return BRAKE_WORDS.length;
        return REGEN_WORDS.length;
    }

    /** Pick 0 for both: the app doesn't set it and the car keeps its own. */
    static final int LEAVE = 0;
    /** Regen picks. Not "Off" for the first: regen can't be switched off. */
    static final String[] REGEN_WORDS = {"Don't set", "Standard", "High"};
    /** What each regen pick writes: ISettingService setEnergyFeedback, as the car's own Settings
     *  sends it (2 Standard, 3 High) and reads back the same (car test 9 Dec 2026). */
    static final int[] REGEN_WRITE = {0, 2, 3};
    /** Drive mode picks. Snow is left out on purpose: it's for the road on the day, not a habit
     *  to bring back at every start. */
    static final String[] DRIVE_WORDS = {"Don't set", "Normal", "Eco", "Sport"};
    /** What each drive mode pick writes: ICarBodyService setOperationMode 1 Normal, 2 Eco,
     *  3 Sport (4 Snow). getOperationMode reads one less (car test 9 Dec 2026). */
    static final int[] DRIVE_WRITE = {0, 1, 2, 3};
    /** Steering feel (EPS assist) picks: Don't set / Comfort / Sport via ISettingService.setSteerAssis
     *  (2 Comfort, 3 Sport; verified on AU Sealion 7, 14 Dec 2026). */
    static final String[] STEER_WORDS = {"Don't set", "Comfort", "Sport"};
    static final int[] STEER_WRITE = {0, 2, 3};
    /** Brake feel (Vehicle > Intelligent Chassis > Brake assist mode) picks: Don't set / Comfort /
     *  Sport via ISettingService.setBrakePedalMode. Writes what the car's own Settings sends
     *  (AiChassisFragment: Comfort 2, Sport 1); getBrakePedalMode reads 0 Comfort, 1 Sport
     *  (read mapped on the AU car 14 Dec 2026). */
    static final String[] BRAKE_WORDS = {"Don't set", "Comfort", "Sport"};
    static final int[] BRAKE_WRITE = {0, 2, 1};

    /** HUD (issue #42 / #100): BYD's sliders, raw. Height 1-21 (shown as -10 to +10), brightness 1-11.
     *  Power state (ISettingService getHudState / setHudState): 1 = on, 2 = off, as BYD's own HUD
     *  page writes and reads it (BydCarSettings HudUpShowFragment: switch on -> 1, shown on when 1). */
    static final int HUD_HEIGHT_MAX = 21, HUD_BRIGHT_MAX = 11;
    static final int HUD_POWER_ON = 1, HUD_POWER_OFF = 2;

    /** A HUD reading the car really gave (0 = no reading, BYD's own screen then shows its default). */
    static boolean hudOk(int height, int brightness) {
        return height >= 1 && height <= HUD_HEIGHT_MAX && brightness >= 1 && brightness <= HUD_BRIGHT_MAX;
    }

    /** A HUD power reading the car really gave (1 on, 2 off; anything else = no reading). */
    static boolean hudPowerOk(int raw) {
        return raw == HUD_POWER_OFF || raw == HUD_POWER_ON;
    }

    /** Ambient light brightness: BYD's My Car slider, 1-6 (it refuses anything else). */
    static final int AMBIENT_BRIGHT_MIN = 1, AMBIENT_BRIGHT_MAX = 6;

    static boolean ambientBrightOk(int b) {
        return b >= AMBIENT_BRIGHT_MIN && b <= AMBIENT_BRIGHT_MAX;
    }

    /** Driver's set temperature, whole degrees C as getTempratureMain reads it (24 on the AU car). */
    static final int TEMP_MIN = 17, TEMP_MAX = 33;

    static boolean tempOk(int t) {
        return t >= TEMP_MIN && t <= TEMP_MAX;
    }

    /** A driver's temperature goes in only while the A/C is on (1) and Hot day start isn't in
     *  its Max cooling minute: never switches the A/C on by itself, never fights Hot day start. */
    static boolean tempNow(int acRaw, boolean hotCooling) {
        return acRaw == 1 && !hotCooling;
    }

    /** What getBrakePedalMode reads after writing a BRAKE_WRITE value. */
    static int brakeRead(int write) {
        return write == 1 ? 1 : 0;
    }

    static int driveModeRead(int write) {
        return write - 1;
    }

    /** What AdasClient.driveMode() should read after writing: on the Shark 6 it's
     *  setting.getDriveMode, which reads the written number back (Live.SHARK_DM + write). */
    static int driveModeRead(int write, boolean shark) {
        return shark ? Live.SHARK_DM + write : driveModeRead(write);
    }

    /** parkWrite: nothing to send. */
    static final int NOTHING = 0;
    /** parkWrite: not now, try again at the next Park. */
    static final int WAIT = -1;

    /**
     * What to send the car now for a driver's regen or drive mode pick. NOTHING when there's no
     * pick or only one driver (the car keeps its own setting then). WAIT unless the car is in
     * Park and standing still, or when the gear can't be read: these change how the car drives,
     * so they never change under the driver's foot. Otherwise the value to write.
     */
    static int parkWrite(int pick, int[] writes, boolean twoDrivers, int gear, float speed) {
        if (!twoDrivers || pick <= LEAVE || pick >= writes.length) return NOTHING;
        if (gear < 0 || !Seats.mayMove(gear, speed)) return WAIT;
        return writes[pick];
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

    /** "Jaso's settings" (Australian English: names ending in s still take 's). English only: on
     *  screen use {@link #seatOf} / {@link #settingsOf}, whole phrases a language can reorder. */
    static String possessive(String name) {
        return name + "'s";
    }

    /** "Jaso's seat": the seat memory position button. */
    static String seatOf(String name) {
        return Words.f("pure_driver_seat", name);
    }

    /** "Jaso's settings": the heading over a driver's settings (the screen may upper-case it). */
    static String settingsOf(String name) {
        return Words.f("pure_driver_settings", name);
    }

    // COLOUR_NAMES, REGEN_WORDS and DRIVE_WORDS stay English (the logs use them, and they're
    // built when the class loads, before the app has picked a language). On screen, use these.

    static String colourName(int i) {
        switch (i) {
            case 1: return Words.t("pure_colour_teal");
            case 2: return Words.t("pure_colour_purple");
            case 3: return Words.t("pure_colour_pink");
            default: return Words.t("pure_colour_blue");
        }
    }

    static String regenWord(int pick) {
        switch (pick) {
            case 1: return Words.t("pure_regen_standard");
            case 2: return Words.t("pure_regen_high");
            default: return Words.t("pure_drive_dont_set");
        }
    }

    static String driveWord(int pick) {
        switch (pick) {
            case 1: return Words.t("pure_drive_normal");
            case 2: return Words.t("pure_drive_eco");
            case 3: return Words.t("pure_drive_sport");
            default: return Words.t("pure_drive_dont_set");
        }
    }

    static String steerWord(int pick) {
        switch (pick) {
            case 1: return Words.t("pure_steer_comfort");
            case 2: return Words.t("pure_drive_sport");
            default: return Words.t("pure_drive_dont_set");
        }
    }

    static String brakeWord(int pick) {
        switch (pick) {
            case 1: return Words.t("pure_steer_comfort");
            case 2: return Words.t("pure_drive_sport");
            default: return Words.t("pure_drive_dont_set");
        }
    }

    // ---- Words for the driver notice and the switch card

    /** The safety systems a set of kept-off nags includes, in screen order, as the car menu
     *  names them. */
    static List<String> safetyOff(Map<String, ?> settings) {
        List<String> out = new ArrayList<>();
        for (Nag n : Nag.ALL) if (n.safety() && on(settings, n.killKey)) out.add(n.label());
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
            s.append(i == off.size() - 1 ? Words.t("pure_list_and") : Words.t("pure_list_comma")).append(Words.inSentence(off.get(i)));
        }
        return s.append(' ').append(tail).toString();
    }

    /**
     * Where the driver button goes when nobody has dragged it: under the quick button and
     * centred on it, or above it when there is no room below, or beside it (towards the middle
     * of the screen) when there is no room either way. All in px; returns top-left {x, y}.
     */
    static int[] besideQuick(int qx, int qy, int quick, int size, int gap, int w, int h, int top) {
        int[] at = besideQuick(qx, qy, quick, size, gap, w, h);
        at[1] = floatY(at[1], size, h, top);
        return at;
    }

    static final String START_BAR = "bar", START_BOX = "box", START_NOTIFICATION = "notification",
            START_NOTHING = "nothing";

    /** What a car start shows with two drivers (issue #38). box = the owner picked the Who's
     *  driving box (one tap to switch; its tiles name any safety system kept off), else the
     *  "Driving: name" bar. Neither can float without the overlay permission: then a driver with
     *  a safety system off still gets a notification (docs/adr/0002) and nobody else gets anything. */
    static String atStart(boolean boxPicked, boolean canFloat, boolean safetyOff) {
        if (!canFloat) return safetyOff ? START_NOTIFICATION : START_NOTHING;
        return boxPicked ? START_BOX : START_BAR;
    }

    /** Where a floating button may sit up and down: on screen, and never in the top strip where
     *  the car's status bar is. A touch there pulls the car's menu down instead of reaching the
     *  button, so a button left there couldn't be dragged back (issue #37). If the screen is too
     *  short for both, the bottom edge wins. */
    static int floatY(int y, int size, int h, int top) {
        return Math.max(0, Math.min(Math.max(y, top), h - size));
    }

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
