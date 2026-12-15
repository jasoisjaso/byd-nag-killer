package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.MovementWire;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * Raw-binder client for the lane-assist, speed-limit chime and child-detection alerts on the
 * Sealion 7.
 */
final class AdasClient implements com.chrisfriday.driverprofiles.profiles.CarReads.Car {
    static final String TAG = DmsClient.TAG;

    private static final String ADAPTER_DESC = "com.ts.lib.caradapter.ICarAdapterService";
    private static final String ASSIST_DESC = "com.ts.lib.caradapter.assist.ICarAssistAdapterService";
    private static final String SETTING_DESC = "com.ts.lib.caradapter.setting.ISettingService";
    private static final String BODY_DESC = "com.ts.lib.caradapter.body.ICarBodyService";
    private static final String GENERAL_DESC = "com.ts.lib.caradapter.general.ICarGeneralService";
    private static final String CABIN_DESC = "com.ts.lib.caradapter.cabin.ICabinService";
    private static final String SENSOR_DESC = "com.ts.lib.caradapter.sensor.ICarSensorService";
    static final String[][] BUILT_IN = {
            {"getLaneAssistType", "11"}, {"setLaneAssistType", "12"},
            {"getTsrLitSpdChgSwitchState", "64"}, {"setTsrLitSpdChgSwitchState", "65"},
            {"setIntelligentSpeedLimitAlertState", "22"},
            {"getIntelligentSpeedLimitAlert2D5State", "71"}, {"getIntelligentSpeedLimitAlert2B4State", "72"},
            {"getCpdStatus", "187"}, {"setCpdStatus", "185"},
            {"getFrontTrafficBrakeAlertState", "53"}, {"setFrontTrafficBrakeAlertState", "54"},
            {"setEmergencyLaneAssistanceState", "35"},
            {"getEmergencyLaneAssistance32FState", "79"}, {"getEmergencyLaneAssistance2F0State", "80"},
            {"getAiEmergencyBrakeState", "46"}, {"setAiEmergencyBrakeState", "47"},
    };
    static final String[][] BUILT_IN_SEAT = {
            {"getSeatVentilatingState", "354"}, {"getSeatVentilatingNotL1PState", "462"},
            {"setSeatVentilatingStateDriver", "358"}, {"setSeatVentilatingStatePassenger", "359"},
            {"getPowerLevel", "304"},
    };
    /** Gear and speed (read only, proven on the owner's car 2026-11-11 while driving). */
    static final String[][] BUILT_IN_TRIP = {{"getGear", "116"}, {"getCurrentSpeed", "12"}};
    static final int POWER_ON_RAW = com.chrisfriday.driverprofiles.profiles.AlertTick.POWER_ON_RAW;
    // ---- change events (item 2): the car tells us when gear, power, door or lock changed, so we read now instead of at the next poll ----
    /** Property ids worth a re-read (from BYD's framework: gearbox, doorlock, bodywork callbacks). Speed is left out: it changes many times a second. */
    static final java.util.Set<Integer> CABIN_IDS = new java.util.HashSet<>(java.util.Arrays.asList(557857290, 557856514));   // gear, left-front lock
    static final java.util.Set<Integer> BODY_IDS = new java.util.HashSet<>(java.util.Arrays.asList(557862927, 557862943, 557862944));   // power level, front doors
    private static final String CABIN_CB_DESC = "com.ts.lib.caradapter.cabin.ICabinStateCallback";
    private static final String BODY_CB_DESC = "com.ts.lib.caradapter.body.ICarBodyCallback";

    /** Every property id the car announces on the cabin and body callbacks, watched or not (the probe records them all). */
    interface RawSink { void onEvent(String service, int id); }
    private volatile RawSink rawSink;
    void setRawSink(RawSink r) { rawSink = r; }

    /** The sensor getters that answer an int (the rest of that service answers floats): the light level is 1..5. */
    static final java.util.Set<String> SENSOR_INT_GETTERS = new java.util.HashSet<>(java.util.Arrays.asList("getLightIntensity"));

    /** The attached binder of one of the car's services, by the name the adapter hands it out under; null while it is not attached. */
    private IBinder binder(String svc) {
        switch (svc) {
            case "assist": return assist;
            case "setting": return setting;
            case "body": return body;
            case "general": return general;
            case "cabin": return cabin;
            case "sensor": return sensor;
            default: return extra.get(svc);
        }
    }

    /** The interface token of one of the car's services, or null for a name this app does not know. */
    private static String descriptor(String svc) {
        switch (svc) {
            case "assist": return ASSIST_DESC;
            case "setting": return SETTING_DESC;
            case "body": return BODY_DESC;
            case "general": return GENERAL_DESC;
            case "cabin": return CABIN_DESC;
            case "sensor": return SENSOR_DESC;
            default:
                for (String[] x : EXTRA) if (x[0].equals(svc)) return x[1];
                return null;
        }
    }

    String probeRead(String svc, String method) {
        String desc = descriptor(svc);
        if (desc == null) return null;
        Codes c = Codes.get();
        IBinder b = binder(svc);
        int code = c.code(c.iface(svc), method);
        if (b == null || code <= 0) return null;
        if ((svc.equals("sensor") && !SENSOR_INT_GETTERS.contains(method)) || MovementWire.isFloat(method)) { float f = callFloat(b, desc, code, method); return Float.isNaN(f) ? null : String.valueOf(f); }
        int v = call(b, desc, code, method, null);
        return v == Integer.MIN_VALUE ? null : String.valueOf(v);
    }

    /**
     * A no-argument getter that answers a byte array (cabin.getAccountMessage), by name, for the probe: the length, a one-letter class for each byte
     * (0 zero, p printable ASCII, x anything else) and a checksum, never the bytes themselves (an account id may be in there). The shape is what is
     * needed to guess the format and the checksum shows when the content changes. Null when the car lacks the getter, isn't attached or gave no answer.
     * Read-only.
     */
    String probeShape(String svc, String method) {
        if (!svc.equals("cabin")) return null;
        Codes c = Codes.get();
        int code = c.code(c.cabin, method);
        if (cabin == null || code <= 0) return null;
        byte[] reply = BinderCall.to(cabin, CABIN_DESC, code).label("car call " + svc + "." + method).readBytes();
        return reply == null ? null : ProbeLog.shapeOf(reply);
    }

    private static final String[][] EXTRA = {
            {"selfstudy", "com.ts.lib.caradapter.selfstudy.ISelfStudyService"},
            {"hvac", "com.ts.lib.caradapter.hvac.IHvacAdapterService"},
            {"drive_mode", "com.ts.lib.caradapter.drivemode.IDriveModeService"},
    };
    private final java.util.Map<String, IBinder> extra = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Any call that takes ints and answers an int, by name: {@code raw("setting", "setIALColor", 3, 64, 0)}. The number is
     * looked up in the car's own jar; a car that lacks the call, a service that isn't attached or a failed call all give
     * Integer.MIN_VALUE and nothing is sent. This is how the newer settings (ambient lighting and the ones after it) reach
     * the car, with the same arguments BYD's own screens send.
     */
    @Override public int raw(String svc, String method, int... args) {
        Codes c = Codes.get();
        String desc = descriptor(svc);
        if (desc == null || !"car".equals(c.source)) return Integer.MIN_VALUE;   // no built-in numbers for these: never guess one
        IBinder b = binder(svc);
        Integer code = c.iface(svc).get(method);
        if (b == null || code == null || code <= 0) return Integer.MIN_VALUE;
        return BinderCall.to(b, desc, code).label("car call " + svc + "." + method + java.util.Arrays.toString(args))
                .writeInts(args).readInt(Integer.MIN_VALUE);
    }

    /** A no-argument getter that answers a float (the seat and mirror positions, the speed), by name; NaN when the car lacks it, isn't attached or didn't answer. */
    @Override public float rawFloat(String svc, String method) {
        Codes c = Codes.get();
        String desc = descriptor(svc);
        if (desc == null || !"car".equals(c.source)) return Float.NaN;
        IBinder b = binder(svc);
        Integer code = c.iface(svc).get(method);
        if (b == null || code == null || code <= 0) return Float.NaN;
        return callFloat(b, desc, code, method);
    }

    /** True when this car's jar has the call at all (whether or not the service is attached yet). */
    @Override public boolean has(String svc, String method) {
        Codes c = Codes.get();
        return "car".equals(c.source) && c.iface(svc).containsKey(method);
    }

    /**
     * The Car probe's ear for events whose value matters: the digital key's on the assist service (KeyEvents) and seat memory's on the setting service
     * (MemoryEvents). The value is null where the packet carries none or can't be read.
     */
    interface ValueSink { void onValue(String service, int propertyId, String value); }
    private volatile ValueSink valueSink;
    private EventPacket keyPacket, memoryPacket;
    private boolean memorySubscribed;
    private IBinder assistCb;
    private static final String ASSIST_CB_DESC = "com.ts.lib.caradapter.assist.ICarAssistAdapterCallback";

    /** Set before connect(). Without one the assist service's events are not subscribed to at all: the app itself listens for none of them. */
    void setValueSink(ValueSink s) { valueSink = s; }

    /** "yes", or why the key events can't be recorded or read, for the probe's report. */
    String keyEventState() {
        if (assistCb == null) return "NOT SUBSCRIBED: this car has no assist callback, or the car refused";
        return keyPacket.error == null ? "subscribed, values read with this car's packet class" : "subscribed, but values can't be read: " + keyPacket.error;
    }

    /** The same for the seat memory events. */
    String memoryEventState() {
        if (!memorySubscribed) return "NOT SUBSCRIBED: this car has no setting callback, or the car refused";
        return memoryPacket.error == null ? "subscribed, values read with this car's packet class" : "subscribed, but values can't be read: " + memoryPacket.error;
    }

    /** Our end of the assist callback: the property that changed, its status, then the packet. */
    private final class AssistCb extends android.os.Binder {
        private final int stateCode;
        AssistCb(int stateCode) { this.stateCode = stateCode; }
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) { reply.writeString(ASSIST_CB_DESC); return true; }
            try {
                if (code == stateCode) {
                    data.enforceInterface(ASSIST_CB_DESC);
                    int id = data.readInt();
                    data.readInt();   // the property's status
                    RawSink rs = rawSink; if (rs != null) rs.onEvent("assist", id);
                    ValueSink vs = valueSink; if (vs != null && KeyEvents.isKey(id)) vs.onValue("assist", id, keyPacket.read(data, KeyEvents.field(id)));
                }
                if ((flags & FLAG_ONEWAY) == 0 && reply != null) reply.writeNoException();
            } catch (Throwable t) { Log.w(TAG, "assist event callback failed: " + t); }
            return true;
        }
    }

    /** Listen to the assist service's changes, for the probe. Reads only: it registers a callback and sends nothing to the car. */
    private void subscribeKeys(IBinder svc) {
        Codes c = Codes.get();
        try {
            int state = c.callbacks.containsKey("onCarAssistStateChanged") ? c.callbacks.get("onCarAssistStateChanged") : -1;
            Integer sub = c.assist.get("subscribeCarAssistCallback");
            if (svc == null || state <= 0 || sub == null || sub <= 0) return;
            keyPacket = new EventPacket(EventPacket.ASSIST);
            AssistCb cb = new AssistCb(state);
            boolean ok = subscribeOne(svc, ASSIST_DESC, sub, cb);
            Log.w(TAG, "subscribe assist events: " + ok);
            if (ok) assistCb = cb;
        } catch (Throwable t) { Log.w(TAG, "assist event subscription failed: " + t); }
    }

    interface EventTap { void onCarEvent(); }
    private volatile EventTap tap;
    private volatile int eventsSeen;
    private IBinder cabinCb, bodyCb;

    void setEventTap(EventTap t) { tap = t; }

    /** Told whenever the car announces any climate change (hvac callback), whoever caused it. */
    private volatile EventTap hvacTap;
    private IBinder hvacCb;
    private static final String HVAC_CB_DESC = "com.ts.lib.caradapter.hvac.IHvacAdapterCallback";
    void setHvacTap(EventTap t) { hvacTap = t; }

    /** Told whenever the car announces any change on the setting service (seat heating and ventilation among them), whoever caused it. */
    private volatile EventTap settingTap;
    private IBinder settingCb;
    void setSettingTap(EventTap t) { settingTap = t; }

    /** How many change events the car has sent us (for the car report and tests). */
    int eventsSeen() { return eventsSeen; }

    /** Our end of a car callback: it only has to notice WHICH property changed, so it ignores the packet unless the probe wants a seat memory value. */
    private final class Cb extends android.os.Binder {
        final String name, desc; final int stateCode; final java.util.Set<Integer> ids;
        Cb(String name, String desc, int stateCode, java.util.Set<Integer> ids) { this.name = name; this.desc = desc; this.stateCode = stateCode; this.ids = ids; }
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) { reply.writeString(desc); return true; }
            try {
                if (code == stateCode) {
                    data.enforceInterface(desc);
                    int id = data.readInt();
                    RawSink rs = rawSink; if (rs != null) rs.onEvent(name, id);
                    ValueSink vs = valueSink;
                    PacketField memory = vs != null && name.equals("setting") ? MemoryEvents.field(id) : null;
                    if (memory != null) {
                        data.readInt();   // the property's status
                        vs.onValue(name, id, memoryPacket.read(data, memory));
                    }
                    if (ids == null) { EventTap t = name.equals("setting") ? settingTap : hvacTap; if (t != null) t.onCarEvent(); }   // climate, seat comfort: every property counts
                    else if (ids.contains(id)) { eventsSeen++; EventTap t = tap; if (t != null) t.onCarEvent(); }
                }
                if ((flags & FLAG_ONEWAY) == 0 && reply != null) reply.writeNoException();
            } catch (Throwable t) { Log.w(TAG, "car event callback failed: " + t); }
            return true;
        }
    }

    private void subscribeEvents(IBinder cab, IBinder bod) {
        Codes c = Codes.get();
        try {
            int cs = c.callbacks.containsKey("onCabinStateChanged") ? c.callbacks.get("onCabinStateChanged") : -1;
            int bs = c.callbacks.containsKey("onCarBodyStateChanged") ? c.callbacks.get("onCarBodyStateChanged") : -1;
            int cabSub = c.code(c.cabin, "subscribeCabinCallback"), bodSub = c.code(c.body, "subscribeCarBodyCallback");
            if (cab != null && cs > 0 && cabSub > 0) { Cb cb = new Cb("cabin", CABIN_CB_DESC, cs, CABIN_IDS); cabinCb = cb; Log.w(TAG, "subscribe cabin events: " + subscribeOne(cab, CABIN_DESC, cabSub, cb)); }
            if (bod != null && bs > 0 && bodSub > 0) { Cb cb = new Cb("body", BODY_CB_DESC, bs, BODY_IDS); bodyCb = cb; Log.w(TAG, "subscribe body events: " + subscribeOne(bod, BODY_DESC, bodSub, cb)); }
            IBinder hv = extra.get("hvac");
            int hs = c.callbacks.containsKey("onHvacStateChanged") ? c.callbacks.get("onHvacStateChanged") : -1;
            Integer hvSub = c.iface("hvac").get("subscribeHvacCallback");
            if (hv != null && hs > 0 && hvSub != null && hvSub > 0) { Cb cb = new Cb("hvac", HVAC_CB_DESC, hs, null); hvacCb = cb; Log.w(TAG, "subscribe hvac events: " + subscribeOne(hv, "com.ts.lib.caradapter.hvac.IHvacAdapterService", hvSub, cb)); }
            IBinder st = setting;
            int ss = c.callbacks.containsKey("onSettingStateChanged") ? c.callbacks.get("onSettingStateChanged") : -1;
            Integer seSub = c.setting.get("subscribeSettingCallback");
            if (st != null && ss > 0 && seSub != null && seSub > 0) {
                if (valueSink != null) memoryPacket = new EventPacket(EventPacket.SETTING);   // before the first event can arrive
                Cb cb = new Cb("setting", "com.ts.lib.caradapter.setting.ISettingAdapterCallback", ss, null); settingCb = cb;
                boolean ok = subscribeOne(st, SETTING_DESC, seSub, cb);
                memorySubscribed = ok && memoryPacket != null;
                Log.w(TAG, "subscribe setting events: " + ok);
            }
        } catch (Throwable t) { Log.w(TAG, "event subscription failed, polling only: " + t); }
    }

    private static boolean subscribeOne(IBinder svc, String desc, int code, IBinder cb) {
        return BinderCall.to(svc, desc, code).label("subscribe call").writeBinder(cb).readBoolean(false);
    }

    private final Context ctx;
    private volatile IBinder assist, setting, body, general, cabin, sensor;
    private boolean bound;
    /** Bumped by disconnect(): an attach thread from an older binding must not publish. */
    private int generation;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, final IBinder adapter) {
            final int gen;
            synchronized (AdasClient.this) {
                gen = generation;
            }
            new Thread(() -> attach(adapter, gen), "driverprofiles-adas").start();
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            Log.w(TAG, "CarAdapterService disconnected");
            assist = null;
            setting = null;
            body = null;
            general = null;
            cabin = null;
            sensor = null;
            extra.clear();
        }
    };

    AdasClient(Context c) {
        ctx = c.getApplicationContext();
    }

    boolean isReady() {
        return assist != null;
    }

    synchronized void connect() {
        if (assist != null || bound) return;
        Intent i = new Intent("com.ts.lib.caradapter.ICarAdapterService");
        i.setClassName("com.ts.appservice.caradapter", "com.ts.appservice.caradapter.CarAdapterService");
        try {
            bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) {
            Log.w(TAG, "adas bind failed: " + e);
            bound = false;
        }
        Log.w(TAG, "adas bindService -> " + bound);
    }

    synchronized void disconnect() {
        generation++;
        if (assistCb != null) {   // the adapter holds a callback until it is taken back or this process dies
            Integer un = Codes.get().assist.get("unsubscribeCarAssistCallback");
            if (assist != null && un != null && un > 0) subscribeOne(assist, ASSIST_DESC, un, assistCb);
            assistCb = null;
        }
        assist = null;
        setting = null;
        body = null;
        general = null;
        cabin = null;
        sensor = null;
        extra.clear();
        if (bound) {
            try {
                ctx.unbindService(conn);
            } catch (RuntimeException ignored) {
            }
            bound = false;
        }
    }

    private void attach(IBinder adapter, int gen) {
        Codes.get();                            // read the car's command numbers before first use
        IBinder b = sub(adapter, "assist");   // binder call: off the main thread
        IBinder st = sub(adapter, "setting");
        IBinder bo = sub(adapter, "body");
        IBinder ge = sub(adapter, "general");
        IBinder ca = sub(adapter, "cabin");
        IBinder se = sub(adapter, "sensor");
        java.util.Map<String, IBinder> ex = new java.util.HashMap<>();
        for (String[] x : EXTRA) { IBinder xb = sub(adapter, x[0]); if (xb != null) ex.put(x[0], xb); }
        synchronized (this) {
            if (gen != generation) return;      // disconnect() ran meanwhile
            if (b != null) {
                assist = b;
                setting = st;
                body = bo;
                general = ge;
                cabin = ca;
                sensor = se;
                extra.clear();
                extra.putAll(ex);
            } else {
                disconnect();                   // lookup failed: unbind so connect() retries
                return;
            }
        }
        subscribeEvents(ca, bo);                // after publishing: a failure here never costs the polling path
        if (valueSink != null) subscribeKeys(b);
    }

    private static IBinder sub(IBinder adapter, String name) {
        BinderCall ask = BinderCall.to(adapter, ADAPTER_DESC, Codes.get().adapterLookup).label("car adapter '" + name + "' attach").writeString(name);
        IBinder b = ask.readBinder();
        if (ask.thrown() == null) Log.w(TAG, "car adapter '" + name + "' binder " + (b != null ? "attached" : "NULL"));
        return b;
    }

    /** Returns the int reply, or Integer.MIN_VALUE on any failure. */
    private int call(String method, Integer arg) {
        return call(assist, ASSIST_DESC, Codes.get().code(method), method, arg);
    }

    private static int call(IBinder b, String desc, int code, String method, Integer arg) {
        if (b == null) return Integer.MIN_VALUE;
        if (code <= 0) return Integer.MIN_VALUE;
        BinderCall c = BinderCall.to(b, desc, code).label("adas call " + method + "(" + code + ")");
        if (arg != null) c.writeInt(arg);
        return c.readInt(Integer.MIN_VALUE);
    }

    int assistCall(String method, Integer arg) {
        return call(method, arg);
    }

    private int settingCall(String method, Integer arg) {
        Codes c = Codes.get();
        return call(setting, SETTING_DESC, c.code(c.setting, method), method, arg);
    }

    /** Seat fan level SeatFans.OFF/LOW/HIGH, or -1 unknown. driver true = driver's seat. */
    int seatFan(boolean driver) {
        int raw = settingCall(com.chrisfriday.driverprofiles.profiles.SeatFans.ventGetter(driver), null);
        return com.chrisfriday.driverprofiles.profiles.SeatFans.fromRead(raw);
    }

    /** Write a seat fan level (SeatFans.OFF/LOW/HIGH). */
    int setSeatFan(boolean driver, int level) {
        return settingCall(com.chrisfriday.driverprofiles.profiles.SeatFans.ventSetter(driver), com.chrisfriday.driverprofiles.profiles.SeatFans.toWrite(level));
    }

    /** Raw power level (3 = car on), Integer.MIN_VALUE when it can't be read. */
    int powerRaw() {
        Codes c = Codes.get();
        return call(body, BODY_DESC, c.code(c.body, "getPowerLevel"), "getPowerLevel", null);
    }

    /** Float reply of a no-argument getter, NaN on any failure or missing command. */
    private static float callFloat(IBinder b, String desc, int code, String method) {
        if (b == null || code <= 0) return Float.NaN;
        return BinderCall.to(b, desc, code).label("trip call " + method + "(" + code + ")").readFloat(Float.NaN);
    }

    private static int orMinus(int v) {
        return v == Integer.MIN_VALUE ? -1 : v;
    }

    /** Gear and speed: two read-only calls. Values the car can't give come back NaN / -1. */
    CarReading readCar() {
        Codes c = Codes.get();
        CarReading r = new CarReading();
        r.wall = System.currentTimeMillis();
        r.gear = orMinus(call(cabin, CABIN_DESC, c.code(c.cabin, "getGear"), "getGear", null));
        r.speed = CarReading.speed(callFloat(sensor, SENSOR_DESC,
                c.code(c.sensor, "getCurrentSpeed"), "getCurrentSpeed"));
        int pw = powerRaw();
        r.power = CarReading.power(pw);
        int lk = orMinus(call(cabin, CABIN_DESC, c.code(c.cabin, "getDoorLockStatusAreaLeftFront"), "getDoorLockStatusAreaLeftFront", null));
        r.lock = CarReading.lock(lk);
        int dl = orMinus(call(body, BODY_DESC, c.code(c.body, "getDoorStateLeftFront"), "getDoorStateLeftFront", null));
        int dr = orMinus(call(body, BODY_DESC, c.code(c.body, "getDoorStateRightFront"), "getDoorStateRightFront", null));
        r.doorLF = CarEvents.doorFromRaw(dl);
        r.doorRF = CarEvents.doorFromRaw(dr);
        r.memSlot = orMinus(call(body, BODY_DESC, c.code(c.body, "getMainSaveOrRecoverState"), "getMainSaveOrRecoverState", null));
        return r;
    }

    /** For the car report: raw int reply of any no-argument getter by name. */
    int read(String method) {
        return call(method, null);
    }
}
