package au.jaso.naglab;

import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The D50F car report's light section (discussion #63): what this car says about its lights, to
 * find out whether an app could switch the cabin lights. Reads only: settings by name with their
 * value, getters, and the NAMES of the setters, which are never called.
 */
final class D50fLights {
    private D50fLights() {
    }

    private static final Pattern NAMES = Pattern.compile("(?i)LIGHT|LAMP|AMBIENT|ATMOSPHERE|DOME");
    private static final Pattern CABIN = Pattern.compile(
            "(?i)INTERIOR|INSIDE|INNER|INDOOR|INCAR|ROOM|CABIN|DOME|READ|AMBIENT|ATMOSPHERE|FOOT|CEILING|ROOF");
    private static final int MAX_NAMES = 70, MAX_METHODS = 60, MAX_CHARS = 11 * 1024;   // 70: every cabin one X4C8WS has (69), room for the phone section

    static String report(Context c) {
        D50fCar.exempt();
        StringBuilder sb = new StringBuilder("Lights on this car (D50F, read only, nothing was changed):\n");
        methods(c, sb, "light.BYDAutoLightDevice");
        methods(c, sb, "setting.BYDAutoSettingDevice");
        methods(c, sb, "bodywork.BYDAutoBodyworkDevice");
        ids(c, sb, NAMES, CABIN, "light/lamp/ambient/atmosphere/dome", MAX_NAMES);
        if (sb.length() <= MAX_CHARS) return sb.toString();
        String cut = "    (cut here to keep the report small)\n";
        return sb.substring(0, sb.lastIndexOf("\n", MAX_CHARS - cut.length()) + 1) + cut;
    }

    /** Cabin lights first: the cap must not cost the names this is about. */
    private static void sort(List<String> names, Pattern first) {
        Collections.sort(names, (a, b) -> {
            boolean x = first.matcher(a).find(), y = first.matcher(b).find();
            return x != y ? (x ? -1 : 1) : a.compareTo(b);
        });
    }

    private static void methods(Context c, StringBuilder sb, String cls) {
        Object[] d = D50fProbe.device(c, D50fCar.PKG + cls);
        sb.append("  ").append(cls.substring(cls.indexOf('.') + 1)).append(": ").append(d[1]).append('\n');
        if (d[0] == null) return;
        TreeMap<String, Method> all = new TreeMap<>();
        for (Method m : d[0].getClass().getDeclaredMethods()) {
            if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) continue;
            if (!NAMES.matcher(m.getName()).find()) continue;
            StringBuilder s = new StringBuilder(m.getName()).append('(');
            Class<?>[] ps = m.getParameterTypes();
            for (int i = 0; i < ps.length; i++) s.append(i == 0 ? "" : ",").append(ps[i].getSimpleName());
            all.put(s.append(')').toString(), m);
        }
        List<String> names = new ArrayList<>(all.keySet());
        sort(names, CABIN);
        for (int i = 0; i < names.size() && i < MAX_METHODS; i++) {
            Method m = all.get(names.get(i));
            sb.append("    ").append(names.get(i));
            Class<?>[] ps = m.getParameterTypes();
            // called only when it is a plain "get" that hands back a number
            if (m.getName().startsWith("get") && m.getReturnType() == int.class) {
                if (ps.length == 0) {
                    sb.append(" = ").append(call(m, d[0]));
                } else if (ps.length == 1 && ps[0] == int.class) {
                    sb.append(" 0..9 =");
                    for (int k = 0; k <= 9; k++) sb.append(' ').append(call(m, d[0], k));
                }
            }
            sb.append('\n');
        }
        if (names.size() > MAX_METHODS) sb.append("    (").append(names.size() - MAX_METHODS).append(" more not listed)\n");
    }

    private static String call(Method m, Object dev, Object... args) {
        try {
            return String.valueOf(m.invoke(dev, args));
        } catch (Throwable t) {
            return D50fCar.cause(t).getClass().getSimpleName();
        }
    }

    /** BYD's settings whose names match, with the value each reads now (a _SET only by name: it is
     *  for writing). Also the phone section's (D50fPhones). */
    static void ids(Context c, StringBuilder sb, Pattern match, Pattern first, String label, int max) {
        TreeMap<String, Integer> all = new TreeMap<>();
        try {
            Class<?> root = Class.forName(D50fCar.PKG + "BYDAutoFeatureIds", false, D50fLights.class.getClassLoader());
            for (Class<?> g : root.getDeclaredClasses()) {
                for (Field f : g.getFields()) {
                    if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) continue;
                    if (match.matcher(f.getName()).find()) all.put(g.getSimpleName() + "." + f.getName(), f.getInt(null));
                }
            }
        } catch (Throwable t) {
            sb.append("  settings: ").append(D50fCar.cause(t).getClass().getSimpleName()).append('\n');
        }
        List<String> names = new ArrayList<>(all.keySet());
        sort(names, first);
        sb.append("  settings named ").append(label).append(": ").append(names.size()).append('\n');
        D50fCar car = new D50fCar(c, "app");
        Map<String, Object> devs = new HashMap<>();
        for (int i = 0; i < names.size() && i < max; i++) {
            String n = names.get(i), group = n.substring(0, n.indexOf('.'));
            sb.append("    ").append(n).append(" (").append(all.get(n)).append(')');
            if (!n.endsWith("_SET")) {   // a _SET is for writing: its name is enough
                if (!devs.containsKey(group)) {
                    devs.put(group, D50fProbe.device(c, D50fCar.PKG + group.toLowerCase(Locale.ROOT) + ".BYDAuto" + group + "Device")[0]);
                }
                Object d = devs.get(group);
                sb.append(" = ").append(d == null ? "no device" : D50fPlan.show(car.read(d, all.get(n))));
            }
            sb.append('\n');
        }
        if (names.size() > max) sb.append("    (").append(names.size() - max).append(" more not listed)\n");
    }
}
