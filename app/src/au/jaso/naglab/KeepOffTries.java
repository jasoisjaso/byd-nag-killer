package au.jaso.naglab;

import java.util.HashMap;
import java.util.Map;

/**
 * How often keep-off may switch one nag off again when the car doesn't take the write.
 * No Android in here: tested on the Mac by KeepOffTriesTest.
 *
 * Every poll re-reads the car and switches a kept-off nag off again if it reads on. That is
 * what keeps the nags off after BYD turns them back on at each start, and stays as it is. But a
 * car that never takes the write (other firmware, a module that isn't awake yet) would get a
 * write every poll for the whole drive. So: after TRIES writes in a row that the car still
 * reads as on, that nag is left alone for PAUSE_MS, then tried again. A write that takes (the
 * car reads off) clears the count, so a nag BYD switches back on now and then is switched off
 * every time, as before. It only ever backs off. It never gives up for good, so a slow start
 * still ends with the nag off.
 */
final class KeepOffTries {
    /** 12 polls = 2 minutes of trying every 10 s after a start, longer than the car takes to wake. */
    static final int TRIES = 12;
    /** Then one more try a minute: the same pace as the normal poll after the first 3 minutes. */
    static final long PAUSE_MS = 60_000L;

    private final Map<String, Integer> tries = new HashMap<>();
    private final Map<String, Long> pausedUntil = new HashMap<>();

    /** May this nag be written now? */
    boolean mayWrite(String nag, long now) {
        Long until = pausedUntil.get(nag);
        if (until == null) return true;
        if (now < until) return false;
        pausedUntil.remove(nag);
        return true;
    }

    /** A write was sent. Returns true if that write starts a pause (log it once). */
    boolean wrote(String nag, long now) {
        int n = tries.containsKey(nag) ? tries.get(nag) + 1 : 1;
        if (n >= TRIES) {
            tries.remove(nag);
            pausedUntil.put(nag, now + PAUSE_MS);
            return true;
        }
        tries.put(nag, n);
        return false;
    }

    /** The car reads this nag as off: the last write took. */
    void readOff(String nag) {
        tries.remove(nag);
    }

    boolean paused(String nag, long now) {
        Long until = pausedUntil.get(nag);
        return until != null && now < until;
    }

    /** The car is off: the next start begins fresh. */
    void reset() {
        tries.clear();
        pausedUntil.clear();
    }
}
