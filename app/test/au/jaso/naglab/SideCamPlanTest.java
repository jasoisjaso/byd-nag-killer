package au.jaso.naglab;

/** Side camera on the dash (#101): when the cameras run and what shows. */
public class SideCamPlanTest {
    private static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        final int L = SideCamPlan.LEFT, R = SideCamPlan.RIGHT, N = SideCamPlan.NONE, NO = Integer.MIN_VALUE;
        SideCamPlan p = new SideCamPlan();
        check(!p.cameras(1, 0) && !p.cameras(4, 100) && !p.cameras(4, 900), "P, then just into D: not yet");
        check(p.cameras(4, 1_100), "a second in D: cameras on");
        check(p.cameras(NO, 1_200) && p.cameras(-1, 1_600), "a reading that comes back empty doesn't drop them");
        check(!p.cameras(NO, 1_800), "no gear for over half a second: let go");
        check(!p.cameras(4, 1_900) && p.cameras(4, 2_900), "D again: a second again");
        check(!p.cameras(2, 3_000), "R: let go at once, BYD's reverse view needs them");
        check(!p.cameras(3, 3_100) && !p.cameras(1, 3_200), "N and P: off");
        check(!new SideCamPlan().cameras(NO, 5_000), "gear never read: off");

        p = new SideCamPlan();
        check(p.show(1, true, 10_000) == N, "no indicator: nothing");
        check(p.show(4, true, 10_100) == L, "left");
        check(p.show(1, true, 11_500) == L, "just off: stays up for a look");
        check(p.show(1, true, 11_700) == N, "1.5 s later: gone");
        check(p.show(2, true, 12_000) == R && p.show(4, true, 12_100) == L, "right, then left: changes at once");
        check(p.show(NO, true, 12_200) == L && p.show(NO, true, 13_700) == N, "no reading: runs out like an indicator that stopped");
        check(p.show(2, true, 14_000) == R && p.show(6, true, 14_100) == N, "hazards or anything unknown: gone at once");
        check(p.show(2, true, 15_000) == R && p.show(2, false, 15_100) == N, "cameras off (out of D): nothing, still indicating");
        check(new SideCamPlan().show(1, true, 100) == N, "just started, clock near zero: nothing shows by itself");

        check(SideCamPlan.input(L, false) == 3 && SideCamPlan.input(R, false) == 1 && SideCamPlan.input(N, false) == -1, "which camera");
        check(SideCamPlan.input(L, true) == 1 && SideCamPlan.input(R, true) == 3 && SideCamPlan.input(N, true) == -1, "swapped");
        check(SideCamPlan.fresh(1_000, 1_300) && !SideCamPlan.fresh(1_000, 1_301) && !SideCamPlan.fresh(0, 100), "over 300 ms old is not live");
        check(SideCamPlan.retryAfter(1) == 5_000 && SideCamPlan.retryAfter(3) == 60_000 && SideCamPlan.retryAfter(4) == -1, "three more goes, then none");
        if (fails > 0) {
            System.out.println("SideCamPlanTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SideCamPlanTest: all passed");
    }
}
