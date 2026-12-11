package au.jaso.naglab;

public final class KeepOffTriesTest {
    private static int fails;

    public static void main(String[] a) {
        long t = 1_000_000L;
        KeepOffTries k = new KeepOffTries();

        check(k.mayWrite("lane", t), "first time: write");
        boolean paused = false;
        long last = t + KeepOffTries.TRIES * 10_000L;
        for (int i = 1; i < KeepOffTries.TRIES; i++) paused |= k.wrote("lane", t + i * 10_000L);
        check(!paused && k.mayWrite("lane", last), "writes that didn't take, one short of the limit: still writing");
        check(k.wrote("lane", last), "the last one in a row starts a pause");
        check(!k.mayWrite("lane", last + 1000), "paused: no write");
        check(k.paused("lane", last + 1000), "and it says so");
        check(k.mayWrite("chime", last + 1000), "other nags are not held up");
        check(KeepOffTries.TRIES * 10_000L >= 120_000 && KeepOffTries.PAUSE_MS <= 60_000,
                "at least 2 minutes of trying at the 10 s poll, and never more than a minute between tries");
        long after = last + KeepOffTries.PAUSE_MS;
        check(k.mayWrite("lane", after), "after the pause: tried again");
        check(!k.paused("lane", after), "no longer paused");
        check(!k.wrote("lane", after), "and counting starts from one again");

        // Writes that take never pause, however many there are.
        KeepOffTries ok = new KeepOffTries();
        boolean any = false;
        for (int i = 0; i < 50; i++) {
            any |= ok.wrote("dms", t + i * 1000L);
            ok.readOff("dms");
        }
        check(!any && ok.mayWrite("dms", t + 60_000), "BYD switching it back on again and again: switched off every time");

        // Car off: everything starts fresh.
        KeepOffTries r = new KeepOffTries();
        for (int i = 0; i < KeepOffTries.TRIES; i++) r.wrote("aeb", t);
        check(!r.mayWrite("aeb", t + 1000), "paused before the car went off");
        r.reset();
        check(r.mayWrite("aeb", t + 2000), "next start: written again");

        System.out.println(fails == 0 ? "KeepOffTriesTest: all passed" : "KeepOffTriesTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }
}
