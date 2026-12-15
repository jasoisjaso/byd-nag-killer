package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * BYD modes that take over climate, seats, lighting and so on (spec 7.4). A table, so a new mode
 * is one new row and the logic never changes.
 */
public enum SpecialMode {
    CAMPING("camping", Setting.CLIMATE, Setting.SEAT_CLIMATE, Setting.WHEEL_HEAT, Setting.AMBIENT,
            Setting.SUNSHADE, Setting.SEAT_POSITION, Setting.MIRROR_POSITION, Setting.HUD),
    PET("pet", Setting.CLIMATE, Setting.SEAT_CLIMATE, Setting.AMBIENT, Setting.HUD),
    REST("rest", Setting.CLIMATE, Setting.SEAT_CLIMATE, Setting.WHEEL_HEAT, Setting.AMBIENT,
            Setting.SEAT_POSITION, Setting.HUD),
    MEDITATION("meditation", Setting.CLIMATE, Setting.SEAT_CLIMATE, Setting.AMBIENT, Setting.HUD),
    CAR_WASH("carwash", Setting.MIRROR_FOLD, Setting.MIRROR_POSITION, Setting.SUNSHADE, Setting.HUD);

    public final String key;
    private final Set<Setting> controls;

    SpecialMode(String key, Setting... controls) {
        this.key = key;
        this.controls = Collections.unmodifiableSet(EnumSet.copyOf(Arrays.asList(controls)));
    }

    /** In the language in use (key "mode.<key>"). */
    public String label() { return Lang.t("mode." + key); }

    public boolean controls(Setting s) { return controls.contains(s); }

    public static SpecialMode byKey(String key) {
        for (SpecialMode m : values()) if (m.key.equals(key)) return m;
        return null;
    }
}
