package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.List;
import java.util.Calendar;
import java.util.TimeZone;

/** The greeting's part of the day, the phrasing rotation and the notices on the Drivers screen and the edit page. Run from app/ by test/run.sh. */
public class HomeTextTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final TimeZone TZ = TimeZone.getTimeZone("Australia/Sydney");

    static long at(int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(TZ);
        c.clear();
        c.set(2026, month, day, hour, minute, 0);
        return c.getTimeInMillis();
    }

    static final CarState PARKED = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
    static final CarState MOVING = new CarState(CarState.Gear.D, 30, CarState.Power.ON, false, false, null);
    static final CarState CAMPING = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, SpecialMode.CAMPING);
    static final CarState CAMPING_MOVING = new CarState(CarState.Gear.D, 30, CarState.Power.ON, false, false, SpecialMode.CAMPING);

    static final List<String> NONE = java.util.Collections.emptyList();

    public static void main(String[] args) {
        TestLang.en();

        // part of the day, in the zone given and not the machine's
        int[] hours = {0, 4, 5, 11, 12, 17, 18, 23};
        String[] want = {"late", "late", "morning", "morning", "afternoon", "afternoon", "evening", "evening"};
        for (int i = 0; i < hours.length; i++) check(HomeText.dayPart(at(Calendar.MARCH, 10, hours[i], 59), TZ).equals(want[i]), "hour " + hours[i] + " is " + want[i]);
        long noonUtc = at(Calendar.MARCH, 10, 12, 0);
        check(!HomeText.dayPart(noonUtc, TZ).equals(HomeText.dayPart(noonUtc, TimeZone.getTimeZone("America/Los_Angeles"))), "the zone passed in decides the hour");

        // phrasing rotation: steady inside a six-hour block, moves across one and across a day
        int v0 = HomeText.variant(at(Calendar.MARCH, 10, 6, 0), TZ, 3);
        check(HomeText.variant(at(Calendar.MARCH, 10, 11, 59), TZ, 3) == v0, "the phrasing holds through a six-hour block");
        check(HomeText.variant(at(Calendar.MARCH, 10, 12, 0), TZ, 3) == (v0 + 1) % 3, "and moves on at the next block");
        check(HomeText.variant(at(Calendar.MARCH, 11, 6, 0), TZ, 3) == (v0 + 1) % 3, "and with the next day");
        boolean inRange = true;
        for (int h = 0; h < 24; h++) for (int n = 1; n <= 3; n++) { int v = HomeText.variant(at(Calendar.DECEMBER, 31, h, 0), TZ, n); inRange &= v >= 0 && v < n; }
        check(inRange, "the variant is always inside 0..n-1");
        String idle = HomeText.statusLead(false, at(Calendar.MARCH, 10, 6, 0), TZ), set = HomeText.statusLead(true, at(Calendar.MARCH, 10, 6, 0), TZ);
        check(idle.equals(Lang.t("home.idle." + (v0 + 1))) && set.equals(Lang.t("home.set." + (v0 + 1))), "the lead line is the idle or the set phrasing for the variant");
        check(!idle.equals(set), "nobody loaded and someone loaded read differently");

        // notices on the Drivers screen: mode, park, unknown car, not applied; not applied only with someone loaded
        check(HomeText.homeNotices(PARKED, false, true, null, NONE).isEmpty(), "parked, known car, nothing wrong: no notices");
        check(HomeText.homeNotices(CAMPING, false, true, null, NONE).equals(Arrays.asList(Lang.t("home.mode.on", "Camping"))), "a special mode on: its notice");
        check(HomeText.homeNotices(MOVING, false, true, null, NONE).equals(Arrays.asList(Lang.t("home.seat.park"))), "not parked: the seat notice");
        check(HomeText.homeNotices(PARKED, true, true, null, NONE).equals(Arrays.asList(Lang.t("notice.unknowncar"))), "unknown car: its notice");
        check(HomeText.homeNotices(PARKED, false, true, "Seat position isn't fitted", NONE).equals(Arrays.asList("Seat position isn't fitted.")), "not applied: the loader's notice with a full stop");
        check(HomeText.homeNotices(PARKED, false, false, "Seat position isn't fitted", NONE).isEmpty(), "not applied is left out when nobody is loaded");
        check(HomeText.homeNotices(CAMPING_MOVING, true, true, "X", NONE).equals(Arrays.asList(Lang.t("home.mode.on", "Camping"), Lang.t("home.seat.park"), Lang.t("notice.unknowncar"), "X.")), "all four, in order");

        List<String> late = Arrays.asList("Failed: Creep");
        check(HomeText.homeNotices(MOVING, false, true, "X", late).equals(Arrays.asList(Lang.t("home.seat.park"), "X.", "Failed: Creep.")), "what went wrong after the load comes last, with a full stop");
        check(HomeText.homeNotices(PARKED, false, false, null, late).isEmpty(), "and is left out when nobody is loaded");

        // notes on the edit page: not applied, mode, moving
        check(HomeText.editNotices(PARKED, null).isEmpty(), "edit page, nothing wrong: no notes");
        check(HomeText.editNotices(CAMPING_MOVING, "X").equals(Arrays.asList(Lang.t("edit.notapplied", "X"), Lang.t("edit.mode.on", "Camping"), Lang.t("edit.moving"))), "edit page: all three, in order");
        check(HomeText.editNotices(MOVING, null).equals(Arrays.asList(Lang.t("edit.moving"))), "edit page: moving alone");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
