package au.jaso.naglab;

/**
 * Battery preheating (#69): what the dash shows while the car warms its battery, and for a
 * moment once it's done. Nothing at all the rest of the time.
 *
 * The reading is body getChargePreheatState. Its numbers are the ones BYD's own settings screen
 * uses (ElectricityManageFragment.f0 in the car's settings app): 1 heating, 2 completed (BYD
 * then shows "Battery preheating completed"), 0 and 3 off. Seen on cars (#69, 19 Dec): 0 -> 1
 * when preheating was switched on (syonius, pama84), 3 after it had switched itself off
 * (pama84 KVE9YA). Those cars go 1 -> 3 when heating ends and never read 2, so 3 straight
 * after 1 counts as done too (#69, promised 20 Dec); a 3 with no heating before it is nothing.
 * The cell temperature itself isn't there for apps (OBD only), so this shows
 * the state, never a figure.
 */
final class Preheat {
    static final int NONE = 0, WARMING = 1, READY = 2;
    /** "Ready" stays this long, then goes: the car may go on reading 2 for good. */
    static final long READY_FOR_MS = 120_000;
    /** Reads that got no answer for this long take it down: better gone than up and wrong. */
    static final long NO_ANSWER_MS = 10_000;

    private int shown = NONE;
    private long readyAt = -1, answerAt = -1;
    private boolean heated;   // the last answer was 1: a 3 now means heating just ended

    /** One reading (MIN_VALUE = no answer) at elapsed ms; what to show now. */
    synchronized int update(int raw, long nowMs) {
        if (raw == Integer.MIN_VALUE) {
            if (answerAt < 0 || nowMs - answerAt > NO_ANSWER_MS) shown = NONE;
            return shown;
        }
        answerAt = nowMs;
        if (raw == 1) {
            readyAt = -1;
            heated = true;
            shown = WARMING;
        } else if (raw == 2 || (raw == 3 && (heated || readyAt >= 0))) {
            heated = false;
            if (readyAt < 0) readyAt = nowMs;
            shown = nowMs - readyAt < READY_FOR_MS ? READY : NONE;
        } else {
            heated = false;
            readyAt = -1;
            shown = NONE;
        }
        return shown;
    }

    synchronized int shown() {
        return shown;
    }

    /** The words (Words.t) for what's shown; null for nothing. */
    static String word(int shown) {
        return shown == WARMING ? "preheat_warming" : shown == READY ? "preheat_ready" : null;
    }
}
