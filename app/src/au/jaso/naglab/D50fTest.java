package au.jaso.naglab;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Sealion 5 / D50F test on the car (discussion #63, kosmos5457). Three things, each started by a
 * tap in About > Sealion 5 test:
 *
 *  1. Read: the five switches and their gates, from the app ("app") and from a shell-uid helper
 *     over the app's own local ADB ("shell"). Read only.
 *  2. Switch test: both routes watch every nag-like id for 4 minutes while he flips the switches in
 *     BYD's own settings in a set order. Read only. Shows which id is which switch and what its
 *     on/off values are on HIS car.
 *  3. Try off once: one switch (or the three DMS ones) written off once, parked only, read back
 *     for 6 s. DMS uses the values proven on the Seal D50F. Child presence and lane keeping are only
 *     allowed after the switch test has shown that switch change on this car, and must read back
 *     the off value the switch test saw.
 *
 * Everything is logged to d50f-test.txt (app's own folder) and goes at the top of the car report.
 */
final class D50fTest {
    private D50fTest() {
    }

    static final String TAG = DmsClient.TAG;
    static final String LOG = "d50f-test.txt", WATCH_APP = "d50f-watch-app.txt", WATCH_SHELL = "d50f-watch-shell.txt";
    static final int WATCH_SECS = 240;

    /** Only on a D50F head unit (Build.MODEL D50F..., Android 13): the cars this test is for. */
    static boolean here() {
        String m = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL.trim().toUpperCase(Locale.ROOT);
        return m.startsWith("D50F") && android.os.Build.VERSION.SDK_INT >= 33;
    }

    static volatile boolean busy;
    static volatile long watchUntil;
    /** The running switch test, so Try off can end it early (6SCWHZ / Z49WX4: he tapped Try off
     *  while it was still watching and got only a toast). */
    static volatile Thread watchThread;
    static volatile boolean watchStopped;

    // ------------------------------------------------------------------------------ files and log

    static File file(Context c, String name) {
        File d = c.getExternalFilesDir(null);
        if (d == null) d = c.getFilesDir();
        return new File(d, name);
    }

    static synchronized void log(Context c, String line) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        Log.w(TAG, "d50f " + line);
        try (FileOutputStream o = new FileOutputStream(file(c, LOG), true)) {
            o.write((t + "  " + line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    static String read(File f) {
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------------------------- shell helper

    /** Runs D50fShell as the shell user over the app's local ADB and returns what it printed. */
    static String shell(Context c, String args, boolean mayAsk) {
        AdbLocal adb = null;
        try {
            adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000,
                    mayAsk, 90_000, null);
            return adb.shell(helperCmd(c, args) + " 2>&1");
        } catch (AdbLocal.KeyNotTrustedException e) {
            return "X\tthe car hasn't allowed the app's debugging key yet (open the app, tap the line in the menu that says so, then Allow)";
        } catch (Exception e) {
            return "X\tlocal debugging: " + e;
        } finally {
            if (adb != null) adb.close();
        }
    }

    static String helperCmd(Context c, String args) {
        String apk = c.getApplicationInfo().sourceDir;
        return "CLASSPATH='" + apk + "' app_process /system/bin au.jaso.naglab.D50fShell " + args;
    }

    // ----------------------------------------------------------------------------------- 1. read

    /** The read block (both routes), for the sheet and the report. Read only. */
    static String readNow(Context c, boolean mayAsk) {
        StringBuilder sb = new StringBuilder();
        D50fCar car = new D50fCar(c, "app");
        sb.append("app route (uid ").append(android.os.Process.myUid()).append("):\n");
        for (String g : new String[]{"Setting", "Adas", "SafetyBelt", "Instrument"}) {
            sb.append("  device ").append(g).append(": ").append(car.how(g)).append('\n');
        }
        line(sb, car, "Setting", D50fPlan.DMS_PRESENT);
        line(sb, car, "Setting", D50fPlan.CPD_FITTED);
        for (D50fPlan.Sw s : D50fPlan.ALL) line(sb, car, s.group, s.status);
        line(sb, car, "Adas", "ADAS_ELKA_CONFIG");
        line(sb, car, "Adas", "ADAS_SLW_FUNC_SWITCH_STATE");
        line(sb, car, "Safety", "SAFETY_BELT_ALARM_SWITCH");
        // ADAS refused: was the device made plain somewhere in this process? Make it again, ours.
        if (car.read("Adas", D50fPlan.ELKA.status) == D50fPlan.UNREAD && "SecurityException".equals(car.lastError)) {
            sb.append("  ADAS refused: ").append(car.remake("Adas")).append('\n');
            line(sb, car, "Adas", D50fPlan.ELKA.status);
        }
        int gear = car.gear();
        double speed = car.speed();
        sb.append("  gear ").append(D50fPlan.show(gear)).append(", speed ").append(speed)
                .append(" -> ").append(D50fPlan.motion(gear, speed)).append('\n');
        sb.append("shell route:\n");
        for (String l : shell(c, "read", mayAsk).split("\n")) {
            String[] p = l.split("\t");
            if (p.length == 0 || l.trim().isEmpty()) continue;
            switch (p[0]) {
                case "R":
                    sb.append(String.format(Locale.US, "  %-52s %s%s | manager %s%s%n", p.length > 2 ? p[2] : "?",
                            p.length > 3 ? D50fPlan.show(num(p[3])) : "?", p.length > 4 && !p[4].isEmpty() ? " (" + p[4] + ")" : "",
                            p.length > 5 ? D50fPlan.show(num(p[5])) : "?", p.length > 6 && !p[6].isEmpty() ? " (" + p[6] + ")" : ""));
                    break;
                case "D":
                    sb.append("  device ").append(p.length > 1 ? p[1] : "").append(": ").append(p.length > 2 ? p[2] : "").append('\n');
                    break;
                case "G":
                    sb.append("  gear ").append(p.length > 1 ? D50fPlan.show(num(p[1])) : "?").append(", speed ")
                            .append(p.length > 2 ? p[2] : "?").append('\n');
                    break;
                default:
                    sb.append("  ").append(l.replace('\t', ' ')).append('\n');
            }
        }
        return sb.toString();
    }

    private static void line(StringBuilder sb, D50fCar car, String g, String n) {
        int v = car.read(g, n);
        String e = car.lastError;
        int m = car.readManager(g, n);
        sb.append(String.format(Locale.US, "  %-52s %s%s | manager %s%s%n", g + "." + n, D50fPlan.show(v),
                e.isEmpty() ? "" : " (" + e + ")", D50fPlan.show(m), car.lastError.isEmpty() ? "" : " (" + car.lastError + ")"));
    }

    static int num(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return D50fPlan.UNREAD;
        }
    }

    // ---------------------------------------------------------------------------- 2. switch test

    /** Starts the 4-minute watch on both routes. Returns false if one is already running. */
    static boolean startWatch(final Context c) {
        synchronized (D50fTest.class) {
            if (busy) return false;
            busy = true;
        }
        watchUntil = System.currentTimeMillis() + WATCH_SECS * 1000L;
        watchStopped = false;
        log(c, "switch test started, " + WATCH_SECS + " s, both routes");
        Thread w = new Thread(() -> {
            // the shell one runs on its own (as the shell user) and writes a file we fetch after
            String dir = null;
            AdbLocal adb = null;
            try {
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000,
                        true, 90_000, null);
                dir = HelperSetup.workDir(adb);
                String out = adb.shell("rm -f " + dir + "/" + WATCH_SHELL + "; nohup sh -c \"" + helperCmd(c, "watch " + WATCH_SECS)
                        + " > " + dir + "/" + WATCH_SHELL + " 2>&1\" > /dev/null 2>&1 & sleep 2; echo started");
                log(c, "shell watch: " + out.trim());
            } catch (Exception e) {
                log(c, "shell watch not started: " + e);
            } finally {
                if (adb != null) adb.close();
            }
            final StringBuilder app = new StringBuilder();
            try {
                new D50fCar(c, "app").watch(WATCH_SECS, s -> app.append(s).append('\n'));
            } catch (Throwable t) {
                app.append("X\t").append(t).append('\n');
            }
            int n = D50fPlan.parse(app.toString()).size();
            keep(c, WATCH_APP, app.toString(), n);
            log(c, "app watch done, " + n + " changes" + (n == 0 ? " (earlier switch test kept)" : ""));
            if (dir != null) {
                if (watchStopped) {
                    // the shell one would watch on for minutes: end it, its file has what it saw so far
                    shellRun(c, "pkill -f 'D50fShell watch'; echo ok");
                } else {
                    try {
                        Thread.sleep(8000);   // the shell one started a moment earlier and ends on its own
                    } catch (InterruptedException ignored) {
                    }
                }
                String sh = shellCat(c, dir + "/" + WATCH_SHELL);
                int m = D50fPlan.parse(sh).size();
                keep(c, WATCH_SHELL, sh, m);
                log(c, "shell watch fetched, " + m + " changes" + (sh.contains("\nE\t") ? "" : " (not finished?)")
                        + (m == 0 ? " (earlier switch test kept)" : ""));
            }
            watchUntil = 0;
            watchThread = null;
            busy = false;
        }, "d50f-watch");
        watchThread = w;
        w.start();
        return true;
    }

    static String shellCat(Context c, String path) {
        return shellRun(c, "cat " + path + " 2>&1");
    }

    static String shellRun(Context c, String cmd) {
        AdbLocal adb = null;
        try {
            adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000,
                    false, 30_000, null);
            return adb.shell(cmd);
        } catch (Exception e) {
            return "X\tcouldn't run " + cmd + ": " + e;
        } finally {
            if (adb != null) adb.close();
        }
    }

    /** A watch that saw no change doesn't replace an earlier one's results (a second switch test
     *  ended early would otherwise make Try off say "run the switch test first"). */
    static void keep(Context c, String name, String text, int changes) {
        if (changes == 0 && !D50fPlan.parse(read(file(c, name))).isEmpty()) return;
        save(c, name, text);
    }

    /** Ends a running switch test early and waits for it to save. True if one was running. */
    static boolean stopWatch(Context c, long waitMs) throws InterruptedException {
        Thread t = watchThread;
        if (t == null || !t.isAlive()) return false;
        watchStopped = true;
        log(c, "switch test stopped early, for Try off");
        t.interrupt();
        t.join(waitMs);
        return true;
    }

    static void save(Context c, String name, String text) {
        try (FileOutputStream o = new FileOutputStream(file(c, name))) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** Both watches' changes. */
    static List<D50fPlan.Change> changes(Context c) {
        List<D50fPlan.Change> l = D50fPlan.parse(read(file(c, WATCH_APP)));
        l.addAll(D50fPlan.parse(read(file(c, WATCH_SHELL))));
        return l;
    }

    // ---------------------------------------------------------------------------- 3. try off once

    interface Progress {
        void step(String s);

        void done(String result);
    }

    /** Writes the switches in set off once, on its own thread. asked = he said he is parked. */
    static boolean tryOff(final Context c, final D50fPlan.Sw[] set, final boolean asked, final Progress p) {
        if (busy && watchThread != null) {
            // he's done flipping switches and wants the next step: end the watch, then go on
            new Thread(() -> {
                try {
                    stopWatch(c, 30_000);
                } catch (InterruptedException ignored) {
                }
                if (!tryOff(c, set, asked, p)) {
                    log(c, "try off refused: something is still running");
                    p.done("Something is still running, try again in a moment.");
                }
            }, "d50f-stop").start();
            return true;
        }
        synchronized (D50fTest.class) {
            if (busy) {
                log(c, "try off refused: something is still running");
                return false;
            }
            busy = true;
        }
        new Thread(() -> {
            StringBuilder res = new StringBuilder();
            try {
                List<D50fPlan.Change> ch = changes(c);
                for (D50fPlan.Sw s : set) {
                    p.step("Switching off " + s.label + "...");
                    res.append(one(c, s, ch, asked)).append('\n');
                    Thread.sleep(300);   // BYD's own page spaces writes to one group
                }
                // what the car did with the others (his note: the master takes the others with it)
                Thread.sleep(3000);
                D50fCar car = new D50fCar(c, "app");
                StringBuilder after = new StringBuilder("3 s later:");
                for (D50fPlan.Sw s : D50fPlan.ALL) {
                    after.append(' ').append(s.key).append('=').append(D50fPlan.show(car.read(s.group, s.status)));
                }
                log(c, after.toString());
                res.append(after);
            } catch (Throwable t) {
                res.append("stopped: ").append(t);
                log(c, "try off stopped: " + t);
            }
            busy = false;
            p.done(res.toString().trim());
        }, "d50f-try").start();
        return true;
    }

    /** One switch: pick the route that reads it, check, write, read back. Returns one line. */
    static String one(Context c, D50fPlan.Sw s, List<D50fPlan.Change> ch, boolean asked) throws InterruptedException {
        D50fCar car = new D50fCar(c, "app");
        int now = car.read(s.group, s.status);
        String route = D50fPlan.real(now) ? "app" : "shell";
        int gate = D50fPlan.UNREAD;
        String gateName = s == D50fPlan.CPD ? D50fPlan.CPD_FITTED : D50fPlan.DMS_PRESENT;
        String motion;
        if ("app".equals(route)) {
            gate = car.read("Setting", gateName);
            motion = D50fPlan.motion(car.gear(), car.speed());
        } else {
            // the app can't read it: does the shell route?
            String r = shell(c, "read", true);
            now = field(r, s.group + "." + s.status);
            gate = field(r, "Setting." + gateName);
            motion = shellMotion(r);
        }
        if (s == D50fPlan.ELKA) gate = 1;   // no gate known for lane keeping
        int[] learned = D50fPlan.learned(ch, route, s);
        String why = D50fPlan.whyNot(s, now, gate, learned, motion, asked);
        if (why != null) {
            log(c, s.key + ": not written (" + route + "): " + why);
            return s.label + ": not changed, " + why;
        }
        log(c, s.key + ": " + route + " route, reads " + now + ", " + motion + (learned == null ? "" : ", switch test saw "
                + learned[0] + "->" + learned[1]) + ", writing " + s.set + " = " + s.offWrite + " (" + s.source + ")");
        int after = D50fPlan.UNREAD;
        if ("app".equals(route)) {
            String w = car.write(s.group, s.set, s.offWrite);
            log(c, s.key + ": " + w);
            long until = D50fCar.now() + 6000;
            while (D50fCar.now() < until) {
                Thread.sleep(500);
                after = car.read(s.group, s.status);
                if (D50fPlan.stuck(s, after, learned)) break;
            }
        } else {
            String out = shell(c, "write " + s.group + " " + s.set + " " + s.offWrite, true);
            log(c, s.key + ": shell: " + out.trim().replace('\n', ' ').replace('\t', ' '));
            for (String l : out.split("\n")) {
                String[] p = l.split("\t");
                if (p.length >= 3 && "B".equals(p[0]) && !"0".equals(p[1])) after = num(p[2]);
            }
        }
        boolean ok = D50fPlan.stuck(s, after, learned);
        log(c, s.key + ": read back " + D50fPlan.show(after) + (ok ? " = OFF, it took" : " = didn't take"));
        return s.label + ": " + (ok ? "switched OFF (reads " + after + ")" : "didn't change (reads " + D50fPlan.show(after) + ")")
                + " via " + route;
    }

    // ---------------------------------------------------------------------- lane assist (D63)

    static final String LANE_STATUS = "ADAS_LKS_MODE", LANE_SET = "ADAS_LKS_MODE_SET";
    static final String[] LANE_NAMES = {"Off", "Warning", "Prevention", "Both"};

    static String laneName(int v) {
        return v >= 0 && v < LANE_NAMES.length ? LANE_NAMES[v] : D50fPlan.show(v);
    }

    /** Try once for lane assist, on its own thread. Ends a running switch test first. */
    static boolean tryLane(final Context c, final int target, final Progress p) {
        if (busy && watchThread != null) {
            new Thread(() -> {
                try {
                    stopWatch(c, 30_000);
                } catch (InterruptedException ignored) {
                }
                if (!tryLane(c, target, p)) p.done("Something is still running, try again in a moment.");
            }, "d50f-stop").start();
            return true;
        }
        synchronized (D50fTest.class) {
            if (busy) {
                log(c, "lane: try refused: something is still running");
                return false;
            }
            busy = true;
        }
        new Thread(() -> {
            String res;
            try {
                res = laneOne(c, target);
            } catch (Throwable t) {
                res = "stopped: " + t;
                log(c, "lane: try stopped: " + t);
            }
            busy = false;
            p.done(res);
        }, "d50f-lane").start();
        return true;
    }

    /**
     * One write of the candidate value for target (D50fKeepPlan.laneCandidate: never seen on a
     * D50F), only in P, read back after 3 s. The "lane try:" result line is what laneProofs reads.
     * App route only, the one Keep off writes on.
     */
    static String laneOne(Context c, int target) throws InterruptedException {
        D50fCar car = new D50fCar(c, "app");
        int now = car.read("Adas", LANE_STATUS);
        int gear = car.gear();
        double speed = car.speed();
        String why = null;
        if (now < 0 || now >= LANE_NAMES.length) why = "the app can't read lane assist (" + D50fPlan.show(now) + ")";
        else if (now == target) why = "it already reads " + laneName(now) + ": set another mode in the car's settings first";
        else if (!D50fKeepPlan.laneParked(gear, speed)) why = "the car is not parked in P (gear " + D50fPlan.show(gear) + ", speed " + speed + ")";
        if (why != null) {
            log(c, "lane: not written: " + why);
            return "Lane assist: not changed, " + why;
        }
        int value = D50fKeepPlan.laneCandidate(target);
        log(c, "lane try: reads " + now + ", parked, writing " + LANE_SET + " = " + value + " (candidate for " + laneName(target) + ")");
        String w = car.write("Adas", LANE_SET, value);
        log(c, "lane: " + w);
        Thread.sleep(3000);
        int after = car.read("Adas", LANE_STATUS);
        int getter = car.getter("Adas", "getLKSMode");
        log(c, "lane try: from " + now + ", wrote " + value + ", read " + D50fPlan.show(after) + " after 3 s");
        log(c, "lane: getLKSMode() " + D50fPlan.show(getter));
        if (after == target) return "Lane assist: now reads " + laneName(after) + " (wrote " + value + ")";
        String left = after == now ? "still reads " : "now reads ";
        return "Lane assist: asked for " + laneName(target) + ", wrote " + value + ", " + left + laneName(after);
    }

    /** Put back: lane assist to Both (write D50fKeepPlan.laneCandidate(LANE_BOTH) = 3), only in P,
     *  read back. Its log lines are not "lane try:" lines, so it never proves anything for Keep. */
    static String laneBack(Context c, D50fCar car) {
        int now = car.read("Adas", LANE_STATUS);
        if (now == D50fKeepPlan.LANE_BOTH || now < 0 || now >= LANE_NAMES.length)
            return "Lane assist: left as it is (reads " + laneName(now) + ")";
        if (!D50fKeepPlan.laneParked(car.gear(), car.speed())) {
            log(c, "lane: put back: not written, reads " + now + ", not parked in P");
            return "Lane assist: not changed, the car is not parked in P. Set it to Both in the car's settings.";
        }
        int value = D50fKeepPlan.laneCandidate(D50fKeepPlan.LANE_BOTH);
        log(c, "lane: put back: reads " + now + ", parked, writing " + LANE_SET + " = " + value);
        log(c, "lane: " + car.write("Adas", LANE_SET, value));
        int after = now;
        try {
            for (int i = 0; i < 12 && after != D50fKeepPlan.LANE_BOTH; i++) {
                Thread.sleep(500);
                after = car.read("Adas", LANE_STATUS);
            }
        } catch (InterruptedException ignored) {
        }
        log(c, "lane: put back, reads " + D50fPlan.show(after));
        return after == D50fKeepPlan.LANE_BOTH ? "Lane assist: back to Both (wrote " + value + ")"
                : "Lane assist: wrote " + value + ", reads " + laneName(after) + ". Set it to Both in the car's settings.";
    }

    /** The first value of a shell "R" line for this name, or UNREAD. */
    static int field(String shellRead, String name) {
        for (String l : shellRead.split("\n")) {
            String[] p = l.split("\t");
            if (p.length > 3 && "R".equals(p[0]) && name.equals(p[2])) return num(p[3]);
        }
        return D50fPlan.UNREAD;
    }

    static String shellMotion(String shellRead) {
        for (String l : shellRead.split("\n")) {
            String[] p = l.split("\t");
            if (p.length > 2 && "G".equals(p[0])) {
                double sp;
                try {
                    sp = Double.parseDouble(p[2]);
                } catch (Exception e) {
                    sp = Double.NaN;
                }
                return D50fPlan.motion(num(p[1]), sp);
            }
        }
        return "unknown";
    }

    /** Put the two warnings back on (write 1) and lane assist back to Both (laneBack, write 3).
     *  The master's on value isn't known: he puts that
     *  back in BYD's settings, or the next start does it anyway. */
    static boolean putBack(final Context c, final Progress p) {
        if (D50fKeep.on(c)) D50fKeep.set(c, false);
        synchronized (D50fTest.class) {
            if (busy) {
                log(c, "put back refused: something is still running");
                return false;
            }
            busy = true;
        }
        new Thread(() -> {
            StringBuilder res = new StringBuilder();
            D50fCar car = new D50fCar(c, "app");
            for (D50fPlan.Sw s : new D50fPlan.Sw[]{D50fPlan.FATIGUE, D50fPlan.DISTRACTION}) {
                int now = car.read(s.group, s.status);
                if (now != 2) {
                    res.append(s.label).append(": left as it is (reads ").append(D50fPlan.show(now)).append(")\n");
                    continue;
                }
                String w = car.write(s.group, s.set, 1);
                log(c, s.key + ": put back: " + w);
                int after = D50fPlan.UNREAD;
                try {
                    for (int i = 0; i < 12 && after != 1; i++) {
                        Thread.sleep(500);
                        after = car.read(s.group, s.status);
                    }
                } catch (InterruptedException ignored) {
                }
                log(c, s.key + ": put back, reads " + D50fPlan.show(after));
                res.append(s.label).append(after == 1 ? ": back ON\n" : ": reads " + D50fPlan.show(after) + "\n");
            }
            res.append(laneBack(c, car)).append("\n");
            res.append("Driver Monitoring System itself: switch it back on in the car's settings (or it comes back at the next start).");
            busy = false;
            p.done(res.toString());
        }, "d50f-back").start();
        return true;
    }

    // --------------------------------------------------------------------------------- report

    /** The test's part of the car report: reads now, what the switch test saw, the log. */
    static String report(Context c) {
        StringBuilder sb = new StringBuilder("Sealion 5 / D50F test (0.10.23-d50f):\n");
        try {
            sb.append(readNow(c, false));
        } catch (Throwable t) {
            sb.append("  read failed: ").append(t).append('\n');
        }
        List<D50fPlan.Change> ch = changes(c);
        sb.append("switch test: ").append(ch.isEmpty() ? "not run yet (or nothing changed)" : ch.size() + " changes").append('\n');
        for (String f : new String[]{WATCH_APP, WATCH_SHELL}) {
            String t = read(file(c, f));
            for (String l : t.split("\n")) {
                if (l.startsWith("S\t") || l.startsWith("E\t") || l.startsWith("X\t") || l.startsWith("N\t") || l.startsWith("U\t")) {
                    sb.append("  ").append(f).append(": ").append(l.replace('\t', ' ')).append('\n');
                }
            }
        }
        for (D50fPlan.Sw s : D50fPlan.ALL) {
            for (String r : new String[]{"app", "shell"}) {
                int[] l = D50fPlan.learned(ch, r, s);
                if (l != null) sb.append("  ").append(s.key).append(" (").append(r).append("): on ").append(l[0])
                        .append(", then ").append(l[1]).append('\n');
            }
        }
        for (Map.Entry<String, List<String>> e : D50fPlan.timeline(ch).entrySet()) {
            sb.append("  ").append(e.getKey()).append(": ").append(String.join(", ", e.getValue())).append('\n');
        }
        sb.append(D50fKeep.report(c));
        String log = read(file(c, LOG));
        String[] lines = log.split("\n");
        sb.append("test log (last ").append(Math.min(120, lines.length)).append(" lines):\n");
        for (int i = Math.max(0, lines.length - 120); i < lines.length; i++) {
            if (!lines[i].isEmpty()) sb.append("  ").append(lines[i]).append('\n');
        }
        return sb.toString();
    }

    /** The first values the switch test read (I lines), for the report's rest. */
    static String initialValues(Context c) {
        StringBuilder sb = new StringBuilder();
        for (String f : new String[]{WATCH_APP, WATCH_SHELL}) {
            for (String l : read(file(c, f)).split("\n")) {
                if (l.startsWith("I\t")) sb.append("  ").append(l.substring(2).replace('\t', ' ')).append('\n');
            }
        }
        return sb.toString();
    }
}
