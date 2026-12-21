package au.jaso.naglab;

/**
 * Tells when the head unit slept with this app still running (#53, 21 Dec).
 *
 * Switching the car off doesn't always close the app or restart the head unit: it can suspend
 * instead and wake the same process the next morning (measured on a DiLink 3 unit with 72 days
 * uptime across many drives by the Door Sound app; on EU Sealion 7s by Mitch's own Nag Killer
 * build, whose wake tracker this follows; thanks @MBj1703). Then the app never sees the car
 * read off for 8 s, and what it remembers from the last drive is still there at the next start.
 *
 * elapsedRealtime counts the time asleep, uptimeMillis doesn't, so their difference grows by
 * exactly the time slept. A jump of SLEPT_MS or more between two looks = it slept. No Android.
 */
final class SleepGap {

    /** Shorter gaps are a busy moment, not a sleep (Mitch used 20 s too). */
    static final long SLEPT_MS = 20_000L;

    private long offset;
    private int count;
    private long longest, last, wokeAt = -1;

    SleepGap(long elapsed, long uptime) {
        offset = elapsed - uptime;
    }

    /** Call often (every poll). How long it slept since the last call, or 0. */
    synchronized long look(long elapsed, long uptime) {
        long now = elapsed - uptime;
        long gap = now - offset;
        offset = now;
        if (gap < SLEPT_MS) return 0;
        count++;
        last = gap;
        if (gap > longest) longest = gap;
        wokeAt = elapsed;
        return gap;
    }

    /** For the car report. */
    synchronized String line(long elapsed) {
        if (count == 0) return "none seen since the app started";
        return count + "x, longest " + span(longest) + ", last " + span(last) + ", woke " + span(elapsed - wokeAt) + " ago";
    }

    static String span(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 120) return s + " s";
        long m = s / 60;
        if (m < 120) return m + " min";
        return (m / 60) + " h " + (m % 60) + " min";
    }
}
