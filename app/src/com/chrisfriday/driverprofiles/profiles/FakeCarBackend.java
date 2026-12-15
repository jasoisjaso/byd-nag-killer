package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public final class FakeCarBackend implements CarBackend {

    public static final String FAULT_READBACK = "readback_mismatch";
    public static final String FAULT_SETTER_THROWS = "setter_throws";
    public static final String FAULT_CAPABILITY_VANISHES = "capability_vanishes";
    public static final String FAULT_EVENT_DELAY_OR_DROP = "event_delay_or_drop";

    private final Map<Setting, Map<String, Object>> values = new EnumMap<>(Setting.class);
    private final Set<Setting> unsupported = EnumSet.noneOf(Setting.class);
    private final Map<Setting, List<SettingListener>> settingListeners = new EnumMap<>(Setting.class);
    private final List<CarListener> carListeners = new CopyOnWriteArrayList<>();
    private final Set<String> faults = new java.util.TreeSet<>();
    private final List<Runnable> heldEvents = new ArrayList<>();
    private final Map<Setting, Capability> caps = new EnumMap<>(Setting.class);

    private CarState.Gear gear = CarState.Gear.P;
    private int speed = 0;
    private CarState.Power power = CarState.Power.OFF;
    private boolean door = false;
    private boolean manual = false;
    private SpecialMode mode = null;
    private boolean ready = true;
    /** Writes the app has made, newest last, so tests can assert "never wrote X". */
    private final List<String> writeLog = new ArrayList<>();

    public static final Set<Setting> NOT_ON_THE_PREMIUM = java.util.Collections.unmodifiableSet(
            EnumSet.of(Setting.WHEEL_HEAT, Setting.CLUSTER_THEME, Setting.NAV_VOLUME));

    /** What this fake car lacks. Starts as the premium's set above; {@link #useVehicle} replaces it with a vehicle file's notFitted list. */
    private Set<Setting> notFitted = NOT_ON_THE_PREMIUM;

    public FakeCarBackend() {
        reset();
    }

    /** Make the fake car the car a definition describes: its notFitted settings are the unsupported ones (one list, in the vehicle file). */
    public synchronized void useVehicle(VehicleDef d) {
        Set<Setting> n = EnumSet.noneOf(Setting.class);
        for (String k : d.notFitted) for (Setting s : Setting.values()) if (s.key.equals(k)) n.add(s);
        notFitted = n;
        reset();
    }

    /** Back to a parked, switched-off car with factory-ish settings. */
    public synchronized void reset() {
        values.clear();
        unsupported.clear();
        faults.clear();
        heldEvents.clear();
        writeLog.clear();
        gear = CarState.Gear.P;
        speed = 0;
        power = CarState.Power.OFF;
        door = false;
        manual = false;
        mode = null;
        for (Setting s : Setting.values()) values.put(s, s.defaults());
        unsupported.addAll(notFitted);
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }

    // ---- CarBackend ---------------------------------------------------------------------------

    @Override public String name() { return "fake"; }

    @Override public boolean simulated() { return true; }

    @Override public synchronized Capability capability(Setting s) {
        Capability c = caps.get(s);
        if (c == null) { c = new FakeCapability(s); caps.put(s, c); }
        return c;
    }

    @Override public synchronized CarState state() {
        return new CarState(gear, speed, power, door, manual, mode);
    }

    @Override public void addCarListener(CarListener l) { carListeners.add(l); }

    @Override public void removeCarListener(CarListener l) { carListeners.remove(l); }

    public synchronized List<String> writeLog() { return new ArrayList<>(writeLog); }

    public synchronized Set<String> faults() { return new java.util.TreeSet<>(faults); }

    private final class FakeCapability implements Capability {
        private final Setting s;
        FakeCapability(Setting s) { this.s = s; }

        @Override public Setting setting() { return s; }

        @Override public boolean isSupported() {
            synchronized (FakeCarBackend.this) { return !unsupported.contains(s); }
        }

        @Override public Map<String, Object> read() throws CarException {
            synchronized (FakeCarBackend.this) {
                if (unsupported.contains(s)) throw new CarException(s.key + " not supported");
                return new LinkedHashMap<>(values.get(s));
            }
        }

        @Override public void write(Map<String, Object> v) throws CarException {
            Map<String, Object> toFire;
            synchronized (FakeCarBackend.this) {
                if (unsupported.contains(s)) throw new CarException(s.key + " not supported");
                if (faults.contains(FAULT_SETTER_THROWS)) throw new CarException("fake setter threw for " + s.key);
                writeLog.add(s.key + "=" + MiniJson.write(v).replace("\n", "").replace("  ", ""));
                Map<String, Object> stored = new LinkedHashMap<>(values.get(s));
                stored.putAll(v);
                if (s == Setting.SEAT_POSITION && Setting.recallSlot(v) > 0) stored.putAll(MEMORY[Setting.recallSlot(v)]);   // the car goes where ITS slot says
                if (faults.contains(FAULT_READBACK)) perturb(stored);
                values.put(s, stored);
                toFire = new LinkedHashMap<>(stored);
            }
            fireSetting(s, toFire, false);
        }

        @Override public void addListener(SettingListener l) {
            synchronized (FakeCarBackend.this) {
                List<SettingListener> ls = settingListeners.get(s);
                if (ls == null) { ls = new CopyOnWriteArrayList<>(); settingListeners.put(s, ls); }
                ls.add(l);
            }
        }

        @Override public void removeListener(SettingListener l) {
            synchronized (FakeCarBackend.this) {
                List<SettingListener> ls = settingListeners.get(s);
                if (ls != null) ls.remove(l);
            }
        }
    }

    /** The fake car's own seat memory (SEED values, not the profile's): what "Position 1 / 2" recalls. Index 0 is unused. */
    static final Map<String, Object>[] MEMORY = memory();

    @SuppressWarnings("unchecked")
    private static Map<String, Object>[] memory() {
        return new Map[]{null,
                m("horizontal", 35, "backrest", 25, "height", 45, "headrestH", 40, "headrestV", 45, "legholder", 25, "sitpoint", 45, "lumbar", 35),
                m("horizontal", 65, "backrest", 55, "height", 20, "headrestH", 60, "headrestV", 55, "legholder", 15, "sitpoint", 55, "lumbar", 25)};
    }

    /** Change the first value so a read-back differs from what was written. */
    private static void perturb(Map<String, Object> v) {
        for (Map.Entry<String, Object> e : v.entrySet()) {
            Object o = e.getValue();
            if (o instanceof Integer) { e.setValue(((Integer) o) + 1); return; }
            if (o instanceof Boolean) { e.setValue(!((Boolean) o)); return; }
            if (o instanceof String) { e.setValue(o + "?"); return; }
        }
    }

    private void fireSetting(final Setting s, final Map<String, Object> v, final boolean external) {
        final List<SettingListener> ls;
        synchronized (this) {
            List<SettingListener> l = settingListeners.get(s);
            if (l == null || l.isEmpty()) return;
            ls = new ArrayList<>(l);
            if (faults.contains(FAULT_EVENT_DELAY_OR_DROP)) {
                heldEvents.add(new Runnable() {
                    @Override public void run() { for (SettingListener x : ls) x.onSettingChanged(s, v, external); }
                });
                return;
            }
        }
        for (SettingListener x : ls) x.onSettingChanged(s, v, external);
    }

    // ---- simulated events (the adb broadcast surface) -----------------------------------------

    /**
     * Run one simulated event. Events and their args:
     * power=off|acc|on; gear=P|R|N|D; speed=<kph>; door=open|closed; manual=on|off;
     * unlock=<keyType> [keyId]; bluetooth=connect|disconnect [name] [mac]; memory=<slot>;
     * setting=<key> [json]  (driver changed it with the car's own controls);
     * seat/mirrors=<json>  (shortcut for setting); support=<key> [yes|no];
     * mode=<camping|pet|...> [on|off]; fault=<name> | fault_clear=deliver|discard; reset.
     * @return a one-line description of what happened (for logcat)
     */
    public String command(String event, Map<String, String> a) {
        String v = a.get("value");
        switch (event) {
            case "reset": reset(); return "reset";
            case "power": return setPower(CarState.Power.valueOf(need(v, "value").toUpperCase()));
            case "gear": return setGear(CarState.Gear.valueOf(need(v, "value").toUpperCase()), null);
            case "speed": return setGear(null, Integer.parseInt(need(v, "value")));
            case "door": return setDoor("open".equals(need(v, "value")));
            case "manual": return setManual("on".equals(need(v, "value")));
            case "unlock": return unlock(need(v, "value"), a.get("keyid"));
            case "bluetooth": return bluetooth("connect".equals(need(v, "value")), a.get("name"), a.get("mac"));
            case "memory": return memory(Integer.parseInt(need(v, "value")));
            case "setting": return externalSetting(settingOf(need(a.get("key"), "key")), a.get("json"));
            case "seat": return externalSetting(Setting.SEAT_POSITION, v);
            case "mirrors": return externalSetting(Setting.MIRROR_POSITION, v);
            case "support": return support(settingOf(need(v, "value")), !"no".equals(a.get("state")));
            case "mode": return setMode(modeOf(need(v, "value")), !"off".equals(a.get("state")));
            case "fault": return fault(need(v, "value"), true);
            case "fault_clear": return clearFaults(v);
            default: throw new IllegalArgumentException("unknown event '" + event + "'");
        }
    }

    private static String need(String v, String what) {
        if (v == null || v.isEmpty()) throw new IllegalArgumentException("missing --es " + what);
        return v;
    }

    private static Setting settingOf(String key) {
        Setting s = Setting.byKey(key);
        if (s == null) throw new IllegalArgumentException("unknown setting '" + key + "'");
        return s;
    }

    private static SpecialMode modeOf(String key) {
        SpecialMode m = SpecialMode.byKey(key);
        if (m == null) throw new IllegalArgumentException("unknown mode '" + key + "'");
        return m;
    }

    /** Tests: pretend the car's connection is not up yet (the late-connect case), then bring it up. */
    public synchronized void setReady(boolean ready) { this.ready = ready; }

    @Override public synchronized boolean ready() { return ready; }

    public String setPower(CarState.Power p) {
        synchronized (this) {
            power = p;
            if (p == CarState.Power.OFF) { speed = 0; gear = CarState.Gear.P; }
        }
        for (CarListener l : carListeners) l.onPower(p);
        return "power " + p;
    }

    public String setGear(CarState.Gear g, Integer kph) {
        CarState.Gear gg;
        int ss;
        synchronized (this) {
            if (g != null) gear = g;
            if (kph != null) speed = kph;
            gg = gear;
            ss = speed;
        }
        for (CarListener l : carListeners) l.onGear(gg, ss);
        return "gear " + gg + " speed " + ss;
    }

    public String setDoor(boolean open) {
        synchronized (this) { door = open; }
        for (CarListener l : carListeners) l.onDriverDoor(open);
        return "driver door " + (open ? "open" : "closed");
    }

    public String setManual(boolean inUse) {
        synchronized (this) { manual = inUse; }
        for (CarListener l : carListeners) l.onManualSwitch(inUse);
        return "manual switch " + (inUse ? "pressed" : "released");
    }

    public String unlock(String keyType, String keyId) {
        for (CarListener l : carListeners) l.onUnlock(keyType, keyId == null ? "" : keyId);
        return "unlock " + keyType + " " + keyId;
    }

    public String bluetooth(boolean connected, String name, String mac) {
        for (CarListener l : carListeners) l.onBluetooth(connected, name == null ? "" : name, mac == null ? "" : mac);
        return "bluetooth " + (connected ? "connected " : "disconnected ") + name + " " + mac;
    }

    public String memory(int slot) {
        for (CarListener l : carListeners) l.onMemorySlot(slot);
        return "memory slot " + slot;
    }

    /** The driver changed a setting with the car's own controls: store it and fire an external event. */
    public String externalSetting(Setting s, String json) {
        Map<String, Object> v = json == null ? new LinkedHashMap<String, Object>() : MiniJson.parseObject(json);
        Map<String, Object> stored;
        synchronized (this) {
            stored = new LinkedHashMap<>(values.get(s));
            stored.putAll(v);
            if (s == Setting.SEAT_POSITION && !v.containsKey("recall")) stored.put("recall", "saved");   // the driver used the seat's own switch
            values.put(s, stored);
        }
        fireSetting(s, new LinkedHashMap<>(stored), true);
        return "external " + s.key + " " + stored;
    }

    public String support(Setting s, boolean yes) {
        synchronized (this) {
            if (yes) unsupported.remove(s); else unsupported.add(s);
        }
        for (CarListener l : carListeners) l.onSupportChanged(s, yes);
        return s.key + (yes ? " supported" : " not supported");
    }

    public String setMode(SpecialMode m, boolean on) {
        synchronized (this) {
            if (on) mode = m; else if (mode == m) mode = null;
        }
        for (CarListener l : carListeners) l.onSpecialMode(m, on);
        return "mode " + m.key + (on ? " on" : " off");
    }

    public String fault(String name, boolean on) {
        List<Setting> vanished = new ArrayList<>();
        synchronized (this) {
            switch (name) {
                case FAULT_READBACK: case FAULT_SETTER_THROWS: case FAULT_EVENT_DELAY_OR_DROP:
                    if (on) faults.add(name); else faults.remove(name);
                    break;
                case FAULT_CAPABILITY_VANISHES:
                    // a supported capability becomes unsupported mid-session: the first supported one
                    // that has a value ticked is the interesting one, but "any" is enough for the fake.
                    for (Setting s : Setting.values()) {
                        if (!unsupported.contains(s)) { unsupported.add(s); vanished.add(s); break; }
                    }
                    break;
                default: throw new IllegalArgumentException("unknown fault '" + name + "'");
            }
        }
        for (Setting s : vanished) for (CarListener l : carListeners) l.onSupportChanged(s, false);
        return "fault " + name + (vanished.isEmpty() ? "" : " (" + vanished.get(0).key + " vanished)");
    }

    /** Clear all faults. value "deliver" sends held events late; anything else drops them. */
    public String clearFaults(String how) {
        List<Runnable> held;
        synchronized (this) {
            faults.clear();
            held = new ArrayList<>(heldEvents);
            heldEvents.clear();
        }
        if ("deliver".equals(how)) for (Runnable r : held) r.run();
        return "faults cleared, " + held.size() + " held events " + ("deliver".equals(how) ? "delivered" : "dropped");
    }

    /** Fake car part of the DUMP output. */
    public synchronized Map<String, Object> dump() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("gear", gear.name());
        out.put("speed", speed);
        out.put("power", power.name());
        out.put("driverDoorOpen", door);
        out.put("manualSwitch", manual);
        out.put("mode", mode == null ? null : mode.key);
        List<Object> f = new ArrayList<Object>(faults);
        out.put("faults", f);
        List<Object> un = new ArrayList<>();
        for (Setting s : unsupported) un.add(s.key);
        out.put("unsupported", un);
        Map<String, Object> vs = new LinkedHashMap<>();
        for (Setting s : Setting.values()) vs.put(s.key, new LinkedHashMap<>(values.get(s)));
        out.put("settings", vs);
        out.put("writes", new ArrayList<Object>(writeLog));
        return out;
    }
}
