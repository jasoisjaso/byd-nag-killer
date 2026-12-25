package au.jaso.naglab;

import java.util.List;

/**
 * The Who's driving box and the driver button, the parts with no Android in them
 * (DriverStartTest). The box comes up top centre at a start (when picked) and from the driver
 * button: two tiles, a close button, and a bar that runs out. Closing it, a tap outside it, the
 * time running out and a tap on who's already driving all do the same thing: nothing changes.
 *
 * A tile says what switching to that driver brings: their seat position, cabin light and
 * temperature. Only what was really kept for them is said; a value the app doesn't have is
 * left out, never shown as 0 or as a default.
 */
final class DriverStart {
    private DriverStart() {
    }

    // ---- How long the box waits at a start

    /** The choices, in seconds; 0 = no box at a start (the name bar instead). */
    static final int[] BOX_SECS = {0, 10, 20, 30, 60};
    /** A second driver added from now on starts with the box, this long. */
    static final int NEW_BOX_SECS = 20;

    /** From the switch and the time the app has kept since 0.10.10 (#38, #66). */
    static int boxSecs(boolean picked, int secs) {
        if (!picked) return 0;
        for (int k : BOX_SECS) if (k > 0 && k == secs) return secs;
        return BOX_SECS[1];
    }

    // ---- The driver button

    static final int BUTTON_OFF = 0, BUTTON_HOME = 1, BUTTON_ALWAYS = 2;

    /** on = the switch kept since driver profiles began; where = the newer choice. A button
     *  that was on before there was a choice showed over every app, so with nothing kept it
     *  is Always: an update never moves it. Home only is written for a second driver added
     *  from 0.10.25 on (Drivers.add), and when it's picked. */
    static int button(boolean on, int where) {
        if (!on) return BUTTON_OFF;
        return where == BUTTON_HOME ? BUTTON_HOME : BUTTON_ALWAYS;
    }

    /** May the button float now? front / home = the app in front and the car's home screen app
     *  (Foreground), null when that can't be known. */
    static boolean buttonShown(int mode, boolean canFloat, boolean appOpen, String front, String home) {
        if (mode == BUTTON_OFF || !canFloat || appOpen) return false;
        // Home only is the mini window's rule: what's in front unknown = shown, as before
        return Live.miniShown(mode != BUTTON_ALWAYS, front, home);
    }

    /** When the button goes, does a Who's driving box that is up go with it? Only when
     *  nothing may float any more. Another app in front (Home only), the app's own page open
     *  and the button switched off are the button's reasons, not the box's: the box stays
     *  until it's closed or its time runs out, so a start still gets the "Driving: name" bar
     *  after it, which is where the driver is told what they keep off (docs/adr/0002). */
    static boolean boxGoesWithButton(boolean canFloat) {
        return !canFloat;
    }

    // ---- A tap on a tile

    static final int CLOSE = 0, SWITCH = 1;

    static int tap(int tile, int current) {
        return tile == current ? CLOSE : SWITCH;
    }

    // ---- The countdown

    /** Whole seconds left of secs, shownAt and now on the same clock (ms). */
    static int secsLeft(long shownAt, long now, int secs) {
        long gone = Math.max(0, now - shownAt) / 1000;
        return (int) Math.max(0, secs - gone);
    }

    /** How much of the bar is left, 1 (just shown) to 0 (time's up). */
    static float barLeft(long shownAt, long now, int secs) {
        if (secs <= 0) return 0f;
        float gone = Math.max(0, now - shownAt) / (secs * 1000f);
        return Math.max(0f, 1f - gone);
    }

    /** "Jaso stays in 20 s". */
    static String stays(String name, int left) {
        return Words.f("drv_box_stays", name, left);
    }

    // ---- What a tile says. null or "" = say nothing.

    static String state(boolean current) {
        return Words.t(current ? "dp_driving_now" : "drv_box_tap");
    }

    /** Their seat memory position, when the car has seat memory and theirs was saved. */
    static String seat(boolean seatMemory, boolean saved, int n) {
        return seatMemory && saved ? Words.f("drv_position", n) : null;
    }

    /** follows = the cabin light is each driver's own; kept = their colour as the car numbers it. */
    static String light(boolean follows, int kept) {
        return follows && CabinLight.ok(kept) ? CabinLight.name(kept) : null;
    }

    static String temp(boolean follows, int kept) {
        return follows && DriverKeys.tempOk(kept) ? kept + "\u00B0" : null;
    }

    /** The safety systems this driver keeps off, every one named (docs/adr/0002). */
    static String safety(boolean current, List<String> off) {
        return current ? "" : DriverKeys.safetyLine(off, Words.t("drv_safety_kept_off"));
    }
}
