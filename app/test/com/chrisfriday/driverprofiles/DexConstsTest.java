package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarSends;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DexConstsTest {
    private static int fails;

    public static void main(String[] a) throws Exception {
        listIsComplete();
        File owner = jar(a, 0), image = jar(a, 1);
        if (owner != null) ownersNumbers(owner);
        for (File j : new File[]{owner, image}) {
            if (j == null) continue;
            for (String wrong : mismatches(j)) fail(wrong);
            for (String wrong : driverMonitor(j)) fail(wrong);
            for (String wrong : eventPackets(j)) fail(wrong);
            System.out.println("DexConstsTest: " + CarSends.all().size() + " calls held to " + j);
        }
        if (fails > 0) {
            System.out.println("DexConstsTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("DexConstsTest: ok"
                + (owner == null && image == null ? " (no library file given: only the list of calls was checked)" : owner == null ? " (call numbers not checked: no jar from the owner's car)" : ""));
    }

    private static File jar(String[] a, int i) {
        return a.length > i && new File(a[i]).isFile() ? new File(a[i]) : null;
    }

    private static void ownersNumbers(File jar) throws Exception {
        Map<String, Integer> m = DexConsts.read(jar, "Lcom/ts/lib/caradapter/assist/ICarAssistAdapterService$Stub;");
        eq(m.get("TRANSACTION_getCpdStatus"), 187);
        eq(m.get("TRANSACTION_setCpdStatus"), 185);
        eq(m.get("TRANSACTION_getLaneAssistType"), 11);
        eq(m.get("TRANSACTION_setLaneAssistType"), 12);
        eq(m.get("TRANSACTION_getAiEmergencyBrakeState"), 46);
        eq(m.get("TRANSACTION_getEmergencyLaneAssistance2F0State"), 80);
        eq(m.get("TRANSACTION_getPairingProcess"), 195);
        int tx = 0;
        for (String k : m.keySet()) if (k.startsWith("TRANSACTION_")) tx++;
        eq(tx, 360);
        Map<String, Integer> root = DexConsts.read(jar, "Lcom/ts/lib/caradapter/ICarAdapterService$Stub;");
        eq(root.get("TRANSACTION_getCarAdapterService"), 2);
        // seat fans + power level, proven on the car 2026-11-08
        Map<String, Integer> st = DexConsts.read(jar, "Lcom/ts/lib/caradapter/setting/ISettingService$Stub;");
        eq(st.get("TRANSACTION_getSeatVentilatingState"), 354);
        eq(st.get("TRANSACTION_getSeatVentilatingNotL1PState"), 462);
        eq(st.get("TRANSACTION_setSeatVentilatingStateDriver"), 358);
        eq(st.get("TRANSACTION_setSeatVentilatingStatePassenger"), 359);
        Map<String, Integer> bo = DexConsts.read(jar, "Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;");
        eq(bo.get("TRANSACTION_getPowerLevel"), 304);
        if (DexConsts.read(jar, "Lno/such/Klass;").size() != 0) fail("missing class not empty");
    }

    private static final Map<String, String> INTERFACES = new HashMap<>();
    static {
        INTERFACES.put("root", "ICarAdapterService");
        for (String[] s : new String[][]{{"assist", "assist/ICarAssistAdapterService"}, {"setting", "setting/ISettingService"}, {"body", "body/ICarBodyService"},
                {"cabin", "cabin/ICabinService"}, {"sensor", "sensor/ICarSensorService"}, {"selfstudy", "selfstudy/ISelfStudyService"}, {"hvac", "hvac/IHvacAdapterService"}})
            INTERFACES.put(s[0], s[1]);
    }

    /**
     * Every call of {@link CarSends} that this jar cannot serve as the app makes it: no number for the name on that service (the Setting would not be
     * found), or a method that takes or answers something else (the car would misread what was sent, or the app what came back).
     */
    static List<String> mismatches(File jar) throws Exception {
        Map<String, Map<String, Integer>> numbers = new HashMap<>();
        Map<String, Map<String, String>> shapes = new HashMap<>();
        for (Map.Entry<String, String> e : INTERFACES.entrySet()) {
            String type = "Lcom/ts/lib/caradapter/" + e.getValue();
            numbers.put(e.getKey(), DexConsts.read(jar, type + "$Stub;"));
            shapes.put(e.getKey(), DexShorties.read(jar, type + ";"));
        }
        List<String> out = new ArrayList<>();
        for (CarSends.Call c : CarSends.all()) {
            String why = INTERFACES.containsKey(c.svc) ? wrong(numbers.get(c.svc), shapes.get(c.svc), c.name, c.takes, c.answers) : "is on a service this test does not know";
            if (why != null) out.add(c.svc + "." + c.name + " " + why);
        }
        return out;
    }

    private static String wrong(Map<String, Integer> numbers, Map<String, String> shapes, String name, String takes, String answers) {
        String shape = shapes.get(name);
        if (!numbers.containsKey("TRANSACTION_" + name) || shape == null) return "is not in the jar";
        if (!shape.substring(1).equals(takes)) return "takes (" + shape.substring(1) + ") in the jar, the app passes (" + takes + ")";
        if (answers.indexOf(shape.charAt(0)) < 0) return "answers " + shape.charAt(0) + " in the jar, the app reads " + answers;
        return null;
    }

    /** DmsClient's constant, the driver monitor's call it numbers, and what that call takes (all answer nothing). */
    private static final String[][] DMS = {
            {"SET_SWITCH", "setDmsSwtichStatus", "I"}, {"SET_FATIGUE", "setFatigueDetect", "I"}, {"SET_ATTENTION", "setAttentionDetect", "I"},
            {"GET_SWITCH", "getDmsSwitchChanged", ""}, {"QUERY_FATIGUE", "queryFatigueDetect", ""}, {"QUERY_ATTENTION", "queryAttentionDetect", ""},
            {"SUBSCRIBE", "subscribeDmsCallback", "L"}, {"UNSUBSCRIBE", "unsubscribeDmsCallback", "L"}};

    /** Driver monitoring has its own service, and the app does not look its numbers up: DmsClient's must be the jar's. */
    private static List<String> driverMonitor(File jar) throws Exception {
        String client = source("src/com/chrisfriday/driverprofiles/DmsClient.java");
        Map<String, Integer> numbers = DexConsts.read(jar, "Lcom/ts/lib/settings/dms/IDmsSettingsService$Stub;");
        Map<String, String> shapes = DexShorties.read(jar, "Lcom/ts/lib/settings/dms/IDmsSettingsService;");
        List<String> out = new ArrayList<>();
        for (String[] d : DMS) {
            Matcher built = Pattern.compile("int " + d[0] + " = (\\d+);").matcher(client);
            String why = wrong(numbers, shapes, d[1], d[2], "V");
            if (why == null && !built.find()) why = "has no number " + d[0] + " in DmsClient";
            else if (why == null && Integer.parseInt(built.group(1)) != numbers.get("TRANSACTION_" + d[1])) why = "is number " + numbers.get("TRANSACTION_" + d[1]) + " in the jar, DmsClient has " + built.group(1);
            if (why != null) out.add("dms." + d[1] + " " + why);
        }
        return out;
    }

    /** The digital key and seat memory events' values come from getters on the car's packet classes, and their callbacks are looked up by name. */
    private static List<String> eventPackets(File jar) throws Exception {
        List<String> out = new ArrayList<>();
        packet(jar, out, "assist/CarAssistPacket", KeyEvents.FIELDS, "assist/ICarAssistAdapterCallback", "onCarAssistStateChanged");
        packet(jar, out, "setting/SettingPacket", MemoryEvents.FIELDS, "setting/ISettingAdapterCallback", "onSettingStateChanged");
        return out;
    }

    private static void packet(File jar, List<String> out, String packetClass, PacketField[] fields, String callback, String method) throws Exception {
        Map<String, String> packet = DexShorties.read(jar, "Lcom/ts/lib/caradapter/" + packetClass + ";");
        for (PacketField f : fields)
            if (!String.valueOf(f.answers).equals(packet.get(f.getter))) out.add(packetClass + "." + f.getter + " is " + packet.get(f.getter) + " in the jar, the app reads " + f.answers);
        if (!DexConsts.read(jar, "Lcom/ts/lib/caradapter/" + callback + "$Stub;").containsKey("TRANSACTION_" + method))
            out.add(callback + "." + method + " is not in the jar");
    }

    /** Files whose calls are not on the car adapter: the Evo's platform, the settings service's car-tips probe, and the phone connection manager. */
    private static boolean otherCar(String file) { return file.startsWith("Evo") || file.equals("SettingsClient.java") || file.equals("DcmClient.java"); }

    private static void listIsComplete() throws Exception {
        java.util.Set<String> listed = new java.util.HashSet<>();
        for (CarSends.Call c : CarSends.all()) listed.add(c.name);
        Pattern sends = Pattern.compile("\"((?:set|turn|reset|subscribe)[A-Z]\\w*)\"");
        int seen = 0;
        for (String dir : new String[]{"src/com/chrisfriday/driverprofiles", "src/com/chrisfriday/driverprofiles/profiles"}) {
            File[] files = new File(dir).listFiles((d, n) -> n.endsWith(".java"));
            if (files == null) { fail("no sources at " + dir + " (run from app/)"); return; }
            for (File f : files) {
                if (otherCar(f.getName())) continue;
                for (Matcher m = sends.matcher(source(f.getPath())); m.find(); seen++) {
                    if (!listed.contains(m.group(1))) fail(f.getName() + " writes \"" + m.group(1) + "\", which CarSends does not list");
                }
            }
        }
        if (seen == 0) fail("found no calls in the sources at all");
    }

    private static String source(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static void eq(Integer got, int want) {
        if (got == null || got != want) fail("want " + want + " got " + got);
    }

    private static void fail(String s) {
        fails++;
        System.out.println("FAIL " + s);
    }
}
