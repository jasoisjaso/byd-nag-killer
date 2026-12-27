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

        // HUD on/off (#100): 1 = off, 2 = on; anything else is no reading
        // BYD's own HUD page: switch on writes 1, off writes 2, and it shows on when it reads 1
        eq(DriverKeys.HUD_POWER_ON, 1);
        eq(DriverKeys.HUD_POWER_OFF, 2);
        eq(DriverPage.hudPowerPick(DriverPage.hudPower(true, 1, 0), false), 2);
        eq(DriverPage.hudPowerPick(DriverPage.hudPower(true, 2, 0), true), 1);
        eq(DriverPage.hudPower(true, DriverKeys.HUD_POWER_ON, 0).a, DriverKeys.HUD_POWER_ON);
        eq(DriverPage.hudPower(true, DriverKeys.HUD_POWER_OFF, 0).a, DriverKeys.HUD_POWER_OFF);
        eq(DriverPage.hudPower(true, 0, DriverKeys.HUD_POWER_ON).state, DriverPage.NO_READING);
        eq(DriverPage.hudPower(false, DriverKeys.HUD_POWER_ON, 0).state, DriverPage.NOT_KEPT);
        eq(DriverPage.hudPower(false, 0, DriverKeys.HUD_POWER_OFF).a, DriverKeys.HUD_POWER_OFF);
        eq(DriverPage.hudPowerPick(DriverPage.hudPower(true, 0, 0), false), 0);
        eq(DriverPage.hudPowerPick(DriverPage.hudPower(true, DriverKeys.HUD_POWER_ON, 0), false), DriverKeys.HUD_POWER_OFF);
        eq(DriverPage.hudPowerPick(DriverPage.hudPower(false, 0, 0), false), DriverKeys.HUD_POWER_OFF);
        eq(DriverPage.hudPowerVerdict(DriverKeys.HUD_POWER_OFF, DriverKeys.HUD_POWER_OFF), DriverPage.TOOK);
        eq(DriverPage.hudPowerVerdict(DriverKeys.HUD_POWER_OFF, DriverKeys.HUD_POWER_ON), DriverPage.DIDNT_TAKE);
        eq(DriverPage.hudPowerVerdict(DriverKeys.HUD_POWER_OFF, 0), DriverPage.NOT_READ);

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

        // ---- Quick taps (car test 25 Dec: HUD went 10, 10, 11, 10, 10 for taps in a row). A tap
        // shows at once and the next one steps from what was asked for, not from the car's
        // reading that hasn't caught up yet. The car is read again once every tap has its answer.
        DriverPage.Pending p = new DriverPage.Pending();
        DriverPage.Shown carT = DriverPage.temp(true, 21, 0);
        int t1 = DriverPage.tempStep(p.over(carT), 1);
        p.sent(t1, 0);
        int t2 = DriverPage.tempStep(p.over(carT), 1);
        p.sent(t2, 0);
        eq(t1 + "," + t2, "22,23");
        eq(p.over(carT).a, 23);                  // shows 23 straight away
        eq(p.isLast(), false);
        eq(p.answered(), false);                 // first answer in: one still out, no re-read
        eq(p.over(carT).a, 23);
        eq(p.isLast(), true);                    // the last one: the car is read first, and until
        eq(p.over(carT).a, 23);                  // that's back the old 21 is never shown (PR #91)
        eq(p.answered(), true);                  // all in: read the car again
        eq(p.over(carT).a, 21);                  // and from then on the car's reading is shown
        eq(p.isLast(), false);
        eq(p.answered(), false);                 // a stray answer never goes below zero
        // HUD: height and brightness steps pile up the same way
        DriverPage.Pending ph = new DriverPage.Pending();
        DriverPage.Shown carH = DriverPage.hud(true, new int[]{10, 11}, null);
        int[] h1 = DriverPage.hudStep(ph.over(carH), 0, 1);
        ph.sent(h1[0], h1[1]);
        int[] h2 = DriverPage.hudStep(ph.over(carH), 0, 1);
        ph.sent(h2[0], h2[1]);
        int[] h3 = DriverPage.hudStep(ph.over(carH), 1, -1);
        eq(str(h1) + " " + str(h2) + " " + str(h3), "11/11 12/11 12/10");
        // a tap on a tile with no reading still sends nothing, pending or not
        eq(DriverPage.tempStep(new DriverPage.Pending().over(DriverPage.temp(true, 0, 0)), 1), 0);
        // the tapped colour shows at once
        DriverPage.Pending pc = new DriverPage.Pending();
        pc.sent(36, 0);
        eq(pc.over(DriverPage.colour(true, 12, 0)).a, 36);

        // ---- More colours puts back "the colour the cabin had". That is the car's reading,
        // unless a colour was tapped for the car on this page and its answer is still out: the
        // reading lags a write by about a second, so it would still be the colour before that
        // tap (review 25 Dec: Back then put the older colour back).
        eq(DriverPage.cabinHas(new DriverPage.Pending(), true, 12), 12);
        eq(DriverPage.cabinHas(pc, true, 12), 36);        // tapped a moment ago, not read back yet
        eq(DriverPage.cabinHas(pc, false, 12), 12);       // tapped on the other driver's page: kept for them, the cabin is as the car reads
        eq(DriverPage.cabinHas(new DriverPage.Pending(), true, 0), 0);      // no reading: not known, so nothing is tried in the cabin
        eq(DriverPage.cabinHas(new DriverPage.Pending(), true, 128), 0);
        eq(DriverPage.cabinHas(pc, true, 0), 36);
        pc.answered();
        eq(DriverPage.cabinHas(pc, true, 12), 12);        // answered: the car's reading is the truth again

        // ---- What a result says, in words (English file). A change the car took says nothing
        // (owner, 25 Dec: "The car took it" read as odd); the ones that didn't go in, or that
        // the car didn't read back, still say so.
        eq(DriverPage.say(DriverPage.TOOK, "Jaso"), null);
        eq(DriverPage.say(DriverPage.NOT_READ, "Jaso"), "Sent. The car didn't say if it took it");
        eq(DriverPage.say(DriverPage.DIDNT_TAKE, "Jaso"), "The car didn't take it");
        eq(DriverPage.say(DriverPage.KEPT, "Jess"), "Kept for Jess: set when Jess drives");
        eq(DriverPage.say(DriverPage.WAIT_AC, "Jaso"), "Goes in when the A/C is on");
        eq(DriverPage.say(DriverPage.WAIT_NO_READING, "Jaso"), "Waiting: the car didn't give a reading");

        // ---- The header's line after a change: what was changed, then what happened. No line at
        // all when the car took it, so the header goes back to what it said before any change.
        eq(DriverPage.line("Temperature", DriverPage.TOOK, "Jaso"), null);
        eq(DriverPage.line("Temperature", DriverPage.DIDNT_TAKE, "Jaso"), "Temperature: The car didn't take it");
        eq(DriverPage.line("HUD", DriverPage.NOT_READ, "Jaso"), "HUD: Sent. The car didn't say if it took it");
        eq(DriverPage.line("Cabin light", DriverPage.KEPT, "Jess"), "Cabin light: Kept for Jess: set when Jess drives");
        eq(DriverPage.line("Temperature", DriverPage.WAIT_AC, "Jaso"), "Temperature: Goes in when the A/C is on");
        eq(DriverPage.line("HUD", DriverPage.WAIT_MOVING, "Jaso"), "HUD: Goes in when the car stands still");
        eq(DriverPage.line("Cabin light", DriverPage.EFFECTS_OFF, "Jaso"), "Cabin light: BYD's multi-colour and music effects are off now");
        eq(DriverPage.line("Cabin light", DriverPage.EFFECTS_ON, "Jaso"), "Cabin light: BYD's multi-colour or music effect is still on");
        eq(DriverPage.line("HUD", DriverPage.NO_CAR, "Jaso"), "HUD: The car isn't answering yet. Try again in a moment");
        // the words for it are gone from every language, so no screen can say them again
        java.io.File[] langs = new java.io.File("res").listFiles();
        int files = 0;
        for (java.io.File d : langs == null ? new java.io.File[0] : langs) {
            java.io.File f = new java.io.File(d, "strings.xml");
            if (!d.getName().startsWith("values") || !f.isFile()) continue;
            files++;
            eq(d.getName() + " " + Words.read(f).containsKey("dp_took"), d.getName() + " false");
        }
        eq(files > 1, true);   // English and the others were really looked at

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
