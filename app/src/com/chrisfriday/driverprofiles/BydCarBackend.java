package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.AlertCapability;
import com.chrisfriday.driverprofiles.profiles.DriveRequests;
import com.chrisfriday.driverprofiles.profiles.EchoFilter;
import com.chrisfriday.driverprofiles.profiles.Gates;
import com.chrisfriday.driverprofiles.profiles.HudAutoBrightness;
import com.chrisfriday.driverprofiles.profiles.LateReport;
import com.chrisfriday.driverprofiles.profiles.SeatFans;
import android.content.Context;

import com.chrisfriday.driverprofiles.profiles.Alerts;
import com.chrisfriday.driverprofiles.profiles.AmbientFitment;
import com.chrisfriday.driverprofiles.profiles.SeatHeatWire;
import com.chrisfriday.driverprofiles.profiles.WireCall;
import com.chrisfriday.driverprofiles.profiles.AppSettings;
import com.chrisfriday.driverprofiles.profiles.HudAutoTick;
import com.chrisfriday.driverprofiles.profiles.BydParts;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.PartsCapability;
import com.chrisfriday.driverprofiles.profiles.SpokenAlerts;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.MediaVolume;
import com.chrisfriday.driverprofiles.profiles.Movement;
import com.chrisfriday.driverprofiles.profiles.MovementWire;
import com.chrisfriday.driverprofiles.profiles.Scheduler;
import com.chrisfriday.driverprofiles.profiles.SealionPartsPort;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.Unsupported;
import com.chrisfriday.driverprofiles.profiles.SpecialMode;
import com.chrisfriday.driverprofiles.profiles.Wire;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The real car (spec 4.1).
 */
final class BydCarBackend implements CarBackend, RawCapabilities {
    private final Context app;
    private final Map<Setting, Capability> caps = new EnumMap<>(Setting.class);
    private final Map<Setting, Capability> hidden = new EnumMap<>(Setting.class);   // settings the car's definition does not list
    private final CopyOnWriteArrayList<CarListener> listeners = new CopyOnWriteArrayList<>();

    private final CarLink link;
    private final DriveRequests requests;

    BydCarBackend(Context app, CarLink link, DriveRequests requests) {
        this.link = link;
        this.requests = requests;
        this.app = app.getApplicationContext();
    }

    @Override public String name() { return "byd"; }

    private final Map<Setting, Capability> gated = new EnumMap<>(Setting.class);

    @Override public synchronized Capability capability(Setting s) {
        if (Cars.validationGate(app)) {
            Capability g = gated.get(s);
            if (g == null) { g = new com.chrisfriday.driverprofiles.profiles.GatedCapability(build(s), Cars.validation(app)); gated.put(s, g); }
            return g;
        }
        return ungatedCapability(s);
    }

    /** True for the driver-assistance settings: the app can only switch them off once or put them back as they were (DriveRequests), never choose a mode. */
    @Override public synchronized boolean offOnly(Setting s) { return Alerts.is(s); }

    @Override public com.chrisfriday.driverprofiles.profiles.SettingFacts facts(Setting s) { return com.chrisfriday.driverprofiles.profiles.SettingFacts.sealion(s); }

    /** What the validation tool talks to: every setting this backend can do, whatever the car's definition or the owner's checks say. */
    @Override public synchronized Capability rawCapability(Setting s) { return build(s); }

    private Capability ungatedCapability(Setting s) {
        // The car's definition (app/vehicles/*.json) says which settings this model has; one it does not list is not offered. Until the model
        // code has been read nothing is hidden.
        if (!VehicleDefs.has(app, s)) return hidden.computeIfAbsent(s, Unsupported::new);
        return build(s);
    }

    /** Settings the backend can do whatever the car's definition says (for the scenarios' dump and for checking a definition against the code). */
    synchronized java.util.List<Setting> supportedIgnoringModel() {
        java.util.List<Setting> out = new java.util.ArrayList<>();
        for (Setting s : Setting.values()) if (build(s).isSupported()) out.add(s);
        return out;
    }

    /** Fatigue or distraction warning: read from what driver monitoring's service last said, written to that service. */
    private final class DmsWarning implements Capability {
        private final Setting setting;
        private final boolean fatigue;
        DmsWarning(Setting s) { setting = s; fatigue = s == Setting.ADAS_FATIGUE; }
        private int reading() { return fatigue ? link.alerts.readings.fatigue : link.alerts.readings.attention; }
        @Override public Setting setting() { return setting; }
        @Override public boolean isSupported() { return reading() == 0 || reading() == 1; }
        @Override public java.util.Set<String> fields() { return java.util.Collections.singleton("on"); }
        @Override public Map<String, Object> read() throws CarException {
            if (!isSupported()) throw new CarException(setting.label() + " isn't readable on this car");
            return java.util.Collections.<String, Object>singletonMap("on", reading() == 1);
        }
        @Override public void write(Map<String, Object> v) throws CarException {
            Object on = v.get("on");
            if (!(on instanceof Boolean)) return;
            DmsClient d = link.dms;
            if (d == null || !d.setWarning(fatigue, (Boolean) on ? 1 : 0)) throw new CarException("the car isn't connected yet");
        }
        @Override public boolean asyncWrite() { return true; }   // the new reading arrives from the car's service a moment later
        @Override public void addListener(CarBackend.SettingListener l) { }
        @Override public void removeListener(CarBackend.SettingListener l) { }
    }

    private Capability build(Setting s) {
        Capability c = caps.get(s);
        if (c == null) {
            if (Alerts.is(s)) c = new AlertCapability(s, link.alerts, requests);
            else if (s == Setting.ADAS_FATIGUE || s == Setting.ADAS_DISTRACTION) c = new DmsWarning(s);
            else if (s == Setting.SEAT_CLIMATE) { c = new SeatFanCapability(); seatCap = (SeatFanCapability) c; }
            else if (s == Setting.AMBIENT) c = new AmbientCapability();
            else if (s == Setting.SCREEN_BRIGHTNESS) c = new ScreenBrightness();
            else if (s == Setting.TIME_FORMAT) c = new TimeFormat();
            else if (s == Setting.DISPLAY_MODE) c = new SecureIntSetting(s, "mode", true, "ui_night_mode");
            else if (s == Setting.ADAPTIVE_BRIGHTNESS) c = new AdaptiveBrightness();
            else if (s == Setting.KEY_SOUND) c = new KeySound();
            else if (s == Setting.SPOKEN_ALERTS) c = new SpokenAlertsSetting();
            else if (s == Setting.SCREENSAVER) c = new SecureIntSetting(s, "style", true, "byd_screensaver_mode");
            else if (s == Setting.MEDIA_VOLUME) c = new MediaVolume(new AudioVolume(app));  // spec 9.18
            else if (movement(s) != null) c = movement(s);
            else if (s == Setting.HUD && multi(s) != null) c = new HudAutoBrightness(multi(s), Cars.settings(app));
            else if (multi(s) != null) c = multi(s);
            else c = new Unsupported(s);
            caps.put(s, c);
        }
        return c;
    }

    /** From the gear and speed the service already takes; unknown until the first reading arrives. */
    @Override public CarState state() {
        return CarEvents.stateOf(link.live, System.currentTimeMillis(), Cars.driverRight(app));
    }

    /**
     * Read from the car now (seven read-only calls). No connection or no answer gives "not parked": nothing may move
     * on a guess (spec 4.4).
     */
    @Override public CarState freshState() {
        return CarEvents.stateOf(link.readNow(), System.currentTimeMillis(), Cars.driverRight(app));   // null while not connected: not parked
    }

    @Override public boolean stateKnown() {
        CarReading r = link.live;
        return r != null && System.currentTimeMillis() - r.wall <= CarEvents.MAX_READING_AGE_MS;
    }

    @Override public void addCarListener(CarListener l) { listeners.add(l); }

    @Override public void removeCarListener(CarListener l) { listeners.remove(l); }

    private CarReading lastReading;

    /** Called by the service after each reading of the car; a change from the previous reading is an event (CarEvents). */
    synchronized void onReading(CarReading cur) {
        CarReading prev = lastReading;
        lastReading = cur;
        if (prev == null || prev.memSlot != cur.memSlot) android.util.Log.w(Cars.TAG, "memory-slot state (raw, meaning unknown): " + cur.memSlot);
        if (prev == null || prev.power != cur.power || prev.gear != cur.gear || prev.lock != cur.lock || prev.doorLF != cur.doorLF || prev.doorRF != cur.doorRF || (prev.speed < 1) != (cur.speed < 1))
            android.util.Log.w(Cars.TAG, "car reading: power " + cur.power + " gear " + cur.gear + " speed " + cur.speed + " lock " + cur.lock + " doors LF " + cur.doorLF + " RF " + cur.doorRF + " (driver on the " + (Cars.driverRight(app) ? "right" : "left") + ")");
        CarEvents.diff(prev, cur, listeners, Cars.driverRight(app));
    }

    // ---- driver-assistance systems --------------------------------------------------------------

    // ---- seat fans (Proven) ------------------------------------------------------------------------

    private final class SeatFanCapability implements Capability {
        @Override public Setting setting() { return Setting.SEAT_CLIMATE; }

        @Override public boolean isSupported() { return true; }

        private String name(int level) { return SeatFans.name(level); }

        private int level(Object v) { return SeatFans.level(v); }

        private boolean heated;

        @Override public java.util.Set<String> fields() {
            AdasClient a = client();
            if (a != null) heated = SeatHeatWire.state(a::raw, true) > 0;
            java.util.Set<String> f = new java.util.LinkedHashSet<>(java.util.Arrays.asList("driverVent", "passengerVent"));
            if (heated) { f.add("driverHeat"); if (a == null || SeatHeatWire.state(a::raw, false) > 0) f.add("passengerHeat"); }
            return f;
        }

        @Override public Map<String, Object> read() {
            return read(false);
        }

        /** {@code live}: ask the car now for the ventilation too, instead of the service's last poll (a callback needs the present). */
        private Map<String, Object> read(boolean live) {
            Map<String, Object> m = new LinkedHashMap<>();
            AdasClient a = client();
            int dh = a == null ? -1 : SeatHeatWire.state(a::raw, true), ph = a == null ? -1 : SeatHeatWire.state(a::raw, false);
            if (dh > 0) m.put("driverHeat", SeatHeatWire.name(dh));
            m.put("driverVent", name(live && a != null ? a.seatFan(true) : link.alerts.seatDriver));
            if (ph > 0) m.put("passengerHeat", SeatHeatWire.name(ph));
            m.put("passengerVent", name(live && a != null ? a.seatFan(false) : link.alerts.seatPass));
            return m;
        }

        // "Settings last used" for seat heating and ventilation: the setting service announces changes the way hvac does
        // (ISettingAdapterCallback.onSettingStateChanged, the packet has the seat heating / ventilating fields), so, as for
        // climate, a moment after a burst we read the seats and report a change that is not this app's own write (6 s: the
        // ventilation goes through the service). The ids and which packet field carries which seat were NOT read from a car.
        private final CopyOnWriteArrayList<SettingListener> listeners = new CopyOnWriteArrayList<>();
        private final EchoFilter echo = new EchoFilter(CLOCK, SEAT_ECHO_MS);

        void carChanged() {
            if (listeners.isEmpty()) return;
            Map<String, Object> now = read(true);
            if (!echo.driverChanged(now)) return;
            android.util.Log.w(Cars.TAG, "car changed " + Setting.SEAT_CLIMATE.key + " (the driver): " + now);
            for (SettingListener l : listeners) l.onSettingChanged(Setting.SEAT_CLIMATE, new LinkedHashMap<>(now), true);
        }

        @Override public void write(Map<String, Object> v) throws CarException {
            echo.noteWrite();
            try { writeSeats(v); } finally { echo.noteWrite(); }
        }

        private void writeSeats(Map<String, Object> v) throws CarException {
            if (v.containsKey("driverVent")) requests.seat(true, level(v.get("driverVent")));
            if (v.containsKey("passengerVent")) requests.seat(false, level(v.get("passengerVent")));
            AdasClient a = client();
            if (a == null) return;
            for (WireCall c : SeatHeatWire.plan(v, a::raw)) need(a.raw(c.svc, c.name, c.args), c.label);
        }

        @Override public boolean asyncWrite() { return true; }

        @Override public void addListener(SettingListener l) {
            listeners.add(l);
            if (!echo.hasReading()) echo.seed(read(true));
        }

        @Override public void removeListener(SettingListener l) { listeners.remove(l); }
    }


    /** True once the service's connection to the car's adapter is up: until then the settings that call the car directly can't be read or written. */
    @Override public boolean ready() {
        AdasClient a = link.car;
        return a != null && a.isReady();
    }

    private AdasClient client() {
        AdasClient a = link.car;
        if (a == null || !a.isReady()) {
            try { requests.ensureService(); } catch (RuntimeException ignored) { }   // start or reconnect the service; this call reports "not yet"
            return null;
        }
        watchClimate(a);
        return a;
    }

    private static int need(int v, String what) throws CarException {
        if (v == Integer.MIN_VALUE) throw new CarException("the car didn't answer " + what);
        return v;
    }

    /** What this car's ambient lighting is and does (profiles/AmbientFitment); the capability and the editor share it. */
    private final AmbientFitment ambient = new AmbientFitment();

    @Override public com.chrisfriday.driverprofiles.profiles.AmbientPalette.Fit ambientFit() { return ambient.editorFit(); }

    private final class AmbientCapability implements Capability {
        @Override public Setting setting() { return Setting.AMBIENT; }

        /** The car's answers, or null while the service is not there. */
        private Gates.Reader reader() {
            AdasClient a = client();
            return a == null ? null : a::raw;
        }

        @Override public boolean isSupported() { return ambient.supported(reader()); }

        @Override public Map<String, Object> read() throws CarException {
            try { return ambient.read(reader()); }
            catch (AmbientFitment.Refused e) { throw new CarException(e.getMessage()); }
        }

        @Override public void write(Map<String, Object> v) throws CarException {
            AdasClient a = client();
            try {
                for (WireCall c : ambient.write(a == null ? null : a::raw, v)) need(a.raw(c.svc, c.name, c.args), c.label);
            } catch (AmbientFitment.Refused e) { throw new CarException(e.getMessage()); }
        }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }


    private final class ScreenBrightness implements Capability {
        private final android.content.ContentResolver cr = app.getContentResolver();

        @Override public Setting setting() { return Setting.SCREEN_BRIGHTNESS; }

        @Override public boolean isSupported() { return android.provider.Settings.System.canWrite(app); }

        @Override public Map<String, Object> read() throws CarException {
            Object v = Wire.codec(Setting.SCREEN_BRIGHTNESS, "level").decode(android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, -1));
            if (v == null) throw new CarException("the screen brightness couldn't be read");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("level", v);
            return m;
        }

        /** Never below 5 percent (the codec): a profile must not be able to leave the screen black. */
        @Override public void write(Map<String, Object> v) throws CarException {
            Integer n = Wire.codec(Setting.SCREEN_BRIGHTNESS, "level").encode(v.get("level"));
            if (n == null) return;
            try {
                if (!android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, n))
                    throw new CarException("the system refused the new screen brightness");
            } catch (SecurityException e) { throw new CarException("this app isn't allowed to change system settings (run the install script again)"); }
        }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }


    /** One integer Android setting that needs WRITE_SECURE_SETTINGS (global, or a BYD-private system key). Numbers are the Wire codec's. Not offered without the grant or while the key is absent. */
    private final class SecureIntSetting implements Capability {
        private final Setting s;
        private final String field, key;
        private final boolean global;
        private final android.content.ContentResolver cr = app.getContentResolver();

        SecureIntSetting(Setting s, String field, boolean global, String key) { this.s = s; this.field = field; this.global = global; this.key = key; }

        private int raw() { return global ? android.provider.Settings.Global.getInt(cr, key, -1) : android.provider.Settings.System.getInt(cr, key, -1); }

        @Override public Setting setting() { return s; }

        @Override public boolean isSupported() {
            return app.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED && Wire.codec(s, field).decode(raw()) != null;
        }

        @Override public Map<String, Object> read() throws CarException {
            Object v = Wire.codec(s, field).decode(raw());
            if (v == null) throw new CarException(s.label() + " couldn't be read");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put(field, v);
            return m;
        }

        @Override public void write(Map<String, Object> v) throws CarException {
            Integer n = Wire.codec(s, field).encode(v.get(field));
            if (n == null) return;
            try {
                boolean ok = global ? android.provider.Settings.Global.putInt(cr, key, n) : android.provider.Settings.System.putInt(cr, key, n);
                if (!ok) throw new CarException("the system refused the new " + s.label().toLowerCase());
            } catch (SecurityException | IllegalArgumentException e) { throw new CarException("this app isn't allowed to change " + s.label().toLowerCase() + " (run the install script again to grant it)"); }
        }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }

    /**
     * Adaptive Brightness: readable by anyone (system multimedia_brightness_linkage), writable only by the shell user, so a write goes through the car's shell
     * (CarShell.run: `settings put system ...`). Offered only while the car has let the app's key in (CarShell.allowed) and the setting reads 0 or 1. The
     * write needs a network connection, which the main thread (where a Load runs) must not make, so it is handed to a worker ({@link ShellWrite}) and read back
     * there; if adbd is off, the key is not trusted or the car does not take the value, the Load hears of it later.
     */
    private final class AdaptiveBrightness implements Capability {
        private final android.content.ContentResolver cr = app.getContentResolver();
        private final ShellWrite shell = new ShellWrite("shell.what.brightness", java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "driverprofiles-adaptive-brightness");
            t.setDaemon(true);
            return t;
        }), ShellWrite.WAIT_MS,
                problem -> { LateReport l = late; if (l != null) l.lateFailure(Setting.ADAPTIVE_BRIGHTNESS, problem); },
                problem -> { LateReport l = late; if (l != null) l.lateMismatch(Setting.ADAPTIVE_BRIGHTNESS, problem); });

        private int raw() { return android.provider.Settings.System.getInt(cr, "multimedia_brightness_linkage", -1); }

        @Override public Setting setting() { return Setting.ADAPTIVE_BRIGHTNESS; }

        @Override public boolean isSupported() { return Cars.shell(app).allowed() && Wire.codec(Setting.ADAPTIVE_BRIGHTNESS, "on").decode(raw()) != null; }

        @Override public Map<String, Object> read() throws CarException {
            Object v = Wire.codec(Setting.ADAPTIVE_BRIGHTNESS, "on").decode(raw());
            if (v == null) throw new CarException("adaptive brightness couldn't be read");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("on", v);
            return m;
        }

        @Override public void write(Map<String, Object> v) {
            final Object want = v.get("on");
            final Integer n = Wire.codec(Setting.ADAPTIVE_BRIGHTNESS, "on").encode(want);
            if (n == null) return;
            final String cmd = "settings put system multimedia_brightness_linkage " + n;
            shell.send(() -> {
                try { return Cars.shell(app).run(cmd); }
                catch (Exception e) { android.util.Log.w(Cars.TAG, "adaptive brightness write failed", e); throw e; }
            }, () -> raw() == n ? null : "on: Wrote " + want + ", car says " + Wire.codec(Setting.ADAPTIVE_BRIGHTNESS, "on").decode(raw()));
        }

        @Override public boolean asyncWrite() { return true; }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }

    private final class TimeFormat implements Capability {
        private final android.content.ContentResolver cr = app.getContentResolver();

        @Override public Setting setting() { return Setting.TIME_FORMAT; }

        /** The system setting is text ("12" or "24"); the codec's numbers are the same, and -1 stands for none or anything else. */
        private int raw() {
            String s = android.provider.Settings.System.getString(cr, "time_12_24");
            try { return s == null ? -1 : Integer.parseInt(s); } catch (NumberFormatException e) { return -1; }
        }

        @Override public boolean isSupported() { return android.provider.Settings.System.canWrite(app) && Wire.codec(Setting.TIME_FORMAT, "format").decode(raw()) != null; }

        @Override public Map<String, Object> read() throws CarException {
            Object v = Wire.codec(Setting.TIME_FORMAT, "format").decode(raw());
            if (v == null) throw new CarException("the time format couldn't be read");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("format", v);
            return m;
        }

        @Override public void write(Map<String, Object> v) throws CarException {
            Integer n = Wire.codec(Setting.TIME_FORMAT, "format").encode(v.get("format"));
            if (n == null) return;
            // BYD's own switch (BYDAutoTimeDevice.setTimeFormat, read from its Settings app) tells the instrument cluster first and writes the Android
            // setting second: the same two things, in the same order (a real Sealion 7 did not show the Android setting alone)
            DmsClient d = link.dms;
            String before = android.provider.Settings.System.getString(cr, "time_12_24");
            if (d != null) d.setClusterTimeFormat(n == 24);
            boolean put;
            try {
                put = android.provider.Settings.System.putString(cr, "time_12_24", String.valueOf(n));
            } catch (SecurityException | IllegalArgumentException e) {
                android.util.Log.w(Cars.TAG, "time format write: system setting refused: " + e);
                throw new CarException("this app isn't allowed to change system settings (run the install script again)");
            }
            android.util.Log.w(Cars.TAG, "time format write " + n + ": cluster service " + (d == null ? "not connected, so not told" : "told") + "; time_12_24 was '" + before + "', putString " + put
                    + ", reads '" + android.provider.Settings.System.getString(cr, "time_12_24") + "' now");
            if (!put) throw new CarException("the system refused the new time format");
        }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }

    /** Key sounds: the Android system setting sound_effects_enabled, a public key, so the modify-system-settings app-op is enough. */
    private final class KeySound implements Capability {
        private final android.content.ContentResolver cr = app.getContentResolver();

        private int raw() { return android.provider.Settings.System.getInt(cr, "sound_effects_enabled", -1); }

        @Override public Setting setting() { return Setting.KEY_SOUND; }

        @Override public boolean isSupported() { return android.provider.Settings.System.canWrite(app) && Wire.codec(Setting.KEY_SOUND, "on").decode(raw()) != null; }

        @Override public Map<String, Object> read() throws CarException {
            Object v = Wire.codec(Setting.KEY_SOUND, "on").decode(raw());
            if (v == null) throw new CarException("key sounds couldn't be read");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("on", v);
            return m;
        }

        @Override public void write(Map<String, Object> v) throws CarException {
            Integer n = Wire.codec(Setting.KEY_SOUND, "on").encode(v.get("on"));
            if (n == null) return;
            try {
                if (!android.provider.Settings.System.putInt(cr, "sound_effects_enabled", n)) throw new CarException("the system refused the new key sound setting");
            } catch (SecurityException | IllegalArgumentException e) { throw new CarException("this app isn't allowed to change system settings (run the install script again)"); }
        }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }

    /** Spoken alerts: BYD-private system settings ({@link SpokenAlerts}), readable by anyone and written by the shell user, as Adaptive Brightness is. */
    private final class SpokenAlertsSetting implements Capability {
        private final android.content.ContentResolver cr = app.getContentResolver();
        private final ShellWrite shell = new ShellWrite("shell.what.alerts", java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "driverprofiles-spoken-alerts");
            t.setDaemon(true);
            return t;
        }), ShellWrite.WAIT_MS,
                problem -> { LateReport l = late; if (l != null) l.lateFailure(Setting.SPOKEN_ALERTS, problem); },
                problem -> { LateReport l = late; if (l != null) l.lateMismatch(Setting.SPOKEN_ALERTS, problem); });

        private Map<String, Object> now() { return SpokenAlerts.read(key -> android.provider.Settings.System.getInt(cr, key, -1)); }

        @Override public Setting setting() { return Setting.SPOKEN_ALERTS; }

        @Override public boolean isSupported() { return Cars.shell(app).allowed() && !now().isEmpty(); }

        @Override public Map<String, Object> read() throws CarException {
            Map<String, Object> m = now();
            if (m.isEmpty()) throw new CarException("spoken alerts couldn't be read");
            return m;
        }

        @Override public void write(Map<String, Object> v) {
            final Map<String, Object> want = new LinkedHashMap<>(v);
            final String cmd = SpokenAlerts.command(want);
            if (cmd == null) return;
            shell.send(() -> {
                try { return Cars.shell(app).run(cmd); }
                catch (Exception e) { android.util.Log.w(Cars.TAG, "spoken alerts write failed", e); throw e; }
            }, () -> {
                Map<String, Object> got = now();
                for (Map.Entry<String, Object> e : want.entrySet()) if (!e.getValue().equals(got.get(e.getKey()))) return e.getKey() + ": Wrote " + e.getValue() + ", car says " + got.get(e.getKey());
                return null;
            });
        }

        @Override public boolean asyncWrite() { return true; }

        @Override public void addListener(SettingListener l) { }

        @Override public void removeListener(SettingListener l) { }
    }


    /** Told about writes that finish after the Load has moved on: a move that ends (problem null = it arrived), the shell write of Adaptive Brightness. */
    volatile LateReport late;
    /** How the last move of each setting ended, for DUMP: "moving", "reached", "stopped: ...", "didn't reach ...". */
    final Map<String, String> lastMovement = new java.util.concurrent.ConcurrentHashMap<>();

    private final Map<Setting, Capability> movements = new EnumMap<>(Setting.class);
    private Scheduler moveClock;   // one worker thread for watching every move; made when the first one is asked for

    /** Debug: one short press of a seat button, as My Car sends it (direction 1 or 2, then 0), and what the readings did. Parked only. Blocking. */
    String seatPulse(String field, int direction, int ms) {
        AdasClient a = link.car;
        if (a == null) return "the car isn't connected yet";
        if (direction != 1 && direction != 2) return "direction is 1 or 2";
        if (!freshState().movementAllowed()) return "not moved: park, with the driver's door shut";
        for (MovementWire.Axis x : MovementWire.axes(Setting.SEAT_POSITION)) {
            if (!x.field.equals(field)) continue;
            StringBuilder out = new StringBuilder(field + " " + direction + " for " + ms + " ms: before " + a.rawFloat(x.getterSvc, x.getter));
            try {
                a.raw(x.svc, x.jog, direction);
                android.os.SystemClock.sleep(Math.max(50, Math.min(500, ms)));
            } finally {
                a.raw(x.svc, x.jog, 0);
            }
            for (int i = 1; i <= 8; i++) {
                android.os.SystemClock.sleep(500);
                out.append(", ").append(i * 500).append(" ms ").append(a.rawFloat(x.getterSvc, x.getter));
            }
            return out.toString();
        }
        return "no such seat part";
    }

    /** Debug: one 300 ms press of turnRearviewMirror with an UNPROVEN number, then 0, and all four side mirror readings. Parked only. Blocking. */
    String mirrorPulse(int code) {
        AdasClient a = link.car;
        if (a == null) return "the car isn't connected yet";
        if (code < 1 || code > 8) return "number is 1 to 8";
        if (!freshState().movementAllowed()) return "not moved: park, with the driver's door shut";
        StringBuilder out = new StringBuilder(code + ": before " + mirrorReadings(a));
        int said;
        try {
            said = a.raw("setting", "turnRearviewMirror", code);
            android.os.SystemClock.sleep(300);
        } finally {
            a.raw("setting", "turnRearviewMirror", 0);
        }
        out.append(" (call answered ").append(said).append(')');
        for (int i = 1; i <= 4; i++) {
            android.os.SystemClock.sleep(1000);
            out.append(", ").append(i).append(" s ").append(mirrorReadings(a));
        }
        return out.toString();
    }

    @Override public String mirrorTiltReadings() {
        AdasClient a = link.car;
        if (a == null) return null;
        StringBuilder b = new StringBuilder(mirrorReadings(a));
        for (String getter : new String[]{"getRearViewEcuMirrorFlipState", "getOutsideMirrorSysWorkSts", "getRearViewMirrorFlip"})
            b.append(' ').append(getter).append('=').append(a.raw("setting", getter));
        return b.toString();
    }

    private String mirrorReadings(AdasClient a) {
        StringBuilder b = new StringBuilder();
        for (MovementWire.Axis x : MovementWire.axes(Setting.MIRROR_POSITION)) b.append(x.field).append('=').append(a.rawFloat(x.getterSvc, x.getter)).append(' ');
        return b.toString().trim();
    }

    private Capability movement(Setting s) {
        if (!MovementWire.has(s)) return null;
        if (movements.isEmpty()) {
            moveClock = new WorkerScheduler("driverprofiles-move");
            for (Setting m : Setting.values()) if (MovementWire.has(m)) movements.put(m, move(m));
        }
        return movements.get(s);
    }

    private Movement move(Setting s) {
        List<MovementWire.Axis> axes = MovementWire.axes(s);
        Movement.Axis[] rules = new Movement.Axis[axes.size()];
        for (int i = 0; i < rules.length; i++) rules[i] = axes.get(i).rule();
        Movement.Outcomes outcomes = new Movement.Outcomes() {
            @Override public void moving(Setting st) { lastMovement.put(st.key, "moving"); }
            @Override public void ended(Setting st, String text, String problem) {
                lastMovement.put(st.key, text);
                LateReport r = late;
                if (r != null) r.lateMismatch(st, problem);
            }
        };
        return new Movement(s, new MoveCar(s), moveClock, outcomes, line -> android.util.Log.w(Cars.TAG, line), MovementWire.parkRules(s), rules);
    }

    /** The Sealion's calls for one moving setting: what {@link Movement} asks of the car, by axis number, sent to the car's own services. */
    private final class MoveCar implements Movement.Car {
        private final Setting setting;
        private final List<MovementWire.Axis> axes;
        /** The car's own memory recall (the seat's "Position 1 / 2"), or null for a setting that has none. */
        private final String recallSvc, recallSetter;

        MoveCar(Setting s) {
            setting = s; axes = MovementWire.axes(s); recallSvc = MovementWire.recallService(s); recallSetter = MovementWire.recallSetter(s);
        }

        @Override public boolean enabled() { return true; }   // no owner's switch: the park rules are the guard

        @Override public boolean connected() { return client() != null; }

        @Override public Boolean fitted() {
            AdasClient a = client();
            if (a == null) return null;
            boolean ok = Gates.movementFitted(setting, a::raw);
            for (MovementWire.Axis x : axes) ok = ok && a.has(x.svc, x.setter) && a.has(x.getterSvc, x.getter);
            return ok;
        }

        @Override public boolean mayRecall() {
            if (recallSetter == null) return false;
            AdasClient a = client();
            return a == null || a.has(recallSvc, recallSetter);
        }

        @Override public float position(int i) {
            AdasClient a = link.car;
            if (a == null) return Float.NaN;
            MovementWire.Axis x = axes.get(i);
            if (x.floatGetter) return a.rawFloat(x.getterSvc, x.getter);
            int v = a.raw(x.getterSvc, x.getter);
            return v == Integer.MIN_VALUE ? Float.NaN : v;
        }

        @Override public void command(int i, int value) throws CarException {
            AdasClient a = link.car;
            if (a == null) throw new CarException("the car isn't connected yet");
            // on a real Sealion 7 (2026-12-07) the percent setters ran the seat far past the target, and the jog stop did not end it
            if (setting == Setting.SEAT_POSITION) throw new CarException("seat moves are switched off until they work on the car");
            need(a.raw(axes.get(i).svc, axes.get(i).setter, value), axes.get(i).setter);
            if (setting == Setting.SUNSHADE && value < 254) {
                // My Car sends 255 300 ms after every Open or Close click: the release that lets the car act on the percent
                final MovementWire.Axis x = axes.get(i);
                new Thread(() -> { android.os.SystemClock.sleep(300); AdasClient b = link.car; if (b != null) b.raw(x.svc, x.setter, 255); }, "sunshade-release").start();
            }
        }

        @Override public void press(int i, int direction) throws CarException {
            AdasClient a = link.car;
            if (a == null) throw new CarException("the car isn't connected yet");
            MovementWire.Axis x = axes.get(i);
            need(a.raw(x.svc, x.jog, direction == 1 ? x.raise : x.lower), x.jog);
        }

        @Override public void jog(int i) {
            AdasClient a = link.car;
            if (a != null) a.raw(axes.get(i).svc, axes.get(i).jog, 0);
        }

        @Override public void recall(int slot) throws CarException {
            AdasClient a = link.car;
            if (a == null) throw new CarException("the car isn't connected yet");
            need(a.raw(recallSvc, recallSetter, slot), recallSetter);
        }

        @Override public CarState freshState() { return BydCarBackend.this.freshState(); }
    }


    private static final String[] NAV_APPS = {"com.neusoft.na.navigation", "com.huawei.maps.auto.app", "com.byd.automap",
            "com.ts.carplay.app", "com.ts.androidauto.app", "net.zmap.znav.byd8155", "com.tmap.auto.byd"};

    private boolean hasNavApp() {
        for (String pkg : NAV_APPS) {
            try { app.getPackageManager().getPackageInfo(pkg, 0); return true; }
            catch (android.content.pm.PackageManager.NameNotFoundException e) { /* next */ }
        }
        return false;
    }

    private final Map<Setting, Capability> multis = new EnumMap<>(Setting.class);
    private final Map<Setting, SealionPartsPort> multiPorts = new EnumMap<>(Setting.class);

    private Capability multi(Setting s) {
        if (BydParts.parts(s).isEmpty()) return null;
        Capability c = multis.get(s);
        if (c == null) {
            // the Sealion's calls for the Parts, and what this car has of them (profiles/SealionPartsPort); the car comes from client(), which reconnects the service
            SealionPartsPort port = new SealionPartsPort(s, this::client, this::hasNavApp, CLOCK, line -> android.util.Log.w(Cars.TAG, line));
            PartsCapability cap = new PartsCapability(s, BydParts.parts(s), port, PartsCapability.Policy.STRICT, x -> { }, false, BydParts.notCompared(s));
            port.useGlobals(new SealionPartsPort.Globals() {
                private final android.content.ContentResolver cr = app.getContentResolver();
                @Override public int get(String key) { return android.provider.Settings.Global.getInt(cr, key, 0); }
                @Override public boolean canWrite() { return app.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED; }
                @Override public boolean put(String key, int v) {
                    try { return android.provider.Settings.Global.putInt(cr, key, v); }
                    catch (SecurityException | IllegalArgumentException e) { android.util.Log.w(Cars.TAG, "system setting " + key + ": " + e); return false; }
                }
            });
            port.bind(cap);
            multis.put(s, cap);
            multiPorts.put(s, port);
            c = cap;
        }
        return c;
    }

    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Seat ventilation goes through the setting service, so its echo window is longer than the climate's (SealionPartsPort.ECHO_MS). */
    private static final long SEAT_ECHO_MS = 6000;

    /** The monotonic clock the EchoFilters compare writes against; they never ask it to run anything later. */
    private static final Scheduler CLOCK = new Scheduler() {
        @Override public long now() { return android.os.SystemClock.elapsedRealtime(); }
        @Override public void after(long delayMs, Runnable r) { throw new UnsupportedOperationException(); }
    };

    /** The car announced a climate change: a moment later (the car sends several in a burst) see whether the driver did it. */
    private final Runnable climateChanged = () -> { SealionPartsPort p = multiPorts.get(Setting.CLIMATE); if (p != null) p.carChanged(); };

    private SeatFanCapability seatCap;
    private final Runnable seatChanged = () -> { SeatFanCapability c = seatCap; if (c != null) c.carChanged(); };

    private void watchClimate(AdasClient a) {
        a.setHvacTap(() -> { main.removeCallbacks(climateChanged); main.postDelayed(climateChanged, 700); });
        a.setSettingTap(() -> { main.removeCallbacks(seatChanged); main.postDelayed(seatChanged, 700); });
    }

}
