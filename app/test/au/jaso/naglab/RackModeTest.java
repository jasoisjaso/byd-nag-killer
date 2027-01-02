package au.jaso.naglab;

/** Bike rack or trailer, this drive only (#49, idea and car findings by Mickey, @m1ckyb). Run
 *  from app/ (the words are read from res/values*). */
public final class RackModeTest {
    private static int fails;

    public static void main(String[] a) {
        // ---- the raw numbers, pinned: BYD's own code and Mickey's car, never our guess
        eq(RackMode.RADAR_ON, 1);        // ReversingRadar tile lit at 1; Mickey: 1 on, 0 off
        eq(RackMode.RADAR_OFF, 0);
        eq(RackMode.RADAR_PRESS, 1);     // the tile always sends 1: a press, not a value
        eq(RackMode.RCT_WRITE_ON, 2);    // ActiveSafe switch: z ? 2 : 1
        eq(RackMode.RCT_WRITE_OFF, 1);
        eq(RackMode.GEAR_R, 2);
        eq(RackMode.rctOn(1), true);     // DriverAssistModel.isDefaultChecked: 1 or 2 = on
        eq(RackMode.rctOn(2), true);
        eq(RackMode.rctOn(0), false);
        eq(RackMode.rctOff(0), true);
        // unknown is never off (nor on): greyed out, no answer, anything else
        for (int raw : new int[]{3, -1, 7, Integer.MIN_VALUE}) {
            eq(RackMode.rctOn(raw), false);
            eq(RackMode.rctOff(raw), false);
            eq(RackMode.rctSettled(raw), false);
        }

        // ---- on for this drive only
        long t = 1_767_225_600_000L;
        eq(RackMode.on(0, t, true), false);
        eq(RackMode.on(t, t, true), true);
        eq(RackMode.on(t, t + 2 * 60 * 60_000L, true), true);
        eq(RackMode.on(t, t + RackMode.MAX_ON_MS, true), false);   // a car that slept before the app saw it off
        eq(RackMode.on(t, t - 60_000L, true), false);              // set "in the future": the clock moved
        eq(RackMode.on(t, t + 3 * RackMode.MAX_ON_MS, false), true); // kept on: until the driver says
        eq(RackMode.on(0, t, false), false);

        // ---- at a start: off again, or (kept on) a warning every time
        eq(RackMode.atStart(false, true, t, t + 600_000L), RackMode.START_NOTHING);
        eq(RackMode.atStart(true, true, t, t + 5 * 60_000L), RackMode.START_SWITCH_OFF);   // the car was off
        eq(RackMode.atStart(true, true, t, t + 5_000L), RackMode.START_NOTHING);           // app restarted mid-drive
        eq(RackMode.atStart(true, true, t, t + RackMode.NEW_START_GAP_MS), RackMode.START_SWITCH_OFF);
        eq(RackMode.atStart(true, true, 0, t), RackMode.START_SWITCH_OFF);                 // never seen on: not this drive
        eq(RackMode.atStart(true, true, t, t - 1_000L), RackMode.START_SWITCH_OFF);        // clock went back
        eq(RackMode.atStart(true, false, t, t + 5_000L), RackMode.START_WARN);             // kept on: always told
        eq(RackMode.atStart(true, false, t, t + 86_400_000L), RackMode.START_WARN);

        // ---- cross traffic: off only when it reads on, back only when owed and it reads off
        eq(RackMode.rctSwitchOff(true, 1), true);
        eq(RackMode.rctSwitchOff(true, 0), false);           // already off: nothing owed
        eq(RackMode.rctSwitchOff(false, 1), false);          // the driver took that part out
        eq(RackMode.rctSwitchOff(true, Integer.MIN_VALUE), false);
        eq(RackMode.rctPutBack(true, 0), true);
        eq(RackMode.rctPutBack(true, 1), false);             // the car or the driver already did
        eq(RackMode.rctPutBack(false, 0), false);            // the driver had it off before: stays off
        eq(RackMode.rctPutBack(true, Integer.MIN_VALUE), false);
        eq(RackMode.rctSettled(1), true);

        // ---- the sensors through a drive
        RackMode.Reverse r = new RackMode.Reverse();
        eq(r.look(1, true, false), RackMode.NOTHING);        // P
        eq(r.look(2, true, false), RackMode.QUIET);          // into R: read, press if on
        eq(r.look(2, true, true), RackMode.NOTHING);         // still R: never a second press
        eq(r.look(-1, true, true), RackMode.NOTHING);        // a look with no gear...
        eq(r.look(2, true, true), RackMode.NOTHING);         // ...isn't a new shift into R
        eq(r.look(4, true, true), RackMode.PUT_BACK);        // D with a press owed: put them back
        eq(r.look(4, true, false), RackMode.NOTHING);
        eq(r.look(2, true, false), RackMode.QUIET);          // R again: the car turned them on, again
        eq(r.look(1, true, false), RackMode.NOTHING);        // nothing owed (they read off already)
        eq(r.look(2, false, false), RackMode.NOTHING);       // the driver took the sensors part out
        eq(r.look(1, false, true), RackMode.PUT_BACK);       // ...a debt from before is still paid
        r.reset();
        eq(r.look(2, true, false), RackMode.QUIET);          // switched on while already in R

        // the delayed read decides the press: still R and reads on
        eq(RackMode.pressToQuiet(2, 1), true);
        eq(RackMode.pressToQuiet(2, 0), false);              // already quiet: a press would switch them on
        eq(RackMode.pressToQuiet(1, 1), false);              // out of R before the read
        eq(RackMode.pressToQuiet(2, Integer.MIN_VALUE), false);
        eq(RackMode.pressToPutBack(1, 0), true);
        eq(RackMode.pressToPutBack(4, 0), true);
        eq(RackMode.pressToPutBack(4, 1), false);            // the car put them back itself
        eq(RackMode.pressToPutBack(2, 0), false);            // back in R: stay quiet
        eq(RackMode.pressToPutBack(-1, 0), false);
        eq(RackMode.pressToPutBack(4, Integer.MIN_VALUE), false);
        eq(RackMode.radarSettled(1, false), true);
        eq(RackMode.radarSettled(Integer.MIN_VALUE, false), false);   // no reading: look again
        eq(RackMode.radarSettled(0, true), true);            // one press went out: never a second

        // one more press only when the car undid ours while still in R, and only once
        eq(RackMode.quietAgain(1, 2, 1), true);
        eq(RackMode.quietAgain(2, 2, 1), false);
        eq(RackMode.quietAgain(1, 2, 0), false);             // it took
        eq(RackMode.quietAgain(1, 1, 1), false);             // out of R already
        eq(RackMode.quietAgain(1, 2, Integer.MIN_VALUE), false);
        eq(RackMode.QUIET_AFTER_MS + RackMode.LOOK_MS <= 500, true);   // pressed within half a second of the shift

        eq(RackMode.radarWord(1), "on");
        eq(RackMode.radarWord(0), "off");
        eq(RackMode.radarWord(Integer.MIN_VALUE), "no reading");
        eq(RackMode.rctWord(3), "not available");

        // ---- prefs that must not travel in a backup: the switch and the debts are this car's
        for (String k : new String[]{RackMode.KEY_ON, RackMode.KEY_OWED_RADAR, RackMode.KEY_OWED_RCTA, RackMode.KEY_OWED_RCTB}) {
            eq(k + " " + SettingsFile.skipKey(k), k + " true");
        }
        eq(SettingsFile.skipKey(RackMode.KEY_SEEN), true);
        eq(SettingsFile.skipKey(RackMode.KEY_QUIET), false);  // the choices are settings: they do
        eq(SettingsFile.skipKey(RackMode.KEY_ONCE), false);

        // ---- words: every one in every language
        for (String l : new String[]{"", "-de", "-fr", "-es", "-it", "-pl", "-ms", "-th"}) {
            java.util.Map<String, String> w = Words.read(new java.io.File("res/values" + l + "/strings.xml"));
            for (String k : RackMode.WORDS) {
                String v = w.get(k);
                if (v == null || v.trim().isEmpty()) fail("values" + l + ": " + k + " missing");
            }
        }

        if (fails > 0) {
            System.out.println("RackModeTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("RackModeTest: all passed");
    }

    private static void eq(Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) fail("got " + got + ", want " + want);
    }

    private static void fail(String why) {
        fails++;
        System.out.println("FAIL " + why);
    }
}
