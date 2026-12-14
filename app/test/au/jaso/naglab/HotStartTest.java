package au.jaso.naglab;

public final class HotStartTest {
    private static int fails;

    public static void main(String[] a) {
        eq(HotStart.clampTemp(10), 20);
        eq(HotStart.clampTemp(28), 28);
        eq(HotStart.clampTemp(55), 40);

        // decide: off never, locked never (BYD app pre-cooling a parked car), hot yes, at the line yes
        eq(HotStart.decide(false, 35f, 28, 1), HotStart.NO);
        eq(HotStart.decide(true, 35f, 28, HotStart.LOCKED), HotStart.NO);
        eq(HotStart.decide(true, Float.NaN, 28, 1), HotStart.WAIT);
        eq(HotStart.decide(true, 35f, 28, 1), HotStart.YES);
        eq(HotStart.decide(true, 28f, 28, 1), HotStart.YES);
        eq(HotStart.decide(true, 27f, 28, 1), HotStart.NO);
        eq(HotStart.decide(true, 35f, 28, Integer.MIN_VALUE), HotStart.YES);   // lock unreadable: not proof of locked
        eq(HotStart.decide(true, 25f, 5, 1), HotStart.YES);                     // clamped to 20

        // A/C and Max cooling are only sent when they don't read on already
        eq(HotStart.acNeedsOn(1), false);
        eq(HotStart.acNeedsOn(2), true);
        eq(HotStart.acNeedsOn(0), true);
        eq(HotStart.coolNeedsOn(1), false);
        eq(HotStart.coolNeedsOn(2), true);

        // Max cooling off after 5 min, only if we put it on and it still reads on
        eq(HotStart.coolOffNow(true, 1, HotStart.MAX_COOL_MS), true);
        eq(HotStart.coolOffNow(true, 1, HotStart.MAX_COOL_MS - 1), false);
        eq(HotStart.coolOffNow(true, 2, HotStart.MAX_COOL_MS), false);   // driver switched it off
        eq(HotStart.coolOffNow(false, 1, HotStart.MAX_COOL_MS), false);  // driver's own Max cooling
        // owner's car: flag reads 2 with Max on; temp + fan still where Max put them = still on
        long M = HotStart.MAX_COOL_MS;
        eq(HotStart.coolOffNow(true, 2, M, 17, 7, 17, 7), true);
        eq(HotStart.coolOffNow(true, 2, M - 1, 17, 7, 17, 7), false);
        eq(HotStart.coolOffNow(true, 2, M, 24, 1, 17, 7), false);   // driver changed it
        eq(HotStart.coolOffNow(true, 2, M, 17, 5, 17, 7), false);   // fan turned down by hand
        eq(HotStart.coolOffNow(true, 2, M, 17, 7, 0, 0), false);    // never read after on
        eq(HotStart.coolOffNow(true, 1, M, 24, 1, 17, 7), true);    // a car whose flag works
        eq(HotStart.coolOffNow(false, 2, M, 17, 7, 17, 7), false);
        eq(HotStart.looksMax(2, 17, 7), true);
        eq(HotStart.looksMax(2, 24, 1), false);
        eq(HotStart.looksMax(1, 24, 1), true);

        // windows only open in Park, standing still
        eq(HotStart.mayOpen(1, 0f), true);
        eq(HotStart.mayOpen(1, Float.NaN), true);
        eq(HotStart.mayOpen(4, 0f), false);     // D
        eq(HotStart.mayOpen(-1, 0f), false);    // gear unknown
        eq(HotStart.mayOpen(1, 3f), false);

        // a window already further open, or one the car can't place, is left alone
        eq(HotStart.openThis(0), true);
        eq(HotStart.openThis(10), true);
        eq(HotStart.openThis(13), false);
        eq(HotStart.openThis(11), true);
        eq(HotStart.openThis(12), false);   // within 3 of the 15% gap: already aired
        eq(HotStart.openThis(60), false);
        eq(HotStart.openThis(-1), false);
        eq(HotStart.openThis(255), false);

        // the minute, Park, moving, car off: any of them shuts them
        eq(HotStart.keepOpen(10_000, 1, 0f, true), true);
        eq(HotStart.keepOpen(HotStart.VENT_MS, 1, 0f, true), false);
        eq(HotStart.keepOpen(10_000, 4, 0f, true), false);
        eq(HotStart.keepOpen(10_000, 1, 5f, true), false);
        eq(HotStart.keepOpen(10_000, -1, 0f, true), false);
        eq(HotStart.keepOpen(10_000, 1, 0f, false), false);
        // "keep the minute": D at town speed stays open, the minute / 40 km/h / off / no speed shut
        eq(HotStart.keepOpen(10_000, 4, 30f, true, true), true);
        eq(HotStart.keepOpen(10_000, 4, 41f, true, true), false);
        eq(HotStart.keepOpen(HotStart.VENT_MS, 4, 10f, true, true), false);
        eq(HotStart.keepOpen(10_000, 4, 10f, false, true), false);
        eq(HotStart.keepOpen(10_000, 4, Float.NaN, true, true), false);
        eq(HotStart.keepOpen(10_000, 4, 10f, true, false), false);

        // closing: ours unless someone opened it further by hand; unreadable gets the close
        eq(HotStart.closeThis(20), true);
        eq(HotStart.closeThis(20), true);
        eq(HotStart.closeThis(21), false);
        eq(HotStart.VENT_PCT, 15);
        eq(HotStart.ventPct(25), 25);
        eq(HotStart.ventPct(50), 50);
        eq(HotStart.ventPct(40), 15);
        eq(HotStart.openThis(20, 25), true);
        eq(HotStart.openThis(23, 25), false);
        eq(HotStart.closeThis(50, 50), true);
        eq(HotStart.closeThis(60, 50), false);
        // back to after Max
        eq(HotStart.afterTarget(0, 24, 17), 24);     // as before, Max didn't restore
        eq(HotStart.afterTarget(0, 24, 24), 0);      // as before, already back
        eq(HotStart.afterTarget(0, 0, 17), 0);       // before unknown: leave it
        eq(HotStart.afterTarget(22, 24, 17), 22);
        eq(HotStart.afterTarget(22, 24, 22), 0);
        eq(HotStart.afterTarget(99, 24, 17), 28);    // clamped
        eq(HotStart.stepAfter(0, 1), 17);
        eq(HotStart.stepAfter(17, -1), 0);
        eq(HotStart.stepAfter(28, 1), 28);
        eq(HotStart.stepAfter(0, -1), 0);
        eq(HotStart.WINDOWS, 2);
        eq(HotStart.closeThis(0), true);
        eq(HotStart.closeThis(60), false);
        eq(HotStart.closeThis(-1), true);
        eq(HotStart.closeThis(Integer.MIN_VALUE), true);

        int m = HotStart.maskWith(0, 0);
        m = HotStart.maskWith(m, 3);
        eq(m, 9);
        eq(HotStart.inMask(m, 0), true);
        eq(HotStart.inMask(m, 1), false);
        eq(HotStart.inMask(m, 3), true);

        // words
        eq(HotStart.summary(false, 28), "Off");
        eq(HotStart.summary(true, 30), "Above 30°C");
        eq(HotStart.nowLine(false, 33f, 28, true), "Left alone at start.");
        eq(HotStart.nowLine(true, Float.NaN, 28, true), "The car hasn't given an outside temperature yet.");
        eq(HotStart.nowLine(true, 33f, 28, true),
                "It's 33°C outside: the next start cools and airs the front windows.");
        eq(HotStart.nowLine(true, 33f, 28, false),
                "It's 33°C outside: the next start cools.");
        eq(HotStart.nowLine(true, 24f, 28, true),
                "It's 24°C outside (under 28°C), so nothing happens at start.");
        eq(HotStart.lastLine(null, 0, false), "Hasn't run yet.");
        eq(HotStart.lastLine("Today 7:42 am", 33, true), "Last ran Today 7:42 am, 33°C: A/C on max, front windows aired.");
        eq(HotStart.lastLine("Today 7:42 am", 33, false), "Last ran Today 7:42 am, 33°C: A/C on max.");

        if (fails > 0) {
            System.out.println("HotStartTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("HotStartTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
