package au.jaso.naglab;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Side camera on the dash (queued 20 Dec): which of the car's indicator readings move when the
 * driver indicates, for the car report. Three body readings, all reads: getTurnLightState,
 * getLightLeftTurnSignal, getLightRightTurnSignal (numbers from the car's own framework list).
 * Only changes are kept, with the time since the first reading and the speed, newest MAX.
 * One drive with a few left and right signals tells us which to build on and what the numbers mean.
 */
final class TurnLog {
    static final int MAX = 16;
    private static final int NONE = Integer.MIN_VALUE;

    private final ArrayDeque<String> kept = new ArrayDeque<>();
    private long firstAt = -1, changes;
    private int state = NONE, left = NONE, right = NONE;
    private boolean any, started;

    synchronized void record(long nowMs, int state, int left, int right, int kmh) {
        if (firstAt < 0) firstAt = nowMs;
        if (state != NONE || left != NONE || right != NONE) any = true;
        boolean same = started && state == this.state && left == this.left && right == this.right;
        this.state = state;
        this.left = left;
        this.right = right;
        if (!started) {
            started = true;
            return;
        }
        if (same) return;
        changes++;
        kept.addLast(String.format(Locale.US, "%.1f s: %s at %s km/h", (nowMs - firstAt) / 1000f, three(),
                kmh == NONE ? "-" : String.valueOf(kmh)));
        while (kept.size() > MAX) kept.removeFirst();
    }

    synchronized long changes() {
        return changes;
    }

    private String three() {
        return n(state) + "/" + n(left) + "/" + n(right);
    }

    private static String n(int v) {
        return v == NONE ? "-" : String.valueOf(v);
    }

    /** turn state / left / right: changes, then what it reads now. */
    synchronized String line() {
        if (!started) return "no readings yet (only read while Live on the dash is up)";
        if (!any) return "no answer from the car to any of the three";
        StringBuilder b = new StringBuilder();
        b.append(changes).append(" changes");
        for (String s : kept) b.append("; ").append(s);
        return b.append("; now ").append(three()).toString();
    }

    static final TurnLog DASH = new TurnLog();
}
