package au.jaso.naglab;

/**
 * When the app may ask Android for its accessibility service (NagAccess, for "Keep over phone
 * maps"). Each ask rewrites Android's list, so a service that keeps dropping is asked for less and
 * less often, then left alone until the next car start or a tap on the switch. A short connection
 * doesn't count as fixed: on an Australian Sealion 7 (28 Dec) it connected and dropped over and over, and
 * starting from scratch each time meant an ask every 10 seconds.
 *
 * Handler thread and main thread, so synchronized. No Android in here, for the tests.
 */
final class HookTries {
    static final long FIRST_MS = 10_000, MOST_MS = 10 * 60_000;
    /** Connected this long: whatever it was is over, the next drop starts from the short wait. */
    static final long STEADY_MS = 5 * 60_000;
    /** About 20 minutes of trying in all. */
    static final int MOST = 8;

    private int tries;
    private long askedAt;

    /** The wait after this many asks: 10 s, 20 s, 40 s ... 10 minutes at the most. */
    static long wait(int asked) {
        return asked <= 0 ? 0 : Math.min(FIRST_MS << Math.min(asked - 1, 10), MOST_MS);
    }

    /** A car start, or a tap on the switch. */
    synchronized void reset() {
        tries = 0;
    }

    /** The service is there, and has been for this long. */
    synchronized void connected(long forMs) {
        if (forMs >= STEADY_MS) tries = 0;
    }

    /** It isn't there: ask now? The number of this ask from 1, or 0 for not now. */
    synchronized int ask(long now) {
        if (tries >= MOST || tries > 0 && now - askedAt < wait(tries)) return 0;
        askedAt = now;
        return ++tries;
    }
}
