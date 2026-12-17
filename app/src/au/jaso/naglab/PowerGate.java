package au.jaso.naglab;

/**
 * When the app may believe the car has really gone off.
 *
 * Going "off" re-arms everything done once per start (seats, sunshade, Hot day start, Open at
 * start, drive feel). If one odd power read mid-drive (blank, 0 or anything not "on" right after
 * the screen wakes or restarts) counted as off, the next good read would look like a fresh start
 * and those things would run again while driving. Other BYD apps have had ghost starts and ghost
 * trips from exactly that. So an unreadable reply is UNKNOWN, never off; and an off reply only
 * counts once it has held for OFF_MS with no "on" in between and the car not moving.
 *
 * Pure (no Android), so it can be unit-tested. Not thread-safe: one caller (the service's poll).
 */
final class PowerGate {
    static final long OFF_MS = 8_000L;
    /** Faster than this and the car is plainly not off, whatever power says. */
    static final float MOVING_KMH = 2f;

    private long offSince = -1;

    /**
     * One power read. power = AdasClient.powerRaw() (Integer.MIN_VALUE = couldn't read),
     * speed in km/h (NaN = couldn't read), now = elapsed ms. True once the car is confirmed off;
     * stays true on every later off read until an "on" read comes.
     */
    boolean off(int power, int onRaw, float speed, long now) {
        if (power == Integer.MIN_VALUE) return false;          // unknown: neither on nor off
        if (power == onRaw || (!Float.isNaN(speed) && speed > MOVING_KMH)) {
            offSince = -1;
            return false;
        }
        if (offSince < 0) offSince = now;
        return now - offSince >= OFF_MS;
    }

    /** An off that has started but isn't confirmed yet (for the log). */
    boolean waiting() {
        return offSince >= 0;
    }

    void reset() {
        offSince = -1;
    }
}
