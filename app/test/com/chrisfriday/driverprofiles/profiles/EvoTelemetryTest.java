package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The Evo's gear, speed and power decoding and the events between two readings. Run from app/ by test/run.sh. */
public class EvoTelemetryTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        CarState.Gear[] want = {null, CarState.Gear.P, CarState.Gear.R, CarState.Gear.N, CarState.Gear.D, CarState.Gear.D, CarState.Gear.D};
        for (int g = 1; g <= 6; g++) check(EvoTelemetry.decode(g, 0, 2).gear == want[g], "gear " + g + " is " + want[g]);
        check(EvoTelemetry.decode(0, 0, 2) == null && EvoTelemetry.decode(7, 0, 2) == null && EvoTelemetry.decode(-1, 0, 2) == null, "a gear outside 1 to 6 is no answer");

        CarState.Power[] power = {CarState.Power.OFF, CarState.Power.ACC, CarState.Power.ON, CarState.Power.ON, CarState.Power.ON, CarState.Power.OFF};
        for (int p = 0; p <= 5; p++) check(EvoTelemetry.decode(1, 0, p).power == power[p], "power level " + p + " is " + power[p]);
        check(EvoTelemetry.decode(1, 0, -2_100_000_000).power == CarState.Power.OFF, "a failure power value is off");

        check(EvoTelemetry.decode(4, 49.6, 2).speedKph == 50, "speed rounds to whole km/h");
        check(EvoTelemetry.decode(4, 400, 2).speedKph == 400 && EvoTelemetry.decode(4, 400.5, 2).speedKph == 0, "400 km/h is believed, above it is a failure value");
        check(EvoTelemetry.decode(4, -2.1e9, 2).speedKph == 0 && EvoTelemetry.decode(4, -0.1, 2).speedKph == 0, "a negative speed is a failure value, not a speed");
        check(EvoTelemetry.decode(4, Double.NaN, 2).speedKph >= 0, "no speed is never negative");
        CarState s = EvoTelemetry.decode(1, 0, 2);
        check(!s.driverDoorOpen && s.mode == null, "the door reads closed and no special mode is reported");

        // events
        class Rec implements CarBackend.CarListener {
            final List<String> got = new ArrayList<>();
            public void onPower(CarState.Power p) { got.add("power " + p); }
            public void onGear(CarState.Gear g, int kph) { got.add("gear " + g + " " + kph); }
        }
        Rec a = new Rec(), b = new Rec();
        List<Rec> both = Arrays.asList(a, b);
        CarState parked = EvoTelemetry.decode(1, 0, 2), driving = EvoTelemetry.decode(4, 30, 2), off = EvoTelemetry.decode(1, 0, 0);
        EvoTelemetry.events(null, parked, both);
        check(a.got.isEmpty(), "the first reading is not a change");
        EvoTelemetry.events(parked, EvoTelemetry.decode(1, 0, 2), both);
        check(a.got.isEmpty(), "no change, no event");
        EvoTelemetry.events(parked, driving, both);
        check(a.got.equals(Arrays.asList("gear D 30")) && b.got.equals(a.got), "gear and speed change reach every listener once: " + a.got);
        a.got.clear();
        EvoTelemetry.events(EvoTelemetry.decode(4, 30, 2), EvoTelemetry.decode(4, 31, 2), both);
        check(a.got.equals(Arrays.asList("gear D 31")), "a speed change alone is a gear event: " + a.got);
        a.got.clear();
        EvoTelemetry.events(parked, off, both);
        check(a.got.equals(Arrays.asList("power OFF")), "power change alone: " + a.got);
        a.got.clear();
        EvoTelemetry.events(driving, off, both);
        check(a.got.equals(Arrays.asList("power OFF", "gear P 0")), "power first, then gear: " + a.got);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
