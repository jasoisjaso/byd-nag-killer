package au.jaso.naglab;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The nag rows as owners have them: the ids and keys are in every car's saved settings, so
 *  they are pinned here letter for letter. */
public final class NagTest {
    private static int fails;

    public static void main(String[] a) {
        // Screen order, and the two parts of the Nags page
        eq(Arrays.toString(Nag.ids()), "[dms, lane, elka, fctb, aeb, chime, cpd]");
        eq(Arrays.toString(Nag.rows(false)), "[dms, lane, chime, cpd]");
        eq(Arrays.toString(Nag.rows(true)), "[elka, fctb, aeb]");

        // Keep off keys (0.7 and later) and button-set keys (0.8): never renamed
        String[][] keys = {{"dms", "dms_off"}, {"lane", "lane_off"}, {"chime", "tone_off"}, {"cpd", "cpd_off"},
                {"fctb", "fctb_off"}, {"elka", "elka_off"}, {"aeb", "aeb_off"}};
        eq(keys.length, Nag.ALL.length);
        for (String[] k : keys) {
            eq(k[0] + " " + Nag.get(k[0]).killKey, k[0] + " " + k[1]);
            eq(Nag.get(k[0]).buttonKey(), "btn_" + k[0]);
        }

        // Names, as the car's menu has them
        eq(Nag.get("dms").label, "Driver monitoring");
        eq(Nag.get("lane").label, "Lane assist");
        eq(Nag.get("chime").label, "Speed limit chime");
        eq(Nag.get("cpd").label, "Child detection");
        eq(Nag.get("fctb").label, "Cross traffic brake");
        eq(Nag.get("elka").label, "Emergency lane keeping");
        eq(Nag.get("aeb").label, "Emergency braking");

        // The safety systems: these four and no others. Child detection asks first but sits
        // with the everyday nags on the page.
        Set<String> safety = new HashSet<>();
        for (Nag n : Nag.ALL) if (n.safety()) safety.add(n.id);
        eq(safety, new HashSet<>(Arrays.asList("cpd", "fctb", "elka", "aeb")));
        eq(Nag.get("cpd").safetyRow, false);
        eq(Nag.get("aeb").confirmTitle(), "Keep emergency braking off?");
        eq(Nag.get("cpd").confirmTitle(), "Keep child detection off?");
        eq(Nag.get("aeb").confirm, "Emergency braking brakes the car by itself when it sees a crash coming, "
                + "including for people and cyclists. With Keep off on, it stays off at every start and the car "
                + "will not brake for you.");
        eq(Nag.get("cpd").confirm, "Child detection warns you if a child is left in the car. "
                + "With Keep off on, it stays off at every start.");

        // Every row is whole, and no two rows share an id or a key
        Set<String> ids = new HashSet<>(), kill = new HashSet<>();
        for (Nag n : Nag.ALL) {
            eq(n.id + " " + (!n.label.isEmpty() && n.sub.endsWith(".") && n.killKey.endsWith("_off")), n.id + " true");
            eq(n.id + " " + ids.add(n.id) + " " + kill.add(n.killKey), n.id + " true true");
            // anything under SAFETY SYSTEMS has the question to ask
            if (n.safetyRow) eq(n.id + " " + n.safety(), n.id + " true");
            if (n.safety()) eq(n.id + " " + n.confirm.contains("stays off at every start"), n.id + " true");
        }

        // A driver profile follows the rows: every nag's two keys are the driver's, and a new
        // driver gets none of a safety system's (docs/adr/0002). Holds for a row added later.
        Map<String, Object> all = new HashMap<>();
        for (Nag n : Nag.ALL) {
            eq(n.id + " " + DriverKeys.owned(n.killKey) + " " + DriverKeys.owned(n.buttonKey()), n.id + " true true");
            all.put(n.killKey, true);
            all.put(n.buttonKey(), true);
        }
        Map<String, Object> fresh = DriverKeys.forNewDriver(all);
        for (Nag n : Nag.ALL) {
            eq(n.id + " " + fresh.containsKey(n.killKey) + " " + fresh.containsKey(n.buttonKey()),
                    n.id + " " + !n.safety() + " " + !n.safety());
        }
        eq(DriverKeys.safetyOff(all).toString(),
                "[Emergency lane keeping, Cross traffic brake, Emergency braking, Child detection]");
        eq(DriverKeys.safetyOff(fresh).isEmpty(), true);

        // An id the app doesn't have: not a nag, and never some other nag's row
        eq(Nag.of("seat"), null);
        eq(Nag.of(null), null);
        boolean threw = false;
        try {
            Nag.get("seat");
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        eq(threw, true);

        if (fails > 0) {
            System.out.println("NagTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("NagTest: all passed");
    }

    private static void eq(Object got, Object want) {
        if (got == null ? want != null : !got.equals(want)) {
            fails++;
            System.out.println("FAIL: got " + got + ", want " + want + "  at "
                    + Thread.currentThread().getStackTrace()[2].getLineNumber());
        }
    }
}
