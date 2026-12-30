package au.jaso.naglab;

/** Optional one-shot saved-network selection (#74, by Mitch, @MBj1703). No Android; carOff owns re-arming. */
final class StartupWifi {
    static final long DELAY_MS = 60_000L, STOP = -1;
    private long readyAt = -1;
    private boolean done;
    private volatile int generation;

    /** Positive = wait, zero = dispatch once, STOP = nothing owed now. */
    long next(boolean on, boolean updated, long now) {
        if (updated) changed();
        if (!on) { generation++; readyAt = -1; return STOP; }
        if (done) return STOP;
        if (readyAt < 0 || now < readyAt) readyAt = now;
        long left = DELAY_MS - (now - readyAt);
        if (left > 0) return left;
        done = true;
        return 0;
    }

    /** Something is still owed for this start. */
    boolean due() { return !done; }

    void reset() { generation++; readyAt = -1; done = false; }
    /** A settings change is not a vehicle start. Invalidates outstanding work too. */
    void changed() { generation++; readyAt = -1; done = true; }
    int generation() { return generation; }
    boolean current(int token) { return token == generation; }

    static String unquote(String s) {
        return s != null && s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")
                ? s.substring(1, s.length() - 1) : s;
    }

    /** Exact match; a blank or Android's unknown SSID must never become a selection. */
    static boolean matches(String wanted, String reported) {
        return wanted != null && !wanted.isEmpty() && !"<unknown ssid>".equals(wanted)
                && wanted.equals(unquote(reported));
    }
}
