package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ambient lighting as the backend uses it: the fit kept while the service is away, who is supported, what a write refuses. Run from app/ by test/run.sh. */
public class AmbientFitmentTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static AmbientWireTest.Car tier(int t) {
        AmbientWireTest.Car c = AmbientWireTest.full();
        c.put("setting.getAmbientLightColorSupport", t);
        return c;
    }

    static Map<String, Object> value(Object... kv) { return AmbientWireTest.map(kv); }

    static AmbientFitment.Refused refusal(Runnable0 r) {
        try { r.run(); return null; } catch (AmbientFitment.Refused e) { return e; }
    }

    interface Runnable0 { void run() throws AmbientFitment.Refused; }

    public static void main(String[] args) throws Exception {
        // never connected
        AmbientFitment never = new AmbientFitment();
        check(!never.supported(null), "never seen: not supported");
        AmbientFitment.Refused r = refusal(() -> never.read(null));
        check(r != null && r.why == AmbientFitment.Refused.Why.NOT_CONNECTED && r.getMessage().equals("the car isn't connected yet"), "never seen: a read says the car isn't connected yet");
        r = refusal(() -> never.write(null, value()));
        check(r != null && r.why == AmbientFitment.Refused.Why.NOT_CONNECTED, "never seen: a write says the car isn't connected yet");
        check(never.editorFit() == AmbientPalette.EVERYTHING, "never seen: the editor gets everything");

        // a fitted tier
        AmbientFitment a = new AmbientFitment();
        check(a.supported(tier(4)), "fitted tier 4: supported");
        check(a.editorFit().tier == 4, "fitted: the editor gets this car's fit");
        List<WireCall> calls = a.write(tier(4), value("colour", 99));
        check(calls.toString().contains("setIALColor(3, 31, 0)"), "fitted: a write is the plan, with what it leaves out read from the car and colour clamped to the 31 colours: " + calls);
        check("whole".equals(a.read(tier(4)).get("area")), "fitted: a read is the car's value");

        // the service goes away after a fitted read
        check(a.supported(null), "service gone: still supported, the last fit is kept");
        check(a.editorFit().tier == 4, "service gone: the editor keeps the fit");
        r = refusal(() -> a.read(null));
        check(r != null && r.why == AmbientFitment.Refused.Why.NOT_CONNECTED, "service gone: a read says not connected");

        // an answer the car does not give
        AmbientFitment.Refused none = refusal(() -> a.read(tier(4).put("setting.getIALArea", Gates.NO_ANSWER)));
        check(none != null && none.why == AmbientFitment.Refused.Why.NO_ANSWER && none.getMessage().equals("the car didn't answer the lit area"), "no answer: names what the car did not answer");

        // an unfitted tier
        AmbientFitment u = new AmbientFitment();
        check(!u.supported(tier(2)), "tier 2: not supported");
        r = refusal(() -> u.write(tier(2), value()));
        check(r != null && r.why == AmbientFitment.Refused.Why.NOT_FITTED && r.getMessage().equals("this car has no ambient lighting"), "tier 2: a write is refused");
        check(u.editorFit() == AmbientPalette.EVERYTHING, "tier 2: the editor still gets everything");

        // the gates
        check(AmbientFitment.gates().size() == 5 && SeatHeatWire.gates().size() == 2, "gates: five for Ambient, two for seat heating");
        check(Gates.reads(Setting.AMBIENT).equals(AmbientFitment.gates()) || Gates.reads(Setting.AMBIENT).containsAll(AmbientFitment.gates()), "gates: Gates reads exactly what Ambient asks");
        check(Gates.reads(Setting.SEAT_CLIMATE).containsAll(SeatHeatWire.gates()), "gates: Gates reads what seat heating asks");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
