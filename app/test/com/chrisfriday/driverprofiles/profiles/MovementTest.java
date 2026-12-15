package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

public class MovementTest {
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

    static final CarState PARKED = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);

    /** A car with motors: each axis walks toward the last value commanded, a step at a time, when the test says so. */
    static final class ScriptedCar implements Movement.Car {
        boolean enabled = true, connected = true, mayRecall = true;
        Boolean fitted = Boolean.TRUE;
        CarState state = PARKED;
        float[] pos;
        float[] target;
        float speed = 10;   // per motorStep
        final List<String> sent = new ArrayList<>();
        int freshReads = 0;
        ScriptedCar(float... start) { pos = start.clone(); target = start.clone(); }
        public boolean enabled() { return enabled; }
        public boolean connected() { return connected; }
        public Boolean fitted() { return connected ? fitted : null; }
        public boolean mayRecall() { return mayRecall; }
        public float position(int i) { return pos[i]; }
        public void command(int i, int v) { sent.add("cmd " + i + "=" + v); target[i] = v; }
        public void press(int i, int d) { sent.add("press " + i + " " + d); target[i] = d == 1 ? 100 : 0; }
        public void jog(int i) { sent.add("jog " + i); target[i] = pos[i]; }
        public void recall(int slot) { sent.add("recall " + slot); }
        public CarState freshState() { freshReads++; return state; }
        void motorStep() {
            for (int i = 0; i < pos.length; i++) {
                if (pos[i] == pos[i] && Math.abs(target[i] - pos[i]) > 0) pos[i] += Math.signum(target[i] - pos[i]) * Math.min(speed, Math.abs(target[i] - pos[i]));
            }
        }
    }

    static final class Rig {
        final ScriptedCar car;
        final ManualScheduler sched = new ManualScheduler(10_000);
        final List<String> log = new ArrayList<>(), ended = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
        int moving = 0;
        final Movement mv;
        Rig(boolean parkRules, float[] start, Movement.Axis... axes) {
            car = new ScriptedCar(start);
            mv = new Movement(parkRules ? Setting.SEAT_POSITION : Setting.SUNSHADE, car, sched, new Movement.Outcomes() {
                public void moving(Setting s) { moving++; }
                public void ended(Setting s, String text, String problem) { ended.add(text); problems.add(problem); }
            }, log::add, parkRules, axes);
        }
        /** Time passing with the motors running: 200 ms at a time, the way the poll sees it. */
        void run(int polls) { for (int i = 0; i < polls; i++) { sched.advance(Movement.POLL_MS); car.motorStep(); } }
        boolean logged(String s) { for (String l : log) if (l.contains(s)) return true; return false; }
    }

    static Movement.Axis[] seat() {
        return new Movement.Axis[] {new Movement.Axis("horizontal", "getSeatHorizationDriver", true), new Movement.Axis("backrest", "getSeatbackrestPostionDriver", true),
                new Movement.Axis("mirror", "getMirror", false)};
    }

    static boolean refuses(Movement mv, Map<String, Object> v, String part) {
        try { mv.write(v); return false; } catch (CarBackend.CarException e) { return e.getMessage().contains(part); }
    }

    public static void main(String[] args) throws Exception {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();

        // the seat: the car's button is held until nearly there, then let go; never a position command
        Rig hold = new Rig(true, new float[] {40}, Movement.Axis.held("backrest", "getSeatbackrestPostionDriver"));
        hold.car.speed = 1;
        hold.mv.write(m("backrest", 60));
        for (int i = 0; i < 100; i++) { hold.sched.advance(100); hold.car.motorStep(); }
        check(hold.ended.size() == 1 && hold.problems.get(0) == null && Math.abs(hold.car.pos[0] - 60) <= Setting.MOVEMENT_TOLERANCE, "held: arrives: " + hold.ended + " at " + hold.car.pos[0]);
        check(hold.car.sent.get(0).equals("press 0 1") && hold.car.sent.get(hold.car.sent.size() - 1).equals("jog 0") && !hold.car.sent.toString().contains("cmd"), "held: pressed, then let go: " + hold.car.sent);
        Rig left = new Rig(true, new float[] {60}, Movement.Axis.held("backrest", "getSeatbackrestPostionDriver"));
        left.car.speed = 1;
        left.mv.write(m("backrest", 20));
        left.sched.advance(100); left.car.motorStep();
        left.car.state = new CarState(CarState.Gear.D, 0, CarState.Power.ON, false, false, null);
        left.sched.advance(100);
        check(left.car.sent.get(left.car.sent.size() - 1).equals("jog 0") && left.problems.size() == 1 && left.problems.get(0) != null, "held: out of Park lets go: " + left.car.sent);
        Rig stuck = new Rig(true, new float[] {40}, Movement.Axis.held("backrest", "getSeatbackrestPostionDriver"));
        stuck.car.speed = 0;
        stuck.mv.write(m("backrest", 60));
        for (int i = 0; i < 40; i++) stuck.sched.advance(100);
        check(stuck.car.sent.get(stuck.car.sent.size() - 1).equals("jog 0") && stuck.problems.size() == 1 && stuck.problems.get(0) != null, "held: a seat that does not move is let go and reported");

        // the rules before a move starts: each refusal sends nothing
        Rig a = new Rig(true, new float[] {10, 10, 10}, seat());
        a.car.enabled = false;
        check(refuses(a.mv, m("horizontal", 50), "turned off") && a.car.sent.isEmpty() && !a.mv.isSupported(), "switch off: refused, nothing sent, not offered");
        a.car.enabled = true;
        a.car.connected = false;
        check(refuses(a.mv, m("horizontal", 50), "connected") && a.car.sent.isEmpty(), "car not connected: refused, nothing sent");
        a.car.connected = true;
        a.car.state = new CarState(CarState.Gear.D, 30, CarState.Power.ON, false, false, null);
        check(refuses(a.mv, m("horizontal", 50), "Not moved") && a.car.sent.isEmpty() && a.sched.pending() == 0, "driving: refused, nothing sent, nothing watched");
        a.car.state = new CarState(CarState.Gear.P, 0, CarState.Power.ON, true, false, null);
        check(refuses(a.mv, m("horizontal", 50), "Not moved") && a.car.sent.isEmpty(), "door open: refused");
        a.car.state = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, true, null);
        check(refuses(a.mv, m("horizontal", 50), "Not moved") && a.car.sent.isEmpty(), "manual switch in use: refused");
        a.car.state = PARKED;
        a.car.pos[1] = 150;
        check(refuses(a.mv, m("horizontal", 50, "backrest", 40), "outside the 0 to 100") && a.car.sent.isEmpty(), "an axis reading 150: refused before any axis is commanded: " + a.car.sent);
        a.car.pos[1] = Float.NaN;
        check(refuses(a.mv, m("horizontal", 50, "backrest", 40), "didn't answer getSeatbackrestPostionDriver") && a.car.sent.isEmpty(), "an axis that does not answer: refused, and it says which");

        // a move that arrives
        Rig b = new Rig(true, new float[] {10, 10, 10}, seat());
        b.mv.write(m("horizontal", 50, "backrest", 10));
        check(b.car.sent.equals(Arrays.asList("cmd 0=50")), "move: only the axis that is away from its target is commanded: " + b.car.sent);
        check(b.moving == 1 && b.logged("movement SEAT_POSITION started"), "move: reported as moving, and logged");
        b.run(1);
        check(b.ended.isEmpty(), "move: not arrived after one step");
        b.run(6);
        check(b.ended.size() == 1 && b.problems.get(0) == null && b.car.pos[0] == 50, "move: arrived, reported once, no problem: " + b.ended + " at " + b.car.pos[0]);
        check(b.sched.pending() == 0, "move: the watch has stopped");
        check(b.mv.asyncWrite(), "move: the loader is told not to read back at once");

        // already there (within the tolerance): nothing sent, the watch still ends it
        Rig c = new Rig(true, new float[] {10, 10, 10}, seat());
        c.mv.write(m("horizontal", 10 + Setting.MOVEMENT_TOLERANCE));
        c.sched.advance(0);
        check(c.car.sent.isEmpty() && c.ended.size() == 1 && c.problems.get(0) == null, "already there: no command, reported as arrived");

        // values outside 0..100 are clipped
        Rig d = new Rig(true, new float[] {10, 10, 10}, seat());
        d.mv.write(m("horizontal", 250, "backrest", -30));
        check(d.car.sent.equals(Arrays.asList("cmd 0=100", "cmd 1=0")), "clipped: 250 becomes 100 and -30 becomes 0: " + d.car.sent);

        // stopped when the gear leaves P, with the car's own stop on a jog axis
        Rig e = new Rig(true, new float[] {10, 10, 10}, seat());
        e.mv.write(m("horizontal", 90));
        e.run(2);
        e.car.state = new CarState(CarState.Gear.D, 5, CarState.Power.ON, false, false, null);
        e.run(1);
        check(e.ended.size() == 1 && e.problems.get(0) != null && e.car.sent.contains("jog 0"), "gear leaves P mid-move: stopped with the jog stop, and the move says why: " + e.ended + " " + e.car.sent);
        check(e.sched.pending() == 0, "gear leaves P: nothing more is watched");
        // ... the door opening, and the switch
        Rig e2 = new Rig(true, new float[] {10, 10, 10}, seat());
        e2.mv.write(m("horizontal", 90));
        e2.run(1);
        e2.car.state = new CarState(CarState.Gear.P, 0, CarState.Power.ON, true, false, null);
        e2.run(1);
        check(e2.problems.size() == 1 && e2.problems.get(0) != null && e2.car.sent.contains("jog 0"), "door opens mid-move: stopped");

        // the car stops answering mid-move
        Rig f = new Rig(true, new float[] {10, 10, 10}, seat());
        f.mv.write(m("horizontal", 90));
        f.run(1);
        f.car.pos[0] = Float.NaN;
        f.run(1);
        check(f.ended.size() == 1 && f.problems.get(0) != null, "the car stops answering: stopped, with a problem: " + f.problems);

        // a reading that leaves 0..100 mid-move
        Rig g = new Rig(true, new float[] {10, 10, 10}, seat());
        g.mv.write(m("horizontal", 90));
        g.run(1);
        g.car.pos[0] = 400;
        g.run(1);
        check(g.problems.size() == 1 && g.problems.get(0) != null && g.car.sent.contains("jog 0"), "an out-of-range reading mid-move: stopped");

        // a motor that never gets there: given up at 25 s
        Rig h = new Rig(true, new float[] {10, 10, 10}, seat());
        h.car.speed = 0;
        h.mv.write(m("horizontal", 90));
        h.sched.advance(24_000);
        check(h.ended.isEmpty(), "stuck motor: still waiting at 24 s");
        h.sched.advance(2_000);
        check(h.ended.size() == 1 && h.problems.get(0) != null && h.car.sent.contains("jog 0") && h.sched.pending() == 0, "stuck motor: given up after 25 s, stopped: " + h.problems);

        // a newer move takes over from an older one: only the newer one reports
        Rig i = new Rig(true, new float[] {10, 10, 10}, seat());
        i.mv.write(m("horizontal", 90));
        i.run(1);
        i.mv.write(m("horizontal", 60));
        i.run(20);
        check(i.ended.size() == 1 && i.problems.get(0) == null && i.car.pos[0] == 60, "newer move: one report, and the seat is where the newer one said: " + i.ended + " " + i.car.pos[0]);

        // stop kinds: jog axis, an axis with a stop value, an axis with neither (held where it is)
        Rig j = new Rig(true, new float[] {10, 10, 10}, new Movement.Axis("a", "getA", true), new Movement.Axis("b", "getB", false, 254), new Movement.Axis("c", "getC", false));
        j.car.speed = 5;
        j.mv.write(m("a", 90, "b", 90, "c", 90));
        j.run(1);
        j.car.sent.clear();
        j.car.state = new CarState(CarState.Gear.R, 2, CarState.Power.ON, false, false, null);
        j.run(1);
        check(j.car.sent.contains("jog 0") && j.car.sent.contains("cmd 1=254") && j.car.sent.contains("cmd 2=" + Math.round(j.car.pos[2])), "stop: jog where there is one, the stop value where there is one, held where it is otherwise: " + j.car.sent);
        // an axis that already arrived is left alone
        Rig j2 = new Rig(true, new float[] {10, 10, 10}, new Movement.Axis("a", "getA", true), new Movement.Axis("b", "getB", true));
        j2.mv.write(m("a", 10 + 20, "b", 90));
        j2.car.pos[0] = 30;
        j2.run(1);
        j2.car.sent.clear();
        j2.car.state = new CarState(CarState.Gear.D, 5, CarState.Power.ON, false, false, null);
        j2.run(1);
        check(!j2.car.sent.contains("jog 0") && j2.car.sent.contains("jog 1"), "stop: an axis that has arrived is not stopped: " + j2.car.sent);

        // the sunshade: not under the park rules, not behind the switch; still watched, and still refuses a reading outside 0..100
        Rig k = new Rig(false, new float[] {80}, new Movement.Axis("position", "getWindowOpenPercentPanel", false, 254));
        k.car.enabled = false;
        k.car.state = new CarState(CarState.Gear.D, 50, CarState.Power.ON, false, false, null);
        check(k.mv.isSupported(), "sunshade: offered with movement switched off");
        k.mv.write(m("position", 0));
        k.run(10);
        check(k.ended.size() == 1 && k.problems.get(0) == null && k.car.pos[0] == 0 && k.car.freshReads == 0, "sunshade: closes while driving, never asks for the park state: " + k.ended);
        k.car.pos[0] = 300;
        check(refuses(k.mv, m("position", 10), "outside the 0 to 100"), "sunshade: still refuses a reading outside 0..100");
        Rig k2 = new Rig(false, new float[] {80}, new Movement.Axis("position", "getWindowOpenPercentPanel", false, 254));
        k2.car.speed = 0;
        k2.mv.write(m("position", 0));
        k2.sched.advance(26_000);
        check(k2.car.sent.contains("cmd 0=254") && k2.problems.size() == 1 && k2.problems.get(0) != null, "sunshade: a stuck shade is sent 254 (stop) when given up on: " + k2.car.sent);

        // seat memory recall: the car decides the target; arrival = it moved and then stood still
        Rig r1 = new Rig(true, new float[] {10, 10, 10}, seat());
        r1.mv.write(m("recall", "position 1"));
        check(r1.car.sent.equals(Arrays.asList("recall 1")) && r1.moving == 1, "recall: the car is told, nothing else is sent");
        r1.car.target[0] = 60;
        r1.run(4);
        check(r1.ended.isEmpty(), "recall: still moving after four polls");
        r1.run(12);
        check(r1.ended.size() == 1 && r1.problems.get(0) == null && r1.ended.get(0).contains("reached"), "recall: it moved, then stood still: reached: " + r1.ended);
        Rig r2 = new Rig(true, new float[] {10, 10, 10}, seat());
        r2.mv.write(m("recall", "position 2"));
        r2.run(20);
        check(r2.ended.size() == 1 && r2.problems.get(0) == null && !r2.ended.get(0).equals(Lang.t("move.reached")), "recall: nothing moved in three seconds: reported as reached, with a note: " + r2.ended);
        Rig r3 = new Rig(true, new float[] {10, 10, 10}, seat());
        r3.mv.write(m("recall", "position 1"));
        r3.car.target[0] = 90;
        r3.run(2);
        r3.car.state = new CarState(CarState.Gear.D, 3, CarState.Power.ON, false, false, null);
        r3.run(1);
        check(r3.problems.size() == 1 && r3.problems.get(0) != null && r3.car.sent.contains("jog 0") && r3.car.sent.contains("jog 1"), "recall: stopped with the jog stop on every axis that has one when the car leaves Park: " + r3.car.sent);
        Rig r4 = new Rig(true, new float[] {10, 10, 10}, seat());
        r4.car.mayRecall = false;
        check(refuses(r4.mv, m("recall", "position 1"), "no seat memory") && r4.car.sent.isEmpty(), "recall: a car with no seat memory says so and sends nothing");
        Rig r5 = new Rig(true, new float[] {10, 10, 10}, seat());
        r5.car.speed = 0;
        r5.mv.write(m("recall", "position 1"));
        r5.car.target[0] = 99;
        r5.car.pos[0] = 11;   // creeping: never settles
        for (int n = 0; n < 130; n++) { r5.sched.advance(Movement.POLL_MS); r5.car.pos[0] += 1; if (r5.car.pos[0] > 90) r5.car.pos[0] = 11; }
        check(r5.ended.size() == 1 && r5.problems.get(0) != null, "recall: a seat that keeps moving is given up on after 25 s: " + r5.ended);

        // what the setting offers
        Rig s1 = new Rig(true, new float[] {10, 10, 10}, seat());
        check(s1.mv.isSupported() && s1.mv.fields().contains("recall") && s1.mv.fields().contains("horizontal"), "offered: the car has it, with its parts and the recall");
        s1.car.fitted = Boolean.FALSE;
        check(!s1.mv.isSupported(), "not offered: the car does not have it");
        s1.car.fitted = Boolean.TRUE;
        check(s1.mv.isSupported(), "offered again");
        s1.car.connected = false;
        check(s1.mv.isSupported(), "no connection yet: still offered as last seen");
        Rig s2 = new Rig(true, new float[] {10, 10, 10}, seat());
        s2.car.connected = false;
        check(!s2.mv.isSupported(), "no connection yet and never seen: not offered");
        s2.car.mayRecall = false;
        check(!s2.mv.fields().contains("recall"), "a car without seat memory: no recall field");
        Rig s3 = new Rig(true, new float[] {10.4f, 50.6f, 99f}, seat());
        Map<String, Object> read = s3.mv.read();
        check(read.get("horizontal").equals(10) && read.get("backrest").equals(51) && read.get("mirror").equals(99), "read: positions rounded to whole numbers: " + read);
        s3.car.connected = false;
        check(refuses2(s3.mv), "read: not connected says so");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }

    static boolean refuses2(Movement mv) {
        try { mv.read(); return false; } catch (CarBackend.CarException e) { return e.getMessage().contains("connected"); }
    }
}
