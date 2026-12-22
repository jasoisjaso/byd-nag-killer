package au.jaso.naglab;

/**
 * Keep Wi-Fi on, part two (#53, Marcus 21 Dec): Wi-Fi was switched back on, but the car then
 * joined no network ("Wi-Fi is enabled but not connected to any network"). Keep Wi-Fi only
 * looked at off/on, so the car report said "switched back on" and nothing about joining.
 *
 * While the car is on with Keep Wi-Fi on: if Wi-Fi is on but hasn't joined a network for
 * WAIT_MS (counted from our switch-on when there was one), ask Android once to reconnect and
 * scan; again every GAP_MS, at most MAX_TRIES a drive. Joining after a switch-on or a try is
 * noted, so the next car report shows which part works. Rules only, no Android.
 */
final class WifiJoin {
    static final long WAIT_MS = 20_000L, GAP_MS = 60_000L;
    static final int MAX_TRIES = 3;
    /** A join this long after our switch-on still counts as "after the switch-on". */
    static final long SWITCHED_FOR_MS = 5 * 60_000L;

    static final int NOTHING = 0, TRY = 1, JOINED = 2, GAVE_UP = 3;

    private long since = -1, lastTry, switchedAt = -1, lastJoinMs;
    private int tries;
    private boolean gaveUpSaid;

    /** Keep Wi-Fi just switched Wi-Fi on. */
    synchronized void switchedOn(long now) {
        switchedAt = now;
        since = now;
    }

    synchronized int look(long now, boolean enabled, boolean joined) {
        if (!enabled) {
            since = -1;
            return NOTHING;
        }
        if (joined) {
            boolean ours = tries > 0 || (switchedAt >= 0 && now - switchedAt <= SWITCHED_FOR_MS);
            int r = ours && since >= 0 ? JOINED : NOTHING;
            if (r == JOINED) lastJoinMs = now - since;
            since = -1;
            switchedAt = -1;
            tries = 0;
            gaveUpSaid = false;
            return r;
        }
        if (since < 0) since = now;
        if (now - since < WAIT_MS) return NOTHING;
        if (tries >= MAX_TRIES) {
            if (gaveUpSaid) return NOTHING;
            gaveUpSaid = true;
            return GAVE_UP;
        }
        if (tries > 0 && now - lastTry < GAP_MS) return NOTHING;
        tries++;
        lastTry = now;
        return TRY;
    }

    synchronized int tries() {
        return tries;
    }

    /** How long it was unjoined before the last JOINED. */
    synchronized long lastJoinMs() {
        return lastJoinMs;
    }

    /** How long it has been on and unjoined, 0 when it isn't. */
    synchronized long unjoinedFor(long now) {
        return since < 0 ? 0 : now - since;
    }

    /** The car went off or woke from a night: the next drive starts from nothing. */
    synchronized void reset() {
        since = -1;
        lastTry = 0;
        switchedAt = -1;
        tries = 0;
        gaveUpSaid = false;
    }
}
