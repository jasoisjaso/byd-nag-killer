package au.jaso.naglab;

/** When the home screen's cards step aside (HomeCards, #116). */
public final class HomeCardsTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    public static void main(String[] a) {
        String home = "launcher", us = "au.jaso.naglab";
        HomeCards c = new HomeCards();
        check(c.look(home, home) && !c.look(home, home), "news only when it changes");
        check(!c.hidden(true, false, false, 5_000), "home screen in front: shown");
        check(c.look("maps", home) && c.hidden(true, false, false, 5_100), "an app in front: gone at that look");
        check(!c.hidden(false, false, false, 5_100), "a mini window that isn't home only stays");
        c.look(home, home);
        check(!c.hidden(true, false, false, 5_200), "home again: back at that look");
        check(c.hidden(true, false, true, 5_300) && !c.hidden(true, false, false, 5_301), "BYD's panel: away while it's down, back at once");

        // out of Nag Killer to the home screen: still ours in front, then home
        c.look(us, home);
        check(c.hidden(true, true, false, 6_000) && c.hidden(true, false, false, 6_050), "our own page: away");
        c.look(home, home);
        check(!c.hidden(true, false, false, 6_300), "home seen in front: no second's wait");
        // not home only, or nobody can say what's in front: the second stays, so it doesn't flash
        check(c.hidden(false, true, false, 7_000) && c.hidden(false, false, false, 7_900) && !c.hidden(false, false, false, 8_000), "not home only: a second after our pages");
        c.look(null, home);
        check(c.hidden(true, true, false, 9_000) && c.hidden(true, false, false, 9_900) && !c.hidden(true, false, false, 10_000), "can't tell what's in front: shown, after that second");

        check(c.next(20_000) == 300, "looks three times a second");
        c.touched(20_000);
        long t = 20_000;
        int quick = 0;
        while (c.next(t) == 100 && t < 100_000) {
            t += 100;
            quick++;
        }
        check(quick == 20 && c.next(3_600_000) == 300, "a touch: ten times a second for 2 s, then it stops by itself (" + quick + ")");
        System.out.println("HomeCardsTest: " + (failed == 0 ? "all passed" : failed + " FAILED"));
        if (failed > 0) System.exit(1);
    }
}
