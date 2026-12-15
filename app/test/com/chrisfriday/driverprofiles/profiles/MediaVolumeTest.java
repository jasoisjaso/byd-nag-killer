package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/** Mac-side tests for the shared media volume and Unsupported capabilities, with a fake music stream. Run by test/run.sh. */
public class MediaVolumeTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final class Stream implements MediaVolume.Volume {
        int max, step; boolean denied;
        Stream(int max, int step) { this.max = max; this.step = step; }
        public int max() { return max; }
        public int current() { return step; }
        public void set(int s) { if (denied) throw new SecurityException("no"); step = s; }
    }

    static Map<String, Object> level(int v) { Map<String, Object> m = new LinkedHashMap<>(); m.put("level", v); return m; }

    public static void main(String[] args) throws Exception {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();

        Stream s = new Stream(15, 0);
        MediaVolume v = new MediaVolume(s);
        check(v.setting() == Setting.MEDIA_VOLUME && v.isSupported(), "a stream with steps is supported");
        v.write(level(100));
        check(s.step == 15, "100 percent is the top step");
        check(((Number) v.read().get("level")).intValue() == 100, "reads back as 100 percent");
        v.write(level(50));
        check(Math.abs(((Number) v.read().get("level")).intValue() - 50) <= Setting.VOLUME_TOLERANCE, "50 percent reads back within the tolerance");
        v.write(level(0));
        check(s.step == 0, "0 percent is silent");
        int before = s.step;
        v.write(new LinkedHashMap<String, Object>());
        check(s.step == before, "a value with no level changes nothing");

        Stream none = new Stream(0, 0);
        MediaVolume nv = new MediaVolume(none);
        check(!nv.isSupported(), "no steps: not supported");
        boolean r = false, w = false;
        try { nv.read(); } catch (CarBackend.CarException e) { r = e.getMessage().contains("read"); }
        try { nv.write(level(10)); } catch (CarBackend.CarException e) { w = e.getMessage().contains("changed"); }
        check(r && w, "no steps: read and write say so");

        Stream denied = new Stream(15, 3);
        denied.denied = true;
        boolean d = false;
        try { new MediaVolume(denied).write(level(40)); } catch (CarBackend.CarException e) { d = e.getMessage().contains("allowed"); }
        check(d && denied.step == 3, "not allowed to change it: says so and nothing changed");

        Unsupported u = new Unsupported(Setting.SUNSHADE);
        boolean ur = false, uw = false;
        try { u.read(); } catch (CarBackend.CarException e) { ur = e.getMessage().contains("isn't supported"); }
        try { u.write(level(1)); } catch (CarBackend.CarException e) { uw = e.getMessage().contains("isn't supported"); }
        check(!u.isSupported() && u.setting() == Setting.SUNSHADE && ur && uw, "Unsupported: hidden, and read and write both say so");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
