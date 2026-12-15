package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/** The Echo window: the driver's change told from the echo of the app's own write. Run from app/ by test/run.sh. */
public class EchoFilterTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final class Clock implements Scheduler {
        long t = 100_000;
        public long now() { return t; }
        public void after(long delayMs, Runnable r) { throw new UnsupportedOperationException(); }
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> o = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    public static void main(String[] args) {
        Clock c = new Clock();
        EchoFilter f = new EchoFilter(c, 3000);

        check(!f.hasReading(), "no reading to begin with");
        check(!f.driverChanged(m("t", 20)), "the first reading is never a change");
        check(f.hasReading(), "and it is remembered");
        check(!f.driverChanged(m("t", 20)), "the same reading again is not a change");
        check(f.driverChanged(m("t", 22)), "a different reading, no write of ours nearby, is the driver");
        check(!f.driverChanged(m("t", 22)), "and it is only reported once");

        f.noteWrite();
        c.t += 2999;
        check(!f.driverChanged(m("t", 24)), "a different reading inside the window is our own echo");
        check(!f.driverChanged(m("t", 24)), "the echo is still remembered as the last reading");
        c.t += 5000;
        check(f.driverChanged(m("t", 26)), "outside the window the same kind of change is the driver's");

        f.noteWrite();
        c.t += 3000;
        check(f.driverChanged(m("t", 28)), "the window ends at exactly windowMs");
        f.noteWrite(); c.t += 2000; f.noteWrite(); c.t += 2000;
        check(!f.driverChanged(m("t", 30)), "a second write refreshes the window, so a slow write cannot age out its echo");

        EchoFilter late = new EchoFilter(c, 3000);
        check(!late.driverChanged(m("a", 1)), "a filter whose only write is long ago still ignores its first reading");
        EchoFilter seeded = new EchoFilter(c, 3000);
        seeded.seed(m("a", 1));
        seeded.seed(m("a", 2));
        check(!seeded.driverChanged(m("a", 1)), "seed keeps the first reading: a second seed cannot hide a change");
        check(seeded.driverChanged(m("a", 3)), "a seeded filter reports the next different reading");

        EchoFilter wide = new EchoFilter(c, 6000);
        wide.noteWrite(); c.t += 4000;
        check(!wide.driverChanged(m("v", 1)) && !wide.driverChanged(m("v", 2)), "a wider window still holds at 4 s (seat ventilation)");
        EchoFilter narrow = new EchoFilter(c, 3000);
        narrow.seed(m("v", 1)); narrow.noteWrite(); c.t += 4000;
        check(narrow.driverChanged(m("v", 2)), "the same 4 s is past the narrower window (climate)");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
