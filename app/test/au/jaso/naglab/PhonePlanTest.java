package au.jaso.naglab;

import java.util.Arrays;
import java.util.List;

public class PhonePlanTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static PhonePlan.Phone ph(String mac, boolean online, boolean fav) {
        return new PhonePlan.Phone(mac, "x", online, fav);
    }

    public static void main(String[] a) {
        String mine = "AA:BB:CC:00:00:01", hers = "AA:BB:CC:00:00:02";

        check(PhonePlan.plan(Arrays.asList(ph(hers, true, true)), null, true).step == PhonePlan.Step.NONE_SET,
                "no phone picked: the car's phones are left alone");
        check(PhonePlan.plan(null, mine, true).step == PhonePlan.Step.NO_ANSWER, "no answer from the car: nothing sent");
        check(PhonePlan.plan(Arrays.asList(ph(hers, true, true)), mine, true).step == PhonePlan.Step.NOT_LISTED,
                "the driver's phone isn't paired with the car: nothing sent");

        // christianzappa's case: partner drove last, both get in, the car takes the partner's phone
        PhonePlan.Plan p = PhonePlan.plan(Arrays.asList(ph(mine, false, false), ph(hers, true, true)), mine, true);
        check(p.step == PhonePlan.Step.PREFER && p.connect && p.dropOthers,
                "partner's phone on: favourite + connect mine + drop hers");

        p = PhonePlan.plan(Arrays.asList(ph(mine.toLowerCase(), true, false), ph(hers, true, false)), mine, true);
        check(p.step == PhonePlan.Step.PREFER && !p.connect && p.dropOthers,
                "both on, address in other case: no connect, drop the other");

        p = PhonePlan.plan(Arrays.asList(ph(mine, true, false), ph(hers, false, true)), mine, true);
        check(p.step == PhonePlan.Step.PREFER && !p.connect && !p.dropOthers,
                "mine on but not the favourite: only make it the favourite");

        check(PhonePlan.plan(Arrays.asList(ph(mine, true, true), ph(hers, false, false)), mine, true).step == PhonePlan.Step.ALREADY,
                "already on mine alone: nothing sent (no Bluetooth churn at every start)");

        // The car lists the phones but can't say who is connected. Nothing is moved blind (a
        // connect that isn't needed, a drop that cuts the other phone's call): only the favourite,
        // which the list does give, is set. And "already on this driver's phone" is never claimed.
        p = PhonePlan.plan(Arrays.asList(ph(mine, false, false), ph(hers, false, true)), mine, false);
        check(p.step == PhonePlan.Step.PREFER && !p.connect && !p.dropOthers,
                "who is connected not known: only make it the favourite, no connect, no drop");
        check("favourite only (the car didn't say who is connected)".equals(p.words()), "who is connected not known: the log says so (" + p.words() + ")");
        p = PhonePlan.plan(Arrays.asList(ph(mine, false, true), ph(hers, false, false)), mine, false);
        check(p.step == PhonePlan.Step.CANT_TELL && !p.connect && !p.dropOthers,
                "who is connected not known, mine the favourite already: nothing sent");
        check("the car didn't say who is connected, left alone".equals(p.words()), "and not called already on this driver's phone (" + p.words() + ")");

        List<PhonePlan.Phone> after = Arrays.asList(ph(mine, true, true), ph(hers, false, false));
        check(Boolean.TRUE.equals(PhonePlan.landed(after, mine, true)), "landed: mine is the only one on");
        check(Boolean.FALSE.equals(PhonePlan.landed(Arrays.asList(ph(mine, true, true), ph(hers, true, false)), mine, true)),
                "not landed: hers still on too");
        check(PhonePlan.landed(null, mine, true) == null, "landed: can't tell without an answer");
        // The car lists the phones but can't say who is connected (every phone then reads "not
        // connected"): that is "can't tell", never "their phone is not the one connected".
        List<PhonePlan.Phone> blind = Arrays.asList(ph(mine, false, true), ph(hers, false, false));
        check(PhonePlan.landed(blind, mine, false) == null, "landed: can't tell when the car didn't say who is connected");
        check(Boolean.FALSE.equals(PhonePlan.landed(blind, mine, true)), "landed: said, and mine is not on: not landed");

        check(!PhonePlan.plan(Arrays.asList(ph(mine, false, false)), mine, true).words().contains(mine)
                        && !PhonePlan.plan(Arrays.asList(ph(mine, false, false)), mine, true).words().contains("x"),
                "log words carry no address or name");

        System.out.println(fails == 0 ? "PhonePlanTest: all passed" : "PhonePlanTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
