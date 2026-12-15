package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The HUD's Automatic brightness, in one place. It is three fields of the HUD that are not calls on the car (Automatic brightness,
 * Minimum, Maximum): the choice is kept in the app's own {@link AppSettings} and {@link HudAutoTick} does the work. This module owns the field keys,
 * how the car's reading and the app's choice become one value, how a written value is split between the two, and the field rules (which are Minimum and Maximum, whether Automatic is on in an entry) that the
 * editor and the change prompt call. Wrapped around the car's HUD capability it is itself a {@link CarBackend.Capability}; the rest are static rules.
 * Pure. Writing the choice bumps {@link AppSettings#hudAutoGeneration}, which is how the service starts a fresh auto run.
 */
public final class HudAutoBrightness implements CarBackend.Capability {
    public static final String ON = "autoBrightness", MIN = "autoMinimum", MAX = "autoMaximum", BRIGHTNESS = "brightness";
    private static final Set<String> KEYS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(ON, MIN, MAX)));

    private final CarBackend.Capability inner;
    private final AppSettings app;

    public HudAutoBrightness(CarBackend.Capability inner, AppSettings app) {
        this.inner = inner;
        this.app = app;
    }

    // ---- the rules ------------------------------------------------------------------------------------

    /** The three fields as one value, with Minimum and Maximum in order and inside the car's levels. */
    public static Map<String, Object> config(boolean on, int minimum, int maximum) {
        HudAuto a = new HudAuto(minimum, maximum);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(ON, on);
        m.put(MIN, a.min());
        m.put(MAX, a.max());
        return Collections.unmodifiableMap(m);
    }

    /**
     * The three fields are the app's own choices, not calls on the car, so there is nothing on the car to check them against: for the per-field
     * validation they follow the HUD's own Brightness.
     * @return the field whose validation {@code field} of {@code s} follows, or null when it has its own
     */
    public static String follows(Setting s, String field) { return s == Setting.HUD && KEYS.contains(field) ? BRIGHTNESS : null; }

    /** Minimum and Maximum belong to Automatic brightness and sit under it. */
    public static boolean isLimit(String field) { return field.equals(MIN) || field.equals(MAX); }

    /** Automatic brightness is switched on in a Profile's HUD entry. */
    public static boolean on(Profile.Entry e) { return e != null && Boolean.TRUE.equals(e.config.get(ON)); }

    /** Automatic is offered only where the HUD's own Brightness is: {@code carFields} are the car's parts of the HUD, or null for all. */
    static boolean offered(Set<String> carFields) { return carFields == null || carFields.contains(BRIGHTNESS); }

    // ---- the capability ---------------------------------------------------------------------------------

    @Override public Setting setting() { return Setting.HUD; }

    @Override public boolean isSupported() { return inner.isSupported(); }

    /** The car's reading with the app's own choice added. */
    @Override public Map<String, Object> read() throws CarBackend.CarException {
        Map<String, Object> m = new LinkedHashMap<>(inner.read());
        if (!offered(inner.fields())) return m;
        m.putAll(config(app.hudAuto(), app.hudAutoMinimum(), app.hudAutoMaximum()));
        return m;
    }

    /** The car's fields go to the car; the three go to the app's settings, and a fresh run starts. A field not in the value keeps what was stored. */
    @Override public void write(Map<String, Object> v) throws CarBackend.CarException {
        Map<String, Object> car = new LinkedHashMap<>(v);
        car.keySet().removeAll(KEYS);
        if (!car.isEmpty()) inner.write(car);
        if (!offered(inner.fields())) return;
        boolean any = false;
        for (String k : KEYS) any |= v.containsKey(k);
        if (!any) return;
        boolean on = v.get(ON) instanceof Boolean ? (Boolean) v.get(ON) : app.hudAuto();
        int lo = v.get(MIN) instanceof Number ? ((Number) v.get(MIN)).intValue() : app.hudAutoMinimum();
        int hi = v.get(MAX) instanceof Number ? ((Number) v.get(MAX)).intValue() : app.hudAutoMaximum();
        Map<String, Object> m = config(on, lo, hi);
        app.setHudAuto((Boolean) m.get(ON), (Integer) m.get(MIN), (Integer) m.get(MAX));   // also starts a fresh auto run (AppSettings.hudAutoGeneration)
    }

    @Override public Set<String> fields() {
        Set<String> f = inner.fields();
        if (f == null) return null;
        Set<String> out = new LinkedHashSet<>(f);
        if (offered(f)) out.addAll(KEYS);
        return out;
    }

    @Override public boolean asyncWrite() { return inner.asyncWrite(); }

    @Override public Set<String> notCompared(Map<String, Object> written) { return inner.notCompared(written); }

    @Override public void addListener(CarBackend.SettingListener l) { inner.addListener(l); }

    @Override public void removeListener(CarBackend.SettingListener l) { inner.removeListener(l); }
}
