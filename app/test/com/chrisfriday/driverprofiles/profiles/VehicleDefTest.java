package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Every file in app/vehicles/ is valid, no two claim the same model code, and the validator catches a bad file. Run from app/ by test/run.sh. */
public class VehicleDefTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) throws Exception {
        File[] files = new File("vehicles").listFiles((d, n) -> n.endsWith(".json"));
        java.util.Arrays.sort(files);
        Map<Integer, String> claimed = new HashMap<>();
        VehicleDef unknown = null, sealion = null, evo = null;
        for (File f : files) {
            VehicleDef d = VehicleDef.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            List<String> bad = d.validate();
            check(bad.isEmpty(), f.getName() + " is valid" + (bad.isEmpty() ? "" : ": " + bad));
            check(f.getName().equals(d.id + ".json"), f.getName() + ": the file is named after its id");
            for (int t : d.autoTypes) {
                String other = claimed.put(t, d.id);
                check(other == null, f.getName() + ": model code " + t + " is claimed by one file only" + (other == null ? "" : " (also " + other + ")"));
            }
            List<String> app = d.appGates(), only = d.extraAnswers();
            boolean split = d.gates.keySet().containsAll(app) && d.gates.keySet().containsAll(only) && app.size() + only.size() == d.gates.size();
            for (String id : only) split &= !app.contains(id);
            check(split, f.getName() + ": every answer is either asked by a setting (" + app.size() + ") or served to the test car only (" + only.size() + ")");
            if (d.id.equals("unknown")) unknown = d;
            if (d.id.equals("atto3-evo-premium-au")) evo = d;
            if (d.id.equals("sealion7-premium-au")) sealion = d;
        }
        check(unknown != null && unknown.autoTypes.isEmpty(), "there is an 'unknown' definition and it matches no model code");
        boolean onlyProven = true;
        if (unknown != null) for (String st : unknown.settings.values()) if (!st.equals("proven")) onlyProven = false;
        check(onlyProven && unknown != null && !unknown.settings.isEmpty(), "'unknown' offers only settings proven on the original car");
        check(unknown != null && unknown.seatAxes.isEmpty() && !unknown.mirrors && !unknown.sunshade, "'unknown' moves nothing");
        check(sealion != null && sealion.matches(208) && sealion.has(Setting.AMBIENT) && !sealion.has(Setting.WHEEL_HEAT),
                "the Sealion 7 Premium is model 208, has ambient lighting and no steering wheel heating");
        check(sealion != null && sealion.screens.get(0)[0] == 1920 && sealion.screens.get(0)[1] == 1080 && sealion.screens.get(0)[2] == 240, "the Sealion 7 Premium is laid out for 1920x1080 at 240 dpi");

        check(evo != null && evo.gates.isEmpty() && evo.autoTypes.isEmpty() && evo.settingGates.values().stream().allMatch(List::isEmpty), "the Atto 3 Evo lists no fitment answers (it asks its own, EvoWire's) and no model code, so nothing picks it");
        check(sealion != null && sealion.appGates().contains("setting:getAmbientLightColorSupport") && !sealion.extraAnswers().isEmpty() && !sealion.extraAnswers().contains("setting:getAmbientLightColorSupport"),
                "the Sealion's split: Ambient's tier is asked by the app, and answers only the test car serves exist");

        // picking by model code, the unknown-car fallback and screens
        java.util.List<VehicleDef> list = new java.util.ArrayList<>();
        for (File f : files) list.add(VehicleDef.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
        check(VehicleDef.pick(list, 208) != null && VehicleDef.pick(list, 208).id.equals("sealion7-premium-au"), "model code 208 picks the Sealion 7 Premium");
        check(VehicleDef.pick(list, 99999) != null && VehicleDef.pick(list, 99999).id.equals("unknown"), "a model code no file lists falls back to 'unknown'");
        check(VehicleDef.pick(new java.util.ArrayList<VehicleDef>(), 208) == null, "no definitions at all picks nothing (the app then hides nothing)");
        check(sealion != null && sealion.screenFor(1920, 1080, 240) != null && sealion.screenFor(1080, 1920, 240) != null && sealion.screenFor(1280, 800, 160) == null,
                "screenFor: the listed size matches (either way round), another size does not");

        // the validator
        String base = "{\"schema\":1,\"id\":\"x-1\",\"name\":\"X\",\"status\":\"s\",\"identity\":{\"autoType\":[1],\"market\":\"AU\"},\"screens\":[],\"settings\":%s,\"movement\":{\"seat\":[],\"mirrors\":false,\"sunshade\":false},\"gates\":%s}";
        check(VehicleDef.parse(String.format(base, "{}", "{}")).validate().isEmpty(), "validator: a minimal file passes");
        check(!VehicleDef.parse(String.format(base, "{\"no.such.setting\":{\"status\":\"proven\"}}", "{}")).validate().isEmpty(), "validator: an unknown setting fails");
        check(!VehicleDef.parse(String.format(base, "{\"cabin.hud\":{\"status\":\"proven\",\"gates\":[\"body:hasMessage(156)\"]}}", "{}")).validate().isEmpty(), "validator: a missing gate fails");
        check(VehicleDef.parse(String.format(base, "{\"cabin.hud\":{\"status\":\"assumed\",\"gates\":[\"body:hasMessage(156)\"]}}", "{\"body:hasMessage(156)\":1}")).validate().isEmpty(), "validator: the gate present passes");
        check(!VehicleDef.parse(String.format(base, "{\"cabin.hud\":{\"status\":\"maybe\"}}", "{}")).validate().isEmpty(), "validator: a bad status fails");
        check(!VehicleDef.parse(String.format(base, "{}", "{\"a:b\":\"one\"}")).validate().isEmpty(), "validator: a gate that is not a number fails");
        check(!VehicleDef.parse(String.format(base, "{}", "{\"getCreepConfig\":1}")).validate().isEmpty(), "validator: a gate with no service fails");
        check(!VehicleDef.parse(String.format(base, "{}", "{\"body:hasMessage(156\":1}")).validate().isEmpty(), "validator: a gate with a broken bracket fails");
        check(VehicleDef.parse(String.format(base, "{}", "{\"body:hasMessage(156)\":1,\"setting:getIALColor(2)\":1,\"selfstudy:getCreepConfig\":0}")).validate().isEmpty(), "validator: well-formed ids pass, with and without ints");
        check(!VehicleDef.parse(String.format(base, "{}", "{}").replace("\"seat\":[]", "\"seat\":[\"horizontal\"]")).validate().isEmpty(), "validator: seat movement without a seat setting fails");
        check(sealion != null && sealion.notFitted.containsAll(java.util.Arrays.asList("cabin.wheelheat", "cabin.clustertheme", "audio.navvolume")) && !sealion.notFitted.contains("body.easyentry"),
                "the Sealion 7 Premium lists what it lacks (the in-app fake car is driven from this)");
        FakeCarBackend fake = new FakeCarBackend();
        fake.useVehicle(sealion);
        check(!fake.capability(Setting.WHEEL_HEAT).isSupported() && fake.capability(Setting.SEAT_POSITION).isSupported() && fake.capability(Setting.DRIVE_MODE).isSupported(),
                "the fake car built from the file lacks the listed settings and keeps the rest");
        check(!VehicleDef.parse(String.format(base, "{}", "{}").replace("\"screens\"", "\"notFitted\":[\"no.such\"],\"screens\"")).validate().isEmpty(), "validator: an unknown notFitted setting fails");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
