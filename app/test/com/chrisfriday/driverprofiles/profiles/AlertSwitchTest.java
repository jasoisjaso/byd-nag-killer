package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Mac-side tests for AlertSwitch: a scripted car (AlertTickTest.ScriptedCar), an in-memory Remembered mode store, and
 * the three calls the module has: kill, killAndRemember, restore. They pin what ProfileService.snapshot/restore did
 * before the rules moved here. Run by test/run.sh.
 */
public class AlertSwitchTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** The Remembered mode store in memory; the keys are what the app already keeps on installed cars. */
    static final class MemoryStore implements AlertSwitch.Memory {
        final Map<String, Object> m = new HashMap<>();
        public int getInt(String key, int def) { return m.containsKey(key) ? (Integer) m.get(key) : def; }
        public boolean getBoolean(String key, boolean def) { return m.containsKey(key) ? (Boolean) m.get(key) : def; }
        public void putInt(String key, int v) { m.put(key, v); }
        public void putBoolean(String key, boolean v) { m.put(key, v); }
    }

    static final class Rig {
        final AlertTickTest.ScriptedCar car = new AlertTickTest.ScriptedCar();
        final AlertState state = new AlertState();
        final MemoryStore memory = new MemoryStore();
        final List<String> log = new ArrayList<>();
        final AlertSwitch sw = new AlertSwitch(car, state, memory, log::add);
        /** The service reads the car into the state before it kills; so does the test. */
        void read() { car.read(state.readings); }
        /** Writes since the last call, then forget them. */
        List<String> writes() { List<String> w = new ArrayList<>(car.writes); car.writes.clear(); return w; }
    }

    static List<String> l(String... s) { return Arrays.asList(s); }

    public static void main(String[] args) {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();

        // lane assist: the mode the car was in is the mode "back on" writes (read 1 Warning, 2 Prevent, 3 Both)
        int[][] laneCases = {{1, 2}, {2, 5}, {3, 4}};
        for (int[] c : laneCases) {
            Rig r = new Rig();
            r.car.lane = c[0];
            r.read();
            check(r.sw.killAndRemember(Setting.ADAS_LANE) && r.writes().equals(l("LANE=" + AlertWire.LANE_OFF)), "lane " + c[0] + ": switched off with the Off write");
            r.sw.restore(Setting.ADAS_LANE);
            check(r.writes().equals(l("LANE=" + c[1])), "lane " + c[0] + ": restore writes " + c[1]);
        }

        // lane assist: nothing remembered, restore writes Both (4)
        Rig a = new Rig();
        check(a.sw.restore(Setting.ADAS_LANE) && a.writes().equals(l("LANE=4")), "lane: no Remembered mode, restore writes Both");

        // lane assist: a kill when it is already off does not overwrite the Remembered mode with Off
        Rig b = new Rig();
        b.car.lane = 2;
        b.read();
        b.sw.killAndRemember(Setting.ADAS_LANE);
        b.writes();
        b.car.lane = 0;
        b.read();
        check(!b.sw.killAndRemember(Setting.ADAS_LANE) && b.writes().isEmpty(), "lane: already off, nothing is sent");
        b.sw.restore(Setting.ADAS_LANE);
        check(b.writes().equals(l("LANE=5")), "lane: Prevent is still remembered after a second kill saw it off");

        // lane assist: a kill before it was read remembers nothing and sends nothing
        Rig u = new Rig();
        u.car.lane = Alerts.Readings.NONE;
        u.read();
        check(!u.sw.killAndRemember(Setting.ADAS_LANE) && u.writes().isEmpty() && u.memory.m.isEmpty(), "lane: not read yet, nothing sent, nothing remembered");

        // speed-limit chime: the prompt tone alone, the warning is a Setting of its own
        Rig c1 = new Rig();
        c1.car.tone = 0; c1.car.slw2d5 = 1;   // tone on (read 0), warning on
        c1.read();
        check(c1.sw.killAndRemember(Setting.ADAS_CHIME) && c1.writes().equals(l("TONE=" + AlertWire.OFF)), "chime: only the tone is switched off");
        c1.sw.restore(Setting.ADAS_CHIME);
        check(c1.writes().equals(l("TONE=" + AlertWire.ON)), "chime: restore puts the tone on and leaves the warning");

        // child detection: Standard (1) and Delay (3) are both on; the restore uses the one it had
        Rig d1 = new Rig();
        d1.car.cpd = Alerts.CPD_DELAY;
        d1.read();
        check(d1.sw.killAndRemember(Setting.ADAS_CPD) && d1.writes().equals(l("CPD=" + Alerts.CPD_OFF)), "child detection: switched off");
        d1.sw.restore(Setting.ADAS_CPD);
        check(d1.writes().equals(l("CPD=" + Alerts.CPD_DELAY)), "child detection: Delay restored as Delay");
        Rig d2 = new Rig();
        d2.car.cpd = Alerts.CPD_ON;
        d2.read();
        d2.sw.killAndRemember(Setting.ADAS_CPD);
        d2.writes();
        d2.sw.restore(Setting.ADAS_CPD);
        check(d2.writes().equals(l("CPD=" + Alerts.CPD_ON)), "child detection: Standard restored as Standard");
        Rig d3 = new Rig();
        check(d3.sw.restore(Setting.ADAS_CPD) && d3.writes().equals(l("CPD=" + Alerts.CPD_ON)), "child detection: no Remembered mode, restore writes Standard");

        // the plain on/off Alerts need no Remembered mode
        Rig p = new Rig();
        p.sw.restore(Setting.ADAS_FCTB);
        p.sw.restore(Setting.ADAS_ELKA);
        p.sw.restore(Setting.ADAS_AEB);
        check(p.writes().equals(l("FCTB=" + AlertWire.ON, "ELKA=" + AlertWire.ON, "AEB=" + AlertWire.ON)), "cross traffic brake, lane keeping, emergency braking: restore writes On");

        // Known gap, kept: a kill at Drive start remembers nothing, so restore uses the defaults
        Rig g = new Rig();
        g.car.lane = 2;
        g.car.cpd = Alerts.CPD_DELAY;
        g.read();
        check(g.sw.kill(Setting.ADAS_LANE) && g.sw.kill(Setting.ADAS_CPD), "Drive start kill: sent");
        check(g.memory.m.isEmpty(), "Drive start kill: nothing remembered");
        g.writes();
        g.sw.restore(Setting.ADAS_LANE);
        g.sw.restore(Setting.ADAS_CPD);
        check(g.writes().equals(l("LANE=4", "CPD=" + Alerts.CPD_ON)), "Drive start kill: restore falls back to Both and Standard, not the mode the car had (needs a car check before it changes)");

        // the car is not connected: nothing is sent, and the caller is told
        Rig n = new Rig();
        n.car.ready = false;
        n.car.lane = 3;
        n.read();
        check(!n.sw.killAndRemember(Setting.ADAS_LANE) && !n.sw.restore(Setting.ADAS_AEB) && n.writes().isEmpty(), "car not ready: nothing sent, false returned");

        // driver monitoring has its own service: restore sends it only when that service is ready
        Rig m = new Rig();
        check(m.sw.restore(Setting.ADAS_DMS) && m.writes().equals(l("dms=1")), "driver monitoring: restore writes On when ready");
        m.car.dmsReady = false;
        check(!m.sw.restore(Setting.ADAS_DMS) && m.writes().isEmpty(), "driver monitoring: not ready, nothing sent, false returned so the caller can wait");
        m.car.dmsReady = true;
        check(!m.sw.kill(Setting.ADAS_DMS) && m.writes().isEmpty(), "driver monitoring: kill here sends nothing (its own path)");

        // the keys the app already keeps on installed cars must not change
        Rig k = new Rig();
        k.car.lane = 2; k.car.cpd = Alerts.CPD_DELAY; k.car.tone = 0; k.car.slw2d5 = 1;
        k.read();
        k.sw.killAndRemember(Setting.ADAS_LANE);
        k.sw.killAndRemember(Setting.ADAS_CPD);
        check(new TreeSet<>(k.memory.m.keySet()).equals(new TreeSet<>(l("snap_lane", "snap_cpd"))), "Remembered mode keys: snap_lane, snap_cpd");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
