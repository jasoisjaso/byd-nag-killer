package au.jaso.naglab;

/** The song's running time for Now Playing on the dash ("1:42 / 3:58"). Pure: SongTimeTest. */
final class SongTime {
    private SongTime() {
    }

    /** m:ss, or h:mm:ss from an hour; part seconds dropped. */
    static String clock(long ms) {
        long s = Math.max(0, ms) / 1000, h = s / 3600, m = (s / 60) % 60, sec = s % 60;
        return h > 0 ? String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, sec)
                : String.format(java.util.Locale.US, "%d:%02d", m, sec);
    }

    /** "where / length", or "" when the source gave no length or no position. */
    static String line(float progress, long lengthMs) {
        if (lengthMs <= 0 || !(progress >= 0)) return "";
        long at = Math.round(Math.min(1f, progress) * (double) lengthMs);
        return clock(at) + " / " + clock(lengthMs);
    }
}
