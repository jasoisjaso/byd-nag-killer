package au.jaso.naglab;

public class GlideTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        Glide g = new Glide();
        g.target(50, 0);
        check(g.value(0) == 50 && !g.moving(0), "the first reading: straight there");

        // the car moves its power number about once a second (QEDYPW: one every 1098 ms)
        g.target(100, 1_000);
        float early = g.value(1_100), mid = g.value(1_450), late = g.value(1_850);
        check(early > 50 && early < 100, "moves at once: " + early);
        check(mid > early && late > mid && late <= 100, "keeps moving towards it: " + early + " " + mid + " " + late);
        check(mid - 50 > 25, "more than half way by the middle (quick start, soft finish): " + mid);
        check(g.value(1_000 + Glide.MAX_MS + 1) == 100 && !g.moving(1_000 + Glide.MAX_MS + 1), "and lands on it");

        // the same reading again: nothing restarts
        g.target(100, 2_000);
        check(g.value(2_000) == 100 && !g.moving(2_000), "the same reading: stays");

        // a new reading half way through a glide starts from where the needle is, no jump
        g.target(0, 3_000);
        float at = g.value(3_300);
        g.target(80, 3_300);
        check(Math.abs(g.value(3_300) - at) < 0.01f, "a new reading mid-glide: no jump (" + at + ")");

        // the glide time follows how often the car really updates
        Glide fast = new Glide();
        fast.target(0, 0);
        for (int i = 1; i <= 20; i++) fast.target(i % 2 == 0 ? 0 : 100, i * 250L);
        check(fast.durationMs() < 400, "car updating 4x a second: short glides, " + fast.durationMs() + " ms");
        Glide slow = new Glide();
        slow.target(0, 0);
        for (int i = 1; i <= 20; i++) slow.target(i % 2 == 0 ? 0 : 100, i * 1_100L);
        check(slow.durationMs() > 800 && slow.durationMs() <= Glide.MAX_MS, "once a second: about a second, " + slow.durationMs() + " ms");

        // a long pause (stopped at lights) doesn't make the next glide slow
        Glide pause = new Glide();
        pause.target(0, 0);
        pause.target(10, 1_000);
        long before = pause.durationMs();
        pause.target(60, 60_000);
        check(pause.durationMs() == before, "a long gap isn't counted as the car's pace");

        // NaN (no answer) never gets in
        Glide n = new Glide();
        n.target(20, 0);
        n.target(Float.NaN, 100);
        check(n.value(200) == 20, "no answer: stays where it was");

        if (fails > 0) {
            System.out.println("GlideTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("GlideTest: all passed");
    }
}
