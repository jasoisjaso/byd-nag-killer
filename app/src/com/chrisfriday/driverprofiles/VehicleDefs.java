package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.util.DisplayMetrics;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.VehicleDef;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Which car this is, as data. The definitions are the files in the app's assets (vehicles/*.json) and, for a model nobody has
 * added to the app yet, any in /sdcard/DriverProfiles/vehicles/ (a file there replaces the bundled one with the same id). A file that
 * does not validate is ignored and logged. The model code is what the car answers to body.getAutoType, or the factory property
 * persist.sys.AutoType when the connected car does not answer that call. Until the code has been read nothing is hidden (the same as before definitions);
 * a code no file lists uses {@code unknown}, which offers only what was proven on the original car.
 */
final class VehicleDefs {
    private VehicleDefs() {}

    static final String EXTRA_DIR = "/sdcard/DriverProfiles/vehicles";

    private static List<VehicleDef> all;
    private static int code = -1;          // the model code once read, else -1
    private static VehicleDef chosen;
    private static long lastTry;

    static synchronized List<VehicleDef> all(Context c) {
        if (all != null) return all;
        List<VehicleDef> out = new ArrayList<>();
        try {
            String[] names = c.getAssets().list("vehicles");
            if (names != null) for (String n : names) if (n.endsWith(".json")) add(out, "assets " + n, read(c.getAssets().open("vehicles/" + n)));
        } catch (Exception e) { Log.w(Cars.TAG, "vehicle definitions not read: " + e); }
        File[] extra = new File(EXTRA_DIR).listFiles((d, n) -> n.endsWith(".json"));
        if (extra != null) for (File f : extra) {
            try (InputStream in = new java.io.FileInputStream(f)) { add(out, f.getPath(), read(in)); } catch (Exception e) { Log.w(Cars.TAG, "vehicle file " + f + " not read: " + e); }
        }
        all = out;
        return out;
    }

    private static void add(List<VehicleDef> out, String where, String json) {
        try {
            VehicleDef d = VehicleDef.parse(json);
            List<String> bad = d.validate();
            if (!bad.isEmpty()) { Log.w(Cars.TAG, "vehicle definition " + where + " ignored: " + bad); return; }
            for (int i = 0; i < out.size(); i++) if (out.get(i).id.equals(d.id)) { out.remove(i); break; }   // a file on the storage replaces the bundled one
            out.add(d);
        } catch (RuntimeException e) { Log.w(Cars.TAG, "vehicle definition " + where + " ignored: " + e); }
    }

    private static String read(InputStream in) throws java.io.IOException {
        try (InputStream i = in; ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192]; int n; while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }

    /** The car's model code, or -1 when it cannot be read yet. Asks the car at most every 3 s until it has an answer. */
    static int readCode(AdasClient a) {
        if (a == null || !a.isReady()) return -1;   // wait for the car's own answer; nothing is hidden meanwhile
        int v = a.raw("body", "getAutoType");
        if (v > 0 && v != Integer.MIN_VALUE) return v;
        try {
            java.lang.reflect.Method get = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            String p = (String) get.invoke(null, "persist.sys.AutoType", "");
            if (p != null && p.matches("\\d{1,5}") && Integer.parseInt(p) > 0) return Integer.parseInt(p);
        } catch (Exception | LinkageError ignored) { }
        return -1;
    }

    /** The definition for this car, or null while the model code has not been read (then nothing is hidden). */
    static synchronized VehicleDef current(Context c) {
        if (chosen != null) return chosen;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastTry < 3000) return null;
        lastTry = now;
        int v = readCode(Cars.link.car);
        if (v <= 0) return null;
        chosen = VehicleDef.pick(all(c), v);
        code = v;
        Log.w(Cars.TAG, "vehicle: model code " + v + " uses definition '" + (chosen == null ? "none" : chosen.id) + "'");
        return chosen;
    }

    /** A definition by its id, or null. */
    static VehicleDef byId(Context c, String id) {
        for (VehicleDef d : all(c)) if (d.id.equals(id)) return d;
        return null;
    }

    /** The definition whose validated settings other cars may choose to use (the car they were proven on). */
    static final String REFERENCE = "sealion7-premium-au";


    /** True when the car's model code was read and no file lists it (the driver is told, and offered the Car report). */
    static boolean unknownCar(Context c) {
        VehicleDef d = current(c);
        return d != null && d.id.equals(VehicleDef.UNKNOWN);
    }

    /** For the scenarios' dump: the definition in use, the model code and whether this display is one the definition was laid out for. */
    static java.util.Map<String, Object> describe(Context c) {
        VehicleDef d = current(c);
        DisplayMetrics m = new DisplayMetrics();   // the whole panel, not the app area (which is less the navigation bar)
        ((android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        java.util.Map<String, Object> o = new java.util.LinkedHashMap<>();
        o.put("id", d == null ? "unread" : d.id);
        o.put("code", code);
        o.put("settings", d == null ? -1 : d.settings.size());
        o.put("screen", d == null ? "unread" : d.screenFor(m.widthPixels, m.heightPixels, m.densityDpi) == null ? "unlisted" : "listed");
        o.put("size", m.widthPixels + "x" + m.heightPixels + "@" + m.densityDpi);
        return o;
    }

    /** Test hook: forget what was read (after the scenarios change the model code). */
    static synchronized void forget() { chosen = null; code = -1; lastTry = 0; all = null; }

    static boolean has(Context c, Setting s) {
        VehicleDef d = current(c);
        return d == null || d.has(s);
    }
}
