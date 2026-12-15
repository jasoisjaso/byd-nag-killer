package com.chrisfriday.driverprofiles.profiles;

/** The depth hierarchy's rules. Run from app/ by test/run.sh. */
public class ElevationTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) {
        check(Elevation.FLOOR < Elevation.SUNK && Elevation.SUNK < Elevation.CONTROL && Elevation.CONTROL < Elevation.MAIN_ACTION && Elevation.MAIN_ACTION < Elevation.CARD
                && Elevation.CARD < Elevation.FEATURED && Elevation.FEATURED < Elevation.OVERLAY && Elevation.OVERLAY < Elevation.PAGE_SLIDE,
                "the layers rise: floor, sunk, control, main action, card, featured, overlay, page slide");
        check(Elevation.SUNK < Elevation.CARD, "a loaded card sits lower than the cards beside it");
        check(Elevation.FEATURED > Elevation.CARD, "an offered card stands higher than the rest");
        check(Elevation.MAIN_ACTION > Elevation.CONTROL, "the main action stands higher than the controls beside it");
        check(Elevation.OVERLAY > Elevation.FEATURED, "anything floating is above every card, picked out or not");

        for (float h : new float[]{Elevation.SUNK, Elevation.CONTROL, Elevation.MAIN_ACTION, Elevation.CARD, Elevation.FEATURED, Elevation.OVERLAY}) {
            float p = Elevation.pressed(h), t = Elevation.travel(h);
            check(p > 0 && p < h, "height " + h + ": pressed it still stands above its surface (" + p + ") but lower than before");
            check(t > 0 && t <= Elevation.MAX_TRAVEL && t <= h - p + 0.001f, "height " + h + ": it moves down " + t + " dp, no more than the height it lost");
        }
        check(Elevation.pressed(Elevation.FLOOR) == 0f && Elevation.travel(Elevation.FLOOR) == 0f, "something that is not raised does not move or sink");
        check(Elevation.pressed(Elevation.CARD) < Elevation.pressed(Elevation.OVERLAY), "a pressed taller thing is still taller than a pressed shorter one");

        float[] up = {Elevation.SUNK, Elevation.CONTROL, Elevation.MAIN_ACTION, Elevation.CARD, Elevation.FEATURED, Elevation.OVERLAY};
        boolean squeezeFalls = true, springFalls = true, settleRises = true;
        for (int i = 1; i < up.length; i++) {
            squeezeFalls &= (1 - Elevation.pressScale(up[i])) < (1 - Elevation.pressScale(up[i - 1]));
            springFalls &= Elevation.overshoot(up[i]) < Elevation.overshoot(up[i - 1]);
            settleRises &= Elevation.settleMs(up[i]) > Elevation.settleMs(up[i - 1]);
        }
        check(squeezeFalls, "the taller the thing, the less a press squeezes it");
        check(springFalls, "the taller the thing, the less it springs back");
        check(settleRises, "the taller the thing, the longer it takes to settle");
        check(Math.abs(Elevation.pressScale(Elevation.CONTROL) - 0.965f) < 0.001f && Math.abs(Elevation.overshoot(Elevation.CONTROL) - 2.2f) < 0.001f,
                "a control keeps the press it always had: 3.5% and an overshoot of 2.2");
        check(Elevation.pressScale(Elevation.FLOOR) < 1f && Elevation.overshoot(Elevation.FLOOR) == 2.2f && Elevation.settleMs(Elevation.FLOOR) == 300L, "a flat tappable still gives like a control");
        for (float h : up) check(Elevation.pressScale(h) > 0.94f && Elevation.pressScale(h) < 1f && Elevation.overshoot(h) >= 0.8f, "height " + h + ": the press stays small and the spring stays sane");
        check(Elevation.OVERLAY < Elevation.PAGE_SLIDE, "a sliding page moves above a floating bubble");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
