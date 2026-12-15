package com.chrisfriday.driverprofiles.profiles;

/**
 * The two ends of the soft vertical gradient on a surface: a little lighter at the top, a little darker at the bottom, so a card or button reads as
 * slightly domed instead of cut from paper. Colours are ARGB ints. Pure Java.
 */
public final class SurfaceShade {
    /** What kind of surface it is: how strong the gradient should be. */
    public enum Tone {
        /** A card, or something floating over everything. */
        CARD,
        /** A button, track or chip sitting on a card. */
        CONTROL
    }

    private SurfaceShade() {}

    /** {top, bottom} for a surface whose flat colour was {@code base}. */
    public static int[] of(int base, Tone tone) {
        boolean dark = luminance(base) < 0.5f;
        int up, down;
        if (saturation(base) > 0.35f) { up = 20; down = -20; }              // a coloured fill, such as the main action: the driver's colour, domed
        else if (tone == Tone.CARD) { up = dark ? 8 : 0; down = dark ? -6 : -14; }   // a light card is already near white: it only darkens below
        else { up = dark ? 12 : 13; down = dark ? -8 : -10; }
        return new int[]{shift(base, up), shift(base, down)};
    }

    /**
     * {top, bottom} for a recessed groove (a slider's track, a switch's track) whose flat colour was {@code base}: darker at the top, where the lip
     * shades it, and a touch lighter at the bottom, where light reaches in. The opposite of {@link #of}: a raised thing is lit from above, a sunk one is shaded from above.
     */
    public static int[] groove(int base) {
        boolean dark = luminance(base) < 0.5f;
        return new int[]{shift(base, dark ? -16 : -20), shift(base, dark ? 6 : 8)};
    }

    /** Every colour channel moved by {@code d} (clamped); alpha kept. */
    static int shift(int color, int d) {
        int a = color >>> 24, r = clamp(((color >> 16) & 255) + d), g = clamp(((color >> 8) & 255) + d), b = clamp((color & 255) + d);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static float luminance(int c) { return (0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255)) / 255f; }

    /** HSV saturation, 0 for grey. */
    static float saturation(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255, max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max == 0 ? 0f : (max - min) / (float) max;
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
}
