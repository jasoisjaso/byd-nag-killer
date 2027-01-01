package au.jaso.naglab;

/**
 * Comfort buttons on the home screen (#86, sbormann, 23 Dec: "the same behaviour as the mini
 * window only on homescreen"): one small card with seat heat and seat fans for both front
 * seats, and the steering wheel heat on a car that has it. A tap steps the level the way the
 * car's own buttons do: off, highest, then down to off. Every write is read back; the card shows the car's
 * reading, or what was just asked for until the car answers. No Android here.
 *
 * Unknown is not off: a reading the car didn't give shows as no reading, and a tap on it sends
 * nothing (it reads the car again instead).
 */
final class Comfort {
    private Comfort() {
    }

    /** The buttons. */
    static final int D_HEAT = 0, D_FAN = 1, WHEEL = 2, P_HEAT = 3, P_FAN = 4;
    /** Tow mode (#49, RackMode): on or off for this drive, not a level. Last on the card. */
    static final int TOW = 5, KINDS = 6;
    static final int UNKNOWN = -1;
    /** How solid the card's background is (%), its own setting, not the mini window's: the icons are
     *  thin grey lines, so below about half they vanish on a light map (owner photo, 25 Dec). */
    static final String KEY_SOLID = "comfort_solid";
    static final int SOLID_MIN = 50, SOLID_DEFAULT = 85;
    /** Below this the icons and names get a dark outline so they stay readable over a light map. */
    static final int SOLID_OUTLINE = 75;

    static int solid(int saved) {
        return Math.max(SOLID_MIN, Math.min(100, saved));
    }
    static final int TOOK = 0, DIDNT_TAKE = 1, NOT_READ = 2;

    /** Words the card uses (ComfortTest checks every language has them). */
    static final String[] WORDS = {"comfort_card", "comfort_card_sub", "comfort_driver", "comfort_passenger",
            "comfort_d_heat", "comfort_d_fan", "comfort_wheel", "comfort_p_heat", "comfort_p_fan", "comfort_spoken"};

    /** The highest level: seats low/high, the wheel low/med/high. */
    /** The card's buttons: the seats (when the comfort card is on), then Tow when asked for. */
    static int[] withTow(int[] seats, boolean comfort, boolean tow) {
        int[] s = comfort ? seats : new int[0];
        if (!tow) return s;
        int[] o = java.util.Arrays.copyOf(s, s.length + 1);
        o[s.length] = TOW;
        return o;
    }

    static int top(int kind) {
        if (kind == TOW) return 1;
        return kind == WHEEL ? 3 : 2;
    }

    /** The level a tap asks for. UNKNOWN when the button has no reading: nothing is sent.
     *  The car's own buttons go off, highest, down one at a time, off (#86 sbormann, #102
     *  pama84: \"Level 2 → Level 1, same order as in the car\"), so this does too. */
    static int next(int kind, int level) {
        if (level < 0 || level > top(kind)) return UNKNOWN;
        return level == 0 ? top(kind) : level - 1;
    }

    /** A seat heater or fan as the car reads it (1 off, 2 low, 3 high; the setters take it the
     *  other way round, Seats.write): 0 off, 1 low, 2 high. */
    static int seat(int raw) {
        int l = Seats.level(raw);
        return l < 0 ? UNKNOWN : l;
    }

    /** A getter answering 0 is a part this car hasn't got. Anything else keeps the button. */
    static boolean fitted(int raw) {
        return raw != 0;
    }

    /** The wheel: state 1 off, 2 on (gear 1 low, 2 med, 3 high). */
    static int wheel(int stateRaw, int gearRaw) {
        int w = Seats.wheelState(stateRaw, gearRaw);
        return w < 0 ? UNKNOWN : w;
    }

    /** Left to right on the card: the driver's pair at the driver's end, the wheel between. */
    static int[] order(boolean driverLeft, boolean wheel) {
        int[] d = {D_HEAT, D_FAN}, p = {P_HEAT, P_FAN};
        int[] first = driverLeft ? d : p, last = driverLeft ? p : d;
        int[] o = new int[wheel ? 5 : 4];
        o[0] = first[0];
        o[1] = first[1];
        int i = 2;
        if (wheel) o[i++] = WHEEL;
        o[i] = last[0];
        o[i + 1] = last[1];
        return o;
    }

    static int verdict(int asked, int back) {
        if (back < 0) return NOT_READ;
        return back == asked ? TOOK : DIDNT_TAKE;
    }

    /** Which of n equal buttons a tap at x lands on, inside the card's edge pad; -1 = none. */
    static int hit(float x, float width, int n, float pad, float gap) {
        if (n <= 0 || x < pad || x > width - pad) return -1;
        float each = (width - 2 * pad - gap * (n - 1)) / n;
        if (each <= 0) return -1;
        int i = (int) ((x - pad) / (each + gap));
        if (i >= n) i = n - 1;
        float in = x - pad - i * (each + gap);
        return in <= each ? i : -1;
    }

    /** Taps the car hasn't answered yet, per button. */
    static final class Pending {
        private final int[] asked = new int[KINDS], out = new int[KINDS];

        void sent(int kind, int level) {
            asked[kind] = level;
            out[kind]++;
        }

        /** One answer in. True when it was the last one out: read the car again. */
        boolean answered(int kind) {
            if (out[kind] == 0) return false;
            return --out[kind] == 0;
        }

        int shown(int kind, int read) {
            return out[kind] > 0 ? asked[kind] : read < 0 ? UNKNOWN : read;
        }

        /** What a tap asks for now: one step on from what's shown. */
        int next(int kind, int read) {
            return Comfort.next(kind, shown(kind, read));
        }
    }

    // ---- Words

    static String name(int kind) {
        switch (kind) {
            case D_HEAT: return Words.t("comfort_d_heat");
            case D_FAN: return Words.t("comfort_d_fan");
            case WHEEL: return Words.t("comfort_wheel");
            case P_HEAT: return Words.t("comfort_p_heat");
            case TOW: return Words.t("rack_title");
            default: return Words.t("comfort_p_fan");
        }
    }

    static String level(int kind, int level) {
        if (level < 0) return Words.t("dp_no_reading");
        if (level == 0) return Words.t("off");
        if (kind == TOW) return Words.t("rack_on_drive");
        if (kind == WHEEL) return Seats.wheelWord(level);
        return Words.t(level == 1 ? "pure_wheel_low" : "pure_wheel_high");
    }

    /** What a screen reader says for a button ("Driver's seat heat: Low"). */
    static String spoken(int kind, int level) {
        return Words.f("comfort_spoken", name(kind), level(kind, level));
    }
}
