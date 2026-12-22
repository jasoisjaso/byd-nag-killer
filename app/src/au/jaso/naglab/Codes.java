package au.jaso.naglab;

import android.os.Build;
import android.util.Log;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * The binder command numbers for this car's firmware, looked up by name in the car's own
 * /system/framework/ts-framework.jar (the library BYD's settings screen uses). Read once per
 * process. Falls back to the numbers from the owner's AU car only if that file can't be read.
 */
final class Codes {
    static final String JAR = "/system/framework/ts-framework.jar";
    static final String ADAPTER_STUB = "Lcom/ts/lib/caradapter/ICarAdapterService$Stub;";
    static final String ASSIST_STUB = "Lcom/ts/lib/caradapter/assist/ICarAssistAdapterService$Stub;";
    static final String SETTING_STUB = "Lcom/ts/lib/caradapter/setting/ISettingService$Stub;";
    static final String BODY_STUB = "Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;";
    static final String GENERAL_STUB = "Lcom/ts/lib/caradapter/general/ICarGeneralService$Stub;";
    static final String CABIN_STUB = "Lcom/ts/lib/caradapter/cabin/ICabinService$Stub;";
    static final String SENSOR_STUB = "Lcom/ts/lib/caradapter/sensor/ICarSensorService$Stub;";
    static final String HVAC_STUB = "Lcom/ts/lib/caradapter/hvac/IHvacAdapterService$Stub;";
    static final String SELFSTUDY_STUB = "Lcom/ts/lib/caradapter/selfstudy/ISelfStudyService$Stub;";
    static final String CLUSTER_STUB = "Lcom/ts/lib/cluster/common/IClusterCommService$Stub;";

    /** "car" = read from the car, "built-in" = file unreadable, using the AU numbers. */
    final String source;
    /** May the app change anything in this car? Only on the Sealion 7 family with the numbers read
     *  from the car (CarFamily). When false every command that isn't a read gets no number, so
     *  nothing is sent: report-only mode. */
    final boolean writes;
    final String error;
    final int adapterLookup;
    /** Every TRANSACTION_* in the assist interface on this car (name without prefix). */
    final Map<String, Integer> assist;
    /** Same for the "setting" (seat fans) and "body" (power level) interfaces. */
    final Map<String, Integer> setting, body;
    /** Trips & HVAC: "general" (trip counters, odometer, range), "cabin" (gear), "sensor" (speed), "hvac" (temp). */
    final Map<String, Integer> general, cabin, sensor, hvac;
    /** "selfstudy": how the car was built (which wheels drive). Read-only, no built-in numbers. */
    final Map<String, Integer> selfstudy;
    /** The car's cluster service (ClusterClient): one command, for the dash's navigation display.
     *  No built-in numbers. */
    final Map<String, Integer> cluster;
    private final Map<String, Integer> builtIn = new HashMap<>();

    private static Codes instance;

    static synchronized Codes get() {
        if (instance == null) instance = load();
        return instance;
    }

    private Codes(String source, String error, int adapterLookup, Map<String, Integer> assist,
                  Map<String, Integer> setting, Map<String, Integer> body, Map<String, Integer> general,
                  Map<String, Integer> cabin, Map<String, Integer> sensor, Map<String, Integer> hvac,
                  Map<String, Integer> selfstudy, Map<String, Integer> cluster) {
        this.source = source;
        this.error = error;
        this.writes = CarFamily.writesAllowed("car".equals(source), Build.PRODUCT, Build.VERSION.SDK_INT);
        if (!writes) Log.w(DmsClient.TAG, "codes: REPORT-ONLY, no writes: "
                + CarFamily.reportLine("car".equals(source), Build.PRODUCT, Build.VERSION.SDK_INT));
        this.adapterLookup = adapterLookup;
        this.assist = assist;
        this.setting = setting;
        this.body = body;
        this.general = general;
        this.cabin = cabin;
        this.sensor = sensor;
        this.hvac = hvac;
        this.selfstudy = selfstudy;
        this.cluster = cluster;
        for (String[] p : AdasClient.BUILT_IN) builtIn.put(p[0], Integer.parseInt(p[1]));
        for (String[] p : AdasClient.BUILT_IN_SEAT) builtIn.put(p[0], Integer.parseInt(p[1]));
        for (String[] p : AdasClient.BUILT_IN_TRIP) builtIn.put(p[0], Integer.parseInt(p[1]));
    }

    /** Command number in the setting or body interface, -1 when this firmware doesn't have it. */
    int code(Map<String, Integer> iface, String method) {
        if (!writes && !CarFamily.isRead(method)) return -1;   // report-only: send nothing
        if ("car".equals(source)) {
            Integer v = iface.get(method);
            return v == null ? -1 : v;
        }
        Integer v = builtIn.get(method);
        return v == null ? -1 : v;
    }

    /** Command number, or -1 when this firmware doesn't have the command. */
    int code(String method) {
        if (!writes && !CarFamily.isRead(method)) return -1;   // report-only: send nothing
        if ("car".equals(source)) {
            Integer v = assist.get(method);
            return v == null ? -1 : v;
        }
        Integer v = builtIn.get(method);
        return v == null ? -1 : v;
    }

    /** This car's number for a command in the assist interface, for the car report ONLY: it ignores
     *  report-only mode so an untested car's report still shows its real numbers. Never send with it. */
    int shown(String method) {
        Integer v = "car".equals(source) ? assist.get(method) : builtIn.get(method);
        return v == null ? -1 : v;
    }

    int builtIn(String method) {
        Integer v = builtIn.get(method);
        return v == null ? -1 : v;
    }

    private static Codes load() {
        long t0 = System.currentTimeMillis();
        try {
            File jar = new File(JAR);
            Map<String, Integer> a = strip(DexConsts.read(jar, ASSIST_STUB));
            Map<String, Integer> r = strip(DexConsts.read(jar, ADAPTER_STUB));
            Map<String, Integer> st = strip(DexConsts.read(jar, SETTING_STUB));
            Map<String, Integer> bo = strip(DexConsts.read(jar, BODY_STUB));
            Integer look = r.get("getCarAdapterService");
            if (a.isEmpty() || look == null) {
                throw new IllegalStateException("command list not found in " + JAR);
            }
            Log.w(DmsClient.TAG, "codes: " + a.size() + " assist commands read from the car in "
                    + (System.currentTimeMillis() - t0) + " ms, cpd get/set "
                    + a.get("getCpdStatus") + "/" + a.get("setCpdStatus"));
            Map<String, Integer> ge = strip(DexConsts.read(jar, GENERAL_STUB));
            Map<String, Integer> ca = strip(DexConsts.read(jar, CABIN_STUB));
            Map<String, Integer> se = strip(DexConsts.read(jar, SENSOR_STUB));
            Map<String, Integer> hv = strip(DexConsts.read(jar, HVAC_STUB));
            return new Codes("car", null, look, a, st, bo, ge, ca, se, hv, extra(jar, SELFSTUDY_STUB), extra(jar, CLUSTER_STUB));
        } catch (Throwable e) {
            Log.w(DmsClient.TAG, "codes: can't read the car's list, using built-in numbers: " + e);
            return new Codes("built-in", String.valueOf(e), 2, new HashMap<>(), new HashMap<>(), new HashMap<>(),
                    new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>());
        }
    }

    /** The "selfstudy" and cluster lists each feed one thing on the Live page. If one can't be
     *  read, that thing goes without: it must never be why the rest of the car's numbers are
     *  thrown away, which would stop the app changing anything (see writes). */
    private static Map<String, Integer> extra(File jar, String stub) {
        try {
            return strip(DexConsts.read(jar, stub));
        } catch (Throwable e) {
            Log.w(DmsClient.TAG, "codes: no " + stub + " list from the car: " + e);
            return new HashMap<>();
        }
    }

    /** The command numbers in another of the car's apps (its .apk), e.g. the phone service for
     *  #50. Empty when they can't be read. From @chrisfriday's Driver Profiles (MIT). */
    static Map<String, Integer> inPackage(android.content.Context c, String pkg, String stub) {
        try {
            return strip(DexConsts.read(new java.io.File(c.getPackageManager().getApplicationInfo(pkg, 0).sourceDir), stub));
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "codes: no command list in " + pkg + ": " + t);
            return new java.util.TreeMap<>();
        }
    }

    private static Map<String, Integer> strip(Map<String, Integer> m) {
        Map<String, Integer> out = new java.util.TreeMap<>();
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (e.getKey().startsWith("TRANSACTION_")) {
                out.put(e.getKey().substring("TRANSACTION_".length()), e.getValue());
            }
        }
        return out;
    }
}
