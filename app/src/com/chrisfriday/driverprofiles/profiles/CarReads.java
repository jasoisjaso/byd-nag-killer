package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Every Car read (see GLOSSARY) the Sealion app depends on, in one list, taken from the modules that own the calls ({@link Gates}, {@link BydParts},
 * {@link AlertWire}, {@link SeatHeatWire}, {@link SeatFans}, {@link AmbientWire}, {@link MovementWire}), so the Car report and the Car probe cannot fall
 * behind what the backend asks. The only names written here are the car's own state (gear, speed, power, doors), the report's diagnostics and the probe's
 * exploratory ones.
 * No Android: the car comes in as {@link Car}, so the whole report is tested on the Mac (CarReadsTest). Nothing here writes: only getters are ever asked.
 *
 * THE INTERFACE: {@link #report} (ask the car everything and say what it answered), {@link #top} (the raw readings at the head of the report),
 * {@link #answersFile} (which vehicle file to compare with), {@link #probe} (what the Car probe samples), {@link #all} (every read, for the jar check).
 */
public final class CarReads {
    private CarReads() {}

    /** The car as the report asks it: {@link CarCalls}, and the getters that answer a float. */
    public interface Car extends CarCalls {
        /** A no-argument getter that answers a float, by name; NaN when the car lacks it, isn't attached or didn't answer. */
        float rawFloat(String svc, String method);
    }

    /** One getter on one of the car's services, with its int arguments. */
    public static final class Read {
        public final String svc, getter;
        private final int[] args;

        private Read(String svc, String getter, int... args) {
            this.svc = svc; this.getter = getter; this.args = args;
        }

        /** A read that is not a gate, from its parts (gate-style spelling is kept for gates, so GatesTest can hold every one to its table). */
        static Read value(String svc, String getter, int... args) { return new Read(svc, getter, args); }

        /** From the spelling gates and vehicle files use: "selfstudy:getCreepConfig", "body:hasMessage(156)". */
        public static Read of(String id) {
            int colon = id.indexOf(':'), paren = id.indexOf('(');
            String svc = id.substring(0, colon), getter = id.substring(colon + 1, paren < 0 ? id.length() : paren);
            if (paren < 0) return new Read(svc, getter);
            String[] parts = id.substring(paren + 1, id.length() - 1).split(",");
            int[] args = new int[parts.length];
            for (int i = 0; i < parts.length; i++) args[i] = Integer.parseInt(parts[i].trim());
            return new Read(svc, getter, args);
        }

        public int[] args() { return args.clone(); }

        public boolean isFloat() { return MovementWire.isFloat(getter) || svc.equals("sensor") && getter.equals("getCurrentSpeed"); }

        /** As the report and the probe name it: "body.hasMessage(156)". */
        public String name() {
            if (args.length == 0) return svc + "." + getter;
            String a = Arrays.toString(args);
            return svc + "." + getter + "(" + a.substring(1, a.length() - 1) + ")";
        }

        /** Safe to ask a car: a question by its name, on a service the car's adapter has ("dms" in a vehicle file is the driver monitor's own service). */
        boolean askable() { return !svc.equals("dms") && getter.matches("(get|has|is)[A-Z0-9].*"); }
    }

    /** One value the app reads: whose it is, and what the app makes of the car's answer. */
    private static final class Value {
        final String owner, field, notUnderstood;
        final Read read;
        /** The answer in the app's words, "" when there is nothing to add to the number, or null when the app does not understand it. */
        final Function<Number, String> meaning;

        /** False on a car whose BYD page reads this field from another getter: the number is still shown, and not counted against the app. */
        Predicate<Car> used = car -> true;

        Value(String owner, String field, Read read, Function<Number, String> meaning, String notUnderstood) {
            this.owner = owner; this.field = field; this.read = read; this.meaning = meaning; this.notUnderstood = notUnderstood;
        }
    }

    private static final String NOT_UNDERSTOOD = "NOT UNDERSTOOD", CAR_STATE = "car state", ALERTS = "alerts";

    /** BYD's own diagnostics on the assist service, which only the report's top section asks: the app does not read them and the probe does not sample them. */
    private static final String[] DIAGNOSTICS = {"getCpdDelayStatus", "getDmsSwitchStatus", "getADASOnlineState"};

    /** The assist getters of the report's top section: the Alerts' in their own order, then the diagnostics. */
    private static List<String> topGetters() {
        List<String> out = new ArrayList<>(AlertWire.getters());
        out.addAll(Arrays.asList(DIAGNOSTICS));
        return out;
    }

    /**
     * The readings at the head of the Car report, one line each, as bare numbers. {@code assist} asks one no-argument getter of the assist service and
     * answers {@link Gates#NO_ANSWER} for none. The app gives the reader that falls back to its built-in command numbers, so these are still read on a
     * car whose own list can't be, where {@link #report} asks nothing.
     */
    public static String top(ToIntFunction<String> assist) {
        StringBuilder out = new StringBuilder();
        for (String g : topGetters()) {
            int v = assist.applyAsInt(g);
            line(out, "  %-40s %s", g, v == Gates.NO_ANSWER ? "no answer" : String.valueOf(v));
        }
        return out.toString();
    }

    /** The car's own state, as AdasClient, VehicleDefs and the HUD's Automatic brightness read it. */
    private static final String[] STATE = {
            "cabin:getGear", "sensor:getCurrentSpeed", "body:getPowerLevel", "cabin:getDoorLockStatusAreaLeftFront", "body:getDoorStateLeftFront",
            "body:getDoorStateRightFront", "body:getMainSaveOrRecoverState", "body:getAutoType", "sensor:getLightIntensity",
            "setting:getRearViewEcuMirrorFlipState", "setting:getOutsideMirrorSysWorkSts"};   // the mirror log (StartupController)

    /**
     * What the probe samples to learn things the app does not use yet: candidates for signals we have none for, other families of a reading, and the gates of
     * settings the car has no screen for (PROBE.md says what each decides). Every read the app does use comes from its owner, never from here.
     */
    private static final String[] EXPLORATORY = {
            "body:getMoonRoofPercentControlFlag",
            "setting:getHudModeParams", "setting:getHudState", "setting:getSeatHeatingStateDriver", "setting:getSeatHeatingNotL1PState",
            "body:getPowerLevel", "body:getDoorStateLeftFront", "body:getDoorStateRightFront",
            "body:getDoorStateLeftRear", "body:getDoorStateRightRear", "body:getDoorStateHood", "body:getDoorStateLuggage",
            "body:getMainSaveOrRecoverState", "body:getMain2SaveOrRecoverState",
            // sixteenth pass: the passenger and 437 seat comfort readings, and My Car's sunshade open/closed reading
            "setting:getSeatHeatingStatePassenger", "setting:getSeatVentilatingState", "setting:getDriverSeatHeating437State",
            "setting:getDriverSeatVentilating437State",
            "body:getWindowblindInitState", "body:getSunroofWindowblindPosition",
            "setting:getSeatHeatingStateLeftRear", "setting:getSeatHeatingStateRightRear",
            "setting:getSeatHeatingStateRearLeft", "setting:getSeatHeatingStateRearRight",
            "setting:getSteeringWheelHeatingState", "hvac:getTempratureOut",
            "cabin:getGear", "cabin:getDoorLockStatusAreaLeftFront", "cabin:getDoorLockStatusRightFront",
            "cabin:getDoorLockStatusLeftRear", "cabin:getDoorLockStatusAreaRightRear",
            "cabin:getDoorStatusAreaLeftFront", "cabin:getDoorStatusAreaRightFront",
            "cabin:getSportModeState", "cabin:getTransportModeStateHint",
            "sensor:getCurrentSpeed",
            // issue 26 (automatic HUD brightness): is there an outside-light reading, and does it move with real light? The SDK names its values
            // LIGHT_INTENSITY_LEVEL1..5. The day/night mode and the HUD light-adjust gate are read beside it. Android's own light sensor is sampled as android.TYPE_LIGHT.
            "sensor:getLightIntensity", "cabin:getDayNightMode", "selfstudy:getHudLightSdjustSupport",
            "setting:getCampingBlanceState", "setting:getCampingBlanceAction", "setting:getCampingBlanceSupported",
            "setting:getWashElectricPedal", "setting:getLiftModeState",
            // twenty-first pass (issues 11 and 12): the gates and states of settings the car mostly has no control for
            "body:getRoadSurfaceMode", "selfstudy:getCreepConfig",
            "selfstudy:getIntelligentLockSupport", "selfstudy:getLockCarRiseWindowSupport",
            "selfstudy:getUsherLightSupport",
            "setting:getWelcomeState", "selfstudy:getRemindSpeedSupport", "assist:getOverspeedAlarm",
            // spec 8.1a: what the car says about the key that unlocked it, asked directly (its events are recorded too, ProbeLog.KEY_READINGS)
            "assist:getNfcKeyUnlockType", "assist:getNfcKeyUnlockResult", "assist:getBluetoothUnlockType", "assist:getNfcKeyStatus",
            "assist:getOperationType", "assist:getOperationCommand", "assist:getResultsOfEnforcement",
            // spec 8.1 #4: seat memory asked directly (its events are recorded too, MemoryEvents), and a profile number no BYD screen was found to use
            "setting:getMainSaveOrRecoverState", "setting:getMainSaveOrRecoveFailCode", "setting:getMain2SaveOrRecoverState",
            "setting:getMain2SaveOrRecoveFailCode", "setting:getMemorySetOperationFlag", "setting:getIviProfileSettingsR"};

    private static List<Value> values() {
        List<Value> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Setting s : Setting.values()) for (PartsCapability.Part p : BydParts.parts(s)) {
            if (SealionPartsPort.GLOBAL.equals(p.target)) continue;   // an Android setting, not a call to the car: the Car report prints it by itself
            if (!seen.add(s.key + " " + p.field + " " + p.getter)) continue;   // the Climate's Auto is two Parts on one read
            final Wire.Codec codec = p.codec;
            Value own = new Value(s.key, p.field, new Read(p.target, p.getter), n -> words(codec.decode(n.intValue())), NOT_UNDERSTOOD);
            out.add(own);
            if (BydParts.signals(s, p.field).isEmpty()) continue;
            own.used = car -> BydParts.signal(s, p, car) == null;
            for (BydParts.Signal x : BydParts.signals(s, p.field)) {
                Value other = new Value(s.key, p.field, new Read(p.target, x.getter), n -> words(codec.decode(x.toOwn.applyAsInt(n.intValue()))), NOT_UNDERSTOOD);
                other.used = car -> BydParts.signal(s, p, car) == x;
                out.add(other);
                out.add(plain(s.key, p.field, Read.of(x.question())));
            }
        }
        for (String g : AlertWire.getters()) out.add(plain(ALERTS, "", new Read("assist", g)));
        Function<Number, String> level = n -> SeatFans.fromRead(n.intValue()) < 0 ? null : SeatFans.name(SeatFans.fromRead(n.intValue()));
        String seats = Setting.SEAT_CLIMATE.key;
        for (Read r : SeatHeatWire.reads()) out.add(new Value(seats, "heating", r, level, NOT_UNDERSTOOD + " (no heating there to the app)"));
        for (boolean driver : new boolean[]{true, false})
            out.add(new Value(seats, driver ? "driverVent" : "passengerVent", new Read("setting", SeatFans.ventGetter(driver)), level, NOT_UNDERSTOOD));
        for (Read r : AmbientWire.valueReads()) out.add(plain(Setting.AMBIENT.key, "", r));
        for (Setting s : Setting.values()) for (MovementWire.Axis a : MovementWire.axes(s))
            out.add(new Value(s.key, a.field, new Read(a.getterSvc, a.getter), n -> Movement.onScale(n.floatValue()) ? "" : null, NOT_UNDERSTOOD + " (outside 0 to 100, the app will not move it)"));
        out.add(plain(Setting.SEAT_POSITION.key, "", Read.of("setting:getSeatHorizationDriver")));   // the other reading of the seat's reach, kept to compare
        for (String id : STATE) out.add(plain(CAR_STATE, "", Read.of(id)));
        return out;
    }

    /**
     * The car's own numbers behind one Setting's values (and, for an Alert, behind all of them), by the getter's name, as it answers them now: what the
     * check panel saves beside a failure, so that wrong numbers can be put right without another visit.
     */
    public static Map<String, String> numbers(Car car, Setting s) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Value v : values()) if (v.owner.equals(s.key) || Alerts.is(s) && v.owner.equals(ALERTS)) out.put(v.read.name(), ask(car, v.read).text());
        return out;
    }

    private static Value plain(String owner, String field, Read r) { return new Value(owner, field, r, n -> "", NOT_UNDERSTOOD); }

    private static String words(Object decoded) {
        if (decoded == null) return null;
        if (decoded instanceof Boolean) return (Boolean) decoded ? "on" : "off";
        return String.valueOf(decoded);
    }

    /** Every read the app depends on, gates and values, and the report's diagnostics, each once. */
    public static List<Read> all() {
        Map<String, Read> out = new LinkedHashMap<>();
        for (String id : Gates.all().keySet()) { Read r = Read.of(id); out.put(r.name(), r); }
        for (Value v : values()) if (!out.containsKey(v.read.name())) out.put(v.read.name(), v.read);
        for (String g : topGetters()) { Read r = new Read("assist", g); out.putIfAbsent(r.name(), r); }
        return new ArrayList<>(out.values());
    }

    /**
     * What the Car probe samples through the session, as {service, getter}, each once: the moving Settings' reads, the exploratory ones, then every Part's
     * value, so the timeline shows which number a change on the car's own screen makes. Gates are the Car report's job.
     */
    public static List<String[]> probe() {
        Map<String, String[]> out = new LinkedHashMap<>();
        for (String[] r : MovementWire.probeReads()) out.putIfAbsent(r[0] + "." + r[1], r);
        for (String id : EXPLORATORY) { Read r = Read.of(id); out.putIfAbsent(r.name(), new String[]{r.svc, r.getter}); }
        for (Setting s : Setting.values()) for (PartsCapability.Part p : BydParts.parts(s)) {
            if (SealionPartsPort.GLOBAL.equals(p.target)) continue;
            out.putIfAbsent(p.target + "." + p.getter, new String[]{p.target, p.getter});
            for (BydParts.Signal x : BydParts.signals(s, p.field)) out.putIfAbsent(p.target + "." + x.getter, new String[]{p.target, x.getter});
        }
        return Collections.unmodifiableList(new ArrayList<>(out.values()));
    }

    // ---- the report ------------------------------------------------------------------------------

    /** The vehicle file used when the car's own gives no answers. */
    public static final String FALLBACK_FILE = "sealion7-premium-au";

    /** The vehicle file whose answers the car's are compared with: the one for its model code, or {@link #FALLBACK_FILE} when that one lists none. Null when neither is there. */
    public static VehicleDef answersFile(List<VehicleDef> all, int modelCode) {
        VehicleDef own = modelCode > 0 ? VehicleDef.pick(all, modelCode) : null;
        if (own != null && !own.gates.isEmpty()) return own;
        for (VehicleDef d : all) if (d.id.equals(FALLBACK_FILE)) return d;
        return null;
    }

    /** The finished report: the few lines worth reading on the car's screen, and everything. */
    public static final class Report {
        public final String summary, detail;
        Report(String summary, String detail) { this.summary = summary; this.detail = detail; }
    }

    /** A car's answer to one read: a number, or why there is none. */
    private static final class Answer {
        final Number value;
        final String missing;
        Answer(Number value, String missing) { this.value = value; this.missing = missing; }
        String text() { return value == null ? missing : String.valueOf(value); }
    }

    private static Answer ask(Car car, Read r) {
        if (!car.has(r.svc, r.getter)) return new Answer(null, "no such call");
        if (r.isFloat()) {
            float f = car.rawFloat(r.svc, r.getter);
            return Float.isNaN(f) ? new Answer(null, "no answer") : new Answer(f, null);
        }
        int v = car.raw(r.svc, r.getter, r.args);
        return v == Gates.NO_ANSWER ? new Answer(null, "no answer") : new Answer(v, null);
    }

    /**
     * Ask the car every read and say what it answered: each Setting's Fitment gates, every value the app reads with what the app makes of it, and every
     * answer of {@code file} (null to compare nothing) that this car gives differently. Read-only.
     */
    public static Report report(Car car, VehicleDef file, int modelCode) {
        StringBuilder sum = new StringBuilder("CAR READS (what the app asks, and what this car answered)\n"), full = new StringBuilder();
        gates(car, file, sum, full);
        valueLines(car, sum, full);
        compare(car, file, modelCode, sum, full);
        return new Report(sum.toString(), full.toString());
    }

    private static void line(StringBuilder to, String format, Object... args) { to.append(String.format(Locale.US, format, args).replaceAll("\\s+$", "")).append('\n'); }

    /** One entry of the short list, on two narrow lines: the car's screen shows about 80 characters across. */
    private static void entry(StringBuilder to, String what, String verdict, String reading) {
        line(to, "    %s  %s", what, verdict);
        line(to, "      %s", reading);
    }

    private static void gates(Car car, VehicleDef file, StringBuilder sum, StringBuilder full) {
        Gates.Reader reader = car::raw;
        StringBuilder problems = new StringBuilder();
        Set<String> asked = new LinkedHashSet<>();
        int bad = 0;
        full.append("\nFITMENT GATES, by Setting (what the app asks to decide whether it is there)\n");
        for (Setting s : Setting.values()) {
            List<Gates.Gate> gates = Gates.readsAll(s);
            if (gates.isEmpty()) continue;
            // some Settings are decided from several answers together, so one gate that does not pass is not a problem on its own
            boolean composite = MovementWire.has(s) || s == Setting.AMBIENT || s == Setting.SEAT_CLIMATE;
            full.append("  ").append(s.key).append('\n');
            for (Gates.Gate g : gates) {
                Read r = Read.of(g.id);
                Answer a = ask(car, r);
                asked.add(g.id);
                boolean locks = g.id.equals(BydParts.writableGate(s));
                String verdict = "";
                boolean problem = false;
                if (a.value != null && g.hasTest()) {
                    problem = !g.passes(a.value.intValue());
                    verdict = locks ? problem ? "LOCKED, the car greys it out" : "can be changed" : problem ? "DOES NOT PASS" + hides(s, g.id) : "passes";
                } else if (a.value == null) problem = true;
                String expected = file == null ? null : String.valueOf(file.gates.get(g.id));
                String differs = file != null && file.gates.containsKey(g.id) && !expected.equals(a.text()) ? "  (file says " + expected + ")" : "";
                line(full, "    %-58s %-14s %-9s %s%s", r.name(), a.text(), g.status, verdict, differs);
                if (problem && !composite) { bad++; entry(problems, s.key, verdict, r.name() + " = " + a.text()); }
            }
            if (!composite) continue;
            for (String[] c : composite(s, reader)) {
                line(full, "    -> %s", c[0]);
                if (c[1] != null) { bad++; line(problems, "    %s  %s", s.key, c[0]); }
            }
        }
        line(sum, "  Gates: %d asked, %d to look at", asked.size(), bad);
        sum.append(problems);
    }

    /** What the app decides from a composite's answers: {text, null when all is well}. */
    private static List<String[]> composite(Setting s, Gates.Reader r) {
        List<String[]> out = new ArrayList<>();
        if (s == Setting.SEAT_CLIMATE) {
            for (boolean driver : new boolean[]{true, false}) {
                boolean found = SeatHeatWire.state(r, driver) > 0;
                String who = driver ? "driver's" : "passenger's";
                out.add(new String[]{found ? "the app finds heating on the " + who + " seat" : "the app finds NO heating on the " + who + " seat", found ? null : "no"});
            }
        } else {
            boolean found = s == Setting.AMBIENT ? new AmbientFitment().supported(r) : Gates.movementFitted(s, r);
            out.add(new String[]{found ? "the app finds it on this car" : "the app does NOT find it on this car", found ? null : "no"});
        }
        return out;
    }

    /** What the driver loses when this gate does not pass. */
    private static String hides(Setting s, String gate) {
        if (gate.equals(BydParts.settingGate(s))) return ", hides the setting";
        Set<String> fields = new LinkedHashSet<>();
        for (PartsCapability.Part p : BydParts.parts(s)) if (gate.equals(BydParts.partGate(s, p.field))) fields.add(p.field);
        return fields.isEmpty() ? "" : ", hides " + String.join(" and ", fields);
    }

    private static void valueLines(Car car, StringBuilder sum, StringBuilder full) {
        StringBuilder problems = new StringBuilder();
        int asked = 0, bad = 0;
        String owner = "";
        full.append("\nVALUES the app reads, with what it makes of them\n");
        for (Value v : values()) {
            if (!v.owner.equals(owner)) full.append("  ").append(owner = v.owner).append('\n');
            Answer a = ask(car, v.read);
            asked++;
            String meaning = a.value == null ? "" : v.meaning.apply(a.value);
            boolean used = v.used.test(car);
            if (!used) meaning = "(not the signal this car's Settings reads)";
            boolean problem = used && (a.value == null || meaning == null);
            if (meaning == null) meaning = v.notUnderstood;
            else if (used && !meaning.isEmpty()) meaning = "-> " + meaning;
            line(full, "    %-20s %-58s %-14s %s", v.field, v.read.name(), a.text(), meaning);
            if (problem) { bad++; entry(problems, (v.owner + " " + v.field).trim(), meaning, v.read.name() + " = " + a.text()); }
        }
        Alerts.Readings readings = new Alerts.Readings();
        AlertWire.read(getter -> car.raw("assist", getter), readings);
        full.append("  As the app reads the Alerts (driver monitoring has its own service)\n");
        for (Setting s : Alerts.ALL) {
            if (s == Setting.ADAS_DMS) continue;
            int state = Alerts.state(s, readings);
            line(full, "    %-20s %s", s.key, state == Alerts.ON ? "on" : state == Alerts.OFF ? "off" : "unknown");
        }
        line(sum, "  Values: %d read, %d not answered or not understood", asked, bad);
        sum.append(problems);
    }

    private static void compare(Car car, VehicleDef file, int modelCode, StringBuilder sum, StringBuilder full) {
        String code = modelCode > 0 ? "model code " + modelCode : "model code not read";
        if (file == null) {
            line(sum, "  Vehicle file: none with answers (%s), nothing compared", code);
            return;
        }
        StringBuilder differences = new StringBuilder();
        int asked = 0, differ = 0, left = 0;
        full.append("\nEVERY ANSWER in vehicle file ").append(file.id).append('\n');
        for (Map.Entry<String, Integer> e : file.gates.entrySet()) {
            Read r = Read.of(e.getKey());
            if (!r.askable()) { left++; line(full, "    %-58s not asked (file says %d)", r.name(), e.getValue()); continue; }
            Answer a = ask(car, r);
            asked++;
            boolean same = a.value != null && a.value.intValue() == e.getValue();
            line(full, "    %-58s %-14s %s", r.name(), a.text(), same ? "" : "(file says " + e.getValue() + ")");
            if (!same) { differ++; entry(differences, r.name(), "", "car: " + a.text() + ", file: " + e.getValue()); }
        }
        line(sum, "  Vehicle file %s (%s): %d answers asked, %d differ, %d not asked (another service)", file.id, code, asked, differ, left);
        sum.append(differences);
    }
}
