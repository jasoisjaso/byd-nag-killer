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

    /** Whether to open the sunshade at this car start: YES, NO, or WAIT (outside temp not ready yet). */
    static int shouldOpen(int mode, float outsideTemp, int below) {
        if (!valid(mode) || mode == OFF) return NO;
        if (mode == OPEN) return YES;
        if (Float.isNaN(outsideTemp)) return WAIT;
        return outsideTemp < clampTemp(below) ? YES : NO;
    }

    /** Value shown on the Start-up screen's "Sunshade" row. */
    static String summary(int mode, int below) {
        if (mode == OPEN) return "Opens at every start";
        if (mode == COOL) return "Opens below " + clampTemp(below) + "°C";
        return "Off";
    }

    /** Live explanation shown inside the Sunshade dialog. */
    static String nowLine(int mode, float outsideTemp, int below) {
        if (mode == OFF) return "Left alone at start.";
        if (mode == OPEN) return "Opens at every car start.";
        if (Float.isNaN(outsideTemp)) return "The car hasn't given an outside temperature yet.";
        int t = Math.round(outsideTemp);
        int b = clampTemp(below);
        if (outsideTemp < b) {
            return "It's " + t + "°C outside (under " + b + "°C), so the sunshade opens at start.";
        }
        return "It's " + t + "°C outside (" + b + "°C or warmer), so the sunshade stays closed.";
    }
}
