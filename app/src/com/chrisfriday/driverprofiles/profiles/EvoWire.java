package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The Atto 3 Evo's Wire: which bydauto call reads and writes each field of each Setting, and the numbers on the wire (the settings the
 * real backend did not offer). Pure Java, no Android, unit-tested on the Mac. The Sealion 7's table is {@link Wire}; the two are independent
 * (different platform, different calls), but a codec is the same {@link Wire.Codec}.
 */
public final class EvoWire {
    private EvoWire() {}

    /** One field of a Setting: the bydauto device category (as EvoBypass.Category names it, the Part's target), its getter and setter, and the numbers. */
    public static final class Part extends PartsCapability.Part {
        public final String category;
        /** BYD's own visibility checks for this part, by {@link Gates#evo} id: every one must pass, or the part is not offered. */
        public final List<String> gates = new ArrayList<>();
        Part(String field, String category, String getter, String setter, Wire.Codec codec, Predicate<Map<String, Object>> skip) {
            super(field, codec, category, getter, setter);
            this.category = category;
            this.skip = skip;
        }
        /** The word this field goes by on the Evo (key {@code field.<word>}), where its call does something other than the field's own name says; else null. */
        String word;

        Part word(String key) { word = key; return this; }

        Part gate(String id) { Gates.evo(id); gates.add(id); return this; }   // an id nobody registered fails at once, not when the car is read
    }

    private static final Wire.Status A = Wire.Status.ASSUMED;
    private static final Map<Setting, List<Part>> TABLE = new EnumMap<>(Setting.class);

    /** The parts of a Setting this backend can offer, in order; empty when none. */
    public static List<Part> parts(Setting s) { List<Part> p = TABLE.get(s); return p == null ? Collections.<Part>emptyList() : p; }

    /** The name of a field on this car, for Lang.field: the part's own word where it has one, else the field itself. */
    public static String word(Setting s, String field) {
        for (Part p : parts(s)) if (p.field.equals(field) && p.word != null) return p.word;
        return field;
    }

    /** Every Setting with at least one part. */
    public static java.util.Set<Setting> settings() { return Collections.unmodifiableSet(TABLE.keySet()); }

    /** 1 = on, 0 = off, both ways (the setter takes only 0 and 1; which is on is ASSUMED). */
    static Object sw(int raw) { return raw == 1 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null; }
    static Integer swWrite(Object v) { return v instanceof Boolean ? Integer.valueOf(((Boolean) v) ? 1 : 0) : null; }
    /** ADAS switches: the getter returns the HAL's own number (1 on, 2 off by BYD's sibling convention, 0 off by the setter's), both read as off. ASSUMED. */
    static Object adasSw(int raw) { return raw == 1 ? Boolean.TRUE : raw == 0 || raw == 2 ? (Object) Boolean.FALSE : null; }
    /** 1 = on, 2 = off (the auto wiper takes 0, 1 or 2; 0 is not mapped). */
    static Object sw12(int raw) { return raw == 1 ? Boolean.TRUE : raw == 2 ? (Object) Boolean.FALSE : null; }
    static Integer sw12Write(Object v) { return v instanceof Boolean ? Integer.valueOf(((Boolean) v) ? 1 : 2) : null; }
    /** Welcome light: 0 off, 1 on, 2 unknown. */
    static Object welcome(int raw) { return raw == 1 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null; }

    /** 1 on, 2 off, strictly (child detection, welcome light reads leniently below). */
    static Object sw12strict(int raw) { return raw == 1 ? Boolean.TRUE : raw == 2 ? (Object) Boolean.FALSE : null; }
    /** Welcome light: BYD's page writes 1 on and 2 off and reads on only for 1; the setter also takes 0. */
    static Object welcomeRead(int raw) { return raw == 1 ? Boolean.TRUE : raw == 0 || raw == 2 ? (Object) Boolean.FALSE : null; }
    /** ADAS switches on 2 / off 1; 3 means the car does not allow it right now. */
    static Object on2(int raw) { return raw == 2 ? Boolean.TRUE : raw == 1 ? (Object) Boolean.FALSE : null; }
    static Integer on2Write(Object v) { return v instanceof Boolean ? Integer.valueOf(((Boolean) v) ? 2 : 1) : null; }
    /** Driver monitoring: reads on for 0 or 1, off for 2 or 3; writes 1 on, 3 off. */
    static Object dms(int raw) { return raw == 0 || raw == 1 ? Boolean.TRUE : raw == 2 || raw == 3 ? (Object) Boolean.FALSE : null; }
    static Integer dmsWrite(Object v) { return v instanceof Boolean ? Integer.valueOf(((Boolean) v) ? 1 : 3) : null; }
    /** Creep: written 1 on / 2 off, but BYD's page reads on for a status of 1, 2 or 3 (0 off). */
    static Object creepRead(int raw) { return raw >= 1 && raw <= 3 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null; }
    static Integer creepWrite(Object v) { return v instanceof Boolean ? Integer.valueOf(((Boolean) v) ? 1 : 2) : null; }
    /** Mirror reverse tilt: setter 1 on / 0 off, and the setter turns 0 into 2, so the getter answers 2 for off. */
    static Object flipRead(int raw) { return raw == 1 ? Boolean.TRUE : raw == 0 || raw == 2 ? (Object) Boolean.FALSE : null; }
    /** Lane: off 0, departure warning 1, keeping assist 2 (LKS mode 3 and 4 exist and are not mapped). */
    static Object lane(int raw) { return raw == 0 ? "off" : raw == 1 ? "alert" : raw == 2 ? (Object) "assist" : null; }
    static Integer laneWrite(Object v) { return "off".equals(v) ? Integer.valueOf(0) : "alert".equals(v) ? Integer.valueOf(1) : "assist".equals(v) ? Integer.valueOf(2) : null; }
    /** Brake feel: comfort 2, sport 0 written; BYD's page reads comfort for 2 and sport for anything else. */
    static Object brakeFeel(int raw) { return raw == 2 ? "comfort" : raw == 0 || raw == 1 ? (Object) "sport" : null; }
    static Integer brakeFeelWrite(Object v) { return "comfort".equals(v) ? Integer.valueOf(2) : "sport".equals(v) ? Integer.valueOf(0) : null; }
    /** Regen: standard 2, larger 3 (the app's "high"); 4 is "super larger", which the app has no choice for. */
    static Object regen(int raw) { return raw == 2 ? "standard" : raw == 3 ? (Object) "high" : null; }
    static Integer regenWrite(Object v) { return "standard".equals(v) ? Integer.valueOf(2) : "high".equals(v) ? Integer.valueOf(3) : null; }

    static Object level(int raw) { return raw >= 1 && raw <= 11 ? (Object) raw : null; }
    static Integer levelWrite(Object v) { return v instanceof Number ? Math.max(1, Math.min(11, ((Number) v).intValue())) : null; }

    /** Reads: the remapped numbers (see the class doc). */
    static Object driveMode(int raw) { return raw == 2 ? "normal" : raw == 3 ? "eco" : raw == 1 ? "sport" : raw == 4 ? (Object) "snow" : null; }
    /** Writes: the SDK's own numbers, which the setter remaps itself. */
    static Integer driveModeWrite(Object v) { return "normal".equals(v) ? Integer.valueOf(1) : "eco".equals(v) ? Integer.valueOf(2) : "sport".equals(v) ? Integer.valueOf(3) : "snow".equals(v) ? Integer.valueOf(4) : null; }

    static Object feel(int raw) { return raw == 1 ? "comfort" : raw == 2 ? (Object) "sport" : null; }
    static Integer feelWrite(Object v) { return "comfort".equals(v) ? Integer.valueOf(1) : "sport".equals(v) ? Integer.valueOf(2) : null; }

    private static void put(Setting s, Part p) {
        List<Part> l = TABLE.get(s); if (l == null) { l = new ArrayList<>(); TABLE.put(s, l); } l.add(p);
    }
    private static Part part(String field, String cat, String getter, String setter, String source, Wire.Decode d, Wire.Encode e) {
        return new Part(field, cat, getter, setter, new Wire.Codec(A, source, d, e), null);
    }

    static {
        put(Setting.EASY_ENTRY, part("on", "SETTING", "getDriverSeatAutoReturn", "setDriverSeatAutoReturn", "BYD's SeatWelcome page: 1 on, 0 off", EvoWire::sw, EvoWire::swWrite));
        // "Lock when driving": BYD's DrivingAutoLock page (setOverspeedLockingState 1 / 0), offered when its getAutoLock gate reads 1 or 2. (An earlier pass used setAutoLockSwitch, which no BYD page uses.)
        put(Setting.LOCK_BEHAVIOUR, part("autoLock", "SETTING", "getOverspeedLockingState", "setOverspeedLockingState", "BYD's DrivingAutoLock page: 1 on, 0 off", EvoWire::sw, EvoWire::swWrite).gate("SETTING:getAutoLock").word("lockWhileDriving"));
        put(Setting.LOCK_BEHAVIOUR, part("closeWindows", "SETTING", "getLockCarRiseWindow", "setLockCarRiseWindow", "BYD's LockAutoUpWindow page: 1 on, 0 off", EvoWire::sw, EvoWire::swWrite));
        put(Setting.MIRROR_FOLD, part("autoFold", "SETTING", "getAutoExternalRearMirrorFollowUpSwitch", "setAutoExternalRearMirrorFollowUpSwitch", "BYD's MirrorAutoWrap page: 1 on, 0 off", EvoWire::sw, EvoWire::swWrite));
        put(Setting.MIRROR_FOLD, part("reverseTilt", "SETTING", "getRearViewMirrorFlip", "setRearViewMirrorFlip", "BYD's MirrorAutoReverse page: writes 1 / 0 (the setter makes 0 into 2), reads on for 1", EvoWire::flipRead, EvoWire::swWrite));
        put(Setting.AUTO_WIPER, part("on", "SETTING", "getAutoRainWiperState", "setAutoRainWiperState", "BYD's AutoRainBrush page: writes 1 on, 2 off, reads on for 1", EvoWire::sw12, EvoWire::sw12Write));
        put(Setting.HEADLIGHT_HEIGHT, part("level", "SETTING", "getLeftHeadlampLevel", "setHeadlampLevel", "BYD's HeadLightHeightAdjust page: reads the left lamp (the right when the left is 0); the setter takes 0 to 11, the app offers 1 to 11", EvoWire::level, EvoWire::levelWrite));
        put(Setting.WELCOME, part("lights", "SETTING", "getSmartWelcomeLightState", "setSmartWelcomeLightState", "BYD's SmartWelcomeLight page: writes 1 on, 2 off, reads on for 1", EvoWire::welcomeRead, EvoWire::sw12Write));
        put(Setting.STEERING_FEEL, part("feel", "SETTING", "getSteerAssis", "setSteerAssis", "BYD's SteeringAssist page: first choice (Comfort) is 1, Sport is 2", EvoWire::feel, EvoWire::feelWrite).gate("SETTING:hasFeature:PowerSteering"));
        put(Setting.BRAKE_FEEL, part("feel", "ADAS", "getBrakeFootSenseState", "setBrakeFootSenseState", "BYD's BreakAdjust page: Comfort written 2, Sport written 0, reads Comfort for 2", EvoWire::brakeFeel, EvoWire::brakeFeelWrite));
        put(Setting.REGEN, part("level", "SETTING", "getEnergyFeedback", "setEnergyFeedback", "BYD's EnergyFeedback page: standard 2, larger 3, super larger 4", EvoWire::regen, EvoWire::regenWrite));
        put(Setting.DRIVE_MODE, part("mode", "ENERGY", "getOperationMode", "setOperationMode", "framework setter takes 1 to 6 and remaps 3 to 1, 1 to 2, 2 to 3; the getter answers the remapped number: reads and writes differ (no BYD page found)", EvoWire::driveMode, EvoWire::driveModeWrite));
        put(Setting.ADAS_AEB, part("on", "ADAS", "getAEBState", "setAEBState", "BYD's AutoBrake page: writes 1 on, 0 off, reads on for 1", EvoWire::adasSw, EvoWire::swWrite).gate("ADAS:raw:ADAS_HAS2_AEB"));
        put(Setting.ADAS_LANE, part("mode", "ADAS", "getLKSMode", "setLKSMode", "BYD's LaneDws (mode 1) and LaneKeep (mode 2) pages: off 0, warning 1, assist 2", EvoWire::lane, EvoWire::laneWrite));
        put(Setting.ADAS_CPD, part("on", "SETTING", "raw:SETTING_CPD_SWITCH_STATUS", "raw:SETTING_CPD_SWITCH_STATUS_SET", "BYD's CpdChildDetectSwitch page: 1 on, 2 off", EvoWire::sw12strict, EvoWire::sw12Write));
        put(Setting.ADAS_FCTB, part("on", "ADAS", "raw:ADAS_FCTB_SWITCH_STATUS", "raw:ADAS_FCTB_SWITCH_SET", "BYD's FrontBraking page: on 2, off 1, 3 not allowed", EvoWire::on2, EvoWire::on2Write).gate("ADAS:raw:ADAS_FCTB_CONFIG"));
        put(Setting.ADAS_ELKA, part("on", "ADAS", "raw:ADAS_ELKA_SWITCH_STATE", "raw:ADAS_ELKA_SWITCH_SET", "BYD's UrgentLaneAssist page: on 2, off 1", EvoWire::on2, EvoWire::on2Write).gate("ADAS:raw:ADAS_ELKA_CONFIG"));
        put(Setting.ADAS_CHIME, part("on", "ADAS", "raw:ADAS_ISLA_SWITCH_STATUS_5R13V", "raw:ADAS_ISLA_SWITCH_SET", "BYD's LimitAlert page (speed limit alert): on 2, off 1", EvoWire::on2, EvoWire::on2Write).gate("ADAS:raw:ADAS_SLR_ISLA_CONFIG"));
        put(Setting.ADAS_DMS, part("on", "SETTING", "raw:SETTING_DMS_CONFIG_MODE", "raw:SETTING_DMS_CONFIG_MODE_SET", "BYD's Dms50FSettingsUtils: on 1, off 3, reads on for 0 or 1", EvoWire::dms, EvoWire::dmsWrite).gate("SETTING:raw:SETTING_DMS_STUDY_CONFIG"));
        put(Setting.CREEP, part("on", "SETTING", "raw:SETTING_CRAWL_SWITCH_STATUS", "raw:SETTING_CRAWL_SWITCH_STATUS_SET", "BYD's Creep page: written 1 on, 2 off; reads on for 1, 2 or 3", EvoWire::creepRead, EvoWire::creepWrite)
                .gate("SETTING:raw:SETTING_IS_CRAWL_FUNCTION_CONFIGURED").gate("SETTING:raw:SETTING_CRAWL_PLACEMENT_POSITION"));
        // The speed alarm is one number (35 to 241 in the setter; the app offers 60 to 240, 241 = off), so "on" is only ever a write of 241 and the speed is the write that switches it on.
        Wire.Codec on = Wire.codec(Setting.ADAS_SPEED_WARN, "on"), speed = Wire.codec(Setting.ADAS_SPEED_WARN, "speed");
        put(Setting.ADAS_SPEED_WARN, new Part("on", "SETTING", "getSpeedReminderValue", "setSpeedReminderValue", new Wire.Codec(A, "framework setter takes 35 to 241; 241 off as on the Sealion", on::decode, on::encode),
                v -> !Boolean.FALSE.equals(v.get("on"))));
        put(Setting.ADAS_SPEED_WARN, new Part("speed", "SETTING", "getSpeedReminderValue", "setSpeedReminderValue", new Wire.Codec(A, "framework setter takes 35 to 241; 241 off as on the Sealion", speed::decode, speed::encode),
                v -> Boolean.FALSE.equals(v.get("on"))));
    }

    // Fields whose numbers an Atto 3 Evo has confirmed (the validation session, issue 20; tools/validation/apply-validation.py --wire-java EvoWire.java edits this block).
    private static final String[] PROVEN_ON_CAR = {
            // BEGIN PROVEN_ON_CAR
            // END PROVEN_ON_CAR
    };

    static {
        for (String k : PROVEN_ON_CAR) {
            boolean found = false;
            for (Map.Entry<Setting, List<Part>> e : TABLE.entrySet())
                for (int i = 0; i < e.getValue().size(); i++) {
                    Part p = e.getValue().get(i);
                    if (!(e.getKey().name() + "." + p.field).equals(k)) continue;
                    final Wire.Codec c = p.codec;
                    Part q = new Part(p.field, p.category, p.getter, p.setter, new Wire.Codec(Wire.Status.PROVEN, c.source + " Confirmed on a car.", c::decode, c::encode), p.skip);
                    q.gates.addAll(p.gates);
                    e.getValue().set(i, q);
                    found = true;
                }
            if (!found) throw new IllegalStateException("PROVEN_ON_CAR names no codec: " + k);
        }
    }

    /** For the unit test and the validation tooling: every "SETTING.field" with its call names. */
    public static Map<String, String> describe() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<Setting, List<Part>> e : TABLE.entrySet())
            for (Part p : e.getValue()) m.put(e.getKey().name() + "." + p.field, p.category + "." + p.getter + "/" + p.setter);
        return m;
    }
}
