package au.jaso.naglab;

import android.content.Context;
import android.provider.Settings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The D50F car report's seat section (discussion #63): can this car have seat memory? Reads only:
 * feature-id names, Bodywork method names and getters. It goes near the top of the report, so every
 * list is capped to keep the rest of the readings inside the collector's size limit.
 */
final class D50fSeats {
    private D50fSeats() {
    }

    private static final Pattern NAMES = Pattern.compile("(?i)SEAT|MEMORY|LOCATION|POSITION");
    private static final String BODYWORK = D50fCar.PKG + "bodywork.BYDAutoBodyworkDevice";
    private static final int MAX_NAMES = 150, MAX_METHODS = 150, MAX_FEATURES = 300;

    /** Driver seat positions: horizontal, backrest, height, sit point, leg holder, headrest h/v.
     *  Ids from OverDrive's table (third party), not yet seen on a D50F. */
    private static final int FIRST_AXIS = 988807176, AXES = 7, AXIS_STEP = 8;
    private static final int NOT_SUPPORTED = -10013;

    /** Never throws. */
    static String report(Context c) {
        D50fCar.exempt();
        StringBuilder sb = new StringBuilder("Seats on this car (D50F, read only, nothing was changed):\n");
        TreeMap<String, Integer> named = names(sb);
        bodyworkMethods(sb);
        positions(c, sb);
        getters(c, sb, named);
        String slot;
        try {
            slot = Settings.System.getString(c.getContentResolver(), "main_recover_position");
        } catch (Throwable t) {
            slot = t.getClass().getSimpleName();
        }
        sb.append("  system main_recover_position: ").append(slot == null ? "not set" : slot).append('\n');
        return sb.toString();
    }

    private static TreeMap<String, Integer> names(StringBuilder sb) {
        TreeMap<String, Integer> all = new TreeMap<>();
        try {
            Class<?> root = Class.forName(D50fCar.PKG + "BYDAutoFeatureIds", false, D50fSeats.class.getClassLoader());
            for (Class<?> g : root.getDeclaredClasses()) {
                for (Field f : g.getFields()) {
                    if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) continue;
                    if (NAMES.matcher(f.getName()).find()) all.put(g.getSimpleName() + "." + f.getName(), f.getInt(null));
                }
            }
        } catch (Throwable t) {
            sb.append("  feature ids: ").append(D50fCar.cause(t).getClass().getSimpleName()).append('\n');
        }
        for (String n : new String[]{"SET_LF_MEMORY_LOCATION_SET", "SET_LF_MEMORY_LOCATION_WAKE_SET"}) {
            Integer v = all.get("Setting." + n);
            sb.append("  ").append(n).append(": ").append(v == null ? "no" : "yes (" + v + ")").append('\n');
        }
        // the cap must not cost the names that matter most
        List<String> ordered = new ArrayList<>(all.keySet());
        Collections.sort(ordered, (a, b) -> rank(a) != rank(b) ? rank(a) - rank(b) : a.compareTo(b));
        sb.append("  feature ids named seat/memory/location/position: ").append(ordered.size()).append('\n');
        for (int i = 0; i < ordered.size() && i < MAX_NAMES; i++) {
            sb.append("    ").append(ordered.get(i)).append(" = ").append(all.get(ordered.get(i))).append('\n');
        }
        if (ordered.size() > MAX_NAMES) sb.append("    (").append(ordered.size() - MAX_NAMES).append(" more not listed)\n");
        return all;
    }

    private static int rank(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        return n.contains("MEMORY") ? 0 : n.contains("SEAT") ? 1 : 2;
    }

    private static void bodyworkMethods(StringBuilder sb) {
        List<String> out = new ArrayList<>();
        try {
            for (Method m : Class.forName(BODYWORK, false, D50fSeats.class.getClassLoader()).getDeclaredMethods()) {
                if (!Modifier.isPublic(m.getModifiers())) continue;
                StringBuilder s = new StringBuilder(m.getName()).append('(');
                Class<?>[] ps = m.getParameterTypes();
                for (int i = 0; i < ps.length; i++) s.append(i == 0 ? "" : ",").append(ps[i].getSimpleName());
                out.add(s.append(')').append(m.getReturnType().getSimpleName()).toString());
            }
        } catch (Throwable t) {
            sb.append("  Bodywork methods: ").append(D50fCar.cause(t).getClass().getSimpleName()).append('\n');
            return;
        }
        Collections.sort(out);
        sb.append("  Bodywork methods: ").append(out.size()).append('\n');
        for (int i = 0; i < out.size() && i < MAX_METHODS; i++) sb.append("    ").append(out.get(i)).append('\n');
        if (out.size() > MAX_METHODS) sb.append("    (").append(out.size() - MAX_METHODS).append(" more not listed)\n");
    }

    private static void positions(Context c, StringBuilder sb) {
        Object[] d = D50fProbe.device(c, BODYWORK);
        sb.append("  driver seat position reads, Bodywork device: ").append(d[1]).append('\n');
        if (d[0] == null) return;
        int unsupported = 0;
        for (int i = 0; i < AXES; i++) {
            int id = FIRST_AXIS + i * AXIS_STEP;
            String whole = axis(d[0], id, int.class);
            sb.append("    ").append(id).append("  int: ").append(whole)
                    .append("  double: ").append(axis(d[0], id, double.class)).append('\n');
            if (whole.contains("intValue=" + NOT_SUPPORTED + " ")) unsupported++;
        }
        if (unsupported == AXES) sb.append("    all 7 answer -10013 (not supported): no seat memory\n");
    }

    /** Setting: the car's feature list and each seat's heat and vent. Safety belt: who is there.
     *  The seat numbers 0..4 are tried as they are; what each one means is not known yet. */
    private static void getters(Context c, StringBuilder sb, TreeMap<String, Integer> named) {
        Object[] d = D50fProbe.device(c, D50fCar.PKG + "setting.BYDAutoSettingDevice");
        sb.append("  Setting device: ").append(d[1]).append('\n');
        if (d[0] != null) {
            sb.append("    getFeatureList(): ").append(features(d[0], named)).append('\n');
            for (String m : new String[]{"getSeatHeatingState", "getSeatHeatingState1", "getSeatVentilatingState"}) {
                perSeat(sb, d[0], m);
            }
        }
        d = D50fProbe.device(c, D50fCar.PKG + "safetybelt.BYDAutoSafetyBeltDevice");
        sb.append("  Safety belt device: ").append(d[1]).append('\n');
        if (d[0] != null) perSeat(sb, d[0], "getPassengerStatus");
    }

    /** How many, the numbers, and which of them are one of the seat or memory ids. */
    private static String features(Object dev, TreeMap<String, Integer> named) {
        try {
            int[] list = (int[]) dev.getClass().getMethod("getFeatureList").invoke(dev);
            if (list == null) return "null";
            StringBuilder s = new StringBuilder().append(list.length).append(':');
            for (int i = 0; i < list.length && i < MAX_FEATURES; i++) {
                s.append(' ').append(list[i]);
                for (Map.Entry<String, Integer> e : named.entrySet()) {
                    if (e.getValue() == list[i]) {
                        s.append(" (").append(e.getKey().substring(e.getKey().indexOf('.') + 1)).append(')');
                        break;
                    }
                }
            }
            if (list.length > MAX_FEATURES) s.append(" (").append(list.length - MAX_FEATURES).append(" more not listed)");
            return s.toString();
        } catch (Throwable t) {
            return D50fCar.cause(t).getClass().getSimpleName();
        }
    }

    private static void perSeat(StringBuilder sb, Object dev, String method) {
        sb.append("    ").append(method).append("(0..4):");
        for (int seat = 0; seat <= 4; seat++) {
            try {
                sb.append(' ').append(dev.getClass().getMethod(method, int.class).invoke(dev, seat));
            } catch (Throwable t) {
                sb.append(' ').append(D50fCar.cause(t).getClass().getSimpleName());
            }
        }
        sb.append('\n');
    }

    /** One get(int[], Class), as text. */
    private static String axis(Object dev, int id, Class<?> type) {
        Method m = D50fProbe.findMethod(dev.getClass(), "get", int[].class, Class.class);
        if (m == null) return "no get method";
        try {
            return D50fProbe.flat(m.invoke(dev, new int[]{id}, type));
        } catch (Throwable t) {
            return D50fCar.cause(t).getClass().getSimpleName();
        }
    }
}
