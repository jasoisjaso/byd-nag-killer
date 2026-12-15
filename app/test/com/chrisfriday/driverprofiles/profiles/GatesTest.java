package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The Fitment gates: what each one tests, that every gate the backend names exists, and that the vehicle files list what the code reads. Run from app/ by test/run.sh. */
public class GatesTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final int N = Gates.NO_ANSWER;

    public static void main(String[] args) throws Exception {
        TestLang.en();

        // each gate's test, as the backend's lambdas had it: {id, answer, passes}
        Object[][] tests = {
            {"selfstudy:getSteerAssisSupport", 1, true}, {"selfstudy:getSteerAssisSupport", 0, false}, {"selfstudy:getSteerAssisSupport", 2, false}, {"selfstudy:getSteerAssisSupport", N, false},
            {"setting:getSteerAssisSupported", 0, true}, {"setting:getSteerAssisSupported", 1, false}, {"setting:getSteerAssisSupported", 3, false}, {"setting:getSteerAssisSupported", N, false},
            {"selfstudy:getBrakePedalModeSupport", 1, true}, {"selfstudy:getBrakePedalModeSupport", 2, false},
            {"selfstudy:getAutoWiperSupport", 1, true}, {"selfstudy:getAutoWiperSupport", 0, false},
            {"setting:getAutoExternalRearMirrorFollowUpSwitchSupport", 1, true}, {"setting:getAutoExternalRearMirrorFollowUpSwitchSupport", 2, true}, {"setting:getAutoExternalRearMirrorFollowUpSwitchSupport", 0, false}, {"setting:getAutoExternalRearMirrorFollowUpSwitchSupport", N, false},
            {"selfstudy:getHeadlampSupport", 1, true}, {"selfstudy:getHeadlampSupport", 0, false},
            {"body:hasMessage(156)", 1, true}, {"body:hasMessage(156)", 0, false},
            {"setting:getHudModeParams", 1, true}, {"setting:getHudModeParams", 2, false},
            {"body:getOperationMode", 1, true}, {"body:getOperationMode", 6, true}, {"body:getOperationMode", 0, false}, {"body:getOperationMode", N, false},
            {"selfstudy:getCreepConfig", 1, true}, {"selfstudy:getCreepConfig", 0, false},
            {"selfstudy:getIntelligentLockSupport", 2, true}, {"selfstudy:getIntelligentLockSupport", 0, false},
            {"selfstudy:getLockCarRiseWindowSupport", 1, true}, {"selfstudy:getLockCarRiseWindowSupport", N, false},
            {"selfstudy:getUsherLightSupport", 1, true}, {"selfstudy:getUsherLightSupport", 0, false},
           
            {"selfstudy:getRemindSpeedSupport", 1, true}, {"selfstudy:getRemindSpeedSupport", 0, false},
            {"hvac:getAcWindLevel", 3, true}, {"hvac:getAcWindLevel", 0, true}, {"hvac:getAcWindLevel", N, false},
            {"hvac:getTemperatureUnit", 0, true}, {"hvac:getTemperatureUnit", 1, false}, {"hvac:getTemperatureUnit", N, false},
            {"selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", 1, true}, {"selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", 3, true}, {"selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", 0, false}, {"selfstudy:getMainDriverSeatAdjustmentConfigurationByLeftBodyCtrl", 4, false},
            {"selfstudy:getMainDriverSeatAdjustmentConfigurationByGCtrl", 2, true}, {"selfstudy:getMainDriverSeatAdjustmentConfigurationByGCtrl", 0, false},
            {"body:getRearviewMirrorSupport", 1, true}, {"body:getRearviewMirrorSupport", 0, false},
            {"setting:getSeatHeatingStateDriver", 1, true}, {"setting:getSeatHeatingStateDriver", 3, true}, {"setting:getSeatHeatingStateDriver", 0, false}, {"setting:getSeatHeatingStateDriver", 4, false},
            {"setting:getSeatHeatingNotL1PState", 2, true}, {"setting:getSeatHeatingNotL1PState", N, false},
            {"setting:getAmbientLightSupport", 2, true}, {"setting:getAmbientLightSupport", 1, false}, {"setting:getAmbientLightSupport", 3, false},
            {"setting:getAmbientAreaSupport", 2, true}, {"setting:getAmbientAreaSupport", 3, true}, {"setting:getAmbientAreaSupport", 1, false},
            {"body:getAmbientColorsSupport", 1, true}, {"body:getAmbientColorsSupport", 0, false},
            {"setting:getAmbientMusicModeState(1)", 1, true}, {"setting:getAmbientMusicModeState(1)", 2, true}, {"setting:getAmbientMusicModeState(1)", 0, false}, {"setting:getAmbientMusicModeState(1)", 3, false},
        };
        for (Object[] t : tests) {
            Gates.Gate g = Gates.gate((String) t[0]);
            check(g.passes((Integer) t[1]) == (Boolean) t[2], t[0] + " answering " + t[1] + (((Boolean) t[2]) ? " passes" : " does not pass"));
        }

        // the gates a composite decides from have no test of their own, and say so
        boolean threw = false;
        try { Gates.ok("body:getMoonRoofConfigTwo", (s, g, a) -> 2); } catch (IllegalStateException e) { threw = true; }
        check(threw && !Gates.gate("body:getMoonRoofConfigTwo").hasTest() && !Gates.gate("setting:getAmbientLightColorSupport").hasTest(), "a gate a composite decides has no test of its own, and asking it is an error");
        int[][] roofs = {{2, 0, 2}, {0, 7, 7}, {12, 10, 10}, {5, 1, 5}, {N, N, N}};
        for (int[] r : roofs) check(Gates.roofConfig(r[0], r[1]) == r[2], "roof type from the second answer " + r[0] + " and the first " + r[1] + " is " + r[2]);
        boolean shade = true;
        for (int c : new int[]{1, 2, 7, 10, 11}) shade &= Gates.sunshadeRoof(c);
        for (int c : new int[]{0, 3, 4, 5, 6, 8, 9, 12, N}) shade &= !Gates.sunshadeRoof(c);
        check(shade, "the sunshade control is for roof types 1, 2, 7, 10 and 11 only");

        // a name is asked as the vehicle file spells it: service, getter, arguments
        final List<String> asked = new ArrayList<>();
        Gates.ok("body:hasMessage(156)", (s, g, a) -> { asked.add(s + "/" + g + "/" + Arrays.toString(a)); return 1; });
        Gates.ok("setting:getAmbientMusicModeState(1)", (s, g, a) -> { asked.add(s + "/" + g + "/" + Arrays.toString(a)); return 1; });
        Gates.ok("selfstudy:getCreepConfig", (s, g, a) -> { asked.add(s + "/" + g + "/" + Arrays.toString(a)); return 1; });
        check(asked.equals(Arrays.asList("body/hasMessage/[156]", "setting/getAmbientMusicModeState/[1]", "selfstudy/getCreepConfig/[]")), "a gate name is split into service, getter and arguments: " + asked);
        threw = false;
        try { Gates.ok("body:noSuchGate", (s, g, a) -> 1); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "a gate that is not registered is refused, not read as no answer");

        // kinds, status and source
        boolean described = true;
        for (Gates.Gate g : Gates.all().values()) described &= g.status != null && g.source != null && !g.source.trim().isEmpty();
        check(described, "every gate says its status and source (" + Gates.all().size() + " gates)");
        for (Gates.Gate g : Gates.all().values()) if (g.kind == Gates.Kind.LIVE) check(g.id.startsWith("hvac:"), g.id + " is a live gate (the climate, not fitment)");
        boolean assumed = true;
        for (String id : new String[]{"body:getOperationMode", "selfstudy:getCreepConfig", "selfstudy:getIntelligentLockSupport", "selfstudy:getLockCarRiseWindowSupport", "selfstudy:getUsherLightSupport",
                "selfstudy:getRemindSpeedSupport"}) assumed &= Gates.gate(id).status == Wire.Status.ASSUMED;
        check(assumed, "the gates of the settings nobody has seen on a screen are marked assumed");

        // what each Setting reads: only registered fitment gates, each used by some Setting
        Set<String> usedByASetting = new HashSet<>();
        boolean registered = true, onlyFitment = true;
        for (Setting s : Setting.values()) for (String id : Gates.reads(s)) { usedByASetting.add(id); registered &= Gates.all().containsKey(id); onlyFitment &= Gates.gate(id).kind == Gates.Kind.FITMENT; }
        check(registered && onlyFitment, "reads() names only registered fitment gates");
        boolean orphan = false;
        for (Gates.Gate g : Gates.all().values()) if (g.kind == Gates.Kind.FITMENT && !usedByASetting.contains(g.id)) { orphan = true; System.out.println("   orphan gate " + g.id); }
        check(!orphan, "every fitment gate is read for some Setting");

        // the backend's own source: every gate name it mentions is registered, and every name reads() promises is in it
        // (the backend, the wire modules it hands the Ambient and seat-heating rules to, and the Parts table that owns the gate ids)
        String backend = "";
        for (String f : new String[]{"BydCarBackend.java", "profiles/AmbientWire.java", "profiles/SeatHeatWire.java", "profiles/BydParts.java", "profiles/MovementWire.java"})
            backend += new String(Files.readAllBytes(new File("src/com/chrisfriday/driverprofiles/" + f).toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("\"((?:selfstudy|setting|body|hvac|cabin|assist|sensor|general):[A-Za-z0-9]+(?:\\([0-9, ]+\\))?)\"").matcher(backend);
        Set<String> inSource = new HashSet<>();
        while (m.find()) inSource.add(m.group(1));
        List<String> unknown = new ArrayList<>();
        for (String id : inSource) if (!Gates.all().containsKey(id)) unknown.add(id);
        check(unknown.isEmpty(), "every gate name in BydCarBackend, its wire modules, BydParts or MovementWire is registered" + (unknown.isEmpty() ? "" : " (not: " + unknown + ")"));
        List<String> unread = new ArrayList<>();
        for (Setting s : Setting.values()) { Gates.reads(s); }
        for (Gates.Gate g : Gates.all().values()) if (!inSource.contains(g.id)) unread.add(g.id);
        check(unread.isEmpty(), "every registered gate is used by BydCarBackend, its wire modules, BydParts or MovementWire" + (unread.isEmpty() ? "" : " (not: " + unread + ")"));

        // the vehicle files list every fitment gate the code reads for the settings they have, and give the car's answer for each
        File[] files = new File("vehicles").listFiles((d, n) -> n.endsWith(".json"));
        Arrays.sort(files);
        for (File f : files) {
            VehicleDef d = VehicleDef.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (d.gates.isEmpty()) { System.out.println("SKIP " + f.getName() + ": no fitment answers on purpose (nothing fitted, or the car asks questions of its own)"); continue; }
            List<String> missing = new ArrayList<>(), noAnswer = new ArrayList<>();
            for (Setting s : Setting.values()) {
                if (!d.settingGates.containsKey(s.key)) continue;
                List<String> listed = d.settingGates.get(s.key);
                for (String id : Gates.reads(s)) {
                    if (!listed.contains(id)) missing.add(s.key + " lacks " + id);
                    else if (!d.gates.containsKey(id)) noAnswer.add(id);
                }
            }
            check(missing.isEmpty(), f.getName() + ": lists every gate the code reads for its settings" + (missing.isEmpty() ? "" : " (" + missing + ")"));
            check(noAnswer.isEmpty(), f.getName() + ": gives an answer for each of them" + (noAnswer.isEmpty() ? "" : " (" + noAnswer + ")"));
        }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
