package au.jaso.naglab;

/**
 * When to ask the car to let the app onto its own mobile data (#103, HelperScript.dataBlock).
 * It used to be once per ten minutes whatever came of it; the block has been seen back within two
 * (UPR4TK, 29 Dec), so an opened map asks again after one. On an Austrian Sealion 7 (V9MUHN, 28 Dec) the
 * block was back 15 minutes after it was lifted, with the app running all along, so an open map
 * stayed without streets; and an ask that never reached the car (debugging off) counted too.
 *
 * Any thread, so synchronized. No Android in here, for the tests.
 */
final class MobileLift {
    static final long GAP_MS = 10 * 60_000L, AGAIN_MS = 60_000L;   // GAP_MS: the longest wait while nothing loads

    private boolean asked, busy;
    private long askedAt;
    private int again;

    /** A map is opened: ask now? */
    synchronized boolean open(long now) {
        if (busy || asked && now - askedAt < AGAIN_MS) return false;
        go(now);
        return true;
    }

    /** An open map has nothing coming in: ask once more? A minute after the last ask, then two,
     *  four, eight, and every ten from there while nothing loads. */
    synchronized boolean offline(long now) {
        if (busy || askedAt != 0 && now - askedAt < Math.min(AGAIN_MS << Math.min(again, 4), GAP_MS)) return false;
        again++;
        go(now);
        return true;
    }

    /** Streets came in. */
    synchronized void loaded() {
        again = 0;
    }

    /** An ask that goes ahead whatever the wait (the switch, an update check, a backup). */
    synchronized void go(long now) {
        askedAt = now;
        busy = true;
    }

    /** The car's word: lifted, failed, "policy N" or none. null or "debugging off" = it was
     *  never asked, so the next map that opens may. */
    synchronized void answered(String r) {
        busy = false;
        asked = r != null && !r.equals("debugging off");
    }
}
