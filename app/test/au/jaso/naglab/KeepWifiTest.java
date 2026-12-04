package au.jaso.naglab;

public final class KeepWifiTest {
    private static int fails;

    public static void main(String[] a) {
        KeepWifi k = new KeepWifi();
        long t = 1_000_000L;
        check(k.next(t) == KeepWifi.GO, "first time Wi-Fi goes off: switch it on");
        k.switchedOn(t);
        check(k.next(t + 5_000) == 10_000, "off again 5 s later: look again when the 15 s is up, don't drop it");
        check(k.next(t + 15_000) == KeepWifi.GO, "15 s on: go");

        // The car keeps switching it off: four goes inside ten minutes, then leave it.
        k.switchedOn(t + 20_000);
        k.switchedOn(t + 40_000);
        check(k.next(t + 60_000) == KeepWifi.GO, "fourth time off: still trying");
        k.switchedOn(t + 60_000);
        check(k.next(t + 80_000) == KeepWifi.GIVE_UP, "off again after four switch-ons in ten minutes: give up");
        check(k.next(t + 60 * 60_000L) == KeepWifi.GIVE_UP, "and it stays given up for the drive");
        k.reset();
        check(k.next(t + 61 * 60_000L) == KeepWifi.GO, "the next car start begins again");

        // Spread out over a long drive it never gives up.
        KeepWifi slow = new KeepWifi();
        boolean ok = true;
        for (int i = 0; i < 20; i++) {
            long now = t + i * 4 * 60_000L;   // every four minutes
            ok &= slow.next(now) == KeepWifi.GO;
            slow.switchedOn(now);
        }
        check(ok, "an off every few minutes is switched back on each time");

        check(KeepWifi.phoneLinked("mResumedActivity: ActivityRecord{1 u0 com.ts.carplay.app/.ui.display.view.CarPlayDisplayActivity t5}", ""),
                "CarPlay on the screen counts as a phone connected");
        check(KeepWifi.phoneLinked("mResumedActivity: ActivityRecord{1 u0 com.byd.launcher/.Home t1}",
                "9: p2p-wlan0-0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500"), "so does a phone link that's up");
        check(!KeepWifi.phoneLinked("mResumedActivity: ActivityRecord{1 u0 com.byd.launcher/.Home t1}", " \n"),
                "no phone: Wi-Fi that's off is left off");
        check(!KeepWifi.phoneLinked(null, null), "no answers: left off");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("KeepWifiTest: all passed");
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
