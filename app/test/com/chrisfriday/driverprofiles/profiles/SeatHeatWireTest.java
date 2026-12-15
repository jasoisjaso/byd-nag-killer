package com.chrisfriday.driverprofiles.profiles;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Seat heating wire rules over a fake of the car. Run from app/ by test/run.sh. */
public class SeatHeatWireTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Gates.Reader car(Map<String, Integer> a) {
        return (svc, getter, args) -> { Integer v = a.get(svc + "." + getter); return v == null ? Gates.NO_ANSWER : v; };
    }

    public static void main(String[] args) {
        Map<String, Integer> a = new HashMap<>();
        a.put("setting.getSeatHeatingStateDriver", 3);
        a.put("setting.getSeatHeatingNotL1PState", 2);
        Gates.Reader r = car(a);
        check(SeatHeatWire.state(r, true) == 3 && SeatHeatWire.state(r, false) == 2, "state: 1..3 read as they are");
        check(SeatHeatWire.name(1).equals("off") && SeatHeatWire.name(2).equals("low") && SeatHeatWire.name(3).equals("high"), "name: read 1 off, 2 low, 3 high");
        a.put("setting.getSeatHeatingNotL1PState", 0);
        a.put("setting.getSeatHeatingStatePassenger", 1);
        check(SeatHeatWire.state(r, false) == 1, "state: the passenger falls back to getSeatHeatingStatePassenger");
        a.put("setting.getSeatHeatingStatePassenger", 9);
        check(SeatHeatWire.state(r, false) == -1, "state: nothing in 1..3 means no heating there");
        a.put("setting.getSeatHeatingStateDriver", 0);
        check(SeatHeatWire.state(r, true) == -1, "state: the driver has no fallback");
        check(SeatHeatWire.state(car(new HashMap<>()), true) == -1, "state: no answer means no heating");

        a.put("setting.getSeatHeatingStateDriver", 1);
        a.put("setting.getSeatHeatingNotL1PState", 1);
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("driverHeat", "high");
        v.put("passengerHeat", "low");
        check(WireCallsText(SeatHeatWire.plan(v, r)).equals("setting.setSeatHeatingStateDriver(1) setting.setSeatHeatingStatePassenger(2)"), "plan: high writes 1 and low writes 2 (the ends swap)");
        v.put("driverHeat", "off");
        v.put("passengerHeat", "whatever");
        check(WireCallsText(SeatHeatWire.plan(v, r)).equals("setting.setSeatHeatingStateDriver(3) setting.setSeatHeatingStatePassenger(3)"), "plan: off and anything unknown write 3");
        v.remove("driverHeat");
        check(WireCallsText(SeatHeatWire.plan(v, r)).equals("setting.setSeatHeatingStatePassenger(3)"), "plan: a seat the profile does not mention gets no call");
        a.put("setting.getSeatHeatingNotL1PState", 0);
        a.put("setting.getSeatHeatingStatePassenger", 0);
        check(SeatHeatWire.plan(v, r).isEmpty(), "plan: a seat with no heating gets no call");
        check(SeatHeatWire.plan(v, r).isEmpty() && SeatHeatWire.plan(new LinkedHashMap<>(), r).isEmpty(), "plan: an empty value is no calls");
        // heating and ventilation share one number table: every level writes what SeatFans says, and every reading is named as SeatFans names it
        for (int lvl : new int[] {SeatFans.OFF, SeatFans.LOW, SeatFans.HIGH}) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("driverHeat", SeatFans.name(lvl));
            Map<String, Integer> fit = new HashMap<>();
            fit.put("setting.getSeatHeatingStateDriver", 1);
            check(WireCallsText(SeatHeatWire.plan(one, car(fit))).equals("setting.setSeatHeatingStateDriver(" + SeatFans.toWrite(lvl) + ")"), "shared table: heating level " + lvl + " writes what ventilation writes");
            check(SeatHeatWire.name(lvl + 1).equals(SeatFans.name(lvl)), "shared table: heating reading " + (lvl + 1) + " is named as ventilation names it");
        }
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    static String WireCallsText(java.util.List<WireCall> l) {
        StringBuilder b = new StringBuilder();
        for (WireCall c : l) b.append(b.length() > 0 ? " " : "").append(c);
        return b.toString();
    }
}
