package au.jaso.naglab;

/**
 * The Live page's battery preheat button (#69): what it shows and what a tap does. It does
 * what the switch in BYD's own settings does (car settings app, ElectricityManageFragment):
 *
 *  - getChargePreheatAllow first: anything but 0 and BYD shows "Current battery charging
 *    conditions are suitable, and no preheating is required" and sends nothing. Car reports,
 *    19 Dec: cold EU cars read 0, the owner's warm Brisbane car always 1.
 *  - on: setChargePreheatState(1) after BYD's own "are you sure" (it uses battery energy);
 *    here a second tap within ARM_MS.
 *  - off: setChargePreheatState(2), no question.
 *  - then getChargePreheatState says what the car did: 1 heating, 2 done, 0 / 3 off.
 *
 * Shown only when the car has the command and answers both readings.
 */
final class PreheatControl {
    static final int HIDDEN = 0, NOT_NEEDED = 1, OFFER = 2, WARMING = 3, READY = 4;
    static final int NOTHING = 0, SAY_NOT_NEEDED = 1, ARM = 2, SEND_ON = 3, SEND_OFF = 4;
    static final long ARM_MS = 5_000;
    /** How long after sending the car has to show it took. */
    static final long CONFIRM_MS = 10_000;

    private long armedAt = -1;

    /** The button for: does this car have setChargePreheatState, and the two readings
     *  (MIN_VALUE = no answer). */
    static int look(boolean hasCommand, int allow, int state) {
        if (!hasCommand || allow == Integer.MIN_VALUE || state == Integer.MIN_VALUE) return HIDDEN;
        if (state == 1) return WARMING;
        if (state == 2) return READY;
        if (state != 0 && state != 3) return HIDDEN;
        if (allow == 0) return OFFER;
        return allow == 1 ? NOT_NEEDED : HIDDEN;
    }

    /** A tap on the button as it looks now, at elapsed ms. */
    synchronized int tap(int look, long nowMs) {
        switch (look) {
            case OFFER:
                if (armed(nowMs)) {
                    armedAt = -1;
                    return SEND_ON;
                }
                armedAt = nowMs;
                return ARM;
            case WARMING:
                armedAt = -1;
                return SEND_OFF;
            case NOT_NEEDED:
                return SAY_NOT_NEEDED;
            default:
                return NOTHING;
        }
    }

    /** Waiting for the second tap. */
    synchronized boolean armed(long nowMs) {
        return armedAt >= 0 && nowMs - armedAt <= ARM_MS;
    }

    /** The number setChargePreheatState gets for this action, 0 = nothing to send. */
    static int send(int action) {
        return action == SEND_ON ? 1 : action == SEND_OFF ? 2 : 0;
    }

    /** The car's reading after sending: did it take? */
    static boolean took(int action, int state) {
        if (action == SEND_ON) return state == 1;
        if (action == SEND_OFF) return state == 0 || state == 3;
        return false;
    }
}
