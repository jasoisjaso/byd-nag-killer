package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

/** The Evo's numbers: every codec decodes and encodes what the framework's own setter domains allow, and the drive mode is asymmetric. Run from app/ by test/run.sh. */
public class EvoWireTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) {
        TestLang.en();
        // every part has both calls and every codec is marked ASSUMED (nothing here has met a car)
        boolean allAssumed = true, named = true;
        for (Setting s : EvoWire.settings()) for (EvoWire.Part p : EvoWire.parts(s)) {
            allAssumed &= p.codec.status == Wire.Status.ASSUMED || p.codec.status == Wire.Status.PROVEN;   // PROVEN only through PROVEN_ON_CAR
            named &= (p.getter.startsWith("get") || p.getter.startsWith("raw:")) && (p.setter.startsWith("set") || p.setter.startsWith("raw:")) && !p.category.isEmpty();
        }
        check(allAssumed, "every Evo codec is ASSUMED, or PROVEN through PROVEN_ON_CAR (never SEEN)");
        check(named, "every part names a getter, a setter and a device");
        check(EvoWire.settings().size() >= 19, "at least 19 settings have parts (" + EvoWire.settings().size() + ")");
        // switches: 0 and 1 only
        EvoWire.Part ea = EvoWire.parts(Setting.EASY_ENTRY).get(0);
        check(Boolean.TRUE.equals(ea.codec.decode(1)) && Boolean.FALSE.equals(ea.codec.decode(0)) && ea.codec.decode(2) == null && ea.codec.decode(-2147482648) == null, "easy entry: 1 on, 0 off, 2 and no-answer not understood");
        check(ea.codec.encode(true) == 1 && ea.codec.encode(false) == 0 && ea.codec.encode("on") == null, "easy entry: writes 1 and 0 only (the framework rejects 2)");
        EvoWire.Part wl = EvoWire.parts(Setting.WELCOME).get(0);
        check(wl.codec.encode(true) == 1 && wl.codec.encode(false) == 2 && Boolean.TRUE.equals(wl.codec.decode(1)) && Boolean.FALSE.equals(wl.codec.decode(2)) && Boolean.FALSE.equals(wl.codec.decode(0)) && wl.codec.decode(3) == null, "welcome light: BYD page writes 1 on, 2 off, reads 1 as on");
        // auto wiper: 1 on, 2 off
        EvoWire.Part w = EvoWire.parts(Setting.AUTO_WIPER).get(0);
        check(w.codec.encode(true) == 1 && w.codec.encode(false) == 2 && Boolean.TRUE.equals(w.codec.decode(1)) && Boolean.FALSE.equals(w.codec.decode(2)) && w.codec.decode(0) == null, "auto wiper: 1 on, 2 off, 0 not mapped");
        // ranges are held to the setters' own limits
        EvoWire.Part h = EvoWire.parts(Setting.HEADLIGHT_HEIGHT).get(0);
        check(h.codec.encode(0) == 1 && h.codec.encode(11) == 11 && h.codec.encode(12) == 11 && h.codec.decode(0) == null && h.codec.decode(11).equals(11), "headlight height: held to 1..11");
        // drive mode: writes are the SDK's numbers, reads are the remapped ones
        EvoWire.Part d = EvoWire.parts(Setting.DRIVE_MODE).get(0);
        check(d.codec.encode("normal") == 1 && d.codec.encode("eco") == 2 && d.codec.encode("sport") == 3 && d.codec.encode("snow") == 4 && d.codec.encode("muddy") == null, "drive mode: writes normal 1, eco 2, sport 3, snow 4");
        check("normal".equals(d.codec.decode(2)) && "eco".equals(d.codec.decode(3)) && "sport".equals(d.codec.decode(1)) && "snow".equals(d.codec.decode(4)) && d.codec.decode(5) == null && d.codec.decode(0) == null, "drive mode: reads 2 normal, 3 eco, 1 sport, 4 snow (remapped), 5 and 0 not mapped");
        // the setter remap, restated: what the framework sends for the write, then what the getter answers, must read back as the same mode
        int[] remap = {0, 2, 3, 1, 4, 5, 6};   // BYDAutoEnergyDevice.setOperationMode: 1 to 2, 2 to 3, 3 to 1, the rest unchanged
        boolean trip = true;
        for (String m : Setting.DRIVE_MODE.field("mode").choices) trip &= m.equals(d.codec.decode(remap[d.codec.encode(m)]));
        check(trip, "drive mode: every choice reads back as itself through the framework's remap");
        // the app's own choices are exactly the ones the codec has
        java.util.List<String> offered = java.util.Arrays.asList(Setting.DRIVE_MODE.field("mode").choices);
        check(offered.containsAll(java.util.Arrays.asList("eco", "normal", "sport", "snow")) && offered.size() == 4, "drive mode: the setting offers eco, normal, sport, snow");
        EvoWire.Part f = EvoWire.parts(Setting.STEERING_FEEL).get(0);
        check(f.codec.encode("comfort") == 1 && f.codec.encode("sport") == 2 && "comfort".equals(f.codec.decode(1)) && "sport".equals(f.codec.decode(2)) && f.codec.decode(0) == null, "steering feel: 1 comfort, 2 sport");
        // speed alarm: one call, "on" only writes 241 (the off marker), the speed writes while on
        java.util.List<EvoWire.Part> sp = EvoWire.parts(Setting.ADAS_SPEED_WARN);
        Map<String, Object> off = new java.util.LinkedHashMap<>(); off.put("on", false); off.put("speed", 120);
        Map<String, Object> on = new java.util.LinkedHashMap<>(); on.put("on", true); on.put("speed", 120);
        check(sp.size() == 2 && !sp.get(0).skip.test(off) && sp.get(1).skip.test(off) && sp.get(0).skip.test(on) && !sp.get(1).skip.test(on), "speed alarm: off writes only the off marker, on writes only the speed");
        check(sp.get(0).codec.encode(false) == 241 && sp.get(1).codec.encode(120) == 120 && sp.get(1).codec.encode(300) == 240, "speed alarm: 241 off, speed held to 240");
        // the fields of every setting that has parts exist in the Setting
        boolean fields = true;
        for (Setting s : EvoWire.settings()) for (EvoWire.Part p : EvoWire.parts(s)) fields &= s.field(p.field) != null;
        check(fields, "every part names a field the Setting has");
        // the second pass: numbers from BYD's own pages
        EvoWire.Part rf = EvoWire.parts(Setting.MIRROR_FOLD).get(1), cpd = EvoWire.parts(Setting.ADAS_CPD).get(0), fctb = EvoWire.parts(Setting.ADAS_FCTB).get(0);
        check("reverseTilt".equals(rf.field) && rf.codec.encode(true) == 1 && rf.codec.encode(false) == 0 && Boolean.FALSE.equals(rf.codec.decode(2)) && Boolean.TRUE.equals(rf.codec.decode(1)), "mirror reverse tilt: writes 1 and 0, the car answers 2 for off");
        check(cpd.codec.encode(true) == 1 && cpd.codec.encode(false) == 2 && Boolean.FALSE.equals(cpd.codec.decode(2)) && cpd.codec.decode(0) == null, "child detection: on 1, off 2");
        check(fctb.codec.encode(true) == 2 && fctb.codec.encode(false) == 1 && Boolean.TRUE.equals(fctb.codec.decode(2)) && fctb.codec.decode(3) == null && fctb.gates.size() == 1, "front cross-traffic braking: on 2, off 1, 3 not allowed, one fitment gate");
        EvoWire.Part dms = EvoWire.parts(Setting.ADAS_DMS).get(0), lane = EvoWire.parts(Setting.ADAS_LANE).get(0), br = EvoWire.parts(Setting.BRAKE_FEEL).get(0), rg = EvoWire.parts(Setting.REGEN).get(0), cr = EvoWire.parts(Setting.CREEP).get(0);
        check(dms.codec.encode(true) == 1 && dms.codec.encode(false) == 3 && Boolean.TRUE.equals(dms.codec.decode(0)) && Boolean.TRUE.equals(dms.codec.decode(1)) && Boolean.FALSE.equals(dms.codec.decode(3)), "driver monitoring: on 1, off 3, reads 0 or 1 as on");
        check(lane.codec.encode("off") == 0 && lane.codec.encode("alert") == 1 && lane.codec.encode("assist") == 2 && "assist".equals(lane.codec.decode(2)) && lane.codec.decode(3) == null && java.util.Arrays.asList(Setting.ADAS_LANE.field("mode").choices).containsAll(java.util.Arrays.asList("off", "alert", "assist")), "lane: off 0, warning 1, assist 2");
        check(br.codec.encode("comfort") == 2 && br.codec.encode("sport") == 0 && "comfort".equals(br.codec.decode(2)) && "sport".equals(br.codec.decode(0)), "brake feel: comfort 2, sport 0");
        check(rg.codec.encode("standard") == 2 && rg.codec.encode("high") == 3 && "high".equals(rg.codec.decode(3)) && rg.codec.decode(4) == null && rg.codec.decode(1) == null, "regen: standard 2, larger 3, super larger (4) not mapped");
        check(cr.codec.encode(true) == 1 && cr.codec.encode(false) == 2 && Boolean.TRUE.equals(cr.codec.decode(2)) && Boolean.FALSE.equals(cr.codec.decode(0)) && cr.gates.size() == 2, "creep: written 1 / 2, read on for 1 to 3, two fitment gates");
        // a field is named for what the Evo's call does, and every such name is in English
        check("lockWhileDriving".equals(EvoWire.word(Setting.LOCK_BEHAVIOUR, "autoLock")) && "closeWindows".equals(EvoWire.word(Setting.LOCK_BEHAVIOUR, "closeWindows"))
                && "autoLock".equals(EvoWire.word(null, "autoLock")), "auto lock goes by lockWhileDriving on the Evo; other fields keep their own name");
        boolean worded = true;
        for (Setting s : EvoWire.settings()) for (EvoWire.Part p : EvoWire.parts(s)) if (p.word != null) worded &= !Lang.t("field." + p.word).startsWith("field.");
        check(worded, "English has every name an Evo part gives its field");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
