package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The Alert round: act, read back and retry, report; and the DMS write that waits for its service. Run from app/ by test/run.sh. */
public class AlertRoundTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final class Rig {
        final AlertTickTest.ScriptedCar car = new AlertTickTest.ScriptedCar();
        final ManualScheduler sched = new ManualScheduler(5_000);
        final DriveStart ds = new DriveStart();
        final AlertState state = new AlertState();
        final List<String> log = new ArrayList<>();
        final AlertSwitch sw = new AlertSwitch(car, state, new AlertSwitchTest.MemoryStore(), log::add);
        final AlertTick tick = new AlertTick(car, ds, state, sw, () -> null, sched, log::add, () -> 0L);
        final AlertRound round = new AlertRound(car, sw, tick, state, sched, log::add);
        List<AlertRound.Outcome> done;
        Rig() { ds.onStart(sched.now()); }
        void run(boolean kill, Setting... set) {
            done = null;
            round.run(Arrays.asList(set), kill, "test", o -> done = o);
        }
        int writeCount(String w) { int n = 0; for (String x : car.writes) if (x.equals(w)) n++; return n; }
    }

    public static void main(String[] args) {
        TestLang.en();

        // an empty set answers at once and touches nothing
        Rig e = new Rig();
        e.run(true);
        check(e.done != null && e.done.isEmpty() && e.car.reads == 0 && e.car.writes.isEmpty() && e.sched.pending() == 0, "an empty set answers at once and touches nothing");

        // switch off: written now, outcome only at the end
        Rig a = new Rig();
        a.car.fctb = 1;
        a.run(true, Setting.ADAS_FCTB);
        check(a.car.writes.size() == 1 && a.done == null, "kill: the write goes out at once, the answer waits");
        a.car.fctb = 0;   // the car took it
        a.sched.advance(AlertRound.RETRY_MS);
        check(a.car.writes.size() == 1 && a.done == null, "kill: it took, so no second write and still no answer at 1.2 s");
        a.sched.advance(AlertRound.REPORT_MS - AlertRound.RETRY_MS);
        check(a.done != null && a.done.size() == 1 && a.done.get(0).alert == Setting.ADAS_FCTB, "kill: the answer comes at 2.6 s");
        check(a.done.get(0).before == Alerts.ON && a.done.get(0).after == Alerts.OFF, "kill: before on, after off");

        // still on at 1.2 s: written once more, never more
        Rig b = new Rig();
        b.car.fctb = 1;
        b.run(true, Setting.ADAS_FCTB);
        b.sched.advance(AlertRound.RETRY_MS);   // the car ignored the first write
        check(b.car.writes.size() == 2, "kill: still on at 1.2 s, so written a second time");
        b.sched.advance(AlertRound.REPORT_MS);
        check(b.car.writes.size() == 2 && b.done.get(0).after == Alerts.ON, "kill: never a third write, and the answer says still on");

        // restore retries when still off
        Rig r = new Rig();
        r.car.fctb = 0;
        r.run(false, Setting.ADAS_FCTB);
        r.sched.advance(AlertRound.RETRY_MS);
        check(r.car.writes.size() == 2, "restore: still off at 1.2 s, so written a second time");

        // an unbound car service: the first write cannot go out; the read-back retries it
        Rig c = new Rig();
        c.car.ready = false;
        c.car.fctb = 1;
        c.run(true, Setting.ADAS_FCTB);
        check(c.car.connects == 1 && c.car.writes.isEmpty(), "not connected: a connect, no write");
        c.car.ready = true;
        c.sched.advance(AlertRound.RETRY_MS);
        check(c.car.writes.size() == 1, "connected by 1.2 s: the retry sends the write");
        c.car.ready = false;
        Rig c2 = new Rig();
        c2.car.ready = false;
        c2.run(true, Setting.ADAS_FCTB);
        c2.sched.advance(AlertRound.RETRY_MS);
        check(c2.car.writes.isEmpty() && c2.car.reads == 0, "still not connected at 1.2 s: nothing written or read");

        // driver monitoring: switched off through its own service, never retried
        Rig d = new Rig();
        d.car.dmsReady = true;
        d.state.readings.dms = 1; d.state.readings.fatigue = 1; d.state.readings.attention = 1;
        d.run(true, Setting.ADAS_DMS);
        check(d.car.writes.equals(Arrays.asList("dms=0")), "DMS kill: setAll(0) through its service");
        d.sched.advance(AlertRound.REPORT_MS);
        check(d.writeCount("dms=0") == 1, "DMS is never retried");
        check(d.car.dmsQueries == 1, "the read-back asks driver monitoring for its switches");
        check(d.tick.fixCount() == 1, "a DMS switch-off of an Alert the car had on counts as a fix");

        // DMS not bound yet: connect now, one write when it binds, once
        Rig f = new Rig();
        f.car.dmsReady = false;
        f.run(true, Setting.ADAS_DMS);
        check(f.car.dmsConnects == 1 && f.car.writes.isEmpty(), "DMS not ready: a connect, no write yet");
        f.car.dmsReady = true;
        f.round.dmsConnected();
        check(f.car.writes.equals(Arrays.asList("dms=0")) && f.car.dmsQueries == 1, "bound: the waiting write is sent, then a query");
        f.round.dmsConnected();
        check(f.writeCount("dms=0") == 1 && f.car.dmsQueries == 2, "a second bind sends nothing again");
        Rig g = new Rig();
        g.car.dmsReady = true;
        g.round.dmsConnected();
        check(g.car.writes.isEmpty() && g.car.dmsQueries == 1, "a bind with nothing waiting only asks for the switches");

        // DMS write refused by a ready service: waits like an unready one
        Rig h = new Rig();
        h.car.dmsReady = true; h.car.dmsAccepts = false;
        h.run(true, Setting.ADAS_DMS);
        check(h.car.dmsConnects == 1, "DMS refused the write: it waits for the next bind");

        // DMS restore: unready waits with the value 1
        Rig i = new Rig();
        i.car.dmsReady = false;
        i.run(false, Setting.ADAS_DMS);
        i.car.dmsReady = true;
        i.round.dmsConnected();
        check(i.car.writes.equals(Arrays.asList("dms=1")), "DMS restore not ready: sends 1 when it binds");

        // a mixed set reports in the order given
        Rig m = new Rig();
        m.car.fctb = 1; m.car.aeb = 1; m.car.dmsReady = true;
        m.run(true, Setting.ADAS_AEB, Setting.ADAS_FCTB);
        m.sched.advance(AlertRound.REPORT_MS);
        check(m.done.size() == 2 && m.done.get(0).alert == Setting.ADAS_AEB && m.done.get(1).alert == Setting.ADAS_FCTB, "outcomes come in the order of the set");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
