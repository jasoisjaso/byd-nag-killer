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
 * Rules: on by default (the switch is in the Check for update boxes). Read the flag first: only
 * a plain 0 is off. It is never written when it reads 1, and a value that is neither is left
 * alone. Writes are at least MIN_GAP_MS apart; a car that switches it off again and again
 * (MAX_IN_WINDOW writes inside WINDOW_MS) gets one try per BACKOFF_MS instead of a fight, until
 * a write has held for WINDOW_MS.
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
    /** The car switched it off again after each of the last MAX_IN_WINDOW writes, all inside
     *  WINDOW_MS: one try per BACKOFF_MS from here, until a write has held for WINDOW_MS. */
    private boolean backingOff;

    /** flag = the setting as read just now, null when it couldn't be read. */
    long decide(boolean on, Integer flag, boolean permitted, long now) {
        if (!on) return NONE;
        if (flag == null) return UNREADABLE;
        if (flag == 1) {
            // still on a whole window after the last write: the car has stopped fighting
            if (backingOff && now - last() >= WINDOW_MS) {
                backingOff = false;
                count = 0;
            }
            return NONE;
        }
        if (flag != 0) return UNREADABLE;   // only a plain 0 is off
        if (!permitted) return NO_PERMISSION;
        if (count == 0) return WRITE;
        long since = now - last();
        if (since < MIN_GAP_MS) return MIN_GAP_MS - since;
        if (backingOff && since < BACKOFF_MS) return BACKOFF_MS - since;
        return WRITE;
    }

    void wrote(long now) {
        writes[count % MAX_IN_WINDOW] = now;
        count++;
        // this write and the MAX_IN_WINDOW - 1 before it, all inside the window
        if (count >= MAX_IN_WINDOW && now - writes[count % MAX_IN_WINDOW] < WINDOW_MS) backingOff = true;
    }

    /** The last write. Only asked for when there has been one. */
    private long last() {
        return writes[(count - 1) % MAX_IN_WINDOW];
    }

    /** Backing off because the car keeps switching it off. */
    boolean fighting(long now) {
        return backingOff;
    }

    /** The event line for a write, by what the setting read straight after it. */
    static String wroteEvent(Integer back) {
        if (back != null && back == 1) return "debugging switched back on";
        return "debugging: tried to switch it back on, " + (back == null ? "can't read it now" : "still reads " + reads(back));
    }

    /** The car report's word for the setting: on, off, or ? for anything else. */
    static String reads(Integer flag) {
        return flag == null ? "?" : flag == 1 ? "on" : flag == 0 ? "off" : "? (" + flag + ")";
    }

    /** The grant line the shell sends (installers, HelperScript.grants, the in-app update). */
    static String grant(String pkg) {
        return "pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS";
    }
}
