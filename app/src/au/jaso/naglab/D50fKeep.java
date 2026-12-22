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

    static synchronized void start(Context base) {
        final Context c = base.getApplicationContext();
        if (!on(c) || (thread != null && thread.isAlive())) return;
        kickAt = SystemClock.elapsedRealtime();
        thread = new Thread(() -> {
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
        if (proofs.isEmpty()) {
            status = "nothing proven yet (run Try off once)";
            return;
        }
        synchronized (D50fTest.class) {
            if (D50fTest.busy) return;   // a test is running: leave the car to it
            D50fTest.busy = true;
        }
        try {
            D50fCar car = new D50fCar(c, "app");
            String motion = D50fPlan.motion(car.gear(), car.speed());
            long t = (SystemClock.elapsedRealtime() - started) / 1000;
            StringBuilder st = new StringBuilder();
            for (D50fPlan.Sw s : D50fPlan.ALL) {
                D50fKeepPlan.Proof p = proofs.get(s.key);
                if (p == null || !p.set.equals(s.set)) continue;
                int now = car.read(s.group, s.status);
                Integer before = last.put(s.key, now);
                if (before != null && before == p.off && now == p.on) {
                    D50fTest.log(c, "keep: " + s.key + ": the car put it back on (reads " + now + "), app up " + t + " s, " + motion);
                }
                int f = fails.containsKey(s.key) ? fails.get(s.key) : 0;
                int a = D50fKeepPlan.action(p, now, motion, f);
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
                        D50fTest.log(c, "keep: " + s.key + ": " + D50fKeepPlan.MAX_FAILS + " writes didn't take, stopped until the next start");
                    }
                } else if (a == D50fKeepPlan.WRITE) {
                    String w = car.write(s.group, s.set, p.write);
                    int after = D50fPlan.UNREAD;
                    long until = D50fCar.now() + 6000;
                    while (D50fCar.now() < until) {
                        Thread.sleep(500);
                        after = car.read(s.group, s.status);
                        if (after == p.off) break;
                    }
                    last.put(s.key, after);
                    boolean ok = after == p.off;
                    if (!ok) fails.put(s.key, f + 1);
                    D50fTest.log(c, "keep: " + s.key + ": reads " + now + ", app up " + t + " s, parked, wrote " + s.set + " = " + p.write
                            + " (" + w + "), reads " + D50fPlan.show(after) + (ok ? ": kept OFF" : ": didn't take"));
                    Thread.sleep(300);   // BYD's own page spaces writes to one group
                }
            }
            status = "on, last look app up " + t + " s: " + st.toString().trim();
        } finally {
            D50fTest.busy = false;
        }
    }

    /** Lines for the car report. */
    static String report(Context c) {
        StringBuilder sb = new StringBuilder("keep off at every start: ").append(on(c) ? "ON" : "off").append('\n');
        Map<String, D50fKeepPlan.Proof> p = proofs(c);
        sb.append("  proven on this car by Try off once: ").append(p.isEmpty() ? "none" : p.values().toString()).append('\n');
        sb.append("  status: ").append(status).append('\n');
        return sb.toString();
    }
}
