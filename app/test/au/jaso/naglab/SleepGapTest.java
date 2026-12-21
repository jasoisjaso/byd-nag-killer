package au.jaso.naglab;

public final class SleepGapTest {
    private static int fails;

    public static void main(String[] a) {
        long el = 5_000_000L, up = 4_000_000L;
        SleepGap g = new SleepGap(el, up);
        check(g.look(el + 60_000, up + 60_000) == 0, "awake a minute: no sleep");
        check(g.line(el).startsWith("none"), "report: none seen");
        check(g.look(el + 75_000, up + 70_000) == 0, "a 5 s hiccup is not a sleep");
        long night = 10 * 3_600_000L;
        long s = g.look(el + 80_000 + night, up + 75_000);
        check(s == night, "slept 10 h with the app running: 10 h (" + s + ")");
        check(g.look(el + 82_000 + night, up + 77_000) == 0, "the next look after waking: nothing new");
        String line = g.line(el + 82_000 + night);
        check(line.startsWith("1x") && line.contains("10 h 0 min") && line.contains("woke 2 s ago"), "report line: " + line);
        check(g.look(el + 100_000 + night + 1_800_000L, up + 95_000) == 1_800_000L, "a 30 min stop is seen too");
        check(g.line(el + 100_000 + night + 1_800_000L).startsWith("2x, longest 10 h"), "longest kept");
        check(SleepGap.span(90_000).equals("90 s") && SleepGap.span(600_000).equals("10 min")
                && SleepGap.span(7_500_000).equals("2 h 5 min"), "spans read well");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SleepGapTest: all passed");
    }

    private static void check(boolean ok, String what) {
        if (ok) {
            System.out.println("PASS " + what);
        } else {
            fails++;
            System.out.println("FAIL " + what);
        }
    }
}
