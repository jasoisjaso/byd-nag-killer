package au.jaso.naglab;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Issue #69 (battery cell temperature, for preheating before a charge). The four battery
 * temperature getters the app knew read 0 on every car report (21 of them, AU/EU, Sealion 7
 * and Shark 6, 18 Dec). This looks wider, for the car report only: every car adapter service
 * the car's own ts-framework.jar defines, and in each, every getter whose name is about the
 * battery, temperature or heating. READ ONLY: only names starting "get" or "is"; nothing is
 * ever set. What the car answers goes in the report so a report sent while the battery
 * preheats or charges can be compared with one sent cold.
 *
 * Pure: no Android, unit-tested (BatteryProbeTest). AdasClient does the calls.
 */
final class BatteryProbe {
    private BatteryProbe() {
    }

    /** Most getters read in one report, so it stays a quick look. */
    static final int MAX_CALLS = 150;

    private static final Pattern STUB = Pattern.compile("Lcom/ts/lib/caradapter/([a-z0-9]+)/(I[A-Za-z0-9]+)\\$Stub;");
    private static final Pattern READ = Pattern.compile("^(get|is)[A-Z].*");
    private static final Pattern ABOUT = Pattern.compile(
            "(?i).*(temp|batt|bms|cell|heat|precond|preheat|warm|thermal|cool|soc|soh|insulat|volt).*");
    /** Temperature-ish but about seats, the wheel, mirrors, glass or the cabin air: not the battery. */
    private static final Pattern NOT = Pattern.compile(
            "(?i).*(seat|steer|wheel|mirror|window|glass|defrost|demist|wiper|rearview|perfume|fragrance).*");

    /** Only a read: get.. / is.. */
    static boolean READ_OK(String method) {
        return method != null && READ.matcher(method).matches() && !DOES.matcher(method).matches();
    }
    /** Starts with "get" but the name says it does something: never called, on any car. The
     *  probe goes by names it has never seen (other models, other firmware), and the house rule
     *  is no resets, coding or clearing of anything. None of the 88 getters the probes read in
     *  the car reports so far (19 Dec) has one of these words, so nothing known is lost. */
    private static final Pattern DOES = Pattern.compile(
            "(?i).*(reset|clear|calib|erase|delete|factory|upgrade|flash|coding|learn).*");

    /** A getter worth reading: about the battery or heat, and only a read. */
    static boolean wanted(String method) {
        return method != null && READ.matcher(method).matches() && ABOUT.matcher(method).matches()
                && !NOT.matcher(method).matches() && !DOES.matcher(method).matches();
    }

    /** #57 (Shark 6): the four terrain modes (Sand, Snow, Mud, Mountain) all read 0 from the
     *  drive-mode getter. A getter list from the Shark (pvandenh, 19 Dec) points at road-surface,
     *  goal-road, sand-ABS, wading, traction and climbing getters; read those too, reads only. */
    static final int MAX_TERRAIN_CALLS = 60;

    /** #69, OtaRead: {getter, argument or null} on the car's update service. Only these, and
     *  only getters (BatteryProbeTest checks). The 12 V voltage and charge level are known
     *  values, there to show the reads work at all. */
    static final Object[][] OTA_READS = {
            {"getBatteryTemp", 0}, {"getBatteryTemp", 1}, {"getBatteryTemp", 2},
            {"getBatteryVoltage", 0}, {"getBatteryVoltage", 1}, {"getSocValue", null},
            {"getAcSubBatteryTemperature", null}, {"getBatteryVoltageSecond", null},
    };
    private static final Pattern TERRAIN = Pattern.compile(
            "(?i).*(roadsurface|goalroad|sandabs|wading|terrain|offroad|tractionscene|climbingscene"
                    + "|supportdrivingmode|drivemode|drivingmode|dynamicsuspension|snow|mud|mountain).*");

    /** A getter about terrain / road surface modes, and only a read. */
    static boolean terrain(String method) {
        return method != null && READ.matcher(method).matches() && TERRAIN.matcher(method).matches()
                && !NOT.matcher(method).matches() && !DOES.matcher(method).matches();
    }

    /** TRANSACTION_getX -> getX, those `keep` takes, sorted. */
    static Map<String, Integer> getters(Map<String, Integer> consts, java.util.function.Predicate<String> keep) {
        Map<String, Integer> out = new TreeMap<>();
        for (Map.Entry<String, Integer> e : consts.entrySet()) {
            String k = e.getKey();
            if (!k.startsWith("TRANSACTION_")) continue;
            String name = k.substring("TRANSACTION_".length());
            if (keep.test(name)) out.put(name, e.getValue());
        }
        return out;
    }

    /** "Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;" in the dex's strings, every one once. */
    static List<String> stubs(byte[] dex) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = STUB.matcher(new String(dex, java.nio.charset.StandardCharsets.ISO_8859_1));
        while (m.find()) out.add(m.group());
        return new ArrayList<>(out);
    }

    /** The name the adapter's lookup takes ("body"), from the stub's folder. */
    static String subName(String stub) {
        Matcher m = STUB.matcher(stub);
        return m.matches() ? m.group(1) : null;
    }

    /** The interface token ("com.ts.lib.caradapter.body.ICarBodyService"). */
    static String iface(String stub) {
        Matcher m = STUB.matcher(stub);
        return m.matches() ? "com.ts.lib.caradapter." + m.group(1) + "." + m.group(2) : null;
    }

    /** TRANSACTION_getX -> getX, the wanted ones only, sorted. */
    static Map<String, Integer> getters(Map<String, Integer> consts) {
        return getters(consts, BatteryProbe::wanted);
    }

    /** A raw int answer as text: "-" no answer, and the float it would be when it looks like one. */
    static String show(int v) {
        if (v == Integer.MIN_VALUE) return "-";
        if (Math.abs((long) v) < 1_000_000) return String.valueOf(v);
        float f = Float.intBitsToFloat(v);
        return Float.isNaN(f) || Float.isInfinite(f) || Math.abs(f) > 1e6 || Math.abs(f) < 1e-3
                ? String.valueOf(v) : v + " (as float " + f + ")";
    }
}
