package au.jaso.naglab;

/**
 * The electric sunshade opened at car start (issue #12): never, always, or only when it's cool.
 * Plain Java, no Android, so host-side unit tests cover every decision.
 */
final class Sunshade {
    private Sunshade() {
    }

    /** Saved start-up modes. */
    static final int OFF = 0, OPEN = 1, COOL = 2;
    /** "Always", not "Auto": Auto in this app means "decided by the outside temperature" (seats). */
    static final String[] WORDS = {"Off", "Always", "When cool"};

    /** Default and bounds (°C) for "When cool" (open at start if outside temp < below). */
    static final int DEFAULT_BELOW = 20;
    static final int MIN_TEMP = 5, MAX_TEMP = 35;

    /** Default and bounds (%) for how far to open the sunshade. */
    static final int DEFAULT_PERCENT = 100;
    static final int MIN_PERCENT = 10, MAX_PERCENT = 100, STEP_PERCENT = 5;

    /** Decision results for shouldOpen(). */
    static final int WAIT = -1, NO = 0, YES = 1;

    static boolean valid(int mode) {
        return mode >= OFF && mode <= COOL;
    }

    static boolean isCool(int mode) {
        return mode == COOL;
    }

    static int clampTemp(int temp) {
        return Math.max(MIN_TEMP, Math.min(MAX_TEMP, temp));
    }

    static int clampPercent(int pct) {
        return Math.max(MIN_PERCENT, Math.min(MAX_PERCENT, pct));
    }

    /** Answers from openStep(). */
    static final int SEND = 1, ALREADY = 0, CANT_TELL = -1;
    /** Answers from onDriverSwitch(): SWITCH_NONE = leave alone, SWITCH_CLOSE = close to 0%, 10..100 = move to target %. */
    static final int SWITCH_NONE = -2, SWITCH_CLOSE = 0;
    /** Tri-state hardware detection (issue #22, e.g. Shark 6 without electric sunshade). */
    static final int FIT_UNKNOWN = -1, FIT_NO = 0, FIT_YES = 1;

    /** Whether this car has an electric sunshade, from getWindowStateSunShade + getWindowOpenPercentPanel.
     *  A percent of 0 proves nothing: getters for parts a car doesn't have answer 0 (rear seat heat,
     *  steering wheel heat on the owner's car). The owner's AU Sealion 7 (blind fitted) reads state 1
     *  with the blind shut (0%) and open (100%). So: fitted when the state says so or the blind is
     *  seen part/fully open; not fitted only when the state is 0 and the percent is 0 or invalid. */
    static int fitted(int stateRaw, int pctRaw) {
        if (stateRaw > 0 && stateRaw != 255) return FIT_YES;
        if (pctRaw > 0 && pctRaw <= 100) return FIT_YES;
        if (stateRaw == 0 && (pctRaw <= 0 || pctRaw == 255)) return FIT_NO;
        return FIT_UNKNOWN;
    }

    /** The app only ever opens the blind. Fully open is one command that can't close it. Part
     *  open sets a position, which would pull back a blind that's already further open, so it
     *  is only sent when the car says where the blind is (0-100, -1 no reading) and that's
     *  short of the target. */
    static int openStep(int targetPct, int nowPct) {
        int target = clampPercent(targetPct);
        if (nowPct >= target - 3) return ALREADY;
        if (target < MAX_PERCENT && nowPct < 0) return CANT_TELL;
        return SEND;
    }

    /** Whether to open the sunshade at this car start: YES, NO, or WAIT (outside temp not ready yet). */
    static int shouldOpen(int mode, float outsideTemp, int below) {
        if (!valid(mode) || mode == OFF) return NO;
        if (mode == OPEN) return YES;
        if (Float.isNaN(outsideTemp)) return WAIT;
        return outsideTemp < clampTemp(below) ? YES : NO;
    }

    /**
     * What to do with the sunshade when switching driver profiles in Park (issue #98).
     * Mirrors driver-switch seat behaviour: if the previous driver's profile had sunshade opening
     * enabled and the new driver does not want it open (Off, or When cool on a warm day), close it
     * rather than leaving the previous driver's open shade behind.
     *
     * @return {@link #SWITCH_NONE} to leave alone, {@link #SWITCH_CLOSE} (0) to close, or 10..100 target percent.
     */
    static int onDriverSwitch(int newMode, int newPct, int newBelow,
                              int prevMode, float outsideTemp, int nowPct) {
        int want = shouldOpen(newMode, outsideTemp, newBelow);
        if (want == YES) {
            int target = clampPercent(newPct);
            if (nowPct >= 0 && Math.abs(nowPct - target) <= 3) return SWITCH_NONE;
            if (target < MAX_PERCENT && nowPct < 0) return SWITCH_NONE;
            return target;
        }
        if (want == NO && valid(prevMode) && prevMode != OFF) {
            if (nowPct == 0) return SWITCH_NONE;
            return SWITCH_CLOSE;
        }
        return SWITCH_NONE;
    }

    /** Value shown on the Start-up screen's "Sunshade" row. */
    static String summary(int mode, int below) {
        return summary(mode, below, DEFAULT_PERCENT);
    }

    static String summary(int mode, int below, int pct) {
        int p = clampPercent(pct);
        if (mode == OPEN) return p >= 100 ? Words.t("pure_sunshade_opens_every_start") : Words.f("pure_sunshade_opens_to_every_start", p);
        if (mode == COOL) return p >= 100 ? Words.f("pure_sunshade_opens_below", clampTemp(below)) : Words.f("pure_sunshade_opens_to_below", p, clampTemp(below));
        return Words.t("off");
    }

    /** WORDS[mode] in the app's language (WORDS itself is English, built when the class loads). */
    static String word(int mode) {
        switch (mode) {
            case OPEN: return Words.t("pure_sunshade_always");
            case COOL: return Words.t("pure_sunshade_when_cool");
            default: return Words.t("off");
        }
    }

    /** Live explanation shown inside the Sunshade dialog. */
    static String nowLine(int mode, float outsideTemp, int below) {
        return nowLine(mode, outsideTemp, below, DEFAULT_PERCENT);
    }

    static String nowLine(int mode, float outsideTemp, int below, int pct) {
        if (mode == OFF) return Words.t("pure_sunshade_now_off");
        int p = clampPercent(pct);
        boolean full = p >= 100;
        if (mode == OPEN) return full ? Words.t("pure_sunshade_now_open") : Words.f("pure_sunshade_now_open_to", p);
        if (Float.isNaN(outsideTemp)) return Words.t("pure_no_outside_temp");
        int t = Math.round(outsideTemp);
        int b = clampTemp(below);
        if (outsideTemp < b) {
            return full ? Words.f("pure_sunshade_now_cool", t, b) : Words.f("pure_sunshade_now_cool_to", t, b, p);
        }
        return Words.f("pure_sunshade_now_warm", t, b);
    }
}
