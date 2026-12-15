package com.chrisfriday.driverprofiles.profiles;

import java.util.function.IntUnaryOperator;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The Sealion 7's Parts: for each Setting made of several calls (HUD, drive mode, creep, lock behaviour, welcome, speed alarm, Climate), which call reads
 * and writes each field, in what order they are written, and which are left out of a write by the rest of the value. The numbers on the wire are
 * {@link Wire}'s. Pure Java, so the ordering rules are tested on the Mac; which gates say what is on THIS car is here too (settingGate, partGate, writableGate: ids only), but asking the car needs its binder
 * and stays in BydCarBackend. The Evo's table is {@link EvoWire}.
 */
public final class BydParts {
    private BydParts() {}

    private static final Predicate<Map<String, Object>> ON_AUTO = v -> Boolean.TRUE.equals(v.get("auto"));
    private static final Predicate<Map<String, Object>> SYNCED = v -> Boolean.TRUE.equals(v.get("sync"));

    private static final Map<Setting, List<PartsCapability.Part>> TABLE = new EnumMap<>(Setting.class);
    private static final Map<Setting, Function<Map<String, Object>, Set<String>>> NOT_COMPARED = new EnumMap<>(Setting.class);

    private static final Map<Setting, String> SETTING_GATE = new EnumMap<>(Setting.class), WRITABLE_GATE = new EnumMap<>(Setting.class);
    private static final Map<String, String> PART_GATE = new java.util.HashMap<>();

    /**
     * The fitment gate ({@link Gates} id) that says whether the Setting is on THIS car at all, or null when it is fitted whenever any one Part is (regen, lock
     * behaviour, welcome). BYD's own page shows the row only when its fitment question answers yes. NONE of these has been run on a car; the gates are ASSUMED to
     * read 1 or more when fitted. HUD: the tab exists when body.hasMessage(156) is 1.
     */
    public static String settingGate(Setting s) { return SETTING_GATE.get(s); }

    /**
     * The gate on one Part, or null when it is there whenever its two calls are. HUD: setting.getHudModeParams picks the page (1 = everything; 2 = three display
     * modes and no angle, not offered here because its mode names were not seen; anything else = switch, height and brightness only). "Navi" also needs a
     * navigation or phone-projection app installed, which only the backend can see. Temperatures are offered only when getTemperatureUnit answers 0 (BYD's SDK reads that as Celsius).
     */
    public static String partGate(Setting s, String field) { return PART_GATE.get(s.name() + "." + field); }

    /** The gate that says the Setting can be changed right now (Steering Assist Mode is greyed out on BYD's page unless setting.getSteerAssisSupported reads 0), or null. */
    public static String writableGate(Setting s) { return WRITABLE_GATE.get(s); }

    /** Every gate the Setting depends on, in a stable order and without repeats: its own, its Parts', the writable one. Empty when it has none. */
    public static List<String> gates(Setting s) {
        List<String> out = new ArrayList<>();
        if (SETTING_GATE.get(s) != null) out.add(SETTING_GATE.get(s));
        for (PartsCapability.Part p : parts(s)) { String g = partGate(s, p.field); if (g != null && !out.contains(g)) out.add(g); }
        if (WRITABLE_GATE.get(s) != null && !out.contains(WRITABLE_GATE.get(s))) out.add(WRITABLE_GATE.get(s));
        return out;
    }

    /** The Parts of a Setting, in the order they are written; empty when it is not made of Parts. */
    public static List<PartsCapability.Part> parts(Setting s) {
        List<PartsCapability.Part> p = TABLE.get(s);
        return p == null ? Collections.<PartsCapability.Part>emptyList() : p;
    }

    /** Every Setting that has Parts. */
    public static Set<Setting> settings() { return Collections.unmodifiableSet(TABLE.keySet()); }

    /** The fields of a written value the car decides for itself (so a read-back should not compare them), or null when there are none. */
    public static Function<Map<String, Object>, Set<String>> notCompared(Setting s) { return NOT_COMPARED.get(s); }

    /**
     * Another getter BYD's page reads in place of a Part's own, on a car that has a given CAN message (body.hasMessage(n) reads 1). {@code toOwn} puts
     * its number into the terms of the Part's codec.
     */
    public static final class Signal {
        public final int message;
        public final String getter;
        public final IntUnaryOperator toOwn;
        Signal(int message, String getter, IntUnaryOperator toOwn) { this.message = message; this.getter = getter; this.toOwn = toOwn; }
        /** The question that says whether this car has the message, as a gate is named. */
        public String question() { return "body:hasMessage(" + message + ")"; }
    }

    private static final Map<String, List<Signal>> SIGNALS = new HashMap<>();

    private static void signal(Setting s, String field, int message, String getter, IntUnaryOperator toOwn) {
        SIGNALS.computeIfAbsent(s.name() + "." + field, k -> new ArrayList<>()).add(new Signal(message, getter, toOwn));
    }

    // The choices of BYD's ADAS > Safety Assist page, read from the code of the Settings app taken from a real Sealion 7, in the order the page asks.
    // That car has messages 112 and 137 and not 141 (its own log).
    static {
        signal(Setting.SIGN_RECOGNITION, "on", 141, "getTrafficSignRecognize2D5State", n -> n == 0 ? 0 : n >= 1 && n <= 5 ? 1 : n == 6 ? 4 : -1);
        signal(Setting.SIGN_RECOGNITION, "on", 137, "getTrafficSignRecognize2B4State", n -> n);
        signal(Setting.SPEED_CONTROL, "on", 141, "getIntelligentSpeedLimitControl2D5State", n -> n);
        signal(Setting.ADAS_FCW, "warning", 112, "getPredictCrashAlert138Mode", n -> n);
    }

    /** The other getters a field may be read from, in the order the car is asked; empty for most. */
    public static List<Signal> signals(Setting s, String field) {
        List<Signal> l = SIGNALS.get(s.name() + "." + field);
        return l == null ? Collections.<Signal>emptyList() : Collections.unmodifiableList(l);
    }

    /** The one this car's page reads instead of the Part's own getter, or null for the Part's own (also when the car does not answer). */
    public static Signal signal(Setting s, PartsCapability.Part p, CarCalls car) {
        for (Signal x : signals(s, p.field)) if (car.raw("body", "hasMessage", x.message) == 1) return x;
        return null;
    }

    /** One Part: its codec is the Wire's for the field; a row with none is a bug in this app, so it fails at once rather than when the car is read. */
    private static PartsCapability.Part part(Setting s, String field, String svc, String getter, String setter) {
        Wire.Codec c = Wire.codec(s, field);
        if (c == null) throw new IllegalStateException("no Wire codec for " + s + "." + field);
        PartsCapability.Part p = new PartsCapability.Part(field, c, svc, getter, setter);
        List<PartsCapability.Part> l = TABLE.get(s);
        if (l == null) { l = new ArrayList<>(); TABLE.put(s, l); }
        l.add(p);
        return p;
    }



    static {
        part(Setting.HUD, "on", "setting", "getHudState", "setHudState");
        part(Setting.HUD, "brightness", "setting", "getHudBrightness", "setHudBrightness");
        part(Setting.HUD, "height", "setting", "getHudHeight", "setHudHeight");
        part(Setting.HUD, "rotation", "setting", "getHudRotationAngle", "setHudRotationAngle");
        part(Setting.HUD, "displayMode", "setting", "getHudMode", "setHudMode");
        part(Setting.HUD, "safeDriving", "setting", "getHudDisplayContentDriver", "setHudDisplayContentDriver");
        part(Setting.HUD, "navigation", "setting", "getHudDisplayContentNavigation", "setHudDisplayContentNavigation");

        part(Setting.DRIVE_MODE, "mode", "body", "getOperationMode", "setOperationMode");
        part(Setting.CREEP, "on", "setting", "getCreepModeState", "setCreepModeState");
        part(Setting.LOCK_BEHAVIOUR, "autoLock", "setting", "getIntelligentLockState", "setIntelligentLockState");
        part(Setting.LOCK_BEHAVIOUR, "closeWindows", "setting", "getLockCarRiseWindow", "setLockCarRiseWindow");
        part(Setting.WELCOME, "lights", "setting", "getSmartWelcomeLightState", "setSmartWelcomeLightState");

        // Two Parts on one call with opposite skips: "on" off writes 241, anything else writes the speed.
        // BYD's "Speed Limit Warning (SLW)", a switch. A real Sealion 7 (2026-12-07) showed it on while getSpeedReminderValue, tried first, read off; it answers
        // on the 2B4 reading. Written as the Alerts write it: 2 on, 1 off.
        List<PartsCapability.Part> slw = new ArrayList<>();
        slw.add(new PartsCapability.Part("on", new Wire.Codec(Wire.Status.ASSUMED, "reads 1 on, 0 or 2 off; writes 2 on, 1 off",
                raw -> raw == 1 ? Boolean.TRUE : raw == 0 || raw == 2 ? Boolean.FALSE : null,
                v -> Boolean.TRUE.equals(v) ? AlertWire.ON : AlertWire.OFF), "assist", "getIntelligentSpeedLimitAlert2B4State", "setIntelligentSpeedLimitAlertState"));
        TABLE.put(Setting.ADAS_SPEED_WARN, slw);
        // for a car whose alarm is a speed (EvoWire): off, it holds none
        NOT_COMPARED.put(Setting.ADAS_SPEED_WARN, v -> Boolean.FALSE.equals(v.get("on")) ? Collections.singleton("speed") : Collections.<String>emptySet());

        part(Setting.CLIMATE, "sync", "hvac", "getAcTemperatureControlMode", "setAcTemperatureControlMode").pre(0);
        part(Setting.CLIMATE, "driverTemp", "hvac", "getTempratureMain", "setAcTemperatureMain");
        part(Setting.CLIMATE, "passengerTemp", "hvac", "getTempratureDeputy", "setAcTemperatureDeputy").skip(SYNCED);
        part(Setting.CLIMATE, "auto", "hvac", "getAcControlMode", "setAcControlMode").pre(0).skip(ON_AUTO);
        part(Setting.CLIMATE, "fan", "hvac", "getAcWindLevel", "setAcWindLevel").pre(0).skip(ON_AUTO).lenient();   // a real Sealion 7 reads 0 while the climate is off (2026-12-11)
        part(Setting.CLIMATE, "distribution", "hvac", "getAcWindMode", "setAcWindMode").pre(0).skip(ON_AUTO);
        part(Setting.CLIMATE, "ac", "hvac", "getAcCompressorMode", "setAcCompressorMode").pre(0);
        part(Setting.CLIMATE, "recirculation", "hvac", "getAcCycleMode", "setAcCycleMode").pre(0);
        part(Setting.CLIMATE, "auto", "hvac", "getAcControlMode", "setAcControlMode").pre(0).skip(v -> !ON_AUTO.test(v));   // Auto goes last
        NOT_COMPARED.put(Setting.CLIMATE, v -> {
            Set<String> out = new HashSet<>();
            if (ON_AUTO.test(v)) { out.add("fan"); out.add("distribution"); }
            if (SYNCED.test(v)) out.add("passengerTemp");
            return out;
        });

        // One call, one value: the settings BYD's own Settings pages change with a single setter. Each is offered only while the car answers a value the codec knows.
        part(Setting.REGEN, "level", "setting", "getEnergyFeedback", "setEnergyFeedback").probe();
        part(Setting.STEERING_FEEL, "feel", "setting", "getSteerAssis", "setSteerAssis").probe();
        part(Setting.BRAKE_FEEL, "feel", "setting", "getBrakePedalMode", "setBrakePedalMode").probe();
        part(Setting.AUTO_WIPER, "on", "setting", "getAutoRainWiperState", "setAutoRainWiperState").probe();
        part(Setting.MIRROR_FOLD, "autoFold", "setting", "getAutoExternalRearMirrorFollowUpSwitch", "setAutoExternalRearMirrorFollowUpSwitch").probe();
        part(Setting.HEADLIGHT_HEIGHT, "level", "setting", "getHeadlampLevel", "setHeadlampLevel").probe();
        part(Setting.MIRROR_FOLD, "reverseTilt", "setting", "getRearViewMirrorFlip", "setRearViewMirrorFlip").probe();
        part(Setting.EASY_ENTRY, "on", "setting", "getDriverSeatAutoReturn", "setDriverSeatAutoReturn").probe();
        part(Setting.WINDOW_SHORTCUTS, "keyClose", "setting", "getRemoteControlUpwindowState", "setRemoteControlUpwindowState").probe();
        part(Setting.WINDOW_SHORTCUTS, "keyOpen", "setting", "getRemoteControlDownwindowState", "setRemoteControlDownwindowState").probe();
        part(Setting.WINDOW_SHORTCUTS, "microClose", "setting", "getMicroSwitchLockWindowState", "setMicroSwitchLockWindowState").probe();
        part(Setting.WINDOW_SHORTCUTS, "microOpen", "setting", "getMicroSwitchUnlockWindowState", "setMicroSwitchUnlockWindowState").probe();
        part(Setting.HOME_LIGHTS, "afterExit", "setting", "getBackHomeLightDelayValue", "setBackHomeLightDelayValue").probe();
        part(Setting.HOME_LIGHTS, "beforeEnter", "setting", "getLeftHomeLightDelayValue", "setLeftHomeLightDelayValue").probe();
        part(Setting.ADAS_BSD, "on", "assist", "getBlindMonitorState1", "setBlindMonitorState").probe();
        part(Setting.ADAS_DOW, "on", "assist", "getOpenDoorAlertState", "setOpenDoorAlertState").probe();
        part(Setting.ADAPTIVE_LIGHT, "on", "assist", "getAiDistanceLight2B4State", "setAiDistanceLightState").probe();
        part(Setting.CRUISE_ASSIST, "on", "assist", "getAINavigationState", "setAINavigationState").probe();
        part(Setting.SIGN_RECOGNITION, "on", "assist", "getTrafficSignRecognize316State", "setTrafficSignRecognizeState").probe();
        part(Setting.SPEED_CONTROL, "on", "assist", "getIntelligentSpeedLimitControl32FState", "setIntelligentSpeedLimitControlState").probe();
        part(Setting.LANE_ALERT, "alert", "assist", "getAlarmType", "setAlarmType").probe();
        part(Setting.ADAS_RCW, "on", "assist", "getRearCrashAlertState", "setRearCrashAlertState").probe();
        part(Setting.ADAS_FCW, "warning", "assist", "getPredictCrashAlert32DMode", "setPredictCrashAlertMode").probe();
        part(Setting.ADAS_FCTA, "on", "assist", "getFrontTrafficCrossAlertState", "setFrontTrafficCrossAlertState").probe();
        part(Setting.ADAS_RCTA, "on", "assist", "getRearTrafficCrossAlertState", "setRearTrafficCrossAlertState").probe();
        part(Setting.ADAS_RCTB, "on", "assist", "getRearTrafficBrakeAlertState", "setRearTrafficBrakeAlertState").probe();
        part(Setting.CLUSTER_BRIGHTNESS, "level", "cabin", "getInstrumentBrightnessLeft", "setInstrumentBrightness").probe();
        part(Setting.INSTRUMENT, "navDisplay", SealionPartsPort.GLOBAL, "moet_extension_navi_display_mode", "moet_extension_navi_display_mode");
        part(Setting.INSTRUMENT, "mileage", "cabin", "getMilesType", "setMilesType").probe();
        part(Setting.RANGE_DISPLAY, "mode", "body", "getDriveDistanceShowMode", "setDriveDistanceShowMode").probe();
        part(Setting.COMFORT_PARKING, "on", "setting", "getComfortableParkingState", "setComfortableParkingState").probe();
        part(Setting.AC_EXTRAS, "autoMode", "setting", "getACAutoAir", "setACAutoAir").probe();
        part(Setting.AC_EXTRAS, "remoteMinutes", "hvac", "getAcRemoteCtrlTime", "setAcRemoteCtrlTime").probe();
        part(Setting.AC_EXTRAS, "purification", "setting", "getAutoPurificationState", "setAutoPurification").probe();
        part(Setting.AC_EXTRAS, "parkingRecirculation", "setting", "getACPauseCycle", "setACPauseCycle").probe();
        part(Setting.AC_EXTRAS, "callFanReduction", "setting", "getACBTWind", "setACBTWindS4E3").probe();
    }

    // ---- fitment gates (see the methods above) -------------------------------------------------------------------------
    static {
        SETTING_GATE.put(Setting.HUD, "body:hasMessage(156)");
        SETTING_GATE.put(Setting.DRIVE_MODE, "body:getOperationMode");
        SETTING_GATE.put(Setting.CREEP, "selfstudy:getCreepConfig");
        SETTING_GATE.put(Setting.ADAS_SPEED_WARN, "selfstudy:getRemindSpeedSupport");
        SETTING_GATE.put(Setting.CLIMATE, "hvac:getAcWindLevel");
        // the single-call Settings: BYD's own page shows the row only when its fitment question answers yes
        SETTING_GATE.put(Setting.STEERING_FEEL, "selfstudy:getSteerAssisSupport");
        SETTING_GATE.put(Setting.BRAKE_FEEL, "selfstudy:getBrakePedalModeSupport");
        SETTING_GATE.put(Setting.AUTO_WIPER, "selfstudy:getAutoWiperSupport");
        SETTING_GATE.put(Setting.MIRROR_FOLD, "setting:getAutoExternalRearMirrorFollowUpSwitchSupport");
        SETTING_GATE.put(Setting.HEADLIGHT_HEIGHT, "selfstudy:getHeadlampSupport");
        SETTING_GATE.put(Setting.ADAS_BSD, "selfstudy:getSupportBlindSpotAssist");
        SETTING_GATE.put(Setting.ADAS_DOW, "selfstudy:getSupportDoorOpenWarning");
        SETTING_GATE.put(Setting.ADAPTIVE_LIGHT, "selfstudy:getSupportAiDistanceLight");
        SETTING_GATE.put(Setting.COMFORT_PARKING, "selfstudy:getComfortableParkingSupport");
        SETTING_GATE.put(Setting.CRUISE_ASSIST, "selfstudy:getSupportIntelligentNavigation");
        SETTING_GATE.put(Setting.SIGN_RECOGNITION, "selfstudy:getSupportTrafficSignRecogniton");
        SETTING_GATE.put(Setting.LANE_ALERT, "selfstudy:getSupportShakeAlert");
        SETTING_GATE.put(Setting.ADAS_RCW, "selfstudy:getSupportRearCollisionWarning");
        SETTING_GATE.put(Setting.ADAS_FCW, "selfstudy:getHasPredictCrashAlertMode");
        SETTING_GATE.put(Setting.ADAS_RCTA, "selfstudy:getSupportRearTrafficCrossingAlert");
        SETTING_GATE.put(Setting.ADAS_RCTB, "selfstudy:getSupportRearCrossBrake");
        SETTING_GATE.put(Setting.CLUSTER_BRIGHTNESS, "selfstudy:getInstrumentHeightSupport");
        SETTING_GATE.put(Setting.RANGE_DISPLAY, "selfstudy:getDriveDistanceShowModeSupport");
        WRITABLE_GATE.put(Setting.STEERING_FEEL, "setting:getSteerAssisSupported");
        WRITABLE_GATE.put(Setting.RANGE_DISPLAY, "setting:getTrailerModeMileage");
        for (String f : new String[]{"rotation", "displayMode", "safeDriving", "navigation"}) PART_GATE.put("HUD." + f, "setting:getHudModeParams");
        PART_GATE.put("MIRROR_FOLD.reverseTilt", "body:hasMessage(174)");
        PART_GATE.put("LOCK_BEHAVIOUR.autoLock", "selfstudy:getIntelligentLockSupport");
        PART_GATE.put("LOCK_BEHAVIOUR.closeWindows", "selfstudy:getLockCarRiseWindowSupport");
        PART_GATE.put("WELCOME.lights", "selfstudy:getUsherLightSupport");
        PART_GATE.put("CLIMATE.driverTemp", "hvac:getTemperatureUnit");
        PART_GATE.put("CLIMATE.passengerTemp", "hvac:getTemperatureUnit");
    }
}
