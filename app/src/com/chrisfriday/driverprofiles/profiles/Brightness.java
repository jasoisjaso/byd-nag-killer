package com.chrisfriday.driverprofiles.profiles;

/**
 * The centre screen's brightness: BYD's own Settings writes the Android system setting screen_brightness (0..255) and its slider shows
 * value / 255 as a percent, rounded down (213 reads 83%). Writing rounds up, so the slider shows the same percent that was written. Never below
 * {@link #MIN_PERCENT}: a profile must not be able to leave the screen black.
 */
public final class Brightness {
    private Brightness() {}

    public static final int MIN_PERCENT = 5;

    /** The percent BYD's slider shows for a system value, or -1 when the value is outside 0..255. */
    public static int percentOf(int raw) {
        if (raw < 0 || raw > 255) return -1;
        return Math.max(MIN_PERCENT, raw * 100 / 255);
    }

    /** The system value to write for a percent (clamped to 5..100). */
    public static int rawOf(int percent) {
        int p = Math.max(MIN_PERCENT, Math.min(100, percent));
        return (p * 255 + 99) / 100;
    }
}
