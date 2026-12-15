package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The seven Alerts on the wire: each line's setter and numbers, lane assist's mode map, and the getter-to-Readings pairing. Run from app/ by test/run.sh. */
public class AlertWireTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        Object[][] lines = {
            {AlertTick.Line.LANE, "setLaneAssistType", 1, 4},
            {AlertTick.Line.TONE, "setTsrLitSpdChgSwitchState", 1, 2},
            {AlertTick.Line.SLW, "setIntelligentSpeedLimitAlertState", 1, 2},
            {AlertTick.Line.CPD, "setCpdStatus", 2, 1},
            {AlertTick.Line.FCTB, "setFrontTrafficBrakeAlertState", 1, 2},
            {AlertTick.Line.ELKA, "setEmergencyLaneAssistanceState", 1, 2},
            {AlertTick.Line.AEB, "setAiEmergencyBrakeState", 1, 2},
        };
        for (Object[] l : lines) {
            AlertTick.Line line = (AlertTick.Line) l[0];
            check(AlertWire.setter(line).equals(l[1]) && AlertWire.off(line) == (Integer) l[2] && AlertWire.on(line) == (Integer) l[3],
                    line + ": " + l[1] + ", off writes " + l[2] + ", on writes " + l[3]);
        }
        check(AlertTick.Line.values().length == lines.length, "every line has an entry");

        check(AlertWire.laneOn(1) == 2 && AlertWire.laneOn(2) == 5 && AlertWire.laneOn(3) == 4, "lane: Warning writes 2, Prevent 5, Both 4");
        check(AlertWire.laneOn(0) == 4 && AlertWire.laneOn(-1) == 4 && AlertWire.laneOn(9) == 4, "lane: anything else is Both");

        // every Alert but driver monitoring owns at least one line
        boolean owned = true;
        for (Setting s : Alerts.ALL) if (s != Setting.ADAS_DMS) {
            boolean has = false;
            for (AlertTick.Line l : AlertTick.Line.values()) has |= belongs(s, l);
            owned &= has;
        }
        check(owned, "every Alert except driver monitoring has a line");

        // the getters: each name fills its own Readings field
        Map<String, Integer> answers = new HashMap<>();
        int n = 100;
        for (String g : AlertWire.getters()) answers.put(g, n++);
        List<String> asked = new ArrayList<>();
        Alerts.Readings r = new Alerts.Readings();
        AlertWire.read(g -> { asked.add(g); Integer v = answers.get(g); return v == null ? Integer.MIN_VALUE : v; }, r);
        check(asked.equals(AlertWire.getters()), "read: asks every getter once, in order: " + asked);
        check(r.lane == 100 && r.tone == 101 && r.slw2d5 == 102 && r.slw2b4 == 103 && r.cpd == 104 && r.fctb == 105 && r.elka32f == 106 && r.elka2f0 == 107 && r.aeb == 108,
                "read: lane, tone, slw 2D5, slw 2B4, cpd, fctb, elka 32F, elka 2F0, aeb each land in their own field");
        Alerts.Readings none = new Alerts.Readings();
        AlertWire.read(g -> Integer.MIN_VALUE, none);
        check(none.lane == Alerts.Readings.NONE && none.aeb == Alerts.Readings.NONE && none.elka2f0 == Alerts.Readings.NONE, "read: no answer leaves every field NONE");
        check(Alerts.state(Setting.ADAS_LANE, none) == Alerts.UNKNOWN && Alerts.state(Setting.ADAS_CHIME, none) == Alerts.UNKNOWN, "read: no answers decode as unknown");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    private static boolean belongs(Setting s, AlertTick.Line l) {
        switch (s) {
            case ADAS_LANE: return l == AlertTick.Line.LANE;
            case ADAS_CHIME: return l == AlertTick.Line.TONE || l == AlertTick.Line.SLW;
            case ADAS_CPD: return l == AlertTick.Line.CPD;
            case ADAS_FCTB: return l == AlertTick.Line.FCTB;
            case ADAS_ELKA: return l == AlertTick.Line.ELKA;
            case ADAS_AEB: return l == AlertTick.Line.AEB;
            default: return false;
        }
    }
}
