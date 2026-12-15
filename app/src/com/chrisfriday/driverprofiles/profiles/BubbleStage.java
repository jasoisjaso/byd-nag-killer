package com.chrisfriday.driverprofiles.profiles;

/**
 * Where the "Loaded" bubble is, and for how long. There is only ever one. It can sit in three places: the app's own screen, a floating window over
 * whatever else is showing, or a small screen of its own. This module decides which; {@link Hosts} only draws it there and takes it away, and
 * {@link LoadedBubble} says what is written in it.
 *
 * The rules (spec 7.1): with the app in front it is the app's own. Otherwise it floats while the car is parked and the app may draw over others, and
 * is a screen of its own if not. It moves with the driver into and out of the app, keeping the time it has left. Out of Park nothing new appears
 * outside the app (a window or a screen could cover the reverse camera, spec 4.4), and a floating one goes.
 *
 * THE INTERFACE: {@link #show}, {@link #late}, {@link #appShown}, {@link #appHidden}, {@link #leftPark}, {@link #dismiss}, {@link #screenClosed}.
 * Every call, and every call it makes, is on one thread. No Android in it, so it is tested on the Mac.
 */
public final class BubbleStage {
    public enum Place { APP, FLOATING, SCREEN }

    /** What to draw. */
    public static final class Bubble {
        public final ProfileLoader.Result result;
        /** How long it has from now, and the whole time it was given when it was announced: a bubble that moved starts its bar part-way. */
        public final long stays, of;
        /** Whether it offers Undo; decided when it was announced, so moving it does not take the button away. */
        public final boolean undo;

        Bubble(ProfileLoader.Result result, long stays, long of, boolean undo) {
            this.result = result;
            this.stays = stays;
            this.of = of;
            this.undo = undo;
        }
    }

    /** The head unit, as far as the bubble is concerned. */
    public interface Hosts {
        /** The app's own screen is showing. */
        boolean appVisible();
        /** The app may draw over other apps. */
        boolean mayFloat();
        /** Read from the car now. */
        boolean parked();
        /** Draw the bubble there, in place of whatever that place shows. @return false when it could not be drawn */
        boolean put(Place at, Bubble bubble);
        /** Take it away at once. */
        void take(Place at);
        /** Its time is up: take it away with its animation. */
        void leave(Place at);
    }

    /** With less time than this left, moving a bubble would only flash it. */
    private static final long WORTH_MOVING_MS = 1000;

    private final Hosts hosts;
    private final Scheduler clock;

    /** The announced bubble, until its time is up or it is dismissed. {@link #at} is null while it is nowhere to be seen. */
    private ProfileLoader.Result result;
    private long until, whole;
    private boolean undo;
    private Place at;
    /** Bumped by every announcement, so an earlier one's time running out leaves a later one alone. */
    private int generation;

    /** @param clock the same clock as the Load's {@link ProfileLoader.Result#at} */
    public BubbleStage(Hosts hosts, Scheduler clock) {
        this.hosts = hosts;
        this.clock = clock;
    }

    /** A Load: show its bubble. */
    public void show(ProfileLoader.Result r) {
        announce(r);
        if (hosts.appVisible()) move(Place.APP);
        else move(hosts.parked() && hosts.mayFloat() ? Place.FLOATING : Place.SCREEN);
    }

    /** A problem came in after the Load: show its bubble again. A bubble screen that is already up is drawn again in place. */
    public void late(ProfileLoader.Result r) {
        announce(r);
        if (hosts.appVisible()) move(Place.APP);
        else if (at == Place.SCREEN) move(Place.SCREEN);
        else if (hosts.parked()) move(hosts.mayFloat() ? Place.FLOATING : Place.SCREEN);
        else move(null);
    }

    /** The app's screen has appeared, or has been drawn again. */
    public void appShown() {
        if (worthMoving()) move(Place.APP);
        else if (at != Place.APP) move(null);
    }

    /** The app's screen has gone. Only the floating window is followed out to: no screen is started behind the driver's back. */
    public void appHidden() {
        if (at != Place.APP) return;
        move(worthMoving() && hosts.parked() && hosts.mayFloat() ? Place.FLOATING : null);
    }

    /** The car left Park, switched off or entered a special mode: nothing stays floating. The app can still show it while it has time. */
    public void leftPark() {
        if (at == Place.FLOATING) move(null);
    }

    /** Done with (Undo was pressed). */
    public void dismiss() {
        move(null);
        result = null;
        generation++;
    }

    /** The bubble's own screen was closed by something other than this module. */
    public void screenClosed() {
        if (at == Place.SCREEN) at = null;
    }

    private void announce(ProfileLoader.Result r) {
        long now = clock.now();
        result = r;
        undo = LoadedBubble.offersUndo(r, now);
        whole = LoadedBubble.shownFor(r, now);
        until = now + whole;
        final int mine = ++generation;
        clock.after(whole, () -> {
            if (mine != generation) return;
            if (at != null) hosts.leave(at);
            at = null;
            result = null;
        });
    }

    private boolean worthMoving() { return result != null && !result.undone && until - clock.now() >= WORTH_MOVING_MS; }

    /** Take it from where it is, if that is somewhere else, and draw it at `to` (nowhere when null). */
    private void move(Place to) {
        if (at != null && at != to) hosts.take(at);
        at = to != null && hosts.put(to, new Bubble(result, until - clock.now(), whole, undo)) ? to : null;
    }
}
