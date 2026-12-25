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

    /**
     * A colour on trial from More colours. The cabin shows each one as it's picked, so the
     * colour it had has to go back unless one is kept: also when the box never gets to say so,
     * because the car was switched off, the screen was turned or the app stopped with it open.
     * So the colour the cabin had is noted with the last one shown, and the note outlives the
     * app. It stands until a look reads the cabin back on the colour it had, a colour is kept,
     * or the cabin shows a colour that is neither (someone has chosen another since: that
     * stays).
     *
     * While a note stands, the cabin's colour counts as the one it had. A colour on trial is
     * never taken for a driver's own, and nor is a reading that hasn't caught up with the
     * put-back yet (the car reads a write about a second late).
     */
    static final class Try {
        /** The note's two numbers in the app's settings. Never in a settings backup. */
        static final String KEY_BEFORE = "cabin_try_before", KEY_LAST = "cabin_try_last";
        /** How long a reading may lag a write. Until then a look doesn't judge the put-back. */
        static final long SETTLE_MS = 3_000;
        /** Put-backs the car didn't take before it's left as it is. */
        static final int MAX_PUTS = 3;

        /** The cabin's light as the service reaches it (a pretend one in CabinLightTest). */
        interface Cabin {
            /** The car is answering. */
            boolean ready();

            /** The colour it shows, as the car numbers it. Anything else is no reading. */
            int colour();

            void show(int raw);
        }

        /** Where the note is kept, across the app being stopped. 0 = nothing noted. */
        interface Note {
            int before();

            int last();

            void put(int before, int last);

            void forget();
        }

        /** A box in this run of the app has a colour on trial in the cabin now. */
        private volatile boolean live;
        /** Put-backs sent for the note that stands, and when the last one went. */
        private int puts;
        private long putAt;

        /** Put-backs sent for the note that stands (the service logs one when this goes up). */
        int puts() {
            return puts;
        }

        /** A colour picked on the strip. before = the colour the cabin had when the box opened.
         *  Nothing is shown when the car isn't answering or there'd be no colour to go back to. */
        void show(Cabin cabin, Note note, int raw, int before) {
            if (!ok(raw) || !ok(before) || !cabin.ready()) return;
            cabin.show(raw);
            note.put(before, raw);
            puts = 0;
            live = true;
        }

        /** The box closed without a colour kept for the cabin, or went away with its page: the
         *  cabin gets the colour it had, and the note stands until a look reads it there. With
         *  the car not answering nothing is sent and a later look puts it back. With nothing
         *  on trial in this run it is only a look. */
        void back(Cabin cabin, Note note, long now) {
            if (!live) {
                leftBehind(cabin, note, now);
                return;
            }
            live = false;
            int before = note.before();
            if (!ok(before) || !cabin.ready()) return;
            put(cabin, before, now);
        }

        private void put(Cabin cabin, int before, long now) {
            cabin.show(before);
            puts++;
            putAt = now;
        }

        /** Keep, for the cabin: the colour on show is the driver's now. The same when the cabin
         *  is given any other colour on purpose (a swatch, a driver switch): nothing goes back. */
        void kept(Note note) {
            live = false;
            puts = 0;
            note.forget();
        }

        /** A look while no box is trying colours (every poll with the car on, and before the
         *  cabin's colour is taken for a driver's own). Returns the colour the cabin counts as
         *  while a put-back is on its way, 0 when what it reads is what counts.
         *  - Just put back: the reading may not have caught up, nothing is judged yet.
         *  - Still on the colour that was on trial: put back (a box that never closed, or a
         *    put-back the car didn't take), MAX_PUTS times at most.
         *  - Anything else it reads: back as it was, or chosen again since. The note goes.
         *  No reading is never taken for "chosen again": the note waits for a look that can tell. */
        int leftBehind(Cabin cabin, Note note, long now) {
            if (live) return 0;
            int before = note.before(), last = note.last();
            if (!ok(before)) return 0;
            if (!cabin.ready()) return 0;
            if (puts > 0 && now - putAt < SETTLE_MS) return before;
            int reads = cabin.colour();
            if (!ok(reads)) return 0;
            if (reads == last && last != before && puts < MAX_PUTS) {
                put(cabin, before, now);
                return before;
            }
            puts = 0;
            note.forget();
            return 0;
        }

        /** The cabin's colour as it counts for a driver (only asked while the car answers): the
         *  one it had while a colour is on trial or a put-back is on its way, otherwise what
         *  it reads, which may be no reading. */
        int counts(Cabin cabin, Note note, long now) {
            if (live && ok(note.before())) return note.before();
            int back = leftBehind(cabin, note, now);
            return back > 0 ? back : cabin.colour();
        }
    }

    /** One step back (-1) or on (+1), stopping at the ends. From no colour: the first. */
    static int step(int raw, int d) {
        if (!ok(raw)) return MIN;
        return Math.max(MIN, Math.min(MAX, raw + d));
    }
}
