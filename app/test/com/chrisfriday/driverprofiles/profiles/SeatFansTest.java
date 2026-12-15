package com.chrisfriday.driverprofiles.profiles;

/** Seat ventilation level names and numbers. Run from app/ by test/run.sh. */
public class SeatFansTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        check(SeatFans.level("high") == SeatFans.HIGH && SeatFans.level("low") == SeatFans.LOW && SeatFans.level("off") == SeatFans.OFF, "high, low and off name their levels");
        check(SeatFans.level(null) == SeatFans.OFF && SeatFans.level("HIGH") == SeatFans.OFF && SeatFans.level(2) == SeatFans.OFF && SeatFans.level("") == SeatFans.OFF, "anything else, null included, is off");
        check(SeatFans.name(SeatFans.HIGH).equals("high") && SeatFans.name(SeatFans.LOW).equals("low") && SeatFans.name(SeatFans.OFF).equals("off"), "each level has its name");
        check(SeatFans.name(-1).equals("off") && SeatFans.name(7).equals("off"), "an unknown level is named off");
        boolean round = true;
        for (int l = 0; l <= 2; l++) round &= SeatFans.level(SeatFans.name(l)) == l;
        check(round, "name and level round-trip");
        check(SeatFans.fromRead(1) == SeatFans.OFF && SeatFans.fromRead(2) == SeatFans.LOW && SeatFans.fromRead(3) == SeatFans.HIGH, "read: 1 off, 2 low, 3 high");
        check(SeatFans.fromRead(0) == -1 && SeatFans.fromRead(4) == -1 && SeatFans.fromRead(-1) == -1 && SeatFans.fromRead(Integer.MIN_VALUE) == -1, "read: anything outside 1..3 is unknown");
        check(SeatFans.toWrite(SeatFans.HIGH) == 1 && SeatFans.toWrite(SeatFans.LOW) == 2 && SeatFans.toWrite(SeatFans.OFF) == 3, "write: 1 high, 2 low, 3 off");
        check(SeatFans.toWrite(-1) == 3 && SeatFans.toWrite(7) == 3, "write: an unknown level is off");
        for (int lvl : new int[] {SeatFans.OFF, SeatFans.LOW, SeatFans.HIGH})
            check(SeatFans.fromRead(4 - SeatFans.toWrite(lvl)) == lvl, "round trip: a written level " + lvl + " reads back as itself once the ends are unswapped");
        check(DriveStart.FAN_OFF == 0 && DriveStart.FAN_LOW == 1 && DriveStart.FAN_HIGH == 2, "the drive-start constants are the same numbers as before");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
