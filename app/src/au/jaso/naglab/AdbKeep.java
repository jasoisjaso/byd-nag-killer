package au.jaso.naglab;

/**
 * Keep debugging on: when the car switches USB/Wi-Fi debugging off (after a BYD update, on some
 * cars after every restart), the app switches it straight back on by writing Settings.Global
 * adb_enabled = 1. That needs WRITE_SECURE_SETTINGS, which only the shell can give, once, while
 * debugging still works (installers, the in-car helper start and the in-app update all grant it).
 * Without it the app can only say "switch debugging back on by hand".
 *
 * Debugging is what the in-app update, Open at start, Keep Wi-Fi on and the background helper run
 * through, so losing it quietly breaks those. Pure Java: test/run.sh checks the rules on the Mac.
 *
 * Rules: on by default (About switch). Read the flag first, never write when it already reads 1.
 * Writes are at least MIN_GAP_MS apart; a car that switches it off again and again (more than
 * MAX_IN_WINDOW writes in WINDOW_MS) gets one try per BACKOFF_MS instead of a fight.
 */
final class AdbKeep {
    static final String KEY = "adb_keep_on";
    static final String KEY_LAST = "adb_keep_last";   // last thing it did, for the car report

    static final long MIN_GAP_MS = 5_000;
    static final long WINDOW_MS = 10 * 60_000L;
    static final int MAX_IN_WINDOW = 5;
    static final long BACKOFF_MS = 10 * 60_000L;

    /** decide() answers: */
    static final long NONE = 0;          // switched off, or debugging already on
    static final long WRITE = -1;        // write adb_enabled = 1 now
    static final long NO_PERMISSION = -2; // off, and the app may not switch it on (needs a grant)
    static final long UNREADABLE = -3;   // the setting couldn't be read: leave it alone
    // > 0: wait that many ms, then look again

    private final long[] writes = new long[MAX_IN_WINDOW];
    private int count;   // writes recorded (ring of the last MAX_IN_WINDOW)

    long decide(boolean on, Integer flag, boolean permitted, long now) {
        if (!on) return NONE;
        if (flag == null) return UNREADABLE;
        if (flag == 1) return NONE;
        if (!permitted) return NO_PERMISSION;
        if (count == 0) return WRITE;
        long last = writes[(count - 1) % MAX_IN_WINDOW];
        if (now - last < MIN_GAP_MS) return MIN_GAP_MS - (now - last);
        if (count >= MAX_IN_WINDOW) {
            long oldest = writes[count % MAX_IN_WINDOW];   // the write MAX_IN_WINDOW ago
            if (now - oldest < WINDOW_MS && now - last < BACKOFF_MS) return BACKOFF_MS - (now - last);
        }
        return WRITE;
    }

    void wrote(long now) {
        writes[count % MAX_IN_WINDOW] = now;
        count++;
    }

    /** Backing off because the car keeps switching it off. */
    boolean fighting(long now) {
        if (count < MAX_IN_WINDOW) return false;
        return now - writes[count % MAX_IN_WINDOW] < WINDOW_MS;
    }

    /** The grant line the shell sends (installers, HelperScript.grants, the in-app update). */
    static String grant(String pkg) {
        return "pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS";
    }
}
