package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarReads;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Car probe: a guided, READ-ONLY session at the car. The person follows a short script (unlock, open the driver's door, shift through
 * the gears...); meanwhile the probe samples every reading the app's assumptions depend on and records every change event the car sends,
 * then compares what happened with what the app assumes (ProbeLog). Nothing is written to the car. No VIN, serials, MACs or phone names.
 * The result is saved to car-probe.txt next to the car report (adb pull) and shown on screen, with the fixes it can name.
 * The probe belongs to the app, not to the screen: it says which {@link Stage} it is at, so a screen that is built again (a day/night change)
 * picks it up. Until the report is saved, what has been recorded is also kept, in case the app is stopped: readable in car-probe-partial.txt, and
 * as a journal in car-probe-journal.txt, from which a new probe can carry on at the step the old one had reached.
 */
final class CarProbe {
    static final String FILE = "car-probe.txt";
    /** What a probe that never finished had recorded; saved as each step starts, removed once {@link #FILE} is saved. */
    static final String PARTIAL = "car-probe-partial.txt";
    /** Every input of an unfinished probe, a line each (ProbeLog), added to as it comes in; removed once {@link #FILE} is saved. */
    static final String JOURNAL = "car-probe-journal.txt";
    static final String TAG = DmsClient.TAG;
    private static final long SAMPLE_MS = 700;

    /** What is sampled: {service, getter}, from {@link CarReads#probe}: the moving Settings' reads, the exploratory ones, then every Part's value. */
    static final java.util.List<String[]> READS = CarReads.probe();

    /** Read as a byte array and recorded as a shape and checksum (never the bytes): {service, getter}. The BYD account source needs the format. */
    static final String[][] SHAPES = {{"cabin", "getAccountMessage"}};

    /** Where the probe is: what the screen should be showing. */
    enum Stage { CONNECTING, UNREACHABLE, STEP, WRITING, DONE }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static CarProbe current;
    private static Runnable screen;

    /** The probe under way, or finished and not yet closed; null when there is none. */
    static synchronized CarProbe current() { return current; }

    /**
     * The probe under way, started now if there is none. Returns at once: the screen hears when it reaches the car.
     * @param carryOn go on from the saved record of an unfinished probe ({@link #unfinished}); false starts from the first step
     */
    static synchronized CarProbe start(Context c, boolean carryOn) {
        if (current != null) return current;
        final CarProbe p = current = new CarProbe(c.getApplicationContext(), carryOn);
        new Thread(() -> {
            p.begin();
            if (!p.reached) { p.abort(); p.stage = Stage.UNREACHABLE; }
            else if (p.carriedAt >= 0) p.resume();
            else p.next();
            changed();
        }, "driverprofiles-probe-start").start();
        return p;
    }

    /** The step, from 0, that an unfinished probe had reached; -1 when there is nothing to carry on with. */
    static int unfinished(Context c) {
        ProbeLog saved = saved(c.getApplicationContext());
        return saved == null ? -1 : saved.step();
    }

    /** The record of an unfinished probe, or null. */
    private static ProbeLog saved(Context app) {
        try {
            File f = new File(app.getExternalFilesDir(null), JOURNAL);
            if (!f.exists()) return null;
            ProbeLog log = ProbeLog.replay(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            return log.step() < 0 ? null : log;
        } catch (Exception e) {
            Log.w(TAG, "probe: saved record: " + e);
            return null;
        }
    }

    /** {@code s} runs on the main thread whenever the probe moves on by itself. The last screen to ask is the one told. */
    /** A phone's Bluetooth joined or left (BtWatcher): kept with the time, to compare with the unlock. */
    static void heardBluetooth(boolean connected) {
        CarProbe p = current();
        if (p != null) synchronized (p.log) { p.log.bluetooth(SystemClock.elapsedRealtime(), connected); }
    }

    static synchronized void watch(Runnable s) { screen = s; }

    static synchronized void unwatch(Runnable s) { if (screen == s) screen = null; }

    private static void changed() {
        MAIN.post(() -> {
            Runnable s;
            synchronized (CarProbe.class) { s = screen; }
            if (s != null) s.run();
        });
    }

    /** The person has read the result (or that the car was unreachable): there is no probe any more. */
    void close() {
        synchronized (CarProbe.class) { if (current == this) current = null; }
    }

    private final Context app;
    private final ProbeLog log;
    /** The step this probe carried on at, from 0; -1 for a probe that started from the beginning. */
    private final int carriedAt;
    private FileOutputStream journal;
    private final AdasClient adas;
    private volatile boolean running;
    private Thread sampler;
    private volatile int passes;
    private volatile long passMs;
    private final ProbePhones phones = new ProbePhones();
    private SensorManager sensors;
    private volatile float lux = Float.NaN;
    private String luxSensor = "none";
    private final SensorEventListener luxListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) { if (e.values != null && e.values.length > 0) lux = e.values[0]; }
        @Override public void onAccuracyChanged(Sensor s, int accuracy) { }
    };
    private volatile int index = -1;
    private volatile boolean reached;
    private volatile Stage stage = Stage.CONNECTING;
    private volatile ProbeLog.Result result;
    private volatile boolean unsaved;
    private final Object saving = new Object();

    private CarProbe(Context c, boolean carryOn) {
        app = c;
        adas = new AdasClient(c);
        ProbeLog saved = carryOn ? saved(c) : null;
        log = saved != null ? saved : new ProbeLog();
        carriedAt = saved != null ? saved.step() : -1;
    }

    private void begin() {
        running = true;
        adas.setRawSink((svc, id) -> { synchronized (log) { log.event(SystemClock.elapsedRealtime(), svc, id); } });
        adas.setValueSink((svc, id, value) -> {
            synchronized (log) {
                if (svc.equals("assist")) log.key(SystemClock.elapsedRealtime(), id, value);
                else log.memory(SystemClock.elapsedRealtime(), id, value);
            }
        });
        adas.connect();
        long until = SystemClock.uptimeMillis() + 8000;
        while (!adas.isReady() && SystemClock.uptimeMillis() < until) SystemClock.sleep(100);
        reached = adas.isReady();
        startLux();
        if (reached) { keepOldPartial(); openJournal(); }
        sampler = new Thread(() -> {
            DcmClient dcm = new DcmClient(app);
            CarPlayProbe carPlay = new CarPlayProbe(app);
            boolean phoneList = dcm.connect(4000);
            if (phoneList) dcm.useCarNumbers();
            carPlay.connect(4000);
            while (running) {
                if (unsaved) { unsaved = false; savePartial(); }
                long began = SystemClock.elapsedRealtime();
                for (String[] r : READS) {
                    if (!running) break;
                    String v = adas.probeRead(r[0], r[1]);
                    synchronized (log) { log.sample(SystemClock.elapsedRealtime(), r[0] + "." + r[1], v); }
                }
                synchronized (log) { log.sample(SystemClock.elapsedRealtime(), ProbeLog.LUX, Float.isNaN(lux) ? null : String.valueOf(lux)); }
                for (String[] r : SHAPES) {
                    if (!running) break;
                    String v = adas.probeShape(r[0], r[1]);
                    synchronized (log) { log.sample(SystemClock.elapsedRealtime(), r[0] + "." + r[1], v); }
                }
                if (running && phoneList) samplePhones(dcm, carPlay);
                if (running) { passMs += SystemClock.elapsedRealtime() - began; passes++; }
                SystemClock.sleep(SAMPLE_MS);
            }
            dcm.disconnect();
            carPlay.disconnect();
        }, "driverprofiles-probe");
        sampler.start();
        Log.w(TAG, "probe started, car reachable: " + reached);
    }

    /** The phones the car lists, and the one CarPlay says it is on (spec 9.12), as readings that never carry a name or address. */
    private void samplePhones(DcmClient dcm, CarPlayProbe carPlay) {
        java.util.List<ProbePhones.Phone> list = dcm.snapshot();
        if (list == null) return;
        java.util.List<String[]> readings = phones.readings(list);
        CarPlayProbe.Active a = carPlay.activeWireless();
        synchronized (log) {
            long now = SystemClock.elapsedRealtime();
            for (String[] r : readings) log.sample(now, r[0], r[1]);
            log.sample(now, ProbePhones.ACTIVE, a.answered ? phones.name(a.mac) : null);
        }
    }

    /** Android's own light sensor, if the head unit has one: the name goes in the report header, the lux readings in the timeline. */
    private void startLux() {
        try {
            sensors = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
            Sensor s = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (s == null) { sensors = null; return; }
            luxSensor = s.getName() + " (max " + s.getMaximumRange() + " lux)";
            sensors.registerListener(luxListener, s, SensorManager.SENSOR_DELAY_NORMAL);
        } catch (Exception e) {
            Log.w(TAG, "light sensor: " + e);
            sensors = null;
        }
    }

    /** Keep the journal from here on: added to when carrying on, else started afresh. */
    private void openJournal() {
        try {
            final FileOutputStream o = new FileOutputStream(file(JOURNAL), carriedAt >= 0);
            if (carriedAt >= 0) o.write('\n');   // so a line that was cut short stays a line of its own
            journal = o;
            synchronized (log) {
                log.record(line -> {
                    try { o.write(line.getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { Log.w(TAG, "probe: journal: " + e); }
                });
            }
        } catch (Exception e) {
            Log.w(TAG, "probe: journal: " + e + " (if the app is stopped, this probe can't carry on)");
        }
        if (carriedAt >= 0) synchronized (log) { log.carryOn(SystemClock.elapsedRealtime()); }
    }

    /** Back to the step the stopped probe had reached; a step it had only just skipped is started again. */
    private synchronized void resume() {
        index = carriedAt;
        synchronized (log) { if (!log.started(index)) log.startStep(SystemClock.elapsedRealtime(), index); }
        stage = Stage.STEP;
        unsaved = true;
        Log.w(TAG, "probe carries on at step " + ProbeLog.STEPS[index].key);
    }

    /** The step this probe carried on at, or -1. */
    int carriedAt() { return carriedAt; }

    Stage stage() { return stage; }

    /** The step on screen, from 0, while the stage is STEP. */
    int index() { return index; }

    /** The report, once the stage is DONE. */
    ProbeLog.Result result() { return result; }

    /** Begin the next step (the person has done the previous one, or skipped it with skip()). After the last one the report is written. */
    synchronized void next() {
        if (stage == Stage.WRITING || stage == Stage.DONE) return;
        if (index + 1 >= ProbeLog.STEPS.length) { stop(); return; }
        index++;
        synchronized (log) { log.startStep(SystemClock.elapsedRealtime(), index); }
        stage = Stage.STEP;
        unsaved = true;
        Log.w(TAG, "probe step " + ProbeLog.STEPS[index].key);
    }

    /** The person skips the step on screen: it is reported NOT TESTED, and the next one starts. */
    synchronized void skipCurrent() {
        if (stage == Stage.STEP) synchronized (log) { log.unstart(index); }
        next();
    }

    /** No more steps: write the report. The screen hears when it is done. */
    synchronized void stop() {
        if (stage == Stage.WRITING || stage == Stage.DONE) return;
        stage = Stage.WRITING;
        new Thread(() -> {
            result = finish();
            stage = Stage.DONE;
            changed();
        }, "driverprofiles-probe-finish").start();
    }

    private void abort() {
        running = false;
        if (sensors != null) { try { sensors.unregisterListener(luxListener); } catch (Exception ignored) { } }
        adas.setRawSink(null);
        adas.setValueSink(null);
        adas.disconnect();
        synchronized (log) { log.record(null); }
        if (journal != null) { try { journal.close(); } catch (IOException ignored) { } journal = null; }
    }

    private File file(String name) {
        File dir = app.getExternalFilesDir(null);
        if (dir == null) throw new IllegalStateException("no app storage");
        return new File(dir, name);
    }

    /** A probe that was killed left its partial record: set it aside under the time it was saved, so this probe does not write over it. */
    private void keepOldPartial() {
        try {
            File f = file(PARTIAL);
            if (!f.exists()) return;
            String when = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(f.lastModified()));
            if (!f.renameTo(file(PARTIAL.replace(".txt", "-" + when + ".txt")))) Log.w(TAG, "probe: couldn't set the old partial report aside");
        } catch (Exception e) {
            Log.w(TAG, "probe: old partial report: " + e);
        }
    }

    /** The record so far. Called on the sampler's thread. */
    private void savePartial() {
        String report;
        int step = index;
        synchronized (log) { report = log.report(Cars.driverRight(app)); }
        String full = head("Driver Profiles car probe: NOT FINISHED") + "saved    as step " + (step + 1) + " of " + ProbeLog.STEPS.length
                + " started. The probe did not finish; steps not reached read NOT TESTED.\n\n" + report;
        synchronized (saving) {
            if (!running) return;   // finishing: the full report replaces this
            try {
                File to = file(PARTIAL), tmp = file(PARTIAL + ".tmp");
                try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(full.getBytes(StandardCharsets.UTF_8)); }
                if (!tmp.renameTo(to)) Log.w(TAG, "probe: couldn't save the partial report");
            } catch (Exception e) {
                Log.w(TAG, "probe: partial report: " + e);
            }
        }
    }

    /** The lines every report starts with. */
    private StringBuilder head(String title) {
        StringBuilder head = new StringBuilder(title).append('\n');
        head.append("app      ").append(version(app.getPackageName())).append('\n');
        head.append("time     ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date())).append('\n');
        head.append("model    ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" / ").append(Build.DEVICE).append('\n');
        head.append("build    ").append(Build.DISPLAY).append('\n');
        head.append("adapter  ").append(version("com.ts.appservice.caradapter")).append('\n');
        return head;
    }

    /** Stop and write the report. Blocking, short. */
    private ProbeLog.Result finish() {
        String keys = adas.keyEventState();   // before the callback is taken back
        String memory = adas.memoryEventState();
        abort();
        String report;
        synchronized (log) { report = log.report(Cars.driverRight(app)); }
        String side;
        synchronized (log) { side = log.driverSide(); }
        StringBuilder head = head("Driver Profiles car probe");
        head.append("numbers  ").append("car".equals(Codes.get().source) ? "read from this car" : "BUILT-IN (couldn't read the car's list)").append('\n');
        head.append("events   ").append(Codes.get().callbacks.isEmpty() ? "this car has no change-callback interface" : "callback interfaces found").append('\n');
        head.append("keys     digital key events: ").append(keys).append('\n');
        head.append("seats    seat memory events: ").append(memory).append('\n');
        head.append("light    Android light sensor: ").append(luxSensor).append('\n');
        head.append("sampling ").append(READS.size()).append(" readings, ").append(passes == 0 ? "no full pass" : passMs / passes + " ms a pass over " + passes + " passes").append(", then ").append(SAMPLE_MS).append(" ms rest\n");
        head.append("car reached: ").append(reached ? "yes" : "NO: the ADAS adapter didn't answer, so nothing below is real").append("\n\n");
        head.append("phone connection (spec 9.12, ts-dcm-service and the CarPlay service):\n");
        DcmClient dcm = new DcmClient(app);
        try {
            for (String line : dcm.probe()) head.append("  ").append(line).append('\n');
            java.util.List<ProbePhones.Phone> now = dcm.snapshot();
            if (now != null) phones.readings(now);   // numbers any phone the sampler never saw
        } finally { dcm.disconnect(); }
        for (String line : new CarPlayProbe(app).report(phones)) head.append("  ").append(line).append('\n');
        head.append('\n');
        String full = head + report;
        String where;
        try {
            File f = file(FILE);
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(full.getBytes(StandardCharsets.UTF_8)); }
            where = f.getAbsolutePath();
            synchronized (saving) {
                for (String name : new String[]{PARTIAL, JOURNAL}) {
                    File old = file(name);
                    if (old.exists() && !old.delete()) Log.w(TAG, "probe: couldn't remove " + name);
                }
            }
        } catch (Exception e) {
            where = "couldn't save: " + e;
        }
        for (String line : full.split("\n")) Log.w(TAG, "probe: " + line);
        return new ProbeLog.Result(full, where, side);
    }

    private String version(String pkg) {
        try {
            PackageInfo p = app.getPackageManager().getPackageInfo(pkg, 0);
            return p.versionName + " (" + p.getLongVersionCode() + ")";
        } catch (Exception e) {
            return "not installed";
        }
    }
}
