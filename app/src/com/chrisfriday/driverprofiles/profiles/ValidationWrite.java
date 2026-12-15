package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validation write (the app-to-car step of VALIDATE.md): the app's own write test of one field of a Setting at the car.
 * <p>{@link #begin} remembers how the whole Setting is, {@link #send} puts one value in through the app's own Load (so the gate, the encoders and
 * the read-back all run), {@link #restore} sends the original back the same way, and {@link #check} says whether the car is as it was.
 * <p>Only the tested field is sent. A sibling is never written: one that has only been read ok may have the wrong numbers for writing. A field the
 * car decides for itself at the moment (the fan on Auto) is held, nothing is sent, and the reason says what to change on the car. A write is
 * never judged here: the car's screen is the judge, and the owner is asked by the tool. Pure Java.
 */
public final class ValidationWrite {
    /** What one {@link #send} did: held (nothing sent, and why), or the Load that carried it. A late problem is added to that Load's lists. */
    public static final class Sent {
        public final String held;
        public final ProfileLoader.Result load;
        private Sent(String held, ProfileLoader.Result load) { this.held = held; this.load = load; }
    }

    /** The car now against the car at {@link #begin}. */
    public static final class Check {
        /** The tested field is as it was, within the tolerance asked for. Always true for a write-only field. */
        public final boolean back;
        /** The tested field at the start and now, null where the car gave none. */
        public final Object was, is;
        /** Every other field that differs, as [at the start, now]. Fields the car decided for itself both times are not listed. */
        public final Map<String, List<Object>> changed;
        private Check(boolean back, Object was, Object is, Map<String, List<Object>> changed) { this.back = back; this.was = was; this.is = is; this.changed = changed; }
    }

    private final ProfileLoader loader;
    private final CarBackend.Capability car;
    private final ValidationStore store;
    public final Setting setting;
    public final String field;
    private final Map<String, Object> before;

    private ValidationWrite(ProfileLoader loader, CarBackend.Capability car, ValidationStore store, Setting s, String field, Map<String, Object> before) {
        this.loader = loader;
        this.car = car;
        this.store = store;
        this.setting = s;
        this.field = field;
        this.before = before;
    }

    /** A field the car takes and never reports: the seat's recall of its own memory position. There is nothing to read, watch or put back. */
    public static boolean writeOnly(Setting s, String field) { return s == Setting.SEAT_POSITION && "recall".equals(field); }

    /**
     * @param loader the app's own Load, over the gated capabilities
     * @param car    the Setting's capability as the backend built it, ungated, so that every field is seen
     */
    public static ValidationWrite begin(ProfileLoader loader, CarBackend.Capability car, ValidationStore store, Setting s, String field) throws CarBackend.CarException {
        if (s.field(field) == null) throw new IllegalArgumentException(s.key + " has no field '" + field + "'");
        return new ValidationWrite(loader, car, store, s, field, car.read());
    }

    /** Why the car decides the tested field itself at the moment, with what to change on the car, or null when it can be tested. */
    public String carDecides() throws CarBackend.CarException {
        return writeOnly(setting, field) ? null : decides(car.read());
    }

    private String decides(Map<String, Object> now) {
        if (!car.notCompared(now).contains(field)) return null;
        for (Setting.Field g : setting.fields) {   // the switch that, thrown, gives the field back to the driver
            if (g.kind != Setting.Field.Kind.SWITCH || g.key.equals(field) || !(now.get(g.key) instanceof Boolean)) continue;
            boolean on = (Boolean) now.get(g.key);
            Map<String, Object> other = new LinkedHashMap<>(now);
            other.put(g.key, !on);
            if (!car.notCompared(other).contains(field))
                return "the car decides " + field + " itself while " + g.key + " = " + word(on) + ". First change it on the car: " + g.key + " = " + word(!on);
        }
        return "the car decides " + field + " itself at the moment";
    }

    private static String word(boolean on) { return on ? "on" : "off"; }

    /** The field whose value has to go out with this one, or null. The speed alarm is switched on by writing its speed; "on" alone sends nothing. */
    private String carrier(Object value) {
        return setting == Setting.ADAS_SPEED_WARN && field.equals("on") && Boolean.TRUE.equals(value) ? "speed" : null;
    }

    public Sent send(Object value, long now) throws CarBackend.CarException {
        Map<String, Object> reading = car.read();
        String why = writeOnly(setting, field) ? null : decides(reading);
        if (why != null) return new Sent(why, null);
        Map<String, Object> config = new LinkedHashMap<>();
        config.put(field, value);
        if (setting == Setting.SEAT_CLIMATE && SeatFans.level(value) != SeatFans.OFF && SettingRow.rival(field) != null) config.put(SettingRow.rival(field), "off");   // the car ignores a seat's heating while its fan runs, and the other way round
        String with = carrier(value);
        if (with != null) {
            ValidationStore.Entry e = store.get(setting, with);
            if (e == null || e.state != ValidationStore.State.VALIDATED)
                return new Sent("switching this on is done by sending " + with + ": test " + with + " first", null);
            if (!reading.containsKey(with)) return new Sent("the car gives no " + with + " to send with it", null);
            config.put(with, reading.get(with));
        }
        return new Sent(null, load(config, now));
    }

    /** Send the original value back through the app. Null when there is none to send (a write-only field). */
    public ProfileLoader.Result restore(long now) {
        if (writeOnly(setting, field) || !before.containsKey(field)) return null;
        Map<String, Object> config = new LinkedHashMap<>();
        config.put(field, before.get(field));
        if (setting == Setting.SEAT_CLIMATE && SettingRow.rival(field) != null && before.containsKey(SettingRow.rival(field))) config.put(SettingRow.rival(field), before.get(SettingRow.rival(field)));
        String with = carrier(before.get(field));
        if (with != null && before.containsKey(with)) config.put(with, before.get(with));
        return load(config, now);
    }

    public Check check(int tolerance) throws CarBackend.CarException {
        Map<String, Object> now = car.read();
        boolean wo = writeOnly(setting, field);
        boolean back = wo || !before.containsKey(field) || now.containsKey(field) && same(before.get(field), now.get(field), tolerance);
        Set<String> carsOwn = new LinkedHashSet<>(car.notCompared(before));
        carsOwn.retainAll(car.notCompared(now));
        Set<String> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(now.keySet());
        Map<String, List<Object>> changed = new LinkedHashMap<>();
        for (String k : keys) {
            if (k.equals(field) || carsOwn.contains(k)) continue;
            if (before.containsKey(k) && now.containsKey(k) && same(before.get(k), now.get(k), setting.tolerance())) continue;
            changed.put(k, Arrays.asList(before.get(k), now.get(k)));
        }
        return new Check(back, before.get(field), now.get(field), changed);
    }

    private static boolean same(Object a, Object b, int tolerance) {
        if (a instanceof Number && b instanceof Number) return Math.abs(((Number) a).doubleValue() - ((Number) b).doubleValue()) <= tolerance;
        return Objects.equals(a, b);
    }

    private ProfileLoader.Result load(Map<String, Object> config, long now) {
        Profile p = new Profile();
        p.id = "validation";
        p.name = "Validation";
        p.settings.put(setting.key, new Profile.Entry(true, config));
        return loader.load(p, now, true);
    }
}
