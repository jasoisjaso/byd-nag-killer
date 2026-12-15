package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Mac-side tests for AlertTick: a scripted car and a hand-stepped clock, through tick() only (plus the two calls the
 * service's button path uses). They pin the sequence the service ran before AlertTick was extracted. Run by test/run.sh.
 */
public class AlertTickTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> o = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    /** A car whose numbers the test sets; every write and connect is recorded, and a write can change what is read next. */
    static final class ScriptedCar implements AlertTick.Car {
        boolean ready = true, dmsReady = true, dmsAccepts = true;
        int power = AlertTick.POWER_ON_RAW, seatD = 0, seatP = 0;
        int lane = 0, tone = 1, slw2d5 = Alerts.Readings.NONE, slw2b4 = Alerts.Readings.NONE, cpd = Alerts.CPD_OFF, fctb = 0, elka32f = 0, elka2f0 = 0, aeb = 0;
        int connects = 0, reads = 0, carStateReads = 0, dmsConnects = 0, dmsQueries = 0;
        final List<String> writes = new ArrayList<>();
        public boolean ready() { return ready; }
        public void connect() { connects++; }
        public void read(Alerts.Readings r) {
            reads++;
            r.lane = lane; r.tone = tone; r.slw2d5 = slw2d5; r.slw2b4 = slw2b4; r.cpd = cpd; r.fctb = fctb; r.elka32f = elka32f; r.elka2f0 = elka2f0; r.aeb = aeb;
        }
        public void readCarState() { carStateReads++; }
        public int powerRaw() { return power; }
        public int seatFan(boolean driver) { return driver ? seatD : seatP; }
        public int setSeatFan(boolean driver, int level) { writes.add("seat " + (driver ? "D" : "P") + level); if (driver) seatD = level; else seatP = level; return 0; }
        public int write(AlertTick.Line line, int value) {
            writes.add(line + "=" + value);
            if (line == AlertTick.Line.LANE) lane = 0;   // the car takes the write
            return 0;
        }
        public boolean dmsReady() { return dmsReady; }
        public boolean setDms(int v) { writes.add("dms=" + v); return dmsAccepts; }
        public void connectDms() { dmsConnects++; }
        public void queryDms() { dmsQueries++; }
    }

    static final class Rig {
        final ScriptedCar car = new ScriptedCar();
        final ManualScheduler sched = new ManualScheduler(5_000);
        final DriveStart ds = new DriveStart();
        final AlertState state = new AlertState();
        final List<String> log = new ArrayList<>();
        Profile profile;
        long wall = 1_700_000_000_000L;
        final AlertSwitch sw = new AlertSwitch(car, state, new AlertSwitchTest.MemoryStore(), log::add);
        final AlertTick tick = new AlertTick(car, ds, state, sw, () -> profile, sched, log::add, () -> wall);
        Rig() { ds.onStart(sched.now()); }
        boolean logged(String s) { for (String l : log) if (l.contains(s)) return true; return false; }
    }

    static Profile profile() {
        Profile p = new Profile(); p.id = "alex"; p.name = "Alex";
        return p;
    }

    static void want(Profile p, Setting s, Map<String, Object> cfg) {
        Profile.Entry e = p.entry(s.key);
        e.ticked = true;
        e.config = cfg;
    }

    public static void main(String[] args) {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();

        // not connected: only a connect, nothing read, nothing written
        Rig a = new Rig();
        a.car.ready = false;
        a.tick.tick();
        check(a.car.connects == 1 && a.car.reads == 0 && a.car.writes.isEmpty() && a.car.carStateReads == 0, "not connected: connects and does nothing else");

        // drive start: lane assist is on, the profile wants it off: one write, one read back 1.5 s later
        Rig b = new Rig();
        b.profile = profile();
        want(b.profile, Setting.ADAS_LANE, m("mode", "off"));
        b.car.lane = 3;
        b.tick.tick();
        check(b.car.writes.equals(java.util.Arrays.asList("LANE=" + AlertWire.LANE_OFF)), "drive start: lane assist switched off once: " + b.car.writes);
        check(b.logged("lane assist 3 -> off: 0"), "drive start: the write is logged with the old reading and the car's reply");
        check(b.tick.fixCount() == 1 && b.tick.lastFixWall() == b.wall, "drive start: counted as a fix, with the wall time");
        check(b.car.carStateReads == 1, "drive start: the car's own state was read for events");
        check(b.sched.pending() == 1, "drive start: a read-back is scheduled");
        int readsBefore = b.car.reads;
        b.sched.advance(1_499);
        check(b.car.reads == readsBefore, "read-back: not before 1.5 s");
        b.sched.advance(1);
        check(b.car.reads == readsBefore + 1 && b.state.readings.lane == 0, "read-back: at 1.5 s the car is read again and lane assist reads off");
        check(b.logged("adas lane=3") && b.logged("adas lane=0"), "readings: a change is logged both ways");

        // nothing changed: nothing logged on the next read
        int logs = b.log.size();
        b.tick.readAlerts();
        check(b.log.size() == logs, "readings: an unchanged reading is not logged");

        // inside the Settle window the car switches it back: it is applied again; after the window it sticks
        b.sched.advance(8_000);
        b.car.lane = 3;
        b.tick.tick();
        check(b.car.writes.size() == 2 && b.tick.fixCount() == 2, "settle window: the car switched it back at +10 s, applied again: " + b.car.writes);
        b.sched.advance(DriveStart.SETTLE_MS + 1_000);
        b.car.lane = 3;
        b.tick.tick();
        check(b.car.writes.size() == 2, "after the settle window: the driver's choice sticks, no write");

        // a profile that wants nothing off, and an alert already off: no write
        Rig c = new Rig();
        c.profile = profile();
        want(c.profile, Setting.ADAS_LANE, m("mode", "off"));
        c.car.lane = 0;
        c.tick.tick();
        check(c.car.writes.isEmpty() && c.tick.fixCount() == 0, "already off: no write, no fix counted");
        Rig d = new Rig();
        d.car.lane = 3;
        d.tick.tick();
        check(d.car.writes.isEmpty(), "no profile loaded: nothing is switched off");

        // the other alerts: each goes out on its own line with its own number
        Rig e = new Rig();
        e.profile = profile();
        for (Setting s : new Setting[] {Setting.ADAS_CPD, Setting.ADAS_FCTB, Setting.ADAS_ELKA, Setting.ADAS_AEB, Setting.ADAS_CHIME})
            want(e.profile, s, m("on", Boolean.FALSE));
        e.car.cpd = Alerts.CPD_ON; e.car.fctb = 1; e.car.elka32f = 1; e.car.aeb = 1; e.car.tone = 0; e.car.slw2d5 = 1;
        e.tick.tick();
        check(e.car.writes.containsAll(java.util.Arrays.asList("CPD=" + Alerts.CPD_OFF, "FCTB=" + AlertWire.OFF, "ELKA=" + AlertWire.OFF,
                "AEB=" + AlertWire.OFF, "TONE=" + AlertWire.OFF)) && e.car.writes.size() == 5,
                "each alert: its own line and number, the chime as the tone alone: " + e.car.writes);
        check(e.tick.fixCount() == 5, "each alert: five alerts, five fixes");

        // refresh: what a poll reads, with nothing switched off even though the Profile wants it off
        Rig rf = new Rig();
        rf.profile = profile();
        want(rf.profile, Setting.ADAS_LANE, m("mode", "off"));
        rf.car.lane = 3; rf.car.seatD = SeatFans.LOW;
        check(rf.tick.refresh() && rf.car.writes.isEmpty() && rf.car.reads == 1 && rf.car.carStateReads == 1 && rf.state.readings.lane == 3
                && rf.state.seatDriver == SeatFans.LOW && rf.tick.fixCount() == 0, "refresh: reads the Alerts, the car state and the seats, and writes nothing");
        rf.car.ready = false;
        check(!rf.tick.refresh() && rf.car.connects == 1 && rf.car.reads == 1, "refresh: with no car it asks for a connection and says no");

        // a tone that is already off: nothing to send, whatever the warning says
        Rig f = new Rig();
        f.state.readings.tone = 1;   // off (read 1 = off)
        f.state.readings.slw2d5 = 1;
        check(!f.sw.kill(Setting.ADAS_CHIME) && f.car.writes.isEmpty(), "chime: a tone that is already off sends nothing: " + f.car.writes);
        Rig g = new Rig();
        check(!g.sw.kill(Setting.ADAS_AEB) && !g.sw.kill(Setting.ADAS_DMS) && g.car.writes.isEmpty(), "kill: an alert not read yet, and driver monitoring (its own service), send nothing");

        // driver monitoring goes through its own service; not connected: nothing sent, so not counted
        Rig h = new Rig();
        h.profile = profile();
        want(h.profile, Setting.ADAS_DMS, m("on", Boolean.FALSE));
        h.state.readings.dms = 1;
        h.tick.tick();
        check(h.car.writes.equals(java.util.Arrays.asList("dms=0")) && h.tick.fixCount() == 1, "driver monitoring: switched off through its service: " + h.car.writes);
        Rig i = new Rig();
        i.profile = profile();
        want(i.profile, Setting.ADAS_DMS, m("on", Boolean.FALSE));
        i.state.readings.dms = 1;
        i.car.dmsReady = false;
        i.tick.tick();
        check(i.car.writes.isEmpty() && i.tick.fixCount() == 0 && i.sched.pending() == 0, "driver monitoring: its service not ready, nothing sent and no read-back");

        // seat fans: asked for once the car is on; the levels are read back and kept in the state
        Rig j = new Rig();
        j.profile = profile();
        want(j.profile, Setting.SEAT_CLIMATE, m("driverVent", "high", "passengerVent", "low"));
        j.tick.tick();
        check(j.car.writes.equals(java.util.Arrays.asList("seat D" + DriveStart.FAN_HIGH, "seat P" + DriveStart.FAN_LOW)), "seat fans: both set on the first poll: " + j.car.writes);
        check(j.logged("seat driver -> 2 (car start) reply 0"), "seat fans: logged with the reason and the reply");
        j.sched.advance(2_499);
        int before = j.state.seatDriver;
        j.sched.advance(1);
        check(j.state.seatDriver == DriveStart.FAN_HIGH && j.state.seatPass == DriveStart.FAN_LOW, "seat fans: read back 2.5 s later into the state (was " + before + ")");
        j.car.writes.clear();
        j.tick.tick();
        check(j.car.writes.isEmpty(), "seat fans: once the car reads the levels, nothing more is sent");
        Rig k = new Rig();
        k.profile = profile();
        want(k.profile, Setting.SEAT_CLIMATE, m("driverVent", "high"));
        k.car.power = 1;   // car off
        k.tick.tick();
        check(k.car.writes.isEmpty(), "seat fans: nothing while the car is off");
        Rig l = new Rig();
        l.car.ready = false;
        l.tick.applySeat(true, DriveStart.FAN_LOW, "profile");
        check(l.car.connects == 1 && l.car.writes.isEmpty() && l.sched.pending() == 0, "seat fan asked for before the car connects: connects, sends nothing");

        // the service's button path: read now, then switch off one alert
        Rig n = new Rig();
        n.car.aeb = 1;
        n.tick.readAlerts();
        check(n.sw.kill(Setting.ADAS_AEB) && n.car.writes.equals(java.util.Arrays.asList("AEB=" + AlertWire.OFF)), "button path: read, then AEB switched off");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
