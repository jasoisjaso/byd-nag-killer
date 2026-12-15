package com.chrisfriday.driverprofiles;

import android.content.Context;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.EvoTelemetry;
import com.chrisfriday.driverprofiles.profiles.EvoWire;
import com.chrisfriday.driverprofiles.profiles.Gates;
import com.chrisfriday.driverprofiles.profiles.MediaVolume;
import com.chrisfriday.driverprofiles.profiles.PartsCapability;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.Unsupported;
import com.chrisfriday.driverprofiles.profiles.Wire;

import java.util.Collections;
import java.util.List;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

final class EvoCarBackend implements CarBackend, RawCapabilities {
    private final EvoBypass bypass;
    private final Map<Setting, Capability> caps = new EnumMap<>(Setting.class);
    private final CopyOnWriteArrayList<CarListener> carListeners = new CopyOnWriteArrayList<>();

    private final Context appContext;

    EvoCarBackend(Context app) {
        this.appContext = app.getApplicationContext();
        this.bypass = new EvoBypass(app.getApplicationContext());
    }

    @Override public String name() { return "byd-evo"; }

    private final Map<Setting, Capability> gated = new EnumMap<>(Setting.class);

    /**
     * Release builds show the app only what the owner has validated on this car, field by field, exactly as BydCarBackend does: until now this
     * backend skipped the gate, so a release build would have offered every Evo setting unchecked. Debug builds skip it unless the validation tool turns it on.
     */
    @Override public synchronized Capability capability(Setting s) {
        if (Cars.validationGate(appContext)) {
            Capability g = gated.get(s);
            if (g == null) { g = new com.chrisfriday.driverprofiles.profiles.GatedCapability(rawCapability(s), Cars.validation(appContext)); gated.put(s, g); }
            return g;
        }
        return rawCapability(s);
    }

    /** What the validation tool talks to: everything this backend can do, whatever the owner's checks say. */
    @Override public synchronized Capability rawCapability(Setting s) {
        Capability c = caps.get(s);
        if (c == null) {
            if (!EvoWire.parts(s).isEmpty()) c = parts(s);
            else if (s == Setting.MEDIA_VOLUME) c = new MediaVolume(new AudioVolume(appContext));
            else c = new Unsupported(s);
            caps.put(s, c);
        }
        return c;
    }

    /** True for the driver-assistance settings: the app can only switch them off once or put them back (ProfileService.requestAlert), never choose a mode. */
    @Override public synchronized boolean offOnly(Setting s) { return com.chrisfriday.driverprofiles.profiles.Alerts.is(s); }

    @Override public String fieldWord(Setting s, String field) { return EvoWire.word(s, field); }

    @Override public com.chrisfriday.driverprofiles.profiles.SettingFacts facts(Setting s) { return com.chrisfriday.driverprofiles.profiles.SettingFacts.evo(s); }

    // ---- telemetry ---------------------------------------------------------------------------------------
    // Gear: BYDAutoGearboxDevice.getGearboxAutoModeType (constants in the framework: P 1, R 2, N 3, D 4, M 5, S 6; M and S count as D).
    // Speed: BYDAutoSpeedDevice.getCurrentSpeed (km/h, double). Power: BYDAutoBodyworkDevice.getPowerLevel (OFF 0, ACC 1, ON 2, OK 3, FAKE_OK 4; OK
    // and FAKE_OK are the ready-to-drive states and count as ON). All ASSUMED-ENUM until a car reports: the constants are the framework's own, but
    // nothing here has been read from a real Evo. The driver's door is not read yet (it needs the driver side); it reports closed.
    private volatile CarState lastState;

    private CarState read() throws CarException {
        int g = bypass.getInt(EvoBypass.Category.GEARBOX, "getGearboxAutoModeType");
        double v = bypass.getDouble(EvoBypass.Category.SPEED, "getCurrentSpeed");
        int p = bypass.getInt(EvoBypass.Category.BODYWORK, "getPowerLevel");
        CarState s = EvoTelemetry.decode(g, v, p);
        if (s == null) throw new CarException("gear not available: " + g);
        return s;
    }

    @Override public CarState state() {
        try { lastState = read(); } catch (CarException e) { /* keep the last reading, or the unknown default below */ }
        CarState s = lastState;
        return s != null ? s : new CarState(CarState.Gear.P, 0, CarState.Power.OFF, false, false, null);
    }

    @Override public boolean stateKnown() {
        try { lastState = read(); return true; } catch (CarException e) { return false; }
    }

    @Override public void addCarListener(CarListener l) {
        carListeners.add(l);
        synchronized (this) {
            if (statePoller != null) return;
            statePoller = new Thread(() -> {
                CarState was = null;
                while (!carListeners.isEmpty()) {
                    try {
                        CarState now = read();
                        lastState = now;
                        EvoTelemetry.events(was, now, carListeners);
                        was = now;
                    } catch (CarException e) { /* not readable this second */ }
                    try { Thread.sleep(1000); } catch (InterruptedException e) { break; }
                }
                synchronized (EvoCarBackend.this) { statePoller = null; }
            }, "driverprofiles-evo-state");
            statePoller.setDaemon(true);
            statePoller.start();
        }
    }
    private Thread statePoller;
    @Override public void removeCarListener(CarListener l) { carListeners.remove(l); }

    private PartsCapability parts(Setting s) {
        EvoPartsPort port = new EvoPartsPort(s);
        PartsCapability c = new PartsCapability(s, EvoWire.parts(s), port, PartsCapability.Policy.TOLERANT,
                line -> android.util.Log.w("DriverProfilesApp", "evo: " + line),
                true /* a write is never confirmed by a read-back straight away (no event source on the write side) */,
                s == Setting.ADAS_SPEED_WARN ? com.chrisfriday.driverprofiles.profiles.BydParts.notCompared(s) : null /* off, the car holds no speed: the same rule */);
        port.cap = c;
        return c;
    }

    /** PartsCapability's car for the Evo: the bypassed bydauto device calls, BYD's own visibility checks, and the two-second poll that finds the driver's changes. */
    private final class EvoPartsPort implements PartsCapability.Port {
        private static final long POLL_MS = 2000;
        private final Setting s;
        volatile PartsCapability cap;
        private Thread poller;
        private volatile boolean watching;

        EvoPartsPort(Setting s) { this.s = s; }

        /** A getter name, a raw feature id ("raw:NAME") or a fitment question ("hasFeature:NAME") on one device category. */
        private int get(String category, String call) throws CarException {
            EvoBypass.Category c = EvoBypass.Category.valueOf(category);
            if (call.startsWith("raw:")) return bypass.rawGet(c, call.substring(4));
            if (call.startsWith("hasFeature:")) return bypass.hasFeature(c, call.substring(11));
            return bypass.getInt(c, call);
        }

        private int set(String category, String call, int value) throws CarException {
            EvoBypass.Category c = EvoBypass.Category.valueOf(category);
            return call.startsWith("raw:") ? bypass.rawSet(c, call.substring(4), value) : bypass.setInt(c, call, value);
        }

        @Override public boolean connected() { return true; }

        @Override public boolean settingFitted() { return EvoBypass.platformPresent(); }

        /** BYD's own visibility checks for a part: every one must pass (a call the car does not answer fails it). */
        @Override public boolean fitted(PartsCapability.Part part) {
            for (String id : ((EvoWire.Part) part).gates) {
                if (!Gates.evoOk(id, (category, call, args) -> {
                    try { return get(category, call); } catch (CarException e) { return Gates.NO_ANSWER; }   // unreadable: not fitted
                })) return false;
            }
            return true;
        }

        @Override public int read(PartsCapability.Part part) throws CarException { return get(part.target, part.getter); }

        @Override public void write(PartsCapability.Part part, int raw) throws CarException {
            int rc = set(part.target, part.setter, raw);
            if (rc != 0) throw new CarException(s.label() + ": the car refused " + part.setter + "(" + raw + "): " + rc);
        }

        @Override public synchronized void listening(boolean any) {
            watching = any;
            if (!any || poller != null) return;
            poller = new Thread(() -> {
                Map<String, Object> last = null;
                while (watching) {
                    try {
                        Map<String, Object> now = cap.read();
                        if (last != null && !last.equals(now)) cap.changed(now);
                        last = now;
                    } catch (CarException e) { /* not readable this round */ }
                    try { Thread.sleep(POLL_MS); } catch (InterruptedException e) { break; }
                }
                synchronized (EvoPartsPort.this) { poller = null; }
            }, "driverprofiles-evo-poll-" + s.key);
            poller.setDaemon(true);
            poller.start();
        }
    }
}
