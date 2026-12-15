package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Every Car read: the list misses nothing the backend asks, only questions are ever asked, and the report says what a car answered. Run from app/ by test/run.sh. */
public class CarReadsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** A car that answers 1 (50 for a float) to everything unless told otherwise, and records what it was asked. */
    static final class Car implements CarReads.Car {
        final Map<String, Integer> answers = new HashMap<>();
        final Map<String, Float> floats = new HashMap<>();
        final Set<String> missing = new HashSet<>(), asked = new LinkedHashSet<>();
        Car answer(String id, int v) { answers.put(CarReads.Read.of(id).name(), v); return this; }
        static String name(String svc, String m, int... args) {
            String a = Arrays.toString(args);
            return CarReads.Read.of(svc + ":" + m + (args.length == 0 ? "" : "(" + a.substring(1, a.length() - 1) + ")")).name();
        }
        @Override public int raw(String svc, String m, int... args) {
            String n = name(svc, m, args);
            asked.add(n);
            Integer v = answers.get(n);
            return missing.contains(n) ? Gates.NO_ANSWER : v == null ? 1 : v;
        }
        @Override public float rawFloat(String svc, String m) {
            String n = name(svc, m);
            asked.add(n);
            Float v = floats.get(n);
            return v == null ? 50f : v;
        }
        @Override public boolean has(String svc, String m) { return !missing.contains("call " + svc + "." + m); }
    }

    static String text(String path) throws Exception { return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8); }

    /** The line of the summary or detail that holds all of these, or null. */
    static String lineWith(String in, String... parts) {
        for (String l : in.split("\n")) {
            boolean all = true;
            for (String p : parts) all &= l.contains(p);
            if (all) return l;
        }
        return null;
    }

    /** The two-line entry of the short list that holds all of these, as one text, or null. */
    static String entry(String summary, String... parts) {
        String[] l = summary.split("\n");
        for (int i = 0; i + 1 < l.length; i++) {
            if (!l[i].startsWith("    ") || l[i].startsWith("      ")) continue;
            String both = l[i] + " " + l[i + 1];
            boolean all = true;
            for (String p : parts) all &= both.contains(p);
            if (all) return both;
        }
        return null;
    }

    static VehicleDef def(String id, String autoType, String gates) {
        return VehicleDef.parse("{\"id\":\"" + id + "\",\"name\":\"n\",\"status\":\"s\",\"identity\":{\"autoType\":[" + autoType + "]},\"gates\":{" + gates + "}}");
    }

    public static void main(String[] args) throws Exception {
        Set<String> names = new HashSet<>(), getters = new HashSet<>();
        boolean questions = true;
        for (CarReads.Read r : CarReads.all()) { names.add(r.name()); getters.add(r.getter); questions &= r.getter.matches("(get|has|is)[A-Z0-9].*"); }
        for (String[] r : CarReads.probe()) questions &= r[1].matches("(get|has|is)[A-Z0-9].*");
        check(questions, "every read the report and the probe make is a question by its name (get, has, is): nothing is written");

        // ---- nothing the backend asks is missing ----
        final Set<String> backend = new LinkedHashSet<>();
        for (int tier : new int[]{3, 6}) for (int area : new int[]{1, 2, 3}) {
            final int t = tier, a = area;
            Gates.Reader r = (svc, g, x) -> {
                backend.add(Car.name(svc, g, x));
                return g.equals("getAmbientLightColorSupport") ? t : g.equals("getIALArea") ? a : g.equals("getAmbientAreaSupport") || g.equals("getAmbientLightSupport") ? 2 : 1;
            };
            new AmbientFitment().read(r);
        }
        Gates.Reader noHeat = (svc, g, x) -> { backend.add(Car.name(svc, g, x)); return Gates.NO_ANSWER; };
        SeatHeatWire.state(noHeat, true);
        SeatHeatWire.state(noHeat, false);
        for (Setting s : Setting.values()) if (MovementWire.has(s)) {
            Gates.movementFitted(s, (svc, g, x) -> { backend.add(Car.name(svc, g, x)); return 0; });
            for (MovementWire.Axis a : MovementWire.axes(s)) backend.add(Car.name(a.getterSvc, a.getter));
        }
        for (Setting s : BydParts.settings()) {
            Car car = new Car() ;
            SealionPartsPort port = new SealionPartsPort(s, () -> car, () -> true, new SealionPartsPortTest.Clock(), line -> { });
            port.settingFitted();
            for (PartsCapability.Part p : BydParts.parts(s)) { if (SealionPartsPort.GLOBAL.equals(p.target)) continue; port.fitted(p); port.writable(p); port.read(p); }
            backend.addAll(car.asked);
        }
        for (String g : AlertWire.getters()) backend.add("assist." + g);
        backend.add("setting." + SeatFans.ventGetter(true));
        backend.add("setting." + SeatFans.ventGetter(false));
        List<String> notListed = new ArrayList<>(backend);
        notListed.removeAll(names);
        check(notListed.isEmpty(), "every read the Ambient, seat, movement, Parts and Alert modules make is in the list (" + backend.size() + " reads)" + (notListed.isEmpty() ? "" : " (not: " + notListed + ")"));

        Car everything = new Car();
        CarReads.Report all = CarReads.report(everything, null, 208);
        String top = CarReads.top(getter -> everything.raw("assist", getter));
        List<String> unasked = new ArrayList<>(names);
        unasked.removeAll(everything.asked);
        check(unasked.isEmpty(), "the report asks the car every read in the list" + (unasked.isEmpty() ? "" : " (not: " + unasked + ")"));
        List<String> unprinted = new ArrayList<>();
        for (String n : names) if (!all.detail.contains(n + " ") && !top.contains(" " + n.substring(n.indexOf('.') + 1) + " ")) unprinted.add(n);
        check(unprinted.isEmpty(), "...and the saved file names each of them" + (unprinted.isEmpty() ? "" : " (not: " + unprinted + ")"));

        // ---- the report's top section: raw numbers, asked through the car's own reader ----
        final List<String> askedTop = new ArrayList<>();
        String shown = CarReads.top(getter -> { askedTop.add(getter); return getter.equals("getCpdDelayStatus") ? Gates.NO_ANSWER : askedTop.size(); });
        List<String> wanted = new ArrayList<>(AlertWire.getters());
        wanted.addAll(Arrays.asList("getCpdDelayStatus", "getDmsSwitchStatus", "getADASOnlineState"));
        check(askedTop.equals(wanted), "top: the Alerts' readings in their order, then the three diagnostics: " + askedTop);
        check(shown.split("\n").length == wanted.size() && shown.endsWith("\n") && lineWith(shown, "getLaneAssistType", " 1") != null && lineWith(shown, "getCpdDelayStatus", "no answer") != null,
                "top: one line each, the number the car gave or that it gave none");
        for (String g : wanted) check(names.contains("assist." + g), "top: " + g + " is a Car read, so the library check covers it");
        List<String> sampled = new ArrayList<>();
        for (String[] r : CarReads.probe()) if (wanted.subList(AlertWire.getters().size(), wanted.size()).contains(r[1])) sampled.add(r[1]);
        check(sampled.isEmpty(), "top: the probe does not sample the diagnostics" + (sampled.isEmpty() ? "" : " (" + sampled + ")"));

        // a getter written by hand into the Sealion's code has to be in the list (the Evo asks its own)
        Set<String> elsewhere = new HashSet<>(Arrays.asList(
                "getCarAdapterService",   // how the app reaches the car's services, not a reading
                "getCarTipsSoundType",    // BYD's car-tips service, a debug probe of its own
                "getAccountMessage"));    // bytes, which the probe records as a shape only
        Pattern literal = Pattern.compile("\"((?:get|has|is)[A-Z][A-Za-z0-9]*)\"");
        List<String> stray = new ArrayList<>();
        List<File> sources = new ArrayList<>();
        for (String dir : new String[]{"src/com/chrisfriday/driverprofiles", "src/com/chrisfriday/driverprofiles/profiles"})
            for (File f : new File(dir).listFiles((d, n) -> n.endsWith(".java"))) sources.add(f);
        for (File f : sources) {
            if (f.getName().startsWith("Evo")) continue;
            // getters of the event packets, not calls on the car (DexConstsTest holds them to the jar)
            if (f.getName().equals("KeyEvents.java") || f.getName().equals("MemoryEvents.java")) continue;
            if (f.getName().equals("DcmClient.java") || f.getName().equals("CarPlayProbe.java")) continue;   // the phone connection and CarPlay services, not the car adapter: the probe asks them itself
            Matcher m = literal.matcher(text(f.getPath()));
            while (m.find()) {
                String g = m.group(1);
                boolean probeOnly = f.getName().equals("MovementWire.java") && MovementWire.isFloat(g);   // the body family's seat readings, which the probe compares scales with
                if (!getters.contains(g) && !elsewhere.contains(g) && !probeOnly) stray.add(f.getName() + ": " + g);
            }
        }
        check(stray.isEmpty(), "every getter name written in the Sealion's sources is one the report reads" + (stray.isEmpty() ? "" : " (not: " + stray + ")"));

        // ---- the probe ----
        Set<String> probe = new HashSet<>();
        for (String[] r : CarReads.probe()) probe.add(r[0] + "." + r[1]);
        check(probe.size() == CarReads.probe().size(), "the probe samples each reading once (" + probe.size() + ")");
        List<String> unsampled = new ArrayList<>();
        for (Setting s : BydParts.settings()) for (PartsCapability.Part p : BydParts.parts(s)) if (!SealionPartsPort.GLOBAL.equals(p.target) && !probe.contains(p.target + "." + p.getter)) unsampled.add(p.target + "." + p.getter);
        for (String[] r : MovementWire.probeReads()) if (!probe.contains(r[0] + "." + r[1])) unsampled.add(r[0] + "." + r[1]);
        check(unsampled.isEmpty(), "the probe samples every Part's value and the moving Settings' reads" + (unsampled.isEmpty() ? "" : " (not: " + unsampled + ")"));

        // ---- gates in the report ----
        Car car = new Car().answer("selfstudy:getSupportBlindSpotAssist", 0).answer("setting:getSteerAssisSupported", 1).answer("setting:getHudModeParams", 2)
                .answer("selfstudy:getSteerAssisSupport", 1);
        car.missing.add("call selfstudy.getSupportDoorOpenWarning");
        car.missing.add("selfstudy.getHeadlampSupport");
        CarReads.Report r = CarReads.report(car, null, 208);
        check(entry(r.summary, "adas.bsd", "selfstudy.getSupportBlindSpotAssist = 0", "DOES NOT PASS, hides the setting") != null, "a gate that does not pass is on the short list, with the answer and what it hides");
        check(entry(r.summary, "adas.dow", "getSupportDoorOpenWarning", "no such call") != null, "a call this car lacks is said so");
        check(entry(r.summary, "body.headlightheight", "getHeadlampSupport", "no answer") != null, "a gate the car does not answer is on the short list");
        check(entry(r.summary, "drive.steering", "getSteerAssisSupported", "LOCKED") != null, "a writable gate says locked, not hidden");
        check(entry(r.summary, "cabin.hud", "getHudModeParams", "hides rotation and displayMode and safeDriving and navigation") != null, "a Part's gate names the fields it hides");
        check(lineWith(r.summary, "getSteerAssisSupport ") == null && lineWith(r.detail, "selfstudy.getSteerAssisSupport ", "SEEN", "passes") != null,
                "a gate that passes is in the file with its status, and not on the short list");

        // composites: either seat controller is enough; both failing is the finding
        CarReads.Report one = CarReads.report(new Car().answer("selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", 0), null, 208);
        check(lineWith(one.summary, "body.seat ", "getMainDriverSeat") == null && lineWith(one.summary, "body.seat ", "NOT find") == null, "one seat controller passing is enough: nothing to look at");
        CarReads.Report none = CarReads.report(new Car().answer("selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", 0).answer("selfstudy:getMainDriverSeatAdjustmentConfigurationByGCtrl", 0), null, 208);
        check(lineWith(none.summary, "body.seat ", "the app does NOT find it") != null, "both controllers failing: the app does not find the seat");
        check(lineWith(CarReads.report(new Car().answer("body:getMoonRoofConfigTwo", 2), null, 208).summary, "body.sunshade ", "NOT find") == null, "a roof type with a front sunshade is found");
        check(lineWith(CarReads.report(new Car().answer("body:getMoonRoofConfigTwo", 3), null, 208).summary, "body.sunshade ", "NOT find") != null, "a roof type without one is not");
        CarReads.Report fallback = CarReads.report(new Car().answer("setting:getSeatHeatingNotL1PState", 0).answer("setting:getSeatHeatingStatePassenger", 1), null, 208);
        check(lineWith(fallback.summary, "NO heating on the passenger") == null, "the passenger's second heating reading counts");

        // ---- values ----
        Car v = new Car().answer("setting:getRemoteControlUpwindowState", 1).answer("setting:getRemoteControlDownwindowState", 9).answer("setting:getSeatVentilatingState", 3);
        v.floats.put("body.getRearviewMirrorXLeft", 500f);
        v.floats.put("sensor.getCurrentSpeed", Float.NaN);
        CarReads.Report values = CarReads.report(v, null, 208);
        check(lineWith(values.detail, "keyClose", "getRemoteControlUpwindowState", "-> on") != null && lineWith(values.summary, "getRemoteControlUpwindowState") == null, "a value the app understands is shown in the app's words, in the file only");
        check(entry(values.summary, "body.windowshortcuts keyOpen", "= 9", "NOT UNDERSTOOD") != null, "a number no codec knows is on the short list");
        check(lineWith(values.detail, "driverVent", "-> high") != null, "seat ventilation 3 reads as high");
        check(entry(values.summary, "body.mirrors xLeft", "500.0", "outside 0 to 100") != null, "a position off the scale is on the short list");
        check(entry(values.summary, "sensor.getCurrentSpeed = no answer") != null, "a float with no answer is said so");
        check(lineWith(values.detail, "adas.aeb", "on") != null, "the Alerts are also shown as the app reads them");

        // ---- the vehicle file ----
        VehicleDef file = def("a-car", "208", "\"setting:getAutoPowerOnState\":1,\"selfstudy:getCpdSupportR\":1,\"dms:mode\":1,\"setting:resetSeatParamsDriver\":1,\"body:hasMessage(156)\":2");
        Car differs = new Car().answer("selfstudy:getCpdSupportR", 0);
        CarReads.Report f = CarReads.report(differs, file, 208);
        check(lineWith(f.summary, "Vehicle file a-car (model code 208)", "3 answers asked, 2 differ, 2 not asked") != null, "the file's answers are counted");
        check(entry(f.summary, "selfstudy.getCpdSupportR", "car: 0, file: 1") != null && lineWith(f.summary, "getAutoPowerOnState") == null, "only differences are on the short list");
        check(lineWith(f.detail, "body.hasMessage(156)", "passes", "(file says 2)") != null, "a gate's line says when the file expects another answer");
        check(!differs.asked.contains("setting.resetSeatParamsDriver") && !differs.asked.contains("dms.mode"), "a file entry that is not a question, or another service's, is never sent to the car");
        check(lineWith(CarReads.report(new Car(), null, -1).summary, "model code not read", "nothing compared") != null, "with no file to compare, the report says so");

        List<VehicleDef> files = new ArrayList<>();
        for (File x : new File("vehicles").listFiles((d, n) -> n.endsWith(".json"))) files.add(VehicleDef.parse(text(x.getPath())));
        files.add(def("another", "300", "\"selfstudy:getCreepConfig\":1"));
        check(CarReads.answersFile(files, 208).id.equals("sealion7-premium-au"), "code 208 compares with its own file");
        check(CarReads.answersFile(files, 999).id.equals("sealion7-premium-au"), "a code no file lists (unknown, which has no answers) compares with the Premium file");
        check(CarReads.answersFile(files, -1).id.equals("sealion7-premium-au"), "so does a car whose code was not read");
        check(CarReads.answersFile(files, 300).id.equals("another"), "a model with answers of its own uses them");
        CarReads.Report premium = CarReads.report(new Car(), CarReads.answersFile(files, 208), 208);
        check(lineWith(premium.summary, "Vehicle file sealion7-premium-au", "answers asked") != null, "the shipped file is asked without error");
        int widest = 0;
        for (String l : (r.summary + values.summary + f.summary + none.summary).split("\n")) if (l.startsWith("    ")) widest = Math.max(widest, l.length());
        check(widest > 0 && widest <= 100, "the short list's entries are narrow enough for the car's screen (widest " + widest + ")");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
