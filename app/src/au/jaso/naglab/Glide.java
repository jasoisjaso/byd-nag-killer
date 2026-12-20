package au.jaso.naglab;

/**
 * The dash needle between the car's readings. The car moves its power number about once a
 * second (car reports 829U2N, DBMBA8, 54F25Y, QEDYPW: one every 1.1 to 1.5 s, and no faster
 * reading answers: motor torque / speed / current all dead). Easing quickly to each new number
 * made the needle jump and then sit still for a second. Instead each new reading becomes a glide
 * that lasts about as long as the car's own gap between readings: a quick start (it reacts at
 * once) and a soft finish, landing as the next reading is due. Times are milliseconds on one
 * clock. Not thread-safe: the dash draws it on one thread.
 */
final class Glide {
    static final long MIN_MS = 150, MAX_MS = 1_200;
    /** Gaps longer than this are a pause (stopped, or the dash was away), not the car's pace. */
    private static final long PAUSE_MS = 3_000;

    private float from, to = Float.NaN;
    private long startAt, lastNewAt = -1;
    private float pace = 1_000;   // the car's gap between new readings, smoothed

    void target(float v, long nowMs) {
        if (Float.isNaN(v)) return;
        if (Float.isNaN(to)) {
            from = to = v;
            startAt = nowMs;
            lastNewAt = nowMs;
            return;
        }
        if (v == to) return;
        from = value(nowMs);   // where the needle is now, before the pace changes the glide
        long gap = nowMs - lastNewAt;
        if (lastNewAt >= 0 && gap > 0 && gap < PAUSE_MS) pace = 0.7f * pace + 0.3f * gap;
        to = v;
        startAt = nowMs;
        lastNewAt = nowMs;
    }

    long durationMs() {
        return Math.max(MIN_MS, Math.min(MAX_MS, Math.round(pace * 0.9f)));
    }

    float value(long nowMs) {
        if (Float.isNaN(to)) return 0;
        float t = (nowMs - startAt) / (float) durationMs();
        if (t >= 1) return to;
        if (t <= 0) return from;
        float u = 1 - t;
        return from + (to - from) * (1 - u * u * u);   // ease-out: quick start, soft landing
    }

    boolean moving(long nowMs) {
        return !Float.isNaN(to) && nowMs - startAt < durationMs() && from != to;
    }
}
