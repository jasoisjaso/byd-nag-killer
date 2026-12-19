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
        long up = DailyReport.MIN_UP_MS, never = Long.MAX_VALUE;

        check(DailyReport.dayKey(at(bne, 18, 23, 59), bne) == 20261218, "day key 18 Dec");
        check(DailyReport.dayKey(at(bne, 19, 0, 1), bne) == 20261219, "a minute past midnight is the next day");
        check(DailyReport.dayKey(at(bne, 19, 7, 0), ber) == 20261218, "the day is the car's own: 7 am Brisbane is still the 18th in Berlin");

        long until = DailyReport.untilFor(start, bne);
        check(until == at(bne, 25, 0, 0), "on at 6 pm on the 18th: on to the end of the 24th, 7 calendar days");
        int N = DailyReport.PER_DAY, OLD = DailyReport.PER_DAY_OLD;
        long g = DailyReport.GAP_MS;

        // off (never switched on): nothing, ever
        check(!DailyReport.due(0, 0, 0, 0, N, start, bne, up, never, false, true), "off: not sent");
        // on, first one
        check(DailyReport.due(until, 0, 0, 0, N, start + 60_000, bne, up, never, false, true), "on and driving: the first one goes");
        check(!DailyReport.due(until, 0, 0, 0, N, start + 60_000, bne, up, never, false, false), "parked (2:33 am, 7HRZ2E): not sent");
        check(!DailyReport.due(until, 0, 0, 0, N, start + 60_000, bne, up - 1, never, false, true), "not in the first two minutes after a start");
        check(!DailyReport.due(until, 0, 0, 0, N, start + 60_000, bne, up, never, true, true), "not while one is on its way");
        check(!DailyReport.due(until, 0, 0, 0, N, start + 60_000, bne, up, DailyReport.RETRY_MS - 1, false, true), "offline: wait half an hour");

        // driven or charging, seen in the last 5 minutes of this run
        long el = 3_600_000L, w = DailyReport.DRIVEN_MS;
        check(!DailyReport.active(0, 0, el), "never driven or charging this run (parked, or only plugged in): not active");
        check(DailyReport.active(el - w, 0, el) && !DailyReport.active(el - w - 1, 0, el), "driven within 5 minutes: active, then not");
        check(DailyReport.active(0, el - w, el) && !DailyReport.active(0, el - w - 1, el),
                "charging within 5 minutes: active; a charge that ended (plug still in) isn't");

        // booked before sending: a restart straight after (5R3C4U then WDXZWS 3 min later) doesn't send again
        long s1 = at(ber, 18, 12, 56);
        long untilB = DailyReport.untilFor(s1, ber);
        check(!DailyReport.due(untilB, 20261218, 1, s1, N, s1 + 3 * 60_000, ber, up, never, false, true),
                "restarted 3 minutes after one went: not again");
        check(!DailyReport.due(untilB, 20261218, 1, s1, N, s1 + g - 1, ber, up, never, false, true), "less than 2 hours apart: no");
        check(DailyReport.due(untilB, 20261218, 1, s1, N, s1 + g, ber, up, never, false, true), "2 hours later, still driving: the 2nd");
        check(!DailyReport.due(untilB, 20261218, N, s1, N, s1 + 4 * g, ber, up, never, false, true), "4 today: no more");
        check(DailyReport.due(untilB, 20261218, N, at(ber, 18, 22, 0), N, at(ber, 19, 0, 30), ber, up, never, false, true),
                "after midnight the count starts again (2 hours after the last)");
        check(DailyReport.sentToday(20261218, 3, at(ber, 19, 8, 0), ber) == 0 && DailyReport.sentToday(20261218, 3, at(ber, 18, 23, 0), ber) == 3,
                "sent today counts today only");
        // said yes to once a day (exp2/exp3)
        check(!DailyReport.due(until, 20261218, 1, start, OLD, at(bne, 18, 23, 0), bne, up, never, false, true), "once a day: once a day");
        check(DailyReport.due(until, 20261218, 1, start, OLD, at(bne, 19, 8, 0), bne, up, never, false, true), "once a day: next morning");

        // the week is over: switched itself off
        check(DailyReport.due(until, 0, 0, 0, N, until - 60_000, bne, up, never, false, true), "the last minute of day 7 still counts");
        check(!DailyReport.due(until, 0, 0, 0, N, until, bne, up, never, false, true), "after 7 days: off by itself");
        check(!DailyReport.on(until, until + 1) && DailyReport.on(until, start), "on() follows the week");

        // calendar days: C869PF (1:50 am on the 19th, on since 6 pm on the 18th) said day 1
        check(DailyReport.dayOf(start, start, bne) == 1 && DailyReport.dayOf(start, at(bne, 18, 23, 59), bne) == 1
                && DailyReport.dayOf(start, at(bne, 19, 1, 50), bne) == 2 && DailyReport.dayOf(start, at(bne, 21, 20, 0), bne) == 4
                && DailyReport.dayOf(start, at(bne, 24, 23, 0), bne) == 7 && DailyReport.dayOf(start, start + 30 * DailyReport.DAY_MS, bne) == 7,
                "day by date: 1, 1, 2 after midnight, 4, 7, never more than 7");

        // asked once, on test builds only
        check(DailyReport.ask("0.10.18-exp2", false), "test build: asked");
        check(!DailyReport.ask("0.10.18-exp2", true), "asked once only");
        check(!DailyReport.ask("0.10.18", false), "normal release: never asked");

        String id = DailyReport.newId(new Random(7));
        check(id.matches("[A-HJKMNP-Z2-9]{6}"), "tester id: six letters like a report code (" + id + ")");

        String rep = "Nag Killer car report\napp      0.10.18-exp2 (89)\n";
        String marked = DailyReport.mark(rep, DailyReport.line("ABC234", start, start + DailyReport.DAY_MS + 5, bne, 3));
        check(marked.startsWith("Nag Killer car report\nsent by  daily report, day 2 of 7, no. 3 today, tester ABC234\napp "),
                "the line goes under the first line, which the collector checks");

        String codes = "";
        for (int i = 10; i < 40; i++) codes = DailyReport.addCode(codes, "CODE" + i);
        check(codes.split(",").length == 28 && codes.startsWith("CODE12") && "CODE39".equals(DailyReport.lastCode(codes)),
                "the last 28 codes (a week at 4 a day) are kept, newest last");
        check(DailyReport.lastCode("") == null && DailyReport.lastCode(null) == null, "no codes yet");

        System.out.println(fails == 0 ? "DailyReportTest OK" : "DailyReportTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
