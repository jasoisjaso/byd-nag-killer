package au.jaso.naglab;

public final class AdbKeepTest {
    private static int fails;

    public static void main(String[] a) {
        long t = 5_000_000L;
        AdbKeep k = new AdbKeep();

        check(k.decide(false, 0, true, t) == AdbKeep.NONE, "switched off in About: never writes");
        check(k.decide(true, 1, true, t) == AdbKeep.NONE, "debugging already on: no write");
        check(k.decide(true, null, true, t) == AdbKeep.UNREADABLE, "can't read the setting: leave it alone");
        check(k.decide(true, 0, false, t) == AdbKeep.NO_PERMISSION, "off and no grant: say so, no write");
        check(k.decide(true, 0, true, t) == AdbKeep.WRITE, "off with the grant: switch it back on");
        k.wrote(t);
        long w = k.decide(true, 0, true, t + 1000);
        check(w > 0 && w <= AdbKeep.MIN_GAP_MS, "off again a second later: wait, don't spin (" + w + ")");
        check(k.decide(true, 0, true, t + AdbKeep.MIN_GAP_MS) == AdbKeep.WRITE, "after the gap: write again");

        // A car that switches it off every 6 s: five writes, then one try per BACKOFF_MS.
        AdbKeep f = new AdbKeep();
        long now = t;
        for (int i = 0; i < AdbKeep.MAX_IN_WINDOW; i++) {
            check(f.decide(true, 0, true, now) == AdbKeep.WRITE, "fight write " + (i + 1));
            f.wrote(now);
            now += 6_000;
        }
        check(f.fighting(now), "the car keeps switching it off: noticed");
        long back = f.decide(true, 0, true, now);
        check(back > AdbKeep.MIN_GAP_MS && back <= AdbKeep.BACKOFF_MS, "then it backs off (" + back + ")");
        long later = now - 6_000 + AdbKeep.BACKOFF_MS;
        check(f.decide(true, 0, true, later) == AdbKeep.WRITE, "one more try after the back-off");
        f.wrote(later);
        long n2 = later + 6_000;
        int quick = 0;
        while (f.decide(true, 0, true, n2) == AdbKeep.WRITE && quick < 10) {
            f.wrote(n2);
            quick++;
            n2 += 6_000;
        }
        check(quick == AdbKeep.MAX_IN_WINDOW - 1, "still fighting: a few more tries, then backs off again (" + quick + ")");
        check(f.decide(true, 0, true, n2) > AdbKeep.MIN_GAP_MS, "worst case: " + AdbKeep.MAX_IN_WINDOW + " writes per " + AdbKeep.BACKOFF_MS / 60_000 + " min");

        // Writes spread out over hours never back off.
        AdbKeep s = new AdbKeep();
        boolean all = true;
        for (int i = 0; i < 20; i++) {
            long at = t + i * 3_600_000L;
            all &= s.decide(true, 0, true, at) == AdbKeep.WRITE;
            s.wrote(at);
        }
        check(all, "once an hour (e.g. after every restart): written every time");

        check(AdbKeep.grant("au.jaso.naglab").equals("pm grant au.jaso.naglab android.permission.WRITE_SECURE_SETTINGS"), "grant line");
        check(HelperScript.grants("au.jaso.naglab").contains(AdbKeep.grant("au.jaso.naglab")), "helper start grants it");
        check(HelperScript.detachedInstall("pm install -r x", "l", "x", "au.jaso.naglab").contains(AdbKeep.grant("au.jaso.naglab")),
                "in-app update grants it after installing (the old build didn't ask for it)");

        if (fails > 0) {
            System.out.println("AdbKeepTest: " + fails + " FAIL");
            System.exit(1);
        }
        System.out.println("AdbKeepTest: all PASS");
    }

    private static void check(boolean ok, String what) {
        if (!ok) fails++;
        System.out.println((ok ? "PASS " : "FAIL ") + what);
    }
}
