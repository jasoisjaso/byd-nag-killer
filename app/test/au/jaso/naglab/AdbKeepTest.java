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
        // ...and that is the one try: the car switches it off again, and the next is a whole
        // back-off away (review 25 Dec: four more went straight through, 35 writes in 65 min)
        long again = f.decide(true, 0, true, later + 6_000);
        check(again > AdbKeep.BACKOFF_MS - 7_000 && again <= AdbKeep.BACKOFF_MS, "still fighting: one try per back-off, not a burst (" + again + ")");
        check(f.fighting(later + 6_000), "...and still counted as fighting");
        // a car that switches it off the moment it's switched on, for 65 minutes: five quick
        // writes, then one every 10 minutes
        AdbKeep stubborn = new AdbKeep();
        long clock = t;
        int writes = 0;
        while (clock < t + 65 * 60_000L) {
            long d = stubborn.decide(true, 0, true, clock);
            if (d == AdbKeep.WRITE) {
                stubborn.wrote(clock);
                writes++;
                clock += 1;   // off again at once: the next look is the observer's
            } else {
                clock += d;
            }
        }
        check(writes == AdbKeep.MAX_IN_WINDOW + 6, "65 minutes of a car that fights: " + AdbKeep.MAX_IN_WINDOW + " writes, then one per 10 min (" + writes + ")");
        // The fight is over once a write has held for the whole window: the next time the car
        // switches it off (its next screen restart) it's written at once, with a fresh count
        long held = later + AdbKeep.WINDOW_MS;
        check(f.decide(true, 1, true, later + 60_000) == AdbKeep.NONE && f.fighting(later + 60_000), "on for a minute after a write: not yet over");
        check(f.decide(true, 1, true, held) == AdbKeep.NONE && !f.fighting(held), "on for the whole window after a write: the fight is over");
        check(f.decide(true, 0, true, held + 1_000) == AdbKeep.WRITE, "...and the next time it goes off it's switched back at once");
        f.wrote(held + 1_000);
        check(f.decide(true, 0, true, held + 1_000 + AdbKeep.MIN_GAP_MS) == AdbKeep.WRITE && !f.fighting(held + 7_000), "...counting from one again");

        // Unknown is not off: only a plain 0 is written over. Any other value (Android writes 0
        // or 1) is a reading this can't make sense of, and it leaves the setting alone.
        AdbKeep u = new AdbKeep();
        check(u.decide(true, 2, true, t) == AdbKeep.UNREADABLE && u.decide(true, -1, true, t) == AdbKeep.UNREADABLE
                && u.decide(true, Integer.MIN_VALUE, true, t) == AdbKeep.UNREADABLE, "a value that is neither 0 nor 1: left alone, never written over");
        check(u.decide(true, 2, false, t) == AdbKeep.UNREADABLE, "...and not called \"no permission\" either");

        // What a write says in the event log, by what the setting read straight after it
        check(AdbKeep.wroteEvent(1).equals("debugging switched back on"), "write read back as on (" + AdbKeep.wroteEvent(1) + ")");
        check(AdbKeep.wroteEvent(0).equals("debugging: tried to switch it back on, still reads off"), "write that didn't stick says so (" + AdbKeep.wroteEvent(0) + ")");
        check(AdbKeep.wroteEvent(null).equals("debugging: tried to switch it back on, can't read it now"), "write with no reading after says so (" + AdbKeep.wroteEvent(null) + ")");
        check(AdbKeep.reads(1).equals("on") && AdbKeep.reads(0).equals("off") && AdbKeep.reads(null).equals("?") && AdbKeep.reads(2).equals("? (2)"),
                "the car report's word for the setting: on, off, or ? for anything else");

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
