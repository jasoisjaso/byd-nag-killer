package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Sealion 7's moving Settings on the wire: for the driver's seat, the mirrors and the sunshade, each Axis (the car's call that sends a position, the
 * getter that reads where it is, whether that getter answers a float, the jog that stops it, a stop value of the setter itself), the car's memory recall,
 * whether the park rules apply, and the Fitment gate ids. The rules about moving are {@link Movement}'s; asking the car is BydCarBackend's. Pure Java, so
 * every list here is checked on the Mac, and {@link Gates} and the probe derive from it instead of repeating the names.
 */
public final class MovementWire {
    private MovementWire() {}

    public static final class Axis {
        public final String field, svc, setter, getter, jog;
        /** The service the getter is on: {@link #svc} unless the car reports the position somewhere else. */
        public final String getterSvc;
        public final boolean floatGetter;
        /** A value of the setter itself that means "stop", or MIN_VALUE when it has none. */
        public final int stopValue;

        Axis(String field, String svc, String setter, String getter, boolean floatGetter, String jog, int stopValue) {
            this(field, svc, setter, svc, getter, floatGetter, jog, stopValue);
        }

        Axis(String field, String svc, String setter, String getterSvc, String getter, boolean floatGetter, String jog, int stopValue) {
            this.getterSvc = getterSvc;
            this.field = field; this.svc = svc; this.setter = setter; this.getter = getter; this.floatGetter = floatGetter; this.jog = jog; this.stopValue = stopValue;
        }

        /** The numbers the jog call takes to raise and to lower the reading; the seat's are 1 and 2. */
        public int raise = 1, lower = 2;

        /** What {@link Movement} needs to know of this Axis. */
        public Movement.Axis rule() { return jog != null ? Movement.Axis.held(field, getter) : new Movement.Axis(field, getter, false, stopValue); }
    }

    private static Axis mirror(String field, String getter, int raise, int lower) {
        Axis a = new Axis(field, "setting", "turnRearviewMirror", "body", getter, true, "turnRearviewMirror", Integer.MIN_VALUE);
        a.raise = raise;
        a.lower = lower;
        return a;
    }

    private static final class Entry {
        final List<Axis> axes; final String recallSvc, recallSetter; final boolean parkRules; final List<String> gates;
        Entry(List<Axis> axes, String recallSvc, String recallSetter, boolean parkRules, String... gates) {
            this.axes = Collections.unmodifiableList(axes); this.recallSvc = recallSvc; this.recallSetter = recallSetter; this.parkRules = parkRules;
            this.gates = Collections.unmodifiableList(Arrays.asList(gates));
        }
    }

    private static Axis axis(String field, String svc, String setter, String getter, boolean f, String jog) { return new Axis(field, svc, setter, getter, f, jog, Integer.MIN_VALUE); }

    private static final Map<Setting, Entry> TABLE = new EnumMap<>(Setting.class);
    static {
        TABLE.put(Setting.SEAT_POSITION, new Entry(Arrays.asList(
                // reach is read from "body": on a real Sealion 7 setting.getSeatHorizationDriver stayed 0 while the seat moved (Car probe, 2026-12-04).
                // That the percent setter counts the same way as that reading is ASSUMED: the check panel's short first step shows it.
                new Axis("horizontal", "setting", "turnSeatHorizationPercentDriver", "body", "getDriverSeatHorizontalPosition", true, "turnSeatHorizationDriver", Integer.MIN_VALUE),
                axis("backrest", "setting", "turnSeatbackrestPercentDriver", "getSeatbackrestPostionDriver", true, "turnSeatbackrestDriver"),
                axis("height", "setting", "turnSeatHeightPercentDriver", "getSeatTurnHeightDriver", true, "turnSeatHeightDriver")),
                "setting", "resetSeatParamsDriver", true,
                // My Car's own gate for the driver's seat screen: either controller reports electric adjustment 1..3
                "selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", "selfstudy:getMainDriverSeatAdjustmentConfigurationByGCtrl"));
        TABLE.put(Setting.MIRROR_POSITION, new Entry(Arrays.asList(
                // on a real Sealion 7 (2026-12-07) the body position setters did nothing; setting.turnRearviewMirror moves one mirror one way
                // while held: odd numbers lower a reading, even numbers raise it, 0 stops (all eight pressed on the car)
                mirror("xLeft", "getRearviewMirrorXLeft", 2, 1),
                mirror("yLeft", "getRearviewMirrorYLeft", 4, 3),
                mirror("xRight", "getRearviewMirrorXRight", 6, 5),
                mirror("yRight", "getRearviewMirrorYRight", 8, 7)),
                null, null, true, "body:getRearviewMirrorSupport"));
        // My Car shows its front sunshade control for these roof types (see Gates.sunshadeRoof); the two answers decide together (Gates.roofConfig)
        TABLE.put(Setting.SUNSHADE, new Entry(Arrays.asList(
                new Axis("position", "body", "setWindowOpenPercentPanel", "getWindowOpenPercentPanel", false, null, 254)),
                null, null, false, "body:getMoonRoofConfigTwo", "body:getMoonRoofConfig"));
    }

    /** Getters that answer a float in the car's jar but that no Axis moves: the body family's seat readings, which the probe samples to compare scales. */
    private static final List<String> PROBE_ONLY_FLOATS = Collections.unmodifiableList(Arrays.asList(
            "getDriverSeatHorizontalPosition", "getDriverSeatBackrestPosition", "getDriverSeatHeightPosition", "getDriverSeatHeadrestHorizontalPosition",
            "getDriverSeatHeadrestVerticalPosition", "getDriverSeatLegholderPosition", "getDriverSeatSitpointPosition"));

    /** Is this a Setting the car moves (seat, mirrors, sunshade). */
    public static boolean has(Setting s) { return TABLE.containsKey(s); }

    /** The Setting's Axes, in the order {@link Movement} numbers them. Empty when it is not a moving Setting. */
    public static List<Axis> axes(Setting s) { Entry w = TABLE.get(s); return w == null ? Collections.<Axis>emptyList() : w.axes; }

    /** Does the park rule (gear P, 0 km/h, door shut, the owner's movement switch) apply. False for the sunshade. */
    public static boolean parkRules(Setting s) { Entry w = TABLE.get(s); return w != null && w.parkRules; }

    /** The car's memory recall (the seat's "Position 1 / 2"): service, or null for a Setting that has none. */
    public static String recallService(Setting s) { Entry w = TABLE.get(s); return w == null ? null : w.recallSvc; }

    /** The car's memory recall setter, or null. */
    public static String recallSetter(Setting s) { Entry w = TABLE.get(s); return w == null ? null : w.recallSetter; }

    /** The {@link Gates} ids the Setting's fitment is decided from (see {@link Gates#movementFitted}). Empty when it is not a moving Setting. */
    public static List<String> gates(Setting s) { Entry w = TABLE.get(s); return w == null ? Collections.<String>emptyList() : w.gates; }

    /** Every getter that answers a float: those of the Axes, and the probe-only ones. Read as an int they would come out as nonsense. */
    public static Set<String> floatGetters() {
        Set<String> out = new LinkedHashSet<>();
        for (Entry w : TABLE.values()) for (Axis a : w.axes) if (a.floatGetter) out.add(a.getter);
        out.addAll(PROBE_ONLY_FLOATS);
        return Collections.unmodifiableSet(out);
    }

    public static boolean isFloat(String getter) { return floatGetters().contains(getter); }

    /** What the car probe samples for the moving Settings, as {service, getter}: every Axis getter, the probe-only floats (service "body") and each gate's getter. */
    public static List<String[]> probeReads() {
        Set<String> seen = new LinkedHashSet<>();
        List<String[]> out = new ArrayList<>();
        for (Setting s : TABLE.keySet()) {
            for (Axis a : TABLE.get(s).axes) add(out, seen, a.getterSvc, a.getter);
        }
        for (String g : PROBE_ONLY_FLOATS) add(out, seen, "body", g);
        add(out, seen, "setting", "getSeatHorizationDriver");   // the other reading of the seat's reach, kept to compare
        for (Setting s : TABLE.keySet()) for (String id : TABLE.get(s).gates) add(out, seen, id.substring(0, id.indexOf(':')), id.substring(id.indexOf(':') + 1));
        return out;
    }

    private static void add(List<String[]> out, Set<String> seen, String svc, String getter) { if (seen.add(svc + ":" + getter)) out.add(new String[]{svc, getter}); }
}
