package com.chrisfriday.driverprofiles.profiles;

/** Mac-side tests for HudAuto and SunPosition: the curve, the Minimum..Maximum limits, the ramp, the hysteresis and the manual override. Run by test/run.sh. */
public class HudAutoTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static long utc(int y, int mo, int d, int h, int mi) {
        return java.time.ZonedDateTime.of(y, mo, d, h, mi, 0, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
    }

    public static void main(String[] args) {
        // the sun
        double sydneyNoonDec = SunPosition.elevation(utc(2026, 12, 21, 1, 54), -33.87, 151.21);      // solar noon at 151.21 E on 21 December is about 01:54 UTC
        double sydneyMidnight = SunPosition.elevation(utc(2026, 12, 21, 13, 0), -33.87, 151.21);
        double equatorEquinoxNoon = SunPosition.elevation(utc(2026, 3, 20, 12, 0), 0, 0);
        check(Math.abs(sydneyNoonDec - 79.6) < 1.5, "sun: Sydney at the December solstice noon is about 80 degrees (" + sydneyNoonDec + ")");
        check(sydneyMidnight < -25 && sydneyMidnight > -40, "sun: Sydney at midnight is well below the horizon (" + sydneyMidnight + ")");
        check(equatorEquinoxNoon > 85, "sun: the equator at the equinox noon is nearly overhead (" + equatorEquinoxNoon + ")");
        double[] syd = SunPosition.approximate("Australia/Sydney", 660);
        check(syd[0] < 0 && Math.abs(syd[1] - 165) < 0.01, "sun: a time zone guess puts Australia in the south, longitude from the offset");
        check(SunPosition.approximate("Europe/London", 0)[0] > 0 && SunPosition.approximate(null, 0)[0] > 0, "sun: other or missing zones default to the north");

        // the curve
        check(HudAuto.sunFraction(-30) == 0 && HudAuto.sunFraction(-12) == 0 && HudAuto.sunFraction(6) == 1 && HudAuto.sunFraction(60) == 1, "curve: dark below -12 degrees, full above +6");
        boolean monotonic = true;
        for (double e = -20; e < 20; e += 0.5) monotonic &= HudAuto.sunFraction(e + 0.5) >= HudAuto.sunFraction(e);
        check(monotonic, "curve: brightness never falls as the sun rises");
        check(HudAuto.sunFraction(-3) > 0.2 && HudAuto.sunFraction(-3) < 0.8, "curve: dusk is a ramp, not a switch");
        check(HudAuto.sensorFraction(1) == 0 && HudAuto.sensorFraction(5) == 1 && HudAuto.sensorFraction(0) < 0 && HudAuto.sensorFraction(6) < 0 && HudAuto.sensorFraction(-1) < 0, "sensor: levels 1..5 map to 0..1, anything else is no reading");
        check(HudAuto.fraction(30, 1) == 0, "tunnel: darkest sensor in full sun is dark");
        check(HudAuto.fraction(30, 5) == 1, "daylight: brightest sensor in full sun is bright");
        check(HudAuto.fraction(-30, 5) == HudAuto.NIGHT_CEILING, "night: a lit car park cannot push past the night ceiling");
        check(HudAuto.fraction(30, 0) == 1 && HudAuto.fraction(-30, 0) == 0, "no sensor: the sun alone decides");

        // Minimum and Maximum
        HudAuto swapped = new HudAuto(9, 3);
        check(swapped.min() == 3 && swapped.max() == 9, "limits: Minimum above Maximum is put in order");
        HudAuto wide = new HudAuto(-5, 99);
        check(wide.min() == 1 && wide.max() == 11, "limits: clamped to the car's levels 1..11");
        HudAuto lim = new HudAuto(3, 8);
        check(lim.target(-30, 0) == 3 && lim.target(30, 0) == 8, "limits: night sits at Minimum, full day at Maximum");
        boolean inside = true;
        for (double e = -30; e <= 30; e += 1) for (int s = 0; s <= 5; s++) { double t = lim.target(e, s); inside &= t >= 3 && t <= 8; }
        check(inside, "limits: the target never leaves Minimum..Maximum");
        HudAuto fixed = new HudAuto(6, 6);
        check(fixed.target(-30, 0) == 6 && fixed.target(30, 5) == 6, "limits: equal Minimum and Maximum is a fixed level");

        // the ramp and hysteresis
        HudAuto a = new HudAuto(2, 10);
        long t = 0;
        Integer first = a.tick(t, 30, 0, null);
        check(first != null && first == 10, "start: with no car reading the first level is the target (day = Maximum)");
        check(a.tick(t += 1000, 30, 0, 10) == null, "steady: nothing is written when nothing changes");
        Integer w = null; int writes = 0; int last = 10;
        for (int i = 0; i < 1800; i++) {                    // half an hour in 1 s steps, sun now far below the horizon
            t += 1000;
            Integer r = a.tick(t, -30, 0, last);
            if (r != null) { writes++; if (Math.abs(r - last) != 1) check(false, "ramp: a step of more than one level (" + last + " to " + r + ")"); w = r; last = r; }
        }
        check(w != null && w == 2, "dusk: it settles on Minimum when it is dark");
        check(writes == 8, "ramp: ten to two is eight single steps, each written once (" + writes + ")");
        HudAuto b = new HudAuto(2, 10);
        b.tick(0, 30, 0, null);
        Integer none = b.tick(5_000, -30, 0, 10);
        check(none == null, "ramp: five seconds after the light went is still too soon to step (20 s per level)");
        Integer step = null; long tt = 5_000;
        while (step == null && tt < 120_000) step = b.tick(tt += 1000, -30, 0, 10);
        check(step != null && step == 9 && tt >= 20_000 * 0.6 && tt <= 40_000, "ramp: one level down after the smooth value has passed 0.6 of a step (" + tt + " ms)");

        // flicker: the smooth value hovers on a rounding boundary (1.5) while the sensor flips between two readings each second
        HudAuto c = new HudAuto(1, 2);
        long ct = 0; Integer first1 = c.tick(ct, 30, 3, null); int shown = first1 == null ? 0 : first1; int cw = 0;
        for (int i = 0; i < 600; i++) {
            ct += 1000;
            Integer r = c.tick(ct, 30, (i % 2 == 0) ? 2 : 4, shown);
            if (r != null) { cw++; shown = r; }
        }
        check(cw == 0, "hysteresis: a smooth value hovering on a rounding boundary does not make the level chatter (" + cw + " writes)");

        // the driver's hand
        HudAuto d = new HudAuto(2, 10);
        d.tick(0, 30, 0, null);
        Integer afterHand = d.tick(1000, 30, 0, 6);     // the car reports 6, we wrote 10
        check(afterHand == null && d.paused(), "manual: a level the car reports that we did not write stops automatic for the drive");
        check(d.tick(100_000, -30, 0, 6) == null && d.tick(200_000, 30, 0, 6) == null, "manual: and it stays stopped");
        HudAuto e2 = new HudAuto(2, 10);
        e2.tick(0, 30, 0, null);
        check(e2.tick(1000, 30, 0, null) == null && !e2.paused(), "manual: no answer from the car is not a hand on the control");

        // the first look takes the car's level, kept inside the range
        HudAuto f = new HudAuto(4, 8);
        f.tick(0, 30, 0, 11);
        check(f.written() != null && f.written() == 8, "start: the car showing 11 with a Maximum of 8 is brought to 8");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
