package au.jaso.naglab;

/**
 * When the app may ask Android for its accessibility service (NagAccess, for "Keep over phone
 * maps"). Each ask rewrites Android's list, so a service that keeps dropping is asked for less and
 * less often, then left alone until the next car start or a tap on the switch. A short connection
 * doesn't count as fixed: on an Australian Sealion 7 (28 Dec) it connected and dropped over and over, and
 * starting from scratch each time meant an ask every 10 seconds.
 *
 * Only while the car is on. All three spells in that report (HVP5CZ) came after the car had been
 * switched off, and with the car off NagService.carOff arms the next start again at every look
 * (every 2 to 60 s), so the count here never got anywhere. The dash is dark then anyway.
 *
 * Handler thread and main thread, so synchronized. No Android in here, for the tests.
 */
final class HookTries {
    static final long FIRST_MS = 10_000, MOST_MS = 10 * 60_000;
    /** Connected this long: whatever it was is over, the next drop starts from the short wait. */
    static final long STEADY_MS = 5 * 60_000;
    /** About 20 minutes of trying in all. */
    static final int MOST = 8;
    /** In the list but not connected: it's taken out, and put back this much later. Android looks
     *  at the list a moment after it changes, so out and in at once is no change to it. */
    static final long GAP_MS = 2_000;

    /** What to do with Android's list now (step). */
    static final int NOTHING = 0, PUT_IN = 1, TAKE_OUT = 2;

    private int tries;
    private long askedAt;
    private boolean out;

    /** The wait after this many asks: 10 s, 20 s, 40 s ... 10 minutes at the most. */
    static long wait(int asked) {
        return asked <= 0 ? 0 : Math.min(FIRST_MS << Math.min(asked - 1, 10), MOST_MS);
    }

    /** A car start, or a tap on the switch. */
    synchronized void reset() {
        tries = 0;
        out = false;
    }

    /** The service is there, and has been for this long. */
    synchronized void connected(long forMs) {
        out = false;
        if (forMs >= STEADY_MS) tries = 0;
    }

    /** The service isn't there. carOn = the car reads on; listed = it stands in Android's list.
     *  The first ask only puts it in (Android may still be connecting it by itself); from the
     *  second on, one that stands there unconnected comes out first. */
    synchronized int step(long now, boolean carOn, boolean listed) {
        if (!carOn) return NOTHING;
        if (out) {
            if (now - askedAt < GAP_MS) return NOTHING;
            out = false;
            return PUT_IN;
        }
        if (tries >= MOST || tries > 0 && now - askedAt < wait(tries)) return NOTHING;
        askedAt = now;
        tries++;
        if (tries == 1 || !listed) return PUT_IN;
        out = true;
        return TAKE_OUT;
    }

    /** Which ask this is, from 1. */
    synchronized int tries() {
        return tries;
    }
}
