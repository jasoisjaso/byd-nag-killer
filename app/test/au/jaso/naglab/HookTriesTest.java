package au.jaso.naglab;

/** How often the app may ask for its accessibility service (HookTries). */
public final class HookTriesTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    /** Android's list and its service, looked at every 100 ms like dashLoop. Android reads the
     *  list a moment after a change, so it only sees how the list stands between two looks. */
    private static final class Car {
        final HookTries h = new HookTries();
        long now;
        boolean on = true, listed, seen, crashed, connected;
        /** How long a connection lasts (0 = never connects), and whether dropping takes it out. */
        long upMs = Long.MAX_VALUE, upAt;
        int asks, writes;

        void run(long seconds) {
            for (long end = now + seconds * 1000; now < end; now += 100) {
                // the car is off: NagService.carOff arms the next start again at each look
                if (!on && now % 2_000 == 0) h.reset();
                if (connected && now - upAt >= upMs) {
                    connected = false;
                    listed = false;
                }
                if (connected) {
                    h.connected(now - upAt);
                    continue;
                }
                int s = h.step(now, on, listed);
                if (s == HookTries.PUT_IN) {
                    asks++;
                    if (!listed) writes++;
                    listed = true;
                } else if (s == HookTries.TAKE_OUT) {
                    if (listed) writes++;
                    listed = false;
                }
                if (listed != seen) {
                    seen = listed;
                    if (!listed) crashed = false;                       // out of the list: forgotten
                }
                if (listed && !crashed && upMs > 0) {
                    connected = true;
                    upAt = now;
                }
                if (!listed) seen = false;
            }
        }
    }

    public static void main(String[] a) {
        check(HookTries.wait(0) == 0 && HookTries.wait(1) == 10_000 && HookTries.wait(2) == 20_000 && HookTries.wait(3) == 40_000,
                "the wait doubles from 10 s");
        check(HookTries.wait(7) == 600_000 && HookTries.wait(500) == 600_000, "10 minutes at the most");

        HookTries h = new HookTries();
        check(h.step(5, true, false) == HookTries.PUT_IN && h.step(9_000, true, false) == HookTries.NOTHING
                && h.step(10_005, true, false) == HookTries.PUT_IN && h.step(20_005, true, false) == HookTries.NOTHING
                && h.step(30_005, true, false) == HookTries.PUT_IN, "asked at once, then after 10 s, then 20 s");
        h.reset();
        check(h.step(30_100, true, false) == HookTries.PUT_IN && h.tries() == 1, "a car start or a tap on the switch asks at once");

        int night = 10 * 3600;
        Car c = new Car();
        c.upMs = 0;
        c.run(night);
        check(c.asks == HookTries.MOST, "never connects: given up after " + HookTries.MOST + " (" + c.asks + ")");
        c = new Car();
        c.upMs = 3_000;
        c.run(night);
        check(c.asks == HookTries.MOST, "car on, connects and drops for hours: " + HookTries.MOST + " asks (" + c.asks + ")");

        // HVP5CZ, 28 Dec: the car went off at 18:00, and from 18:06 on the service connected and
        // dropped in three spells while the screen was awake. The car stays off till 8:59.
        c = new Car();
        c.on = false;
        c.upMs = 3_000;
        c.run(night);
        check(c.asks == 0 && c.writes == 0, "car off all evening: Android's list is left alone (" + c.asks + " asks, " + c.writes + " writes)");
        c.on = true;
        c.upMs = Long.MAX_VALUE;
        c.run(1);
        check(c.connected && c.asks == 1, "the car starts in the morning: asked for at once, and it's there");

        // in the list but not connected (the app's process died): only out, a wait, and in brings it back
        c = new Car();
        c.listed = c.seen = c.crashed = true;
        c.run(60);
        check(c.connected, "in the list but dead: Android sees it go out and come back, and connects it");
        check(c.asks == 2, "  on the second ask (" + c.asks + ")");
        h = new HookTries();
        h.step(0, true, true);
        check(h.step(10_000, true, true) == HookTries.TAKE_OUT && h.step(11_900, true, false) == HookTries.NOTHING
                && h.step(12_000, true, false) == HookTries.PUT_IN, "out, then in " + HookTries.GAP_MS + " ms later");
        h = new HookTries();
        h.step(0, true, true);
        h.step(10_000, true, true);
        h.reset();                         // the switch went off in between, and on again
        check(h.step(10_100, true, false) == HookTries.PUT_IN && h.tries() == 1, "a tap in that gap starts over");

        h = new HookTries();
        for (int i = 0; i < 4; i++) h.step(i * 1_000_000L, true, false);
        h.connected(HookTries.STEADY_MS - 1);
        check(h.step(3_000_000L + 79_000, true, false) == HookTries.NOTHING, "a short connection keeps the long wait");
        h.connected(HookTries.STEADY_MS);
        check(h.step(3_000_000L + 79_000, true, false) == HookTries.PUT_IN, "five steady minutes: the next drop is asked about at once");

        System.out.println("HookTriesTest: " + (failed == 0 ? "all passed" : failed + " FAILED"));
        if (failed > 0) System.exit(1);
    }
}
