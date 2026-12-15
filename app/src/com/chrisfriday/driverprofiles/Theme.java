package com.chrisfriday.driverprofiles;

import android.content.Context;

import com.chrisfriday.driverprofiles.profiles.Palette;
import com.chrisfriday.driverprofiles.profiles.Profile;

/**
 * The accent colour follows whoever is loaded: their accent colour becomes the fill, text and tint
 * the whole UI uses. Indigo when nobody is loaded. The maths (and its contrast guarantees) are in
 * {@link Palette}. Screens read the colours when they are built, so call {@link #refresh} before building.
 */
final class Theme {
    private Theme() {}

    /** True when the system is in its dark mode. The car's own setting changes the configuration's night flag; when it says nothing, dark (the original look). */
    static boolean systemDark(Context c) {
        int night = c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return night != android.content.res.Configuration.UI_MODE_NIGHT_NO;
    }

    static void applyBase(int base) {
        Palette.Accent a = Palette.from(base, Colors.DARK);
        Colors.ACCENT = a.fill;
        Colors.ACCENT_TEXT = a.text;
        Colors.ACCENT_DEEP = a.deep;
    }

    /** Match the loaded driver (indigo for Guest or nobody). */
    static void refresh(Context c) {
        Colors.apply(systemDark(c));
        Profile p = Cars.active(c);
        applyBase(p == null ? Palette.BASE_INDIGO : p.color | 0xFF000000);
    }

    static final int ON_ACCENT = 0xFFFFFFFF;   // text and icons on an accent fill
}
