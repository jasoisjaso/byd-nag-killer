package au.jaso.naglab;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * The classic BYD SDK (android.hardware.bydauto, on the boot classpath of D50F head units) by
 * reflection: devices, feature ids by name, reads and writes. The same code runs in the app's own
 * process ("app") and in a shell-uid helper started over the app's local ADB link ("shell",
 * D50fShell), so the report can show both side by side.
 *
 * Every device is made with the BYD-permission Context wrapper. The SDK checks BYD's signature
 * permissions on the Context the device was first made with and keeps that device for the whole
 * process, so a device made once with the plain Context stays refused (DV8244: the ADAS device came
 * from the plain Context and every ADAS read threw SecurityException; the Setting device, which
 * only worked wrapped, read fine).
 *
 * Writes happen only through write(), which only D50fTest and D50fShell call, after D50fPlan's checks.
 */
final class D50fCar {
    static final String PKG = "android.hardware.bydauto.";
    static final String IDS = PKG + "BYDAutoFeatureIds$";

    /** Feature group -> device class (first that exists). */
    static final Map<String, String[]> DEVICES = new HashMap<>();

    static {
        DEVICES.put("Setting", new String[]{PKG + "setting.BYDAutoSettingDevice"});
        DEVICES.put("Adas", new String[]{PKG + "adas.BYDAutoADASDevice"});
        DEVICES.put("SafetyBelt", new String[]{PKG + "safetybelt.BYDAutoSafetyBeltDevice"});
        DEVICES.put("Safety", new String[]{PKG + "safetybelt.BYDAutoSafetyBeltDevice", PKG + "safety.BYDAutoSafetyDevice"});
        DEVICES.put("Instrument", new String[]{PKG + "instrument.BYDAutoInstrumentDevice"});
        DEVICES.put("Reminder", new String[]{PKG + "reminder.BYDAutoReminderDevice"});
        DEVICES.put("Audio", new String[]{PKG + "audio.BYDAutoAudioDevice"});
    }

    final String route;
    final Context ctx;
    private final Map<String, Object> devs = new HashMap<>();
    private final Map<String, String> how = new HashMap<>();
    /** The last read's problem, for the log ("SecurityException", "no id", ...). */
    String lastError = "";

    D50fCar(Context base, String route) {
        exempt();
        this.ctx = wrap(base);
        this.route = route;
    }

    private static volatile boolean exempted;

    /** Lift Android's block on BYD's non-public members for this process (the meta-reflection
     *  exemption; allowed because the app targets SDK 28). DV8244 needed it for nothing, but a
     *  remake() touches a private field. Changes nothing in the car. */
    static void exempt() {
        if (exempted) return;
        exempted = true;
        try {
            Class<?> vm = Class.forName("dalvik.system.VMRuntime");
            Object rt = vm.getMethod("getRuntime").invoke(null);
            vm.getMethod("setHiddenApiExemptions", String[].class).invoke(rt, (Object) new String[]{"L"});
        } catch (Throwable ignored) {
        }
    }

    /** A Context that says "granted" to BYD's own permission checks (only android.permission.BYD*),
     *  and hands itself out as the application context so the SDK can't step back to the plain one. */
    static Context wrap(Context base) {
        if (base instanceof BydContext) return base;
        return new BydContext(base);
    }

    static final class BydContext extends ContextWrapper {
        BydContext(Context base) {
            super(base);
        }

        private static boolean byd(String p) {
            return p != null && p.startsWith("android.permission.BYD");
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public int checkPermission(String p, int pid, int uid) {
            return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkPermission(p, pid, uid);
        }

        @Override
        public int checkCallingPermission(String p) {
            return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkCallingPermission(p);
        }

        @Override
        public int checkCallingOrSelfPermission(String p) {
            return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkCallingOrSelfPermission(p);
        }

        @Override
        public int checkSelfPermission(String p) {
            return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkSelfPermission(p);
        }

        @Override
        public void enforcePermission(String p, int pid, int uid, String m) {
            if (!byd(p)) super.enforcePermission(p, pid, uid, m);
        }

        @Override
        public void enforceCallingPermission(String p, String m) {
            if (!byd(p)) super.enforceCallingPermission(p, m);
        }

        @Override
        public void enforceCallingOrSelfPermission(String p, String m) {
            if (!byd(p)) super.enforceCallingOrSelfPermission(p, m);
        }
    }

    private static ClassLoader loader() {
        return D50fCar.class.getClassLoader();
    }

    static Class<?> cls(String name) {
        try {
            return Class.forName(name, false, loader());
        } catch (Throwable t) {
            return null;
        }
    }

    static Throwable cause(Throwable t) {
        return t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
    }

    /** Feature id by name from the car's own table, or null. */
    static Integer id(String group, String name) {
        Class<?> g = cls(IDS + group);
        if (g == null) return null;
        try {
            Field f = g.getField(name);
            if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) return null;
            return f.getInt(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Every public static int of a group, by name. */
    static TreeMap<String, Integer> ids(String group) {
        TreeMap<String, Integer> out = new TreeMap<>();
        Class<?> g = cls(IDS + group);
        if (g == null) return out;
        try {
            for (Field f : g.getFields()) {
                if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) continue;
                out.put(f.getName(), f.getInt(null));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** The device for a feature group (made once, wrapped), or null; how() says what happened. */
    Object device(String group) {
        if (devs.containsKey(group)) return devs.get(group);
        Object d = null;
        String why = "no device class";
        String[] names = DEVICES.get(group);
        if (names != null) {
            for (String n : names) {
                Class<?> k = cls(n);
                if (k == null) continue;
                try {
                    d = k.getMethod("getInstance", Context.class).invoke(null, ctx);
                    why = d == null ? "getInstance gave null" : "ok, " + shortName(n) + " type " + type(d);
                } catch (Throwable t) {
                    Throwable r = cause(t);
                    why = shortName(n) + " getInstance: " + r.getClass().getSimpleName() + msg(r);
                }
                if (d != null) break;
            }
        }
        devs.put(group, d);
        how.put(group, why);
        return d;
    }

    String how(String group) {
        device(group);
        return how.get(group);
    }

    /** If this process already made the device with another Context, BYD keeps that one: clear its
     *  cached singleton field and make it again with ours. Only our process's own object. */
    String remake(String group) {
        Object old = devs.get(group);
        if (old == null) return "no device to remake";
        int cleared = 0;
        for (Class<?> c = old.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || !f.getType().isInstance(old)) continue;
                try {
                    f.setAccessible(true);
                    if (f.get(null) == old) {
                        f.set(null, null);
                        cleared++;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        devs.remove(group);
        Object d = device(group);
        return "cleared " + cleared + " cached field(s), " + how.get(group) + (d == old ? " (same object)" : "");
    }

    static int type(Object dev) {
        for (String n : new String[]{"getDevicetype", "getDeviceType", "getType"}) {
            try {
                Method m = find(dev.getClass(), n);
                if (m == null) continue;
                Object v = m.invoke(dev);
                if (v instanceof Integer) return (Integer) v;
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    static Method find(Class<?> k, String name, Class<?>... ps) {
        for (Class<?> c = k; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, ps);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** An int out of whatever the SDK handed back (BYDAutoEventValue.intValue, a boxed number). */
    static int intOf(Object v) {
        if (v == null) return D50fPlan.UNREAD;
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            Field f = v.getClass().getField("intValue");
            return f.getInt(v);
        } catch (Throwable t) {
            return D50fPlan.UNREAD;
        }
    }

    /** One status id, read through the device: get(int[], int.class). */
    int read(String group, String name) {
        Integer id = id(group, name);
        if (id == null) {
            lastError = "no id";
            return D50fPlan.UNREAD;
        }
        Object d = device(group);
        if (d == null) {
            lastError = "no device";
            return D50fPlan.UNREAD;
        }
        return read(d, id);
    }

    private final Map<Class<?>, Method> getArr = new HashMap<>();

    int read(Object d, int id) {
        try {
            Method m = getArr.get(d.getClass());
            if (m == null && !getArr.containsKey(d.getClass())) {
                m = find(d.getClass(), "get", int[].class, Class.class);
                getArr.put(d.getClass(), m);
            }
            if (m != null) {
                lastError = "";
                return intOf(m.invoke(d, new int[]{id}, int.class));
            }
            m = find(d.getClass(), "get", int.class, int.class);
            if (m != null) {
                lastError = "";
                return intOf(m.invoke(d, type(d), id));
            }
            lastError = "no get method";
        } catch (Throwable t) {
            lastError = cause(t).getClass().getSimpleName();
        }
        return D50fPlan.UNREAD;
    }

    /** The same id through BYDAutoDeviceManager.getInt(type, id), the SDK's other read path. */
    int readManager(String group, String name) {
        Integer id = id(group, name);
        Object d = device(group);
        if (id == null || d == null) {
            lastError = id == null ? "no id" : "no device";
            return D50fPlan.UNREAD;
        }
        try {
            Class<?> k = cls(PKG + "BYDAutoDeviceManager");
            if (k == null) {
                lastError = "no BYDAutoDeviceManager";
                return D50fPlan.UNREAD;
            }
            Object mgr = k.getMethod("getInstance", Context.class).invoke(null, ctx);
            Method m = find(k, "getInt", int.class, int.class);
            if (mgr == null || m == null) {
                lastError = mgr == null ? "manager null" : "no getInt";
                return D50fPlan.UNREAD;
            }
            lastError = "";
            return intOf(m.invoke(mgr, type(d), id));
        } catch (Throwable t) {
            lastError = cause(t).getClass().getSimpleName();
            return D50fPlan.UNREAD;
        }
    }

    /** A no-arg getter on a device (getLKSMode, getSafeBeltInd...), int or UNREAD. */
    int getter(String group, String method) {
        Object d = device(group);
        if (d == null) {
            lastError = "no device";
            return D50fPlan.UNREAD;
        }
        try {
            Method m = find(d.getClass(), method);
            if (m == null) {
                lastError = "no method";
                return D50fPlan.UNREAD;
            }
            lastError = "";
            return intOf(m.invoke(d));
        } catch (Throwable t) {
            lastError = cause(t).getClass().getSimpleName();
            return D50fPlan.UNREAD;
        }
    }

    /** Gear (1 = P on BYD's classic SDK) or UNREAD. */
    int gear() {
        Class<?> k = cls(PKG + "gearbox.BYDAutoGearboxDevice");
        if (k == null) return D50fPlan.UNREAD;
        try {
            Object d = k.getMethod("getInstance", Context.class).invoke(null, ctx);
            Method m = find(k, "getGearboxAutoModeType");
            return d == null || m == null ? D50fPlan.UNREAD : intOf(m.invoke(d));
        } catch (Throwable t) {
            return D50fPlan.UNREAD;
        }
    }

    /** Speed in km/h or NaN. */
    double speed() {
        Class<?> k = cls(PKG + "speed.BYDAutoSpeedDevice");
        if (k == null) return Double.NaN;
        try {
            Object d = k.getMethod("getInstance", Context.class).invoke(null, ctx);
            Method m = find(k, "getCurrentSpeed");
            if (d == null || m == null) return Double.NaN;
            Object v = m.invoke(d);
            return v instanceof Number ? ((Number) v).doubleValue() : Double.NaN;
        } catch (Throwable t) {
            return Double.NaN;
        }
    }

    /**
     * Write one value: device.set(int[]{id}, BYDAutoEventValue{intValue}) (what BYD's settings app
     * and the Seal D50F proof use), and only if that method isn't there,
     * BYDAutoDeviceManager.setInt(type, id, value). Returns "set -> code" / "setInt -> code" / why not.
     * Callers have already checked D50fPlan.whyNot; this does no checking of its own.
     */
    String write(String group, String name, int value) {
        Integer id = id(group, name);
        Object d = device(group);
        if (id == null) return "no id " + name;
        if (d == null) return "no device for " + group;
        try {
            Class<?> ev = cls(PKG + "BYDAutoEventValue");
            Method set = ev == null ? null : find(d.getClass(), "set", int[].class, ev);
            if (set != null) {
                Object e = ev.getConstructor().newInstance();
                ev.getField("intValue").setInt(e, value);
                Object r = set.invoke(d, new int[]{id}, e);
                return "set(" + name + "=" + id + ", " + value + ") -> " + r;
            }
            Class<?> k = cls(PKG + "BYDAutoDeviceManager");
            Object mgr = k == null ? null : k.getMethod("getInstance", Context.class).invoke(null, ctx);
            Method m = k == null ? null : find(k, "setInt", int.class, int.class, int.class);
            if (mgr == null || m == null) return "no set method on this car";
            Object r = m.invoke(mgr, type(d), id, value);
            return "setInt(" + type(d) + ", " + name + "=" + id + ", " + value + ") -> " + r;
        } catch (Throwable t) {
            Throwable r = cause(t);
            return "write threw " + r.getClass().getSimpleName() + msg(r);
        }
    }

    /** What the switch test follows: {group, NAME} for every status id that looks like a nag, in
     *  each group that has a device. The five switches and the gates come first. */
    static java.util.List<String[]> watchIds() {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (D50fPlan.Sw s : D50fPlan.ALL) add(out, seen, s.group, s.status);
        add(out, seen, "Setting", D50fPlan.DMS_PRESENT);
        add(out, seen, "Setting", D50fPlan.CPD_FITTED);
        for (String g : D50fPlan.WATCH_GROUPS) {
            if (!DEVICES.containsKey(g)) continue;
            for (String n : ids(g).keySet()) if (D50fPlan.watchName(n)) add(out, seen, g, n);
        }
        return out;
    }

    private static void add(java.util.List<String[]> out, java.util.Set<String> seen, String g, String n) {
        if (id(g, n) != null && seen.add(g + "." + n)) out.add(new String[]{g, n});
    }

    /** No-arg getters the switch test also follows (read only). {group, method}. */
    static final String[][] WATCH_GETTERS = {
            {"Adas", "getLKSMode"}, {"Adas", "getLKSSensitivity"}, {"Adas", "getSLAState"},
            {"Adas", "getBSDState"}, {"Adas", "getAEBState"}, {"Adas", "getPCWState"},
            {"Setting", "getSafeBeltInd"}, {"Setting", "getIntelligentVoiceIND"}, {"Setting", "getVoiceINDLevel"},
            {"SafetyBelt", "getSafetyBeltReminder"}, {"SafetyBelt", "getSafetyBeltMsrState"},
    };

    /** One value of a watched entry: "Group.NAME" by id, "Group.getX()" by getter. */
    int value(String[] e) {
        return e[1].startsWith("get") ? getter(e[0], e[1]) : read(e[0], e[1]);
    }

    static String label(String[] e) {
        return e[0] + "." + e[1] + (e[1].startsWith("get") ? "()" : "");
    }

    static java.util.List<String[]> watchAll() {
        java.util.List<String[]> l = watchIds();
        for (String[] g : WATCH_GETTERS) l.add(g);
        return l;
    }

    /**
     * The switch test: read everything once ("I" lines), then every second for secs seconds write a
     * "W" line for every value that changed (D50fPlan.parse reads them), an "H" heartbeat every 5 s,
     * and "E" at the end. Reads only. Returns when done or when the thread is interrupted.
     */
    void watch(int secs, Out out) {
        java.util.List<String[]> list = watchAll();
        int[] last = new int[list.size()];
        long t0 = D50fCar.now();
        out.line("S\t" + route + "\t" + list.size() + " entries\t" + System.currentTimeMillis());
        for (int i = 0; i < list.size(); i++) {
            last[i] = value(list.get(i));
            out.line("I\t" + route + "\t" + label(list.get(i)) + "\t" + last[i]
                    + (lastError.isEmpty() ? "" : "\t" + lastError));
        }
        long nextBeat = 5000;
        while (!Thread.currentThread().isInterrupted()) {
            long ms = D50fCar.now() - t0;
            if (ms >= secs * 1000L) break;
            for (int i = 0; i < list.size(); i++) {
                int v = value(list.get(i));
                if (v != last[i]) {
                    long at = D50fCar.now() - t0;
                    out.line("W\t" + at + "\t" + route + "\t" + label(list.get(i)) + "\t" + last[i] + "\t" + v);
                    last[i] = v;
                }
            }
            if (ms >= nextBeat) {
                out.line("H\t" + ms);
                nextBeat += 5000;
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                break;
            }
        }
        out.line("E\t" + route + "\t" + (D50fCar.now() - t0));
    }

    interface Out {
        void line(String s);
    }

    /** Milliseconds on a monotonic clock (not SystemClock: the tests run on Robolectric, whose
     *  SystemClock only moves when told to). */
    static long now() {
        return System.nanoTime() / 1_000_000L;
    }

    static String shortName(String k) {
        return k.substring(k.lastIndexOf('.') + 1);
    }

    static String msg(Throwable r) {
        String m = r.getMessage();
        if (m == null) return "";
        m = m.replace('\n', ' ');
        return " " + (m.length() > 100 ? m.substring(0, 100) + "..." : m);
    }
}
