package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Fitment gates (see GLOSSARY): the questions the real backend asks the car to learn whether a Setting is on THIS car. A gate is one getter, named
 * as a vehicle file names it ("selfstudy:getSteerAssisSupport", "body:hasMessage(156)"), and what its answer must be. No Android in it, so the Mac tests
 * run it, and the backend asks here instead of carrying the tests as lambdas.
 */
public final class Gates {
    private Gates() {}

    /** The answer the adapter gives when the car does not answer (the call is missing or failed). */
    public static final int NO_ANSWER = Integer.MIN_VALUE;

    public enum Kind { FITMENT, LIVE }

    /** Asks the car one getter: {@code read("selfstudy", "getSteerAssisSupport")}, or with arguments {@code read("body", "hasMessage", 156)}. */
    public interface Reader { int read(String svc, String getter, int... args); }

    public interface Test { boolean passes(int answer); }

    public static final class Gate {
        public final String id;
        public final Kind kind;
        public final Wire.Status status;
        public final String source;
        private final Test test;

        Gate(String id, Kind kind, Wire.Status status, String source, Test test) {
            this.id = id; this.kind = kind; this.status = status; this.source = source; this.test = test;
        }

        /** True when the answer passes this gate's test. A gate with no test of its own (a composite decides) is an error to ask. */
        public boolean passes(int answer) {
            if (test == null) throw new IllegalStateException(id + " has no test of its own: read it and decide in the composite");
            return test.passes(answer);
        }

        public boolean hasTest() { return test != null; }

        int read(Reader r) {
            CarReads.Read q = CarReads.Read.of(id);   // not kept: an Evo gate's name ("ADAS:raw:X") splits the same way, at its first colon
            return r.read(q.svc, q.getter, q.args());
        }
    }

    /** Does the gate pass on this car. */
    public static boolean ok(String id, Reader r) { Gate g = gate(id); return g.passes(g.read(r)); }

    /** The car's raw answer to a registered gate, for a composite that decides from it (a gate that is not registered is a bug, not a no-answer). */
    public static int read(String id, Reader r) { Gate g = gate(id); return g.read(r); }

    public static Gate gate(String id) {
        Gate g = table().get(id);
        if (g == null) throw new IllegalArgumentException("no such gate: " + id);
        return g;
    }

    public static Map<String, Gate> all() { return Collections.unmodifiableMap(table()); }

    /** The FITMENT gates the real backend reads for a Setting, in no particular order: what a vehicle file has to list for it. Empty when it reads none. */
    public static List<String> reads(Setting s) {
        List<String> out = new ArrayList<>();
        String[] ids = reads().get(s);
        if (ids != null) for (String id : ids) if (gate(id).kind == Kind.FITMENT) out.add(id);
        return out;
    }

    /** Every gate the real backend reads for a Setting, live ones too (for a listing; a vehicle file lists only {@link #reads}). */
    public static List<Gate> readsAll(Setting s) {
        List<Gate> out = new ArrayList<>();
        String[] ids = reads().get(s);
        if (ids != null) for (String id : ids) out.add(gate(id));
        return out;
    }

    // ---- the Atto 3 Evo's gates -------------------------------------------------------------------------------------------------------------
    // The same questions in the same words (a getter, and what its answer must be, with a status and a source), on the other platform: a gate is named
    // "CATEGORY:call" with the bydauto device category in capitals ("SETTING:getAutoLock", "ADAS:raw:ADAS_HAS2_AEB"), where a call is a getter name, a raw
    // feature id ("raw:NAME") or a fitment question ("hasFeature:NAME"). Kept in a table of their own: the Sealion's gates are listed by its vehicle
    // files and all used by BydCarBackend (GatesTest holds it to that), and the Evo has no vehicle file yet.

    /** Does the Evo gate pass on this car. {@code r} is asked with the device category and the call, and answers {@link #NO_ANSWER} when it cannot. */
    public static boolean evoOk(String id, Reader r) { Gate g = evo(id); return g.passes(g.read(r)); }

    public static Gate evo(String id) {
        Gate g = evoTable().get(id);
        if (g == null) throw new IllegalArgumentException("no such Evo gate: " + id);
        return g;
    }

    public static Map<String, Gate> evoAll() { return Collections.unmodifiableMap(evoTable()); }

    private static Map<String, Gate> evoTable;

    private static synchronized Map<String, Gate> evoTable() {
        if (evoTable != null) return evoTable;
        Map<String, Gate> t = new LinkedHashMap<>();
        final Wire.Status A = Wire.Status.ASSUMED;
        final String page = "Recorded by the maintainer: ";
        fit(t, "SETTING:getAutoLock", A, page + "DrivingAutoLock is offered when this reads 1 or 2", v -> v == 1 || v == 2);
        fit(t, "SETTING:hasFeature:PowerSteering", A, page + "SteeringAssist is offered when the car has the power steering feature (reads 1)", v -> v == 1);
        fit(t, "ADAS:raw:ADAS_HAS2_AEB", A, page + "BrakeAssist's AEB row is offered when this reads 1", v -> v == 1);
        fit(t, "ADAS:raw:ADAS_FCTB_CONFIG", A, page + "FrontBraking is offered when this reads 1", v -> v == 1);
        fit(t, "ADAS:raw:ADAS_ELKA_CONFIG", A, page + "UrgentLaneAssist is offered when this reads 1", v -> v == 1);
        fit(t, "ADAS:raw:ADAS_SLR_ISLA_CONFIG", A, page + "LimitAlert (speed limit alert) is offered when this reads 1", v -> v == 1);
        fit(t, "SETTING:raw:SETTING_DMS_STUDY_CONFIG", A, "Recorded by the maintainer.", v -> v == 1);
        fit(t, "SETTING:raw:SETTING_IS_CRAWL_FUNCTION_CONFIGURED", A, page + "Creep is offered when the function is configured (reads 1)", v -> v == 1);
        fit(t, "SETTING:raw:SETTING_CRAWL_PLACEMENT_POSITION", A, page + "Creep is offered when its placement position reads 1", v -> v == 1);
        evoTable = t;
        return t;
    }

    /** Which roof types have BYD's front sunshade control (SkyWindowView.r(): 2 is "sunshade only", the fixed glass roof). */
    public static boolean sunshadeRoof(int config) { return config == 1 || config == 2 || config == 7 || config == 10 || config == 11; }

    /** The roof type: the second config answer when it is a roof type (1 to 11), else the first. */
    public static int roofConfig(int two, int one) { return two >= 1 && two <= 11 ? two : one; }

    /**
     * Is a moving Setting (seat, mirrors, sunshade) on THIS car. The ids are {@link MovementWire#gates}: the seat is on when either controller passes, the
     * mirrors when theirs does, the sunshade when the roof type (the two answers together) has a front sunshade. False for any other Setting.
     */
    public static boolean movementFitted(Setting s, Reader r) {
        List<String> ids = MovementWire.gates(s);
        switch (s) {
            case SEAT_POSITION: for (String id : ids) if (ok(id, r)) return true; return false;
            case MIRROR_POSITION: return ok(ids.get(0), r);
            case SUNSHADE: return sunshadeRoof(roofConfig(read(ids.get(0), r), read(ids.get(1), r)));
            default: return false;
        }
    }

    private static Map<String, Gate> table;
    private static Map<Setting, String[]> reads;

    private static synchronized Map<String, Gate> table() {
        if (table != null) return table;
        Map<String, Gate> t = new LinkedHashMap<>();
        final Wire.Status E = Wire.Status.SEEN, A = Wire.Status.ASSUMED;
        final String page = "Recorded by the maintainer: ";
        // one call, one value: the page's own fitment gate
        fit(t, "selfstudy:getSteerAssisSupport", E, page + "Steering Assist Mode is shown when it reads 1", v -> v == 1);
        fit(t, "setting:getSteerAssisSupported", E, page + "the Steering Assist control is greyed out unless this reads 0", v -> v == 0);
        fit(t, "selfstudy:getBrakePedalModeSupport", E, page + "Brake Assist Mode is shown when it reads 1", v -> v == 1);
        fit(t, "selfstudy:getAutoWiperSupport", E, page + "Auto Wiper is shown when it reads 1", v -> v == 1);
        fit(t, "setting:getAutoExternalRearMirrorFollowUpSwitchSupport", E, page + "Auto-fold is shown when it reads 1 or more", v -> v >= 1);
        fit(t, "selfstudy:getHeadlampSupport", E, page + "Headlight Height is shown when it reads 1", v -> v == 1);
        fit(t, "selfstudy:getDriveDistanceShowModeSupport", E, page + "Range Display Mode is shown when it reads 2", v -> v == 2);
        fit(t, "setting:getTrailerModeMileage", E, page + "Range Display Mode is greyed out (a toast says it is not available in trailer mode) unless this reads 1", v -> v == 1);
        fit(t, "selfstudy:getSupportBlindSpotAssist", E, page + "Blind Spot Detection is shown on Safety Assist when it reads 1 (hidden at 0)", v -> v == 1);
        fit(t, "selfstudy:getSupportDoorOpenWarning", E, page + "Door Open Warning is shown on Safety Assist when it reads 1 (hidden at 0)", v -> v == 1);
        fit(t, "selfstudy:getSupportAiDistanceLight", E, page + "Adaptive Front Light is shown on Safety Assist when it reads 1 (hidden at 0)", v -> v == 1);
        fit(t, "body:hasMessage(174)", E, page + "Tilt While Reversing is shown when body.hasMessage(174) reads 1", v -> v == 1);
        fit(t, "selfstudy:getComfortableParkingSupport", E, page + "Comfort Parking is shown when it reads 1", v -> v == 1);
        for (String[] g : new String[][]{{"selfstudy:getSupportIntelligentNavigation", "the Driving Assist tab with Intelligent Cruise Control"},
                {"selfstudy:getSupportTrafficSignRecogniton", "Traffic Sign Recognition"}, {"selfstudy:getSupportShakeAlert", "lane assist's Alert Mode"},
                {"selfstudy:getSupportRearCollisionWarning", "Rear Collision Warning"}, {"selfstudy:getHasPredictCrashAlertMode", "Forward Collision Warning's choices"},
                {"selfstudy:getSupportRearTrafficCrossingAlert", "Rear Cross Traffic Alert"}, {"selfstudy:getSupportRearCrossBrake", "Rear Cross Traffic Brake"},
                {"selfstudy:getInstrumentHeightSupport", "Vehicle > Instrument > Brightness"}})
            fit(t, g[0], E, page + g[1] + " is shown when it reads 1", v -> v == 1);
        // HUD
        fit(t, "body:hasMessage(156)", E, page + "the HUD page exists when body.hasMessage(156) reads 1", v -> v == 1);
        fit(t, "setting:getHudModeParams", E, page + "the HUD's full set of controls when it reads 1", v -> v == 1);
        // issue 11: the gates are ASSUMED to read 1 or more when fitted; nothing below has been seen on a BYD screen or a car
        fit(t, "body:getOperationMode", A, "ASSUMED: drive mode is there when the car answers 1 or more", v -> v >= 1);
        fit(t, "selfstudy:getCreepConfig", A, "ASSUMED: creep mode is there when this reads 1 or more", v -> v >= 1);
        fit(t, "selfstudy:getIntelligentLockSupport", A, "ASSUMED: auto-lock is there when this reads 1 or more", v -> v >= 1);
        fit(t, "selfstudy:getLockCarRiseWindowSupport", A, "ASSUMED: close windows on lock is there when this reads 1 or more", v -> v >= 1);
        fit(t, "selfstudy:getUsherLightSupport", A, "BYD's SDK asks the selfstudy service (the body service's getter of this name takes an argument). ASSUMED: welcome lights are there when this reads 1 or more", v -> v >= 1);
        fit(t, "selfstudy:getRemindSpeedSupport", A, "ASSUMED: the speed alarm is there when this reads 1 or more", v -> v >= 1);
        // climate: live answers, not fitment
        live(t, "hvac:getAcWindLevel", E, "Recorded by the maintainer.", v -> v != NO_ANSWER);
        live(t, "hvac:getTemperatureUnit", E, "BYD's SDK: 0 reads as Celsius; temperatures are offered only then", v -> v == 0);
        // movement
        fit(t, "selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", E, "My Car's own gate for the driver's seat screen: either controller reports electric adjustment 1 to 3", v -> v >= 1 && v <= 3);
        fit(t, "selfstudy:getMainDriverSeatAdjustmentConfigurationByGCtrl", E, "My Car's own gate for the driver's seat screen: either controller reports electric adjustment 1 to 3", v -> v >= 1 && v <= 3);
        fit(t, "body:getRearviewMirrorSupport", E, "My Car's mirror screen is shown when it reads 1. A real Sealion 7 answers 2 and reports and moves its four mirror positions; what 2 means is ASSUMED to be the same", v -> v == 1 || v == 2);
        // sunshade: a composite (roofConfig, sunshadeRoof) decides from the two answers, so neither has a test of its own
        fit(t, "body:getMoonRoofConfigTwo", E, "My Car (SkyWindowView): the roof type when it is 1 to 11; see Gates.roofConfig and sunshadeRoof", null);
        fit(t, "body:getMoonRoofConfig", E, "My Car (SkyWindowView): the roof type when the second config is not one; see Gates.roofConfig and sunshadeRoof", null);
        // seat heating and ventilation: a seat's button exists when its state getter answers 1 to 3
        fit(t, "setting:getSeatHeatingStateDriver", E, "Recorded by the maintainer.", v -> v >= 1 && v <= 3);
        fit(t, "setting:getSeatHeatingNotL1PState", E, "Recorded by the maintainer.", v -> v >= 1 && v <= 3);
        // ambient lighting, as BYD's My Car shows it
        final String my = "Recorded by the maintainer: ";
        fit(t, "setting:getAmbientLightColorSupport", E, my + "the Ambient Light tile is shown for a colour tier of 3 to 6 (the tier itself is read, see AmbientPalette)", null);
        fit(t, "setting:getAmbientLightSupport", E, my + "the brightness steps are shown only when this is exactly 2", v -> v == 2);
        fit(t, "setting:getAmbientAreaSupport", E, my + "the area row is shown from 2 up", v -> v >= 2);
        fit(t, "body:getAmbientColorsSupport", E, my + "Dynamic Colors is shown when this is 1", v -> v == 1);
        fit(t, "setting:getAmbientMusicModeState(1)", E, my + "Rhythm Ambient is shown when its state reads 1 or 2", v -> v == 1 || v == 2);
        table = t;
        return t;
    }

    private static void fit(Map<String, Gate> t, String id, Wire.Status st, String source, Test test) { t.put(id, new Gate(id, Kind.FITMENT, st, source, test)); }

    private static void live(Map<String, Gate> t, String id, Wire.Status st, String source, Test test) { t.put(id, new Gate(id, Kind.LIVE, st, source, test)); }

    private static synchronized Map<Setting, String[]> reads() {
        if (reads != null) return reads;
        Map<Setting, String[]> r = new EnumMap<>(Setting.class);
        // the moving Settings: their gates are the ones the backend asks (profiles/MovementWire), so the two cannot drift apart
        for (Setting s : Setting.values()) if (MovementWire.has(s)) r.put(s, MovementWire.gates(s).toArray(new String[0]));
        // Ambient lighting and seat heating: the same, from the wire modules that ask them
        r.put(Setting.SEAT_CLIMATE, SeatHeatWire.gates().toArray(new String[0]));
        r.put(Setting.AMBIENT, AmbientFitment.gates().toArray(new String[0]));
        // the Settings made of Parts: their gates are the ones the backend asks (profiles/BydParts), so the two cannot drift apart
        for (Setting s : BydParts.settings()) {
            List<String> g = BydParts.gates(s);
            if (!g.isEmpty()) r.put(s, g.toArray(new String[0]));
        }
        reads = r;
        return r;
    }
}
