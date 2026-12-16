package au.jaso.naglab;

/**
 * What "Driver monitoring: Keep off" switches off (#55). Pure, no Android.
 *
 * ALL (the default, as before): master, fatigue and attention all off.
 * DISTRACTION: only the attention (distraction) alerts off; master and fatigue stay on, so the
 * tiredness warning keeps working and the dash shows no "monitoring off" light. Found and
 * road-tested by @m1ckyb on an AU Sealion 7 (2609 firmware, ~80 km): written 1 / 1 / 0, read
 * back 1 / 1 / 0, no warning icon, no distraction alerts. Master is written first when it stays
 * on, the sub-switches first when everything goes off (how BYD's own menu ends up).
 *
 * Car-wide, not per driver: one choice for the car.
 */
final class DmsMode {
    static final String KEY = "dms_mode";
    static final int ALL = 0, DISTRACTION = 1;

    private DmsMode() {
    }

    static int clean(int mode) {
        return mode == DISTRACTION ? DISTRACTION : ALL;
    }

    /** master / fatigue / attention to write when the nag is switched off. */
    static int[] target(int mode) {
        return clean(mode) == DISTRACTION ? new int[]{1, 1, 0} : new int[]{0, 0, 0};
    }

    /** The nag as the Nags page sees it: 1 = something we keep off is on, 0 = off, -1 = unknown. */
    static int state(int mode, int master, int fatigue, int attention) {
        if (master < 0) return -1;
        if (clean(mode) == DISTRACTION) {
            if (attention < 0) return -1;
            return attention == 1 ? 1 : 0;
        }
        return master == 1 || fatigue == 1 || attention == 1 ? 1 : 0;
    }

    /** The car reports one switch went on: does keep-off need to act? */
    static boolean unwanted(int mode, String which) {
        return clean(mode) != DISTRACTION || "attention".equals(which);
    }
}
