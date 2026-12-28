package au.jaso.naglab;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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
    /** Writes that didn't take in one start before it stops trying that switch until the next. */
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

    /**
     * Did the car just start? The app often stays running from one drive to the next here, so its
     * own start says nothing (VGR2KE and RXM6HD: up 17 and 21 h). Driver monitoring, fatigue,
     * distraction and child presence stay off all night and all come back on together at a real
     * start; lane keeping comes back every few minutes on the parked car, so it doesn't count.
     */
    static boolean startSign(Proof p, Integer before, int now) {
        return p != null && !"elka".equals(p.key) && before != null && before == p.off && now == p.on;
    }

    // ---------------------------------------------------------------- lane assist (D63)

    /** The lane assist choice, numbered as ADAS_LKS_MODE reads it: Off 0, Warning 1, Prevention 2,
     *  Both 3 (kosmos5457's reports DU3GVC, WZTHFZ, HQ2PNV, AX8TTD). */
    static final int LANE_LEAVE = -1, LANE_OFF = 0, LANE_WARNING = 1, LANE_BOTH = 3;

    /** What Try once (Off, Warning) and Put back (Both) write for a choice: the number the car
     *  reads. kosmos5457's D50F (NCN4M9, N5HDE4) took write 1 as Warning from Both and from
     *  Prevention and kept write 2 as Prevention, so the Sealion 7's "one more" (LaneMode) is not
     *  how a D50F takes it. Warning = 1 is proven there; Off = 0 and Both = 3 are not yet.
     *  Keep off never uses these, only what a try read back (laneProofs). */
    static int laneCandidate(int target) {
        return target == LANE_WARNING ? 1 : target == LANE_BOTH ? 3 : 0;
    }

    // "10:00:03  lane try: from 3, wrote 1, read 0 after 3 s"
    private static final Pattern LANE = Pattern.compile(
            "(?m)^\\d\\d:\\d\\d:\\d\\d  lane try: from ([0-3]), wrote (\\d{1,3}), read ([0-3]) after 3 s$");

    /** choice -> the value a try on this car wrote and then read as that choice. The newest try of
     *  a value wins: one that changed nothing takes its proof back. */
    static Map<Integer, Integer> laneProofs(String log) {
        Map<Integer, Integer> out = new TreeMap<>();
        if (log == null) return out;
        Matcher m = LANE.matcher(log);
        while (m.find()) {
            int from = Integer.parseInt(m.group(1)), wrote = Integer.parseInt(m.group(2)),
                    read = Integer.parseInt(m.group(3));
            // unchanged: it says nothing only when the car already read what the value stands for
            out.entrySet().removeIf(e -> e.getValue() == wrote && (from != read || e.getKey() != from));
            if (from != read && read <= LANE_WARNING) out.put(read, wrote);
        }
        return out;
    }

    /** Every try, oldest first, for the car report. */
    static List<String> laneTries(String log) {
        List<String> out = new ArrayList<>();
        if (log == null) return out;
        Matcher m = Pattern.compile("(?m)^\\d\\d:\\d\\d:\\d\\d  lane try: from (\\d), wrote (\\d+), read (.+) after 3 s$")
                .matcher(log);
        while (m.find()) out.add("from " + m.group(1) + " wrote " + m.group(2) + " read " + m.group(3));
        return out;
    }

    /** Lane assist is only written in P (standing in D is not parked) with no speed reading. */
    static boolean laneParked(int gear, double speedKmh) {
        return gear == D50fPlan.GEAR_P && !(speedKmh > 3);
    }

    /** What Keep off does with lane assist. write = the proven value for target, or null. */
    static int laneAction(int target, Integer write, int now, boolean parked, int failures) {
        if (target != LANE_OFF && target != LANE_WARNING) return OK;
        if (write == null) return UNKNOWN;
        if (now < 0 || now > 3) return UNREAD;
        // Warning only takes the steering away; it never switches warnings back on over Off
        if (now <= target) return OK;
        if (failures >= MAX_FAILS) return GAVE_UP;
        return parked ? WRITE : WAIT;
    }

    /**
     * After MAX_FAILS writes didn't take, when to have another go in the same start. kosmos5457's
     * car refused three in a row at 10:34 on 28 Dec (X4C8WS) and the app then left lane keeping and
     * lane assist on for the rest of that drive, until the next start. 10 minutes, then 20, then
     * 40, and after those three goes it waits for the next start: the app often runs all night on
     * the parked car, which refuses writes then, and writing all night would only cost battery.
     */
    static final long RETRY_FIRST_MS = 10 * 60_000L, RETRY_MAX_MS = 60 * 60_000L;
    static final int MAX_ROUNDS = 3;

    /** rounds = how many times it already went again in this start. */
    static long retryAfter(int rounds) {
        return Math.min(RETRY_FIRST_MS << Math.min(Math.max(rounds, 0), 3), RETRY_MAX_MS);
    }

    static boolean retryDue(Long gaveUpAtMs, long nowMs, int rounds) {
        return gaveUpAtMs != null && rounds < MAX_ROUNDS && nowMs - gaveUpAtMs >= retryAfter(rounds);
    }

    /** Look every QUICK_MS for QUICK_FOR_MS after a start or a wake (the car may put them back
     *  a little after it comes on), then every SLOW_MS. */
    static final long QUICK_MS = 5_000L, QUICK_FOR_MS = 3 * 60_000L, SLOW_MS = 60_000L;

    static long delay(long sinceKickMs) {
        return sinceKickMs < QUICK_FOR_MS ? QUICK_MS : SLOW_MS;
    }
}
