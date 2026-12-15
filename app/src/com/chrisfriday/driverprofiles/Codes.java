package com.chrisfriday.driverprofiles;

import android.util.Log;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

final class Codes {
    static final String JAR = "/system/framework/ts-framework.jar";
    static final String ADAPTER_STUB = "Lcom/ts/lib/caradapter/ICarAdapterService$Stub;";
    static final String ASSIST_STUB = "Lcom/ts/lib/caradapter/assist/ICarAssistAdapterService$Stub;";
    static final String SETTING_STUB = "Lcom/ts/lib/caradapter/setting/ISettingService$Stub;";
    static final String BODY_STUB = "Lcom/ts/lib/caradapter/body/ICarBodyService$Stub;";
    static final String GENERAL_STUB = "Lcom/ts/lib/caradapter/general/ICarGeneralService$Stub;";
    static final String CABIN_STUB = "Lcom/ts/lib/caradapter/cabin/ICabinService$Stub;";
    static final String SENSOR_STUB = "Lcom/ts/lib/caradapter/sensor/ICarSensorService$Stub;";
    static final String CABIN_CB_STUB = "Lcom/ts/lib/caradapter/cabin/ICabinStateCallback$Stub;";
    static final String BODY_CB_STUB = "Lcom/ts/lib/caradapter/body/ICarBodyCallback$Stub;";
    static final String HVAC_CB_STUB = "Lcom/ts/lib/caradapter/hvac/IHvacAdapterCallback$Stub;";
    static final String SETTING_CB_STUB = "Lcom/ts/lib/caradapter/setting/ISettingAdapterCallback$Stub;";
    static final String ASSIST_CB_STUB = "Lcom/ts/lib/caradapter/assist/ICarAssistAdapterCallback$Stub;";

    /** "car" = read from the car, "built-in" = file unreadable, using the AU numbers. */
    final String source;
    final String error;
    final int adapterLookup;
    /** Every TRANSACTION_* in the assist interface on this car (name without prefix). */
    final Map<String, Integer> assist;
    /** Same for the "setting" (seat fans) and "body" (power level) interfaces. */
    final Map<String, Integer> setting, body;
    /** "general", "cabin" (gear) and "sensor" (speed) interfaces. */
    final Map<String, Integer> general, cabin, sensor;
    /** Callback interfaces (what the car calls on us): onCabinStateChanged, onCarBodyStateChanged. Empty when the jar has none. */
    final Map<String, Integer> callbacks;
    private final Map<String, Integer> builtIn = new HashMap<>();

    private static Codes instance;

    static synchronized Codes get() {
        if (instance == null) instance = load();
        return instance;
    }

    private Codes(String source, String error, int adapterLookup, Map<String, Integer> assist,
                  Map<String, Integer> setting, Map<String, Integer> body, Map<String, Integer> general,
                  Map<String, Integer> cabin, Map<String, Integer> sensor, Map<String, Integer> callbacks) {
        this.source = source;
        this.error = error;
        this.adapterLookup = adapterLookup;
        this.assist = assist;
        this.setting = setting;
        this.body = body;
        this.general = general;
        this.cabin = cabin;
        this.sensor = sensor;
        this.callbacks = callbacks;
        for (String[] p : AdasClient.BUILT_IN) builtIn.put(p[0], Integer.parseInt(p[1]));
        for (String[] p : AdasClient.BUILT_IN_SEAT) builtIn.put(p[0], Integer.parseInt(p[1]));
        for (String[] p : AdasClient.BUILT_IN_TRIP) builtIn.put(p[0], Integer.parseInt(p[1]));
    }

    int code(Map<String, Integer> iface, String method) {
        if ("car".equals(source)) {
            Integer v = iface.get(method);
            return v == null ? -1 : v;
        }
        Integer v = builtIn.get(method);
        return v == null ? -1 : v;
    }

    int code(String method) {
        if ("car".equals(source)) {
            Integer v = assist.get(method);
            return v == null ? -1 : v;
        }
        Integer v = builtIn.get(method);
        return v == null ? -1 : v;
    }

    int builtIn(String method) {
        Integer v = builtIn.get(method);
        return v == null ? -1 : v;
    }

    /** Interfaces read on demand, by the name the adapter hands them out under. */
    private static final String[][] MORE = {
            {"selfstudy", "Lcom/ts/lib/caradapter/selfstudy/ISelfStudyService$Stub;"},
            {"hvac", "Lcom/ts/lib/caradapter/hvac/IHvacAdapterService$Stub;"},
            {"drive_mode", "Lcom/ts/lib/caradapter/drivemode/IDriveModeService$Stub;"},
    };
    private final Map<String, Map<String, Integer>> more = new HashMap<>();

    /** Every command of one adapter interface on this car, by name; empty when the car's list can't be read (then nothing is sent). */
    synchronized Map<String, Integer> iface(String svc) {
        switch (svc) {
            case "assist": return assist;
            case "setting": return setting;
            case "body": return body;
            case "general": return general;
            case "cabin": return cabin;
            case "sensor": return sensor;
            default: break;
        }
        Map<String, Integer> m = more.get(svc);
        if (m == null) {
            m = new HashMap<>();
            if ("car".equals(source)) for (String[] x : MORE) if (x[0].equals(svc)) {
                try { m = strip(DexConsts.read(new File(JAR), x[1])); } catch (Throwable t) { Log.w(DmsClient.TAG, "codes: no " + svc + " interface: " + t); }
            }
            more.put(svc, m);
        }
        return m;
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
            Map<String, Integer> cb = new java.util.TreeMap<>();
            try { cb.putAll(strip(DexConsts.read(jar, CABIN_CB_STUB))); cb.putAll(strip(DexConsts.read(jar, BODY_CB_STUB))); }
            catch (Throwable t) { Log.w(DmsClient.TAG, "codes: no callback interfaces in this jar (events fall back to polling): " + t); }
            try { cb.putAll(strip(DexConsts.read(jar, HVAC_CB_STUB))); }   // onHvacStateChanged: "settings last used" for climate
            catch (Throwable t) { Log.w(DmsClient.TAG, "codes: no callback interfaces in this jar (events fall back to polling): " + t); }
            try { cb.putAll(strip(DexConsts.read(jar, SETTING_CB_STUB))); }   // onSettingStateChanged: "settings last used" for seat heating
            catch (Throwable t) { Log.w(DmsClient.TAG, "codes: no setting callback in this jar: " + t); }
            try { cb.putAll(strip(DexConsts.read(jar, ASSIST_CB_STUB))); }    // onCarAssistStateChanged: the Car probe's digital key events
            catch (Throwable t) { Log.w(DmsClient.TAG, "codes: no assist callback in this jar: " + t); }
            return new Codes("car", null, look, a, st, bo, ge, ca, se, cb);
        } catch (Throwable e) {
            Log.w(DmsClient.TAG, "codes: can't read the car's list, using built-in numbers: " + e);
            return new Codes("built-in", String.valueOf(e), 2, new HashMap<>(), new HashMap<>(), new HashMap<>(),
                    new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>());
        }
    }

    /** Every command of one binder interface defined inside another app on this car, by name; empty when that app or its list can't be read. */
    static Map<String, Integer> inPackage(android.content.Context c, String pkg, String stub) {
        try { return strip(DexConsts.read(new File(c.getPackageManager().getApplicationInfo(pkg, 0).sourceDir), stub)); }
        catch (Throwable t) { Log.w(DmsClient.TAG, "codes: no command list in " + pkg + ": " + t); return new java.util.TreeMap<>(); }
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
