package au.jaso.naglab;

import android.content.Context;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Sealion 5 "Keep off at every start" (D63, kosmos5457). Off by default; he turns it on from the
 * Sealion 5 test page. Rules in D50fKeepPlan. Every switch it keeps off is one Try off once
 * switched off and read back off on HIS car, with the same values; nothing else is ever written.
 * Writes only while parked, and reads back each one. Everything it does goes into the test log
 * (lines start "keep: ", so they never count as a proof themselves).
 *
 * Runs on its own thread while the service runs: every 5 s for 3 minutes after the app starts
 * (BYD stops the app at car off, so a start is a fresh process), the screen comes on or the
 * head unit wakes, then once a minute.
 */
final class D50fKeep {
    private D50fKeep() {
    }

    static final String KEY = "d50f_keep_off";
    /** NagService.PREFS (not referenced, so the D50F tests don't pull the whole service in). */
    static final String PREFS = "naglab";

    static boolean on(Context c) {
        return D50fTest.here() && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false);
    }

    static void set(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply();
        D50fTest.log(c, "keep: Keep off at every start " + (on ? "ON" : "OFF"));
        if (on) start(c);
    }

    static final String LANE_KEY = "d50f_lane";

    /** The lane assist choice: D50fKeepPlan.LANE_LEAVE (none), LANE_OFF or LANE_WARNING. */
    static int lane(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(LANE_KEY, D50fKeepPlan.LANE_LEAVE);
    }

    static void setLane(Context c, int target) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(LANE_KEY, target).apply();
        D50fTest.log(c, "keep: lane choice " + choiceName(target));
        kick();
    }

    static String choiceName(int target) {
        return target == D50fKeepPlan.LANE_OFF ? "Off" : target == D50fKeepPlan.LANE_WARNING ? "Warning only" : "none";
    }

    /** What Try once proved for lane assist on this car: choice -> write value. */
    static Map<Integer, Integer> laneProofs(Context c) {
        return D50fKeepPlan.laneProofs(D50fTest.read(D50fTest.file(c, D50fTest.LOG)));
    }

    /** What Try off once proved on this car, from the test log. */
    static Map<String, D50fKeepPlan.Proof> proofs(Context c) {
        return D50fKeepPlan.proofs(D50fTest.read(D50fTest.file(c, D50fTest.LOG)));
    }

    private static Thread thread;
    private static volatile long kickAt;
    static volatile String status = "not started";

    /** A start, the screen coming on or a wake: look quickly again for a while. */
    static void kick() {
        kickAt = SystemClock.elapsedRealtime();
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    private static volatile boolean carStarted;

    /** The car's own boot message, which it sends at each start even with the app still running:
     *  what it gave up on overnight gets a fresh go. */
    static void carStarted() {
        carStarted = true;
        kick();
    }

    /** Switch key -> when it stopped trying in this start, and how many times it went again since
     *  (D50fKeepPlan.retryDue). Only the keep thread touches these. */
    private static final Map<String, Long> GAVE_UP_AT = new HashMap<>();
    private static final Map<String, Integer> ROUNDS = new HashMap<>();

    /** Tests: a fresh app run. */
    static void forgetRetries() {
        GAVE_UP_AT.clear();
        ROUNDS.clear();
    }

    /** A new start: forget the tries that didn't take on the parked car (D63, VGR2KE, RXM6HD). */
    private static void freshStart(Context c, Map<String, Integer> fails, Set<String> said, String why) {
        if (!fails.isEmpty()) D50fTest.log(c, "keep: new start (" + why + "): trying again, had not taken: " + fails);
        fails.clear();
        said.clear();
        forgetRetries();
    }

    /** Writes that didn't take for key in this start. */
    private static int fails(Map<String, Integer> fails, String key) {
        Integer f = fails.get(key);
        return f == null ? 0 : f;
    }

    /** It stopped on key and the car still shows it on: time for another go in the same start
     *  (D50fKeepPlan.retryDue; X4C8WS: stopped at 10:34 and left on for the rest of the drive)?
     *  If so, clears what it said and failed, so the next writes count from 0. */
    private static boolean retryNow(Context c, String key, Map<String, Integer> fails, Set<String> said) {
        long now = SystemClock.elapsedRealtime();
        Long at = GAVE_UP_AT.get(key);
        if (at == null) {
            GAVE_UP_AT.put(key, now);   // stopped before this was kept (or in a test): count from now
            return false;
        }
        int r = ROUNDS.containsKey(key) ? ROUNDS.get(key) : 0;
        if (!D50fKeepPlan.retryDue(at, now, r)) return false;
        D50fTest.log(c, "keep: " + key + ": " + (now - at) / 60_000 + " min since it stopped: trying again in the same start");
        fails.remove(key);
        GAVE_UP_AT.remove(key);
        ROUNDS.put(key, r + 1);
        String lane = "lane".equals(key) ? "lane " : null;
        said.removeIf(x -> lane != null ? x.startsWith(lane) : x.endsWith(" " + key) || x.startsWith("wait " + key + " "));
        return true;
    }

    /** ": another go in 10 min or at the next start" */
    private static String nextGo(String key) {
        int r = ROUNDS.containsKey(key) ? ROUNDS.get(key) : 0;
        if (r >= D50fKeepPlan.MAX_ROUNDS) return " until the next start";
        return ": another go in " + D50fKeepPlan.retryAfter(r) / 60_000 + " min or at the next start";
    }

    private static void failed(String key, Map<String, Integer> fails, int f) {
        fails.put(key, f + 1);
        if (f + 1 >= D50fKeepPlan.MAX_FAILS) GAVE_UP_AT.put(key, SystemClock.elapsedRealtime());
    }

    static synchronized void start(Context base) {
        final Context c = base.getApplicationContext();
        if (!on(c) || (thread != null && thread.isAlive())) return;
        kickAt = SystemClock.elapsedRealtime();
        thread = new Thread(() -> {
            forgetRetries();   // this run's fails start empty, so do its retries
            Map<String, Integer> fails = new HashMap<>();
            Set<String> said = new HashSet<>();
            Map<String, Integer> last = new HashMap<>();
            long started = SystemClock.elapsedRealtime();
            while (on(c)) {
                try {
                    pass(c, fails, said, last, started);
                } catch (InterruptedException e) {
                    // kicked in the middle: look again now
                    continue;
                } catch (Throwable t) {
                    status = "stopped once: " + t;
                    if (said.add("err " + t.getClass().getName())) D50fTest.log(c, "keep: " + t);
                }
                try {
                    Thread.sleep(D50fKeepPlan.delay(SystemClock.elapsedRealtime() - kickAt));
                } catch (InterruptedException ignored) {
                    // kicked: look now
                }
            }
            status = "off";
        }, "d50f-keep");
        thread.setDaemon(true);
        thread.start();
    }

    static void pass(Context c, Map<String, Integer> fails, Set<String> said, Map<String, Integer> last, long started)
            throws InterruptedException {
        Map<String, D50fKeepPlan.Proof> proofs = proofs(c);
        int target = lane(c);
        if (proofs.isEmpty() && target == D50fKeepPlan.LANE_LEAVE) {
            status = "nothing proven yet (run Try off once)";
            return;
        }
        synchronized (D50fTest.class) {
            if (D50fTest.busy) return;   // a test is running: leave the car to it
            D50fTest.busy = true;
        }
        try {
            D50fCar car = new D50fCar(c, "app");
            int gear = car.gear();
            String motion = D50fPlan.motion(gear, car.speed());
            if (gear == D50fPlan.GEAR_P) last.put("gear", gear);
            if (carStarted) {
                carStarted = false;
                freshStart(c, fails, said, "boot message");
            }
            long t = (SystemClock.elapsedRealtime() - started) / 1000;
            StringBuilder st = new StringBuilder();
            String lane = "";
            if (target != D50fKeepPlan.LANE_LEAVE) {
                // Lane assist goes first: it is only written in P, the others whenever the car stands
                // still. Last in line, it came 6 s into the start, after he had left P, and stayed on
                // for that whole drive (E8TT4H, 23:45). The signs of a new start are read before it,
                // so a lane assist given up on overnight gets its fresh go in this same look.
                for (D50fPlan.Sw s : D50fPlan.ALL) {
                    D50fKeepPlan.Proof p = proof(proofs, s);
                    if (p != null) look(c, car, s, p, fails, said, last, t, motion);
                }
                lane = keepLane(c, car, target, fails, said, last, t);
                motion = D50fPlan.motion(car.gear(), car.speed());   // a try takes up to 3 s
            }
            for (D50fPlan.Sw s : D50fPlan.ALL) {
                D50fKeepPlan.Proof p = proof(proofs, s);
                if (p == null) continue;
                int now = look(c, car, s, p, fails, said, last, t, motion);
                int f = fails(fails, s.key);
                int a = D50fKeepPlan.action(p, now, motion, f);
                if (a == D50fKeepPlan.GAVE_UP && retryNow(c, s.key, fails, said)) {
                    f = 0;
                    a = D50fKeepPlan.action(p, now, motion, f);
                }
                st.append(s.key).append('=').append(D50fPlan.show(now)).append(' ');
                if (a == D50fKeepPlan.WAIT) {
                    if (said.add("wait " + s.key + " " + motion)) {
                        D50fTest.log(c, "keep: " + s.key + ": on (reads " + now + "), " + motion + ": waiting until parked");
                    }
                } else if (a == D50fKeepPlan.UNKNOWN) {
                    if (said.add("unknown " + s.key + " " + now)) {
                        D50fTest.log(c, "keep: " + s.key + ": reads " + now + ", not the on (" + p.on + ") or off (" + p.off
                                + ") this car showed: left alone");
                    }
                } else if (a == D50fKeepPlan.GAVE_UP) {
                    if (said.add("gave up " + s.key)) {
                        D50fTest.log(c, "keep: " + s.key + ": " + D50fKeepPlan.MAX_FAILS + " writes didn't take, stopped" + nextGo(s.key));
                    }
                } else if (a == D50fKeepPlan.WRITE) {
                    String w = car.write(s.group, s.set, p.write);
                    int after = readBack(car, s.group, s.status, p.off, 6000);
                    if (after == p.on || after == p.off) last.put(s.key, after);
                    boolean ok = after == p.off;
                    if (!ok) failed(s.key, fails, f);
                    D50fTest.log(c, "keep: " + s.key + ": reads " + now + ", app up " + t + " s, parked, wrote " + s.set + " = " + p.write
                            + " (" + w + "), reads " + D50fPlan.show(after) + (ok ? ": kept OFF" : ": didn't take"));
                    Thread.sleep(300);   // BYD's own page spaces writes to one group
                }
            }
            st.append(lane);
            // did the switches make it before the car drove off? Otherwise a report can't tell (NVQC2M)
            gear = car.gear();
            if (gear >= 1 && gear <= 10) {
                Integer was = last.put("gear", gear);
                if (was != null && was == D50fPlan.GEAR_P && gear != D50fPlan.GEAR_P) {
                    StringBuilder left = new StringBuilder();   // as last read, after any write of this look
                    for (D50fPlan.Sw s : D50fPlan.ALL) if (last.containsKey(s.key)) left.append(' ').append(s.key).append('=').append(last.get(s.key));
                    if (last.containsKey("lane")) left.append(" lane=").append(D50fPlan.show(last.get("lane")));
                    D50fTest.log(c, "keep: the car is out of P (gear " + gear + "), app up " + (SystemClock.elapsedRealtime() - started) / 1000 + " s:" + left);
                }
            }
            status = "on, last look app up " + t + " s: " + st.toString().trim();
        } finally {
            D50fTest.busy = false;
        }
    }

    /** Reads a switch until it says want, for up to ms. A kick in the meantime waits until it's
     *  done, so a write is always read back and logged, then has the car looked at again. */
    private static int readBack(D50fCar car, String group, String status, int want, long ms) {
        boolean kicked = false;
        int after = D50fPlan.UNREAD;
        long until = D50fCar.now() + ms;
        while (D50fCar.now() < until) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                kicked = true;
                continue;
            }
            after = car.read(group, status);
            if (after == want) break;
        }
        if (kicked) Thread.currentThread().interrupt();
        return after;
    }

    /** What Try off once proved for s, if it was with the command used now; else null. */
    private static D50fKeepPlan.Proof proof(Map<String, D50fKeepPlan.Proof> proofs, D50fPlan.Sw s) {
        D50fKeepPlan.Proof p = proofs.get(s.key);
        return p == null || !p.set.equals(s.set) ? null : p;
    }

    /** Reads one switch, says so when the car put it back on, and takes that as a new start where it
     *  is one. Each change counts once, however often it is read: last holds what was read before. */
    private static int look(Context c, D50fCar car, D50fPlan.Sw s, D50fKeepPlan.Proof p, Map<String, Integer> fails,
                            Set<String> said, Map<String, Integer> last, long t, String motion) {
        int now = car.read(s.group, s.status);
        Integer before = last.get(s.key);
        if (now == p.on || now == p.off) last.put(s.key, now);   // no answer = still the last one it gave
        if (D50fKeepPlan.startSign(p, before, now)) freshStart(c, fails, said, s.key + " back on");
        if (before != null && before == p.off && now == p.on) {
            D50fTest.log(c, "keep: " + s.key + ": the car put it back on (reads " + now + "), app up " + t + " s, " + motion);
        }
        return now;
    }

    /** The lane assist choice, with the value a Try once on this car proved. Only in P, read back. */
    private static String keepLane(Context c, D50fCar car, int target, Map<String, Integer> fails, Set<String> said,
                                   Map<String, Integer> last, long t) throws InterruptedException {
        int now = car.read("Adas", D50fTest.LANE_STATUS);
        Integer before = last.put("lane", now);
        if (before != null && before >= 0 && before <= target && now > target && now <= 3) {
            D50fTest.log(c, "keep: lane: the car put it back (reads " + now + "), app up " + t + " s");
        }
        Integer write = laneProofs(c).get(target);
        int f = fails(fails, "lane");
        boolean parked = D50fKeepPlan.laneParked(car.gear(), car.speed());
        int a = D50fKeepPlan.laneAction(target, write, now, parked, f);
        if (a == D50fKeepPlan.GAVE_UP && retryNow(c, "lane", fails, said)) {
            f = 0;
            a = D50fKeepPlan.laneAction(target, write, now, parked, f);
        }
        if (a == D50fKeepPlan.UNKNOWN) {
            if (said.add("lane unknown " + target)) {
                D50fTest.log(c, "keep: lane: no Try once on this car proved " + choiceName(target) + ": left alone");
            }
        } else if (a == D50fKeepPlan.WAIT) {
            if (said.add("lane wait")) D50fTest.log(c, "keep: lane: reads " + now + ", waiting until parked in P");
        } else if (a == D50fKeepPlan.GAVE_UP) {
            if (said.add("lane gave up")) {
                D50fTest.log(c, "keep: lane: " + D50fKeepPlan.MAX_FAILS + " writes didn't take, stopped" + nextGo("lane"));
            }
        } else if (a == D50fKeepPlan.WRITE) {
            String w = car.write("Adas", D50fTest.LANE_SET, write);
            int after = readBack(car, "Adas", D50fTest.LANE_STATUS, target, 3000);
            last.put("lane", after);
            boolean ok = after == target;
            if (!ok) failed("lane", fails, f);
            D50fTest.log(c, "keep: lane: reads " + now + ", app up " + t + " s, parked, wrote " + D50fTest.LANE_SET + " = "
                    + write + " (" + w + "), reads " + D50fPlan.show(after) + (ok ? ": kept " + choiceName(target) : ": didn't take"));
        }
        return "lane=" + D50fPlan.show(now);
    }

    /** Lines for the car report. */
    static String report(Context c) {
        StringBuilder sb = new StringBuilder("keep off at every start: ").append(on(c) ? "ON" : "off").append('\n');
        Map<String, D50fKeepPlan.Proof> p = proofs(c);
        sb.append("  proven on this car by Try off once: ").append(p.isEmpty() ? "none" : p.values().toString()).append('\n');
        sb.append("  status: ").append(status).append('\n');
        String log = D50fTest.read(D50fTest.file(c, D50fTest.LOG));
        java.util.List<String> tries = D50fKeepPlan.laneTries(log);
        StringBuilder proven = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : D50fKeepPlan.laneProofs(log).entrySet()) {
            if (proven.length() > 0) proven.append(", ");
            proven.append(choiceName(e.getKey())).append(" = write ").append(e.getValue());
        }
        sb.append("lane assist: reads now ").append(D50fPlan.show(new D50fCar(c, "app").read("Adas", D50fTest.LANE_STATUS)))
                .append(", choice ").append(choiceName(lane(c)))
                .append(", tried: ").append(tries.isEmpty() ? "none" : tries.toString())
                .append(", proven: ").append(proven.length() == 0 ? "none" : proven).append('\n');
        return sb.toString();
    }
}
