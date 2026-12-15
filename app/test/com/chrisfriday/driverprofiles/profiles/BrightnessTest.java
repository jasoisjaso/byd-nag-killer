package com.chrisfriday.driverprofiles.profiles;

/** Mac-side tests for Brightness: what BYD's slider shows for a system value, and the value to write so it shows the same percent. Run by test/run.sh. */
public class BrightnessTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        check(Brightness.percentOf(213) == 83, "read: 213 shows as 83% (rounded down, as BYD's slider does)");
        check(Brightness.percentOf(255) == 100 && Brightness.percentOf(128) == 50, "read: the ends and the middle");
        check(Brightness.percentOf(0) == Brightness.MIN_PERCENT && Brightness.percentOf(3) == Brightness.MIN_PERCENT, "read: never below 5%");
        check(Brightness.percentOf(-1) == -1 && Brightness.percentOf(256) == -1, "read: a value outside 0..255 is no reading");

        boolean roundTrip = true;
        for (int p = Brightness.MIN_PERCENT; p <= 100; p++) roundTrip &= Brightness.percentOf(Brightness.rawOf(p)) == p;
        check(roundTrip, "write: every percent from 5 to 100 reads back as itself on BYD's slider");
        check(Brightness.rawOf(100) == 255 && Brightness.rawOf(150) == 255, "write: 100% is 255, and more is clamped to it");
        check(Brightness.rawOf(0) == Brightness.rawOf(Brightness.MIN_PERCENT) && Brightness.rawOf(-20) == Brightness.rawOf(5), "write: never below 5%, so a profile cannot leave the screen black");
        check(Brightness.rawOf(5) > 0, "write: 5% is a lit screen");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
