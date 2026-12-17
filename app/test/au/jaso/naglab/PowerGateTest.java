package au.jaso.naglab;

/** A blank or odd power read is not the car going off (ghost starts). */
public final class PowerGateTest {
    private static int fails;
    private static final int ON = 3, U = Integer.MIN_VALUE;
    private static final float NAN = Float.NaN;

    public static void main(String[] a) {
        PowerGate g = new PowerGate();
        // unreadable never counts, however long
        eq(g.off(U, ON, NAN, 0), false, "unknown at 0");
        eq(g.off(U, ON, NAN, 60_000), false, "unknown at 60 s");
        eq(g.waiting(), false, "unknown starts no wait");

        // one odd read mid-drive, then on again: never off
        g = new PowerGate();
        eq(g.off(0, ON, NAN, 0), false, "first 0");
        eq(g.off(ON, ON, 60f, 1_000), false, "back on");
        eq(g.off(0, ON, NAN, 20_000), false, "0 again restarts the wait");
        eq(g.off(0, ON, NAN, 20_000 + PowerGate.OFF_MS - 1), false, "just short");
        eq(g.off(0, ON, NAN, 20_000 + PowerGate.OFF_MS), true, "held OFF_MS: off");
        eq(g.off(1, ON, 0f, 40_000), true, "stays off");
        eq(g.off(ON, ON, 0f, 41_000), false, "on resets");
        eq(g.waiting(), false, "nothing waiting after on");

        // moving: never off, and moving resets the wait
        g = new PowerGate();
        eq(g.off(0, ON, 50f, 0), false, "moving");
        eq(g.off(0, ON, 50f, 30_000), false, "still moving");
        eq(g.off(0, ON, 0f, 31_000), false, "stopped: wait starts");
        eq(g.off(0, ON, 0f, 31_000 + PowerGate.OFF_MS), true, "stopped and off");

        // unknown reads in the middle don't reset or confirm
        g = new PowerGate();
        eq(g.off(1, ON, NAN, 0), false, "off read");
        eq(g.off(U, ON, NAN, 5_000), false, "unknown in between");
        eq(g.off(1, ON, NAN, PowerGate.OFF_MS), true, "off read held");

        if (fails > 0) {
            System.out.println("FAIL PowerGateTest: " + fails);
            System.exit(1);
        }
        System.out.println("PowerGateTest: all passed");
    }

    private static void eq(boolean got, boolean want, String what) {
        if (got != want) {
            fails++;
            System.out.println("FAIL " + what + ": got " + got);
        }
    }
}
