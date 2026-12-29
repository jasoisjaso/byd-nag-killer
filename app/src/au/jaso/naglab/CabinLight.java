package au.jaso.naglab;

/**
 * The car's cabin (ambient) light, the parts with no Android in them (CabinLightTest): its
 * colours, 1 to 127, which the app can name, what it draws for each, the More colours strip,
 * the brightness steps, and BYD's own effects that run the light by themselves.
 *
 * Only four numbers have been matched by eye on a car (DriverKeys.IAL_COLOURS: 12 blue, 36
 * teal, 5 purple, 108 pink). What is drawn for a number is what BYD's own light page draws for
 * it. A number nobody has checked is still said as its number, never as a colour word.
 */
final class CabinLight {
    private CabinLight() {
    }

    static final int MIN = 1, MAX = 127;
    /** argb for a number the car doesn't have. */
    static final int NONE = 0;

    /** The swatches on the driver page: the four checked on a car, then the green, yellow,
     *  orange and red of BYD's own light page. */
    static final int[] PRESETS = {12, 36, 5, 108, 56, 86, 94, 103};

    /** The car's lowest brightness is the light off: BYD's own switch-off sends it. */
    static final int OFF = 1;
    /** The brightness steps as the page shows them, the car's 1 to 6. */
    static final String[] STEPS = {"0", "1", "2", "3", "4", "5"};

    /** Which step the car's brightness is, or -1. */
    static int stepOf(int raw) {
        return raw >= OFF && raw < OFF + STEPS.length ? raw - OFF : -1;
    }

    static int rawOf(int step) {
        return OFF + step;
    }

    // ---- BYD's own effects (its light page: dynamic multi-colour and music rhythm). While one is
    // on it runs the light by itself: a colour picked here doesn't stay, and a light switched off
    // is taken to be what brought it back on (owner's car, 25 Dec: both on, the light back about
    // 13 s after off with the brightness still reading 1 and nothing written).

    /** What the car reads and takes for each: 1 on, 2 off. */
    static final int EFFECT_ON = 1, EFFECT_OFF = 2;

    static boolean effectOn(int raw) {
        return raw == EFFECT_ON;
    }

    /** Both effects as one number, so a driver's can be kept: 1 both off, 2 multi-colour, 3 music,
     *  4 both. 0 = the car didn't give both. */
    static final int FX_OFF = 1;

    static int fx(int multi, int music) {
        if (multi != EFFECT_ON && multi != EFFECT_OFF || music != EFFECT_ON && music != EFFECT_OFF) return 0;
        return FX_OFF + (effectOn(multi) ? 1 : 0) + (effectOn(music) ? 2 : 0);
    }

    static boolean fxOk(int fx) {
        return fx >= FX_OFF && fx <= FX_OFF + 3;
    }

    /** What a driver's kept effects want of one of them (0 multi-colour, 1 music). */
    static boolean fxOn(int fx, int which) {
        return fxOk(fx) && (fx - FX_OFF & 1 << which) != 0;
    }

    /** The effects a driver switch sends: the driver's own as they last had them. Not known yet:
     *  off when they have a colour or an off light to show, else 0 = left as they are. A car
     *  that doesn't say what it has now is sent nothing. */
    static int fxFor(int kept, int colour, int bright, int[] now) {
        int off = needsStill(colour, bright) ? FX_OFF : 0;
        if (fxOk(fx(now[0], now[1]))) return fxOk(kept) ? kept : off;
        return effectOn(now[0]) || effectOn(now[1]) ? off : 0;
    }

    /** Does effect `which` need a command to get to fx? Not when it reads right, unless the
     *  opposite was sent a moment ago and is still on its way (pending, 0 = nothing): the car
     *  reads about a second late. Never without a reading. */
    static boolean fxSend(int reads, int pending, int fx, int which) {
        if (reads != EFFECT_ON && reads != EFFECT_OFF) return false;
        boolean on = fxOn(fx, which);
        return effectOn(reads) != on || fxOk(pending) && fxOn(pending, which) != on;
    }

    /** Does this tap ask for a light that stays put? A colour does, and so does off. */
    static boolean needsStill(int colour, int bright) {
        return colour > 0 || bright == OFF;
    }

    /** The page's answer to a tap: result is what the car said about the tap itself, switched =
     *  an effect was on and has been sent off, then what the two read after. */
    static int verdict(int result, boolean switched, int multi, int music) {
        if (result != DriverPage.TOOK || !switched) return result;
        if (effectOn(multi) || effectOn(music)) return DriverPage.EFFECTS_ON;
        return multi == EFFECT_OFF && music == EFFECT_OFF ? DriverPage.EFFECTS_OFF : result;
    }

    /**
     * A driver switch's colour on its way to the cabin (#113). At a switch the cabin's colour
     * is kept as the last driver's, and BYD's own menu changes are kept the same way. That only
     * holds once the colour sent at the switch before has really shown: until then the cabin
     * still has the colour of the driver before, and keeping it gave both drivers the same one.
     * Kept in the app's settings: BYD stops the app at every power-off, and the cabin still has
     * the old colour at the next start. Handler thread. Used for the brightness too.
     */
    static final class Handover {
        /** Under cabin_try_: about this moment on this car, so never in a settings backup. */
        static final String KEY_COLOUR = "cabin_try_switch_colour", KEY_BRIGHT = "cabin_try_switch_bright",
                KEY_FX = "cabin_try_switch_fx";

        interface Keep {
            int sent();

            int before();

            void put(int sent, int before);
        }

        private final Keep keep;
        private int sent, before;

        Handover() {
            this(null);
        }

        Handover(Keep keep) {
            this.keep = keep;
            if (keep == null) return;
            sent = keep.sent();
            before = keep.before();
        }

        private void set(int nowSent, int nowBefore) {
            if (nowSent == sent && nowBefore == before) return;
            sent = nowSent;
            before = nowBefore;
            if (keep != null) keep.put(sent, before);
        }

        /** A switch sent this colour to the cabin (0 = it sent none: the light as it is becomes
         *  the new driver's). */
        void sent(int raw) {
            sent(raw, 0);
        }

        /** The same, with the colour the cabin read just before (0 = no reading). A reading that
         *  is neither is somebody picking a colour (BYD's own menu): that ends the wait, so a car
         *  that never shows the switch colour doesn't stop every later choice being kept. */
        void sent(int raw, int cabinBefore) {
            set(ok(raw) ? raw : 0, ok(raw) && ok(cabinBefore) ? cabinBefore : 0);
        }

        /** The cabin read raw: once it shows what was sent, or a colour somebody picked, it's
         *  that driver's. */
        void read(int raw) {
            if (sent != 0 && settled(raw)) set(0, 0);
        }

        /** A colour was picked on purpose (the driver's page) and the car took it. */
        void chosen() {
            set(0, 0);
        }

        boolean waiting() {
            return sent != 0;
        }

        /** What was sent and hasn't shown yet, 0 = nothing. */
        int pending() {
            return sent;
        }

        /** May the colour the cabin reads now be kept as a driver's own? */
        boolean mayKeep(int raw) {
            return ok(raw) && (sent == 0 || settled(raw));
        }

        private boolean settled(int raw) {
            return ok(raw) && (raw == sent || (before != 0 && raw != before));
        }
    }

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

    /** {car colour, rgb}: what BYD's own light page draws for these numbers. The ones in
     *  between are joined up. */
    private static final int[][] DRAWN = {
            {1, 0xDF85FF}, {5, 0xB123DD}, {12, 0x0024EC}, {16, 0x008BFE}, {17, 0x3690FC}, {28, 0x02DBFE},
            {30, 0x44E8FE}, {31, 0x02F0FC}, {33, 0x38FFFE}, {35, 0x01FCFF}, {36, 0x44FBFE}, {38, 0x90FEFB},
            {48, 0xA8FAD0}, {56, 0x18E032}, {57, 0x53F204}, {61, 0xC0F987}, {66, 0xF2FF74}, {83, 0xFCFA6D},
            {86, 0xFAE800}, {87, 0xF2D144}, {94, 0xFB964B}, {103, 0xFF364E}, {104, 0xFF0048}, {108, 0xF7387A},
            {113, 0xFF8599}, {116, 0xFFFFFF}, {127, 0x65F0FF}};

    /** What to draw for car colour raw, or NONE. */
    static int argb(int raw) {
        if (!ok(raw)) return NONE;
        int i = 0;
        while (raw > DRAWN[i + 1][0]) i++;
        int from = DRAWN[i][1], to = DRAWN[i + 1][1], out = 0xFF000000;
        float f = (raw - DRAWN[i][0]) / (float) (DRAWN[i + 1][0] - DRAWN[i][0]);
        for (int k = 0; k < 24; k += 8) {
            int x = (from >> k) & 255, y = (to >> k) & 255;
            out |= Math.round(x + (y - x) * f) << k;
        }
        return out;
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
