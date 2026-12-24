package au.jaso.naglab;

/**
 * #90 (BeanDoge, AU Sealion 7): under about 10% BYD shows "plug car in on time" over the right
 * of the dash, where Live on the dash has the range. So the range moves to the left column
 * under 15% and comes back only above 20%, so a battery hovering round one figure doesn't make
 * the columns jump back and forth.
 */
public final class RangeSideTest {
    private static int fails;

    public static void main(String[] a) {
        // usual: range on the right
        eq(RangeSide.left(false, 72, false), false, "72%: right");
        eq(RangeSide.left(false, 15, false), false, "15% is not under 15: right");
        eq(RangeSide.left(false, 14, false), true, "14%: left");
        eq(RangeSide.left(false, 3, false), true, "3%: left");
        // on the left it stays there until above 20
        eq(RangeSide.left(true, 15, false), true, "left at 15: stays");
        eq(RangeSide.left(true, 18, false), true, "left at 18 (charging up): stays");
        eq(RangeSide.left(true, 20, false), true, "left at 20 is not above 20: stays");
        eq(RangeSide.left(true, 21, false), false, "left at 21: back right");
        // between the two it keeps whatever it was
        eq(RangeSide.left(false, 18, false), false, "right at 18: stays right");
        // the car didn't say (-1): nothing moves
        eq(RangeSide.left(true, -1, false), true, "no reading while left: stays left");
        eq(RangeSide.left(false, -1, false), false, "no reading while right: stays right");
        // a drive down and a charge up, step by step
        boolean side = false;
        StringBuilder seen = new StringBuilder();
        for (int soc : new int[]{30, 16, 15, 14, 12, 15, 19, 20, 21, 22, 14}) {
            side = RangeSide.left(side, soc, false);
            seen.append(side ? 'L' : 'R');
        }
        eq(seen, "RRRLLLLLRRL", "down to 12, up to 22, down to 14");

        // A plug-in hybrid (Shark 6): its engine holds or charges the battery on the move, so a
        // low % is an everyday thing there and not BYD's "plug car in on time" moment. The swap
        // was asked for, and BYD's warning seen, on a Sealion 7 only: on a hybrid the range
        // stays on the right at any %.
        eq(RangeSide.left(false, 14, true), false, "hybrid at 14%: right");
        eq(RangeSide.left(false, 3, true), false, "hybrid at 3%: right");
        eq(RangeSide.left(true, 18, true), false, "hybrid, somehow left: back right at once");
        eq(RangeSide.left(true, -1, true), false, "hybrid, no reading: right");
        side = false;
        seen = new StringBuilder();
        for (int soc : new int[]{30, 16, 15, 14, 12, 15, 19, 20, 21, 22, 14}) {
            side = RangeSide.left(side, soc, true);
            seen.append(side ? 'L' : 'R');
        }
        eq(seen, "RRRRRRRRRRR", "hybrid: down to 12, up to 22, down to 14");

        if (fails > 0) {
            System.out.println("RangeSideTest: " + fails + " FAIL");
            System.exit(1);
        }
        System.out.println("RangeSideTest: all passed");
    }

    private static void eq(Object got, Object want, String what) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
        }
    }
}
