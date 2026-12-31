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

        // the owner's drive, 1 Jan: right arrow lit on the dash, car read 4, left panel came up
        check(SideCamPlan.side(4) == R && SideCamPlan.side(5) == R, "4 and 5 are the right indicator");
        check(SideCamPlan.side(2) == L && SideCamPlan.side(3) == L, "2 and 3 are the left indicator");
        check(SideCamPlan.side(0) == N && SideCamPlan.side(1) == N && SideCamPlan.side(6) == N && SideCamPlan.side(7) == N,
                "none, off, hazards, emergency: no side");
        p = new SideCamPlan();
        check(p.show(1, true, 10_000) == N, "no indicator: nothing");
        check(p.show(2, true, 10_100) == L, "left");
        check(p.show(1, true, 11_500) == L, "just off: stays up for a look");
        check(p.show(1, true, 11_700) == N, "1.5 s later: gone");
        check(p.show(4, true, 12_000) == R && p.show(2, true, 12_100) == L, "right, then left: changes at once");
        check(p.show(NO, true, 12_200) == L && p.show(NO, true, 13_700) == N, "no reading: runs out like an indicator that stopped");
        check(p.show(4, true, 14_000) == R && p.show(6, true, 14_100) == N, "hazards or anything unknown: gone at once");
        check(p.show(4, true, 15_000) == R && p.show(4, false, 15_100) == N, "cameras off (out of D): nothing, still indicating");
        check(new SideCamPlan().show(1, true, 100) == N, "just started, clock near zero: nothing shows by itself");

        check(SideCamPlan.input(L) == 3 && SideCamPlan.input(R) == 1 && SideCamPlan.input(N) == -1, "which camera");
        // the parked look (MainActivity "sidecam"): any app on the car can ask for it
        check(SideCamPlan.preview(true, 1, 5_000, 20_000) && !SideCamPlan.preview(true, 1, 20_000, 20_000), "parked look: in P, for as long as asked");
        check(!SideCamPlan.preview(false, 1, 5_000, 20_000), "parked look with the switch off: the cameras stay off");
        check(!SideCamPlan.preview(true, 4, 5_000, 20_000) && !SideCamPlan.preview(true, 2, 5_000, 20_000) && !SideCamPlan.preview(true, NO, 5_000, 20_000),
                "parked look in D, in R or with no gear reading: not a parked look");
        check(SideCamPlan.previewSide(1) == L && SideCamPlan.previewSide(2) == R, "parked look: 1 left, 2 right");
        check(SideCamPlan.previewSide(0) == N && SideCamPlan.previewSide(7) == N && SideCamPlan.previewSide(-1) == N, "parked look: any other number shows nothing");
        check(SideCamPlan.fresh(1_000, 1_300) && !SideCamPlan.fresh(1_000, 1_301) && !SideCamPlan.fresh(0, 100), "over 300 ms old is not live");
        check(SideCamPlan.retryAfter(1) == 5_000 && SideCamPlan.retryAfter(3) == 60_000 && SideCamPlan.retryAfter(4) == -1, "three more goes, then none");
        if (fails > 0) {
            System.out.println("SideCamPlanTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SideCamPlanTest: all passed");
    }
}
