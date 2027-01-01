package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * Raw-binder client for the lane-assist, speed-limit chime and child-detection nags on the
 * Sealion 7.
 *
 * Path (reverse-engineered 2026-10-24 from the car's own ts-framework.jar, md5 b4aece64...,
 * and BydCarSettings.apk; the car's settings screen calls exactly these):
 * bind com.ts.appservice.caradapter/.CarAdapterService (action
 * com.ts.lib.caradapter.ICarAdapterService), call 2 getCarAdapterService("assist"), then
 * com.ts.lib.caradapter.assist.ICarAssistAdapterService:
 *   11 getLaneAssistType                             READ 0 Off, 1 Warning, 2 Prevent, 3 Both
 *   12 setLaneAssistType                             WRITE 1 = Off (t1.l bs_lane_assist2:
 *                                                     v0(on ? 1 + tag : 1); modes write 2/4/5).
 *                                                     Writing 0 is silently ignored (seen on car).
 *   64 getTsrLitSpdChgSwitchState                    speed-limit change tone: READ 0 on, 1 off
 *   65 setTsrLitSpdChgSwitchState                    WRITE 2 on, 1 off (BydCarSettings z1.d.U0/V)
 *   22 setIntelligentSpeedLimitAlertState            speed-limit warning: WRITE 2 on, 1 off
 *   71 / 72 getIntelligentSpeedLimitAlert2D5/2B4State READ 1 on (t1.l.V picks one bus by
 *                                                     car config 141; we treat either == 1 as on)
 *   187 getCpdStatus / 185 setCpdStatus            child presence detection: READ and WRITE
 *                                                     1 Standard, 3 Delay, 2 Off
 *   53 getFrontTrafficBrakeAlertState / 54 set      front cross traffic brake (car menu
 *                                                     "front lateral approach braking"): WRITE 2 on,
 *                                                     1 off (t1.l switch_front_lateral_approach_braking).
 *                                                     READ: the car menu treats 1 or 2 as on, 0 off,
 *                                                     3 not available (DriverAssistModel).
 *   35 setEmergencyLaneAssistanceState               emergency lane keeping (ELKA): WRITE 2 on, 1 off
 *   79 / 80 getEmergencyLaneAssistance32F/2F0State   READ: 1 or 2 on, else off, 3 not available
 *                                                     (t1.l.U; bus picked by car config 143).
 *   46 getAiEmergencyBrakeState / 47 set             automatic emergency braking (AEB): WRITE 2 on,
 *                                                     1 off (t1.l switch_ai_emergency_brake: on -> g0(2),
 *                                                     confirmed off -> g0(1)). READ: the car menu shows
 *                                                     the switch on only when it reads 1 (t1.l.o); the
 *                                                     off reading is unverified (2 or 0).
 * Seat fans (proven on the car 2026-11-08), "setting" sub-binder,
 * com.ts.lib.caradapter.setting.ISettingService:
 *   358 setSeatVentilatingStateDriver / 359 ...Passenger   WRITE 1 High, 2 Low, 3 Off (BYD's
 *                                                     SettingManagerImpl swaps 1<->3 from the UI's values)
 *   354 getSeatVentilatingState (driver) / 462 getSeatVentilatingNotL1PState (passenger)
 *                                                     READ 1 Off, 2 Low, 3 High. (355, the "Passenger"
 *                                                     getter, reads 0 on this car: the climate app uses 462.)
 * Seat heat (proven on the car 2026-11-26), same sub-binder and the same values:
 *   350 setSeatHeatingStateDriver / 351 ...Passenger       WRITE 1 High, 2 Low, 3 Off
 *   346 getSeatHeatingStateDriver (driver) / 459 getSeatHeatingNotL1PState (passenger)
 *                                                     READ 1 Off, 2 Low, 3 High. (347, the "Passenger"
 *                                                     getter, stays 0, like 355 for the fans.)
 *   A seat runs its fan or its heater, never both: heat on switches the fan off and back.
 * Seat memory, same sub-binder: 173 resetSeatParamsDriver(slot). Despite the name this is the
 *   RECALL behind the car's own "Position 1 / Position 2" buttons (BydCarSettings seat box: tap =
 *   resetSeatParams(slot, seat), hold = saveSeatParamsAll). It moves the driver's seat.
 *   Proven on the car 2026-11-26 (owner tapped Position 1 and 2 in the app, the seat moved).
 *   254 saveSeatParamsAllDriver(slot) stores where the seat is now in that position (the hold).
 * Power level, "body" sub-binder com.ts.lib.caradapter.body.ICarBodyService 304 getPowerLevel:
 *   raw 1 off, 2 ACC, 3 on (BodyworkManagerImpl maps them to 0/1/2). Read 3 with the car on.
 * Exported service, no permission, no caller checks.
 *
 * The numbers above are the owner's AU car. At runtime every number is looked up by name in
 * the car's own ts-framework.jar (Codes), because they move between firmware builds.
 */
final class AdasClient {
    static final String TAG = DmsClient.TAG;

    private static final String ADAPTER_DESC = "com.ts.lib.caradapter.ICarAdapterService";
    private static final String ASSIST_DESC = "com.ts.lib.caradapter.assist.ICarAssistAdapterService";
    private static final String SETTING_DESC = "com.ts.lib.caradapter.setting.ISettingService";
    private static final String BODY_DESC = "com.ts.lib.caradapter.body.ICarBodyService";
    private static final String GENERAL_DESC = "com.ts.lib.caradapter.general.ICarGeneralService";
    private static final String CABIN_DESC = "com.ts.lib.caradapter.cabin.ICabinService";
    private static final String SENSOR_DESC = "com.ts.lib.caradapter.sensor.ICarSensorService";
    private static final String HVAC_DESC = "com.ts.lib.caradapter.hvac.IHvacAdapterService";
    private static final String SELFSTUDY_DESC = "com.ts.lib.caradapter.selfstudy.ISelfStudyService";
    /** Built-in numbers from the owner's AU car. Only used when the car's own
     *  ts-framework.jar can't be read; normally every number is looked up by name on the car
     *  itself (see Codes), because BYD moves them between firmware builds (issue #2: EU cars
     *  have setCpdStatus at 190, not 185). */
    static final String[][] BUILT_IN = {
            {"getLaneAssistType", "11"}, {"setLaneAssistType", "12"},
            {"getAlarmType", "13"}, {"setAlarmType", "14"},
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
            {"getSeatHeatingStateDriver", "346"}, {"getSeatHeatingNotL1PState", "459"},
            {"setSeatHeatingStateDriver", "350"}, {"setSeatHeatingStatePassenger", "351"},
            {"getSeatHeatingStateRearLeft", "457"}, {"getSeatHeatingStateRearRight", "458"},
            {"getSeatHeatingStateLeftRear", "348"}, {"getSeatHeatingStateRightRear", "349"},
            {"setSeatHeatingStateLeftRear", "352"}, {"setSeatHeatingStateRightRear", "353"},
            {"getSteeringWheelHeatingState", "381"}, {"setSteeringWheelHeatingState", "382"},
            {"getSteeringWheelHeatingGear", "512"}, {"setSteeringWheelHeatingGear", "511"},
            {"getPassengerStatePassenger", "75"}, {"getPassengerStateBackLeft", "76"},
            {"getPassengerStateBackRight", "77"},
            {"resetSeatParamsDriver", "173"}, {"saveSeatParamsAllDriver", "254"},
            {"getTempratureOut", "18"}, {"getTempratureMain", "15"},
            {"getPowerLevel", "304"},
    };
    /** Trips (read only, proven on the owner's car 2026-11-11 while driving). */
    static final String[][] BUILT_IN_TRIP = {
            {"getCurrentTripMileage", "149"}, {"getCurrentTripTime", "151"}, {"getCurrentTripElec", "152"},
            {"getTotalMileageValue", "139"}, {"getElecDrivingRangeValue", "126"},
            {"getSocValue", "21"}, {"getGear", "116"}, {"getCurrentSpeed", "12"},
    };
    static final int POWER_ON_RAW = 3;
    static final int CPD_ON = 1, CPD_OFF = 2, CPD_DELAY = 3;

    static final int LANE_OFF_READ = 0, LANE_OFF_WRITE = 1;
    static final int OFF = 1, ON = 2;   // WRITE values for tone, speed-limit warning, FCTB, ELKA, AEB

    private final Context ctx;
    private volatile IBinder assist, setting, body, general, cabin, sensor, hvac, selfstudy;
    /** The car adapter itself, for looking up other services by name (BatteryProbe). */
    private volatile IBinder adapterRoot;
    private volatile int driveConfigKnown;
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
            new Thread(() -> attach(adapter, gen), "naglab-adas").start();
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
            hvac = null;
            selfstudy = null;
            disconnectedAt = android.os.SystemClock.elapsedRealtime();
        }

        @Override
        public void onBindingDied(ComponentName n) {
            // Android won't bring this binding back by itself: unbind so connect() binds afresh.
            Log.w(TAG, "CarAdapterService binding died, binding again");
            disconnect();
        }
    };

    /** A bound connection with no car service for this long is dropped and bound again. */
    private static final long REBIND_AFTER_MS = 30_000;
    private volatile long boundAt, disconnectedAt;

    AdasClient(Context c) {
        ctx = c.getApplicationContext();
    }

    boolean isReady() {
        return assist != null;
    }

    synchronized void connect() {
        if (assist != null) return;
        if (bound) {
            // Bound but no car service: wait for Android to reconnect us, but not for ever.
            long since = Math.max(boundAt, disconnectedAt);
            if (android.os.SystemClock.elapsedRealtime() - since < REBIND_AFTER_MS) return;
            Log.w(TAG, "adas: no car service for " + REBIND_AFTER_MS / 1000 + " s, binding again");
            disconnect();
        }
        boundAt = android.os.SystemClock.elapsedRealtime();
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
        assist = null;
        setting = null;
        body = null;
        general = null;
        cabin = null;
        sensor = null;
        hvac = null;
        selfstudy = null;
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
        IBinder hv = sub(adapter, "hvac");
        IBinder ss = sub(adapter, "selfstudy");
        synchronized (this) {
            if (gen != generation) return;      // disconnect() ran meanwhile
            if (b != null) {
                adapterRoot = adapter;
                assist = b;
                setting = st;
                body = bo;
                general = ge;
                cabin = ca;
                sensor = se;
                hvac = hv;
                selfstudy = ss;
            } else {
                disconnect();                   // lookup failed: unbind so connect() retries
            }
        }
    }

    private static IBinder sub(IBinder adapter, String name) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(ADAPTER_DESC);
            d.writeString(name);
            adapter.transact(Codes.get().adapterLookup, d, r, 0);
            r.readException();
            IBinder b = r.readStrongBinder();
            Log.w(TAG, "car adapter '" + name + "' binder " + (b != null ? "attached" : "NULL"));
            return b;
        } catch (Exception e) {
            Log.w(TAG, "car adapter '" + name + "' attach failed: " + e);
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Returns the int reply, or Integer.MIN_VALUE on any failure. */
    private int call(String method, Integer arg) {
        return call(assist, ASSIST_DESC, Codes.get().code(method), method, arg);
    }

    private static int call(IBinder b, String desc, int code, String method, Integer arg) {
        if (b == null) return Integer.MIN_VALUE;
        if (code <= 0) return Integer.MIN_VALUE;   // this firmware has no such command: send nothing
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            if (arg != null) d.writeInt(arg);
            if (!b.transact(code, d, r, 0)) return Integer.MIN_VALUE;
            r.readException();
            return r.readInt();
        } catch (Exception e) {
            Log.w(TAG, "adas call " + method + "(" + code + ") failed: " + e);
            return Integer.MIN_VALUE;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Set regen braking (DriverKeys.REGEN_WRITE: 2 Standard, 3 High) the way the car's own Settings does:
     *  ISettingService.setEnergyFeedback. The car refuses it in some modes ("Unable to adjust in
     *  current driving mode"), so the result is read back. Returns the value read after, or
     *  Integer.MIN_VALUE if it can't be read. */
    int setRegen(int value) {
        int w = settingCall("setEnergyFeedback", value);
        int now = settingCall("getEnergyFeedback", null);
        Log.w(TAG, "regen: setEnergyFeedback(" + value + ") reply " + w + ", reads " + now);
        return now;
    }

    /** Set steering assist feel (DriverKeys.STEER_WRITE: 2 Comfort, 3 Sport) via ISettingService.setSteerAssis,
     *  reading back getSteerAssis to confirm what the car accepted. */
    int setSteeringFeel(int value) {
        int w = settingCall("setSteerAssis", value);
        int now = settingCall("getSteerAssis", null);
        Log.w(TAG, "steering feel: setSteerAssis(" + value + ") reply " + w + ", reads " + now);
        return now;
    }

    /** Set brake feel (DriverKeys.BRAKE_WRITE: 2 Comfort, 1 Sport) via ISettingService.setBrakePedalMode.
     *  The car takes a moment: a read 10 ms later still shows the old mode (car test 14 Dec
     *  2026), so the caller reads back later with brakeFeel(). Returns the service's reply. */
    int setBrakeFeel(int value) {
        int w = settingCall("setBrakePedalMode", value);
        Log.w(TAG, "brake feel: setBrakePedalMode(" + value + ") reply " + w);
        return w;
    }

    /** HUD height (raw 1-21; BYD's screen shows raw - 11) and brightness (raw 1-11), {height,
     *  brightness}, via ISettingService getHudHeight / getHudBrightness. A value outside its
     *  range (DriverKeys.hudOk) = couldn't read it. Issue #42. */
    int[] hud() {
        return new int[]{settingCall("getHudHeight", null), settingCall("getHudBrightness", null)};
    }

    /** Put the HUD where a driver had it: setHudHeight / setHudBrightness with the raw values,
     *  as BYD's own HUD sliders send them. Written and read back on the AU car 15 Dec 2026
     *  (height 8 -> 9 -> 8, brightness 11 -> 10 -> 11, each read back within half a second). */
    void setHud(int height, int brightness) {
        int wh = settingCall("setHudHeight", height), wb = settingCall("setHudBrightness", brightness);
        int[] now = hud();
        Log.w(TAG, "hud: height " + height + " (reply " + wh + ", reads " + now[0] + "), brightness "
                + brightness + " (reply " + wb + ", reads " + now[1] + ")");
    }

    /** HUD on/off (issue #100) via ISettingService getHudState: 1 on, 2 off (BYD's HUD page); outside = no reading. */
    int hudPower() {
        return settingCall("getHudState", null);
    }

    /** Turn the HUD on (1) or off (2) via ISettingService setHudState. The caller reads it back. */
    void setHudPower(int raw) {
        // no read here: right after the write the car still reads the old state (owner's car,
        // 27 Dec: sent 1, read 2 five ms later). Callers read it back after a wait.
        int w = settingCall("setHudState", raw);
        Log.w(TAG, "hud: power " + raw + " sent (reply " + w + ")");
    }

    /** Front ambient light brightness, getIalBrightnessFront (read 6 on the AU car, BYD's slider
     *  goes 1-6). Outside 1-6 = no reading. */
    int ambientBrightness() {
        Codes c = Codes.get();
        return call(body, BODY_DESC, c.code(c.body, "getIalBrightnessFront"), "getIalBrightnessFront", null);
    }

    /** setIalBrightness(area 0, 1-6, 1): the same shape as setIalColor(0, colour, 1), which works
     *  on the car (the adapter ignores the area and passes the last number on as the area mode).
     *  NOT yet sent on a car: read back and logged. */
    void setAmbientBrightness(int b) {
        if (!DriverKeys.ambientBrightOk(b)) return;
        Codes c = Codes.get();
        int res = call3(body, BODY_DESC, c.code(c.body, "setIalBrightness"), "setIalBrightness", 0, b, 1);
        Log.w(TAG, "ambient: setIalBrightness(0, " + b + ", 1) reply " + res + ", front reads " + ambientBrightness());
    }

    /** BYD's own light effects: {dynamic multi-colour, music rhythm}, 1 on, 2 off, as its light
     *  page reads them (both read 1 on the AU car, 25 Dec). Anything else = no reading. */
    int[] lightEffects() {
        Codes c = Codes.get();
        return new int[]{call(body, BODY_DESC, c.code(c.body, "getAmbientMulticolorState"), "getAmbientMulticolorState", 0),
                call(body, BODY_DESC, c.code(c.body, "getAmbientMusicModeState"), "getAmbientMusicModeState", 0)};
    }

    /** Switch off the ones that read on, the way BYD's light page does (area 0, 2). Which effect
     *  is picked in each stays as it was, so BYD's page has them ready to switch on again.
     *  NOT yet sent on a car: read back and logged. */
    void lightEffectsOff(int[] now) {
        lightEffects(now, 0, CabinLight.FX_OFF, false);
    }

    /** Brings the effects to fx (CabinLight.fx), one way at a time: on = false switches off the
     *  ones fx doesn't have, true switches on the ones it does. One that reads right already is
     *  sent nothing (CabinLight.fxSend). 1 and 2 are what BYD's own light page sends. */
    void lightEffects(int[] now, int pending, int fx, boolean on) {
        Codes c = Codes.get();
        String[] set = {"setAmbientMulticolorState", "setAmbientMusicModeState"};
        for (int i = 0; i < set.length; i++) {
            if (CabinLight.fxOn(fx, i) != on || !CabinLight.fxSend(now[i], pending, fx, i)) continue;
            int v = on ? CabinLight.EFFECT_ON : CabinLight.EFFECT_OFF;
            int res = callInts(body, BODY_DESC, c.code(c.body, set[i]), set[i], 0, v);
            Log.w(TAG, "ambient: " + set[i] + "(0, " + v + ") reply " + res);
        }
    }

    /** Driver's set temperature, C: hvac setAcTemperatureMain (driver side only; BYD's climate
     *  app sends whole degrees). NOT yet sent on a car: read back and logged. */
    void setTempDriver(int t) {
        if (!DriverKeys.tempOk(t)) return;
        int res = hvacCall("setAcTemperatureMain", t);
        Log.w(TAG, "temp: setAcTemperatureMain(" + t + ") reply " + res + ", reads " + setTempMain());
    }

    /** Current brake feel from ISettingService.getBrakePedalMode(): 0 Comfort, 1 Sport. */
    int brakeFeel() {
        return settingCall("getBrakePedalMode", null);
    }

    /** Current steering assist feel from ISettingService.getSteerAssis(). */
    int steeringFeel() {
        return settingCall("getSteerAssis", null);
    }

    private static int call3(IBinder b, String desc, int code, String method, int a1, int a2, int a3) {
        return callInts(b, desc, code, method, a1, a2, a3);
    }

    private static int callInts(IBinder b, String desc, int code, String method, int... args) {
        if (b == null || code <= 0) return Integer.MIN_VALUE;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            for (int a : args) d.writeInt(a);
            if (!b.transact(code, d, r, 0)) return Integer.MIN_VALUE;
            r.readException();
            return r.readInt();
        } catch (Exception e) {
            Log.w(TAG, "adas call " + method + "(" + code + ") failed: " + e);
            return Integer.MIN_VALUE;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Drive mode (DriverKeys.DRIVE_WRITE: 1 Normal, 2 Eco, 3 Sport) on ICarBodyService
     *  setOperationMode. The car has no "drive_mode" service; this is where it lives (car test
     *  9 Dec 2026). The reply is always 0: read driveMode() back instead. */
    void setDriveMode(int write) {
        if (!Trips.CAR.setsDriveMode) {
            Log.w(TAG, "drive mode: not sent on " + Trips.CAR);
            return;
        }
        Codes c = Codes.get();
        int w = call(body, BODY_DESC, c.code(c.body, "setOperationMode"), "setOperationMode", write);
        Log.w(TAG, "drive mode: setOperationMode(" + write + ") reply " + w);
    }

    /** Battery preheat (#69, PreheatControl): does this car have BYD's settings switch
     *  (setChargePreheatState on ICarBodyService, numbers read from the car, writes allowed)? */
    boolean hasPreheatSwitch() {
        Codes c = Codes.get();
        return body != null && c.code(c.body, "setChargePreheatState") > 0;
    }

    /** getChargePreheatAllow: 0 preheating may be switched on, 1 not needed (BYD's words). */
    int preheatAllow() {
        return readBody("getChargePreheatAllow");
    }

    /** getChargePreheatState: 1 heating, 2 done, 0 / 3 off. */
    int preheatState() {
        return readBody("getChargePreheatState");
    }

    /** setChargePreheatState: 1 on, 2 off, what BYD's own settings switch sends. Nothing else
     *  is ever sent. The reply means nothing: read preheatState() back. */
    int setPreheat(int v) {
        if (v != 1 && v != 2) return Integer.MIN_VALUE;
        Codes c = Codes.get();
        int r = call(body, BODY_DESC, c.code(c.body, "setChargePreheatState"), "setChargePreheatState", v);
        Log.w(TAG, "preheat: setChargePreheatState(" + v + ") reply " + r);
        return r;
    }

    /** getEnginePower alone (one call), drive +, regen -. NaN when not given. */
    /** One power reading shared by the dash, the mini window and the energy count (all on the
     *  service's handler thread), so they don't each ask the car: about 4 calls a second with
     *  all of them on, not 7. A reading younger than POWER_FRESH_MS is reused. */
    static final long POWER_FRESH_MS = 80;
    private float powerLast = Float.NaN;
    private long powerAt = Long.MIN_VALUE;

    int readBody(String getter) {
        Codes c = Codes.get();
        return BatteryProbe.READ_OK(getter) ? call(body, BODY_DESC, c.code(c.body, getter), getter, null) : Integer.MIN_VALUE;
    }

    float powerShared() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (powerAt != Long.MIN_VALUE && now - powerAt < POWER_FRESH_MS) return powerLast;
        powerLast = power();
        powerAt = now;
        return powerLast;
    }

    float power() {
        Codes c = Codes.get();
        int p = call(body, BODY_DESC, c.code(c.body, "getEnginePower"), "getEnginePower", null);
        return p == Integer.MIN_VALUE ? Float.NaN : p;
    }

    /** Regen braking level as the car's Settings shows it: getEnergyFeedback, 2 Standard, 3 High. */
    int regenLevel() {
        return settingCall("getEnergyFeedback", null);
    }

    /** getOperationMode: 0 Normal, 1 Eco, 2 Sport, 3 Snow (one less than the write). */
    int driveMode() {
        if (Trips.CAR == CarModel.SHARK_6) {
            // The Shark's getOperationMode reads 0 in every terrain mode and in Rage; its
            // setting.getDriveMode names them all (Live.SHARK_DM). Read only here.
            int v = settingCall("getDriveMode", null);
            if (v >= 1 && v < 64) return Live.SHARK_DM + v;
        }
        return operationMode();
    }

    /** getOperationMode as the car gives it, for the car report (driveMode() may not be). */
    int operationMode() {
        Codes c = Codes.get();
        return call(body, BODY_DESC, c.code(c.body, "getOperationMode"), "getOperationMode", null);
    }

    /** Cabin ambient light colour from a driver colour (DriverKeys.IAL_COLOURS). */
    void setAmbientColorIndex(int presetIdx) {
        setAmbientRawIal(DriverKeys.ialForIndex(presetIdx));
    }

    /** ICarBodyService.setIalColor(area 0, colour 1-127, mode 1), as tested by @m1ckyb (PR #31). */
    void setAmbientRawIal(int ial) {
        int clamped = Math.max(1, Math.min(127, ial));
        Codes c = Codes.get();
        int res = call3(body, BODY_DESC, c.code(c.body, "setIalColor"), "setIalColor", 0, clamped, 1);
        // Read straight back and logged: the one way to learn on a car whether getIalColorFront
        // answers on the scale setIalColor takes (putting the car's own colour back relies on it).
        int now = call(body, BODY_DESC, c.code(c.body, "getIalColorFront"), "getIalColorFront", null);
        Log.w(TAG, "ambient: setIalColor(0, " + clamped + ", 1) reply " + res + ", front reads " + now);
    }

    /** The front ambient colour the car shows now (getIalColorFront; read 29 in the 11 Nov
     *  probe). Assumed to be the same 1-127 scale as setIalColor: NOT yet checked on a car. */
    int ambientColour() {
        Codes c = Codes.get();
        int v = call(body, BODY_DESC, c.code(c.body, "getIalColorFront"), "getIalColorFront", null);
        return v >= 1 && v <= 127 ? v : 0;
    }

    int lane() {
        return call("getLaneAssistType", null);
    }

    int tone() {
        return call("getTsrLitSpdChgSwitchState", null);
    }

    int slw2d5() {
        return call("getIntelligentSpeedLimitAlert2D5State", null);
    }

    int slw2b4() {
        return call("getIntelligentSpeedLimitAlert2B4State", null);
    }

    int setLane(int v) {
        return call("setLaneAssistType", v);
    }

    /** Lane assist Alert Mode (#83): READ 0 Vibration, 1 Audio, 2 Both; WRITE 1 / 2 / 3 (see LaneMode). */
    int alarm() {
        return call("getAlarmType", null);
    }

    int setAlarm(int v) {
        return call("setAlarmType", v);
    }

    int setTone(int v) {
        return call("setTsrLitSpdChgSwitchState", v);
    }

    int setSlw(int v) {
        return call("setIntelligentSpeedLimitAlertState", v);
    }

    int cpd() {
        return call("getCpdStatus", null);
    }

    int setCpd(int v) {
        return call("setCpdStatus", v);
    }

    int fctb() {
        return call("getFrontTrafficBrakeAlertState", null);
    }

    int setFctb(int v) {
        return call("setFrontTrafficBrakeAlertState", v);
    }

    /** Bike rack or trailer (#49, RackMode): rear cross traffic alert and its brake.
     *  READ 0 off, 1/2 on, 3 not available; WRITE 2 on, 1 off (BYD's ActiveSafe screen). */
    int rcta() {
        return call("getRearTrafficCrossAlertState", null);
    }

    int setRcta(int v) {
        return call("setRearTrafficCrossAlertState", v);
    }

    int rctb() {
        return call("getRearTrafficBrakeAlertState", null);
    }

    int setRctb(int v) {
        return call("setRearTrafficBrakeAlertState", v);
    }

    /** The parking sensors (ICarSensorService, the pull-down's Reversing radar tile): 1 on, 0 off. */
    int parkingSensors() {
        Codes c = Codes.get();
        return call(sensor, SENSOR_DESC, c.code(c.sensor, "getNewReverseRadarSwitchState"), "getNewReverseRadarSwitchState", null);
    }

    /** One press of the tile: it flips the sensors, whatever they are (BYD's tile always sends 1).
     *  Only ever sent on a fresh reading (RackMode). */
    int pressParkingSensors() {
        Codes c = Codes.get();
        return call(sensor, SENSOR_DESC, c.code(c.sensor, "setReverseRadarSwitchState"), "setReverseRadarSwitchState", RackMode.RADAR_PRESS);
    }

    int elka32f() {
        return call("getEmergencyLaneAssistance32FState", null);
    }

    int elka2f0() {
        return call("getEmergencyLaneAssistance2F0State", null);
    }

    int setElka(int v) {
        return call("setEmergencyLaneAssistanceState", v);
    }

    int aeb() {
        return call("getAiEmergencyBrakeState", null);
    }

    int setAeb(int v) {
        return call("setAiEmergencyBrakeState", v);
    }

    private int settingCall(String method, Integer arg) {
        Codes c = Codes.get();
        return call(setting, SETTING_DESC, c.code(c.setting, method), method, arg);
    }

    /** Seat fan level 0 off, 1 low, 2 high, or -1 unknown. driver true = driver's seat. */
    int seatFan(boolean driver) {
        return Seats.level(settingCall(driver ? "getSeatVentilatingState" : "getSeatVentilatingNotL1PState", null));
    }

    /** Write a seat fan level (0 off, 1 low, 2 high). */
    int setSeatFan(boolean driver, int level) {
        return settingCall(driver ? "setSeatVentilatingStateDriver" : "setSeatVentilatingStatePassenger",
                Seats.write(level));
    }

    /** Seat heat level 0 off, 1 low, 2 high, or -1 unknown. */
    int seatHeat(boolean driver) {
        return Seats.level(settingCall(driver ? "getSeatHeatingStateDriver" : "getSeatHeatingNotL1PState", null));
    }

    /** Write a seat heat level (0 off, 1 low, 2 high). */
    int setSeatHeat(boolean driver, int level) {
        return settingCall(driver ? "setSeatHeatingStateDriver" : "setSeatHeatingStatePassenger",
                Seats.write(level));
    }

    /** What a seat is doing now, as a Seats choice (-1 unknown). */
    int seatNow(boolean driver) {
        return Seats.now(seatFan(driver), seatHeat(driver));
    }

    /** What the car answers for a rear seat's heater, as it comes: 1 off, 2 low, 3 high on a car
     *  that has them (348/349, proven on an AU Sealion 7 by @m1ckyb, 2026-11-29), 0 on a car
     *  that doesn't (the owner's AU Premium, every snapshot). The other pair of getters (457/458)
     *  is untried on a car with rear heat, so it is only in the car report. */
    int rearSeatHeatRaw(boolean left) {
        return settingCall(left ? "getSeatHeatingStateLeftRear" : "getSeatHeatingStateRightRear", null);
    }

    /** Rear seat heat level 0 off, 1 low, 2 high, or -1 unknown / not fitted. */
    int rearSeatHeat(boolean left) {
        return Seats.level(rearSeatHeatRaw(left));
    }

    /** Write a rear seat heat level (0 off, 1 low, 2 high). */
    int setRearSeatHeat(boolean left, int level) {
        return settingCall(left ? "setSeatHeatingStateLeftRear" : "setSeatHeatingStateRightRear",
                Seats.write(level));
    }

    /** Raw setting getter reply for the car report. */
    int readSetting(String method) {
        return settingCall(method, null);
    }

    /** Heated steering wheel state (WHEEL_OFF / WHEEL_LOW / WHEEL_MED / WHEEL_HIGH, or -1 unknown).
     *  State register (381) is 1=off, 2=on; gear register (512) is 1=low, 2=med, 3=high. */
    int steeringWheelHeat() {
        int state = settingCall("getSteeringWheelHeatingState", null);
        if (state != 2) return Seats.wheelState(state, -1);
        int gear = settingCall("getSteeringWheelHeatingGear", null);
        return Seats.wheelState(state, gear);
    }

    /** Set heated steering wheel level (WHEEL_OFF / WHEEL_LOW / WHEEL_MED / WHEEL_HIGH).
     *  Matches the car's own UI: setSteeringWheelHeatingState (1=off, 2=on), plus
     *  setSteeringWheelHeatingGear (1=low, 2=med, 3=high) when turning on. */
    int setSteeringWheelHeat(int level) {
        int r = settingCall("setSteeringWheelHeatingState", Seats.wheelWriteState(level));
        int gear = Seats.wheelWriteGear(level);
        if (gear > 0) {
            int gr = settingCall("setSteeringWheelHeatingGear", gear);
            if (r == Integer.MIN_VALUE) r = gr;
        }
        return r;
    }

    /** Move the driver's seat to one of the car's saved positions (1 or 2). The caller checks
     *  the car is in Park. Integer.MIN_VALUE = not sent. */
    int recallDriverSeat(int slot) {
        if (!Seats.slot(slot)) return Integer.MIN_VALUE;
        return settingCall("resetSeatParamsDriver", slot);
    }

    /** Store where the driver's seat is now as the car's saved position 1 or 2. It replaces
     *  what was saved there. Integer.MIN_VALUE = not sent. */
    int saveDriverSeat(int slot) {
        if (!Seats.slot(slot)) return Integer.MIN_VALUE;
        return settingCall("saveSeatParamsAllDriver", slot);
    }

    /** Where the driver's seat is: slide + backrest + height added up, to see if it is still
     *  moving. NaN when the car doesn't say. */
    float driverSeatPosition() {
        Codes c = Codes.get();
        float sum = 0;
        for (String m : new String[]{"getDriverSeatHorizontalPosition", "getDriverSeatBackrestPosition",
                "getDriverSeatHeightPosition"}) {
            float v = callFloat(body, BODY_DESC, c.code(c.body, m), m);
            if (Float.isNaN(v)) return Float.NaN;
            sum += v;
        }
        return sum;
    }

    /** Gear (1 = Park), -1 unknown. */
    int gear() {
        Codes c = Codes.get();
        return orMinus(call(cabin, CABIN_DESC, c.code(c.cabin, "getGear"), "getGear", null));
    }

    /** Speed in km/h, NaN unknown. */
    float speed() {
        Codes c = Codes.get();
        return callFloat(sensor, SENSOR_DESC, c.code(c.sensor, "getCurrentSpeed"), "getCurrentSpeed");
    }

    /** Outside temperature in °C (hvac getTempratureOut), NaN when it can't be read.
     *  (sensor getTemperatureSensorValue stays 0 on the Sealion 7; getTempratureOut reads live °C:
     *  24 to 27 on the owner's car, Brisbane evenings in Nov 2026.)
     *  The car's adapter answers 0 when it has no value yet (CarPropertyValue null, e.g. just after
     *  power-on), which looks like 0°C and would switch seat heat on in summer. So a 0 only counts
     *  when the climate data is there: the driver's set temperature (getTempratureMain, from the
     *  same source, 24 on the owner's car) reads a real set point. */
    float outsideTemp() {
        Codes c = Codes.get();
        int t = call(hvac, HVAC_DESC, c.code(c.hvac, "getTempratureOut"), "getTempratureOut", null);
        if (t == 0) {
            int set = call(hvac, HVAC_DESC, c.code(c.hvac, "getTempratureMain"), "getTempratureMain", null);
            if (set < 10 || set > 40) return Float.NaN;   // climate data not up yet
        }
        return t > -40 && t < 60 ? t : Float.NaN;
    }

    /** Raw power level (3 = car on), Integer.MIN_VALUE when it can't be read. */
    int powerRaw() {
        Codes c = Codes.get();
        return call(body, BODY_DESC, c.code(c.body, "getPowerLevel"), "getPowerLevel", null);
    }

    /** Current sunshade open percent (0..100), or -1 if this firmware doesn't expose it. */
    int sunshadePercent() {
        Codes c = Codes.get();
        int v = call(body, BODY_DESC, c.code(c.body, "getWindowOpenPercentPanel"),
                "getWindowOpenPercentPanel", null);
        return v >= 0 && v <= 100 ? v : -1;
    }

    /** Raw sunshade hardware state (ICarBodyService.getWindowStateSunShade), MIN_VALUE if unavailable. */
    int sunshadeStateRaw() {
        Codes c = Codes.get();
        return call(body, BODY_DESC, c.code(c.body, "getWindowStateSunShade"),
                "getWindowStateSunShade", null);
    }

    /** Open the electric sunshade to a target percent (10..100). Fully open = body
     *  setVoiceCtlSunshadePanelS(1), the car's own voice command (owner's AU car 2026-12-02, same
     *  name and number on EU firmware). Part open = body setWindowOpenPercentPanel(pct) (@m1ckyb's
     *  AU car, PR #16). A car without the part-open command gets nothing rather than a guess.
     *  Returns the binder int reply, or Integer.MIN_VALUE if the car doesn't have the command. */
    int openSunshade(int percent) {
        int pct = Sunshade.clampPercent(percent);
        Codes c = Codes.get();
        if (pct < 100) {
            int code = c.code(c.body, "setWindowOpenPercentPanel");
            if (code <= 0) return Integer.MIN_VALUE;
            return call(body, BODY_DESC, code, "setWindowOpenPercentPanel", pct);
        }
        int code = c.code(c.body, "setVoiceCtlSunshadePanelS");
        if (code <= 0) return Integer.MIN_VALUE;
        return call(body, BODY_DESC, code, "setVoiceCtlSunshadePanelS", 1);
    }

    /** Close the electric sunshade fully (0%), used when switching to a driver whose profile keeps it closed (#98). */
    int closeSunshade() {
        Codes c = Codes.get();
        int code = c.code(c.body, "setVoiceCtlSunshadePanelS");
        if (code > 0) {
            int r = call(body, BODY_DESC, code, "setVoiceCtlSunshadePanelS", 2);
            if (r != Integer.MIN_VALUE) return r;
        }
        int pCode = c.code(c.body, "setWindowOpenPercentPanel");
        if (pCode <= 0) return Integer.MIN_VALUE;
        return call(body, BODY_DESC, pCode, "setWindowOpenPercentPanel", 0);
    }

    // ---- Hot day start (#41): the same calls BYD's own climate app makes (BydHvac.apk).

    private int hvacCall(String method, Integer arg) {
        Codes c = Codes.get();
        return call(hvac, HVAC_DESC, c.code(c.hvac, method), method, arg);
    }

    /** A/C on/off as it comes: 1 on, 2 off, 0 no value yet, MIN_VALUE no answer. */
    int acStateRaw() {
        return hvacCall("getAcStartState", null);
    }

    /** BYD's A/C button: start(0) (the adapter sends its A/C key 1). */
    int acOn() {
        return hvacCall("start", 0);
    }

    /** Max cooling as it comes: 1 on, 2 off. */
    int maxCoolRaw() {
        return hvacCall("getAcMaxCoolingState", null);
    }

    /** Driver's set temperature (C) and fan level (0-7) as they come. */
    int setTempMain() {
        return hvacCall("getTempratureMain", null);
    }

    /** Both front set temperatures at once, C (BYD's climate app: setAcTemperature area 0). */
    int setTempBoth(int c) {
        return hvacCall("setAcTemperatureMainDeputy", c);
    }

    int windLevel() {
        return hvacCall("getAcWindLevel", null);
    }

    /** BYD's Max cooling button: 1 on, 2 off (BYD's app turns its 0 into 2). */
    int setMaxCool(boolean on) {
        return hvacCall("setAcMaxCoolingState", on ? HotStart.COOL_ON : HotStart.COOL_OFF);
    }

    private static final String[] WINDOW_GET = {"getWindowOpenPercentLeftFront", "getWindowOpenPercentRightFront",
            "getWindowOpenPercentLeftRear", "getWindowOpenPercentRightRear"};
    private static final String[] WINDOW_SET = {"setWindowOpenPercentLeftFront", "setWindowOpenPercentRightFront",
            "setWindowOpenPercentLeftRear", "setWindowOpenPercentRightRear"};

    /** How far one side window is open, 0-100 (HotStart order: LF, RF, LR, RR), -1 unknown. */
    int windowPercent(int w) {
        Codes c = Codes.get();
        int v = call(body, BODY_DESC, c.code(c.body, WINDOW_GET[w]), WINDOW_GET[w], null);
        return v >= 0 && v <= 100 ? v : -1;
    }

    /** Move one side window to a percent (0 shut). Same path as the sunshade's part-open
     *  (setWindowOpenPercentPanel, proven on a car). MIN_VALUE = this car has no such command. */
    int setWindowPercent(int w, int pct) {
        Codes c = Codes.get();
        int code = c.code(c.body, WINDOW_SET[w]);
        if (code <= 0) return Integer.MIN_VALUE;
        return call(body, BODY_DESC, code, WINDOW_SET[w], Math.max(0, Math.min(100, pct)));
    }

    /** Door lock as it comes (getDoorLockStatusRightFront): 1 unlocked, 2 locked. */
    /** Battery temperature getters, raw, for the car report only (#47). All read 0 on the AU
     *  car parked, driving and AC charging in summer; maybe filled in while the battery heats. */
    int[] batteryTempRaw() {
        Codes c = Codes.get();
        return new int[] {
                call(body, BODY_DESC, c.code(c.body, "getChargeBatteryTemp"), "getChargeBatteryTemp", null),
                call(body, BODY_DESC, c.code(c.body, "getChargeBatteryLimitTemp"), "getChargeBatteryLimitTemp", null),
                call(body, BODY_DESC, c.code(c.body, "getChargeTempCtlState"), "getChargeTempCtlState", null),
                hvacCall("getAcSubBatteryTemperature", null)};
    }

    /** #69: every battery / temperature / heating getter of every car adapter service in the
     *  car's ts-framework.jar, read once, as report lines. Reads only (BatteryProbe.wanted). */
    java.util.List<String> batteryProbe() {
        return probe(BatteryProbe::wanted, BatteryProbe.MAX_CALLS);
    }

    /** #57: the terrain / road-surface getters, the same way. Reads only (BatteryProbe.terrain). */
    java.util.List<String> terrainProbe() {
        return probe(BatteryProbe::terrain, BatteryProbe.MAX_TERRAIN_CALLS);
    }

    private java.util.List<String> probe(java.util.function.Predicate<String> keep, int max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        IBinder root = adapterRoot;
        java.io.File jar = new java.io.File(Codes.JAR);
        java.util.Map<String, IBinder> known = new java.util.HashMap<>();
        known.put("assist", assist);
        known.put("setting", setting);
        known.put("body", body);
        known.put("general", general);
        known.put("cabin", cabin);
        known.put("sensor", sensor);
        known.put("hvac", hvac);
        known.put("selfstudy", selfstudy);
        java.util.Set<String> stubs = new java.util.LinkedHashSet<>();
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (!e.getName().startsWith("classes") || !e.getName().endsWith(".dex")) continue;
                try (java.io.InputStream in = z.getInputStream(e)) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
                    stubs.addAll(BatteryProbe.stubs(bo.toByteArray()));
                }
            }
        } catch (Throwable t) {
            out.add("can't read " + Codes.JAR + ": " + t);
            return out;
        }
        int calls = 0;
        for (String stub : stubs) {
            String name = BatteryProbe.subName(stub), desc = BatteryProbe.iface(stub);
            java.util.Map<String, Integer> getters;
            try {
                getters = BatteryProbe.getters(DexConsts.read(jar, stub), keep);
            } catch (Throwable t) {
                out.add(name + ": can't read its numbers (" + t.getClass().getSimpleName() + ")");
                continue;
            }
            if (getters.isEmpty()) continue;   // callbacks and services with nothing on the topic
            IBinder b = known.containsKey(name) ? known.get(name) : root == null ? null : sub(root, name);
            String as = name;
            // the folder name isn't always the name the adapter knows it by ("drivemode" on the
            // Sealion 7 gave nothing, 19 Dec): try the usual other spellings once
            for (String alt : new String[]{camel(name), name.toUpperCase(java.util.Locale.US), name + "service"}) {
                if (b != null || root == null || alt.equals(name)) break;
                b = sub(root, alt);
                if (b != null) as = alt;
            }
            out.add(String.format(java.util.Locale.US, "%s (%s): %s, %d getters", name, desc,
                    b == null ? "no binder" : as.equals(name) ? "attached" : "attached as " + as, getters.size()));
            if (b == null) {   // at least the names, so we know what's there
                out.add("  not read: " + String.join(", ", getters.keySet()));
                continue;
            }
            for (java.util.Map.Entry<String, Integer> g : getters.entrySet()) {
                if (calls++ >= max) {
                    out.add("  ... stopped at " + max + " reads");
                    return out;
                }
                out.add(String.format(java.util.Locale.US, "  %-44s %s", g.getKey(),
                        BatteryProbe.show(call(b, desc, g.getValue(), g.getKey(), null))));
            }
        }
        return out;
    }

    /** "drivemode" -> "driveMode": the camel-case guess for a service folder name. */
    static String camel(String n) {
        int i = n.indexOf("mode");
        return i > 0 ? n.substring(0, i) + "Mode" + n.substring(i + 4) : n;
    }

    int lockRaw() {
        Codes c = Codes.get();
        return call(body, BODY_DESC, c.code(c.body, "getDoorLockStatusRightFront"), "getDoorLockStatusRightFront", null);
    }

    /** Float reply of a no-argument getter, NaN on any failure or missing command. */
    private static float callFloat(IBinder b, String desc, int code, String method) {
        if (b == null || code <= 0) return Float.NaN;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            if (!b.transact(code, d, r, 0)) return Float.NaN;
            r.readException();
            return r.readFloat();
        } catch (Exception e) {
            Log.w(TAG, "trip call " + method + "(" + code + ") failed: " + e);
            return Float.NaN;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static int orMinus(int v) {
        return v == Integer.MIN_VALUE ? -1 : v;
    }

    /** One trip reading: 11 read-only calls. Values the car can't give come back NaN / -1. */
    Trips.Reading readTrip() {
        Codes c = Codes.get();
        Trips.Reading r = new Trips.Reading();
        r.wall = System.currentTimeMillis();
        r.km = Trips.Reading.km(callFloat(general, GENERAL_DESC,
                c.code(c.general, "getCurrentTripMileage"), "getCurrentTripMileage"));
        r.min = Trips.Reading.min(orMinus(call(general, GENERAL_DESC,
                c.code(c.general, "getCurrentTripTime"), "getCurrentTripTime", null)));
        r.kwh = Trips.Reading.kwh(callFloat(general, GENERAL_DESC,
                c.code(c.general, "getCurrentTripElec"), "getCurrentTripElec"));
        r.odo = Trips.Reading.odo(callFloat(general, GENERAL_DESC,
                c.code(c.general, "getTotalMileageValue"), "getTotalMileageValue"));
        r.range = Trips.Reading.range(orMinus(call(general, GENERAL_DESC,
                c.code(c.general, "getElecDrivingRangeValue"), "getElecDrivingRangeValue", null)));
        r.bat = Trips.Reading.bat(callFloat(general, GENERAL_DESC,
                c.code(c.general, "getEvRemainingBatteryPower"), "getEvRemainingBatteryPower"));
        r.grid = Trips.Reading.grid(callFloat(general, GENERAL_DESC,
                c.code(c.general, "getRemainingBatteryPower"), "getRemainingBatteryPower"));
        if (Trips.CAR.hybrid) {
            // Three more reads, on plug-in hybrids only: the fuel side of the range (#57).
            int[] fu = fuelRaw();
            r.fuelKm = Trips.Reading.fuelKm(fu[0]);
            r.fuelPct = Trips.Reading.fuelPct(fu[1]);
            r.allKm = Trips.Reading.fuelKm(fu[2]);
        }
        float life = callFloat(general, GENERAL_DESC, c.code(c.general, "getTotalElecConValue"), "getTotalElecConValue");
        r.life = life > 0 && life < 100_000 ? life : Float.NaN;   // 104857.5 = no data
        r.life100 = Trips.Reading.life100(callFloat(general, GENERAL_DESC,
                c.code(c.general, "getTotalElecConPHMValue"), "getTotalElecConPHMValue"));
        r.soc = Trips.Reading.soc(orMinus(settingCall("getSocValue", null)));
        r.gear = orMinus(call(cabin, CABIN_DESC, c.code(c.cabin, "getGear"), "getGear", null));
        r.speed = Trips.Reading.speed(callFloat(sensor, SENSOR_DESC,
                c.code(c.sensor, "getCurrentSpeed"), "getCurrentSpeed"));
        return r;
    }

    /** The car's own unit readers, read-only, as "a/b/c/d/e" ("-" = no answer): general
     *  getMileageUnit, getDrivingRangeUnit, getCurrentTripMileageUnit, getElecConsUnit,
     *  getSpeedUnit (found by @m1ckyb, issue #36). For the car report: what a miles car answers
     *  is unknown, so the app doesn't act on them yet. */
    String readUnits() {
        Codes c = Codes.get();
        StringBuilder sb = new StringBuilder();
        for (String m : new String[]{"getMileageUnit", "getDrivingRangeUnit", "getCurrentTripMileageUnit",
                "getElecConsUnit", "getSpeedUnit"}) {
            int code = c.code(c.general, m);
            int v = code > 0 ? call(general, GENERAL_DESC, code, m, null) : Integer.MIN_VALUE;
            if (sb.length() > 0) sb.append('/');
            sb.append(v == Integer.MIN_VALUE ? "-" : String.valueOf(v));
        }
        return sb.toString();
    }

    /** Charging, read-only: {plug, kW, minutes to full, state}; NaN / -1 = not given.
     *  plug = getChargingGunState: 0 none, 1 AC, 2 DC, 3 both, 4 V2L (BYD's constants; BydCarSettings
     *  tests 1/2/3; only 1 seen on a car so far). state = getBatteryManagementDeviceState:
     *  1 charging, 2 finished, 9 waiting for a schedule, 11 discharging.
     *  Seen on the car 12 Nov on a 7 kW wallbox: plug 1, 5.7 kW, [7, 37]. Unplugged the power
     *  reads a filler value (359.4) and the time [255, 255]. */
    /** The battery %, read now (getSocValue): the mini window, dash and Live read it every 2 s
     *  rather than wait for the service's slower trip poll (#53: 30 s behind the car). -1 = none. */
    int socNow() {
        return Trips.Reading.soc(orMinus(settingCall("getSocValue", null)));
    }

    /** getBatteryManagementDeviceState alone, plug or not (the start-up read of why the last
     *  charge stopped, Trips.ChargeStops.atStart). -1 = no answer. */
    int bmsState() {
        Codes c = Codes.get();
        return orMinus(call(body, BODY_DESC, c.code(c.body, "getBatteryManagementDeviceState"),
                "getBatteryManagementDeviceState", null));
    }

    float[] readCharge() {
        Codes c = Codes.get();
        int plug = call(body, BODY_DESC, c.code(c.body, "getChargingGunState"), "getChargingGunState", null);
        float kw = Float.NaN;
        int rest = -1;
        int state = -1;
        if (plug >= 1 && plug <= 3) {
            state = call(body, BODY_DESC, c.code(c.body, "getBatteryManagementDeviceState"),
                    "getBatteryManagementDeviceState", null);
            kw = callFloat(body, BODY_DESC, c.code(c.body, "getChargingPower"), "getChargingPower");
            if (!(kw >= 0 && kw < 350)) kw = Float.NaN;
            int code = c.code(c.body, "getChargingRestTime");
            if (body != null && code > 0) {
                Parcel d = Parcel.obtain(), r = Parcel.obtain();
                try {
                    d.writeInterfaceToken(BODY_DESC);
                    if (body.transact(code, d, r, 0)) {
                        r.readException();
                        int[] hm = r.createIntArray();
                        if (hm != null && hm.length >= 2 && hm[0] >= 0 && hm[0] < 100 && hm[1] >= 0 && hm[1] < 60) {
                            rest = hm[0] * 60 + hm[1];
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "charge time read failed: " + e);
                } finally {
                    d.recycle();
                    r.recycle();
                }
            }
        }
        return new float[]{plug, kw, rest, state};
    }

    /** Live page (#53), all read-only body getters, raw. NaN / MIN_VALUE = not given.
     *  {power (getEnginePower 41, int, meaning unproven: 0 to -36 on the owner's drive),
     *   motor speed (getEngineSpeed 42, 8191 = none on the owner's RWD),
     *   last 50 km kWh/100km (getLast50KmElectricConAvg 35, 16.0 on the owner's car),
     *   tyres Lf Rf Lb Rb (344-347, raw = tenths of the dash's own unit, 442 = 44.2 psi),
     *   tyre temperature (352)} */
    float[] readLive() {
        Codes c = Codes.get();
        float[] v = new float[8];
        int p = call(body, BODY_DESC, c.code(c.body, "getEnginePower"), "getEnginePower", null);
        v[0] = p == Integer.MIN_VALUE ? Float.NaN : p;
        int s = call(body, BODY_DESC, c.code(c.body, "getEngineSpeed"), "getEngineSpeed", null);
        v[1] = s == Integer.MIN_VALUE ? Float.NaN : s;
        v[2] = callFloat(body, BODY_DESC, c.code(c.body, "getLast50KmElectricConAvg"), "getLast50KmElectricConAvg");
        String[] t = {"getTyrePressureValueByTypeLf", "getTyrePressureValueByTypeRf",
                "getTyrePressureValueByTypeLb", "getTyrePressureValueByTypeRb"};
        for (int i = 0; i < 4; i++) v[3 + i] = callFloat(body, BODY_DESC, c.code(c.body, t[i]), t[i]);
        int tt = call(body, BODY_DESC, c.code(c.body, "getTyreTemperatureValue"), "getTyreTemperatureValue", null);
        v[7] = tt == Integer.MIN_VALUE ? Float.NaN : tt;
        return v;
    }

    /** Which wheels drive, as the car was built: the "selfstudy" binder's getDriveConfig (6 on
     *  the owner's AU car, looked up by name like every other number), read-only. 3 on the
     *  owner's rear-drive car in every snapshot; see Live.awd for what the others mean.
     *  Integer.MIN_VALUE when the car has no such command or doesn't answer; 0 is the car's own
     *  "not known". It never changes on a car: asked until the car gives a figure, then that
     *  figure is kept (driveConfigKnown, 0 until then). */
    int driveConfig() {
        if (driveConfigKnown > 0) return driveConfigKnown;
        Codes c = Codes.get();
        int v = call(selfstudy, SELFSTUDY_DESC, c.code(c.selfstudy, "getDriveConfig"), "getDriveConfig", null);
        if (v > 0) driveConfigKnown = v;
        return v;
    }

    /** For the car report, read-only and untouched: the kWh the car says is in its battery, as
     *  {getEvRemainingBatteryPower, getRemainingBatteryPower} (23.4 / 26.4 on the owner's car).
     *  NaN = no answer. The Shark 6 gave the app something far over its battery's size here
     *  (discussion #57); the report shows what. */
    float[] batteryKwhRaw() {
        Codes c = Codes.get();
        return new float[]{
                callFloat(general, GENERAL_DESC, c.code(c.general, "getEvRemainingBatteryPower"), "getEvRemainingBatteryPower"),
                callFloat(general, GENERAL_DESC, c.code(c.general, "getRemainingBatteryPower"), "getRemainingBatteryPower")};
    }

    /** For the car report, read-only and untouched: {fuel range km, fuel percent, range on
     *  battery and fuel together} (general getFuelDrivingRangeValue, getFuelPercentageValue,
     *  getDrivingRangeAll). The owner's car has no fuel and answers 2046, 255 and 2047, its
     *  "no data"; what a plug-in hybrid answers is not known yet. */
    int[] fuelRaw() {
        Codes c = Codes.get();
        return new int[]{
                call(general, GENERAL_DESC, c.code(c.general, "getFuelDrivingRangeValue"), "getFuelDrivingRangeValue", null),
                call(general, GENERAL_DESC, c.code(c.general, "getFuelPercentageValue"), "getFuelPercentageValue", null),
                call(general, GENERAL_DESC, c.code(c.general, "getDrivingRangeAll"), "getDrivingRangeAll", null)};
    }

    /** The car's VIN, or null. Only for the owner's own battery report, which stays on the car
     *  until they pull it off; it never goes in the car report people post on GitHub. */
    String vin() {
        Codes c = Codes.get();
        int code = c.code(c.body, "getRealAutoVIN");
        if (body == null || code <= 0) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(BODY_DESC);
            if (!body.transact(code, d, r, 0)) return null;
            r.readException();
            String v = r.readString();
            return v != null && v.matches("[A-HJ-NPR-Z0-9]{17}") ? v : null;
        } catch (Exception e) {
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** For the car report: raw int reply of any no-argument getter by name. */
    int read(String method) {
        return call(method, null);
    }

    /** Is someone in a seat, as the car answers it (setting getPassengerStatePassenger 75 /
     *  BackLeft 76 / BackRight 77: 1 empty, 2 someone there; seen changing on @m1ckyb's AU car,
     *  PR #16). Only these three: the general-binder belt getters (160-164) and getPassengerStatus
     *  (169) never move on the owner's car (1 with the driver buckled in, every snapshot). */
    int seatTakenRaw(int seat) {
        String m = seat == Seats.SEAT_PASSENGER ? "getPassengerStatePassenger"
                : seat == Seats.SEAT_REAR_LEFT ? "getPassengerStateBackLeft" : "getPassengerStateBackRight";
        return settingCall(m, null);
    }
}
