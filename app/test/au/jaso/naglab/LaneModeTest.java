package au.jaso.naglab;

public final class LaneModeTest {
    private static int fails;

    public static void main(String[] a) {
        final int U = Integer.MIN_VALUE;
        // writes: proven on the owner's Sealion 7 22 Dec (screen checked): 1 = Off, 2 = Warning
        check(LaneMode.write(LaneMode.OFF) == 1, "off: write 1 (as before)");
        check(LaneMode.write(LaneMode.WARNING) == 2, "warning only: write 2 (car read 1, screen Warning)");
        check(LaneMode.write(9) == 1, "an unknown saved value means off");

        // state: read 0 Off, 1 Warning, 2 Prevent, 3 Both
        check(LaneMode.state(LaneMode.OFF, 3) == 1, "off: car reset to Both at start = back on");
        check(LaneMode.state(LaneMode.OFF, 1) == 1, "off: Warning still counts as on");
        check(LaneMode.state(LaneMode.OFF, 0) == 0, "off: 0 = done");
        check(LaneMode.state(LaneMode.OFF, U) == -1, "no reading: unknown");
        check(LaneMode.state(LaneMode.WARNING, 3) == 1, "warning only: Both = steering on, act");
        check(LaneMode.state(LaneMode.WARNING, 2) == 1, "warning only: Prevent = steering on, act");
        check(LaneMode.state(LaneMode.WARNING, 1) == 0, "warning only: Warning = done");
        check(LaneMode.state(LaneMode.WARNING, 0) == 0, "warning only: owner switched it all off by hand = leave it");
        check(LaneMode.state(LaneMode.WARNING, U) == -1, "warning only: no reading = unknown");
        check(LaneMode.state(LaneMode.WARNING, 7) == -1, "a reading outside 0..3 = unknown");

        // what 'back on' may remember
        check(LaneMode.remember(LaneMode.OFF, 1) && LaneMode.remember(LaneMode.OFF, 3), "off: any on mode is remembered");
        check(!LaneMode.remember(LaneMode.WARNING, 1), "warning only: our own Warning is not the owner's 'on' mode");
        check(LaneMode.remember(LaneMode.WARNING, 3) && LaneMode.remember(LaneMode.WARNING, 2), "warning only: Both / Prevent remembered");
        check(!LaneMode.remember(LaneMode.OFF, 0) && !LaneMode.remember(LaneMode.OFF, U), "off / unknown never remembered");

        // Alert Mode: write Audio 2 / Vibration 1 / Both 3 -> read 1 / 0 / 2 (owner car 22 Dec, screen checked)
        check(LaneMode.alertWrite(LaneMode.ALERT_AUDIO) == 2, "alert audio: write 2");
        check(LaneMode.alertWrite(LaneMode.ALERT_VIBRATION) == 1, "alert vibration: write 1");
        check(LaneMode.alertWrite(LaneMode.ALERT_BOTH) == 3, "alert both: write 3");
        check(LaneMode.alertWrite(LaneMode.ALERT_LEAVE) == -1, "leave: never written");
        check(LaneMode.cleanAlert(5) == LaneMode.ALERT_LEAVE, "an unknown saved alert means leave it");
        check(!LaneMode.alertNeeds(LaneMode.ALERT_LEAVE, 1), "leave: nothing to do");
        check(!LaneMode.alertNeeds(LaneMode.ALERT_BOTH, U), "car has no Alert Mode answer: nothing to do");
        check(!LaneMode.alertNeeds(LaneMode.ALERT_BOTH, 2), "already Both: nothing to do");
        check(LaneMode.alertNeeds(LaneMode.ALERT_BOTH, 0), "Vibration but Both wanted: write");
        check(LaneMode.alertNeeds(LaneMode.ALERT_VIBRATION, 1), "Audio but Vibration wanted: write");
        check(!LaneMode.alertNeeds(LaneMode.ALERT_AUDIO, 6), "a reading outside 0..2: leave it");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("LaneModeTest: all passed");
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
