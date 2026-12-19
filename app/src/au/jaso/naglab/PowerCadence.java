package au.jaso.naglab;

import java.util.Locale;

/**
 * How often the car's power reading (body.getEnginePower) really changes, for the car report.
 * The dash asks 10 times a second; if the car only moves the number every half second, asking
 * faster can't make the dial quicker (owner, 19 Dec: "still a bit laggy"). Counted only while
 * the reading isn't 0, so a parked car doesn't water it down.
 */
final class PowerCadence {
    private long reads, changes, lastChangeAt = -1, firstAt = -1, lastAt = -1, longestSame;
    private float last = Float.NaN;

    synchronized void record(long nowMs, float kw) {
        if (Float.isNaN(kw)) return;
        boolean moving = kw != 0 || (!Float.isNaN(last) && last != 0);
        if (!moving) {
            last = kw;
            lastChangeAt = -1;   // a stop: the next run starts fresh
            return;
        }
        reads++;
        if (firstAt < 0) firstAt = nowMs;
        lastAt = nowMs;
        if (Float.isNaN(last) || kw != last) {
            if (!Float.isNaN(last) && lastChangeAt >= 0) changes++;
            lastChangeAt = nowMs;
            last = kw;
        } else if (lastChangeAt >= 0) {
            long same = nowMs - lastChangeAt;
            if (same > longestSame && same < 10_000) longestSame = same;
        }
    }

    /** Average ms between changes while moving, or -1 when there aren't enough yet. */
    synchronized long msPerChange() {
        return changes < 2 || lastAt <= firstAt ? -1 : (lastAt - firstAt) / changes;
    }

    synchronized String line() {
        long per = msPerChange();
        return String.format(Locale.US, "%d reads, %d changes (%s), longest unchanged %d ms, last %s",
                reads, changes, per < 0 ? "not enough yet" : "one every " + per + " ms", longestSame,
                Float.isNaN(last) ? "-" : String.valueOf(Math.round(last)));
    }

    static final PowerCadence DASH = new PowerCadence();
    /** Other readings that might move quicker than the power figure (cloud / body). */
    static final PowerCadence TORQUE = new PowerCadence(), MOTOR_RPM = new PowerCadence(),
            CURRENT = new PowerCadence(), BODY_RPM = new PowerCadence();

    static float of(int v) {
        return v == Integer.MIN_VALUE ? Float.NaN : v;
    }
}
