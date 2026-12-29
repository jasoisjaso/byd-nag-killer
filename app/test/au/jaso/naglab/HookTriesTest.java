package au.jaso.naglab;

/** How often the app may ask for its accessibility service (HookTries). */
public final class HookTriesTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    /** Asks in this many seconds, looking every 100 ms like dashLoop. The service connects right
     *  after each ask and stays upMs (0 = never connects). */
    private static int asks(HookTries h, long from, long seconds, long upMs) {
        int asks = 0;
        long upAt = -1;
        for (long t = from; t < from + seconds * 1000; t += 100) {
            if (upAt >= 0 && t - upAt >= upMs) upAt = -1;
            if (upAt >= 0) h.connected(t - upAt);
            else if (h.ask(t) > 0) {
                asks++;
                if (upMs > 0) upAt = t;
            }
        }
        return asks;
    }

    public static void main(String[] a) {
        check(HookTries.wait(0) == 0 && HookTries.wait(1) == 10_000 && HookTries.wait(2) == 20_000 && HookTries.wait(3) == 40_000,
                "the wait doubles from 10 s");
        check(HookTries.wait(7) == 600_000 && HookTries.wait(500) == 600_000, "10 minutes at the most");

        HookTries h = new HookTries();
        check(h.ask(5) == 1 && h.ask(9_000) == 0 && h.ask(10_005) == 2 && h.ask(20_005) == 0 && h.ask(30_005) == 3,
                "asked at once, then after 10 s, then 20 s");
        h.reset();
        check(h.ask(30_100) == 1, "a car start or a tap on the switch asks at once");

        int night = 10 * 3600;
        check(asks(new HookTries(), 0, night, 0) == HookTries.MOST, "never connects: given up after " + HookTries.MOST);
        check(asks(new HookTries(), 0, night, 3_000) == HookTries.MOST, "connects and drops all night (28 Dec): " + HookTries.MOST + " asks, not one every 10 s");

        h = new HookTries();
        for (int i = 0; i < 4; i++) h.ask(i * 1_000_000L);
        h.connected(HookTries.STEADY_MS - 1);
        check(h.ask(3_000_000L + 79_000) == 0, "a short connection keeps the long wait");
        h.connected(HookTries.STEADY_MS);
        check(h.ask(3_000_000L + 79_000) == 1, "five steady minutes: the next drop is asked about at once");

        System.out.println("HookTriesTest: " + (failed == 0 ? "all passed" : failed + " FAILED"));
        if (failed > 0) System.exit(1);
    }
}
