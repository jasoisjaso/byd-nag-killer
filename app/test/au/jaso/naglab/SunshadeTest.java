package au.jaso.naglab;

public final class SunshadeTest {
    private static int fails;

    public static void main(String[] a) {
        // valid & clamp
        eq(Sunshade.valid(Sunshade.OFF), true);
        eq(Sunshade.valid(Sunshade.OPEN), true);
        eq(Sunshade.valid(Sunshade.COOL), true);
        eq(Sunshade.valid(-1), false);
        eq(Sunshade.valid(3), false);
        eq(Sunshade.clampTemp(0), 5);
        eq(Sunshade.clampTemp(20), 20);
        eq(Sunshade.clampTemp(50), 35);

        // It only ever opens: part open is a position, and is never sent to a blind that's
        // already further open or one the car can't place.
        eq(Sunshade.openStep(100, 0), Sunshade.SEND);
        eq(Sunshade.openStep(100, -1), Sunshade.SEND);      // fully open can't close it
        eq(Sunshade.openStep(100, 98), Sunshade.ALREADY);
        eq(Sunshade.openStep(50, 0), Sunshade.SEND);
        eq(Sunshade.openStep(50, 48), Sunshade.ALREADY);
        eq(Sunshade.openStep(50, 100), Sunshade.ALREADY);   // would have closed it half way
        eq(Sunshade.openStep(50, -1), Sunshade.CANT_TELL);  // no reading: could be wide open

        // Hardware fitted detection (issue #22: Shark 6 without sunshade)
        eq(Sunshade.fitted(1, 0), Sunshade.FIT_YES);        // owner's car, blind shut
        eq(Sunshade.fitted(1, 100), Sunshade.FIT_YES);      // owner's car, blind open
        eq(Sunshade.fitted(0, 0), Sunshade.FIT_NO);         // 0/0 = what a missing part answers
        eq(Sunshade.fitted(-1, 50), Sunshade.FIT_YES);
        eq(Sunshade.fitted(Integer.MIN_VALUE, 0), Sunshade.FIT_UNKNOWN);
        eq(Sunshade.fitted(1, -1), Sunshade.FIT_YES);
        eq(Sunshade.fitted(0, -1), Sunshade.FIT_NO);
        eq(Sunshade.fitted(0, 255), Sunshade.FIT_NO);
        eq(Sunshade.fitted(Integer.MIN_VALUE, -1), Sunshade.FIT_UNKNOWN);

        // OFF never opens
        eq(Sunshade.shouldOpen(Sunshade.OFF, 10f, 20), Sunshade.NO);
        eq(Sunshade.shouldOpen(Sunshade.OFF, Float.NaN, 20), Sunshade.NO);

        // OPEN always opens, even without outside temp
        eq(Sunshade.shouldOpen(Sunshade.OPEN, 35f, 20), Sunshade.YES);
        eq(Sunshade.shouldOpen(Sunshade.OPEN, Float.NaN, 20), Sunshade.YES);

        // COOL opens strictly below threshold, waits on NaN
        eq(Sunshade.shouldOpen(Sunshade.COOL, Float.NaN, 20), Sunshade.WAIT);
        eq(Sunshade.shouldOpen(Sunshade.COOL, 19.5f, 20), Sunshade.YES);
        eq(Sunshade.shouldOpen(Sunshade.COOL, 14f, 20), Sunshade.YES);
        eq(Sunshade.shouldOpen(Sunshade.COOL, 20f, 20), Sunshade.NO);
        eq(Sunshade.shouldOpen(Sunshade.COOL, 28f, 20), Sunshade.NO);

        // summary & nowLine
        eq(Sunshade.clampPercent(0), 10);
        eq(Sunshade.clampPercent(65), 65);
        eq(Sunshade.clampPercent(120), 100);
        eq(Sunshade.summary(Sunshade.OFF, 20), "Off");
        eq(Sunshade.summary(Sunshade.OPEN, 20), "Opens at every start");
        eq(Sunshade.summary(Sunshade.OPEN, 20, 60), "Opens to 60% at every start");
        eq(Sunshade.summary(Sunshade.COOL, 18), "Opens below 18°C");
        eq(Sunshade.summary(Sunshade.COOL, 18, 50), "Opens to 50% below 18°C");
        eq(Sunshade.nowLine(Sunshade.OPEN, Float.NaN, 20), "Opens at every car start.");
        eq(Sunshade.nowLine(Sunshade.OPEN, 20f, 20, 50), "Opens to 50% at every car start.");
        eq(Sunshade.nowLine(Sunshade.COOL, Float.NaN, 20),
                "The car hasn't given an outside temperature yet.");
        eq(Sunshade.nowLine(Sunshade.COOL, 16f, 20),
                "It's 16°C outside (under 20°C), so the sunshade opens at start.");
        eq(Sunshade.nowLine(Sunshade.COOL, 16f, 20, 75),
                "It's 16°C outside (under 20°C), so the sunshade opens to 75% at start.");
        eq(Sunshade.nowLine(Sunshade.COOL, 24f, 20),
                "It's 24°C outside (20°C or warmer), so the sunshade stays closed.");

        if (fails > 0) {
            System.out.println("SunshadeTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SunshadeTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
