package au.jaso.naglab;

import java.util.Calendar;
import java.util.Random;
import java.util.TimeZone;

/**
 * Daily car report: for owners who help test (discussion #57, @Grugly84). Off unless the owner
 * turns it on; then the same report as About > Car report > Send it goes to the collector once
 * a day, for 7 days, and the switch turns itself off. Each run gets a random tester id so the
 * week's reports can be read together; it says nothing about the car or the owner.
 * Pure: no Android, unit-tested (DailyReportTest). ShareClient does the sending.
 */
final class DailyReport {
    private DailyReport() {
    }

    static final int DAYS = 7;
    static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** Not straight after a start: the car's readings settle and a short hop can be over. */
    static final long MIN_UP_MS = 2 * 60_000L;
    /** The car was offline (no mobile data, no Wi-Fi): try again this much later. */
    static final long RETRY_MS = 30 * 60_000L;

    static final String KEY_UNTIL = "daily_until", KEY_START = "daily_start", KEY_DAY = "daily_day",
            KEY_ID = "daily_id", KEY_ASKED = "daily_asked", KEY_CODES = "daily_codes";

    /** The calendar day of a moment where the car is, as 20261218. */
    static int dayKey(long wall, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(wall);
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    /** Switched on and the week not over. */
    static boolean on(long until, long now) {
        return now < until;
    }

    /** Time to send today's: on, none sent yet today, the app up a couple of minutes, nothing
     *  on its way, and not straight after a try that couldn't reach the collector. */
    static boolean due(long until, int lastDay, long now, TimeZone tz, long upMs, long sinceTry, boolean busy) {
        return on(until, now) && dayKey(now, tz) != lastDay && upMs >= MIN_UP_MS && sinceTry >= RETRY_MS && !busy;
    }

    /** Ask once, on test builds only (a version with a "-": 0.10.18-exp2): the people who
     *  chose test builds are the ones who said they'd help. */
    static boolean ask(String versionName, boolean asked) {
        return !asked && versionName != null && versionName.contains("-");
    }

    /** Which day of the week this is, 1 to DAYS. */
    static int dayOf(long start, long now) {
        long d = (now - start) / DAY_MS + 1;
        return (int) Math.max(1, Math.min(DAYS, d));
    }

    /** Same letters as the collector's codes: no 0/O, 1/I/L. */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    static String newId(Random r) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(LETTERS.charAt(r.nextInt(LETTERS.length())));
        return sb.toString();
    }

    /** The line that goes under the report's first line, so the week's reports can be found. */
    static String line(String id, long start, long now) {
        return "sent by  daily report, day " + dayOf(start, now) + " of " + DAYS + ", tester " + id;
    }

    /** The report with that line put in under its first line (the collector wants the first
     *  line to stay "Nag Killer car report"). */
    static String mark(String report, String line) {
        int nl = report.indexOf('\n');
        return nl < 0 ? report + "\n" + line + "\n" : report.substring(0, nl + 1) + line + "\n" + report.substring(nl + 1);
    }

    /** The codes sent, newest last, the last DAYS kept: "ABC234,DEF567". */
    static String addCode(String codes, String code) {
        String all = codes == null || codes.isEmpty() ? code : codes + "," + code;
        String[] p = all.split(",");
        if (p.length <= DAYS) return all;
        StringBuilder sb = new StringBuilder();
        for (int i = p.length - DAYS; i < p.length; i++) sb.append(sb.length() > 0 ? "," : "").append(p[i]);
        return sb.toString();
    }

    static String lastCode(String codes) {
        if (codes == null || codes.isEmpty()) return null;
        int c = codes.lastIndexOf(',');
        return c < 0 ? codes : codes.substring(c + 1);
    }
}
