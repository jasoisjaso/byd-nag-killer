package au.jaso.naglab;

/**
 * Side camera on the dash (#101): the rules, no Android in here. Which side's camera shows, when
 * the cameras run at all, and when a picture is too old to show.
 *
 * The cameras only run in D, so BYD's own reverse and parking views always find them free.
 * getTurnLightState reads 1 off, 2 or 3 left, 4 or 5 right, 6 hazards (BYD's own
 * BYDAutoLightDevice.TURN_LIGHT_*; seen on the owner's car, 1 Jan). Anything else (both sides:
 * hazards) shows nothing. One thread uses an instance: the dash loop.
 */
final class SideCamPlan {
    static final int NONE = 0, LEFT = 1, RIGHT = 2;
    static final int GEAR_D = 4, GEAR_P = 1;
    /** Stays up this long after the indicator stops, so a three-flash tap still gives a look. */
    static final long LINGER_MS = 1_500;
    /** A picture older than this is taken down: a frozen one looks live. */
    static final long FRESH_MS = 300;
    /** In D this long before the cameras start (not while passing through D). */
    static final long SETTLE_MS = 1_000;
    /** A gear or indicator reading that comes back empty counts as the last one for this long. */
    static final long BLIND_MS = 500;

    private int shown = NONE;
    private long litAt, dSince = -1, gearAt = -1;

    /** The side a turn light reading means. */
    static int side(int turn) {
        return turn == 2 || turn == 3 ? LEFT : turn == 4 || turn == 5 ? RIGHT : NONE;
    }

    /** Should the cameras be running? gear < 0 = no reading. */
    boolean cameras(int gear, long now) {
        if (gear >= 0) {
            gearAt = now;
            if (gear != GEAR_D) dSince = -1;
            else if (dSince < 0) dSince = now;
        } else if (gearAt < 0 || now - gearAt > BLIND_MS) {
            dSince = -1;   // not known to be in D any more
        }
        return dSince >= 0 && now - dSince >= SETTLE_MS;
    }

    /** The side to show now. turn < 0 = no reading. running = what cameras() said. */
    int show(int turn, boolean running, long now) {
        if (!running) return shown = NONE;
        int s = side(turn);
        if (s != NONE) {
            shown = s;   // the other side at once, no wait for the first to run out
            litAt = now;
        } else if (turn > 1 || now - litAt > LINGER_MS) {
            shown = NONE;   // hazards at once, off after a moment
        }
        return shown;
    }

    /** The camera input for a side: 1 right, 3 left (seen on the owner's car, 1 Jan). Fixed in
     *  the code on purpose: a setting for it is one more thing that could show the wrong side. */
    static int input(int side) {
        return side == NONE ? -1 : side == LEFT ? 3 : 1;
    }

    /** The parked look at one side (MainActivity "sidecam", for checking which camera is which).
     *  Any app on the car can ask for it, so it only counts with the owner's own switch on, in P
     *  and until its time is up. */
    static boolean preview(boolean switchOn, int gear, long now, long until) {
        return switchOn && gear == GEAR_P && now < until;
    }

    /** The side a parked look asks for: 1 left, 2 right, anything else none. */
    static int previewSide(int asked) {
        return asked == LEFT || asked == RIGHT ? asked : NONE;
    }

    static boolean fresh(long frameAt, long now) {
        return frameAt > 0 && now - frameAt <= FRESH_MS;
    }

    /** After this many failures in a row, how long to wait before the next go; -1 = no more until
     *  the service or the switch starts again. */
    static long retryAfter(int fails) {
        return fails <= 0 ? 0 : fails == 1 ? 5_000 : fails == 2 ? 20_000 : fails == 3 ? 60_000 : -1;
    }
}
