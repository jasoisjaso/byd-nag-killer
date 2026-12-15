package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@link PartsCapability}'s car for the Sealion: the calls of {@link BydParts} sent to the car's own services, the fitment gates that say which of them
 * this car has, and the noticing of the driver's changes on the car's own controls. No Android: the car comes in as a {@link CarCalls} (null while the
 * service is not there; the backend's supplier also reconnects it), and the one fact only the app can see, an installed navigation app, as a function.
 *
 * THE INTERFACE: the {@link PartsCapability.Port} methods, {@link #bind} (the capability it serves) and {@link #carChanged} (the car announced a change:
 * the backend calls it a moment after a burst). A Part is on the car when its setter and getter exist and its own gate (and for the HUD's "Navi", an
 * installed navigation app) say so; a write is bracketed by the Echo window so the car's echo of it is not taken for the driver.
 * The Climate's Echo window is 3 s ({@link #ECHO_MS}); only the Climate is announced by the car, so only it seeds the echo filter.
 */
public final class SealionPartsPort implements PartsCapability.Port {
    public static final long ECHO_MS = 3000;

    private final Setting s;
    private final Supplier<CarCalls> link;
    private final BooleanSupplier navApp;
    private final Consumer<String> log;
    private final EchoFilter echo;
    private volatile PartsCapability cap;
    private volatile boolean watching;

    /** The target word for a Part that is an Android Global setting, not a car call: the getter and setter are then the setting's key. */
    public static final String GLOBAL = "global";

    /** The Android Global settings a Part of target {@link #GLOBAL} reads and writes. Null when this car's backend gives none. */
    public interface Globals {
        /** The setting's number, or 0 when it has never been set (as BYD's own page reads it). */
        int get(String key);
        /** Whether this app may write Global settings now (WRITE_SECURE_SETTINGS granted). */
        boolean canWrite();
        boolean put(String key, int value);
    }

    private volatile Globals globals;

    public void useGlobals(Globals g) { this.globals = g; }

    public SealionPartsPort(Setting s, Supplier<CarCalls> link, BooleanSupplier navApp, Scheduler clock, Consumer<String> log) {
        this.s = s;
        this.link = link;
        this.navApp = navApp;
        this.log = log;
        this.echo = new EchoFilter(clock, ECHO_MS);
    }

    /** The capability this port serves; it is built with the port, so it is set afterwards. */
    public void bind(PartsCapability cap) { this.cap = cap; }

    private CarCalls need() throws CarBackend.CarException {
        CarCalls a = link.get();
        if (a == null) throw new CarBackend.CarException("the car isn't connected yet");
        return a;
    }

    private static int answer(int v, String what) throws CarBackend.CarException {
        if (v == Gates.NO_ANSWER) throw new CarBackend.CarException("the car didn't answer " + what);
        return v;
    }

    @Override public boolean connected() { return link.get() != null; }

    @Override public boolean settingFitted() {
        CarCalls a = link.get();
        if (a == null) return false;
        String id = BydParts.settingGate(s);
        return id == null || Gates.ok(id, a::raw);
    }

    @Override public boolean fitted(PartsCapability.Part p) {
        if (GLOBAL.equals(p.target)) return globals != null && globals.canWrite();
        CarCalls a = link.get();
        if (a == null) return false;
        BydParts.Signal other = BydParts.signal(s, p, a);
        if (!a.has(p.target, p.setter) || !a.has(p.target, other == null ? p.getter : other.getter)) return false;
        String id = BydParts.partGate(s, p.field);
        if (id != null && !Gates.ok(id, a::raw)) return false;
        return !(s == Setting.HUD && p.field.equals("navigation")) || navApp.getAsBoolean();
    }

    @Override public int read(PartsCapability.Part p) throws CarBackend.CarException {
        if (GLOBAL.equals(p.target)) {
            if (globals == null) throw new CarBackend.CarException("the system setting " + p.getter + " is not available");
            return globals.get(p.getter);
        }
        CarCalls a = need();
        BydParts.Signal other = BydParts.signal(s, p, a);
        if (other == null) return answer(a.raw(p.target, p.getter), p.getter);
        return other.toOwn.applyAsInt(answer(a.raw(p.target, other.getter), other.getter));
    }

    /** Steering Assist Mode is greyed out on BYD's page unless setting.getSteerAssisSupported reads 0 (the fitment gate says whether it does). */
    @Override public boolean writable(PartsCapability.Part p) {
        CarCalls a = link.get();
        String id = BydParts.writableGate(s);
        return a == null || id == null || Gates.ok(id, a::raw);
    }

    @Override public void write(PartsCapability.Part p, int raw) throws CarBackend.CarException {
        if (GLOBAL.equals(p.target)) {
            if (globals == null || !globals.canWrite()) throw new CarBackend.CarException("this app isn't allowed to change " + p.setter + " (run the install script again to grant it)");
            if (!globals.put(p.setter, raw)) throw new CarBackend.CarException("the system refused " + p.setter + " " + raw);
            log.accept("system setting " + p.setter + " = " + raw);
            return;
        }
        CarCalls a = need();
        int[] args = Arrays.copyOf(p.pre, p.pre.length + 1);
        args[p.pre.length] = raw;
        echo.noteWrite();
        try {
            int result = answer(a.raw(p.target, p.setter, args), p.setter);
            log.accept("write " + p.target + "." + p.setter + Arrays.toString(args) + " -> the car returned " + result);
        } finally { echo.noteWrite(); }
    }

    @Override public void listening(boolean any) {
        watching = any;
        if (any && s == Setting.CLIMATE && !echo.hasReading()) try { echo.seed(cap.read()); } catch (CarBackend.CarException ignored) { }
    }

    /**
     * The car said something about this setting changed. If it is not the echo of this app's own write (within the Echo window)
     * and the value really differs from the last one seen, it was the driver, on the car's own controls.
     */
    public void carChanged() {
        if (!watching) return;
        Map<String, Object> now;
        try { now = cap.read(); } catch (CarBackend.CarException e) { return; }
        if (!echo.driverChanged(now)) return;
        log.accept("car changed " + s.key + " (the driver): " + now);
        cap.changed(now);
    }
}
