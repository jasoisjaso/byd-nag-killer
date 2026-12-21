package au.jaso.naglab;

public class TwelveVoltTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final long MIN = 60_000L, DAY = 24 * 3_600_000L;

    /** A drive of n readings a minute apart, all at volts. */
    static long drive(TwelveVolt t, long at, int n, int volts) {
        for (int i = 0; i < n; i++) t.add(at + i * MIN, volts);
        return at + n * MIN;
    }

    public static void main(String[] a) {
        TwelveVolt t = new TwelveVolt();
        check(t.status(0) == TwelveVolt.NONE && TwelveVolt.key(TwelveVolt.NONE) == null, "no reading: no line");
        long now = 100 * DAY;
        drive(t, now, 20, 13);
        check(t.status(now + DAY) == TwelveVolt.NORMAL && t.lastVolts == 13, "13 while driving: normal (Peter's Shark, meter 13.7 V)");
        drive(t, now + DAY, 20, 14);
        check(t.status(now + 2 * DAY) == TwelveVolt.NORMAL, "14: normal (charging)");

        // 12 for under 2 minutes: nothing
        TwelveVolt b = new TwelveVolt();
        long x = drive(b, now, 2, 12);
        drive(b, x, 10, 13);
        check(b.status(now + DAY) == TwelveVolt.NORMAL && b.lowDrives(now + DAY) == 0, "12 for 2 readings only: not a low drive");

        // one low drive: watch, not a warning
        TwelveVolt c = new TwelveVolt();
        drive(c, now, 5, 12);
        check(c.status(now + DAY) == TwelveVolt.WATCH && !TwelveVolt.warn(TwelveVolt.WATCH), "one low drive: noted, not flagged");
        // the same drive staying low isn't counted twice
        drive(c, now + 5 * MIN, 20, 12);
        check(c.lowDrives(now + DAY) == 1, "a drive counts once, however long it stays low");
        // two more drives on other days: flagged
        drive(c, now + 2 * DAY, 4, 12);
        drive(c, now + 5 * DAY, 4, 12);
        check(c.status(now + 6 * DAY) == TwelveVolt.LOW && TwelveVolt.warn(TwelveVolt.LOW), "3 low drives in 30 days: flagged");
        check(c.status(now + 33 * DAY) == TwelveVolt.WATCH, "after 30 days the oldest ones drop off");
        check(c.status(now + 40 * DAY) == TwelveVolt.NORMAL, "and with none left it's normal again");

        // under 12 V: at once, but not from one odd reading
        TwelveVolt d = new TwelveVolt();
        x = drive(d, now, 1, 11);
        drive(d, x, 10, 13);
        check(d.status(now + DAY) == TwelveVolt.NORMAL, "one reading of 11 between 13s: not flagged");
        drive(d, now + DAY, 2, 11);
        check(d.status(now + DAY + 3 * MIN) == TwelveVolt.VERY, "11 twice in a row: flagged at once");

        TwelveVolt e = new TwelveVolt();
        drive(e, now, 3, 15);
        check(e.status(now + MIN * 4) == TwelveVolt.OVER && TwelveVolt.warn(TwelveVolt.OVER), "15 or more: overcharging flagged");

        // nonsense isn't a reading
        TwelveVolt f = new TwelveVolt();
        f.add(now, 0);
        f.add(now + MIN, -1);
        f.add(now + 2 * MIN, 400);
        check(f.status(now + 3 * MIN) == TwelveVolt.NONE, "0, -1, 400 (the big battery) are not 12 V readings");

        // a gap of more than 10 minutes is a new drive: two readings either side aren't a run
        TwelveVolt g = new TwelveVolt();
        drive(g, now, 2, 12);
        drive(g, now + 30 * MIN, 2, 12);
        check(g.lowDrives(now + DAY) == 0, "readings either side of a park are separate drives");

        // kept across restarts
        TwelveVolt h = TwelveVolt.load(c.save());
        check(h.lowDrives(now + 6 * DAY) == 3 && h.lastVolts == 12 && h.status(now + 6 * DAY) == TwelveVolt.LOW, "saved and loaded");
        check(TwelveVolt.load(null).status(now) == TwelveVolt.NONE && TwelveVolt.load("junk").status(now) == TwelveVolt.NONE
                && TwelveVolt.load("x|1|2|3|").status(now) == TwelveVolt.NONE, "nothing or junk saved: a fresh start");
        check(TwelveVolt.load(d.save()).status(now + DAY + 3 * MIN) == TwelveVolt.VERY, "very low kept too");
        check(t.line(now + DAY).contains("last 14 V") && t.line(now + DAY).contains("low drives in 30 days 0"), "car report line");

        System.out.println(fails == 0 ? "TwelveVoltTest: all passed" : "TwelveVoltTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
