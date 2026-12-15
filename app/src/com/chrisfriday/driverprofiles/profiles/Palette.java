package com.chrisfriday.driverprofiles.profiles;

/**
 * Turns a driver's colour into the three accent colours the UI uses on the dark graphite background:
 * a fill (buttons, switches, selected states: white text on it reads at 4.5:1 or better), a lighter
 * text colour (7:1 on a card), and a deep tint behind that text. Pure Java so the contrast can be
 * tested for every colour a driver can choose.
 */
public final class Palette {
    /** The theme when nobody is loaded: indigo. */
    public static final int BASE_INDIGO = 0xFF5B6BF0;

    public static final int BG = 0xFF0F1013, CARD = 0xFF1A1C21, WHITE = 0xFFFFFFFF;
    /** The light theme's card (the page behind it is a light grey). */
    public static final int CARD_LIGHT = 0xFFFFFFFF;

    public static final class Accent {
        public final int fill, text, deep;
        Accent(int fill, int text, int deep) { this.fill = fill; this.text = text; this.deep = deep; }
    }

    private Palette() {}

    /** The accent for the dark theme (the original). */
    public static Accent from(int base) { return from(base, true); }

    /**
     * The accent for a theme. The fill is the same in both (white text on it stays 4.5:1 or better). On the light theme the accent text is
     * as light as it can be while staying 7:1 on a white card, and the tint behind it is a pale wash of the same hue.
     */
    public static Accent from(int base, boolean dark) {
        if (!dark) return light(base);
        float[] hsl = toHsl(base);
        float h = hsl[0];
        float s = Math.max(0.42f, Math.min(0.80f, hsl[1]));   // a grey avatar still gets a tinted theme
        // fill: as light as it can be while white text stays at 4.5:1
        float l = 0.80f;
        int fill = fromHsl(h, s, l);
        while (contrast(WHITE, fill) < 4.5f && l > 0.2f) { l -= 0.01f; fill = fromHsl(h, s, l); }
        // text: as dark as it can be while it stays 7:1 on a card
        l = 0.58f;
        int text = fromHsl(h, Math.min(1f, s + 0.1f), l);
        while (contrast(text, CARD) < 7f && l < 0.95f) { l += 0.01f; text = fromHsl(h, Math.min(1f, s + 0.1f), l); }
        // deep tint behind the text
        int deep = fromHsl(h, Math.min(s, 0.5f), 0.17f);
        return new Accent(fill, text, deep);
    }

    private static Accent light(int base) {
        float[] hsl = toHsl(base);
        float h = hsl[0];
        float s = Math.max(0.42f, Math.min(0.80f, hsl[1]));
        float l = 0.80f;
        int fill = fromHsl(h, s, l);
        while (contrast(WHITE, fill) < 4.5f && l > 0.2f) { l -= 0.01f; fill = fromHsl(h, s, l); }
        l = 0.50f;
        int text = fromHsl(h, Math.min(1f, s + 0.1f), l);
        while (contrast(text, CARD_LIGHT) < 7f && l > 0.05f) { l -= 0.01f; text = fromHsl(h, Math.min(1f, s + 0.1f), l); }
        int deep = fromHsl(h, Math.min(s, 0.6f), 0.92f);
        return new Accent(fill, text, deep);
    }

    /** WCAG contrast ratio between two opaque colours. */
    public static float contrast(int a, int b) {
        float la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05f) / (Math.min(la, lb) + 0.05f);
    }

    static float luminance(int c) {
        return 0.2126f * lin((c >> 16) & 255) + 0.7152f * lin((c >> 8) & 255) + 0.0722f * lin(c & 255);
    }

    private static float lin(int v) {
        float x = v / 255f;
        return x <= 0.03928f ? x / 12.92f : (float) Math.pow((x + 0.055f) / 1.055f, 2.4f);
    }

    /** @return {hue 0..360, saturation 0..1, lightness 0..1} */
    static float[] toHsl(int c) {
        float r = ((c >> 16) & 255) / 255f, g = ((c >> 8) & 255) / 255f, b = (c & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f, h = 0, s = 0;
        if (max != min) {
            float d = max - min;
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) h = (g - b) / d + (g < b ? 6 : 0);
            else if (max == g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
            h *= 60f;
        }
        return new float[]{h, s, l};
    }

    static int fromHsl(float h, float s, float l) {
        float c = (1 - Math.abs(2 * l - 1)) * s, hp = (h % 360f) / 60f;
        float x = c * (1 - Math.abs(hp % 2 - 1)), r = 0, g = 0, b = 0;
        if (hp < 1) { r = c; g = x; } else if (hp < 2) { r = x; g = c; } else if (hp < 3) { g = c; b = x; }
        else if (hp < 4) { g = x; b = c; } else if (hp < 5) { r = x; b = c; } else { r = c; b = x; }
        float m = l - c / 2f;
        return 0xFF000000 | (Math.round((r + m) * 255) << 16) | (Math.round((g + m) * 255) << 8) | Math.round((b + m) * 255);
    }
}
