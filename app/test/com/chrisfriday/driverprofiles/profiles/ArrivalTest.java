package com.chrisfriday.driverprofiles.profiles;

import java.nio.file.Files;

/**
 * Mac-side tests for Arrival: the car comes on, one decision out (Show the floating picker, or Skip). Nobody is recognised: the picker
 * highlights the driver loaded last. A real ProfileStore on a temp folder; no Android. Run by test/run.sh.
 */
public class ArrivalTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final CarState PARKED = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
    static final CarState MOVING = new CarState(CarState.Gear.D, 20, CarState.Power.ON, false, false, null);
    static final CarState OFF = new CarState(CarState.Gear.P, 0, CarState.Power.OFF, false, false, null);

    static ProfileStore store(Profile[] out) throws Exception {
        ProfileStore s = new ProfileStore(Files.createTempDirectory("arrival").toFile());
        s.create("Alex", null);
        s.create("Sam", null);
        out[0] = s.list().get(0);
        out[1] = s.list().get(1);
        s.setLastUsed(out[0].id);
        return s;
    }

    public static void main(String[] args) throws Exception {
        TestLang.en();
        Profile[] p = new Profile[2];
        ProfileStore store = store(p);
        Profile alex = p[0], sam = p[1];

        Arrival a = new Arrival();
        Arrival.Decision d = a.decide(store, new Arrival.Facts(PARKED, true));
        check(d.kind == Arrival.Kind.SHOW_PICKER, "parked: the floating picker is shown");
        check(alex.id.equals(d.preselectId), "the driver loaded last is the one highlighted");
        check(d.answersSwitchOn(), "the picker answers a switch-on");
        check(a.lastDecision().equals(d.summary), "the last decision is kept for the dump");

        store.setLastUsed(sam.id);
        check(sam.id.equals(a.decide(store, new Arrival.Facts(PARKED, true)).preselectId), "a new last driver is highlighted instead");

        d = a.decide(store, new Arrival.Facts(MOVING, true));
        check(d.kind == Arrival.Kind.SKIP && !d.answersSwitchOn(), "not parked: nothing is shown (the picker never covers the reverse camera)");

        d = a.decide(store, new Arrival.Facts(PARKED, false));
        check(d.kind == Arrival.Kind.SKIP, "no permission for the floating window: nothing is shown, the driver picks in the app");

        d = a.decide(store, new Arrival.Facts(OFF, true));
        check(d.kind == Arrival.Kind.SKIP && !d.answersSwitchOn(), "car off: nothing is shown, and the switch-on is not answered");

        CarState camping = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, SpecialMode.CAMPING);
        d = a.decide(store, new Arrival.Facts(camping, true));
        check(d.kind == Arrival.Kind.SKIP && d.summary.contains("mode"), "a special mode: nothing is shown, and the summary says why");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
