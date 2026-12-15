package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;

/** When the start-up picker goes away. Run from app/ by test/run.sh. */
public class PickerDismissalTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        List<String> got = new ArrayList<>();
        PickerDismissal d = new PickerDismissal(got::add);

        d.onGear(CarState.Gear.P, 0);
        d.onPower(CarState.Power.ON);
        d.onSpecialMode(SpecialMode.CAMPING, false);
        check(got.isEmpty(), "in Park, power on, a mode ending: the picker stays");

        d.onGear(CarState.Gear.D, 0);
        check(got.equals(java.util.Arrays.asList("left Park")), "drive gear: leaves Park: " + got);
        got.clear();
        d.onGear(CarState.Gear.P, 3);
        check(got.equals(java.util.Arrays.asList("left Park")), "Park but rolling: leaves Park: " + got);
        got.clear();
        d.onPower(CarState.Power.OFF);
        check(got.equals(java.util.Arrays.asList("car off")), "power off: " + got);
        got.clear();
        d.onSpecialMode(SpecialMode.CAMPING, true);
        check(got.equals(java.util.Arrays.asList("special mode")), "a special mode starting: " + got);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
