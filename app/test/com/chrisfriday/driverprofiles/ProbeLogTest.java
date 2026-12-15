package com.chrisfriday.driverprofiles;

import java.util.List;

/** Mac-side tests for ProbeLog: a recorded session in, verdicts out. Run by test/run.sh. */
public class ProbeLogTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean any(List<String> v, String start, String contains) {
        for (String s : v) if (s.startsWith(start) && s.contains(contains)) return true;
        return false;
    }

    static int stepIdx(String key) { for (int i = 0; i < ProbeLog.STEPS.length; i++) if (ProbeLog.STEPS[i].key.equals(key)) return i; return -1; }

    /** A car that behaves as the app assumes (driver door = right front). */
    /** A probe with a baseline and the power step, the car's power reading going through {@code values} after the baseline of 3; the event only when asked. */
    static ProbeLog powered(boolean event, String... values) {
        ProbeLog p = new ProbeLog();
        long t = 1000;
        p.startStep(t, stepIdx("baseline"));
        p.sample(t, ProbeLog.POWER, "3");
        p.startStep(t += 3000, stepIdx("power"));
        for (String x : values) { p.sample(t += 2000, ProbeLog.POWER, x); if (event) p.event(t, "body", 557862927); }
        return p;
    }

    static void powerChecks() {
        // power: the app counts only a reading that is neither 2 nor 3 as off
        check(any(powered(true, "1", "3").verdicts(true), "OK", "off (1) and on (3), as the app assumes (the car sent 2 power events)"), "power: off then on is OK");
        check(any(powered(false, "1", "3").verdicts(true), "OK", "the car sent no power event, so the app learns of it from its poll"), "power: with no event it says the poll is what tells the app");
        check(any(powered(true, "2", "3").verdicts(true), "MISMATCH", "never showed an off value") && any(powered(true, "2", "3").verdicts(true), "MISMATCH", "2 is accessory"),
                "power: a car that rests at accessory is a mismatch, the drive would never end");
        check(any(powered(true, "1").verdicts(true), "MISMATCH", "never back to 3"), "power: off and never back on is a mismatch");
        check(any(powered(true, "2", "1", "3").verdicts(true), "OK", "off (1) and on (3)"), "power: through accessory to off and back is OK");
        check(any(powered(true, "0", "3").verdicts(true), "OK", "off (0) and on (3)"), "power: any other off value counts, as the app counts it");
        check(any(powered(true).verdicts(true), "NO CHANGE", "power"), "power: nothing moved is no change");

    }

    static ProbeLog goodCar() {
        ProbeLog p = new ProbeLog();
        long t = 1000;
        p.startStep(t, stepIdx("baseline"));
        for (String[] s : new String[][]{{ProbeLog.LOCK, "2"}, {ProbeLog.DOOR_LF, "1"}, {ProbeLog.DOOR_RF, "1"}, {ProbeLog.GEAR, "1"}, {ProbeLog.POWER, "3"}, {ProbeLog.MEMORY, "0"}}) p.sample(t, s[0], s[1]);
        p.startStep(t += 5000, stepIdx("unlock")); p.sample(t += 500, ProbeLog.LOCK, "1"); p.event(t, "cabin", 557856514);
        p.startStep(t += 3000, stepIdx("driver_open")); p.sample(t += 400, ProbeLog.DOOR_RF, "2"); p.event(t, "body", 557862944);
        p.startStep(t += 3000, stepIdx("driver_close")); p.sample(t += 400, ProbeLog.DOOR_RF, "1");
        p.startStep(t += 3000, stepIdx("passenger_open")); p.sample(t += 400, ProbeLog.DOOR_LF, "2"); p.event(t, "body", 557862943);
        p.startStep(t += 3000, stepIdx("passenger_close")); p.sample(t += 400, ProbeLog.DOOR_LF, "1");
        p.startStep(t += 3000, stepIdx("lock")); p.sample(t += 400, ProbeLog.LOCK, "2"); p.event(t, "cabin", 557856514);
        p.startStep(t += 3000, stepIdx("gear"));
        for (String g : new String[]{"4", "2", "3", "1"}) { p.sample(t += 1000, ProbeLog.GEAR, g); p.event(t, "cabin", 557857290); }
        p.startStep(t += 3000, stepIdx("seat")); p.sample(t += 500, ProbeLog.MEMORY, "1"); p.sample(t += 500, ProbeLog.MEMORY, "0");
        p.startStep(t += 3000, stepIdx("mode"));
        p.startStep(t += 3000, stepIdx("power")); p.sample(t += 500, ProbeLog.POWER, "1"); p.sample(t += 5000, ProbeLog.POWER, "3"); p.event(t, "body", 557862927);
        return p;
    }

    static java.util.Map<Integer, Integer> map(int... kv) {
        java.util.Map<Integer, Integer> m = new java.util.HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    static final String MAC_A = "AA:BB:CC:00:00:0A", MAC_B = "AA:BB:CC:00:00:0B";

    static ProbePhones.Phone phone(String id, String mac, boolean connected, boolean onCarPlay) {
        return new ProbePhones.Phone(id, mac, connected, true, false, connected ? 1 : 0, map(2, connected ? 3 : 1), onCarPlay ? map(512, 4) : map(512, 1), map());
    }

    /** One sampler pass: phone A as given, phone B always connected and off CarPlay, and what CarPlay names as active. */
    static void pass(ProbeLog log, ProbePhones ph, long t, boolean aConnected, boolean aOnCarPlay) {
        for (String[] r : ph.readings(java.util.Arrays.asList(phone("id-a", MAC_A, aConnected, aOnCarPlay), phone("id-b", MAC_B, true, false)))) log.sample(t, r[0], r[1]);
        log.sample(t, ProbePhones.ACTIVE, ph.name(aOnCarPlay ? MAC_A : null));
    }

    /** Phone A starts on CarPlay; {@code away} and {@code back} are what A reads during those two steps: connected, on CarPlay. */
    static List<String> phoneRun(boolean[] away, boolean[] back) {
        ProbeLog log = new ProbeLog();
        ProbePhones ph = new ProbePhones();
        log.startStep(0, stepIdx("baseline")); pass(log, ph, 100, true, true);
        log.startStep(1000, stepIdx("phone_away")); pass(log, ph, 1500, away[0], away[1]);
        if (back != null) { log.startStep(40000, stepIdx("phone_back")); pass(log, ph, 41000, back[0], back[1]); }
        return log.verdicts(true);
    }

    /** The phone steps (SPEC 9.12): can the car's own phone list tell that a phone has left? */
    static void phoneChecks() {
        ProbePhones ph = new ProbePhones();
        List<String[]> first = ph.readings(java.util.Arrays.asList(phone("id-a", MAC_A, true, true), phone("id-b", MAC_B, false, false)));
        StringBuilder all = new StringBuilder();
        for (String[] r : first) all.append(r[0]).append('=').append(r[1]).append('\n');
        String text = all.toString();
        check(text.contains("phone1.connected_list=yes") && text.contains("phone2.connected_list=no") && text.contains("phone1.projection=512=4") && text.contains("phone1.links=2=3") && text.contains("phone1.bt_profiles=-"),
                "phones are recorded as phone 1 and phone 2 with their states");
        check(!text.contains("AA:BB") && !text.contains("id-a"), "no address or device id is ever in a reading");
        check(ph.name(MAC_B.toLowerCase()).equals("phone 2") && ph.name(null).equals("none") && ph.name("11:22:33:44:55:66").equals("a phone not in the list"), "an address is only ever turned into a phone number");
        List<String[]> swapped = ph.readings(java.util.Arrays.asList(phone("id-b", MAC_B, true, false)));
        StringBuilder sw = new StringBuilder();
        for (String[] r : swapped) sw.append(r[0]).append('=').append(r[1]).append('\n');
        check(sw.toString().contains("phone2.connected_list=yes") && sw.toString().contains("phone1.connected_list=no") && sw.toString().contains("phone1.projection=-"),
                "a phone keeps its number, and one the car stops listing reads as not connected");

        List<String> v = phoneRun(new boolean[]{false, false}, new boolean[]{true, true});
        check(any(v, "OK", "phone presence: the connected list dropped phone 1"), "a list that drops a phone that left is OK");
        check(any(v, "OK", "phone return: CarPlay came back to phone 1"), "CarPlay returning to the same phone is OK");
        check(any(v, "INFO", "while it was away") && v.toString().contains("projection 512=4 -> 512=1"), "the other states that moved are listed");
        v = phoneRun(new boolean[]{true, false}, new boolean[]{true, false});
        check(any(v, "MISMATCH", "still said phone 1 was connected"), "a list that keeps a departed phone is a mismatch");
        check(any(v, "INFO", "phone return: CarPlay had not come back to phone 1"), "CarPlay not returning is said");
        v = phoneRun(new boolean[]{true, true}, null);
        check(any(v, "NO CHANGE", "phone 1 never left"), "a phone that never left proves nothing, and says so");
        v = phoneRun(new boolean[]{false, true}, null);
        check(any(v, "OK", "phone presence: the connected list dropped phone 1"), "the list dropping the phone counts even before CarPlay notices");

        ProbeLog idle = new ProbeLog(); ProbePhones ip = new ProbePhones();
        idle.startStep(0, stepIdx("baseline")); pass(idle, ip, 100, true, false);
        check(any(idle.verdicts(true), "NOT TESTED", "phone presence"), "phone steps not done are NOT TESTED");
        idle.startStep(1000, stepIdx("phone_away")); pass(idle, ip, 1500, false, false);
        check(any(idle.verdicts(true), "INFO", "no phone was on wireless CarPlay"), "with no phone on CarPlay nothing is concluded");
        ProbeLog silent = new ProbeLog(); silent.startStep(0, stepIdx("baseline"));
        check(any(silent.verdicts(true), "NOT SEEN", "listed no phones"), "no phones listed is said plainly");
        ProbeLog deaf = new ProbeLog(); deaf.startStep(0, stepIdx("baseline"));
        for (String[] r : new ProbePhones().readings(java.util.Arrays.asList(phone("id-a", MAC_A, true, true)))) deaf.sample(0, r[0], r[1]);
        deaf.sample(0, ProbePhones.ACTIVE, null);
        check(any(deaf.verdicts(true), "NOT SEEN", "did not say which phone"), "CarPlay not answering is said, and the list is still judged");
        check(stepIdx("phone_away") < stepIdx("phone_back"), "the phone steps are in order");
    }

    /** A probe the car stopped is built again from its journal, and carries on. */
    static void journalChecks() {
        StringBuilder journal = new StringBuilder();
        ProbeLog a = new ProbeLog();
        a.record(journal::append);
        a.startStep(1000, stepIdx("baseline"));
        a.sample(1100, ProbeLog.LOCK, "2"); a.sample(1200, "x.getOdd", null); a.sample(1250, "y.getText", "tab\there\nline \\ -");
        a.sample(1300, ProbeLog.LOCK, "2");
        a.startStep(2000, stepIdx("unlock")); a.sample(2100, ProbeLog.LOCK, "1"); a.event(2200, "cabin", 557856514);
        a.startStep(3000, stepIdx("driver_open")); a.unstart(stepIdx("driver_open"));
        a.startStep(4000, stepIdx("seat")); a.key(4100, 1, "L 5"); a.memory(4200, 2, null);
        ProbeLog b = ProbeLog.replay(journal.toString());
        check(b.report(true).equals(a.report(true)), "journal: replaying it gives the same report");
        check(b.step() == stepIdx("seat") && b.started(stepIdx("seat")) && !b.started(stepIdx("driver_open")), "journal: the step reached and a skipped step come back");
        int lines = journal.toString().split("\n").length;
        a.sample(4300, ProbeLog.LOCK, "1");
        check(journal.toString().split("\n").length == lines, "journal: a reading that has not changed adds nothing");

        // the app was stopped half way through a line
        String cut = journal.toString() + "R\t4400\t=" + ProbeLog.LOCK + "\t=2";
        check(ProbeLog.replay(cut).report(true).equals(a.report(true)), "journal: a line cut off by the stop is left out");

        // carry on after the screen restarted, so the clock is back near zero
        StringBuilder more = new StringBuilder(cut).append('\n');
        ProbeLog c = ProbeLog.replay(cut);
        c.record(more::append);
        c.carryOn(50);
        c.sample(60, ProbeLog.LOCK, "2");
        String report = c.report(true);
        check(report.startsWith("CARRIED ON: the app was stopped during seat"), "journal: the report says the probe carried on, and where");
        check(c.changes().get(c.changes().size() - 1).step == stepIdx("seat") && c.changes().get(c.changes().size() - 1).t >= 4200,
                "journal: a change after carrying on belongs to the same step, and time does not go back");
        check(ProbeLog.replay(more.toString()).report(true).equals(report), "journal: a probe that carried on can itself be replayed");
        check(ProbeLog.replay("").step() == -1 && ProbeLog.replay("nonsense\nS\t1\t=no_such_step\t.\n").step() == -1, "journal: nothing usable gives no step to carry on from");
    }

    public static void main(String[] args) {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();
        journalChecks();
        ProbeLog g = goodCar();
        List<String> v = g.verdicts(true);
        check(any(v, "OK", "unlock: left-front lock") && any(v, "OK", "lock: left-front lock"), "a car that behaves as assumed: unlock and lock are OK");
        check("right".equals(g.driverSide()), "the driver's door is found from which front door opened (right)");
        check(any(v, "OK", "driver's door: the app watches the right front one, the car moved the right"), "the app's driver side matches");
        check(any(v, "OK", "closing the driver's door reads 2 -> 1"), "door closed is 1, open is 2");
        check(any(v, "OK", "gear: expected D 4, R 2, N 3, P 1"), "gear D, R, N, P as assumed");
        check(any(v, "OK", "power: body.getPowerLevel went 3 -> 1 -> 3: off (1) and on (3)") && any(v, "OK", "the car sent 1 power event"), "power: off and back on, as assumed, is OK and says how many events came");
        check(any(v, "NO CHANGE", "special mode"), "no mode reading moved: reported as no known signal");
        check(any(v, "OK", "event cabin 557856514 during 'unlock'") && any(v, "OK", "event body 557862943 or 557862944 during 'driver_open'") && any(v, "OK", "event body 557862927 during 'power'"), "watched events that fired are OK");
        check(!any(v, "NOT SEEN", "event cabin") && !any(v, "NOT SEEN", "event body"), "no watched event is missing in the good session");
        check(g.report(true).contains("TIMELINE") && g.report(true).contains("VERDICTS"), "the report has verdicts and a timeline");

        // the app was set to the wrong side
        check(any(g.verdicts(false), "MISMATCH", "set driver_side to right"), "wrong driver side is flagged with the fix");

        // a car that disagrees: unlock reads 1 -> 3, door open reads 1, no events, special mode moves
        ProbeLog b = new ProbeLog();
        long t = 0;
        b.startStep(t, stepIdx("baseline"));
        b.sample(t, ProbeLog.LOCK, "1"); b.sample(t, ProbeLog.DOOR_RF, "0"); b.sample(t, ProbeLog.GEAR, "0");
        b.startStep(t += 1000, stepIdx("unlock")); b.sample(t += 100, ProbeLog.LOCK, "3");
        b.startStep(t += 1000, stepIdx("driver_open")); b.sample(t += 100, ProbeLog.DOOR_RF, "1");
        b.startStep(t += 1000, stepIdx("gear")); b.sample(t += 100, ProbeLog.GEAR, "5");
        b.startStep(t += 1000, stepIdx("mode")); b.sample(t += 100, "setting.getCampingBlanceState", "1"); b.sample(t, "setting.getCampingBlanceState", "2");
        List<String> bv = b.verdicts(true);
        check(any(bv, "MISMATCH", "unlock: left-front lock") && bv.toString().contains("1 -> 3"), "a lock reading that goes 1 -> 3 is a mismatch, with what it did");
        check(any(bv, "NO CHANGE", "driver door") && b.driverSide() == null, "a door that never reaches 2 is reported, side unknown");
        check(any(bv, "MISMATCH", "gear: expected"), "an unexpected gear sequence is a mismatch");
        check(any(bv, "INFO", "campingBlance") || bv.toString().contains("getCampingBlanceState 1 -> 2"), "a moved candidate reading is listed for special modes");
        check(any(bv, "NOT SEEN", "event cabin 557856514 during 'unlock'"), "a watched event that never fired is called out");
        check(any(bv, "NOT TESTED", "recall of an empty slot") && any(bv, "NOT TESTED", "power"), "steps not done are NOT TESTED, not failures");
        check(b.eventsText().contains("no change events"), "no events at all is stated plainly");
        ProbeLog sk = goodCar();
        sk.unstart(stepIdx("recall_empty"));
        check(any(sk.verdicts(true), "NOT TESTED", "recall of an empty slot"), "a skipped step is NOT TESTED even if readings moved meanwhile");

        // movement questions (sixteenth pass): the scale, an empty slot, the seat comfort callback, the sunshade
        final String H = "setting.getSeatHorizationDriver", BR = "setting.getSeatbackrestPostionDriver", SUN = "body.getWindowOpenPercentPanel";
        ProbeLog m = new ProbeLog();
        long mt = 0;
        m.startStep(mt, stepIdx("baseline")); m.sample(mt, H, "20.0"); m.sample(mt, BR, "40.0"); m.sample(mt, ProbeLog.MEMORY, "0");
        m.startStep(mt += 1000, stepIdx("seat")); m.sample(mt += 500, H, "55.5"); m.sample(mt += 500, H, "80.0"); m.sample(mt, ProbeLog.MEMORY, "1");
        m.startStep(mt += 1000, stepIdx("recall_empty")); m.sample(mt += 500, ProbeLog.MEMORY, "2"); m.sample(mt += 500, ProbeLog.MEMORY, "0");
        m.startStep(mt += 1000, stepIdx("comfort")); m.event(mt, "setting", 1079); m.sample(mt += 500, "setting.getSeatHeatingStateDriver", "0"); m.sample(mt += 500, "setting.getSeatHeatingStateDriver", "2");
        m.startStep(mt += 1000, stepIdx("sunshade")); m.sample(mt += 500, SUN, "0"); m.sample(mt += 500, SUN, "100"); m.sample(mt += 500, "body.getSunroofWindowblindPosition", "1");
        m.startStep(mt += 1000, stepIdx("light")); m.sample(mt, ProbeLog.LIGHT, "4"); m.sample(mt, ProbeLog.DAYNIGHT, "1"); m.sample(mt, "setting.getHudBrightness", "6"); m.sample(mt, ProbeLog.LUX, null);
        m.sample(mt += 500, ProbeLog.LIGHT, "1"); m.sample(mt += 500, ProbeLog.LIGHT, "4");
        List<String> mv = m.verdicts(true);
        check(any(mv, "OK", "light sensor: sensor.getLightIntensity went 4 -> 1 -> 4") && mv.toString().contains("HUD level 6") && any(mv, "INFO", "Android light sensor: no reading") && !mv.toString().contains("none on this head unit"), "a light level that moves within 1..5 is OK and the others are listed; a silent Android sensor is not called absent");
        check(any(mv, "OK", "position scale: positions run within 0..100"), "positions that run 20..80 are a 0..100 scale");
        check(any(mv, "INFO", "recall of an EMPTY slot"), "an empty recall is reported");
        check(any(mv, "INFO", "recall of an EMPTY slot") && mv.toString().contains("went 1 -> 2 -> 0") && mv.toString().contains("state reading differs"), "an empty-slot recall that changes the state reading could be told apart");
        check(any(mv, "INFO", "seat comfort events: setting callback ids 1079x1") && mv.toString().contains("getSeatHeatingStateDriver 0 -> 2"), "seat comfort callback ids and readings are listed");
        check(any(mv, "INFO", "sunshade: body.getWindowOpenPercentPanel went 0 -> 100"), "the sunshade readings are listed");
        ProbeLog fr = new ProbeLog(); long ft = 0;
        fr.startStep(ft, stepIdx("baseline")); fr.sample(ft, H, "0.1"); fr.startStep(ft += 1000, stepIdx("seat")); fr.sample(ft += 500, H, "0.5"); fr.sample(ft += 500, H, "0.9");
        check(any(fr.verdicts(true), "MISMATCH", "look like fractions"), "positions that stay within 0..1 are flagged as fractions");
        ProbeLog out = new ProbeLog(); long ot = 0;
        out.startStep(ot, stepIdx("baseline")); out.sample(ot, H, "20"); out.startStep(ot += 1000, stepIdx("seat")); out.sample(ot += 500, H, "400"); out.sample(ot += 500, H, "30");
        check(any(out.verdicts(true), "MISMATCH", "read outside 0..100"), "a position outside 0..100 is flagged");
        ProbeLog flat = new ProbeLog(); flat.startStep(0, stepIdx("light")); flat.sample(0, ProbeLog.LIGHT, "3"); flat.sample(500, ProbeLog.LIGHT, "3");
        check(any(flat.verdicts(true), "NO CHANGE", "stayed 3"), "a light level that never moves is reported as possibly not filled in");
        ProbeLog wild = new ProbeLog(); wild.startStep(0, stepIdx("light")); wild.sample(0, ProbeLog.LIGHT, "0"); wild.sample(500, ProbeLog.LIGHT, "900");
        check(any(wild.verdicts(true), "MISMATCH", "outside the 1..5"), "a light reading outside 1..5 is a mismatch");
        ProbeLog lux = new ProbeLog(); lux.startStep(0, stepIdx("light")); lux.sample(0, ProbeLog.LIGHT, null); lux.sample(0, ProbeLog.LUX, "300.0"); lux.sample(500, ProbeLog.LUX, "5.0");
        check(any(lux.verdicts(true), "NOT SEEN", "gave no answer") && any(lux.verdicts(true), "INFO", "lux went 300.0 -> 5.0"), "Android's light sensor is reported when the car's is silent");
        ProbeLog dark = new ProbeLog(); dark.startStep(0, stepIdx("light")); dark.sample(0, ProbeLog.LIGHT, null); dark.sample(0, ProbeLog.LUX, null);
        check(any(dark.verdicts(true), "NO CHANGE", "follow the sun"), "no light reading anywhere is said plainly");
        ProbeLog none = new ProbeLog(); none.startStep(0, stepIdx("baseline"));
        check(any(none.verdicts(true), "NO CHANGE", "position scale") && any(none.verdicts(true), "NOT TESTED", "recall of an empty slot") && any(none.verdicts(true), "NOT TESTED", "sunshade"), "no position readings and untested steps are not failures");
        // the account message: a shape and a checksum, never the bytes
        String shp = ProbeLog.shapeOf(new byte[]{0, 'A', 'b', 0x7f, (byte) 0xff, 0});
        check(shp.startsWith("len 6 shape 0ppxx0 crc ") && !shp.contains("Ab"), "account message: length, one letter per byte and a checksum, not the bytes");
        check(ProbeLog.shapeOf(null).equals("null") && ProbeLog.shapeOf(new byte[0]).startsWith("len 0 shape - crc "), "account message: null and empty are told apart");
        check(!ProbeLog.shapeOf(new byte[]{1, 2, 3}).equals(ProbeLog.shapeOf(new byte[]{1, 2, 4})), "account message: a changed byte changes the checksum");
        check(ProbeLog.shapeOf(new byte[100]).contains("...") && ProbeLog.shapeOf(new byte[100]).startsWith("len 100 shape " + "0".repeat(48) + "..."), "account message: the shape is cut at 48 bytes");
        // every reading a verdict looks at is one the probe samples (Android's light sensor and the account message's shape are sampled on their own)
        java.util.Set<String> sampled = new java.util.HashSet<>();
        for (String[] r : com.chrisfriday.driverprofiles.profiles.CarReads.probe()) sampled.add(r[0] + "." + r[1]);
        java.util.List<String> read = new java.util.ArrayList<>(java.util.Arrays.asList(ProbeLog.LOCK, ProbeLog.GEAR, ProbeLog.POWER, ProbeLog.DOOR_LF, ProbeLog.DOOR_RF, ProbeLog.MEMORY,
                ProbeLog.SPEED, ProbeLog.LIGHT, ProbeLog.DAYNIGHT, ProbeLog.HUD_LEVEL, ProbeLog.SUNSHADE_POS));
        for (String[] group : new String[][]{ProbeLog.POSITIONS, ProbeLog.COMFORT, ProbeLog.MODE_CANDIDATES}) java.util.Collections.addAll(read, group);
        read.removeAll(sampled);
        check(read.isEmpty(), "every reading the verdicts look at is sampled" + (read.isEmpty() ? "" : " (not: " + read + ")"));
        // the finished probe: the driving side is offered only when the car showed one and it differs from the app's
        check(new ProbeLog.Result("r", "p", "right").offersSide(false), "result: the car says right and the app has left, so the change is offered");
        check(new ProbeLog.Result("r", "p", "left").offersSide(true), "result: the car says left and the app has right, so the change is offered");
        check(!new ProbeLog.Result("r", "p", "right").offersSide(true) && !new ProbeLog.Result("r", "p", "left").offersSide(false), "result: the same side is not offered");
        check(!new ProbeLog.Result("r", "p", "").offersSide(true) && !new ProbeLog.Result("r", "p", null).offersSide(false), "result: no side seen, nothing is offered");

        phoneChecks();
        powerChecks();

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
