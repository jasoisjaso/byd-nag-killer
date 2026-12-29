package au.jaso.naglab;

/**
 * The cabin light's 127 colours: which the app names, what it draws for each, and where each
 * sits on the More colours strip.
 */
public final class CabinLightTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static float hueOf(int argb) {
        float r = ((argb >> 16) & 255) / 255f, g = ((argb >> 8) & 255) / 255f, b = (argb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        if (d == 0) return 0;
        float h = max == r ? ((g - b) / d) % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
        h *= 60;
        return h < 0 ? h + 360 : h;
    }

    /** A pretend cabin: it shows what it is told while the car answers, and reads it back. */
    static final class Cabin implements CabinLight.Try.Cabin {
        boolean ready = true;
        int colour;
        boolean reads = true;   // false: the car gives no reading for the colour
        int lags;               // the reading still says this (the car reads a write about a second late); 0 = it has caught up
        boolean refuses;        // the car doesn't take the next colour it is sent
        final java.util.List<Integer> shown = new java.util.ArrayList<>();

        Cabin(int colour) {
            this.colour = colour;
        }

        @Override
        public boolean ready() {
            return ready;
        }

        @Override
        public int colour() {
            return !reads ? 0 : lags > 0 ? lags : colour;
        }

        @Override
        public void show(int raw) {
            if (!refuses) colour = raw;
            shown.add(raw);
        }
    }

    /** The note as the app keeps it: it outlives the app being stopped. */
    static final class Note implements CabinLight.Try.Note {
        int before, last;

        @Override
        public int before() {
            return before;
        }

        @Override
        public int last() {
            return last;
        }

        @Override
        public void put(int b, int l) {
            before = b;
            last = l;
        }

        @Override
        public void forget() {
            before = last = 0;
        }
    }

    /** More colours shows each colour in the cabin as it's picked. The colour the cabin had
     *  goes back unless one is kept: also when the box never gets to say so, because the car
     *  was switched off or the app stopped with it open (review 25 Dec: the colour on trial
     *  stayed, and was then taken for the driver's own). */
    private static void tryingColours() {
        final long t = 1_000_000L, settle = CabinLight.Try.SETTLE_MS;

        // Back: the cabin gets what it had. The note stands until a look reads it back there.
        Cabin cabin = new Cabin(36);
        Note note = new Note();
        CabinLight.Try box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        box.show(cabin, note, 62, 36);
        check(cabin.colour == 62 && note.before == 36 && note.last == 62, "a colour on trial shows in the cabin, and what the cabin had is noted (" + cabin.colour + ", note " + note.before + "/" + note.last + ")");
        check(box.counts(cabin, note, t) == 36, "while one is on trial, the cabin's colour still counts as the one it had (" + box.counts(cabin, note, t) + ")");
        check(box.leftBehind(cabin, note, t) == 0 && cabin.colour == 62, "...and a look from the poll leaves the trial alone");
        box.back(cabin, note, t);
        check(cabin.colour == 36 && cabin.shown.size() == 3, "Back: the cabin has its colour again (" + cabin.colour + ")");
        // the car reads a write about a second late: until then the reading is still the colour
        // that was on trial, and it must not be taken for the cabin's (or the driver's) own
        cabin.lags = 62;
        check(box.counts(cabin, note, t + 500) == 36 && cabin.shown.size() == 3, "just after Back the reading lags: it counts as the colour put back, and nothing more is sent");
        cabin.lags = 0;
        check(box.leftBehind(cabin, note, t + settle) == 0 && note.before == 0 && note.last == 0, "a look that reads it back there: nothing left noted");
        check(box.counts(cabin, note, t + settle + 1) == 36 && cabin.shown.size() == 3, "...and from then it counts as what it reads");

        // Back, and the car didn't take it: the next look sends it again, a few times at most
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        cabin.refuses = true;
        box.back(cabin, note, t);
        check(cabin.colour == 61 && note.before == 36, "Back the car didn't take: still noted");
        cabin.refuses = false;
        check(box.leftBehind(cabin, note, t + settle) == 36 && cabin.colour == 36 && box.puts() == 2, "...the next look sends it again (" + cabin.colour + ")");
        check(box.leftBehind(cabin, note, t + 2 * settle) == 0 && note.before == 0, "...and the look after that finds it there");
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        cabin.refuses = true;
        box.back(cabin, note, t);
        long at = t;
        for (int i = 0; i < 10; i++) box.leftBehind(cabin, note, at += settle);
        check(cabin.shown.size() == 1 + CabinLight.Try.MAX_PUTS && note.before == 0, "a car that never takes it back: " + CabinLight.Try.MAX_PUTS + " tries, then left as it is (" + (cabin.shown.size() - 1) + " sent)");
        check(box.counts(cabin, note, at + settle) == 61, "...and it counts as what it reads");

        // Keep: the colour on show is the driver's, nothing goes back
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        box.kept(note);
        check(cabin.colour == 61 && note.before == 0 && box.counts(cabin, note, t) == 61, "Keep: the colour stays and counts, nothing left noted");
        check(box.leftBehind(cabin, note, t + settle) == 0 && cabin.colour == 61, "...and no later look undoes it");

        // The app is stopped with the box open (the car switched off): a new run finds the
        // note, and the cabin still on the colour that was on trial
        cabin = new Cabin(36);
        note = new Note();
        new CabinLight.Try().show(cabin, note, 61, 36);
        CabinLight.Try next = new CabinLight.Try();   // the app, started again
        check(next.leftBehind(cabin, note, t) == 36 && cabin.colour == 36 && next.puts() == 1, "stopped mid-trial: the next run puts back what the cabin had (" + cabin.colour + ")");
        check(next.leftBehind(cabin, note, t + 500) == 36 && cabin.shown.size() == 2, "...once, and it counts as that colour while the reading catches up");
        check(next.leftBehind(cabin, note, t + settle) == 0 && note.before == 0 && cabin.shown.size() == 2, "...and the note goes when a look reads it there");
        // ...and the colour is never taken for the driver's own on the way
        cabin = new Cabin(36);
        note = new Note();
        new CabinLight.Try().show(cabin, note, 61, 36);
        next = new CabinLight.Try();
        check(next.counts(cabin, note, t) == 36 && cabin.colour == 36, "stopped mid-trial, then the driver page reads the cabin: it counts as what it had, and is put back (" + next.counts(cabin, note, t) + ")");
        // stopped just after Back: the colour went back, only the look that drops the note is owed
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        box.back(cabin, note, t);
        next = new CabinLight.Try();
        check(next.leftBehind(cabin, note, t) == 0 && cabin.shown.size() == 2 && note.before == 0, "stopped just after Back: the cabin is as it was, nothing sent, the note dropped");
        // the cabin was changed by someone since (BYD's own menu): that's theirs, it stays
        cabin = new Cabin(36);
        note = new Note();
        new CabinLight.Try().show(cabin, note, 61, 36);
        cabin.colour = 108;
        next = new CabinLight.Try();
        check(next.leftBehind(cabin, note, t) == 0 && cabin.colour == 108 && note.before == 0, "stopped mid-trial, the cabin changed since: left as it is, the note dropped (" + cabin.colour + ")");
        check(next.counts(cabin, note, t) == 108, "...and it counts as what it reads");
        // no reading is not "changed": the note waits for a look that can tell
        cabin = new Cabin(36);
        note = new Note();
        new CabinLight.Try().show(cabin, note, 61, 36);
        cabin.reads = false;
        next = new CabinLight.Try();
        check(next.leftBehind(cabin, note, t) == 0 && note.before == 36 && cabin.shown.size() == 1, "stopped mid-trial, the cabin gives no reading: nothing done, the note kept");
        check(next.counts(cabin, note, t) == 0, "...and no reading stays no reading");
        cabin.reads = true;
        check(next.leftBehind(cabin, note, t + 1) == 36 && cabin.colour == 36, "...and put back at the look that can read it");
        // the car isn't answering yet at the next start: the same
        cabin = new Cabin(36);
        note = new Note();
        new CabinLight.Try().show(cabin, note, 61, 36);
        cabin.ready = false;
        next = new CabinLight.Try();
        check(next.leftBehind(cabin, note, t) == 0 && note.before == 36, "stopped mid-trial, the car not answering yet: the note waits");
        cabin.ready = true;
        check(next.leftBehind(cabin, note, t + 1) == 36, "...and it's put back once it answers");

        // The box's page goes away in the same run (the screen turned): that is a Back
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        box.back(cabin, note, t);
        box.back(cabin, note, t + 1);   // and the box's own close after it changes nothing
        check(cabin.colour == 36 && cabin.shown.size() == 2, "the page went away with the box open: put back, once");
        // Back while the car isn't answering: the note stays, and the next look puts it back
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        cabin.ready = false;
        box.back(cabin, note, t);
        check(cabin.colour == 61 && note.before == 36, "Back with the car not answering: still noted");
        cabin.ready = true;
        check(box.leftBehind(cabin, note, t + 1) == 36 && cabin.colour == 36, "...and put back at the next look");
        // A Back with nothing on trial never writes to the cabin, a note from an earlier run included
        cabin = new Cabin(36);
        note = new Note();
        new CabinLight.Try().show(cabin, note, 61, 36);
        cabin.colour = 108;   // changed since, in BYD's menu
        new CabinLight.Try().back(cabin, note, t);   // the app opened and closed in the next run
        check(cabin.colour == 108, "a page closing in a later run doesn't undo a colour chosen since (" + cabin.colour + ")");
        // A new box in the same run starts its own note, the old one's count with it
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        box.show(cabin, note, 61, 36);
        box.back(cabin, note, t);
        box.show(cabin, note, 70, 36);
        check(box.puts() == 0 && note.last == 70 && box.counts(cabin, note, t + 1) == 36, "tried again straight after Back: on trial again, the cabin's own colour unchanged");
        box.back(cabin, note, t + 2);
        check(cabin.colour == 36, "...and Back again puts it back");

        // Nothing goes to the cabin, and nothing is noted, when the car isn't answering or
        // the colour the cabin had isn't known (then it couldn't be put back)
        cabin = new Cabin(36);
        note = new Note();
        box = new CabinLight.Try();
        cabin.ready = false;
        box.show(cabin, note, 61, 36);
        cabin.ready = true;
        box.show(cabin, note, 61, 0);
        box.show(cabin, note, 0, 36);
        box.show(cabin, note, 128, 36);
        check(cabin.shown.isEmpty() && note.before == 0, "car not answering, or no colour to go back to, or not a colour: nothing shown, nothing noted");
        box.back(cabin, note, t);
        check(cabin.shown.isEmpty(), "...so nothing to put back");
    }

    /** The car's lowest step is the light off (owner's car, 25 Dec; BYD's own switch-off sends
     *  it too), so it reads 0 on the page and the rest count up from there. */
    private static void brightnessWords() {
        check(java.util.Arrays.toString(CabinLight.STEPS).equals("[0, 1, 2, 3, 4, 5]"), "the steps read 0 to 5");
        check(CabinLight.stepOf(1) == 0 && CabinLight.stepOf(6) == 5 && CabinLight.stepOf(0) == -1 && CabinLight.stepOf(7) == -1, "which step the car's 1 to 6 is; no reading is none");
        check(CabinLight.rawOf(0) == CabinLight.OFF && CabinLight.OFF == 1 && CabinLight.rawOf(5) == 6, "what a step sends");
    }

    /** BYD's multi-colour and music effects run the light by themselves: a colour doesn't hold
     *  and an off light comes back on. 1 = on, 2 = off, anything else isn't known. */
    private static void bydEffects() {
        check(CabinLight.effectOn(1) && !CabinLight.effectOn(2), "1 is on, 2 is off");
        check(!CabinLight.effectOn(0) && !CabinLight.effectOn(Integer.MIN_VALUE) && !CabinLight.effectOn(3), "no reading is not on: nothing is switched off for it");
        // which taps they are in the way of: a colour, and off. Not a brighter or dimmer step.
        check(CabinLight.needsStill(36, 0) && CabinLight.needsStill(0, CabinLight.OFF) && !CabinLight.needsStill(0, 4), "a colour or off needs them off, a brightness doesn't");
        int took = DriverPage.TOOK, no = DriverPage.DIDNT_TAKE;
        check(CabinLight.verdict(took, false, 2, 2) == took, "they were off: only what the car says about the tap");
        check(CabinLight.verdict(took, true, 2, 2) == DriverPage.EFFECTS_OFF, "switched off, and read off: said");
        check(CabinLight.verdict(took, true, 1, 2) == DriverPage.EFFECTS_ON && CabinLight.verdict(took, true, 2, 1) == DriverPage.EFFECTS_ON, "one still reads on: said");
        check(CabinLight.verdict(took, true, 0, 2) == took, "no reading after: neither off nor on is claimed");
        check(CabinLight.verdict(no, true, 2, 2) == no, "the tap itself didn't go in: that comes first");
        // each driver has their own: multi-colour, music, both or neither
        int none = CabinLight.fx(2, 2), multi = CabinLight.fx(1, 2), music = CabinLight.fx(2, 1), both = CabinLight.fx(1, 1);
        check(none == CabinLight.FX_OFF && CabinLight.fxOn(multi, 0) && !CabinLight.fxOn(multi, 1) && !CabinLight.fxOn(music, 0)
                && CabinLight.fxOn(music, 1) && CabinLight.fxOn(both, 0) && CabinLight.fxOn(both, 1), "kept as one number and read back out of it");
        check(CabinLight.fx(0, 0) == 0 && CabinLight.fx(1, 0) == 0 && CabinLight.fx(Integer.MIN_VALUE, 2) == 0, "no reading is not kept");
        int[] on = {1, 1}, off = {2, 2}, dumb = {0, 0}, half = {1, 0};
        check(CabinLight.fxFor(both, 36, 4, off) == both, "a driver who had both on gets both back");
        check(CabinLight.fxFor(none, 36, 4, on) == none && CabinLight.fxFor(none, 0, 4, on) == none, "a driver without them gets them off");
        check(CabinLight.fxFor(0, 36, 4, on) == none && CabinLight.fxFor(0, 0, 4, on) == 0, "not known yet: off for a colour, else left alone");
        check(CabinLight.fxFor(both, 36, 4, dumb) == 0, "a car that doesn't say is never sent an effect");
        check(CabinLight.fxSend(1, 0, none, 0) && !CabinLight.fxSend(2, 0, none, 0) && !CabinLight.fxSend(0, 0, both, 0), "sent when it reads wrong, never without a reading");
        check(CabinLight.fxSend(1, none, multi, 0) && CabinLight.fxSend(1, none, none, 0), "still reads on with off on its way: on goes out again, and so does off");
        check(CabinLight.fxFor(both, 36, 4, half) == none, "half an answer: the one that's on goes off, as before");
    }

    /** #113 (m1ckyb): at a driver switch the cabin's colour is kept as the last driver's. When
     *  the colour sent at the switch before never showed (BYD's effects on, or the car didn't
     *  take it), the cabin still has the driver before's colour, and keeping it gave both drivers
     *  the same one. */
    private static void driverSwitchHandover() {
        // his car: driver 1 blue 12, driver 2 pink 108, and the cabin never takes a colour
        CabinLight.Handover h = new CabinLight.Handover();
        check(h.mayKeep(12) && !h.waiting(), "nothing sent yet: the cabin's colour is the driver's");
        h.sent(108);                       // switch to driver 2
        h.read(12);                        // read back: still blue
        check(h.waiting(), "pink never showed: still waiting for it");
        check(!h.mayKeep(12), "switch back to driver 1: the blue isn't driver 2's, so it isn't kept for them");
        check(!h.mayKeep(0) && !h.mayKeep(-1), "no reading is never kept");
        // the car takes it
        h = new CabinLight.Handover();
        h.sent(108);
        h.read(108);
        check(!h.waiting() && h.mayKeep(108), "pink showed: it's driver 2's from here");
        check(h.mayKeep(50), "after that, a colour picked in BYD's own menu is theirs too");
        // a reading that hasn't caught up yet, then has
        h = new CabinLight.Handover();
        h.sent(36);
        h.read(12);
        h.read(36);
        check(!h.waiting(), "a late read-back that catches up clears the wait");
        // a colour the driver picks on purpose and the car takes ends the wait
        h = new CabinLight.Handover();
        h.sent(36);
        h.chosen();
        check(!h.waiting() && h.mayKeep(5), "a colour picked on the page ends the wait");
        // a switch that sends nothing (the driver has no colour yet: the light becomes theirs)
        h = new CabinLight.Handover();
        h.sent(36);
        h.sent(0);
        check(!h.waiting() && h.mayKeep(36), "nothing sent at the next switch: the cabin's colour is the new driver's");
        // review: a car that never shows the switch colour must not stop BYD-menu colours being
        // kept for good. A reading that is neither the cabin's colour before the switch nor the
        // one sent is someone picking a colour: that ends the wait and is theirs.
        h = new CabinLight.Handover();
        h.sent(108, 12);                   // cabin was blue 12, pink 108 sent, never shows
        h.read(12);
        check(h.waiting() && !h.mayKeep(12), "still blue: waiting, blue not kept");
        h.read(56);                        // driver turns the effects off and picks green in BYD's menu
        check(!h.waiting() && h.mayKeep(56), "green picked in BYD's menu: the wait is over and green is theirs");
        h = new CabinLight.Handover();
        h.sent(108, 12);
        h.read(0);
        check(h.waiting(), "no reading doesn't end the wait");
        // the car goes off before the colour showed: BYD stops the app, the cabin is still blue
        final int[] kept = new int[2];
        CabinLight.Handover.Keep keep = new CabinLight.Handover.Keep() {
            @Override
            public int sent() {
                return kept[0];
            }

            @Override
            public int before() {
                return kept[1];
            }

            @Override
            public void put(int sent, int before) {
                kept[0] = sent;
                kept[1] = before;
            }
        };
        new CabinLight.Handover(keep).sent(108, 12);
        h = new CabinLight.Handover(keep);   // the next start
        check(h.waiting() && !h.mayKeep(12), "next start: the blue still isn't driver 2's");
        h.read(108);
        check(!new CabinLight.Handover(keep).waiting(), "it showed: nothing waits at the start after");
    }

    public static void main(String[] a) {
        // Names: only the four colours matched by eye on a car have one (12 blue, 36 teal,
        // 5 purple, 108 pink). Every other number is said as its number, never as a colour word.
        check(CabinLight.name(12).equals("Blue") && CabinLight.name(36).equals("Teal")
                && CabinLight.name(5).equals("Purple") && CabinLight.name(108).equals("Pink"), "the four car-checked colours have their names");
        check(CabinLight.name(52).equals("Car colour 52") && CabinLight.name(98).equals("Car colour 98")
                && CabinLight.name(61).equals("Car colour 61"), "a colour nobody has checked on a car is its number (" + CabinLight.name(52) + ")");
        check(CabinLight.checked(12) && CabinLight.checked(108) && !CabinLight.checked(52) && !CabinLight.checked(0), "checked: only those four");

        // The eight swatches: the four checked first, then green, yellow, orange and red
        check(java.util.Arrays.toString(CabinLight.PRESETS).equals("[12, 36, 5, 108, 56, 86, 94, 103]"), "eight swatches, the checked four first");
        check(CabinLight.preset(36) == 1 && CabinLight.preset(103) == 7 && CabinLight.preset(61) == -1 && CabinLight.preset(0) == -1,
                "which swatch a car colour is, or none");

        // What's drawn is what BYD's own light page draws for the number (owner's car, 25 Dec:
        // 86 was drawn orange and shone yellow, 98 was drawn red and shone orange)
        int[][] byd = {{12, 0x0024EC}, {36, 0x44FBFE}, {5, 0xB123DD}, {108, 0xF7387A}, {56, 0x18E032}, {86, 0xFAE800},
                {94, 0xFB964B}, {103, 0xFF364E}, {1, 0xDF85FF}, {127, 0x65F0FF}};
        for (int[] n : byd) {
            check(CabinLight.argb(n[0]) == (0xFF000000 | n[1]), "colour " + n[0] + " is drawn #" + Integer.toHexString(CabinLight.argb(n[0])) + ", BYD's is " + Integer.toHexString(n[1]));
        }
        // in between: near enough to tell yellow from orange and white from pink
        int[][] near = {{20, 0x02A7FF}, {52, 0x6EEEA1}, {75, 0xFCF588}, {90, 0xF1B934}, {98, 0xFC7B4F}, {118, 0xF3FEFF}, {122, 0xC9F7FF}};
        for (int[] n : near) {
            int d = CabinLight.argb(n[0]), off = 0;
            for (int k = 0; k < 24; k += 8) off = Math.max(off, Math.abs(((d >> k) & 255) - ((n[1] >> k) & 255)));
            check(off <= 50, "colour " + n[0] + " is drawn #" + Integer.toHexString(d) + ", " + off + " off BYD's " + Integer.toHexString(n[1]));
        }
        float g = hueOf(CabinLight.argb(56)), y = hueOf(CabinLight.argb(86)), o = hueOf(CabinLight.argb(94)), r = hueOf(CabinLight.argb(103));
        check(g > 100 && g < 150 && y > 45 && y < 65 && o > 15 && o < 40 && (r < 10 || r > 345),
                "the other four swatches are green, yellow, orange and red (" + g + " " + y + " " + o + " " + r + ")");
        for (int n = 1; n <= 127; n++) check((CabinLight.argb(n) >>> 24) == 255, "colour " + n + " is opaque");
        // a number the car doesn't have is never drawn as a colour
        check(CabinLight.argb(0) == CabinLight.NONE && CabinLight.argb(128) == CabinLight.NONE && CabinLight.argb(-5) == CabinLight.NONE,
                "0, 128 or a negative: no colour to draw");

        // The strip: 1 at the left edge, 127 at the right, and back again
        check(CabinLight.at(0f) == 1 && CabinLight.at(1f) == 127 && CabinLight.at(0.5f) == 64, "strip: ends and middle");
        check(CabinLight.at(-0.3f) == 1 && CabinLight.at(1.4f) == 127, "strip: a finger off either end stays on the last colour");
        check(CabinLight.at(Float.NaN) == 1, "strip: no position is the first colour, not a crash");
        check(CabinLight.where(1) == 0f && CabinLight.where(127) == 1f && Math.abs(CabinLight.where(64) - 0.5f) < 0.001f, "strip: where a colour sits");
        for (int n = 1; n <= 127; n++) {
            if (CabinLight.at(CabinLight.where(n)) != n) {
                check(false, "strip: colour " + n + " comes back as " + CabinLight.at(CabinLight.where(n)));
                break;
            }
        }
        // - and +: one at a time, stopping at the ends
        check(CabinLight.step(36, 1) == 37 && CabinLight.step(36, -1) == 35, "one step on, one step back");
        check(CabinLight.step(127, 1) == 127 && CabinLight.step(1, -1) == 1, "the ends don't wrap");
        check(CabinLight.step(0, 1) == 1 && CabinLight.step(0, -1) == 1, "a step from no colour starts at the first");

        tryingColours();
        brightnessWords();
        bydEffects();
        driverSwitchHandover();

        System.out.println("CabinLightTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
