package au.jaso.naglab;

/** WifiJoin (#53, Marcus 21 Dec: "Wi-Fi is enabled but not connected to any network"). */
public class WifiJoinTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) {
        WifiJoin w = new WifiJoin();
        long t = 1_000_000;
        check(w.look(t, false, false) == WifiJoin.NOTHING, "Wi-Fi off: not ours (Keep Wi-Fi handles off)");
        check(w.look(t, true, true) == WifiJoin.NOTHING, "on and joined, nothing switched on by us: say nothing");

        // his case: on, not joined
        check(w.look(t, true, false) == WifiJoin.NOTHING, "just seen unjoined: give Android a moment");
        check(w.look(t + WifiJoin.WAIT_MS - 1, true, false) == WifiJoin.NOTHING, "still inside the wait");
        check(w.look(t + WifiJoin.WAIT_MS, true, false) == WifiJoin.TRY, "unjoined for the wait: ask Android");
        check(w.look(t + WifiJoin.WAIT_MS + 1_000, true, false) == WifiJoin.NOTHING, "not again straight away");
        check(w.look(t + WifiJoin.WAIT_MS + WifiJoin.GAP_MS, true, false) == WifiJoin.TRY, "second try after the gap");
        check(w.look(t + WifiJoin.WAIT_MS + 2 * WifiJoin.GAP_MS, true, false) == WifiJoin.TRY, "third");
        check(w.tries() == WifiJoin.MAX_TRIES, "three tries: " + w.tries());
        check(w.look(t + WifiJoin.WAIT_MS + 3 * WifiJoin.GAP_MS, true, false) == WifiJoin.GAVE_UP, "then give up, said once");
        check(w.look(t + WifiJoin.WAIT_MS + 9 * WifiJoin.GAP_MS, true, false) == WifiJoin.NOTHING, "and quiet after that");
        w.reset();
        check(w.look(t + 10_000_000, true, false) == WifiJoin.NOTHING && w.tries() == 0, "a new drive starts from nothing");

        // joined after we tried: say so, with how long it took
        WifiJoin j = new WifiJoin();
        j.look(t, true, false);
        j.look(t + WifiJoin.WAIT_MS, true, false);
        check(j.look(t + 40_000, true, true) == WifiJoin.JOINED && j.lastJoinMs() == 40_000, "joined after a try: 40 s unjoined");
        check(j.look(t + 41_000, true, true) == WifiJoin.NOTHING, "said once");

        // joined after Keep Wi-Fi switched it on: say so too (the report then shows it worked)
        WifiJoin s = new WifiJoin();
        s.switchedOn(t);
        check(s.look(t + 3_000, true, false) == WifiJoin.NOTHING, "switched on, not joined yet");
        check(s.look(t + 9_000, true, true) == WifiJoin.JOINED && s.lastJoinMs() == 9_000, "joined 9 s after the switch-on");
        WifiJoin s2 = new WifiJoin();
        s2.switchedOn(t);
        check(s2.look(t + 1_000, true, false) == WifiJoin.NOTHING, "counting from the switch-on");
        check(s2.look(t + WifiJoin.WAIT_MS, true, false) == WifiJoin.TRY, "the wait counts from the switch-on");

        // Wi-Fi going off in the middle (the phone took it): start over
        WifiJoin o = new WifiJoin();
        o.look(t, true, false);
        o.look(t + 10_000, false, false);
        check(o.look(t + WifiJoin.WAIT_MS, true, false) == WifiJoin.NOTHING, "off in between: the wait starts again");

        check(WifiJoin.WAIT_MS == 20_000 && WifiJoin.GAP_MS == 60_000 && WifiJoin.MAX_TRIES == 3, "the numbers");
        System.out.println(fails == 0 ? "OK WifiJoinTest" : "FAILED WifiJoinTest " + fails);
        if (fails > 0) System.exit(1);
    }
}
