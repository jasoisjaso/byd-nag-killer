package au.jaso.naglab;

/** The trip map's "no internet" and follow-the-car rules (MapRules). */
public final class MapRulesTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** pama84's photo (#103): most squares in, a few not, and the message going on and off. */
    private static void noInternet() {
        MapRules.Tiles t = new MapRules.Tiles();
        long now = 1000;
        check(!t.result("a", true, now), "a square came in: online");
        check(!t.result("b", false, now + 200), "one square failed while others load: no message");
        check(!t.result("c", true, now + 400), "the next one came in: still no message");
        check(!t.result("d", false, now + 600) && !t.result("e", false, now + 800) && !t.result("f", false, now + 900),
                "three fail straight after a good one: not yet, it was loading a second ago");
        // the same squares asked for again every 8 s, nothing loads
        boolean said = false;
        long at = now + 900;
        for (int i = 1; i <= 4 && !said; i++) {
            at = now + 900 + i * 8_000L;
            said = t.result("d", false, at);
        }
        check(said && at - (now + 400) >= MapRules.Tiles.QUIET_MS, "nothing for 20 s and three squares failing: says no internet");
        check(!t.result("d", true, at + 8_000), "a square comes in again: message goes");
        // review: the failed squares leave the view (dragged away) and everything on screen is drawn
        t = new MapRules.Tiles();
        t.result("a", true, 0);
        for (String q : new String[]{"x", "y", "z"}) t.result(q, false, 30_000);
        check(t.offline(30_000), "three failing, nothing for 30 s: said");
        check(!t.allDrawn(31_000) && !t.offline(31_000), "every square on screen is drawn: the message goes");

        // one stubborn square, the rest fine: never says no internet, however long
        t = new MapRules.Tiles();
        t.result("a", true, 0);
        boolean ever = false;
        for (long s = 8_000; s <= 600_000; s += 8_000) ever |= t.result("x", false, s);
        check(!ever, "one square that never loads isn't 'no internet'");

        // no internet from the start (car's data off): said at the first failure
        t = new MapRules.Tiles();
        check(t.result("a", false, 0), "nothing has loaded at all: said at once");
        check(t.offline(5_000), "and stays said");
        check(!new MapRules.Tiles().offline(0), "nothing asked yet: nothing said");
    }

    /** UPR4TK, 29 Dec: half the squares kept from before, BYD's block back, and the app never asked
     *  the car again. */
    private static void fetches() {
        final int kept = MapRules.Fetches.KEPT, came = MapRules.Fetches.CAME, no = MapRules.Fetches.FAILED;
        MapRules.Fetches f = new MapRules.Fetches();
        boolean ask = false;
        for (int how : new int[]{kept, no, kept, kept, no, kept}) ask |= f.result(how);
        check(!ask, "two didn't come: not yet");
        check(f.result(no), "the third that didn't come, kept ones in between: ask the car");
        check(!f.result(kept), "a kept one asks nothing by itself");
        check(f.result(no), "still nothing coming in: keeps asking (MobileLift spaces it)");
        check(!f.result(came) && !f.result(no) && !f.result(no), "one came over the network: counted from nothing");
        f = new MapRules.Fetches();
        ask = false;
        for (int i = 0; i < 1000; i++) ask |= f.result(kept);
        check(!ask, "a map all from before never asks");
    }

    /** The drive's map follows the car; a finger stops that for a while, then it follows again. */
    private static void follow() {
        MapRules.Follow f = new MapRules.Follow();
        check(!f.following(0), "a finished trip's map doesn't follow");
        f.touched(0);
        check(!f.following(1), "touching a finished trip's map doesn't make it follow");
        f.set(true);
        check(f.following(0) && f.backIn(0) == 0, "the drive's map follows the car");
        f.touched(1_000);
        check(!f.following(1_001) && f.backIn(1_001) == MapRules.Follow.BACK_MS - 1, "a finger on it: it stops following");
        f.touched(6_000);
        check(!f.following(6_000 + MapRules.Follow.BACK_MS - 1), "each touch starts the wait again");
        // move the clock on until the pause must be over, and past it: it stays following
        long t = 6_000;
        while (!f.following(t) && t < 60_000) t += 500;
        check(t == 6_000 + MapRules.Follow.BACK_MS, "follows again 10 s after the last touch, not later");
        check(f.following(t + 3_600_000L) && f.backIn(t + 3_600_000L) == 0, "and keeps following with no more touches");
        f.set(false);
        check(!f.following(t) && f.backIn(t) == 0, "the drive is over: no following, nothing to wait for");
    }

    public static void main(String[] a) {
        noInternet();
        fetches();
        follow();
        System.out.println("MapRulesTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
