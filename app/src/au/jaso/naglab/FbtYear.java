package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The FBT year km log (Australian cars only, off by default; reworked from m1ckyb's PR #97).
 *
 * The ATO's EV home charging rate (PCG 2024/2) is cents per km driven in the FBT year, 1 April
 * to 31 March, backed by odometer records for that year; lease companies ask for the odometer at
 * the end of March. So: the odometer on 1 April (seen by the app, or typed in by the driver when
 * the app came later), the odometer now, and the difference. Never a sum of logged trips: trips
 * before the install, or with recording off, would be missing.
 *
 * An optional yearly km estimate (the figure the lease company budgets on) adds km left, about
 * how many a month that leaves until 31 March, and where the driver is against a straight line
 * from the start reading. Quiet for the first two weeks so one long early drive doesn't throw it.
 *
 * Pure Java: no Android. State is one line in the app's prefs.
 */
final class FbtYear {
    static final String KEY_ON = "fbt_on", KEY_STATE = "fbt_state", KEY_TARGET = "fbt_target";

    /** Where the start reading came from. */
    static final int AUTO = 0, TYPED = 1, INSTALL = 2;

    static final long DAY = 86_400_000L;
    static final int QUIET_DAYS = 14;
    static final double DAYS_PER_MONTH = 365.25 / 12;

    /** Verdicts against the estimate. */
    static final int NONE = 0, QUIET = 1, ON_PLAN = 2, UNDER = 3, AHEAD = 4, OVER = 5;

    private FbtYear() {
    }

    /** Only Australian cars: the car's own region (persist.sys.area_prefix "au") and BYD's
     *  country code 61. 238 of 238 AU car reports read both; every EU car reads "eu". Anything
     *  unreadable or different hides the feature. */
    static boolean australian(String areaPrefix, String countryCode) {
        return "au".equalsIgnoreCase(areaPrefix == null ? "" : areaPrefix.trim())
                && "61".equals(countryCode == null ? "" : countryCode.trim());
    }

    /** 1 April 00:00 (local) of the FBT year holding wall. */
    static long yearStart(long wall, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(wall);
        int y = c.get(Calendar.YEAR);
        if (c.get(Calendar.MONTH) < Calendar.APRIL) y--;
        c.clear();
        c.set(y, Calendar.APRIL, 1, 0, 0, 0);
        return c.getTimeInMillis();
    }

    /** 1 April 00:00 of the next FBT year (the year ends just before it, on 31 March). */
    static long yearEnd(long yearStart, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(yearStart);
        c.add(Calendar.YEAR, 1);
        return c.getTimeInMillis();
    }

    /** "2026–27" for the year starting 1 April 2026. */
    static String label(long yearStart, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(yearStart);
        int y = c.get(Calendar.YEAR);
        return y + "\u2013" + String.format(Locale.US, "%02d", (y + 1) % 100);
    }

    static long dayStart(long wall, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(wall);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Whole calendar days from a to b (both day starts); rounding takes care of daylight saving. */
    static int days(long a, long b) {
        return (int) Math.round((b - a) / (double) DAY);
    }

    /** A year that has ended: from its start reading to the last reading the app had before 1 April. */
    static final class Closed {
        long year, fromAt, toAt;
        float fromOdo, toOdo;
        int source;

        float km() {
            return toOdo - fromOdo;
        }
    }

    static final class State {
        /** The year counted now: its 1 April, the start reading's time, odometer and source. */
        long year = -1, at;
        float odo = Float.NaN;
        int source;
        /** The last odometer the app read (for the end of the year when 1 April comes). */
        long lastAt;
        float lastOdo = Float.NaN;
        final List<Closed> closed = new ArrayList<>();

        boolean started() {
            return year >= 0 && !Float.isNaN(odo);
        }

        Closed lastYear() {
            return closed.isEmpty() ? null : closed.get(closed.size() - 1);
        }

        String save() {
            StringBuilder sb = new StringBuilder("1|").append(year).append(',').append(at).append(',')
                    .append(num(odo)).append(',').append(source).append('|').append(lastAt).append(',').append(num(lastOdo));
            for (Closed c : closed) {
                sb.append('|').append(c.year).append(',').append(c.fromAt).append(',').append(num(c.fromOdo)).append(',')
                        .append(c.source).append(',').append(c.toAt).append(',').append(num(c.toOdo));
            }
            return sb.toString();
        }

        static State load(String line) {
            State s = new State();
            if (line == null || !line.startsWith("1|")) return s;
            try {
                String[] parts = line.split("\\|");
                String[] a = parts[1].split(",");
                s.year = Long.parseLong(a[0]);
                s.at = Long.parseLong(a[1]);
                s.odo = Float.parseFloat(a[2]);
                s.source = Integer.parseInt(a[3]);
                String[] l = parts[2].split(",");
                s.lastAt = Long.parseLong(l[0]);
                s.lastOdo = Float.parseFloat(l[1]);
                for (int i = 3; i < parts.length; i++) {
                    String[] c = parts[i].split(",");
                    Closed y = new Closed();
                    y.year = Long.parseLong(c[0]);
                    y.fromAt = Long.parseLong(c[1]);
                    y.fromOdo = Float.parseFloat(c[2]);
                    y.source = Integer.parseInt(c[3]);
                    y.toAt = Long.parseLong(c[4]);
                    y.toOdo = Float.parseFloat(c[5]);
                    s.closed.add(y);
                }
            } catch (RuntimeException e) {
                return new State();   // a broken line starts again rather than show nonsense
            }
            return s;
        }

        private static String num(float v) {
            return Float.isNaN(v) ? "NaN" : String.format(Locale.US, "%.1f", v);
        }
    }

    static boolean goodOdo(float odo) {
        return !Float.isNaN(odo) && !Float.isInfinite(odo) && odo > 0 && odo < 2_000_000;
    }

    /**
     * One odometer read from the car. Starts the year on the first read (on 1 April that is the
     * 1 April reading; any later day it counts from that day until the driver types the real one),
     * and on the first read in a new FBT year closes the old one at the last reading it had and
     * opens the new one at this read. Readings that are missing, zero or go backwards are ignored.
     * Returns true when the line should be saved: a new start, a closed year, or 1 km more.
     */
    static boolean look(State s, long wall, float odo, TimeZone tz) {
        if (!goodOdo(odo)) return false;
        if (goodOdo(s.lastOdo) && odo < s.lastOdo - 0.5f) return false;
        long y = yearStart(wall, tz);
        boolean save = false;
        if (!s.started()) {
            s.year = y;
            s.at = wall;
            s.odo = odo;
            s.source = days(y, dayStart(wall, tz)) == 0 ? AUTO : INSTALL;
            save = true;
        } else if (y > s.year) {
            Closed c = new Closed();
            c.year = s.year;
            c.fromAt = s.at;
            c.fromOdo = s.odo;
            c.source = s.source;
            c.toAt = goodOdo(s.lastOdo) ? s.lastAt : s.at;
            c.toOdo = goodOdo(s.lastOdo) ? s.lastOdo : s.odo;
            s.closed.add(c);
            while (s.closed.size() > 6) s.closed.remove(0);
            s.year = y;
            s.at = wall;
            s.odo = odo;
            // the first read after the car slept through 1 April: still the start of this year
            s.source = AUTO;
            save = true;
        }
        if (!goodOdo(s.lastOdo) || odo - s.lastOdo >= 1f) save = true;
        s.lastAt = wall;
        s.lastOdo = odo;
        return save;
    }

    /** The driver typed their 1 April odometer: the year now counts from 1 April. */
    static void typed(State s, float odo, long now, TimeZone tz) {
        if (!s.started()) s.year = yearStart(now, tz);
        s.at = s.year;
        s.odo = odo;
        s.source = TYPED;
    }

    /** What the card and the Tax time box show. */
    static final class View {
        long year, end, from;
        int source;
        float startOdo, odoNow, km;
        int daysLeft;
        /** With an estimate only. */
        int target, verdict = NONE;
        float allowance, left, perMonth, ahead;

        /** Orange: over the estimate, or more than a month's km ahead of the line. */
        boolean attention() {
            return verdict == OVER || (verdict == AHEAD && target > 0 && ahead > target / 12f);
        }
    }

    /** liveOdo: the car's odometer right now if the screen has it (else the last saved read). */
    static View view(State s, long now, float liveOdo, int target, TimeZone tz) {
        if (!s.started()) return null;
        View v = new View();
        v.year = s.year;
        v.end = yearEnd(s.year, tz);
        v.source = s.source;
        v.from = s.source == TYPED ? s.year : dayStart(s.at, tz);
        v.startOdo = s.odo;
        float now0 = goodOdo(liveOdo) ? liveOdo : s.lastOdo;
        if (goodOdo(s.lastOdo) && (!goodOdo(now0) || now0 < s.lastOdo)) now0 = s.lastOdo;
        v.odoNow = goodOdo(now0) ? now0 : s.odo;
        v.km = Math.max(0f, v.odoNow - s.odo);
        long today = dayStart(now, tz);
        v.daysLeft = Math.max(0, days(today, v.end));   // today counts: on 31 March, 1 day left
        if (target <= 0) return v;

        v.target = target;
        int inYear = days(s.year, v.end);                // 365 or 366
        int counted = days(v.from, v.end);               // the part of the year this start covers
        int elapsed = Math.max(1, Math.min(counted, days(v.from, today) + 1));
        v.allowance = (float) target * counted / inYear;
        float plan = (float) target * elapsed / inYear;
        v.left = v.allowance - v.km;
        v.perMonth = v.daysLeft <= 0 ? 0f : (float) (Math.max(0f, v.left) / (v.daysLeft / DAYS_PER_MONTH));
        v.ahead = v.km - plan;
        float week = target / 52.18f;
        if (v.km > v.allowance) v.verdict = OVER;
        else if (elapsed <= QUIET_DAYS) v.verdict = QUIET;
        else if (Math.abs(v.ahead) <= week) v.verdict = ON_PLAN;
        else v.verdict = v.ahead < 0 ? UNDER : AHEAD;
        return v;
    }

    /** Trips that started inside the year (from its start reading to 31 March). */
    static List<Trips.Trip> trips(List<Trips.Trip> all, View v) {
        List<Trips.Trip> out = new ArrayList<>();
        if (all == null || v == null) return out;
        for (Trips.Trip t : all) if (t != null && t.start >= v.from && t.start < v.end) out.add(t);
        return out;
    }

    private static String day(long wall, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.setTimeInMillis(wall);
        String[] m = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        return c.get(Calendar.DAY_OF_MONTH) + " " + m[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR);
    }

    private static String km(float v) {
        return String.format(Locale.US, "%,.0f", v);
    }

    private static String from(int source) {
        return source == TYPED ? "entered by the driver" : source == AUTO ? "read from the car" : "read from the car when the log was switched on";
    }

    /**
     * The Tax time summary as plain text (the file saved on the car, and the page on the phone).
     * English only: it's for an Australian lease company or accountant. No dollar figures: the
     * ATO rate changes each year and how much was charged at home is the driver's to say.
     */
    static String summary(State s, View v, int trips, long now, TimeZone tz) {
        StringBuilder sb = new StringBuilder();
        sb.append("FBT year km log, ").append(label(v.year, tz)).append(" (1 April to 31 March)\n");
        sb.append("Made ").append(day(now, tz)).append(" by Nag Killer from the car's own odometer.\n\n");
        sb.append("Odometer on ").append(day(v.from, tz)).append(": ").append(km(v.startOdo)).append(" km (")
                .append(from(v.source)).append(")\n");
        if (v.source == INSTALL) {
            sb.append("  The log was switched on after 1 April, so this is not the 1 April reading.\n");
        }
        sb.append("Odometer on ").append(day(now, tz)).append(": ").append(km(v.odoNow)).append(" km (read from the car)\n");
        sb.append("Driven since ").append(day(v.from, tz)).append(": ").append(km(v.km)).append(" km\n");
        sb.append("Trips recorded in that time: ").append(trips).append(" (in the attached trip list)\n");
        if (v.target > 0) {
            sb.append("\nYearly km estimate: ").append(km(v.target)).append(" km; ")
                    .append(km(Math.max(0, v.left))).append(" km left to 31 March\n");
        }
        for (int i = s.closed.size() - 1; i >= 0; i--) {
            Closed c = s.closed.get(i);
            sb.append("\nFBT year ").append(label(c.year, tz)).append(": ").append(km(c.km())).append(" km\n");
            sb.append("  Odometer ").append(km(c.fromOdo)).append(" km on ").append(day(c.source == TYPED ? c.year : c.fromAt, tz))
                    .append(" (").append(from(c.source)).append("), ").append(km(c.toOdo)).append(" km on ")
                    .append(day(c.toAt, tz)).append(" (last reading before 1 April)\n");
        }
        sb.append("\nA log from the car, not an official record. Your lease company may still ask for a photo of the odometer.\n");
        return sb.toString();
    }
}
