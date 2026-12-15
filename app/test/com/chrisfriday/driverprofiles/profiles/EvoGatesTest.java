package com.chrisfriday.driverprofiles.profiles;

import java.util.HashSet;
import java.util.Set;

/** The Evo's Fitment gates, in the same vocabulary as the Sealion's: what each tests, that every gate a Part names exists and every gate is used, and how each is described. Run by test/run.sh. */
public class EvoGatesTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static final int N = Gates.NO_ANSWER;

    public static void main(String[] args) {
        // what each gate tests
        check(Gates.evo("SETTING:getAutoLock").passes(1) && Gates.evo("SETTING:getAutoLock").passes(2) && !Gates.evo("SETTING:getAutoLock").passes(0) && !Gates.evo("SETTING:getAutoLock").passes(3) && !Gates.evo("SETTING:getAutoLock").passes(N), "auto lock: offered when it reads 1 or 2 only");
        boolean ones = true;
        for (String id : Gates.evoAll().keySet()) if (!id.equals("SETTING:getAutoLock")) ones &= Gates.evo(id).passes(1) && !Gates.evo(id).passes(0) && !Gates.evo(id).passes(2) && !Gates.evo(id).passes(N);
        check(ones, "every other Evo gate passes on 1 and on nothing else, and a call the car does not answer fails it");

        // the question asked: category, then call, as the adapter wants them
        final String[] asked = new String[2];
        Gates.evoOk("ADAS:raw:ADAS_HAS2_AEB", (cat, call, a) -> { asked[0] = cat; asked[1] = call; return 1; });
        check("ADAS".equals(asked[0]) && "raw:ADAS_HAS2_AEB".equals(asked[1]), "the reader is asked with the device category and the call: " + asked[0] + " / " + asked[1]);
        Gates.evoOk("SETTING:hasFeature:PowerSteering", (cat, call, a) -> { asked[0] = cat; asked[1] = call; return 1; });
        check("SETTING".equals(asked[0]) && "hasFeature:PowerSteering".equals(asked[1]), "a hasFeature question keeps its prefix: " + asked[1]);
        check(Gates.evoOk("SETTING:getAutoLock", (cat, call, a) -> 2) && !Gates.evoOk("SETTING:getAutoLock", (cat, call, a) -> N), "evoOk: asks and tests");

        // every gate says its status and source, and none has been seen on a car
        boolean described = true, allAssumed = true, fitment = true;
        for (Gates.Gate g : Gates.evoAll().values()) { described &= g.source != null && !g.source.trim().isEmpty(); allAssumed &= g.status == Wire.Status.ASSUMED; fitment &= g.kind == Gates.Kind.FITMENT; }
        check(described && allAssumed && fitment, "every Evo gate says its source, is ASSUMED (nothing has met a car) and is a fitment gate (" + Gates.evoAll().size() + " gates)");

        // every gate a Part names is registered, and every registered gate is used by a Part
        Set<String> used = new HashSet<>();
        boolean registered = true;
        for (Setting s : EvoWire.settings()) for (EvoWire.Part p : EvoWire.parts(s)) for (String id : p.gates) { used.add(id); registered &= Gates.evoAll().containsKey(id); }
        check(registered, "every gate an Evo Part names is registered");
        Set<String> unused = new HashSet<>(Gates.evoAll().keySet());
        unused.removeAll(used);
        check(unused.isEmpty(), "every registered Evo gate is used by a Part" + (unused.isEmpty() ? "" : " (not: " + unused + ")"));

        // an unknown gate is a bug, found when the table is built
        boolean threw = false;
        try { Gates.evo("SETTING:getNothing"); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "asking for a gate nobody registered is an error, not a no-answer");

        // the Sealion's table is untouched by the Evo's
        boolean apart = true;
        for (String id : Gates.evoAll().keySet()) apart &= !Gates.all().containsKey(id);
        check(apart, "no Evo gate is in the Sealion's table");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
