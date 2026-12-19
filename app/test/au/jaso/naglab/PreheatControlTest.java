package au.jaso.naglab;

public class PreheatControlTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final int NONE = Integer.MIN_VALUE;

    public static void main(String[] a) {
        // What the button shows. Readings from car reports, 19 Dec: cold EU cars allow 0
        // (TEE8YY, NHPNMJ, QJ35BG), the owner's warm car allow 1 (HE85BX, J5WQ8P).
        check(PreheatControl.look(true, 0, 0) == PreheatControl.OFFER, "cold car, off: offered");
        check(PreheatControl.look(true, 0, 3) == PreheatControl.OFFER, "3 (switched off) is off: offered again");
        check(PreheatControl.look(true, 1, 0) == PreheatControl.NOT_NEEDED, "warm car: not needed, as BYD's own screen says");
        check(PreheatControl.look(true, 0, 1) == PreheatControl.WARMING && PreheatControl.look(true, 1, 1) == PreheatControl.WARMING,
                "warming shows whatever the needed reading says");
        check(PreheatControl.look(true, 0, 2) == PreheatControl.READY, "2: ready");
        check(PreheatControl.look(false, 0, 0) == PreheatControl.HIDDEN, "no such command on this car: no button");
        check(PreheatControl.look(true, NONE, 0) == PreheatControl.HIDDEN && PreheatControl.look(true, 0, NONE) == PreheatControl.HIDDEN,
                "no answer from the car: no button");
        check(PreheatControl.look(true, 7, 0) == PreheatControl.HIDDEN, "a needed reading BYD never uses: no button");

        // A tap: offered needs a second tap within ARM_MS (it uses battery energy)
        PreheatControl c = new PreheatControl();
        check(c.tap(PreheatControl.OFFER, 0) == PreheatControl.ARM, "first tap only asks");
        check(c.armed(1_000), "asking shows for a moment");
        check(c.tap(PreheatControl.OFFER, 2_000) == PreheatControl.SEND_ON, "second tap starts it: setChargePreheatState(1)");
        check(!c.armed(2_001), "and isn't asking any more");
        PreheatControl late = new PreheatControl();
        late.tap(PreheatControl.OFFER, 0);
        check(!late.armed(PreheatControl.ARM_MS + 1), "asking times out");
        check(late.tap(PreheatControl.OFFER, PreheatControl.ARM_MS + 1) == PreheatControl.ARM, "a tap after it timed out asks again");

        check(new PreheatControl().tap(PreheatControl.WARMING, 0) == PreheatControl.SEND_OFF, "warming: a tap stops it (setChargePreheatState(2))");
        check(new PreheatControl().tap(PreheatControl.NOT_NEEDED, 0) == PreheatControl.SAY_NOT_NEEDED, "not needed: says why, sends nothing");
        check(new PreheatControl().tap(PreheatControl.READY, 0) == PreheatControl.NOTHING, "ready: nothing to do");
        check(new PreheatControl().tap(PreheatControl.HIDDEN, 0) == PreheatControl.NOTHING, "hidden: nothing");

        check(PreheatControl.send(PreheatControl.SEND_ON) == 1 && PreheatControl.send(PreheatControl.SEND_OFF) == 2
                && PreheatControl.send(PreheatControl.ARM) == 0, "the numbers BYD's settings switch sends");

        // after sending, the car's reading says whether it took
        check(PreheatControl.took(PreheatControl.SEND_ON, 1) && !PreheatControl.took(PreheatControl.SEND_ON, 0),
                "on took when it reads heating");
        check(PreheatControl.took(PreheatControl.SEND_OFF, 0) && PreheatControl.took(PreheatControl.SEND_OFF, 3)
                && !PreheatControl.took(PreheatControl.SEND_OFF, 1), "off took when it reads off");

        if (fails > 0) {
            System.out.println("PreheatControlTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("PreheatControlTest: all passed");
    }
}
