package au.jaso.naglab;

/** The driver page (#67) without Android: what each tile shows, what a tap writes, and what the
 *  car said back. Run from app/ (Words reads res/values/strings.xml). */
public final class DriverPageTest {
    private static int fails;

    public static void main(String[] a) {
        // ---- Unknown is not off/empty: what a tile shows for the driver at the wheel
        // (or a shared setting) comes from the car; a reading the car didn't give is "No reading",
        // never the kept value passed off as the car's, never 0.
        eq(DriverPage.temp(true, 21, 24).state, DriverPage.KNOWN);
        eq(DriverPage.temp(true, 21, 24).a, 21);
        eq(DriverPage.temp(true, 0, 24).state, DriverPage.NO_READING);
        eq(DriverPage.temp(true, Integer.MIN_VALUE, 24).state, DriverPage.NO_READING);
        eq(DriverPage.temp(true, 99, 24).state, DriverPage.NO_READING);      // out of range = no reading
        // the other driver: what the app kept for them, or "not kept yet" (not a reading problem)
        eq(DriverPage.temp(false, 21, 24).a, 24);
        eq(DriverPage.temp(false, 21, 0).state, DriverPage.NOT_KEPT);

        eq(DriverPage.bright(true, 4, 6).a, 4);
        eq(DriverPage.bright(true, 0, 6).state, DriverPage.NO_READING);
        eq(DriverPage.bright(true, 7, 6).state, DriverPage.NO_READING);
        eq(DriverPage.bright(false, 4, 0).state, DriverPage.NOT_KEPT);

        eq(DriverPage.colour(true, 36, 12).a, 36);
        eq(DriverPage.colour(true, 0, 12).state, DriverPage.NO_READING);
        eq(DriverPage.colour(true, 128, 12).state, DriverPage.NO_READING);
        eq(DriverPage.colour(false, 36, 12).a, 12);
        // the other driver, colour never kept: their profile colour's nearest light colour is
        // what a switch would send, so that's what shows (not "not kept")
        eq(DriverPage.colour(false, 36, 0).state, DriverPage.NOT_KEPT);

        eq(DriverPage.hud(true, new int[]{8, 11}, null).a, 8);
        eq(DriverPage.hud(true, new int[]{8, 11}, null).b, 11);
        eq(DriverPage.hud(true, new int[]{0, 11}, new int[]{8, 11}).state, DriverPage.NO_READING);
        eq(DriverPage.hud(true, null, new int[]{8, 11}).state, DriverPage.NO_READING);
        eq(DriverPage.hud(false, new int[]{8, 11}, null).state, DriverPage.NOT_KEPT);
        eq(DriverPage.hud(false, null, new int[]{12, 3}).b, 3);

        // ---- A tap: what gets written. No reading = nothing written (never a step from 0).
        eq(DriverPage.tempStep(DriverPage.temp(true, 21, 0), 1), 22);
        eq(DriverPage.tempStep(DriverPage.temp(true, 21, 0), -1), 20);
        eq(DriverPage.tempStep(DriverPage.temp(true, DriverKeys.TEMP_MAX, 0), 1), DriverKeys.TEMP_MAX);
        eq(DriverPage.tempStep(DriverPage.temp(true, DriverKeys.TEMP_MIN, 0), -1), DriverKeys.TEMP_MIN);
        eq(DriverPage.tempStep(DriverPage.temp(true, 0, 22), 1), 0);
        // never kept for the other driver: starts from 22 and takes the step
        eq(DriverPage.tempStep(DriverPage.temp(false, 0, 0), 1), 23);

        eq(str(DriverPage.hudStep(DriverPage.hud(true, new int[]{8, 11}, null), 0, 1)), "9/11");
        eq(str(DriverPage.hudStep(DriverPage.hud(true, new int[]{8, 11}, null), 1, 1)), "8/11");   // at the top
        eq(str(DriverPage.hudStep(DriverPage.hud(true, new int[]{1, 1}, null), 0, -1)), "1/1");
        eq(DriverPage.hudStep(DriverPage.hud(true, new int[]{0, 0}, null), 0, 1), null);
        eq(str(DriverPage.hudStep(DriverPage.hud(false, null, null), 0, -1)), "10/6");   // BYD's middle, 6

        // HUD height as BYD's own screen shows it (raw 11 = 0)
        eq(DriverPage.hudHeight(8), "\u22123");
        eq(DriverPage.hudHeight(11), "0");
        eq(DriverPage.hudHeight(14), "+3");

        // the four light colours the app knows, by the car's number
        eq(DriverPage.colourIndex(12), 0);
        eq(DriverPage.colourIndex(108), 3);
        eq(DriverPage.colourIndex(29), -1);

        // ---- Where a change goes. Following the driver: the other driver's change is only kept
        // for them (the car is left alone); the driver at the wheel's goes to the car. Shared by
        // both: always the car.
        eq(DriverPage.route(true, 2, 1), DriverPage.KEEP);
        eq(DriverPage.route(true, 1, 1), DriverPage.CAR);
        eq(DriverPage.route(false, 2, 1), DriverPage.CAR);
        eq(DriverPage.route(false, 1, 1), DriverPage.CAR);

        // ---- Read back every write: the car's reading after, against what was sent
        eq(DriverPage.verdict(22, 22, true), DriverPage.TOOK);
        eq(DriverPage.verdict(22, 24, true), DriverPage.DIDNT_TAKE);
        eq(DriverPage.verdict(22, 0, false), DriverPage.NOT_READ);   // can't tell: never "took"
        eq(DriverPage.tempVerdict(22, 22), DriverPage.TOOK);
        eq(DriverPage.tempVerdict(22, 0), DriverPage.NOT_READ);
        eq(DriverPage.tempVerdict(22, 25), DriverPage.DIDNT_TAKE);
        eq(DriverPage.colourVerdict(36, 36), DriverPage.TOOK);
        eq(DriverPage.colourVerdict(36, 0), DriverPage.NOT_READ);
        eq(DriverPage.brightVerdict(4, 4), DriverPage.TOOK);
        eq(DriverPage.brightVerdict(4, 9), DriverPage.NOT_READ);
        eq(DriverPage.hudVerdict(new int[]{9, 11}, new int[]{9, 11}), DriverPage.TOOK);
        eq(DriverPage.hudVerdict(new int[]{9, 11}, new int[]{8, 11}), DriverPage.DIDNT_TAKE);
        eq(DriverPage.hudVerdict(new int[]{9, 11}, new int[]{0, 0}), DriverPage.NOT_READ);
        eq(DriverPage.hudVerdict(new int[]{9, 11}, null), DriverPage.NOT_READ);

        // ---- The temperature only goes in while the A/C reads on (1). Off (2) waits for it;
        // anything else is no reading: it waits too, and says so, never "the A/C is off".
        eq(DriverPage.tempNow(1, false), DriverPage.NOW);
        eq(DriverPage.tempNow(2, false), DriverPage.WAIT_AC);
        eq(DriverPage.tempNow(0, false), DriverPage.WAIT_NO_READING);
        eq(DriverPage.tempNow(Integer.MIN_VALUE, false), DriverPage.WAIT_NO_READING);
        eq(DriverPage.tempNow(1, true), DriverPage.WAIT_HOT);   // Hot day start's Max minute

        // ---- The HUD moves only standing still; a speed the car didn't give is not 0
        eq(DriverPage.hudNow(0f), DriverPage.NOW);
        eq(DriverPage.hudNow(30f), DriverPage.WAIT_MOVING);
        eq(DriverPage.hudNow(Float.NaN), DriverPage.WAIT_NO_READING);

        // ---- Tiles each car gets: no seat on a car without seat memory (Shark 6)
        eq(String.join(",", DriverPage.tiles(CarModel.SEALION_7)), "lights,temp,hud,seat,drive,phone");
        eq(String.join(",", DriverPage.tiles(CarModel.SHARK_6)), "lights,temp,hud,drive,phone");
        // drive mode per driver on both (Shark from 0.10.23, CarModelTest pins it)
        eq(DriverPage.feelKeys(CarModel.SHARK_6)[0], DriverKeys.KEY_DRIVE_MODE);
        eq(DriverPage.feelKeys(CarModel.SEALION_7).length, 4);

        // ---- What a result says, in words (English file)
        eq(DriverPage.say(DriverPage.TOOK, "Jaso"), "The car took it");
        eq(DriverPage.say(DriverPage.NOT_READ, "Jaso"), "Sent. The car didn't say if it took it");
        eq(DriverPage.say(DriverPage.DIDNT_TAKE, "Jaso"), "The car didn't take it");
        eq(DriverPage.say(DriverPage.KEPT, "Jess"), "Kept for Jess: set when Jess drives");
        eq(DriverPage.say(DriverPage.WAIT_AC, "Jaso"), "Goes in when the A/C is on");
        eq(DriverPage.say(DriverPage.WAIT_NO_READING, "Jaso"), "Waiting: the car didn't give a reading");

        done();
    }

    static String str(int[] v) {
        return v == null ? null : v[0] + "/" + v[1];
    }

    static void eq(Object got, Object want) {
        if (got == null ? want != null : !got.equals(want)) {
            fails++;
            System.out.println("FAIL: got " + got + ", want " + want + "  at "
                    + Thread.currentThread().getStackTrace()[2].getLineNumber());
        }
    }

    static void done() {
        if (fails > 0) {
            System.out.println("DriverPageTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("DriverPageTest: all passed");
    }
}
