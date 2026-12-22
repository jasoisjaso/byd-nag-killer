package au.jaso.naglab;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sealion 5 "keep off at every start" (D63, kosmos5457): the rules, no Android.
 *
 * His car switches everything back on at each start (car report DAPEQT, 21 Dec: after a restart
 * fatigue 1, distraction 1, DMS 0, child presence 1, lane keeping 1, where ZNSN8Y a few minutes
 * earlier had them all read back off). So the app has to do it again every time, the same as on
 * the Sealion 7.
 *
 * It only ever writes what "Try off once" proved on THIS car: the value it read as on, the value
 * it wrote, and the off it then read back, all on the app route. Those come from the test's own
 * log (d50f-test.txt). Anything else, a value his car never showed, no answer, or the car not
 * parked, is left alone.
 */
final class D50fKeepPlan {
    private D50fKeepPlan() {
    }

    /** One switch as Try off once proved it on this car. */
    static final class Proof {
        final String key, set;
        final int on, write, off;

        Proof(String key, String set, int on, int write, int off) {
            this.key = key;
            this.set = set;
            this.on = on;
            this.write = write;
            this.off = off;
        }

        @Override
        public String toString() {
            return key + " on " + on + ", write " + write + ", off " + off;
        }
    }

    // "21:47:21  dms: app route, reads 0, parked, ... writing SETTING_DMS_CONFIG_MODE_SET = 3 (..."
    private static final Pattern TRY = Pattern.compile(
            "^\\d\\d:\\d\\d:\\d\\d  ([a-z]+): app route, reads (\\d{1,3}), parked\\b.*writing ([A-Z0-9_]+) = (\\d{1,3}) \\(");
    // "21:47:21  dms: read back 2 = OFF, it took"
    private static final Pattern BACK = Pattern.compile("^\\d\\d:\\d\\d:\\d\\d  ([a-z]+): read back (\\d{1,3}) = OFF, it took$");

    /** The newest proof per switch key, from the test log. */
    static Map<String, Proof> proofs(String log) {
        Map<String, Proof> out = new LinkedHashMap<>();
        if (log == null) return out;
        Map<String, Proof> pending = new LinkedHashMap<>();
        for (String line : log.split("\n")) {
            Matcher t = TRY.matcher(line);
            if (t.find()) {
                pending.put(t.group(1), new Proof(t.group(1), t.group(3), Integer.parseInt(t.group(2)),
                        Integer.parseInt(t.group(4)), -1));
                continue;
            }
            Matcher b = BACK.matcher(line);
            if (b.find()) {
                Proof p = pending.remove(b.group(1));
                if (p != null) out.put(p.key, new Proof(p.key, p.set, p.on, p.write, Integer.parseInt(b.group(2))));
                continue;
            }
            // any other line about a pending switch (didn't take, refused) ends that try
            int c = line.indexOf(": ");
            if (line.length() > 10 && c > 10) {
                String key = line.substring(10, c);
                if (pending.containsKey(key) && !line.substring(c + 2).startsWith("set(")) pending.remove(key);
            }
        }
        return out;
    }

    static final int OK = 0, WRITE = 1, WAIT = 2, UNKNOWN = 3, UNREAD = 4, GAVE_UP = 5;
    /** Writes that didn't take in one app run before it stops trying that switch. */
    static final int MAX_FAILS = 3;

    /** What to do with one switch. now = its reading (app route), motion = D50fPlan.motion(). */
    static int action(Proof p, int now, String motion, int failures) {
        if (p == null) return UNKNOWN;
        if (now < 0 || now >= 1000) return UNREAD;   // BYD's no-value answers, or none
        if (now == p.off) return OK;
        if (now != p.on) return UNKNOWN;
        if (failures >= MAX_FAILS) return GAVE_UP;
        if (!"parked".equals(motion)) return WAIT;   // parked only, as in the test
        return WRITE;
    }

    /** Look every QUICK_MS for QUICK_FOR_MS after a start or a wake (the car may put them back
     *  a little after it comes on), then every SLOW_MS. */
    static final long QUICK_MS = 5_000L, QUICK_FOR_MS = 3 * 60_000L, SLOW_MS = 60_000L;

    static long delay(long sinceKickMs) {
        return sinceKickMs < QUICK_FOR_MS ? QUICK_MS : SLOW_MS;
    }
}
