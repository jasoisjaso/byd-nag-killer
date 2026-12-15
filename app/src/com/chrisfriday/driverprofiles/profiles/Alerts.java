package com.chrisfriday.driverprofiles.profiles;

/**
 * The seven Alerts (see GLOSSARY): the driver-assistance Settings a Profile can switch off at a Drive start. One place knows, for each of them, what
 * it is called, in what order the app deals with them, where the old single-driver app kept its "off" choice, and what the car's raw answers mean.
 * No Android in it, so it is tested on the Mac.
 *
 * THE INTERFACE: {@link #ALL}, {@link #is}, {@link #label}, {@link #prefKey}, {@link #isOff} and {@link #config} (a Profile's config for an Alert, both ways), and {@link #state} over a {@link Readings} that holds only the raw numbers
 * the service read from the car. A Setting that is not an Alert is refused (IllegalArgumentException) rather than treated as one of them.
 *
 * Not in here: the calls that switch an Alert off or back on (they need the car's binder, in ProfileService), and the speed limit warning
 * (ADAS_SPEED_WARN is not switched off at a Drive start; its numbers are in {@link Wire}).
 */
public final class Alerts {
    private Alerts() {}

    public static final int ON = 1, OFF = 0, UNKNOWN = -1;

    /** The car's read numbers for child detection: 1 Standard and 3 Delay are both on, 2 is off. */
    public static final int CPD_ON = 1, CPD_OFF = 2, CPD_DELAY = 3;

    /** The Alerts in the order they are checked and shown. */
    public static final Setting[] ALL = {Setting.ADAS_DMS, Setting.ADAS_LANE, Setting.ADAS_ELKA, Setting.ADAS_FCTB,
            Setting.ADAS_AEB, Setting.ADAS_CHIME, Setting.ADAS_CPD};

    public static boolean is(Setting s) {
        for (Setting a : ALL) if (a == s) return true;
        return false;
    }

    private static Setting need(Setting s) {
        if (!is(s)) throw new IllegalArgumentException(s + " is not an Alert");
        return s;
    }

    /** The short name the floating button and the result card use ("Cross traffic brake"), from the language file. */
    public static String label(Setting s) { return Lang.t(labelKey(s)); }

    public static String labelKey(Setting s) {
        switch (need(s)) {
            case ADAS_DMS: return "alert.dms";
            case ADAS_LANE: return "alert.lane";
            case ADAS_CHIME: return "alert.chime";
            case ADAS_FCTB: return "alert.fctb";
            case ADAS_ELKA: return "alert.elka";
            case ADAS_AEB: return "alert.aeb";
            default: return "alert.cpd";
        }
    }

    /** Where the old single-driver app kept "this one is switched off". Read once, when the Default profile is made; the names must not change. */
    public static String prefKey(Setting s) {
        switch (need(s)) {
            case ADAS_DMS: return "dms_off";
            case ADAS_LANE: return "lane_off";
            case ADAS_CHIME: return "tone_off";
            case ADAS_FCTB: return "fctb_off";
            case ADAS_ELKA: return "elka_off";
            case ADAS_AEB: return "aeb_off";
            default: return "cpd_off";
        }
    }

    /** The raw numbers last read from the car (the service writes, any thread reads). Nothing here is interpreted; {@link Alerts#state} does that. */
    public static final class Readings {
        public static final int NONE = Integer.MIN_VALUE;
        /** Driver monitoring: the master switch, fatigue and attention, each 1 on, 0 off, -1 not read. */
        public volatile int dms = -1, fatigue = -1, attention = -1;
        /** Lane assist as read: 0 Off, 1 Warning, 2 Prevent, 3 Both. */
        public volatile int lane = NONE;
        /** Speed limit tone as read: 0 on, 1 off (the car's read and write numbers differ). */
        public volatile int tone = NONE;
        /** Speed limit warning, on either of the car's two buses: 1 on. */
        public volatile int slw2d5 = NONE, slw2b4 = NONE;
        /** Child detection as read (see CPD_*). */
        public volatile int cpd = NONE;
        /** Front cross traffic brake as read: 1 or 2 on, 0 off, 3 not fitted. */
        public volatile int fctb = NONE;
        /** Emergency lane keeping, on either of the car's two readings: 1 or 2 on, 0 off, 3 not fitted. */
        public volatile int elka32f = NONE, elka2f0 = NONE;
        /** Emergency braking as read: 1 on, 0 or 2 off. */
        public volatile int aeb = NONE;
    }

    /** ON, OFF or UNKNOWN (not read yet, not fitted, or a number nobody understands) for one Alert. */
    public static int state(Setting s, Readings r) {
        switch (need(s)) {
            case ADAS_DMS:
                if (r.dms < 0) return UNKNOWN;
                // the main switch alone: on a real Sealion 7 (2026-12-07) turning it off left fatigue and attention reading on
                return r.dms == 1 ? ON : OFF;
            case ADAS_LANE:
                return r.lane == Readings.NONE ? UNKNOWN : r.lane == 0 ? OFF : ON;
            case ADAS_CHIME:
                return tone(r);   // the prompt tone alone: the speed limit warning is a Setting of its own
            case ADAS_FCTB:
                return assist(r.fctb);
            case ADAS_ELKA: {
                int a = assist(r.elka32f), b = assist(r.elka2f0);
                return a == ON || b == ON ? ON : a == OFF || b == OFF ? OFF : UNKNOWN;
            }
            case ADAS_AEB:
                return r.aeb == 1 ? ON : r.aeb == 0 || r.aeb == 2 ? OFF : UNKNOWN;
            default:   // ADAS_CPD
                return r.cpd == CPD_ON || r.cpd == CPD_DELAY ? ON : r.cpd == CPD_OFF ? OFF : UNKNOWN;
        }
    }

    /** The speed limit tone alone, normalised: ON, OFF or UNKNOWN. This is the chime. */
    public static int tone(Readings r) { return r.tone == Readings.NONE ? UNKNOWN : r.tone == 0 ? ON : OFF; }

    /** The speed limit warning alone, on either bus: ON, OFF or UNKNOWN. */
    public static int slw(Readings r) {
        if (r.slw2d5 == Readings.NONE && r.slw2b4 == Readings.NONE) return UNKNOWN;
        return r.slw2d5 == 1 || r.slw2b4 == 1 ? ON : OFF;
    }

    /** The Lane assist mode as the Setting names it ("off", "alert", "assist"), or null when it has not been read. */
    public static String laneMode(Readings r) {
        return r.lane == Readings.NONE ? null : r.lane == 0 ? "off" : r.lane == 1 ? "alert" : "assist";
    }

    /**
     * Does this Setting's config switch the Alert off? Lane assist says it by mode ("off"); the other six by "on" being false. Anything else, an empty
     * config or an odd value, is not off: a Profile that says nothing leaves the Alert alone.
     */
    public static boolean isOff(Setting s, java.util.Map<String, Object> config) {
        need(s);
        return s == Setting.ADAS_LANE ? "off".equals(config.get("mode")) : Boolean.FALSE.equals(config.get("on"));
    }

    /** The config that reads back from the car: {@link #isOff}'s inverse. {@code state} is {@link #state}'s answer, {@code laneMode} {@link #laneMode}'s (used by lane assist only). */
    public static java.util.Map<String, Object> config(Setting s, int state, String laneMode) {
        need(s);
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        if (s == Setting.ADAS_LANE) m.put("mode", laneMode);
        else m.put("on", state == ON);
        return m;
    }

    /** The car menu's reading for an on/off assist switch: 1 or 2 on, 0 off, anything else (3 = not fitted, or no answer) unknown. */
    private static int assist(int raw) { return raw == 1 || raw == 2 ? ON : raw == 0 ? OFF : UNKNOWN; }
}
