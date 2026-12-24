package au.jaso.naglab;

/** Shout me a coffee at Christmas (owner, 25 Dec 2026): from 1 December to 6 January, by the
 *  car's own date, the coffee line, its box and the About row ask for a Christmas coffee. Out of
 *  season, the usual words. A date the clock can't give is a normal day. No Android here. */
final class TipSeason {
    private TipSeason() {
    }

    /** Words that have a Christmas version (key + "_xmas"). */
    private static final String[] SEASONAL = {"tip_button", "tip_body", "tip_row_sub"};

    /** month 1..12, day 1..31. */
    static boolean christmas(int month, int day) {
        if (day < 1 || day > 31) return false;
        return month == 12 || (month == 1 && day <= 6);
    }

    /** The words to use for this key on this date. */
    static String key(String key, int month, int day) {
        if (!christmas(month, day)) return key;
        for (String s : SEASONAL) if (s.equals(key)) return key + "_xmas";
        return key;
    }

    /** Screen tests only: true / false = in / out of season whatever today is; null = today. */
    static Boolean force;

    /** In season today (or as forced by a screen test). */
    static boolean now() {
        if (force != null) return force;
        java.util.Calendar c = java.util.Calendar.getInstance();
        return christmas(c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH));
    }

    /** The words to use for this key today. */
    static String key(String key) {
        if (force != null) return force ? key(key, 12, 25) : key(key, 6, 15);
        java.util.Calendar c = java.util.Calendar.getInstance();
        return key(key, c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH));
    }
}
