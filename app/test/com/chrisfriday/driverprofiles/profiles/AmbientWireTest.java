package com.chrisfriday.driverprofiles.profiles;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ambient lighting wire rules: reads, fitment and the write plan, over a recording fake of the car. Run from app/ by test/run.sh. */
public class AmbientWireTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** A car that answers by "svc.getter(args)"; anything else gives no answer. */
    static final class Car implements Gates.Reader {
        final Map<String, Integer> a = new HashMap<>();
        Car put(String key, int v) { a.put(key, v); return this; }
        @Override public int read(String svc, String getter, int... args) {
            StringBuilder k = new StringBuilder(svc + "." + getter);
            if (args.length > 0) { k.append('('); for (int i = 0; i < args.length; i++) k.append(i > 0 ? "," : "").append(args[i]); k.append(')'); }
            Integer v = a.get(k.toString());
            return v == null ? Gates.NO_ANSWER : v;
        }
    }

    static Car full() {
        return new Car().put("setting.getAmbientLightColorSupport", 6).put("setting.getAmbientLightSupport", 2).put("setting.getAmbientAreaSupport", 2)
                .put("body.getAmbientColorsSupport", 1).put("setting.getAmbientMusicModeState(1)", 1)
                .put("setting.getIALArea", 3).put("setting.getIALBrightnessFront", 4).put("setting.getIALBrightnessBack", 1)
                .put("setting.getIALColorFront", 12).put("setting.getIALColor(2)", 40)
                .put("body.getAmbientMulticolorState(0)", 1).put("body.getAmbientMulticolorMode(0)", 2).put("body.getAmbientMusicMode(1)", 3);
    }

    static String plan(List<WireCall> l) {
        StringBuilder b = new StringBuilder();
        for (WireCall c : l) b.append(b.length() > 0 ? " " : "").append(c);
        return b.toString();
    }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    public static void main(String[] args) throws Exception {
        AmbientPalette.Fit f = AmbientWire.fit(full());
        check(f != null && f.tier == 6 && f.brightness && f.areas && f.dynamic && f.rhythm, "fit: every gate passing gives the full fitment");
        Car bare = new Car().put("setting.getAmbientLightColorSupport", 3).put("setting.getAmbientLightSupport", 1).put("setting.getAmbientAreaSupport", 1)
                .put("body.getAmbientColorsSupport", 0).put("setting.getAmbientMusicModeState(1)", 0);
        AmbientPalette.Fit g = AmbientWire.fit(bare);
        check(g != null && g.tier == 3 && !g.brightness && !g.areas && !g.dynamic && !g.rhythm, "fit: brightness only when exactly 2, area from 2, the rest by their own gates");
        check(AmbientWire.fit(new Car()) == null, "fit: no answer to the colour tier means no fit");

        AmbientWire w = new AmbientWire();
        Map<String, Object> m = w.read(f, full());
        check(!m.containsKey("on") && "whole".equals(m.get("area")) && m.get("colour").equals(12) && m.get("brightness").equals(3), "read: whole car uses the Front getters, raw 4 is step 3");
        check(Boolean.TRUE.equals(m.get("dynamicMulticolour")) && Boolean.TRUE.equals(m.get("rhythm")), "read: Dynamic Colors and Rhythm switches read 1 as on");
        check(m.get("dynamicStyle").equals(Setting.AMBIENT.field("dynamicStyle").choices[1]) && m.get("rhythmStyle").equals(Setting.AMBIENT.field("rhythmStyle").choices[2]), "read: styles are 1-based indexes into the choices");

        Car rear = full().put("setting.getIALArea", 2).put("setting.getIALBrightnessBack", 6);
        Map<String, Object> r = w.read(f, rear);
        check("rear".equals(r.get("area")) && r.get("colour").equals(40) && r.get("brightness").equals(5), "read: rear uses getIALColor(2) and the Back brightness");
        check("front".equals(w.read(f, full().put("setting.getIALArea", 1)).get("area")), "read: area 1 is front");

        Car dark = full().put("setting.getIALBrightnessFront", 1);
        check(w.read(f, dark).get("brightness").equals(0), "read: raw 1 is brightness 0 (dark)");

        try { w.read(f, new Car().put("setting.getIALArea", 3)); check(false, "read: a missing brightness answer throws"); }
        catch (AmbientWire.NoAnswer e) { check(e.what.equals("the brightness"), "read: a missing brightness answer says so"); }
        try { w.read(f, full().put("setting.getIALArea", Gates.NO_ANSWER)); check(false, "read: a missing area throws"); }
        catch (AmbientWire.NoAnswer e) { check(e.what.equals("the lit area"), "read: a missing area answer says so"); }

        AmbientWire p = new AmbientWire();
        Map<String, Object> now = map("area", "whole", "colour", 12, "brightness", 3);
        check(plan(p.plan(f, now, map())).equals("setting.setIALArea(3, 0) setting.setIALColor(3, 12, 0) setting.setIALBrightness(3, 4, 0) setting.setIALInfo(3, 12, 4, 0)"),
                "plan: an empty profile value repeats the car's own state, whole car, with setIALInfo");
        check(plan(p.plan(f, now, map("area", "rear", "colour", 999, "brightness", 9))).equals(
                "setting.setIALArea(2, 0) setting.setIALColor(2, 127, 0) setting.setIALBrightness(2, 6, 0)"),
                "plan: rear, colour clamped to the palette, step clamped to 5 (raw 6), no setIALInfo");
        check(plan(p.plan(f, now, map("brightness", 0))).contains("setIALBrightness(3, 1, 0)"), "plan: brightness 0 is raw 1");
        check(plan(p.plan(f, now, map("area", "front", "colour", 0, "brightness", -4))).equals("setting.setIALArea(1, 0) setting.setIALColor(1, 1, 0) setting.setIALBrightness(1, 1, 0)"),
                "plan: front, colour clamped up to 1, step clamped down to 0 (raw 1)");
        check(plan(p.plan(f, now, map("area", "sideways"))).startsWith("setting.setIALArea(3, 0)"), "plan: an unknown area name is the whole car");
        List<WireCall> styled = p.plan(f, now, map("dynamicStyle", Setting.AMBIENT.field("dynamicStyle").choices[2], "dynamicMulticolour", false, "rhythmStyle", Setting.AMBIENT.field("rhythmStyle").choices[1], "rhythm", true));
        String s = plan(styled);
        check(s.endsWith("body.setAmbientMulticolorMode(0, 3) body.setAmbientMulticolorState(0, 2) body.setAmbientMusicMode(0, 2) setting.setAmbientMusicModeState(0, 1)"),
                "plan: Dynamic Colors then Rhythm, style before on/off, off is 2");
        check(plan(p.plan(g, now, map("dynamicStyle", "x", "rhythm", true, "area", "rear"))).equals("setting.setIALColor(3, 7, 0) setting.setIALInfo(3, 7, 2, 0)"),
                "plan: a 7-colour car without area, brightness, Dynamic or Rhythm gets none of their calls, the colour clamps to 7 and setIALInfo carries raw 2");
        boolean named = true;
        for (WireCall c : styled) named &= c.label.equals(c.name);
        check(named, "plan: every call's label is its method name (the error message)");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
