package com.chrisfriday.driverprofiles.profiles;

/** The seven Alerts: which Settings they are, what the car's raw answers mean, and that nothing else is treated as one. Run from app/ by test/run.sh. */
public class AlertsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final int N = Alerts.Readings.NONE;

    public static void main(String[] args) {
        TestLang.en();

        // which Settings are Alerts
        check(Alerts.ALL.length == 7, "seven Alerts");
        int adas = 0;
        boolean allAdas = true;
        for (Setting s : Setting.values()) if (s.group == Setting.Group.ADAS || s.group == Setting.Group.SAFETY) { adas++; allAdas &= Alerts.is(s) || java.util.EnumSet.of(Setting.ADAS_SPEED_WARN, Setting.ADAS_BSD, Setting.ADAS_DOW, Setting.ADAS_RCW, Setting.ADAS_FCW, Setting.ADAS_FCTA, Setting.ADAS_RCTA, Setting.ADAS_RCTB, Setting.SPOKEN_ALERTS, Setting.ADAS_FATIGUE, Setting.ADAS_DISTRACTION).contains(s); }
        check(allAdas && adas == 18 && !Alerts.is(Setting.ADAS_SPEED_WARN) && !Alerts.is(Setting.ADAS_BSD) && !Alerts.is(Setting.ADAS_DOW), "every driver-assistance Setting is an Alert except the speed limit warning and the ordinary Parts: blind spot, door open, the collision and cross traffic warnings, spoken alerts and the two monitoring warnings");
        check(!Alerts.is(Setting.CLIMATE) && !Alerts.is(Setting.SEAT_CLIMATE) && !Alerts.is(Setting.DRIVE_MODE), "other Settings are not Alerts");
        check(DriveStart.ALERTS == Alerts.ALL, "the drive-start order is the Alerts' own");
        boolean safetyOk = true;
        for (Setting s : Alerts.ALL) safetyOk &= s.isSafety() == (s == Setting.ADAS_CPD || s == Setting.ADAS_FCTB || s == Setting.ADAS_ELKA || s == Setting.ADAS_AEB);
        check(safetyOk, "four Alerts are safety systems: child detection, cross traffic brake, emergency lane keeping, emergency braking");

        // names and the old app's keys: one for each Alert, none shared
        java.util.Set<String> labels = new java.util.HashSet<>(), keys = new java.util.HashSet<>();
        boolean named = true;
        for (Setting s : Alerts.ALL) { named &= labels.add(Alerts.labelKey(s)) & keys.add(Alerts.prefKey(s)) & !Alerts.label(s).startsWith("alert."); }
        check(named, "each Alert has its own label key (found in the language file) and its own saved key");
        check(Alerts.prefKey(Setting.ADAS_DMS).equals("dms_off") && Alerts.prefKey(Setting.ADAS_LANE).equals("lane_off") && Alerts.prefKey(Setting.ADAS_CHIME).equals("tone_off")
                && Alerts.prefKey(Setting.ADAS_CPD).equals("cpd_off") && Alerts.prefKey(Setting.ADAS_FCTB).equals("fctb_off") && Alerts.prefKey(Setting.ADAS_ELKA).equals("elka_off")
                && Alerts.prefKey(Setting.ADAS_AEB).equals("aeb_off"), "the old app's saved keys are unchanged (the one-time upgrade reads them)");
        check(Alerts.label(Setting.ADAS_FCTB).equals("Cross traffic brake") && Alerts.label(Setting.ADAS_CPD).equals("Child detection"), "the button's short names are kept");

        // a Setting that is not an Alert is refused, not mistaken for one
        for (Setting s : new Setting[]{Setting.ADAS_SPEED_WARN, Setting.CLIMATE}) {
            boolean a = false, b = false, c = false;
            try { Alerts.label(s); } catch (IllegalArgumentException e) { a = true; }
            try { Alerts.prefKey(s); } catch (IllegalArgumentException e) { b = true; }
            try { Alerts.state(s, new Alerts.Readings()); } catch (IllegalArgumentException e) { c = true; }
            check(a && b && c, s + ": refused by label, key and state");
        }

        // nothing read yet: every Alert is unknown
        Alerts.Readings none = new Alerts.Readings();
        boolean unknown = true;
        for (Setting s : Alerts.ALL) unknown &= Alerts.state(s, none) == Alerts.UNKNOWN;
        check(unknown, "before any reading every Alert is unknown");
        check(Alerts.laneMode(none) == null, "before any reading the lane mode is unknown");

        // driver monitoring: on when any of the three is on, unknown until the master is read
        Alerts.Readings r = new Alerts.Readings();
        check(Alerts.state(Setting.ADAS_DMS, r) == Alerts.UNKNOWN, "DMS: master not read is unknown");
        r.dms = 0; check(Alerts.state(Setting.ADAS_DMS, r) == Alerts.OFF, "DMS: all off (fatigue and attention not read) is off");
        r.fatigue = 1; check(Alerts.state(Setting.ADAS_DMS, r) == Alerts.OFF, "DMS: master off but fatigue on is off, as the car shows it");
        r.fatigue = 0; r.attention = 1; check(Alerts.state(Setting.ADAS_DMS, r) == Alerts.OFF, "DMS: master off but attention on is off, as the car shows it");
        r.attention = 0; r.dms = 1; check(Alerts.state(Setting.ADAS_DMS, r) == Alerts.ON, "DMS: master on is on");

        // lane assist: 0 off, anything else on; the mode names
        r = new Alerts.Readings();
        r.lane = 0; check(Alerts.state(Setting.ADAS_LANE, r) == Alerts.OFF && "off".equals(Alerts.laneMode(r)), "lane: 0 is off");
        r.lane = 1; check(Alerts.state(Setting.ADAS_LANE, r) == Alerts.ON && "alert".equals(Alerts.laneMode(r)), "lane: 1 is warning (alert)");
        r.lane = 2; check(Alerts.state(Setting.ADAS_LANE, r) == Alerts.ON && "assist".equals(Alerts.laneMode(r)), "lane: 2 is prevent (assist)");
        r.lane = 3; check(Alerts.state(Setting.ADAS_LANE, r) == Alerts.ON && "assist".equals(Alerts.laneMode(r)), "lane: 3 is both (assist)");

        // speed limit chime: the prompt tone (read 0 = on, 1 = off); the warning does not count
        r = new Alerts.Readings();
        r.tone = 1; check(Alerts.tone(r) == Alerts.OFF && Alerts.state(Setting.ADAS_CHIME, r) == Alerts.OFF, "chime: tone read 1 is off");
        r.tone = 0; check(Alerts.tone(r) == Alerts.ON && Alerts.state(Setting.ADAS_CHIME, r) == Alerts.ON, "chime: tone read 0 is on");
        r = new Alerts.Readings(); r.slw2b4 = 1;
        check(Alerts.slw(r) == Alerts.ON && Alerts.state(Setting.ADAS_CHIME, r) == Alerts.UNKNOWN, "chime: the warning says nothing about the tone");
        r.tone = 1; check(Alerts.state(Setting.ADAS_CHIME, r) == Alerts.OFF, "chime: tone off with the warning on is off");

        // child detection: 1 Standard and 3 Delay on, 2 off
        r = new Alerts.Readings();
        int[] cpdRaw = {1, 3, 2, 0, 4, N};
        int[] cpdWant = {Alerts.ON, Alerts.ON, Alerts.OFF, Alerts.UNKNOWN, Alerts.UNKNOWN, Alerts.UNKNOWN};
        for (int i = 0; i < cpdRaw.length; i++) { r.cpd = cpdRaw[i]; check(Alerts.state(Setting.ADAS_CPD, r) == cpdWant[i], "child detection: " + cpdRaw[i] + " reads as " + cpdWant[i]); }

        // cross traffic brake: 1 or 2 on, 0 off, 3 not fitted
        int[] fRaw = {1, 2, 0, 3, N, 4};
        int[] fWant = {Alerts.ON, Alerts.ON, Alerts.OFF, Alerts.UNKNOWN, Alerts.UNKNOWN, Alerts.UNKNOWN};
        for (int i = 0; i < fRaw.length; i++) { r = new Alerts.Readings(); r.fctb = fRaw[i]; check(Alerts.state(Setting.ADAS_FCTB, r) == fWant[i], "cross traffic brake: " + fRaw[i] + " reads as " + fWant[i]); }

        // emergency lane keeping: two readings, on if either is on, off if either is off and none on
        Object[][] elka = {{N, N, Alerts.UNKNOWN}, {1, N, Alerts.ON}, {N, 2, Alerts.ON}, {0, N, Alerts.OFF}, {N, 0, Alerts.OFF}, {0, 1, Alerts.ON}, {0, 0, Alerts.OFF}, {3, 3, Alerts.UNKNOWN}, {3, 0, Alerts.OFF}};
        for (Object[] e : elka) {
            r = new Alerts.Readings(); r.elka32f = (Integer) e[0]; r.elka2f0 = (Integer) e[1];
            check(Alerts.state(Setting.ADAS_ELKA, r) == (Integer) e[2], "emergency lane keeping: readings " + e[0] + " and " + e[1] + " read as " + e[2]);
        }

        // emergency braking: 1 on, 0 and 2 off
        int[] aRaw = {1, 0, 2, 3, N};
        int[] aWant = {Alerts.ON, Alerts.OFF, Alerts.OFF, Alerts.UNKNOWN, Alerts.UNKNOWN};
        for (int i = 0; i < aRaw.length; i++) { r = new Alerts.Readings(); r.aeb = aRaw[i]; check(Alerts.state(Setting.ADAS_AEB, r) == aWant[i], "emergency braking: " + aRaw[i] + " reads as " + aWant[i]); }

        // one reading never leaks into another Alert
        r = new Alerts.Readings(); r.cpd = 1; r.fctb = 1; r.aeb = 1;
        check(Alerts.state(Setting.ADAS_ELKA, r) == Alerts.UNKNOWN && Alerts.state(Setting.ADAS_LANE, r) == Alerts.UNKNOWN && Alerts.state(Setting.ADAS_DMS, r) == Alerts.UNKNOWN, "an Alert reads only its own numbers");

        // a Profile's config for an Alert, both ways
        for (Setting s : Alerts.ALL) {
            java.util.Map<String, Object> on = Alerts.config(s, Alerts.ON, s == Setting.ADAS_LANE ? "assist" : null);
            java.util.Map<String, Object> off = Alerts.config(s, Alerts.OFF, s == Setting.ADAS_LANE ? "off" : null);
            check(!Alerts.isOff(s, on) && Alerts.isOff(s, off), s.key + ": config reads back as on and off");
            check(Alerts.isOff(s, off) && Alerts.config(s, Alerts.OFF, s == Setting.ADAS_LANE ? "off" : null).equals(off), s.key + ": the off config is stable");
            check(!Alerts.isOff(s, new java.util.LinkedHashMap<String, Object>()), s.key + ": an empty config is not off");
        }
        java.util.Map<String, Object> odd = new java.util.LinkedHashMap<>();
        odd.put("on", "false"); odd.put("mode", "OFF");
        check(!Alerts.isOff(Setting.ADAS_AEB, odd) && !Alerts.isOff(Setting.ADAS_LANE, odd), "odd values (a string false, wrong case) are not off");
        java.util.Map<String, Object> laneMap = Alerts.config(Setting.ADAS_LANE, Alerts.ON, "alert");
        check(laneMap.size() == 1 && "alert".equals(laneMap.get("mode")), "lane assist's config is its mode alone");
        check(Alerts.config(Setting.ADAS_LANE, Alerts.UNKNOWN, null).containsKey("mode"), "lane assist with no mode read still carries the key, as before");
        java.util.Map<String, Object> onMap = Alerts.config(Setting.ADAS_CPD, Alerts.ON, null);
        check(onMap.size() == 1 && Boolean.TRUE.equals(onMap.get("on")) && Boolean.FALSE.equals(Alerts.config(Setting.ADAS_CPD, Alerts.UNKNOWN, null).get("on")), "the other six carry on alone");
        boolean refused = false;
        try { Alerts.isOff(Setting.CLIMATE, odd); } catch (IllegalArgumentException e) { refused = true; }
        check(refused, "isOff refuses a Setting that is not an Alert");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
