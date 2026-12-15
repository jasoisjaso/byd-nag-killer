package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MovementWireTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    /** A reader that answers each getter from a list of {getter, answer}; anything else is no answer. */
    static Gates.Reader reader(Object... kv) {
        return (svc, getter, args) -> {
            for (int i = 0; i < kv.length; i += 2) if (kv[i].equals(getter)) return (Integer) kv[i + 1];
            return Gates.NO_ANSWER;
        };
    }

    public static void main(String[] args) throws Exception {
        // which Settings move: exactly the ones the rules call movement, plus the sunshade
        Set<Setting> moving = new HashSet<>();
        for (Setting s : Setting.values()) if (MovementWire.has(s)) moving.add(s);
        Set<Setting> want = new HashSet<>(Arrays.asList(Setting.SEAT_POSITION, Setting.MIRROR_POSITION, Setting.SUNSHADE));
        check(moving.equals(want), "the moving Settings are the seat, the mirrors and the sunshade: " + moving);
        boolean flagged = true;
        for (Setting s : Setting.values()) flagged &= (s.movement || s == Setting.SUNSHADE) == MovementWire.has(s);
        check(flagged, "Setting.movement (plus the sunshade) says the same as the table");
        check(MovementWire.axes(Setting.CLIMATE).isEmpty() && MovementWire.gates(Setting.CLIMATE).isEmpty() && !MovementWire.parkRules(Setting.CLIMATE)
                && MovementWire.recallSetter(Setting.CLIMATE) == null, "a Setting that does not move has no Axes, gates, park rules or recall");

        // the Axes
        boolean named = true, unique = true, ruled = true;
        for (Setting s : moving) {
            Set<String> fields = new HashSet<>();
            for (MovementWire.Axis x : MovementWire.axes(s)) {
                named &= x.getter.startsWith("get") && !x.setter.isEmpty() && (x.svc.equals("setting") || x.svc.equals("body"));
                unique &= fields.add(x.field);
                ruled &= x.rule() != null;
            }
            check(!MovementWire.axes(s).isEmpty(), s.key + ": has Axes");
            // every field the Setting offers is an Axis, in the same names
            Set<String> offered = new HashSet<>();
            for (Setting.Field f : s.fields) offered.add(f.key);
            check(offered.containsAll(fields), s.key + ": every Axis is a field of the Setting (" + fields + " in " + offered + ")");
        }
        check(named, "every Axis names a getter, a setter and its service");
        check(unique, "an Axis name is used once per Setting");
        check(ruled, "every Axis gives Movement its rule");
        check(MovementWire.axes(Setting.SEAT_POSITION).size() == 3 && MovementWire.axes(Setting.MIRROR_POSITION).size() == 4 && MovementWire.axes(Setting.SUNSHADE).size() == 1,
                "three seat Axes, four mirror Axes, one sunshade Axis");
        boolean jogs = true;
        for (MovementWire.Axis x : MovementWire.axes(Setting.SEAT_POSITION)) jogs &= x.jog != null;
        int code = 1;   // as pressed on the car: lower then raise, left x, left y, right x, right y
        for (MovementWire.Axis x : MovementWire.axes(Setting.MIRROR_POSITION)) { jogs &= "turnRearviewMirror".equals(x.jog) && x.lower == code && x.raise == code + 1; code += 2; }
        check(jogs, "seat and mirror Axes are held by a jog; the mirrors' numbers are the ones pressed on the car");
        check(MovementWire.axes(Setting.SUNSHADE).get(0).stopValue == 254, "the sunshade stops on 254 (not 255)");

        // park rules and recall
        check(MovementWire.parkRules(Setting.SEAT_POSITION) && MovementWire.parkRules(Setting.MIRROR_POSITION) && !MovementWire.parkRules(Setting.SUNSHADE),
                "the park rules apply to the seat and the mirrors, not the sunshade");
        check("setting".equals(MovementWire.recallService(Setting.SEAT_POSITION)) && "resetSeatParamsDriver".equals(MovementWire.recallSetter(Setting.SEAT_POSITION))
                && MovementWire.recallSetter(Setting.MIRROR_POSITION) == null && MovementWire.recallSetter(Setting.SUNSHADE) == null, "only the seat has the car's memory recall");

        // float getters: one set, derived
        boolean floats = true;
        for (Setting s : moving) for (MovementWire.Axis x : MovementWire.axes(s)) floats &= MovementWire.isFloat(x.getter) == x.floatGetter;
        check(floats, "an Axis getter is in the float set exactly when it is flagged float");
        check(MovementWire.isFloat("getRearviewMirrorXLeft") && MovementWire.isFloat("getSeatbackrestPostionDriver") && MovementWire.isFloat("getDriverSeatSitpointPosition"),
                "mirror, seat and the probe-only body readings answer floats");
        check(!MovementWire.isFloat("getSeatHorizationDriver") && !MovementWire.isFloat("getWindowOpenPercentPanel") && !MovementWire.isFloat("getLightIntensity"),
                "the int getters are not in the float set");
        check(MovementWire.floatGetters().size() == 2 + 4 + 7, "13 float getters: 2 seat, 4 mirror, 7 probe-only: " + MovementWire.floatGetters().size());

        // the gate ids: registered, fitment, and the ones Gates.reads promises
        boolean registered = true, fitment = true, same = true;
        for (Setting s : moving) {
            List<String> ids = MovementWire.gates(s);
            for (String id : ids) { registered &= Gates.all().containsKey(id); fitment &= registered && Gates.gate(id).kind == Gates.Kind.FITMENT; }
            if (registered) same &= new HashSet<>(Gates.reads(s)).equals(new HashSet<>(ids));
        }
        check(registered && fitment, "every gate id of a moving Setting is a registered fitment gate");
        check(same, "Gates.reads says what MovementWire.gates says");

        // fitment, run over a scripted car
        String left = "getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", g = "getMainDriverSeatAdjustmentConfigurationByGCtrl";
        check(Gates.movementFitted(Setting.SEAT_POSITION, reader(left, 2)), "seat: the left-body controller reporting 2 is enough");
        check(Gates.movementFitted(Setting.SEAT_POSITION, reader(left, 0, g, 3)), "seat: the other controller reporting 3 is enough");
        check(!Gates.movementFitted(Setting.SEAT_POSITION, reader(left, 0, g, 4)), "seat: 0 and 4 are neither electric adjustment");
        check(!Gates.movementFitted(Setting.SEAT_POSITION, reader()), "seat: no answer is not fitted");
        check(Gates.movementFitted(Setting.MIRROR_POSITION, reader("getRearviewMirrorSupport", 1)) && !Gates.movementFitted(Setting.MIRROR_POSITION, reader("getRearviewMirrorSupport", 0)),
                "mirrors: fitted on 1, not on 0");
        check(Gates.movementFitted(Setting.SUNSHADE, reader("getMoonRoofConfigTwo", 2, "getMoonRoofConfig", 0)), "sunshade: roof type 2 from the second config");
        check(Gates.movementFitted(Setting.SUNSHADE, reader("getMoonRoofConfigTwo", 0, "getMoonRoofConfig", 1)), "sunshade: roof type 1 from the first config when the second is not a roof type");
        check(!Gates.movementFitted(Setting.SUNSHADE, reader("getMoonRoofConfigTwo", 3, "getMoonRoofConfig", 1)), "sunshade: the second config wins when it is a roof type, and 3 has no front sunshade");
        check(!Gates.movementFitted(Setting.SUNSHADE, reader("getMoonRoofConfigTwo", 0, "getMoonRoofConfig", 0)), "sunshade: no roof, no sunshade");
        check(!Gates.movementFitted(Setting.CLIMATE, reader(left, 2)), "a Setting that does not move is never fitted by this");

        // the probe samples every Axis getter, the probe-only floats and each gate's getter, each once
        List<String[]> probe = MovementWire.probeReads();
        Set<String> keys = new HashSet<>();
        boolean once = true;
        for (String[] r : probe) once &= keys.add(r[0] + ":" + r[1]);
        check(once, "the probe's movement list has no getter twice");
        boolean all = true;
        for (Setting s : moving) {
            for (MovementWire.Axis x : MovementWire.axes(s)) all &= keys.contains(x.getterSvc + ":" + x.getter);
            for (String id : MovementWire.gates(s)) all &= keys.contains(id);
        }
        for (String f : MovementWire.floatGetters()) all &= keys.contains("body:" + f) || keys.contains("setting:" + f);
        check(all, "the probe samples every Axis getter, every gate and every float getter");

        // the vehicle file says the same as the table
        String json = new String(Files.readAllBytes(new File("vehicles/sealion7-premium-au.json").toPath()), StandardCharsets.UTF_8);
        VehicleDef v = VehicleDef.parse(json);
        List<String> seat = new ArrayList<>();
        for (MovementWire.Axis x : MovementWire.axes(Setting.SEAT_POSITION)) seat.add(x.field);
        check(v.seatAxes.equals(seat), "the Sealion vehicle file lists the seat Axes the table has: " + v.seatAxes);
        check(v.mirrors && v.sunshade, "the Sealion vehicle file has the mirrors and the sunshade");
        check(json.contains("\"sunshadeStop\": 254"), "the vehicle file's sunshade stop is the table's 254");

        if (fails > 0) { System.out.println("MovementWireTest: " + fails + " FAILED"); System.exit(1); }
        System.out.println("MovementWireTest: ok");
    }
}
