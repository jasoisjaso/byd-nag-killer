package au.jaso.naglab;

/** Comfort buttons on the home screen (#86, sbormann): seat heat, seat fans and wheel heat, one
 *  tap each. Run from app/ (Words reads res/values/strings.xml). */
public final class ComfortTest {
    private static int fails;

    public static void main(String[] a) {
        // ---- a tap goes the car's way (#86, #102): off, highest, down one at a time, off
        eq(Comfort.next(Comfort.D_HEAT, 0), 2);
        eq(Comfort.next(Comfort.D_HEAT, 2), 1);
        eq(Comfort.next(Comfort.D_HEAT, 1), 0);
        eq(Comfort.next(Comfort.P_FAN, 1), 0);
        eq(Comfort.next(Comfort.WHEEL, 0), 3);
        eq(Comfort.next(Comfort.WHEEL, 3), 2);
        eq(Comfort.next(Comfort.WHEEL, 1), 0);
        // Unknown is not off: a button with no reading sends nothing (it reads the car again)
        eq(Comfort.next(Comfort.D_HEAT, -1), Comfort.UNKNOWN);
        eq(Comfort.next(Comfort.D_HEAT, 7), Comfort.UNKNOWN);
        eq(Comfort.next(Comfort.WHEEL, -1), Comfort.UNKNOWN);

        // ---- the car's readings: seats read 1 off, 2 low, 3 high (writes are the other way
        // round, Seats.write); anything else is no reading
        eq(Comfort.seat(1), 0);
        eq(Comfort.seat(2), 1);
        eq(Comfort.seat(3), 2);
        eq(Comfort.seat(0), Comfort.UNKNOWN);
        eq(Comfort.seat(Integer.MIN_VALUE), Comfort.UNKNOWN);
        eq(Comfort.seat(-1), Comfort.UNKNOWN);
        // a getter answering 0 is a part the car hasn't got (no seat fans): the button goes
        eq(Comfort.fitted(0), false);
        eq(Comfort.fitted(3), true);
        eq(Comfort.fitted(Integer.MIN_VALUE), true);   // didn't answer: keep it, as "no reading"
        // the wheel: state 1 off, 2 on with gear 1..3
        eq(Comfort.wheel(1, 0), 0);
        eq(Comfort.wheel(2, 2), 2);
        eq(Comfort.wheel(2, 3), 3);
        eq(Comfort.wheel(0, 0), Comfort.UNKNOWN);
        eq(Comfort.wheel(Integer.MIN_VALUE, 0), Comfort.UNKNOWN);

        // ---- the order on the card: the driver's pair at the driver's end, the wheel between
        eq(str(Comfort.order(true, true)), "0 1 2 3 4");       // left-hand drive
        eq(str(Comfort.order(false, true)), "3 4 2 0 1");      // right-hand drive (the owner's)
        eq(str(Comfort.order(false, false)), "3 4 0 1");       // no heated wheel
        eq(str(Comfort.order(true, false)), "0 1 3 4");

        // ---- #49 the Tow button: last, with the seats or alone, and never unless asked for
        eq(str(Comfort.withTow(Comfort.order(false, true), true, true)), "3 4 2 0 1 5");
        eq(str(Comfort.withTow(Comfort.order(false, true), false, true)), "5");
        eq(str(Comfort.withTow(Comfort.order(false, true), true, false)), "3 4 2 0 1");
        eq(Comfort.top(Comfort.TOW), 1);

        // ---- what a button shows: a tap shows at once, the car's reading once it has answered
        Comfort.Pending p = new Comfort.Pending();
        eq(p.shown(Comfort.D_HEAT, 0), 0);
        p.sent(Comfort.D_HEAT, 2);
        eq(p.shown(Comfort.D_HEAT, 0), 2);         // the car hasn't caught up: shows what was asked
        eq(p.shown(Comfort.D_FAN, 2), 2);          // the other buttons are untouched
        eq(p.next(Comfort.D_HEAT, 0), 1);          // a quick second tap steps from what was asked
        p.sent(Comfort.D_HEAT, 1);
        eq(p.answered(Comfort.D_HEAT), false);     // one answer in, one still out
        eq(p.answered(Comfort.D_HEAT), true);      // all in: read the car
        eq(p.shown(Comfort.D_HEAT, 0), 0);         // and its reading shows again
        eq(p.answered(Comfort.D_HEAT), false);     // a stray answer never goes below zero
        eq(p.shown(Comfort.D_HEAT, -1), Comfort.UNKNOWN);

        // ---- the read-back verdict
        eq(Comfort.verdict(1, 1), Comfort.TOOK);
        eq(Comfort.verdict(1, 0), Comfort.DIDNT_TAKE);
        eq(Comfort.verdict(1, -1), Comfort.NOT_READ);

        // ---- which button a tap lands on (x in the card, card width, buttons)
        eq(Comfort.hit(10, 400, 5, 0, 0), 0);
        eq(Comfort.hit(399, 400, 5, 0, 0), 4);
        eq(Comfort.hit(200, 400, 5, 0, 0), 2);
        eq(Comfort.hit(-1, 400, 5, 0, 0), -1);
        eq(Comfort.hit(401, 400, 5, 0, 0), -1);
        eq(Comfort.hit(5, 400, 5, 10, 0), -1);     // the card's own edge isn't a button
        eq(Comfort.hit(200, 400, 0, 0, 0), -1);

        // ---- words: every one in every language
        for (String l : new String[]{"", "-de", "-fr", "-es", "-pl", "-ms", "-th"}) {
            java.util.Map<String, String> w = Words.read(new java.io.File("res/values" + l + "/strings.xml"));
            for (String k : Comfort.WORDS) {
                String v = w.get(k);
                if (v == null || v.trim().isEmpty()) fail("values" + l + ": " + k + " missing");
            }
        }
        eq(Comfort.name(Comfort.D_HEAT), "Driver's seat heat");
        eq(Comfort.name(Comfort.WHEEL), "Steering wheel heat");
        eq(Comfort.level(Comfort.D_HEAT, 1), "Low");
        eq(Comfort.level(Comfort.WHEEL, 2), "Med");
        eq(Comfort.level(Comfort.P_FAN, 0), "Off");
        eq(Comfort.level(Comfort.P_FAN, -1), "No reading");

        if (fails > 0) {
            System.out.println("ComfortTest: " + fails + " failed");
            System.exit(1);
        }
        System.out.println("ComfortTest: all passed");
    }

    private static String str(int[] v) {
        StringBuilder b = new StringBuilder();
        for (int x : v) b.append(b.length() == 0 ? "" : " ").append(x);
        return b.toString();
    }

    private static void eq(Object got, Object want) {
        if (!String.valueOf(got).equals(String.valueOf(want))) fail("got " + got + ", want " + want);
    }

    private static void fail(String why) {
        fails++;
        System.out.println("FAIL " + why);
    }
}
