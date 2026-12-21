package au.jaso.naglab;

import java.util.List;

/** D50fPlan: the Sealion 5 test's rules. Values are the ones from car report DV8244. Run on the Mac. */
public class D50fPlanTest {
    static int fails, checks;

    static void ok(boolean b, String what) {
        checks++;
        if (!b) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        // his car's DV8244 reads, with his screen at the same time: all on
        ok(D50fPlan.DMS.isOn(0), "DMS master 0 = on (DV8244, screen on)");
        ok(D50fPlan.DMS.isOn(1), "DMS master 1 = on (Seal D50F)");
        ok(D50fPlan.DMS.isOff(2) && D50fPlan.DMS.isOff(3), "DMS master off reads 2 (or 3)");
        ok(D50fPlan.FATIGUE.isOn(1) && D50fPlan.FATIGUE.isOff(2), "fatigue 1 on / 2 off");
        ok(D50fPlan.DMS.offWrite == 3 && D50fPlan.FATIGUE.offWrite == 2 && D50fPlan.DISTRACTION.offWrite == 2, "proven write values");
        ok(D50fPlan.CPD.needsWatch && D50fPlan.ELKA.needsWatch, "CPD and ELKA need the switch test first");
        ok(!D50fPlan.DMS.needsWatch, "DMS proven on the Seal D50F");

        // sentinels
        for (int v : new int[]{65535, -10011, -10013, -2147482648, -999999999, Integer.MIN_VALUE, -1}) {
            ok(!D50fPlan.real(v), "not a reading: " + v);
        }
        ok(D50fPlan.real(0) && D50fPlan.real(1) && D50fPlan.real(3), "real readings");

        // motion
        ok("parked".equals(D50fPlan.motion(1, 0)), "P + 0 = parked");
        ok("parked".equals(D50fPlan.motion(D50fPlan.UNREAD, 0)), "speed 0, gear unknown = parked");
        ok("parked".equals(D50fPlan.motion(1, Double.NaN)), "P, speed unknown = parked");
        ok(D50fPlan.motion(4, 30).startsWith("moving"), "30 km/h = moving");
        ok(D50fPlan.motion(1, 12).startsWith("moving"), "speed beats gear");
        ok(D50fPlan.motion(4, Double.NaN).startsWith("moving"), "gear D, no speed = not parked");
        ok("unknown".equals(D50fPlan.motion(D50fPlan.UNREAD, Double.NaN)), "nothing known");

        // gates
        ok(D50fPlan.whyNot(D50fPlan.DMS, 0, 1, null, "parked", false) == null, "DMS on + present + parked: write");
        ok(D50fPlan.whyNot(D50fPlan.DMS, 2, 1, null, "parked", false).startsWith("already off"), "DMS already off");
        ok(D50fPlan.whyNot(D50fPlan.DMS, 0, 65535, null, "parked", false).contains("doesn't report"), "DMS not present yet");
        ok(D50fPlan.whyNot(D50fPlan.DMS, 0, 1, null, "moving (30 km/h)", true).contains("parked only"), "never while moving");
        ok(D50fPlan.whyNot(D50fPlan.DMS, 0, 1, null, "unknown", false) != null, "unknown motion needs his word");
        ok(D50fPlan.whyNot(D50fPlan.DMS, 0, 1, null, "unknown", true) == null, "... and then goes");
        ok(D50fPlan.whyNot(D50fPlan.FATIGUE, 65535, 1, null, "parked", false).startsWith("can't read"), "no reading, no write");
        ok(D50fPlan.whyNot(D50fPlan.FATIGUE, 5, 1, null, "parked", false).contains("isn't a known on value"), "odd value refused");
        ok(D50fPlan.whyNot(D50fPlan.CPD, 1, 1, null, "parked", false).contains("switch test first"), "CPD needs the switch test");
        ok(D50fPlan.whyNot(D50fPlan.CPD, 1, 0, new int[]{1, 2}, "parked", false).contains("fitted"), "CPD not fitted");
        ok(D50fPlan.whyNot(D50fPlan.CPD, 1, 1, new int[]{1, 2}, "parked", false) == null, "CPD after the switch test");
        ok(D50fPlan.whyNot(D50fPlan.CPD, 2, 1, new int[]{1, 2}, "parked", false).startsWith("already off"), "CPD already off");
        ok(D50fPlan.whyNot(D50fPlan.CPD, 3, 1, new int[]{1, 2}, "parked", false).contains("not the on value"), "CPD on Delay: not ours to change");
        ok(D50fPlan.whyNot(D50fPlan.ELKA, D50fPlan.UNREAD, 1, new int[]{2, 1}, "parked", false).startsWith("can't read"), "ELKA unread");

        ok(D50fPlan.stuck(D50fPlan.DMS, 2, null) && !D50fPlan.stuck(D50fPlan.DMS, 0, null), "DMS read back");
        ok(D50fPlan.stuck(D50fPlan.CPD, 2, new int[]{1, 2}) && !D50fPlan.stuck(D50fPlan.CPD, 3, new int[]{1, 2}), "CPD read back = what the test saw");
        ok(!D50fPlan.stuck(D50fPlan.ELKA, 1, null), "ELKA without the test never counts");

        // shell allow list
        ok(D50fPlan.shellWriteAllowed("Setting", "SETTING_DMS_CONFIG_MODE_SET", 3), "master off");
        ok(!D50fPlan.shellWriteAllowed("Setting", "SETTING_DMS_CONFIG_MODE_SET", 1), "master: no guessed on value");
        ok(D50fPlan.shellWriteAllowed("Setting", "SETTING_FATIGUE_RELIEF_SWITCH_S_SET", 1), "fatigue back on");
        ok(D50fPlan.shellWriteAllowed("Adas", "ADAS_ELKA_SWITCH_SET", 1), "ELKA off");
        ok(!D50fPlan.shellWriteAllowed("Adas", "ADAS_ELKA_SWITCH_SET", 2), "ELKA on not allowed");
        ok(!D50fPlan.shellWriteAllowed("Adas", "ADAS_AEB_STATE_SET", 1), "never AEB");
        ok(!D50fPlan.shellWriteAllowed("Setting", "SETTING_CPD_SWITCH_STATE", 2), "status ids are not writes");
        ok(!D50fPlan.shellWriteAllowed("Setting", "SETTING_CPD_SWITCH_SET", 1), "CPD on not allowed");

        // switch test parsing
        List<D50fPlan.Change> ch = D50fPlan.parse("S\tapp\t260 entries\t1\nI\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t1\n"
                + "W\t11000\tapp\tSetting.SETTING_FATIGUE_RELIEF_SWITCH_S\t1\t2\n"
                + "W\t21000\tapp\tSetting.SETTING_FATIGUE_RELIEF_SWITCH_S\t2\t1\n"
                + "W\t60000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t1\t65535\n"
                + "W\t61000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t65535\t2\n"
                + "W\t70000\tapp\tSetting.SETTING_CPD_SWITCH_STATE\t2\t3\n"
                + "W\tbad\tapp\tx\t1\t2\nH\t5000\n");
        ok(ch.size() == 5, "parsed 5 changes, got " + ch.size());
        int[] f = D50fPlan.learned(ch, "app", D50fPlan.FATIGUE);
        ok(f != null && f[0] == 1 && f[1] == 2, "fatigue learned 1 -> 2");
        int[] cpd = D50fPlan.learned(ch, "app", D50fPlan.CPD);
        ok(cpd != null && cpd[0] == 1 && cpd[1] == 2, "a 65535 blip in between doesn't count: 1 -> 2");
        ok(D50fPlan.learned(ch, "shell", D50fPlan.FATIGUE) == null, "per route");
        ok(D50fPlan.timeline(ch).get("Setting.SETTING_FATIGUE_RELIEF_SWITCH_S").get(0).equals("t+11s 1->2 (app)"), "timeline text");

        ok(D50fPlan.watchName("SETTING_CPD_SWITCH_STATE") && !D50fPlan.watchName("SETTING_CPD_SWITCH_SET"), "watch status ids only");
        ok(!D50fPlan.watchName("SETTING_DISTRACTION_SWITCH_S_SET_CV_hal_only"), "no _SET_ ids");
        ok(D50fPlan.watchName("SAFETY_BELT_ALARM_SWITCH"), "belt alarm watched");
        ok(D50fPlan.byKey("elka") == D50fPlan.ELKA && D50fPlan.byKey("aeb") == null, "keys");

        System.out.println((fails == 0 ? "D50fPlanTest: all " : "D50fPlanTest: " + fails + " of ") + checks + " checks " + (fails == 0 ? "passed" : "FAILED"));
        if (fails > 0) System.exit(1);
    }
}
