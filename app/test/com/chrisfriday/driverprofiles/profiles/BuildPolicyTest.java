package com.chrisfriday.driverprofiles.profiles;

import com.chrisfriday.driverprofiles.profiles.BuildPolicy.Backend;

/** Mac-side tests for BuildPolicy: every combination of the backend choice, the gate default and the driver side. Run by test/run.sh. */
public class BuildPolicyTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) {
        // a release build ALWAYS gets the Sealion backend, whatever the preference or the platform say
        boolean releaseAlways = true;
        for (boolean dev : new boolean[] {false, true}) for (boolean evo : new boolean[] {false, true}) releaseAlways &= BuildPolicy.backend(false, dev, evo) == Backend.SEALION;
        check(releaseAlways, "release: the Sealion backend for all four combinations of dev_real_car and the Evo platform (never the fake, never the Evo)");
        // debug
        check(BuildPolicy.backend(true, false, false) == Backend.FAKE && BuildPolicy.backend(true, false, true) == Backend.FAKE, "debug without dev_real_car: the fake car, even where the Evo platform is present");
        check(BuildPolicy.backend(true, true, true) == Backend.EVO, "debug with dev_real_car on the Evo platform: the Evo backend");
        check(BuildPolicy.backend(true, true, false) == Backend.SEALION, "debug with dev_real_car elsewhere (the Sealion or a test device): the Sealion backend");

        // validation gate: on by default in release, off in debug, the owner's choice wins either way
        check(BuildPolicy.validationGate(false, null) && !BuildPolicy.validationGate(true, null), "gate: on by default in release, off in debug");
        check(!BuildPolicy.validationGate(false, false) && BuildPolicy.validationGate(true, true), "gate: the saved choice wins over the default");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
