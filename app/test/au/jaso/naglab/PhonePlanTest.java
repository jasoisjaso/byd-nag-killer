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

        check(PhonePlan.plan(Arrays.asList(ph(hers, true, true)), null).step == PhonePlan.Step.NONE_SET,
                "no phone picked: the car's phones are left alone");
        check(PhonePlan.plan(null, mine).step == PhonePlan.Step.NO_ANSWER, "no answer from the car: nothing sent");
        check(PhonePlan.plan(Arrays.asList(ph(hers, true, true)), mine).step == PhonePlan.Step.NOT_LISTED,
                "the driver's phone isn't paired with the car: nothing sent");

        // christianzappa's case: partner drove last, both get in, the car takes the partner's phone
        PhonePlan.Plan p = PhonePlan.plan(Arrays.asList(ph(mine, false, false), ph(hers, true, true)), mine);
        check(p.step == PhonePlan.Step.PREFER && p.connect && p.dropOthers,
                "partner's phone on: favourite + connect mine + drop hers");

        p = PhonePlan.plan(Arrays.asList(ph(mine.toLowerCase(), true, false), ph(hers, true, false)), mine);
        check(p.step == PhonePlan.Step.PREFER && !p.connect && p.dropOthers,
                "both on, address in other case: no connect, drop the other");

        p = PhonePlan.plan(Arrays.asList(ph(mine, true, false), ph(hers, false, true)), mine);
        check(p.step == PhonePlan.Step.PREFER && !p.connect && !p.dropOthers,
                "mine on but not the favourite: only make it the favourite");

        check(PhonePlan.plan(Arrays.asList(ph(mine, true, true), ph(hers, false, false)), mine).step == PhonePlan.Step.ALREADY,
                "already on mine alone: nothing sent (no Bluetooth churn at every start)");

        List<PhonePlan.Phone> after = Arrays.asList(ph(mine, true, true), ph(hers, false, false));
        check(Boolean.TRUE.equals(PhonePlan.landed(after, mine)), "landed: mine is the only one on");
        check(Boolean.FALSE.equals(PhonePlan.landed(Arrays.asList(ph(mine, true, true), ph(hers, true, false)), mine)),
                "not landed: hers still on too");
        check(PhonePlan.landed(null, mine) == null, "landed: can't tell without an answer");

        check(!PhonePlan.plan(Arrays.asList(ph(mine, false, false)), mine).words().contains(mine)
                        && !PhonePlan.plan(Arrays.asList(ph(mine, false, false)), mine).words().contains("x"),
                "log words carry no address or name");

        System.out.println(fails == 0 ? "PhonePlanTest: all passed" : "PhonePlanTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
