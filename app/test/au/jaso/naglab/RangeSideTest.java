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
        eq(RangeSide.left(false, 72), false, "72%: right");
        eq(RangeSide.left(false, 15), false, "15% is not under 15: right");
        eq(RangeSide.left(false, 14), true, "14%: left");
        eq(RangeSide.left(false, 3), true, "3%: left");
        // on the left it stays there until above 20
        eq(RangeSide.left(true, 15), true, "left at 15: stays");
        eq(RangeSide.left(true, 18), true, "left at 18 (charging up): stays");
        eq(RangeSide.left(true, 20), true, "left at 20 is not above 20: stays");
        eq(RangeSide.left(true, 21), false, "left at 21: back right");
        // between the two it keeps whatever it was
        eq(RangeSide.left(false, 18), false, "right at 18: stays right");
        // the car didn't say (-1): nothing moves
        eq(RangeSide.left(true, -1), true, "no reading while left: stays left");
        eq(RangeSide.left(false, -1), false, "no reading while right: stays right");
        // a drive down and a charge up, step by step
        boolean side = false;
        StringBuilder seen = new StringBuilder();
        for (int soc : new int[]{30, 16, 15, 14, 12, 15, 19, 20, 21, 22, 14}) {
            side = RangeSide.left(side, soc);
            seen.append(side ? 'L' : 'R');
        }
        eq(seen, "RRRLLLLLRRL", "down to 12, up to 22, down to 14");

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
