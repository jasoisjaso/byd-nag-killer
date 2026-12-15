package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ambient lighting on the car's wire (spec 9.9): what the car's answers mean as a Setting value, and which calls a Setting value turns into.
 * No Android and no car in it: the answers come in through a {@link Gates.Reader} and the calls go out as a list of {@link WireCall}, so the Mac
 * tests run the whole rule. The backend asks the car, runs the list and turns "no answer" into its own error.
 */
final class AmbientWire {
    /** The car answered nothing to a call a read needs; {@code what} is for the message ("the lit area"). */
    static final class NoAnswer extends Exception {
        final String what;
        NoAnswer(String what) { super(what); this.what = what; }
    }

    /** The fitment gates the Ambient rules ask; profiles/Gates derives what a vehicle file must list from these, so the two cannot drift apart. */
    private static final String TIER = "setting:getAmbientLightColorSupport", BRIGHTNESS = "setting:getAmbientLightSupport", AREA = "setting:getAmbientAreaSupport",
            DYNAMIC = "body:getAmbientColorsSupport", RHYTHM = "setting:getAmbientMusicModeState(1)";
    static List<String> gates() { return java.util.Arrays.asList(TIER, BRIGHTNESS, AREA, DYNAMIC, RHYTHM); }

    /** Every value {@link #read} may ask (which of them it asks depends on the fit and the lit area), for the Car report. */
    static List<CarReads.Read> valueReads() {
        return java.util.Arrays.asList(value("setting", "getIALArea"), value("setting", "getIALBrightnessFront"), value("setting", "getIALBrightnessBack"),
                value("setting", "getIALColorFront"), value("setting", "getIALColor", 2), value("body", "getAmbientMulticolorState", 0),
                value("body", "getAmbientMulticolorMode", 0), CarReads.Read.of(RHYTHM), value("body", "getAmbientMusicMode", 1));
    }

    private static CarReads.Read value(String svc, String getter, int... args) { return CarReads.Read.value(svc, getter, args); }

    private static final String[] AREAS = {"whole", "front", "rear"};
    private static final int[] AREA_RAW = {3, 1, 2};

    /** What this car has, from its fitment gates as My Car reads them; null when the car does not answer the colour tier at all. */
    static AmbientPalette.Fit fit(Gates.Reader r) {
        int tier = Gates.read(TIER, r);
        if (tier == Gates.NO_ANSWER) return null;
        return new AmbientPalette.Fit(tier, Gates.ok(BRIGHTNESS, r), Gates.ok(AREA, r), Gates.ok(DYNAMIC, r), Gates.ok(RHYTHM, r));
    }

    private static int need(int v, String what) throws NoAnswer {
        if (v == Gates.NO_ANSWER) throw new NoAnswer(what);
        return v;
    }

    /** The Setting value as the car has it now. */
    Map<String, Object> read(AmbientPalette.Fit f, Gates.Reader r) throws NoAnswer {
        Map<String, Object> m = new LinkedHashMap<>();
        int area = f.areas ? need(r.read("setting", "getIALArea"), "the lit area") : 3;
        boolean rear = area == 2;
        int raw = f.brightness ? need(rear ? r.read("setting", "getIALBrightnessBack") : r.read("setting", "getIALBrightnessFront"), "the brightness") : 2;
        m.put("area", area == 1 ? "front" : rear ? "rear" : "whole");
        m.put("colour", need(rear ? r.read("setting", "getIALColor", 2) : r.read("setting", "getIALColorFront"), "the colour"));
        m.put("brightness", f.brightness ? Math.max(0, Math.min(5, raw - 1)) : (Integer) Setting.AMBIENT.field("brightness").def);
        String[] dyn = Setting.AMBIENT.field("dynamicStyle").choices, rh = Setting.AMBIENT.field("rhythmStyle").choices;
        m.put("dynamicMulticolour", f.dynamic && r.read("body", "getAmbientMulticolorState", 0) == 1);
        m.put("dynamicStyle", style(dyn, f.dynamic ? r.read("body", "getAmbientMulticolorMode", 0) : 1));
        m.put("rhythm", f.rhythm && r.read("setting", "getAmbientMusicModeState", 1) == 1);
        m.put("rhythmStyle", style(rh, f.rhythm ? r.read("body", "getAmbientMusicMode", 1) : 1));
        return m;
    }

    /** The calls that make the car show {@code v}, in BYD's order; {@code now} (from {@link #read}) fills in what {@code v} leaves out. */
    List<WireCall> plan(AmbientPalette.Fit f, Map<String, Object> now, Map<String, Object> v) {
        List<WireCall> out = new ArrayList<>();
        int area = 3;
        Object want = v.containsKey("area") ? v.get("area") : now.get("area");
        if (f.areas) {
            for (int i = 0; i < AREAS.length; i++) if (AREAS[i].equals(want)) area = AREA_RAW[i];
            out.add(call("setting", "setIALArea", area, 0));
        }
        int n = AmbientPalette.count(f.tier);
        int colour = Math.max(1, Math.min(n, num(v.containsKey("colour") ? v.get("colour") : now.get("colour"), 1)));
        int step = Math.max(0, Math.min(5, num(v.containsKey("brightness") ? v.get("brightness") : now.get("brightness"), 3)));
        int raw = step + 1;
        out.add(call("setting", "setIALColor", area, colour, 0));
        if (f.brightness) out.add(call("setting", "setIALBrightness", area, raw, 0));
        if (area == 3) out.add(call("setting", "setIALInfo", 3, colour, f.brightness ? raw : 2, 0));
        if (f.dynamic) {
            if (v.containsKey("dynamicStyle")) out.add(call("body", "setAmbientMulticolorMode", 0, styleRaw(Setting.AMBIENT.field("dynamicStyle").choices, v.get("dynamicStyle"))));
            if (v.containsKey("dynamicMulticolour")) out.add(call("body", "setAmbientMulticolorState", 0, Boolean.TRUE.equals(v.get("dynamicMulticolour")) ? 1 : 2));
        }
        if (f.rhythm) {
            if (v.containsKey("rhythmStyle")) out.add(call("body", "setAmbientMusicMode", 0, styleRaw(Setting.AMBIENT.field("rhythmStyle").choices, v.get("rhythmStyle"))));
            if (v.containsKey("rhythm")) out.add(call("setting", "setAmbientMusicModeState", 0, Boolean.TRUE.equals(v.get("rhythm")) ? 1 : 2));
        }
        return out;
    }

    private static WireCall call(String svc, String name, int... args) { return new WireCall(svc, name, name, args); }

    private static int num(Object o, int d) { return o instanceof Number ? ((Number) o).intValue() : d; }

    private static String style(String[] names, int raw) { return names[raw >= 1 && raw <= names.length ? raw - 1 : 0]; }

    private static int styleRaw(String[] names, Object v) {
        for (int i = 0; i < names.length; i++) if (names[i].equals(v)) return i + 1;
        return 1;
    }
}
