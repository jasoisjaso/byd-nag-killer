package au.jaso.naglab;

public class PreheatTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        // BYD's own settings screen (ElectricityManageFragment.f0): 1 heating, 2 completed
        // (its "Battery preheating completed" toast), 0 and 3 off.
        Preheat p = new Preheat();
        check(p.update(0, 0) == Preheat.NONE, "off: nothing on the dash");
        check(p.update(1, 2_000) == Preheat.WARMING, "1: warming");
        check(p.update(1, 600_000) == Preheat.WARMING, "warming stays as long as the car says so");
        check(p.update(2, 602_000) == Preheat.READY, "2: ready");
        check(p.update(2, 602_000 + 119_000) == Preheat.READY, "ready still showing just under 2 minutes on");
        check(p.update(2, 602_000 + 121_000) == Preheat.NONE, "ready goes after 2 minutes, though the car still reads 2");
        check(p.update(0, 800_000) == Preheat.NONE, "back to off");

        Preheat stop = new Preheat();
        stop.update(1, 0);
        check(stop.update(3, 4_000) == Preheat.NONE, "3 (switched off) is off, as in BYD's screen: no 'ready' claimed");

        Preheat odd = new Preheat();
        check(odd.update(65535, 0) == Preheat.NONE && odd.update(-1, 1) == Preheat.NONE, "numbers BYD never uses: nothing");

        Preheat gap = new Preheat();
        gap.update(1, 0);
        check(gap.update(Integer.MIN_VALUE, 2_000) == Preheat.WARMING, "one read that got no answer doesn't blink it off");
        check(gap.update(Integer.MIN_VALUE, 2_000 + Preheat.NO_ANSWER_MS + 1) == Preheat.NONE,
                "no answer for a while: taken down rather than left up");

        Preheat again = new Preheat();
        again.update(2, 0);
        again.update(2, 200_000);
        again.update(1, 300_000);
        check(again.update(2, 900_000) == Preheat.READY, "a second warm-up gets its own 'ready'");

        check(Preheat.word(Preheat.WARMING).equals("preheat_warming") && Preheat.word(Preheat.READY).equals("preheat_ready")
                && Preheat.word(Preheat.NONE) == null, "the words for each");

        if (fails > 0) {
            System.out.println("PreheatTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("PreheatTest: all passed");
    }
}
