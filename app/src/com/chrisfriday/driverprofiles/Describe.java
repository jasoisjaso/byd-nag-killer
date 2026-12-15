package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Setting;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** How settings read in words: the one-line summary under a setting's name, and what changed since it was saved. Pure Java. */
final class Describe {
    private Describe() {}

    /** The name of a part of a setting on this car: "Horizontal", "Driver temp". {@code s} is null for the app's own settings. */
    static String words(CarBackend car, Setting s, String camel) {
        return Lang.field(car.fieldWord(s, camel));
    }

    /** One value as the driver reads it: a number is worded as the editor words it (seconds, minutes, Off, degrees), through the Setting's own field. */
    private static String value(Setting s, String key, Object v) {
        if (v instanceof Boolean) return Lang.t((Boolean) v ? "word.on" : "word.off");
        Setting.Field f = s.field(key);
        if (v instanceof Number && f != null && f.kind == Setting.Field.Kind.RANGE) return f.show(((Number) v).intValue());
        return Lang.value(String.valueOf(v));
    }

    /** What a setting will do when its profile loads, in one line under its name. {@code s} is null for the app's own settings. */
    static String summary(CarBackend car, Setting s, Profile.Entry e) {
        if (!e.ticked) return Lang.t("describe.left_alone");
        if (e.lastUsed) return Lang.t("describe.last_used");
        if (e.config.isEmpty()) return Lang.t("describe.ready");
        if (Setting.recallSlot(e.config) > 0) return Lang.t("describe.car_position", Setting.recallSlot(e.config));
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Object> kv : e.config.entrySet()) {
            Object v = kv.getValue();
            String k = kv.getKey();
            if (k.equals("color") || k.equals("colour") || k.equals("recall")) continue;   // a palette position says nothing in words; "recall" is spoken above
            if (v instanceof Boolean) {
                parts.add(k.equals("on") ? Lang.t((Boolean) v ? "word.on" : "word.off")
                        : k.equals("visible") ? Lang.t((Boolean) v ? "word.shown" : "word.hidden")
                        : Lang.t((Boolean) v ? "describe.field_on" : "describe.field_off", words(car, s, k)));
            } else if (v instanceof Integer) {
                parts.add(words(car, s, k) + " " + v);
            } else {
                parts.add(Lang.value(String.valueOf(v)));
            }
            if (parts.size() == 3) { parts.add("…"); break; }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0 && !parts.get(i).equals("…")) sb.append("  ·  "); else if (i > 0) sb.append(" ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    /** The saved values of a read-only setting (seat, mirrors) as short lines of text. */
    static String readout(Profile.Entry e) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (Map.Entry<String, Object> kv : e.config.entrySet()) {
            if (kv.getKey().equals("recall")) continue;
            if (i++ > 0) sb.append(i % 2 == 1 ? "\n" : "    ");
            sb.append(Lang.field(kv.getKey())).append(" ").append(kv.getValue());
        }
        return sb.toString();
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        return a == null ? b == null : a.equals(b);
    }

    /**
     * What differs between two readings, e.g. "Was: Off, Now: On" for a switch; a position (seat, mirrors, sunshade) is only said to have changed. Keys that match are left out; at most three are shown.
     */
    static String change(CarBackend car, Setting s, Map<String, Object> saved, Map<String, Object> current) {
        if (s == Setting.SEAT_POSITION || s == Setting.MIRROR_POSITION || s == Setting.SUNSHADE) return Lang.t("describe.changed");   // positions are numbers that mean nothing to a driver
        List<String> parts = new ArrayList<>();
        int more = 0;
        for (Map.Entry<String, Object> kv : saved.entrySet()) {
            String k = kv.getKey();
            if (k.equals("color") || k.equals("recall")) continue;
            if (k.equals("colour") && !same(kv.getValue(), current.get(k)) && parts.size() < 3) { parts.add(Lang.t("describe.colour_changed")); continue; }
            Object now = current.get(k);
            if (same(kv.getValue(), now)) continue;
            if (parts.size() == 3) { more++; continue; }
            boolean bare = k.equals("on") || k.equals("mode");   // the name adds nothing: "Was: Off, Now: On"
            parts.add(bare ? Lang.t("describe.was_now", value(s, k, kv.getValue()), value(s, k, now))
                    : Lang.t("describe.field_was_now", words(car, s, k), value(s, k, kv.getValue()), value(s, k, now)));
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) sb.append(i > 0 ? "  ·  " : "").append(parts.get(i));
        if (more > 0) sb.append("  ·  ").append(Lang.t("describe.and_more", more));
        return sb.toString();
    }
}
