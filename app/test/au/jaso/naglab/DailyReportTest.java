package au.jaso.naglab;

import java.util.Calendar;
import java.util.Random;
import java.util.TimeZone;

public class DailyReportTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static long at(TimeZone tz, int d, int h, int m) {
        Calendar c = Calendar.getInstance(tz);
        c.clear();
        c.set(2026, 11, d, h, m, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] a) {
        TimeZone bne = TimeZone.getTimeZone("Australia/Brisbane"), ber = TimeZone.getTimeZone("Europe/Berlin");
        long start = at(bne, 18, 18, 0);
        long until = start + DailyReport.DAYS * DailyReport.DAY_MS;
        long up = DailyReport.MIN_UP_MS, never = Long.MAX_VALUE;

        check(DailyReport.dayKey(at(bne, 18, 23, 59), bne) == 20261218, "day key 18 Dec");
        check(DailyReport.dayKey(at(bne, 19, 0, 1), bne) == 20261219, "a minute past midnight is the next day");
        check(DailyReport.dayKey(at(bne, 19, 7, 0), ber) == 20261218, "the day is the car's own: 7 am Brisbane is still the 18th in Berlin");

        // off (never switched on): nothing, ever
        check(!DailyReport.due(0, 0, start, bne, up, never, false), "off: not sent");
        // on, first day
        check(DailyReport.due(until, 0, start + 60_000, bne, up, never, false), "on: the first one goes");
        check(!DailyReport.due(until, 0, start + 60_000, bne, up - 1, never, false), "not in the first two minutes after a start");
        check(!DailyReport.due(until, 0, start + 60_000, bne, up, never, true), "not while one is on its way");
        check(!DailyReport.due(until, 0, start + 60_000, bne, up, DailyReport.RETRY_MS - 1, false), "offline: wait half an hour");
        check(!DailyReport.due(until, 20261218, at(bne, 18, 22, 0), bne, up, never, false), "one a day: not twice on the 18th");
        check(DailyReport.due(until, 20261218, at(bne, 19, 8, 0), bne, up, never, false), "the next morning: the next one");
        // the week is over: switched itself off
        check(DailyReport.due(until, 20261224, until - 60_000, bne, up, never, false), "the last minute of day 7 still counts");
        check(!DailyReport.due(until, 20261224, until, bne, up, never, false), "after 7 days: off by itself");
        check(!DailyReport.on(until, until + 1) && DailyReport.on(until, start), "on() follows the week");

        check(DailyReport.dayOf(start, start) == 1 && DailyReport.dayOf(start, start + 3 * DailyReport.DAY_MS + 5) == 4
                && DailyReport.dayOf(start, start + 30 * DailyReport.DAY_MS) == 7, "day 1, day 4, never more than 7");

        // asked once, on test builds only
        check(DailyReport.ask("0.10.18-exp2", false), "test build: asked");
        check(!DailyReport.ask("0.10.18-exp2", true), "asked once only");
        check(!DailyReport.ask("0.10.18", false), "normal release: never asked");

        String id = DailyReport.newId(new Random(7));
        check(id.matches("[A-HJKMNP-Z2-9]{6}"), "tester id: six letters like a report code (" + id + ")");

        String rep = "Nag Killer car report\napp      0.10.18-exp2 (89)\n";
        String marked = DailyReport.mark(rep, DailyReport.line("ABC234", start, start + DailyReport.DAY_MS + 5));
        check(marked.startsWith("Nag Killer car report\nsent by  daily report, day 2 of 7, tester ABC234\napp "),
                "the line goes under the first line, which the collector checks");

        String codes = "";
        for (int i = 0; i < 9; i++) codes = DailyReport.addCode(codes, "CODE0" + i);
        check(codes.split(",").length == 7 && codes.startsWith("CODE02") && "CODE08".equals(DailyReport.lastCode(codes)),
                "the last 7 codes are kept, newest last");
        check(DailyReport.lastCode("") == null && DailyReport.lastCode(null) == null, "no codes yet");

        System.out.println(fails == 0 ? "DailyReportTest OK" : "DailyReportTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
