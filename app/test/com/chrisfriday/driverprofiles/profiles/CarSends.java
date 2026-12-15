package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CarSends {
    private CarSends() {}

    public static final class Call {
        public final String svc, name, takes, answers;

        /** @param answers every return letter the app's way of reading the reply copes with */
        Call(String svc, String name, String takes, String answers) {
            this.svc = svc; this.name = name; this.takes = takes; this.answers = answers;
        }

        @Override public String toString() { return svc + "." + name + "(" + takes + ")" + answers; }
    }

    public static List<Call> all() {
        Map<String, Call> out = new LinkedHashMap<>();
        // the reads: the Car report's, then the probe's samples. A yes/no answer reads as 1 or 0, so an int read copes with it
        for (CarReads.Read r : CarReads.all()) add(out, r.svc, r.getter, ints(r.args().length), r.isFloat() ? "F" : "IZ");
        for (String[] p : CarReads.probe()) add(out, p[0], p[1], "", CarReads.Read.of(p[0] + ":" + p[1]).isFloat() ? "F" : "IZ");
        // each Part's setter: its fixed leading arguments, then the value
        for (Setting s : Setting.values()) for (PartsCapability.Part p : BydParts.parts(s)) if (!SealionPartsPort.GLOBAL.equals(p.target)) add(out, p.target, p.setter, ints(p.pre.length + 1), "I");   // an Android setting is no call to the car
        for (AlertTick.Line l : AlertTick.Line.values()) add(out, "assist", AlertWire.setter(l), "I", "I");
        for (boolean driver : new boolean[]{true, false}) add(out, "setting", SeatFans.ventSetter(driver), "I", "I");
        Map<String, Object> heat = new LinkedHashMap<>();
        heat.put("driverHeat", "high");
        heat.put("passengerHeat", "low");
        plan(out, SeatHeatWire.plan(heat, (svc, getter, args) -> 1));
        // the ambient plan with every part fitted and every field asked for, the whole car lit (the one area that sends setIALInfo)
        Map<String, Object> light = new LinkedHashMap<>(Setting.AMBIENT.defaults());
        light.put("area", "whole");
        plan(out, new AmbientWire().plan(AmbientPalette.EVERYTHING, light, light));
        // the moving Settings: BYD declares the seat's calls as answering nothing, which the app's int read takes as 0
        for (Setting s : Setting.values()) {
            for (MovementWire.Axis a : MovementWire.axes(s)) {
                add(out, a.svc, a.setter, "I", "IV");
                if (a.jog != null) add(out, a.svc, a.jog, "I", "IV");
            }
            if (MovementWire.recallSetter(s) != null) add(out, MovementWire.recallService(s), MovementWire.recallSetter(s), "I", "IV");
        }
        // made by AdasClient itself
        for (String[] sub : new String[][]{{"cabin", "subscribeCabinCallback"}, {"body", "subscribeCarBodyCallback"}, {"hvac", "subscribeHvacCallback"},
                {"setting", "subscribeSettingCallback"}, {"assist", "subscribeCarAssistCallback"}, {"assist", "unsubscribeCarAssistCallback"}}) add(out, sub[0], sub[1], "L", "Z");
        add(out, "root", "getCarAdapterService", "L", "L");
        add(out, "cabin", "getAccountMessage", "", "L");
        return new ArrayList<>(out.values());
    }

    private static void plan(Map<String, Call> out, List<WireCall> calls) {
        for (WireCall c : calls) add(out, c.svc, c.name, ints(c.args.length), "I");
    }

    /** Kept once per name and shape, so two callers that disagree about a call are both checked. */
    private static void add(Map<String, Call> out, String svc, String name, String takes, String answers) {
        out.putIfAbsent(svc + "." + name + "(" + takes + ")" + answers, new Call(svc, name, takes, answers));
    }

    private static String ints(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append('I');
        return b.toString();
    }
}
