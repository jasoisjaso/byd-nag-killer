package au.jaso.naglab;

import java.util.Map;

/** D50fKeepPlan: "keep off at every start" on the Sealion 5 (D63, kosmos5457). The log below is
 *  his car's own, from car report ZNSN8Y (21 Dec): every write read back off. DAPEQT, a few
 *  minutes later after a car restart, read them all back on (1, 1, 0, 1, 1). */
public class D50fKeepPlanTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final String LOG = String.join("\n",
            "12:34:49  switch test started, 240 s, both routes",
            "21:47:19  fatigue: app route, reads 1, parked, switch test saw 2->1, writing SETTING_FATIGUE_RELIEF_SWITCH_S_SET = 2 (Seal D50F (proven off), Sealion 5 read 1 = on (DV8244))",
            "21:47:19  fatigue: set(SETTING_FATIGUE_RELIEF_SWITCH_S_SET=850567186, 2) -> 0",
            "21:47:20  fatigue: read back 2 = OFF, it took",
            "21:47:20  distraction: app route, reads 1, parked, switch test saw 1->2, writing SETTING_DISTRACTION_SWITCH_S_SET = 2 (Seal D50F (proven off), Sealion 5 read 1 = on (DV8244))",
            "21:47:20  distraction: set(SETTING_DISTRACTION_SWITCH_S_SET=850567188, 2) -> 0",
            "21:47:21  distraction: read back 2 = OFF, it took",
            "21:47:21  dms: app route, reads 0, parked, switch test saw 0->2, writing SETTING_DMS_CONFIG_MODE_SET = 3 (Seal D50F (proven off: write 3, reads 2), Sealion 5 read 0 = on (DV8244))",
            "21:47:21  dms: set(SETTING_DMS_CONFIG_MODE_SET=850567184, 3) -> 0",
            "21:47:21  dms: read back 2 = OFF, it took",
            "21:47:25  3 s later: fatigue=2 distraction=2 dms=2 cpd=1 elka=1",
            "21:49:12  cpd: app route, reads 1, parked, switch test saw 1->2, writing SETTING_CPD_SWITCH_SET = 2 (Sealion 5 read 1 = On (DV8244); off 2 / delay 3 / write 2 only seen on a Seal U DM-i)",
            "21:49:12  cpd: set(SETTING_CPD_SWITCH_SET=1324617778, 2) -> 0",
            "21:49:12  cpd: read back 2 = OFF, it took",
            "21:50:16  elka: app route, reads 1, parked, switch test saw 1->0, writing ADAS_ELKA_SWITCH_SET = 1 (never read on a D50F yet; write 1 = off is the convention on other BYDs)",
            "21:50:16  elka: set(ADAS_ELKA_SWITCH_SET=944767046, 1) -> 0",
            "21:50:17  elka: read back 0 = OFF, it took");

    public static void main(String[] a) {
        Map<String, D50fKeepPlan.Proof> p = D50fKeepPlan.proofs(LOG);
        check(p.size() == 5, "all five proven on his car: " + p.keySet());
        D50fKeepPlan.Proof dms = p.get("dms");
        check(dms != null && dms.on == 0 && dms.write == 3 && dms.off == 2 && dms.set.equals("SETTING_DMS_CONFIG_MODE_SET"),
                "dms: on 0, write 3, reads 2: " + dms);
        D50fKeepPlan.Proof elka = p.get("elka");
        check(elka != null && elka.on == 1 && elka.write == 1 && elka.off == 0, "elka: on 1, write 1, reads 0: " + elka);
        D50fKeepPlan.Proof f = p.get("fatigue");
        check(f != null && f.on == 1 && f.write == 2 && f.off == 2, "fatigue: on 1, write 2, reads 2");

        // what didn't take, or the shell route, or a refusal, proves nothing
        String bad = String.join("\n",
                "10:00:00  fatigue: app route, reads 1, parked, writing SETTING_FATIGUE_RELIEF_SWITCH_S_SET = 2 (x)",
                "10:00:01  fatigue: read back 1 = didn't take",
                "10:01:00  cpd: shell route, reads 1, parked, switch test saw 1->2, writing SETTING_CPD_SWITCH_SET = 2 (x)",
                "10:01:01  cpd: read back 2 = OFF, it took",
                "10:02:00  elka: not written (app): run the switch test first",
                "10:02:01  elka: read back 0 = OFF, it took",
                "10:03:00  keep: dms: app route, reads 0, parked, writing SETTING_DMS_CONFIG_MODE_SET = 3 (x)",
                "10:03:01  keep: dms: read back 2 = OFF, it took");
        check(D50fKeepPlan.proofs(bad).isEmpty(), "didn't take / shell / refused / keep's own lines prove nothing: " + D50fKeepPlan.proofs(bad).keySet());

        // a later proof replaces an earlier one; a later failure doesn't remove a proof
        String twice = LOG + "\n22:00:00  dms: app route, reads 1, parked, writing SETTING_DMS_CONFIG_MODE_SET = 3 (x)\n22:00:01  dms: read back 3 = OFF, it took";
        check(D50fKeepPlan.proofs(twice).get("dms").on == 1 && D50fKeepPlan.proofs(twice).get("dms").off == 3, "the newest proof wins");

        // what to do: DAPEQT after the restart read them all back on
        check(D50fKeepPlan.action(dms, 0, "parked", 0) == D50fKeepPlan.WRITE, "dms reads 0 again, parked: write");
        check(D50fKeepPlan.action(dms, 2, "parked", 0) == D50fKeepPlan.OK, "reads off: nothing to do");
        check(D50fKeepPlan.action(dms, 0, "moving (40 km/h)", 0) == D50fKeepPlan.WAIT, "moving: never write, wait for parked");
        check(D50fKeepPlan.action(dms, 0, "unknown", 0) == D50fKeepPlan.WAIT, "can't tell if parked: wait");
        check(D50fKeepPlan.action(dms, 7, "parked", 0) == D50fKeepPlan.UNKNOWN, "a value his car never showed: leave it");
        check(D50fKeepPlan.action(dms, 65535, "parked", 0) == D50fKeepPlan.UNREAD, "no value: leave it");
        check(D50fKeepPlan.action(dms, Integer.MIN_VALUE, "parked", 0) == D50fKeepPlan.UNREAD, "no answer: leave it");
        check(D50fKeepPlan.action(dms, 0, "parked", D50fKeepPlan.MAX_FAILS) == D50fKeepPlan.GAVE_UP, "3 writes that didn't take: stop for this run");
        check(D50fKeepPlan.action(null, 0, "parked", 0) == D50fKeepPlan.UNKNOWN, "no proof: never write");

        // pace: quick after a start or a wake, then once a minute
        check(D50fKeepPlan.delay(0) == D50fKeepPlan.QUICK_MS && D50fKeepPlan.delay(D50fKeepPlan.QUICK_FOR_MS - 1) == D50fKeepPlan.QUICK_MS,
                "every 5 s for the first 3 minutes");
        check(D50fKeepPlan.delay(D50fKeepPlan.QUICK_FOR_MS) == D50fKeepPlan.SLOW_MS, "then every minute");
        check(D50fKeepPlan.QUICK_MS == 5_000 && D50fKeepPlan.SLOW_MS == 60_000 && D50fKeepPlan.QUICK_FOR_MS == 180_000, "the numbers");

        System.out.println(fails == 0 ? "OK D50fKeepPlanTest" : "FAILED D50fKeepPlanTest " + fails);
        if (fails > 0) System.exit(1);
    }
}
