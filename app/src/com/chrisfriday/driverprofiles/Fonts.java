package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.graphics.Typeface;

/**
 * The app uses the system's own typeface, so it matches the rest of the car's screens (and every script the system font covers,
 * which a bundled font would not). Three roles do all the work, lowered one step (2026-11-24: light for text, regular for labels and headlines), kept light to sit beside BYD's own screens (regular for text,
 * medium for labels and tabs, nothing heavier): regular for reading, medium for anything that needs weight, and medium for big
 * headlines too. (The app used to bundle Inter; the user asked for the system font.)
 */
final class Fonts {
    private Fonts() {}

    static Typeface regular(Context c) { return Typeface.create("sans-serif-light", Typeface.NORMAL); }

    static Typeface semibold(Context c) { return Typeface.create("sans-serif", Typeface.NORMAL); }

    static Typeface heavy(Context c) { return Typeface.create("sans-serif", Typeface.NORMAL); }
}
