package au.jaso.naglab;

import java.util.Arrays;

public final class DmsModeTest {
    private static int fails;

    public static void main(String[] a) {
        check(Arrays.equals(DmsMode.target(DmsMode.ALL), new int[]{0, 0, 0}), "all: everything off (as before)");
        check(Arrays.equals(DmsMode.target(DmsMode.DISTRACTION), new int[]{1, 1, 0}),
                "distraction only: master + fatigue on, attention off (#55, tested by m1ckyb)");
        check(Arrays.equals(DmsMode.target(7), new int[]{0, 0, 0}), "an unknown saved value means all");

        check(DmsMode.state(DmsMode.ALL, 1, 1, 1) == 1, "all: car reset to 1/1/1 at start = back on");
        check(DmsMode.state(DmsMode.ALL, 0, 0, 0) == 0, "all: 0/0/0 = off");
        check(DmsMode.state(DmsMode.ALL, 1, 1, 0) == 1, "all: distraction-only state still counts as on");
        check(DmsMode.state(DmsMode.ALL, -1, -1, -1) == -1, "no reading yet: unknown");

        check(DmsMode.state(DmsMode.DISTRACTION, 1, 1, 0) == 0, "distraction only: 1/1/0 = done, fatigue left alone");
        check(DmsMode.state(DmsMode.DISTRACTION, 1, 1, 1) == 1, "distraction only: car reset 1/1/1 = back on");
        check(DmsMode.state(DmsMode.DISTRACTION, 0, 0, 0) == 0, "distraction only: owner switched it all off by hand = fine");
        check(DmsMode.state(DmsMode.DISTRACTION, 1, 1, -1) == -1, "distraction only: no attention reading = unknown");

        check(DmsMode.unwanted(DmsMode.ALL, "dms") && DmsMode.unwanted(DmsMode.ALL, "fatigue")
                && DmsMode.unwanted(DmsMode.ALL, "attention"), "all: any switch going on needs acting on");
        check(!DmsMode.unwanted(DmsMode.DISTRACTION, "dms") && !DmsMode.unwanted(DmsMode.DISTRACTION, "fatigue"),
                "distraction only: master or fatigue going on is what we want, leave it");
        check(DmsMode.unwanted(DmsMode.DISTRACTION, "attention"), "distraction only: attention on = switch it off");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("DmsModeTest: all passed");
    }

    private static void check(boolean ok, String what) {
        if (ok) {
            System.out.println("PASS " + what);
        } else {
            fails++;
            System.out.println("FAIL " + what);
        }
    }
}
