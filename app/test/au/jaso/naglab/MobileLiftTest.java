package au.jaso.naglab;

/** When the app asks the car for its mobile data (MobileLift). */
public final class MobileLiftTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    /** Asks while an open map loads nothing, looked at every 8 s (RouteMap's retry). */
    private static int asks(MobileLift m, long from, long ms, String answer) {
        int n = 0;
        for (long t = from; t < from + ms; t += 8_000) {
            if (m.offline(t)) {
                n++;
                m.answered(answer);
            }
        }
        return n;
    }

    public static void main(String[] a) {
        long t = 5_000, min = 60_000;
        MobileLift m = new MobileLift();
        check(m.open(t), "a map opens: asked");
        check(!m.open(t + 100), "not twice while the first is on its way");
        m.answered("lifted");
        // UPR4TK, 29 Dec: lifted at 20:00:20, there again by 20:02:07. Ten minutes was too long
        check(!m.open(t + min - 1) && m.open(t + min), "opened again: every minute at most");

        // debugging off at the first look, on a minute later
        for (String none : new String[]{"debugging off", null}) {
            m = new MobileLift();
            m.open(t);
            m.answered(none);
            check(m.open(t + min), "never reached the car (" + none + "): the next map asks");
        }

        // V9MUHN: lifted at 17:00:32, the block back later with the map still open
        m = new MobileLift();
        m.open(t);
        m.answered("lifted");
        m.loaded();
        check(m.offline(t + 4 * min), "nothing loads any more 4 minutes on: asked again, map still open");
        m.answered("lifted");
        check(!m.offline(t + 4 * min + 30_000), "  not again within the minute");
        m.loaded();
        check(m.offline(t + 6 * min), "  streets came and went again: a minute's wait, not two");

        // no signal for hours: it slows down and stays slow
        m = new MobileLift();
        m.open(0);
        m.answered("policy 4");
        int first = asks(m, 8_000, 60 * min, "policy 4"), later = asks(m, 61 * min, 60 * min, "policy 4");
        check(first <= 9, "an hour without signal: " + first + " asks");
        check(later <= 6, "each hour after that: " + later);

        System.out.println("MobileLiftTest: " + (failed == 0 ? "all passed" : failed + " FAILED"));
        if (failed > 0) System.exit(1);
    }
}
