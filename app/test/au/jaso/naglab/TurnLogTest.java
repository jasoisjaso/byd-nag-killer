package au.jaso.naglab;

public class TurnLogTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final int NONE = Integer.MIN_VALUE;

    public static void main(String[] a) {
        TurnLog t = new TurnLog();
        check(t.line().startsWith("no readings yet"), "nothing read: says so");

        t.record(0, 0, 0, 0, 60);
        check(t.changes() == 0, "the first reading is the start, not a change");
        t.record(200, 0, 0, 0, 60);
        check(t.changes() == 0, "the same again: nothing");
        t.record(400, 1, 0, 1, 62);   // right indicator on
        check(t.changes() == 1, "a change is kept");
        t.record(600, 1, 0, 1, 62);
        t.record(2_400, 0, 0, 0, 63);   // off
        check(t.changes() == 2, "and off again");
        String l = t.line();
        check(l.contains("0.4 s: 1/0/1 at 62 km/h"), "a change says when, the three readings and the speed: " + l);
        check(l.contains("2.4 s: 0/0/0"), "the off is there too: " + l);
        check(l.contains("now 0/0/0"), "and what it reads now: " + l);

        TurnLog none = new TurnLog();
        none.record(0, NONE, NONE, NONE, NONE);
        none.record(200, NONE, NONE, NONE, NONE);
        check(none.line().contains("no answer"), "a car that answers none of them says so: " + none.line());
        none.record(400, NONE, 1, NONE, 10);
        check(none.changes() == 1 && none.line().contains("-/1/-"), "one answering is enough: " + none.line());

        // only the newest MAX are kept, so a long drive can't grow the report
        TurnLog lots = new TurnLog();
        for (int i = 0; i <= TurnLog.MAX * 3; i++) lots.record(i * 1_000L, i % 2, 0, i % 2, 50);
        check(lots.changes() == TurnLog.MAX * 3, "every change counted");
        int shown = lots.line().split("; ").length;
        check(shown <= TurnLog.MAX + 2, "but only the newest kept: " + shown);
        check(lots.line().contains((TurnLog.MAX * 3) + " changes"), "the count says how many there were: " + lots.line());

        if (fails > 0) {
            System.out.println("TurnLogTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("TurnLogTest: all passed");
    }
}
