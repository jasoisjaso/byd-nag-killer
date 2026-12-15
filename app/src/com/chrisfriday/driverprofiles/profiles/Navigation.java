package com.chrisfriday.driverprofiles.profiles;

/**
 * Which screen of the app is showing, and the rules that follow from it: which way a move goes, whether a car event or a
 * resume draws the screen again, and where Back goes. A screen says these once, when it is shown ({@link Screen}); nothing
 * else keeps them. The caller builds the views and plays the movement; this only decides. Pure Java, so the rules run in the
 * Mac unit tests.
 *
 * The map: Drivers is home. Every other screen is one step deeper. Going deeper slides the new page in from the right,
 * going back slides it away, and moving between two screens at the same depth raises the new page from below. Showing the
 * screen that is already showing moves nothing.
 */
public final class Navigation {

    /** The kinds the scenarios read back (DUMP). An editor's kind is {@link #edit} of the driver's id. */
    public static final String PICKER = "picker", NEW = "new", PHONE = "phone", SETTINGS = "settings";

    public static String edit(String profileId) { return "edit:" + profileId; }

    public enum Depth { HOME, DEEPER }

    /** How the new page arrives, from the one before it. */
    public enum Direction { NONE, DEEPER, BACK, SIBLING }

    /** One screen. {@code reload} is null for a screen a car event or a resume must not draw again (a half-typed name, a phone not yet chosen). */
    public static final class Screen {
        final String kind;
        final Depth depth;
        final Runnable rebuild, reload, back;

        private Screen(String kind, Depth depth, Runnable rebuild, Runnable reload, Runnable back) {
            this.kind = kind; this.depth = depth; this.rebuild = rebuild; this.reload = reload; this.back = back;
        }

        /**
         * @param rebuild draws it again as it is, for a window that changed shape
         * @param reload takes in what the car or the store has now, then draws it; null when events must leave the screen alone
         * @param back what Back does; null on the home screen, where Back leaves the app
         */
        public static Screen of(String kind, Depth depth, Runnable rebuild, Runnable reload, Runnable back) {
            return new Screen(kind, depth, rebuild, reload, back);
        }
    }

    /** What showing a screen did: how the page arrives, and whether Settings was just left. */
    public static final class Move {
        public final Direction direction;
        public final boolean leftSettings;
        Move(Direction direction, boolean leftSettings) { this.direction = direction; this.leftSettings = leftSettings; }
    }

    private Screen current;

    /** Put a screen up. Call it once the screen is built; everything the rules say is about this screen from now on. */
    public Move show(Screen s) {
        Screen was = current;
        current = s;
        Direction d = was == null || was.kind.equals(s.kind) ? Direction.NONE
                : s.depth == was.depth ? Direction.SIBLING : s.depth.ordinal() > was.depth.ordinal() ? Direction.DEEPER : Direction.BACK;
        return new Move(d, was != null && was.kind.equals(SETTINGS) && !s.kind.equals(SETTINGS));
    }

    /** The kind showing, or "" before the first screen. */
    public String kind() { return current == null ? "" : current.kind; }

    public boolean on(String kind) { return kind().equals(kind); }

    /** A car event or a resume: draw the screen again with what is current, if it is one that takes that. @return whether it did */
    public boolean reload() {
        if (current == null || current.reload == null) return false;
        current.reload.run();
        return true;
    }

    /** The window changed shape: draw whatever is showing again, as it is. */
    public void rebuild() { if (current != null) current.rebuild.run(); }

    /** Back. @return false when there is nowhere to go inside the app (home), so the caller leaves it */
    public boolean back() {
        if (current == null || current.back == null) return false;
        current.back.run();
        return true;
    }
}
