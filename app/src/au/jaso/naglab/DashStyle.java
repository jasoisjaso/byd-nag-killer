package au.jaso.naglab;

/**
 * How Live on the dash and the mini window look (owner's ask, 19 Dec: "like a Taycan, Audi,
 * Mercedes or Tesla, with some customisation"). Modelled on how those makers do it: a few
 * finished looks to pick from (Mercedes' Classic / Sporty / Discreet, the Taycan's power
 * meter), plus choosing what sits in the side panels (the Taycan owners' top complaint was
 * not being able to). Not free-form: every combination is drawn by us and checked.
 *
 * What #53 testers asked for is covered: one colour regardless of drive mode, regen in green,
 * a calmer layout (pama84-spec, 17 and 18 Dec).
 *
 * Pure: no Android, unit-tested (DashStyleTest). Saved as five ints in the app's settings.
 */
final class DashStyle {
    static final String KEY_LAYOUT = "live_look_layout", KEY_COLOUR = "live_look_colour",
            KEY_REGEN = "live_look_regen", KEY_LEFT = "live_look_left", KEY_RIGHT = "live_look_right";

    /** Layouts: the arc under BYD's speed (as it has been), or a straight power meter like
     *  the Taycan's, with one large figure over it. */
    static final int ARC = 0, BAR = 1, LAYOUTS = 2;
    /** Drive colour: the drive mode's (as it has been), or one colour whatever the mode. */
    static final int BY_MODE = 0, WHITE = 1, RED = 2, BLUE = 3, GREEN = 4, GOLD = 5, COLOURS = 6;
    /** Regen colour. */
    static final int R_ORANGE = 0, R_GREEN = 1, R_BLUE = 2, REGENS = 3;
    /** What a side panel shows. */
    static final int T_DRIVE = 0, T_RANGE = 1, T_BATTERY = 2, T_TRIP = 3, T_PEAK = 4, T_NONE = 5, TILES = 6;

    final int layout, colour, regen, left, right;

    static final DashStyle DEFAULT = new DashStyle(ARC, BY_MODE, R_ORANGE, T_DRIVE, T_RANGE);

    private DashStyle(int layout, int colour, int regen, int left, int right) {
        this.layout = layout;
        this.colour = colour;
        this.regen = regen;
        this.left = left;
        this.right = right;
    }

    /** Anything out of range (a setting from a newer version, a bad backup) falls back to the default. */
    static DashStyle of(int layout, int colour, int regen, int left, int right) {
        return new DashStyle(in(layout, LAYOUTS, DEFAULT.layout), in(colour, COLOURS, DEFAULT.colour),
                in(regen, REGENS, DEFAULT.regen), in(left, TILES, DEFAULT.left), in(right, TILES, DEFAULT.right));
    }

    private static int in(int v, int n, int def) {
        return v >= 0 && v < n ? v : def;
    }

    /** The next choice, round again after the last (a tap on the setting). */
    static int next(int v, int n) {
        return v < 0 || v >= n - 1 ? 0 : v + 1;
    }

    /** For the cache of the parts drawn once. */
    String key() {
        return layout + "." + colour + "." + regen + "." + left + "." + right;
    }

    /** Word keys for the settings box. */
    static String layoutWord(int v) {
        return v == BAR ? "live_look_bar" : "live_look_arc";
    }

    static String colourWord(int v) {
        switch (v) {
            case WHITE: return "live_look_white";
            case RED: return "live_look_red";
            case BLUE: return "live_look_blue";
            case GREEN: return "live_look_green";
            case GOLD: return "live_look_gold";
            default: return "live_look_by_mode";
        }
    }

    static String regenWord(int v) {
        switch (v) {
            case R_GREEN: return "live_look_green";
            case R_BLUE: return "live_look_blue";
            default: return "live_look_orange";
        }
    }

    static String tileWord(int v) {
        switch (v) {
            case T_RANGE: return "live_your_range";
            case T_BATTERY: return "live_battery";
            case T_TRIP: return "live_look_distance";
            case T_PEAK: return "live_peak";
            case T_NONE: return "live_look_nothing";
            default: return "live_tab_drive";
        }
    }

    /** A fixed drive colour, by night (on black) or by day (on BYD's day grey: each at least
     *  4:1 against 0xDFE1E3). 0 for BY_MODE: the caller uses the mode's colour. */
    static int fixed(int colour, boolean day) {
        switch (colour) {
            case WHITE: return day ? 0xFF16181C : 0xFFF4F5F7;
            case RED: return day ? 0xFFCF2217 : 0xFFFF4D3D;
            case BLUE: return day ? 0xFF1264A6 : 0xFF4DA3FF;
            case GREEN: return day ? 0xFF0B7552 : 0xFF5ED6A9;
            case GOLD: return day ? 0xFF8A5600 : 0xFFE8B45A;
            default: return 0;
        }
    }

    /** The regen colour; orangeNight / orangeDay are the look's own orange. */
    static int regenColour(int regen, boolean day, int orange) {
        switch (regen) {
            case R_GREEN: return day ? 0xFF0B7552 : 0xFF5ED6A9;
            case R_BLUE: return day ? 0xFF1264A6 : 0xFF4DA3FF;
            default: return orange;
        }
    }

    /** The drive side's colour: fixed, or the mode's (modeColour, already for the look). */
    int drive(boolean day, int modeColour) {
        int f = fixed(colour, day);
        return f == 0 ? modeColour : f;
    }

    /** Where zero sits on the bar layout's power meter, as a share of its length from the left:
     *  regen gets the first third, drive the rest (the Taycan's split). */
    static final float BAR_ZERO = 0.30f;

    /** Position along the bar (0..1) for a power figure, kW. */
    static float barAt(float kw, float driveMax, float regenMax) {
        if (Float.isNaN(kw)) return BAR_ZERO;
        if (kw >= 0) return BAR_ZERO + (1 - BAR_ZERO) * Math.min(1f, kw / driveMax);
        return BAR_ZERO * (1 - Math.min(1f, -kw / regenMax));
    }
}
