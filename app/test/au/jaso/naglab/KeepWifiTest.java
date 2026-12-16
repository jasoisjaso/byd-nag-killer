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

        // #54: the phone had Wi-Fi off; when it goes, Wi-Fi comes back after the settle time.
        KeepWifi d = new KeepWifi();
        check(d.decide(t, true) == KeepWifi.GO, "off with a phone: switch on (as before)");
        d.switchedOn(t);
        d.switchedOn(t + 20_000);
        d.switchedOn(t + 40_000);
        d.switchedOn(t + 60_000);
        check(d.decide(t + 80_000, true) == KeepWifi.POLL_MS, "given up during the session: keep watching, don't switch on");
        check(d.gaveUp(), "and it says it gave up");
        check(d.decide(t + 95_000, false) == KeepWifi.SETTLE_MS, "phone gone: wait the settle time first");
        check(d.decide(t + 100_000, true) == KeepWifi.POLL_MS, "phone back inside the settle time: still waiting");
        check(d.decide(t + 115_000, false) == KeepWifi.SETTLE_MS, "gone again: the settle time starts again");
        check(d.decide(t + 125_000, false) == KeepWifi.RESTORE, "gone for the settle time: switch Wi-Fi back on");
        check(d.decide(t + 140_000, false) == KeepWifi.POLL_MS, "off again afterwards with no phone: just look, owe nothing");

        KeepWifi m = new KeepWifi();
        check(m.decide(t, false) == KeepWifi.POLL_MS, "off with no phone: look for one for a while");
        check(m.decide(t + KeepWifi.LOOK_MS, false) == KeepWifi.IDLE, "no phone for two minutes: switched off by hand, leave it");
        m.wifiOn();
        check(m.decide(t + 10 * 60_000L, false) == KeepWifi.POLL_MS, "a later off starts the look again");

        KeepWifi late = new KeepWifi();
        check(late.decide(t, false) == KeepWifi.POLL_MS, "car switched Wi-Fi off just before the phone showed");
        check(late.decide(t + 15_000, true) == KeepWifi.GO, "phone shows a moment later: switch on");
        late.switchedOn(t + 15_000);
        late.wifiOn();
        check(late.decide(t + 60 * 60_000L, false) == KeepWifi.POLL_MS, "Wi-Fi was seen on since: nothing owed after");

        KeepWifi r = new KeepWifi();
        r.decide(t, true);
        r.reset();
        check(r.decide(t + 1_000, false) == KeepWifi.POLL_MS, "car off clears what was owed");

        check(KeepWifi.LINKS.contains("ss -tn state established") && !KeepWifi.LINKS.contains("ip neigh")
                        && !KeepWifi.LINKS.contains("ip link"),
                "phones are found from open connections (neighbours linger 30 min, ip link is refused on the car)");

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
