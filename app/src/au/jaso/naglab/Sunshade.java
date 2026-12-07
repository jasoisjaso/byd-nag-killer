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

    /** Value shown on the Start-up screen's "Sunshade" row. */
    static String summary(int mode, int below) {
        return summary(mode, below, DEFAULT_PERCENT);
    }

    static String summary(int mode, int below, int pct) {
        int p = clampPercent(pct);
        if (mode == OPEN) return p >= 100 ? "Opens at every start" : "Opens to " + p + "% at every start";
        if (mode == COOL) return p >= 100 ? "Opens below " + clampTemp(below) + "°C" : "Opens to " + p + "% below " + clampTemp(below) + "°C";
        return "Off";
    }

    /** Live explanation shown inside the Sunshade dialog. */
    static String nowLine(int mode, float outsideTemp, int below) {
        return nowLine(mode, outsideTemp, below, DEFAULT_PERCENT);
    }

    static String nowLine(int mode, float outsideTemp, int below, int pct) {
        if (mode == OFF) return "Left alone at start.";
        int p = clampPercent(pct);
        String to = p >= 100 ? "" : " to " + p + "%";
        if (mode == OPEN) return "Opens" + to + " at every car start.";
        if (Float.isNaN(outsideTemp)) return "The car hasn't given an outside temperature yet.";
        int t = Math.round(outsideTemp);
        int b = clampTemp(below);
        if (outsideTemp < b) {
            return "It's " + t + "°C outside (under " + b + "°C), so the sunshade opens" + to + " at start.";
        }
        return "It's " + t + "°C outside (" + b + "°C or warmer), so the sunshade stays closed.";
    }
}
