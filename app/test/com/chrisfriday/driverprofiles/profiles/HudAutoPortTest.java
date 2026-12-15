package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

public class HudAutoPortTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final class Hud implements CarBackend.Capability {
        Object brightness = 6;
        boolean fail;
        final List<Map<String, Object>> writes = new ArrayList<>();
        @Override public Setting setting() { return Setting.HUD; }
        @Override public boolean isSupported() { return true; }
        @Override public Map<String, Object> read() throws CarBackend.CarException {
            if (fail) throw new CarBackend.CarException("no answer");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("on", true);
            if (brightness != null) m.put("brightness", brightness);
            return m;
        }
        @Override public void write(Map<String, Object> v) throws CarBackend.CarException {
            if (fail) throw new CarBackend.CarException("refused");
            writes.add(new LinkedHashMap<>(v));
        }
        @Override public void addListener(CarBackend.SettingListener l) { }
        @Override public void removeListener(CarBackend.SettingListener l) { }
        @Override public Set<String> fields() { return null; }
    }

    public static void main(String[] args) throws Exception {
        AppSettings app = new AppSettings(new MapSettingsStore());
        Hud hud = new Hud();
        boolean[] on = {false};
        String[] light = {null};
        long[] up = {500};
        List<String> log = new ArrayList<>();
        HudAutoPort p = new HudAutoPort(app, () -> on[0], () -> hud, () -> light[0], () -> up[0], log::add);

        // the owner's choice, the car and the clocks pass straight through
        check(!p.enabled() && p.minimum() == 3 && p.maximum() == 9, "settings: the owner's choice and levels, at their defaults");
        app.setHudAuto(true, 2, 10);
        check(p.enabled() && p.minimum() == 2 && p.maximum() == 10, "settings: a choice written shows at once");
        int g = p.generation();
        app.setHudAuto(true, 2, 10);
        check(p.generation() == g + 1, "generation: a write of the choice is a new one");
        check(!p.carOn(), "carOn: follows the car");
        on[0] = true;
        check(p.carOn(), "carOn: now on");
        check(p.uptimeMs() == 500 && Math.abs(p.wallMs() - System.currentTimeMillis()) < 5_000, "clocks: the service's uptime, the wall clock");
        TimeZone tz = TimeZone.getDefault();
        check(java.util.Arrays.equals(p.place(), SunPosition.approximate(tz.getID(), tz.getRawOffset() / 60000)), "place: guessed from the time zone");
        p.log("hello");
        check(log.equals(java.util.Arrays.asList("hello")), "log: lines go to the log");

        // the light sensor's text
        check(p.sensorLevel() == 0, "sensor: no text is no reading (0)");
        light[0] = "3"; check(p.sensorLevel() == 3, "sensor: '3' is level 3");
        light[0] = "3.4"; check(p.sensorLevel() == 3, "sensor: '3.4' rounds to 3");
        light[0] = "3.6"; check(p.sensorLevel() == 4, "sensor: '3.6' rounds to 4");
        light[0] = "abc"; check(p.sensorLevel() == 0, "sensor: text that is not a number is 0");
        light[0] = ""; check(p.sensorLevel() == 0, "sensor: empty text is 0");

        // the HUD's level
        check(p.hudLevel() != null && p.hudLevel() == 6, "hudLevel: the number the HUD reads for brightness");
        hud.brightness = null;
        check(p.hudLevel() == null, "hudLevel: a reading with no brightness is none");
        hud.brightness = "bright";
        check(p.hudLevel() == null, "hudLevel: a brightness that is not a number is none");
        hud.brightness = 6; hud.fail = true;
        check(p.hudLevel() == null, "hudLevel: a failed read is none, not an error");

        // writing a level sends that one field
        hud.fail = false;
        p.writeLevel(8);
        check(hud.writes.size() == 1 && hud.writes.get(0).equals(java.util.Collections.singletonMap("brightness", 8)), "writeLevel: only brightness is sent: " + hud.writes);
        hud.fail = true;
        try { p.writeLevel(9); check(false, "writeLevel: a refusal throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().equals("refused"), "writeLevel: a refusal reaches the tick, which retries"); }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
