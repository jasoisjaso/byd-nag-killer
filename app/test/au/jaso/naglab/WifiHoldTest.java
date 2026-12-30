package au.jaso.naglab;

/** Wi-Fi left alone while a phone is moved (WifiHold), on the times in steadyau's reports. */
public final class WifiHoldTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failed++;
    }

    public static void main(String[] a) {
        long t = 1_000_000L;
        WifiHold w = new WifiHold();
        check(w.left(t) == 0, "no phone moved: Wi-Fi as always");
        w.hold(t);
        check(w.left(t + 3_000) > 0, "DC64DU: joining a network 3 s after the ask waits");
        check(w.left(t + 15_000) > 0, "TDAD4D: switching Wi-Fi on 15 s after the ask waits");
        // move the clock on until it must have stopped, and past it
        long s = t;
        while (w.left(s) > 0 && s < t + 600_000) s += 1_000;
        check(s == t + 75_000, "over by itself after 75 s (" + (s - t) / 1000 + ")");
        check(w.left(t + 3_600_000L) == 0, "and stays over");
        w.hold(t);
        w.hold(t + 50_000);
        check(w.left(t + 80_000) == 45_000, "asked again on the way: counted from the last ask");
        w.reset();
        check(w.left(t + 51_000) == 0, "car off: nothing left for the next start");
        System.out.println("WifiHoldTest: " + (failed == 0 ? "all passed" : failed + " FAILED"));
        if (failed > 0) System.exit(1);
    }
}
