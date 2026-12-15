package com.chrisfriday.driverprofiles.profiles;

import java.util.function.Consumer;

/**
 * The "Home screen card" switch in Settings: whether the card is being added or removed, how that went, and from those and what the car has, what the
 * switch shows. The work itself is the app's (HomeCardAddon); it reports here, and the screen showing the switch watches ({@link Watched}). Pure Java,
 * tested on the Mac (CardSwitchTest).
 *
 * THE INTERFACE: {@link #begin}, {@link #say} and {@link #end} for the work; {@link #shown} and {@link #leftSettings} for the screen.
 */
public final class CardSwitch extends Watched {
    /** What the car has. TAKEN: an app of the add-on's name that isn't ours (BYD's own), so this car can't have the card. */
    public enum Card { READY, NOT_INSTALLED, TAKEN }

    /** What the switch shows. */
    public static final class Shown {
        public final boolean on, tappable;
        /** This car can never have the card: the whole row is greyed. */
        public final boolean taken;
        /** The line under the title. */
        public final String line;

        private Shown(boolean on, boolean tappable, boolean taken, String line) {
            this.on = on;
            this.tappable = tappable;
            this.taken = taken;
            this.line = line;
        }
    }

    private boolean busy, adding;
    /** What is happening, or what went wrong last time; null when there is nothing to say. */
    private String note;
    /** How the last work ended has been on a screen. */
    private boolean seen;

    public CardSwitch(Consumer<Runnable> post) { super(post); }

    /** Adding or removing starts. @return false, and nothing changes, while earlier work is still going */
    public synchronized boolean begin(boolean add) {
        if (busy) return false;
        busy = true;
        adding = add;
        note = Lang.t(add ? "homecard.adding" : "homecard.removing");
        return true;
    }

    /** Something the driver should know while it works. Any thread. */
    public void say(String words) {
        synchronized (this) { note = words; }
        changed();
    }

    /** The work is over. @param problem why it did not happen, or null when it did. Any thread. */
    public void end(String problem) {
        synchronized (this) {
            busy = false;
            note = problem;
            seen = false;
        }
        changed();
    }

    /** What to draw now. While working, the switch shows where it is heading; otherwise what the car has. */
    public synchronized Shown shown(Card car) {
        boolean on = busy ? adding : car == Card.READY;
        boolean taken = car == Card.TAKEN;
        String line = note != null ? note : Lang.t(taken ? "homecard.taken" : on ? "homecard.on" : "homecard.off");
        if (!busy && note != null) seen = true;
        return new Shown(on, !taken && !busy, taken, line);
    }

    /** The driver has left Settings: a problem they have had in front of them is not repeated when they come back. */
    public synchronized void leftSettings() {
        if (!busy && seen) note = null;
    }
}
