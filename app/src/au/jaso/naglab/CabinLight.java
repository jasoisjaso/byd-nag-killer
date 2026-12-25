package au.jaso.naglab;

/**
 * The car's cabin (ambient) light colours, 1 to 127, the parts with no Android in them
 * (CabinLightTest): which the app can name, what it draws for each, and the More colours strip.
 *
 * Only four numbers have been matched by eye on a car (DriverKeys.IAL_COLOURS: 12 blue, 36
 * teal, 5 purple, 108 pink; 1 and 127 sat next to purple, 113 next to pink). They fall in order
 * round the colour wheel, so every other number is drawn by joining those up. That drawing is
 * an estimate: the cabin shows the real colour as it's picked, and a number nobody has checked
 * is said as its number, never as a colour word.
 */
final class CabinLight {
    private CabinLight() {
    }

    static final int MIN = 1, MAX = 127;
    /** argb for a number the car doesn't have. */
    static final int NONE = 0;

    /** The swatches on the driver page: the four checked on a car, then four more worked out
     *  from the wheel (about green, yellow, orange and red). */
    static final int[] PRESETS = {12, 36, 5, 108, 52, 75, 86, 98};

    static boolean ok(int raw) {
        return raw >= MIN && raw <= MAX;
    }

    static boolean checked(int raw) {
        return DriverPage.colourIndex(raw) >= 0;
    }

    /** Which swatch this car colour is, or -1. */
    static int preset(int raw) {
        for (int i = 0; i < PRESETS.length; i++) if (PRESETS[i] == raw) return i;
        return -1;
    }

    /** "Teal" for a colour checked on a car, else "Car colour 61". */
    static String name(int raw) {
        int i = DriverPage.colourIndex(raw);
        return i >= 0 ? DriverKeys.colourName(i) : Words.f("dp_car_colour", raw);
    }

    /** {car colour, degrees round the colour wheel}: the checked four and their neighbours
     *  from the first table (PR #31). Degrees run on past 0 so the joins go the short way. */
    private static final int[][] WHEEL = {{1, 285}, {5, 268}, {12, 222}, {36, 178}, {108, -28}, {127, -72}};

    /** Degrees round the colour wheel for car colour raw, 0 to 360. */
    static float hue(int raw) {
        for (int i = 0; i < WHEEL.length - 1; i++) {
            int a = WHEEL[i][0], b = WHEEL[i + 1][0];
            if (raw >= a && raw <= b) {
                float h = WHEEL[i][1] + (WHEEL[i + 1][1] - WHEEL[i][1]) * (raw - a) / (float) (b - a);
                return ((h % 360) + 360) % 360;
            }
        }
        return WHEEL[0][1];
    }

    /** What to draw for car colour raw, or NONE. One strength and brightness for all of them
     *  (the car's own are all full-strength colours), so only the hue tells them apart. */
    static int argb(int raw) {
        if (!ok(raw)) return NONE;
        float h = hue(raw) / 60f, s = 0.70f, l = 0.54f;
        float c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs(h % 2 - 1)), m = l - c / 2;
        float r = 0, g = 0, b = 0;
        switch ((int) h % 6) {
            case 0: r = c; g = x; break;
            case 1: r = x; g = c; break;
            case 2: g = c; b = x; break;
            case 3: g = x; b = c; break;
            case 4: r = x; b = c; break;
            default: r = c; b = x;
        }
        return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }

    /** The colour under a finger on the strip: 0 = the left edge, 1 = the right. */
    static int at(float along) {
        if (Float.isNaN(along)) return MIN;
        return Math.max(MIN, Math.min(MAX, Math.round(MIN + along * (MAX - MIN))));
    }

    /** Where a colour sits on the strip, 0 to 1. */
    static float where(int raw) {
        return (Math.max(MIN, Math.min(MAX, raw)) - MIN) / (float) (MAX - MIN);
    }

    /** One step back (-1) or on (+1), stopping at the ends. From no colour: the first. */
    static int step(int raw, int d) {
        if (!ok(raw)) return MIN;
        return Math.max(MIN, Math.min(MAX, raw + d));
    }
}
