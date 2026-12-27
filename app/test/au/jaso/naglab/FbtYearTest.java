package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** FbtYear: the FBT year km log and the optional yearly estimate (PR #97 rework). */
public class FbtYearTest {
    static final TimeZone BNE = TimeZone.getTimeZone("Australia/Brisbane");
    static final TimeZone SYD = TimeZone.getTimeZone("Australia/Sydney");   // has daylight saving
    static int passed, failed;

    static void check(boolean ok, String what) {
        if (ok) {
            passed++;
            System.out.println("PASS " + what);
        } else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    static long at(TimeZone tz, int y, int m, int d, int h, int min) {
        Calendar c = Calendar.getInstance(tz, Locale.US);
        c.clear();
        c.set(y, m - 1, d, h, min, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] args) {
        // Who sees it
        check(FbtYear.australian("au", "61"), "au + 61 = Australian car");
        check(!FbtYear.australian("eu", "49"), "German car: hidden");
        check(!FbtYear.australian("au", ""), "country code unreadable: hidden");
        check(!FbtYear.australian("", "61"), "region unreadable: hidden");
        check(!FbtYear.australian(null, null), "nothing readable: hidden");

        // The year
        check(FbtYear.yearStart(at(BNE, 2026, 12, 27, 12, 0), BNE) == at(BNE, 2026, 4, 1, 0, 0), "27 Dec 2026 is in the year from 1 Apr 2026");
        check(FbtYear.yearStart(at(BNE, 2027, 3, 31, 23, 59), BNE) == at(BNE, 2026, 4, 1, 0, 0), "31 Mar 23:59 still the old year");
        check(FbtYear.yearStart(at(BNE, 2027, 4, 1, 0, 0), BNE) == at(BNE, 2027, 4, 1, 0, 0), "1 Apr 00:00 is the new year");
        check("2026–27".equals(FbtYear.label(at(BNE, 2026, 4, 1, 0, 0), BNE)), "label 2026–27");
        check(FbtYear.days(at(BNE, 2027, 4, 1, 0, 0), FbtYear.yearEnd(at(BNE, 2027, 4, 1, 0, 0), BNE)) == 366, "2027–28 holds 29 Feb: 366 days");
        check(FbtYear.days(at(SYD, 2026, 4, 1, 0, 0), FbtYear.yearEnd(at(SYD, 2026, 4, 1, 0, 0), SYD)) == 365, "Sydney (daylight saving): still 365 days");

        // Switched on on 1 April: that read is the 1 April reading
        FbtYear.State s = new FbtYear.State();
        check(FbtYear.look(s, at(BNE, 2026, 4, 1, 7, 10), 13_000f, BNE), "first read saves");
        check(s.source == FbtYear.AUTO && s.odo == 13_000f, "1 April read = start, read from the car");

        // Mid-year switch-on: counts from that day until the driver types 1 April
        FbtYear.State m = new FbtYear.State();
        FbtYear.look(m, at(BNE, 2026, 10, 12, 8, 0), 20_000f, BNE);
        check(m.source == FbtYear.INSTALL, "switched on 12 Oct: counts from that day");
        FbtYear.look(m, at(BNE, 2026, 12, 27, 9, 0), 23_306f, BNE);
        FbtYear.View v = FbtYear.view(m, at(BNE, 2026, 12, 27, 9, 0), Float.NaN, 0, BNE);
        check(Math.abs(v.km - 3_306f) < 0.1, "km since switch-on = odometer now - odometer then (3,306)");
        FbtYear.typed(m, 13_000f, at(BNE, 2026, 12, 27, 9, 0), BNE);
        v = FbtYear.view(m, at(BNE, 2026, 12, 27, 9, 0), Float.NaN, 0, BNE);
        check(Math.abs(v.km - 10_306f) < 0.1, "1 April typed: 10,306 km, not the trips since install");
        check(v.from == at(BNE, 2026, 4, 1, 0, 0) && v.source == FbtYear.TYPED, "typed: counts from 1 April");
        check(v.daysLeft == 95, "27 Dec to 31 Mar = 95 days, today counted (got " + v.daysLeft + ")");

        // Rollover: the last read before 1 April ends the year, the first read after starts the next
        FbtYear.State r = new FbtYear.State();
        FbtYear.typed(r, 13_000f, at(BNE, 2026, 6, 1, 9, 0), BNE);
        FbtYear.look(r, at(BNE, 2027, 3, 31, 23, 50), 26_878f, BNE);
        check(FbtYear.look(r, at(BNE, 2027, 4, 1, 7, 10), 26_890f, BNE), "rollover saves");
        check(r.closed.size() == 1 && r.lastYear().toOdo == 26_878f && r.lastYear().km() == 13_878f,
                "old year ends at the 31 March read: 13,878 km");
        check(r.year == at(BNE, 2027, 4, 1, 0, 0) && r.odo == 26_890f && r.source == FbtYear.AUTO, "new year starts at the 1 April read");

        // Car off over 1 April: first read on 3 April starts the year, dated 3 April
        FbtYear.State off = new FbtYear.State();
        FbtYear.typed(off, 13_000f, at(BNE, 2026, 6, 1, 9, 0), BNE);
        FbtYear.look(off, at(BNE, 2027, 3, 29, 18, 0), 26_700f, BNE);
        FbtYear.look(off, at(BNE, 2027, 4, 3, 8, 0), 26_712f, BNE);
        v = FbtYear.view(off, at(BNE, 2027, 4, 3, 8, 0), Float.NaN, 0, BNE);
        check(off.lastYear().toAt == at(BNE, 2027, 3, 29, 18, 0), "old year's end is the last read it had (29 Mar)");
        check(v.from == at(BNE, 2027, 4, 3, 0, 0), "new year counts from 3 Apr, the first read");

        // Bad readings
        FbtYear.State b = new FbtYear.State();
        check(!FbtYear.look(b, at(BNE, 2026, 5, 1, 9, 0), Float.NaN, BNE) && !b.started(), "no reading: nothing saved");
        check(!FbtYear.look(b, at(BNE, 2026, 5, 1, 9, 0), 0f, BNE) && !b.started(), "zero odometer: nothing saved");
        FbtYear.look(b, at(BNE, 2026, 5, 1, 9, 0), 15_000f, BNE);
        check(!FbtYear.look(b, at(BNE, 2026, 5, 2, 9, 0), 14_000f, BNE) && b.lastOdo == 15_000f, "odometer going backwards: ignored");
        check(!FbtYear.look(b, at(BNE, 2026, 5, 2, 9, 1), 15_000.4f, BNE), "under 1 km more: no save every minute");

        // Save / load
        FbtYear.State back = FbtYear.State.load(r.save());
        check(back.save().equals(r.save()) && back.closed.size() == 1, "save and load round trip");
        check(!FbtYear.State.load("rubbish").started(), "a broken line starts fresh");

        // No estimate: no verdict words
        v = FbtYear.view(m, at(BNE, 2026, 12, 27, 9, 0), 23_306f, 0, BNE);
        check(v.verdict == FbtYear.NONE && !v.attention(), "no estimate: no verdict");

        // With 15,000 a year, typed 1 Apr, 10,306 by 27 Dec (271 days in): plan 11,137
        v = FbtYear.view(m, at(BNE, 2026, 12, 27, 9, 0), 23_306f, 15_000, BNE);
        check(v.verdict == FbtYear.UNDER && Math.round(v.ahead) == -831, "831 km under the line (got " + Math.round(v.ahead) + ")");
        check(Math.round(v.left) == 4_694, "4,694 km left (got " + Math.round(v.left) + ")");
        check(Math.abs(v.perMonth - 1_503) < 3, "about 1,503 km a month to 31 Mar (got " + v.perMonth + ")");

        // Steady driver right on the line
        FbtYear.State st = new FbtYear.State();
        FbtYear.typed(st, 10_000f, at(BNE, 2026, 6, 1, 9, 0), BNE);
        FbtYear.look(st, at(BNE, 2026, 10, 8, 18, 0), 10_000f + 15_000f * 191 / 365, BNE);
        v = FbtYear.view(st, at(BNE, 2026, 10, 8, 18, 0), Float.NaN, 15_000, BNE);
        check(v.verdict == FbtYear.ON_PLAN, "on the line: On plan");

        // 900 km on day 2: quiet for two weeks, then ahead but not orange
        FbtYear.State lg = new FbtYear.State();
        FbtYear.look(lg, at(BNE, 2027, 4, 1, 8, 0), 30_000f, BNE);
        FbtYear.look(lg, at(BNE, 2027, 4, 2, 20, 0), 30_935f, BNE);
        v = FbtYear.view(lg, at(BNE, 2027, 4, 3, 9, 0), Float.NaN, 15_000, BNE);
        check(v.verdict == FbtYear.QUIET, "day 3 after a road trip: quiet");
        FbtYear.look(lg, at(BNE, 2027, 4, 15, 20, 0), 30_935f + 35 * 13, BNE);
        v = FbtYear.view(lg, at(BNE, 2027, 4, 15, 20, 0), Float.NaN, 15_000, BNE);
        check(v.verdict == FbtYear.AHEAD && !v.attention(), "day 15: ahead, white (" + Math.round(v.ahead) + " km)");

        // Heavy driver: orange once more than a month's km ahead, then over
        FbtYear.State hv = new FbtYear.State();
        FbtYear.typed(hv, 10_000f, at(BNE, 2026, 4, 1, 9, 0), BNE);
        FbtYear.look(hv, at(BNE, 2027, 1, 1, 9, 0), 10_000f + 50 * 276, BNE);
        v = FbtYear.view(hv, at(BNE, 2027, 1, 1, 9, 0), Float.NaN, 15_000, BNE);
        check(v.verdict == FbtYear.AHEAD && v.attention(), "2,000+ km ahead: needs a look");
        FbtYear.look(hv, at(BNE, 2027, 3, 30, 9, 0), 10_000f + 55 * 364, BNE);
        v = FbtYear.view(hv, at(BNE, 2027, 3, 30, 9, 0), Float.NaN, 15_000, BNE);
        check(v.verdict == FbtYear.OVER && v.attention() && v.perMonth == 0f, "past the estimate: Over, nothing a month left");

        // Mid-year start with an estimate: pro-rated from that day
        FbtYear.State pr = new FbtYear.State();
        FbtYear.look(pr, at(BNE, 2026, 10, 1, 9, 0), 20_000f, BNE);
        v = FbtYear.view(pr, at(BNE, 2026, 10, 1, 9, 0), Float.NaN, 15_000, BNE);
        check(Math.abs(v.allowance - 15_000f * 182 / 365) < 1, "from 1 Oct: half a year's km (" + Math.round(v.allowance) + ")");

        // Live odometer beats the last saved read
        v = FbtYear.view(m, at(BNE, 2026, 12, 27, 9, 0), 23_400.4f, 0, BNE);
        check(Math.abs(v.km - 10_400.4f) < 0.1, "live odometer counts on screen");

        // Trips inside the year
        List<Trips.Trip> all = new ArrayList<>();
        Trips.Trip t1 = new Trips.Trip();
        t1.start = at(BNE, 2026, 3, 30, 9, 0);
        Trips.Trip t2 = new Trips.Trip();
        t2.start = at(BNE, 2026, 6, 30, 9, 0);
        all.add(t1);
        all.add(t2);
        v = FbtYear.view(m, at(BNE, 2026, 12, 27, 9, 0), Float.NaN, 0, BNE);
        check(FbtYear.trips(all, v).size() == 1, "only trips from 1 April count");

        String sum = FbtYear.summary(r, FbtYear.view(r, at(BNE, 2027, 4, 2, 9, 0), Float.NaN, 0, BNE), 3, at(BNE, 2027, 4, 2, 9, 0), BNE);
        check(sum.contains("FBT year 2026–27: 13,878 km") && sum.contains("not an official record") && !sum.contains("$"),
                "summary: last year's km, the disclaimer, no dollars");

        System.out.println("FbtYearTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
