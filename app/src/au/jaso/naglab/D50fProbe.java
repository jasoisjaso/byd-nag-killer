package au.jaso.naglab;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Read-only diagnostic probe for BYD head units that are NOT the Sealion 7 family: the D50F / trinket
 * / Android 13 cars (Sealion 5, 2026 Seal, Atto 3 Evo), which carry BYD's classic
 * android.hardware.bydauto SDK on the boot classpath instead of the TS CarAdapterService.
 *
 * It lists what the car exposes and reads the current value of each known ADAS/DMS/CPD/safety switch.
 * It NEVER writes, binds a service, or calls anything that could change the car (see SKIP). Its whole
 * output goes into the car report so a tester can send it back. Nothing here acts on the car.
 *
 * Why reflection: on this platform the BYD classes live on the boot classpath, so they load, but their
 * feature-id constants are hidden API on API 33. The probe records whether a hidden-api exemption is
 * needed and whether it helps, so we learn what a real build would have to do before any write feature.
 */
final class D50fProbe {
    private D50fProbe() {
    }

    /** Device classes we want to inspect (read-only). */
    private static final String[] DEVICE_CLASSES = {
            "android.hardware.bydauto.setting.BYDAutoSettingDevice",
            "android.hardware.bydauto.adas.BYDAutoADASDevice",
            "android.hardware.bydauto.safetybelt.BYDAutoSafetyBeltDevice",
            "android.hardware.bydauto.instrument.BYDAutoInstrumentDevice",
    };

    /** Other classes we only check for presence. */
    private static final String[] CORE_CLASSES = {
            "android.hardware.BYDAutoManager",
            "android.hardware.bydauto.BYDAutoDeviceManager",
            "android.hardware.bydauto.BYDAutoFeatureIds",
            "android.hardware.bydauto.BYDAutoEventValue",
            "android.hardware.bydauto.AbsBYDAutoDevice",
            "android.hardware.bydauto.speed.BYDAutoSpeedDevice",
            "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice",
            "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice",
    };

    /** Feature-id group names of interest inside BYDAutoFeatureIds. */
    private static final Pattern WANT_ID = Pattern.compile("(?i)"
            + "DMS|FATIGUE|DISTRACT|ATTENTION|DROWS|DDAW|ADDW"
            + "|CPD|CHILD|LIFE"
            + "|ELKA|ELK|LKS|LKA|LDW|LDP|LANE"
            + "|SLW|ISLA|ISLC|TSR|SPEED_?LIMIT|OVERSPEED"
            + "|FCTB|FCTA|AEB"
            + "|BELT|REMIND|VOICE|BROADCAST|CHIME|BUZZ");

    /** Never call a method whose name matches this: writes and anything with a side effect. */
    private static final Pattern SKIP = Pattern.compile("(?i)"
            + "^set|reset|clear|start|stop|open|close|request|send|update|upgrade|ota|coding|code"
            + "|calib|factory|register|unregister|listen|test|enter|exit|trigger|save|write|delete"
            + "|init|connect|bind|apply|cmd|exec|destroy|release|remove|add|put|enable|disable");

    /** True when this car looks like a D50F-style classic-SDK head unit (not the Sealion 7 family). */
    static boolean looksLikeClassicSdk() {
        String model = Build.MODEL == null ? "" : Build.MODEL.trim().toUpperCase(Locale.ROOT);
        if (model.startsWith("D50F")) return true;
        // Fallback: the TS stack is absent but the classic SDK class loads.
        if (CarFamily.known(Build.PRODUCT, Build.VERSION.SDK_INT)) return false;
        return classPresent("android.hardware.bydauto.AbsBYDAutoDevice");
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, D50fProbe.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Builds the probe text. Read-only, best-effort, every step guarded. Never throws. */
    static String run(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("Sealion 5 / D50F probe (read only, nothing on the car was changed):\n");
        sb.append("  model ").append(Build.MODEL).append(", product ").append(Build.PRODUCT)
                .append(", API ").append(Build.VERSION.SDK_INT).append('\n');

        hiddenApi(sb);
        classes(sb);
        reads(c, sb);
        return sb.toString();
    }

    /** The long lists (ids, methods, permissions, BYD apps): after the rest of the report, so the
     *  readings stay inside the collector's size limit (DV8244 was cut at 96 KB). */
    static String runRest(Context c) {
        StringBuilder sb = new StringBuilder("\nSealion 5 / D50F lists:\n");
        featureIds(sb);
        bydApps(c, sb);
        permissions(c, sb);
        methods(sb);
        return sb.toString();
    }

    /** Feature groups each device class reads from (BYDAutoFeatureIds$Group). */
    private static final String[][] DEVICE_GROUPS = {
            {"android.hardware.bydauto.setting.BYDAutoSettingDevice", "Setting"},
            {"android.hardware.bydauto.adas.BYDAutoADASDevice", "Adas"},
            {"android.hardware.bydauto.safetybelt.BYDAutoSafetyBeltDevice", "SafetyBelt"},
            {"android.hardware.bydauto.instrument.BYDAutoInstrumentDevice", "Instrument"},
    };

    /** A Context that says "granted" for BYD's own permissions: the classic SDK checks them on the
     *  caller's Context before it hands out a device. Only affects this app's own checks. */
    static Context bydContext(Context base) {
        return new android.content.ContextWrapper(base) {
            private boolean byd(String p) {
                return p != null && p.startsWith("android.permission.BYD");
            }

            @Override
            public int checkPermission(String p, int pid, int uid) {
                return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkPermission(p, pid, uid);
            }

            @Override
            public int checkSelfPermission(String p) {
                return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkSelfPermission(p);
            }

            @Override
            public int checkCallingOrSelfPermission(String p) {
                return byd(p) ? PackageManager.PERMISSION_GRANTED : super.checkCallingOrSelfPermission(p);
            }

            @Override
            public void enforceCallingOrSelfPermission(String p, String m) {
                if (!byd(p)) super.enforceCallingOrSelfPermission(p, m);
            }

            @Override
            public void enforcePermission(String p, int pid, int uid, String m) {
                if (!byd(p)) super.enforcePermission(p, pid, uid, m);
            }

            @Override
            public Context getApplicationContext() {
                return this;
            }
        };
    }

    /** The device singleton, plain context first, then the permission wrapper. {device, how}. */
    static Object[] device(Context c, String cls) {
        Class<?> k;
        try {
            k = Class.forName(cls, false, D50fProbe.class.getClassLoader());
        } catch (Throwable t) {
            return new Object[]{null, "class missing"};
        }
        // Wrapped only. BYD's SDK keeps the first device it made in this process, with the Context
        // it was made with: in DV8244 the plain one was tried first, the ADAS device took it, and
        // every ADAS read after that threw SecurityException.
        try {
            Object d = k.getMethod("getInstance", Context.class).invoke(null, D50fCar.wrap(c));
            if (d != null) return new Object[]{d, "wrapped context"};
            return new Object[]{null, "wrapped: null"};
        } catch (Throwable t) {
            Throwable r = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            return new Object[]{null, "wrapped: " + r.getClass().getSimpleName()
                    + (r.getMessage() == null ? "" : " " + clip(r.getMessage()))};
        }
    }

    private static String clip(String s) {
        s = s.replace('\n', ' ');
        return s.length() > 120 ? s.substring(0, 120) + "..." : s;
    }

    /** One status id read through the device: get(int[], Class) then get(int, int). Raw value or why not. */
    static String readId(Object dev, int type, int id) {
        try {
            Method m = findMethod(dev.getClass(), "get", int[].class, Class.class);
            if (m != null) {
                Object v = m.invoke(dev, new int[]{id}, int.class);
                return "get[]=" + flat(v);
            }
        } catch (Throwable t) {
            return "get[] " + cause(t);
        }
        try {
            Method m = findMethod(dev.getClass(), "get", int.class, int.class);
            if (m != null) return "get=" + flat(m.invoke(dev, type, id));
        } catch (Throwable t) {
            return "get " + cause(t);
        }
        return "no get method";
    }

    private static String cause(Throwable t) {
        Throwable r = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        return r.getClass().getSimpleName();
    }

    static Method findMethod(Class<?> k, String name, Class<?>... ps) {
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

    private static String flat(Object v) {
        if (v == null) return "null";
        if (v instanceof int[]) return java.util.Arrays.toString((int[]) v);
        if (v instanceof double[]) return java.util.Arrays.toString((double[]) v);
        if (v instanceof Object[]) return java.util.Arrays.toString((Object[]) v);
        // BYDAutoEventValue or similar: its public int / double fields
        if (!(v instanceof Number) && !(v instanceof String) && !(v instanceof Boolean)) {
            StringBuilder sb = new StringBuilder(shortName(v.getClass().getName())).append('{');
            for (Field f : v.getClass().getFields()) {
                try {
                    Object x = f.get(v);
                    if (x instanceof Number) sb.append(f.getName()).append('=').append(x).append(' ');
                    else if (x instanceof int[]) sb.append(f.getName()).append('=').append(java.util.Arrays.toString((int[]) x)).append(' ');
                } catch (Throwable ignored) {
                }
            }
            return sb.toString().trim() + "}";
        }
        return String.valueOf(v);
    }

    /** The device type number (getDevicetype / getType), or -1. */
    static int devType(Object dev) {
        for (String n : new String[]{"getDevicetype", "getDeviceType", "getType"}) {
            Method m = findMethod(dev.getClass(), n);
            if (m == null) continue;
            try {
                Object v = m.invoke(dev);
                if (v instanceof Integer) return (Integer) v;
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    /** Status ids (names not ending _SET) of a feature group that match the nags. */
    static TreeMap<String, Integer> statusIds(String group) {
        TreeMap<String, Integer> out = new TreeMap<>();
        try {
            Class<?> g = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds$" + group,
                    false, D50fProbe.class.getClassLoader());
            for (Field f : g.getFields()) {
                if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) continue;
                String n = f.getName();
                if (n.endsWith("_SET") || n.contains("_SET_") || !WANT_ID.matcher(n).find()) continue;
                out.put(n, f.getInt(null));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Read every matching status id and every safe no-arg getter on each device. Reads only. */
    private static void reads(Context c, StringBuilder sb) {
        sb.append("  readings (raw, nothing written):\n");
        for (String[] dg : DEVICE_GROUPS) {
            Object[] d = device(c, dg[0]);
            sb.append("    ").append(shortName(dg[0])).append(": ").append(d[1]);
            if (d[0] == null) {
                sb.append('\n');
                continue;
            }
            int type = devType(d[0]);
            sb.append(", type ").append(type).append('\n');
            TreeMap<String, Integer> ids = statusIds(dg[1]);
            int n = 0;
            for (java.util.Map.Entry<String, Integer> e : ids.entrySet()) {
                if (n++ >= 80) break;
                sb.append("      ").append(dg[1]).append('.').append(e.getKey()).append(" (").append(e.getValue())
                        .append(") ").append(readId(d[0], type, e.getValue())).append('\n');
            }
            int g = 0;
            for (Method m : d[0].getClass().getMethods()) {
                String mn = m.getName();
                if (m.getParameterTypes().length != 0 || SKIP.matcher(mn).find()) continue;
                if (!(mn.startsWith("get") || mn.startsWith("is") || mn.startsWith("has"))) continue;
                if (!WANT_ID.matcher(mn).find()) continue;
                Class<?> r = m.getReturnType();
                if (!(r.isPrimitive() || r == String.class) || r == void.class) continue;
                if (g++ >= 60) break;
                String v;
                try {
                    v = flat(m.invoke(d[0]));
                } catch (Throwable t) {
                    v = cause(t);
                }
                sb.append("      ").append(mn).append("() = ").append(v).append('\n');
            }
        }
    }

    /** Does reading a hidden feature-id field need an exemption, and does ours lift it? */
    private static void hiddenApi(StringBuilder sb) {
        sb.append("  hidden API:\n");
        sb.append("    before exemption: ").append(tryGetDmsField()).append('\n');
        boolean lifted = exempt();
        sb.append("    setHiddenApiExemptions(L): ").append(lifted ? "ok" : "failed").append('\n');
        sb.append("    after exemption:  ").append(tryGetDmsField()).append('\n');
    }

    /** One known hidden field; ok = reachable, else the exception class name. */
    private static String tryGetDmsField() {
        try {
            Class<?> ids = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds$Setting",
                    false, D50fProbe.class.getClassLoader());
            Field f = ids.getField("SETTING_DMS_CONFIG_MODE");
            return "ok (=" + f.getInt(null) + ")";
        } catch (Throwable t) {
            return t.getClass().getSimpleName();
        }
    }

    /** Lift the hidden-api block for this process via the meta-reflection exemption. targetSdk 28
     *  means Android still allows it (blocked only from targetSdk R). Read-only effect: it only
     *  makes fields readable; it writes nothing to the car. */
    private static boolean exempt() {
        try {
            Class<?> vm = Class.forName("dalvik.system.VMRuntime");
            Object runtime = vm.getMethod("getRuntime").invoke(null);
            vm.getMethod("setHiddenApiExemptions", String[].class)
                    .invoke(runtime, (Object) new String[]{"L"});
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void classes(StringBuilder sb) {
        sb.append("  classes:\n");
        for (String k : CORE_CLASSES) sb.append("    ").append(shortName(k)).append(' ')
                .append(classPresent(k) ? "yes" : "no").append('\n');
        for (String k : DEVICE_CLASSES) sb.append("    ").append(shortName(k)).append(' ')
                .append(classPresent(k) ? "yes" : "no").append('\n');
    }

    private static String shortName(String k) {
        return k.substring(k.lastIndexOf('.') + 1);
    }

    /** Dump the feature-id constants whose names look relevant. Read-only. */
    private static void featureIds(StringBuilder sb) {
        sb.append("  feature ids (BYDAutoFeatureIds, names matching the nags):\n");
        Class<?> root;
        try {
            root = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds",
                    false, D50fProbe.class.getClassLoader());
        } catch (Throwable t) {
            sb.append("    not present (").append(t.getClass().getSimpleName()).append(")\n");
            return;
        }
        Class<?>[] groups = new Class<?>[0];
        try {
            groups = root.getDeclaredClasses();
        } catch (Throwable ignored) {
        }
        TreeMap<String, Integer> hit = new TreeMap<>();
        int total = 0;
        for (Class<?> g : groups) {
            String gn = shortName(g.getName());
            Field[] fs;
            try {
                fs = g.getFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fs) {
                if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) continue;
                total++;
                if (!WANT_ID.matcher(f.getName()).find()) continue;
                try {
                    hit.put(gn + "." + f.getName(), f.getInt(null));
                } catch (Throwable ignored) {
                }
            }
        }
        sb.append("    groups ").append(groups.length).append(", int fields ").append(total)
                .append(", matched ").append(hit.size()).append('\n');
        for (java.util.Map.Entry<String, Integer> e : hit.entrySet()) {
            sb.append("    ").append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
        }
    }

    /** List the public methods and public static int constants of each device class. Read-only
     *  (reflection on the Class object; no instance is created, nothing is invoked). */
    private static void methods(StringBuilder sb) {
        for (String k : DEVICE_CLASSES) {
            Class<?> cl;
            try {
                cl = Class.forName(k, false, D50fProbe.class.getClassLoader());
            } catch (Throwable t) {
                continue;
            }
            sb.append("  ").append(shortName(k)).append(" methods:\n");
            List<String> names = new ArrayList<>();
            try {
                for (Method m : cl.getDeclaredMethods()) {
                    if (!Modifier.isPublic(m.getModifiers())) continue;
                    StringBuilder sig = new StringBuilder(m.getName()).append('(');
                    Class<?>[] ps = m.getParameterTypes();
                    for (int i = 0; i < ps.length; i++) sig.append(i == 0 ? "" : ",").append(shortName(ps[i].getName()));
                    sig.append(')').append(shortName(m.getReturnType().getName()));
                    names.add(sig.toString());
                }
            } catch (Throwable ignored) {
            }
            java.util.Collections.sort(names);
            for (String n : names) sb.append("    ").append(n).append('\n');
        }
    }

    /** Every BYDAUTO permission: its protection level, and whether this app and the shell hold it. */
    private static void permissions(Context c, StringBuilder sb) {
        sb.append("  BYDAUTO permissions (name: level; this app / shell):\n");
        PackageManager pm = c.getPackageManager();
        TreeMap<String, String> perms = new TreeMap<>();
        for (String pkg : new String[]{"com.byd.auto.permission", "android"}) {
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
                if (pi.permissions == null) continue;
                for (android.content.pm.PermissionInfo p : pi.permissions) {
                    if (p.name == null || !p.name.toUpperCase(Locale.ROOT).contains("BYD")) continue;
                    perms.put(p.name, levelText(p.protectionLevel));
                }
            } catch (Throwable ignored) {
            }
        }
        if (perms.isEmpty()) sb.append("    none declared by com.byd.auto.permission or android\n");
        for (java.util.Map.Entry<String, String> e : perms.entrySet()) {
            String self;
            try {
                self = c.checkSelfPermission(e.getKey()) == PackageManager.PERMISSION_GRANTED ? "yes" : "no";
            } catch (Throwable t) {
                self = "?";
            }
            String shell;
            try {
                shell = pm.checkPermission(e.getKey(), "com.android.shell") == PackageManager.PERMISSION_GRANTED ? "yes" : "no";
            } catch (Throwable t) {
                shell = "?";
            }
            sb.append("    ").append(e.getKey()).append(": ").append(e.getValue())
                    .append("; ").append(self).append(" / ").append(shell).append('\n');
        }
    }

    private static String levelText(int level) {
        int base = level & 0x0f;
        String s;
        switch (base) {
            case android.content.pm.PermissionInfo.PROTECTION_NORMAL: s = "normal"; break;
            case android.content.pm.PermissionInfo.PROTECTION_DANGEROUS: s = "dangerous"; break;
            case android.content.pm.PermissionInfo.PROTECTION_SIGNATURE: s = "signature"; break;
            default: s = "level" + base; break;
        }
        if ((level & android.content.pm.PermissionInfo.PROTECTION_FLAG_PRIVILEGED) != 0) s += "|privileged";
        if ((level & android.content.pm.PermissionInfo.PROTECTION_FLAG_DEVELOPMENT) != 0) s += "|development";
        return s;
    }

    /** The BYD settings / CPD apps: version and exported components (read-only metadata). */
    private static void bydApps(Context c, StringBuilder sb) {
        sb.append("  BYD settings / CPD apps:\n");
        PackageManager pm = c.getPackageManager();
        for (String pkg : new String[]{"com.byd.carsettings", "com.byd.carsettings.plugins", "com.byd.cpdwarn"}) {
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SERVICES
                        | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS);
                sb.append("    ").append(pkg).append(' ').append(pi.versionName).append('\n');
                components(sb, "service", pi.services);
                components(sb, "receiver", pi.receivers);
                components(sb, "provider", pi.providers);
            } catch (Throwable t) {
                sb.append("    ").append(pkg).append(": not installed\n");
            }
        }
    }

    private static void components(StringBuilder sb, String kind, android.content.pm.ComponentInfo[] cs) {
        if (cs == null) return;
        for (android.content.pm.ComponentInfo ci : cs) {
            if (!ci.exported) continue;
            String perm = ci instanceof android.content.pm.ServiceInfo
                    ? ((android.content.pm.ServiceInfo) ci).permission
                    : ci instanceof android.content.pm.ActivityInfo
                    ? ((android.content.pm.ActivityInfo) ci).permission : null;
            sb.append("      ").append(kind).append(' ').append(ci.name)
                    .append(perm == null ? "" : " perm=" + perm).append('\n');
        }
    }
}
