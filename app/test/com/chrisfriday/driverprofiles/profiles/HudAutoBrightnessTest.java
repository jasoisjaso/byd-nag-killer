package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Mac-side tests for HudAutoBrightness: the read merge, the write split, the fields offered and the restart. Run by test/run.sh. */
public class HudAutoBrightnessTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** The car's own HUD: a map it keeps, and the parts it has (null = all). */
    static final class CarHud implements CarBackend.Capability {
        final Map<String, Object> state = new LinkedHashMap<>();
        final Map<String, Object> lastWrite = new LinkedHashMap<>();
        int writes;
        Set<String> parts;
        @Override public Setting setting() { return Setting.HUD; }
        @Override public boolean isSupported() { return true; }
        @Override public Map<String, Object> read() { return new LinkedHashMap<>(state); }
        @Override public void write(Map<String, Object> v) { writes++; lastWrite.clear(); lastWrite.putAll(v); state.putAll(v); }
        @Override public void addListener(CarBackend.SettingListener l) { }
        @Override public void removeListener(CarBackend.SettingListener l) { }
        @Override public Set<String> fields() { return parts; }
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    public static void main(String[] a) throws Exception {
        CarHud car = new CarHud();
        car.state.put("on", true); car.state.put("brightness", 6);
        AppSettings app = new AppSettings(new MapSettingsStore());
        HudAutoBrightness h = new HudAutoBrightness(car, app);

        Map<String, Object> r = h.read();
        check(r.get("brightness").equals(6) && r.get("autoBrightness").equals(false) && r.get("autoMinimum").equals(3) && r.get("autoMaximum").equals(9), "read: the car's reading plus the app's choice, at its defaults");

        h.write(m("brightness", 8, "autoBrightness", true, "autoMinimum", 2, "autoMaximum", 10));
        check(car.writes == 1 && car.lastWrite.equals(m("brightness", 8)), "write: only the car's fields reach the car");
        check(app.hudAuto() && app.hudAutoMinimum() == 2 && app.hudAutoMaximum() == 10 && app.hudAutoGeneration() == 1, "write: the three go to the app's settings and a fresh run starts (the generation changes)");
        check(h.read().get("autoBrightness").equals(true) && h.read().get("autoMinimum").equals(2), "read: the stored choice reads back");

        h.write(m("autoMinimum", 5));
        check(car.writes == 1, "write: a value of only the three never calls the car");
        check(app.hudAuto() && app.hudAutoMinimum() == 5 && app.hudAutoMaximum() == 10, "write: a field left out keeps what was stored");

        h.write(m("autoMinimum", 9, "autoMaximum", 3));
        check(app.hudAutoMinimum() == 3 && app.hudAutoMaximum() == 9, "write: Minimum above Maximum is put in order");
        h.write(m("autoMinimum", 0, "autoMaximum", 99));
        check(app.hudAutoMinimum() == 1 && app.hudAutoMaximum() == 11, "write: clamped to the car's levels 1 to 11");

        int before = app.hudAutoGeneration();
        h.write(m("height", 12));
        check(car.writes == 2 && car.lastWrite.equals(m("height", 12)) && app.hudAutoGeneration() == before, "write: a value without the three leaves the app's settings and the run alone");

        check(h.fields() == null, "fields: all parts stay all parts");
        car.parts = new LinkedHashSet<>(Arrays.asList("on", "brightness"));
        check(h.fields().containsAll(Arrays.asList("on", "brightness", "autoBrightness", "autoMinimum", "autoMaximum")), "fields: offered where the HUD's own Brightness is");
        car.parts = new LinkedHashSet<>(Arrays.asList("on", "height"));
        check(h.fields().equals(car.parts), "fields: not offered on a car without HUD Brightness");
        check(!h.read().containsKey("autoBrightness"), "read: nothing added on a car without HUD Brightness");
        int w = car.writes, rs = app.hudAutoGeneration();
        h.write(m("autoBrightness", true));
        check(car.writes == w && app.hudAutoGeneration() == rs, "write: on a car without HUD Brightness the three are dropped, nothing runs");

        Profile.Entry e = new Profile.Entry();
        check(!HudAutoBrightness.on(e) && !HudAutoBrightness.on(null), "on: off until the entry says so");
        e.config.put("autoBrightness", true);
        check(HudAutoBrightness.on(e), "on: true when the entry has it");
        check(HudAutoBrightness.isLimit("autoMinimum") && HudAutoBrightness.isLimit("autoMaximum") && !HudAutoBrightness.isLimit("autoBrightness") && !HudAutoBrightness.isLimit("brightness"), "isLimit: Minimum and Maximum only");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
