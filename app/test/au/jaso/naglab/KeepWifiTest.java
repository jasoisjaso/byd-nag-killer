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
        check(d.decide(t + 140_000, false) == KeepWifi.QUICK_MS, "off again afterwards with no phone: just look, owe nothing");

        KeepWifi m = new KeepWifi();
        check(m.decide(t, false) == KeepWifi.QUICK_MS, "off with no phone: look for one for a while");
        check(m.decide(t + 10_000, false) == KeepWifi.QUICK_MS, "still early in the look: every 3 s");
        check(m.decide(t + KeepWifi.QUICK_FOR_MS, false) == KeepWifi.POLL_MS, "after 30 s of looking: every 15 s");
        check(m.decide(t + KeepWifi.LOOK_MS, false) == KeepWifi.IDLE, "no phone for two minutes: switched off by hand, leave it");
        m.wifiOn();
        check(m.decide(t + 10 * 60_000L, false) == KeepWifi.QUICK_MS, "a later off starts the look again");

        KeepWifi late = new KeepWifi();
        check(late.decide(t, false) == KeepWifi.QUICK_MS, "car switched Wi-Fi off just before the phone showed");
        check(late.decide(t + 15_000, true) == KeepWifi.GO, "phone shows a moment later: switch on");
        late.switchedOn(t + 15_000);
        late.wifiOn();
        check(late.decide(t + 60 * 60_000L, false) == KeepWifi.QUICK_MS, "Wi-Fi was seen on since: nothing owed after");

        KeepWifi r = new KeepWifi();
        r.decide(t, true);
        r.reset();
        check(r.decide(t + 1_000, false) == KeepWifi.QUICK_MS, "car off clears what was owed");

        // #53 (Marcus, 21 Dec): Android Auto's Wi-Fi only failed after a night parked.
        KeepWifi st = new KeepWifi();
        st.decide(t, false);
        check(st.decide(t + KeepWifi.LOOK_MS, false) == KeepWifi.IDLE, "a look with no phone ends");
        check(st.decide(t + 10 * 3_600_000L, false) == KeepWifi.QUICK_MS,
                "next morning's off is a fresh look, even with no 'Wi-Fi on' seen in between");

        KeepWifi gu = new KeepWifi();
        for (int i = 0; i < 4; i++) gu.switchedOn(t + i * 20_000L);
        check(gu.decide(t + 90_000, true) == KeepWifi.POLL_MS && gu.gaveUp(), "gave up last drive");
        check(gu.state(t + 90_000).contains("gave up"), "the car report line says it gave up");
        gu.reset();   // what a wake from a night asleep does now
        check(gu.decide(t + 10 * 3_600_000L, true) == KeepWifi.GO, "after the wake: phone connected, switch on");

        KeepWifi nu = new KeepWifi();
        check(nu.nudge(t, false) == KeepWifi.QUIET, "minute check, no phone, nothing owed: quiet");
        check(nu.state(t).indexOf("looking") < 0, "and no 2-minute look was started by it");
        check(nu.nudge(t + 60_000, true) == KeepWifi.GO, "minute check finds Android Auto with Wi-Fi already off: switch on");
        nu.switchedOn(t + 60_000);
        check(nu.nudge(t + 120_000, false) == KeepWifi.SETTLE_MS, "minute check after the phone left: settle first");
        check(nu.nudge(t + 130_000, false) == KeepWifi.RESTORE, "then Wi-Fi back on");
        check(nu.nudge(t + 190_000, false) == KeepWifi.QUIET, "and quiet after that");

        check(!KeepWifi.PROBE.contains("ip neigh"), "never the neighbour table (keeps a phone 30 min)");
        check(!KeepWifi.PROBE.contains("head"), "the connection list is never cut short (CarPlay's come last)");

        String home = "mResumedActivity: ActivityRecord{1 u0 com.byd.launcher/.Home t1}";
        String header = "Recv-Q Send-Q Local Address:Port Peer Address:Port Process\n";
        String addr = "#addr\n1: lo    inet 127.0.0.1/8 scope host lo\n"
                + "14: wlan1    inet 192.168.43.1/24 brd 192.168.43.255 scope global wlan1\n";
        String linkUp = "#link\n14: wlan1: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc mq state UP mode DEFAULT\n";

        // The owner's car, CarPlay on (measured 16 Dec): 3 connections over fe80, ip link refused.
        String carplay = "#ss\n" + header
                + "0 0 [fe80::1c4f:12ff:fe00:1%wlan1]:7000 [fe80::b5:5c74:52d5:f97d%wlan1]:50122\n"
                + "0 0 [fe80::1c4f:12ff:fe00:1%wlan1]:5001 [fe80::b5:5c74:52d5:f97d%wlan1]:50123\n"
                + "0 0 127.0.0.1:5555 127.0.0.1:40211\n"
                + addr + "#link\nCannot open netlink socket: Permission denied\n";
        KeepWifi.Look l = KeepWifi.look(carplay);
        check(l.ssWorks && l.conns == 2 && l.phone(), "CarPlay: 2 phone connections (our own debugging one doesn't count)");
        check(!KeepWifi.look("#ss\n" + header + "0 0 127.0.0.1:5555 127.0.0.1:40211\n" + addr + linkUp).phone(),
                "CarPlay ended: no phone, even with the hotspot still up");

        // Android Auto: on the hotspot's IPv4, port 5288.
        check(KeepWifi.look("#ss\n" + header + "0 0 192.168.43.1:41822 192.168.43.120:5288\n" + addr).phone(),
                "Android Auto over the hotspot");
        check(KeepWifi.look("#ss\n" + header + "0 0 10.0.0.1:5288 10.0.0.2:33000\n#addr\n#link\n").phone(),
                "Android Auto on a network we don't know, found by its port");
        check(KeepWifi.look("#ss\n" + header + "0 0 [::ffff:192.168.43.1]:40112 [::ffff:192.168.43.120]:39000\n" + addr).phone(),
                "a Java app's connection, written [::ffff:192.168.43.x] (what 0.10.14 missed)");
        // Real lines from the owner's car, no phone: QNX/vt3 links, the debugging link on wlan0.
        String real = "#ss\n" + header + "Cannot open netlink socket: Permission denied\n"
                + "0      0      192.168.118.1:51946              192.168.118.2:30040\n"
                + "0      0       172.16.5.102:57226               172.16.5.101:28887\n"
                + "0      0       [::ffff:172.20.10.4]:5555                [::ffff:172.20.10.2]:60769\n"
                + "0      5         [::ffff:192.168.118.1]:25535                 [::ffff:192.168.118.2]:65529\n"
                + "#addr\n4: vt3    inet 192.168.118.1/24 scope global vt3\\       valid_lft forever\n"
                + "19: wlan0    inet 172.20.10.4/28 brd 172.20.10.15 scope global wlan0\\       valid_lft forever\n"
                + "20: wlan1    inet 192.168.43.1/24 brd 192.168.43.255 scope global wlan1\\       valid_lft forever\n#link\n";
        l = KeepWifi.look(real);
        check(l.ssWorks && l.conns == 0 && !l.phone() && l.nets.size() == 1, "owner's car, no phone: nothing counted, hotspot wlan1 only");

        // #54 regression: a car where ss can't be read. Back to 0.10.13's rule, the link being up.
        String noSs = "#ss\n/system/bin/sh: ss: inaccessible or not found\n" + addr + linkUp;
        l = KeepWifi.look(noSs);
        check(!l.ssWorks && l.linkUp && l.phone(), "ss unreadable: a hotspot/p2p link up means a phone (as 0.10.13)");
        check(KeepWifi.look("#ss\n\n#addr\n#link\n9: p2p-wlan0-0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500\n").phone(),
                "ss gave nothing at all: Wi-Fi Direct link up counts");
        check(!KeepWifi.look("#ss\n\n#addr\n#link\n14: wlan1: <BROADCAST,MULTICAST> mtu 1500 state DOWN\n").phone(),
                "ss unreadable and the links down: no phone");
        check(!KeepWifi.look("#ss\n\n#addr\n#link\n3: wlan0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500\n").phone(),
                "wlan0 up is the car's own Wi-Fi, not a phone");
        check(l.toString().contains("unreadable") && l.toString().contains("wlan1"), "the summary says what it saw");

        check(KeepWifi.phoneLinked("mResumedActivity: ActivityRecord{1 u0 com.ts.carplay.app/.ui.display.view.CarPlayDisplayActivity t5}",
                KeepWifi.look("")), "CarPlay on the screen counts as a phone connected");
        check(!KeepWifi.phoneLinked(home, KeepWifi.look("#ss\n" + header + addr)), "no phone: Wi-Fi that's off is left off");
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
