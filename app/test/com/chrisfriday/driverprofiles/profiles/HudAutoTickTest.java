package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;

/** Mac-side tests for HudAutoTick: when it runs, what it writes, what it does after a failed write or a hand on the control. Run by test/run.sh. */
public class HudAutoTickTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** A car with a HUD the test can look at and a light the test can change. */
    static final class Car implements HudAutoTick.Port {
        boolean enabled = true, carOn = true, failWrites;
        int min = 2, max = 10, gen = 0, sensor = 0;
        long wall = 1_798_000_000_000L, up = 0;   // 2026-12-22, about 04:26 UTC
        double[] place = {-33.87, 151.21};
        Integer hud = 6;
        final List<Integer> writes = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        @Override public boolean enabled() { return enabled; }
        @Override public int minimum() { return min; }
        @Override public int maximum() { return max; }
        @Override public int generation() { return gen; }
        @Override public boolean carOn() { return carOn; }
        @Override public long wallMs() { return wall; }
        @Override public long uptimeMs() { return up; }
        @Override public double[] place() { return place; }
        @Override public int sensorLevel() { return sensor; }
        @Override public Integer hudLevel() { return hud; }
        @Override public void writeLevel(int level) throws CarBackend.CarException {
            if (failWrites) throw new CarBackend.CarException("the car refused");
            writes.add(level);
            hud = level;
        }
        @Override public void log(String line) { log.add(line); }
        void advance(long ms) { up += ms; wall += ms; }
    }

    public static void main(String[] args) {
        // off, or the car off: nothing happens
        Car off = new Car(); off.enabled = false;
        HudAutoTick t0 = new HudAutoTick(off);
        t0.tick();
        check(off.writes.isEmpty() && t0.current() == null, "off: Auto switched off writes nothing and holds no state");
        Car asleep = new Car(); asleep.carOn = false;
        HudAutoTick t1 = new HudAutoTick(asleep);
        t1.tick();
        check(asleep.writes.isEmpty() && t1.current() == null, "car off: nothing is written while the car is off");

        // a drive in daylight: the HUD goes to Maximum, and stays there
        Car day = new Car();                                  // Sydney, about 15:26 local on 22 December: high sun
        HudAutoTick t2 = new HudAutoTick(day);
        t2.tick();
        check(day.writes.size() == 1 && day.writes.get(0) == 6, "start: the first look keeps the car's own level (6), inside Minimum..Maximum");
        for (int i = 0; i < 200; i++) { day.advance(5_000); t2.tick(); }
        check(day.hud == 10, "day: the HUD climbs to Maximum (" + day.hud + ")");
        int before = day.writes.size();
        for (int i = 0; i < 100; i++) { day.advance(5_000); t2.tick(); }
        check(day.writes.size() == before, "day: and nothing more is written while the light does not change");

        // a tunnel at noon: the sensor says dark
        day.sensor = 1;
        for (int i = 0; i < 200; i++) { day.advance(5_000); t2.tick(); }
        check(day.hud == 2, "tunnel: a dark sensor in daylight takes the HUD to Minimum (" + day.hud + ")");
        day.sensor = 5;
        for (int i = 0; i < 200; i++) { day.advance(5_000); t2.tick(); }
        check(day.hud == 10, "and out again: back to Maximum (" + day.hud + ")");

        // the driver's hand
        day.hud = 4;                                          // the driver turns it down on the car's own screen
        day.advance(10_000); t2.tick();
        check(t2.current().paused(), "hand: a level the app did not write stops Auto for the drive");
        int w = day.writes.size();
        for (int i = 0; i < 50; i++) { day.advance(5_000); t2.tick(); }
        check(day.writes.size() == w && day.hud == 4, "hand: and it leaves the HUD where the driver put it");
        day.carOn = false; day.advance(5_000); t2.tick();
        day.carOn = true; day.advance(5_000); t2.tick();
        check(!t2.current().paused(), "hand: the next drive starts afresh");

        // profile load: writing the setting starts afresh even in the same drive
        Car load = new Car();
        HudAutoTick t3 = new HudAutoTick(load);
        t3.tick();
        load.hud = 3; load.advance(10_000); t3.tick();
        check(t3.current().paused(), "load: set up a paused drive");
        load.gen++; load.advance(5_000); t3.tick();
        check(!t3.current().paused(), "load: writing the setting again (a profile loaded) starts afresh");
        load.min = 4; load.max = 7; load.advance(5_000); t3.tick();
        check(t3.current().min() == 4 && t3.current().max() == 7, "limits: a new Minimum and Maximum are taken up at once");

        // a write the car refuses is tried again, and is not mistaken for the driver
        Car bad = new Car(); bad.hud = null; bad.failWrites = true;
        HudAutoTick t4 = new HudAutoTick(bad);
        t4.tick(); bad.advance(5_000); t4.tick();
        check(bad.writes.isEmpty() && !t4.current().paused(), "refused: a failed write is not taken for a hand on the control");
        check(bad.log.toString().contains("the car refused"), "refused: and it is logged");
        bad.failWrites = false; bad.advance(5_000); t4.tick();
        check(bad.writes.size() == 1, "refused: it writes once the car accepts again");

        // the car's read-back lags a write: just after our write it still shows the old level, and that is not the driver's hand
        Car lag = new Car(); lag.hud = 6; lag.sensor = 5;
        HudAutoTick t5 = new HudAutoTick(lag);
        t5.tick();                                           // first look: writes 6 (the car's own level)
        int step = -1;
        for (int i = 0; i < 400 && step < 0; i++) {          // run until the next write, which is the one that moves the HUD
            lag.advance(5_000);
            int n = lag.writes.size();
            t5.tick();
            if (lag.writes.size() > n) step = lag.writes.get(lag.writes.size() - 1);
        }
        check(step > 0, "lag: the HUD is moved by a write");
        int old = step - 1;
        lag.hud = old;                                       // the car still shows the previous level
        lag.advance(1_000); t5.tick();
        check(!t5.current().paused(), "lag: a read-back that still shows the old level just after our write is not a hand on the control");
        lag.hud = step;                                      // and a moment later it has caught up
        lag.advance(5_000); t5.tick();
        check(!t5.current().paused(), "lag: and once it catches up there is still no hand on the control");
        lag.hud = old; lag.advance(10_000); t5.tick();       // a stale level well after the settle time is a hand
        check(t5.current().paused(), "lag: but a level that differs once the settle time has passed is the driver");

        // the changes prompt leaves the HUD's brightness to Auto (the app itself moves it through the drive)
        java.util.Map<String, Object> hudSaved = new java.util.LinkedHashMap<>();
        hudSaved.put("on", true); hudSaved.put("brightness", 6); hudSaved.put("height", 11); hudSaved.put("autoBrightness", false);
        Profile p = new Profile(); p.id = "x"; p.name = "X";
        Profile.Entry he = p.entry(Setting.HUD.key); he.ticked = true; he.config = hudSaved;
        java.util.Map<String, Object> hudNow = new java.util.LinkedHashMap<>(hudSaved); hudNow.put("brightness", 9);
        CarState parked = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        java.util.Map<Setting, java.util.Map<String, Object>> readings = new java.util.EnumMap<>(Setting.class);
        readings.put(Setting.HUD, hudNow);
        check(new ChangeDetector().check(p, parked, false, readings) != null, "changes: with Automatic brightness off, a different HUD brightness is offered as a change");
        he.config.put("autoBrightness", true); hudNow.put("autoBrightness", true);   // the app's own choice reads back as it was written
        check(new ChangeDetector().check(p, parked, false, readings) == null, "changes: with it on, the HUD brightness Auto set is not offered as the driver's change");
        hudNow.put("height", 15);
        ChangeDetector cd = new ChangeDetector();
        ChangeDetector.Prompt pr = cd.check(p, parked, false, readings);
        check(pr != null && !pr.changes.get(0).current.containsKey("brightness") && pr.changes.get(0).current.get("height").equals(15), "changes: a real change to the HUD's height is still offered, without the brightness");
        java.util.Set<Setting> chosen = java.util.EnumSet.of(Setting.HUD);
        Profile stored = null;
        try {
            ProfileStore st = new ProfileStore(java.nio.file.Files.createTempDirectory("hudauto").toFile());
            st.save(p);
            cd.accept(p, pr, chosen, st);
            stored = st.get(p.id);
        } catch (java.io.IOException e) { throw new RuntimeException(e); }
        check(Integer.valueOf(6).equals(stored.settings.get(Setting.HUD.key).config.get("brightness")) && Integer.valueOf(15).equals(stored.settings.get(Setting.HUD.key).config.get("height")), "changes: saving the height keeps the profile's own HUD brightness");

        // limits are put in order and kept in range
        java.util.Map<String, Object> c = HudAutoBrightness.config(true, 9, 3);
        check(c.get("autoMinimum").equals(3) && c.get("autoMaximum").equals(9) && c.get("autoBrightness").equals(true), "config: Minimum above Maximum is put in order");
        check(HudAutoBrightness.config(false, 0, 99).get("autoMaximum").equals(11) && HudAutoBrightness.config(false, 0, 99).get("autoMinimum").equals(1), "config: clamped to the car's levels 1 to 11");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
