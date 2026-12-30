package au.jaso.naglab;

import java.util.HashSet;
import java.util.Set;

/**
 * The trip map's two rules with no Android in them (MapRulesTest): when it says there's no
 * internet, and when a map that follows the car follows it.
 */
final class MapRules {
    private MapRules() {
    }

    /**
     * "No internet" (#103, pama84). It used to come up for any one square that didn't load and go
     * away with the next one that did, so on a slow mobile connection it went on and off while
     * the map was loading fine. Now it comes when nothing has loaded at all since the map opened,
     * or when nothing has loaded for QUIET_MS while at least SPREAD different squares failed: the
     * connection is gone, not one slow square. A square that failed is asked for again (RouteMap,
     * every 8 s) whatever this says.
     */
    static final class Tiles {
        static final long QUIET_MS = 20_000;
        static final int SPREAD = 3;
        private long lastGood = -1;
        private final Set<String> failed = new HashSet<>();

        /** A square came back: got = a picture (fetched or kept from before). Returns whether the
         *  map should say there's no internet now. now = a monotonic clock, ms. */
        boolean result(String square, boolean got, long now) {
            if (got) {
                lastGood = now;
                failed.clear();
                return false;
            }
            failed.add(square);
            return offline(now);
        }

        /** Every square in view is drawn (the failed ones may have left the view): nothing is
         *  missing, so there's nothing to say. Returns the new answer (false). */
        boolean allDrawn(long now) {
            lastGood = now;
            failed.clear();
            return false;
        }

        boolean offline(long now) {
            if (lastGood < 0) return !failed.isEmpty();
            return failed.size() >= SPREAD && now - lastGood >= QUIET_MS;
        }
    }

    /**
     * Is the map cut off from the internet? For asking the car again (MobileLift), not for what the
     * screen says. Goes only by squares that were asked for over the network: one kept from an
     * earlier look says nothing. Counting those as loaded is why exp6 never asked again on
     * pama84's half-kept map (UPR4TK, 29 Dec: the block back three times in 12 minutes).
     */
    static final class Fetches {
        static final int KEPT = 0, CAME = 1, FAILED = 2;
        /** This many that failed with none coming in between: cut off. */
        private static final int ENOUGH = 3;
        private int failed;

        /** Returns whether the car should be asked now. */
        boolean result(int how) {
            if (how == CAME) failed = 0;
            if (how != FAILED) return false;
            if (failed < ENOUGH) failed++;
            return failed == ENOUGH;
        }
    }

    /**
     * A map that follows the car (the drive in progress, the Live page). A finger on it stops the
     * following, so it can be pinched and moved like a finished trip's (#103: zoom did nothing on
     * the drive's map); BACK_MS after the last touch it follows the car again, at the zoom the
     * finger left. Looking at a map while driving isn't held back.
     */
    static final class Follow {
        static final long BACK_MS = 10_000;
        private boolean wanted;
        private long touched = -1;

        void set(boolean on) {
            wanted = on;
            touched = -1;
        }

        boolean wanted() {
            return wanted;
        }

        void touched(long now) {
            if (wanted) touched = now;
        }

        /** Keep the car in the middle now? */
        boolean following(long now) {
            return wanted && (touched < 0 || now - touched >= BACK_MS);
        }

        /** How long until it follows again, 0 = it does (or never will). */
        long backIn(long now) {
            if (!wanted || touched < 0) return 0;
            return Math.max(0, touched + BACK_MS - now);
        }
    }
}
