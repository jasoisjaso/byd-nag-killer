package au.jaso.naglab;

/**
 * The car picture in the menu, repainted in the owner's colour. Only this app's own picture:
 * nothing is sent to the car. Pure Java (works on ARGB int arrays) so the Mac tests run it on the
 * real car.png.
 *
 * How: very dark pixels (tyres, grille, glass, deep shadow) stay as they are; strongly coloured
 * ones (lights) mostly stay; everything else becomes the paint, scaled by how bright that pixel is
 * against the photo's typical body brightness, so panels, reflections and shadows still read.
 */
final class CarPaint {
    private CarPaint() {}

    static final String KEY = "car_paint";   // ARGB, 0 = the photo as it is

    /** The photo's median body brightness (0-255), measured on res/drawable-nodpi/car.png. */
    static final int BODY_L = 93;

    /** The choices, in the order shown. 0 = the photo's own grey. */
    static final int[] PAINTS = {
            0,
            0xFF1A1C1F,   // black
            0xFF3C4046,   // dark grey
            0xFF6E7378,   // grey
            0xFFB4B8BD,   // silver
            0xFFEDEFF2,   // white
            0xFF2E5AA8,   // blue
            0xFF7FA7D9,   // light blue
            0xFFC02828,   // red
            0xFF2E7D55,   // green
    };
    static final String[] NAMES = {"paint_photo", "paint_black", "paint_dark_grey", "paint_grey",
            "paint_silver", "paint_white", "paint_blue", "paint_light_blue", "paint_red", "paint_green"};

    static int luma(int c) {
        return (299 * ((c >> 16) & 255) + 587 * ((c >> 8) & 255) + 114 * (c & 255)) / 1000;
    }

    /** How much of the pixel takes the paint, 0..1. */
    static float weight(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        int l = luma(c);
        float w;
        if (l < 45) return 0f;
        else if (l < 70) w = (l - 45) / 25f;
        else w = 1f;
        if (l > 210) w *= Math.max(0f, (255 - l) / 45f);
        if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 60) w *= 0.3f;
        return w;
    }

    /** Repaint px (ARGB) in place. paint 0 = leave it alone. */
    static void recolour(int[] px, int paint) {
        if (paint == 0) return;
        int cr = (paint >> 16) & 255, cg = (paint >> 8) & 255, cb = paint & 255;
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = c >>> 24;
            if (a < 8) continue;
            float w = weight(c);
            if (w <= 0f) continue;
            int l = luma(c);
            float k = l / (float) BODY_L, sh = (l - BODY_L) * 0.25f;
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            px[i] = (a << 24) | (mix(r, cr * k + sh, w) << 16) | (mix(g, cg * k + sh, w) << 8) | mix(b, cb * k + sh, w);
        }
    }

    private static int mix(int was, float paint, float w) {
        float v = was * (1 - w) + Math.max(0f, paint) * w;
        return v >= 255f ? 255 : (int) v;
    }

    /** The saved pick if it's one of ours, else 0 (a stale or odd pref never paints the car). */
    static int sane(int saved) {
        for (int p : PAINTS) if (p == saved) return saved;
        return 0;
    }
}
