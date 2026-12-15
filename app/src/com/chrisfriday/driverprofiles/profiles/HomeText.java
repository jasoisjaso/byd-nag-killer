package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * What the Drivers screen and the edit page tell the driver, apart from how it is drawn: the part of the day for the greeting, which of a few
 * phrasings to use, and which notices apply, in what order. The screens colour the lines; the words come from the Language file. No Android in it,
 * so it is tested on the Mac.
 *
 * THE INTERFACE: {@link #dayPart}, {@link #statusLead}, {@link #homeNotices} and {@link #editNotices}. The clock is a wall time and a TimeZone passed in.
 */
public final class HomeText {
    private HomeText() {}

    /** "late" before 5, "morning" before 12, "afternoon" before 18, else "evening". */
    public static String dayPart(long wallMs, TimeZone tz) {
        int hour = calendar(wallMs, tz).get(Calendar.HOUR_OF_DAY);
        return hour < 5 ? "late" : hour < 12 ? "morning" : hour < 18 ? "afternoon" : "evening";
    }

    /** Which of {@code n} phrasings to use: it changes every six hours and each day, but not on every rebuild of the screen. */
    public static int variant(long wallMs, TimeZone tz, int n) {
        Calendar c = calendar(wallMs, tz);
        return (c.get(Calendar.DAY_OF_YEAR) + c.get(Calendar.HOUR_OF_DAY) / 6) % n;
    }

    /** The first line under the greeting: one of three phrasings, for nobody loaded or someone loaded. */
    public static String statusLead(boolean someoneLoaded, long wallMs, TimeZone tz) {
        String prefix = someoneLoaded ? "home.set." : "home.idle.";
        return Lang.t(prefix + (variant(wallMs, tz, 3) + 1));
    }

    /**
     * The warnings under it, one per line, in the order they are shown: a special mode is on, the seat will wait for Park, the car is not in the list
     * yet, and (only when someone is loaded) what their Profile could not apply. {@code notApplied} is the loader's notice for the loaded Profile, or null;
     * {@code late} the lines about what went wrong after their Load ({@link LoadedBubble#lateLines}).
     */
    public static List<String> homeNotices(CarState st, boolean unknownCar, boolean someoneLoaded, String notApplied, List<String> late) {
        List<String> out = new ArrayList<>();
        if (st.mode != null) out.add(Lang.t("home.mode.on", st.mode.label()));
        if (!st.isParked()) out.add(Lang.t("home.seat.park"));
        if (unknownCar) out.add(Lang.t("notice.unknowncar"));
        if (someoneLoaded && notApplied != null) out.add(Lang.sentence(notApplied));
        if (someoneLoaded) for (String l : late) out.add(Lang.sentence(l));
        return out;
    }

    /** The notes at the foot of a Profile's edit page, in order: what could not be applied, a special mode, a moving car. */
    public static List<String> editNotices(CarState st, String notApplied) {
        List<String> out = new ArrayList<>();
        if (notApplied != null) out.add(Lang.t("edit.notapplied", notApplied));
        if (st.mode != null) out.add(Lang.t("edit.mode.on", st.mode.label()));
        if (!st.isParked()) out.add(Lang.t("edit.moving"));
        return out;
    }

    private static Calendar calendar(long wallMs, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(wallMs);
        return c;
    }
}
