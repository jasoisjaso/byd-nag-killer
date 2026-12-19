package au.jaso.naglab;

import java.util.Calendar;
import java.util.Random;
import java.util.TimeZone;

/**
 * Daily car report: for owners who help test (discussion #57, @Grugly84). Off unless the owner
 * turns it on; then the same report as About > Car report > Send it goes to the collector up to
 * PER_DAY times a day, only while the car is being driven, at least GAP_MS apart, until the end
 * of the 7th day, and the switch turns itself off. Each run gets a random tester id so the
 * week's reports can be read together; it says nothing about the car or the owner.
 *
 * A send is booked (count and time saved, synchronously) BEFORE it goes, and handed back if it
 * couldn't go: exp2 saved "done" only after the send, in the background, so a car that stopped
 * the app straight after sent again at the next start (C869PF + 7HRZ2E, 5R3C4U + WDXZWS, 18 Dec).
 *
 * Owners who said yes to "once a day" (exp2, exp3: no KEY_PER_DAY saved) stay at one a day
 * until they switch it on again under the new words.
 *
 * Pure: no Android, unit-tested (DailyReportTest). ShareClient does the sending.
 */
final class DailyReport {
    private DailyReport() {
    }

    static final int DAYS = 7;
    /** At most this many a day; with GAP_MS a commute gives 2, a day out 3 or 4. */
    static final int PER_DAY = 4;
    /** What someone who said yes to the first wording (once a day) gets. */
    static final int PER_DAY_OLD = 1;
    static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** Between two reports, so they show different parts of the day, not the same drive. */
    static final long GAP_MS = 2 * 60 * 60_000L;
    /** Not straight after a start: the car's readings settle and a short hop can be over. */
    static final long MIN_UP_MS = 2 * 60_000L;
    /** The car was offline (no mobile data, no Wi-Fi): try again this much later. */
    static final long RETRY_MS = 30 * 60_000L;
    /** "Being driven": in D or R or moving within this long. Not parked overnight with the
     *  screen awake (7HRZ2E went at 2:33 am from a parked car). */
    static final long DRIVEN_MS = 5 * 60_000L;

    static final String KEY_UNTIL = "daily_until", KEY_START = "daily_start", KEY_DAY = "daily_day",
            KEY_ID = "daily_id", KEY_ASKED = "daily_asked", KEY_CODES = "daily_codes",
            KEY_COUNT = "daily_count", KEY_LAST = "daily_last", KEY_PER_DAY = "daily_per_day";

    /** The calendar day of a moment where the car is, as 20261218. */
    static int dayKey(long wall, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(wall);
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH);
    }

    /** Midnight at the end of the 7th calendar day, day 1 being the day it's switched on. */
    static long untilFor(long start, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(start);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, DAYS);
        return c.getTimeInMillis();
    }

    /** Switched on and the week not over. */
    static boolean on(long until, long now) {
        return now < until;
    }

    /** Being driven or charging right now: seen in D or R or moving, or seen charging, within
     *  DRIVEN_MS (both as elapsedRealtime, 0 = not seen this run). Charging, not just plugged
     *  in: a car left on the plug after its charge is parked, and a parked car sends nothing. */
    static boolean active(long drivenAt, long chargingAt, long up) {
        return (drivenAt != 0 && up - drivenAt <= DRIVEN_MS) || (chargingAt != 0 && up - chargingAt <= DRIVEN_MS);
    }

    /** Reports already sent today (the count is for lastDay only). */
    static int sentToday(int lastDay, int count, long now, TimeZone tz) {
        return dayKey(now, tz) == lastDay ? count : 0;
    }

    /** Time to send one: on, being driven, fewer than perDay today, GAP_MS since the last, the
     *  app up a couple of minutes, nothing on its way, and not straight after a try that
     *  couldn't reach the collector. */
    static boolean due(long until, int lastDay, int count, long lastSent, int perDay, long now, TimeZone tz,
                       long upMs, long sinceTry, boolean busy, boolean driven) {
        return on(until, now) && driven && !busy && upMs >= MIN_UP_MS && sinceTry >= RETRY_MS
                && sentToday(lastDay, count, now, tz) < perDay && now - lastSent >= GAP_MS;
    }

    /** Ask once, on test builds only (a version with a "-": 0.10.18-exp2): the people who
     *  chose test builds are the ones who said they'd help. */
    static boolean ask(String versionName, boolean asked) {
        return !asked && versionName != null && versionName.contains("-");
    }

    /** Which calendar day of the week this is, 1 to DAYS (the day it was switched on is 1). */
    static int dayOf(long start, long now, TimeZone tz) {
        Calendar a = Calendar.getInstance(tz), b = Calendar.getInstance(tz);
        a.setTimeInMillis(start);
        b.setTimeInMillis(now);
        int d = 1;
        while (d <= DAYS && (a.get(Calendar.YEAR) != b.get(Calendar.YEAR)
                || a.get(Calendar.DAY_OF_YEAR) != b.get(Calendar.DAY_OF_YEAR)) && a.before(b)) {
            a.add(Calendar.DAY_OF_MONTH, 1);
            d++;
        }
        return Math.max(1, Math.min(DAYS, d));
    }

    /** Same letters as the collector's codes: no 0/O, 1/I/L. */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    static String newId(Random r) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(LETTERS.charAt(r.nextInt(LETTERS.length())));
        return sb.toString();
    }

    /** The line that goes under the report's first line, so the week's reports can be found. */
    static String line(String id, long start, long now, TimeZone tz, int nth) {
        return "sent by  daily report, day " + dayOf(start, now, tz) + " of " + DAYS + ", no. " + nth
                + " today, tester " + id;
    }

    /** The report with that line put in under its first line (the collector wants the first
     *  line to stay "Nag Killer car report"). */
    static String mark(String report, String line) {
        int nl = report.indexOf('\n');
        return nl < 0 ? report + "\n" + line + "\n" : report.substring(0, nl + 1) + line + "\n" + report.substring(nl + 1);
    }

    /** The codes sent, newest last, the last DAYS * PER_DAY kept: "ABC234,DEF567". */
    static String addCode(String codes, String code) {
        String all = codes == null || codes.isEmpty() ? code : codes + "," + code;
        String[] p = all.split(",");
        int keep = DAYS * PER_DAY;
        if (p.length <= keep) return all;
        StringBuilder sb = new StringBuilder();
        for (int i = p.length - keep; i < p.length; i++) sb.append(sb.length() > 0 ? "," : "").append(p[i]);
        return sb.toString();
    }

    static String lastCode(String codes) {
        if (codes == null || codes.isEmpty()) return null;
        int c = codes.lastIndexOf(',');
        return c < 0 ? codes : codes.substring(c + 1);
    }
}
