package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Things that MOVE: the seat, the mirrors, the sunshade (spec 4.4, 9.10, 9.13). The safety rules and the watching of a
 * move, with the car behind a narrow port ({@link Car}) and time behind {@link Scheduler}, so the rules run in the Mac unit
 * tests with a hand-stepped clock. Which calls reach the car, and with which numbers, is the adapter's business.
 */
public final class Movement implements CarBackend.Capability {

    /** How often a move is looked at, and how long it may take. */
    public static final long POLL_MS = 200, TIMEOUT_MS = 25_000;

    /**
     * A held axis (the seat): how often it is looked at, how often the press is repeated (My Car's own rate), how long it settles after letting go,
     * how long it may stand still while held, how far short of the target it is let go, and how long a whole move may take.
     */
    static final long HOLD_POLL_MS = 100, REPEAT_MS = 300, SETTLE_MS = 600, STALL_MS = 2_000, HELD_TIMEOUT_MS = 60_000;
    static final float LEAD = 2f;
    static final int HOLDS = 3;

    /** One thing that moves, as the rules need to know it: its field, the name of its reading (for messages), whether the car has a jog stop for it, and a value of its own setter that means "stop". */
    public static final class Axis {
        final String field, getter;
        final boolean jog;
        final int stopValue;
        /** Moved by holding the car's own button, never by a position command: the seat. */
        final boolean held;
        public Axis(String field, String getter, boolean jog, int stopValue) { this(field, getter, jog, stopValue, false); }
        private Axis(String field, String getter, boolean jog, int stopValue, boolean held) { this.field = field; this.getter = getter; this.jog = jog; this.stopValue = stopValue; this.held = held; }
        public static Axis held(String field, String getter) { return new Axis(field, getter, true, Integer.MIN_VALUE, true); }
        /** An axis with no stop value of its own. */
        public Axis(String field, String getter, boolean jog) { this(field, getter, jog, Integer.MIN_VALUE); }
    }

    /** The car, by axis number (the order the axes were given). The adapter owns the wire: service names, call names, scales. */
    public interface Car {
        /** The owner has turned movement on (Settings). Asked only for a setting under the park rules. */
        boolean enabled();
        /** The app has its connection to the car. */
        boolean connected();
        /** Whether this car has the setting, or null while the app is not connected. */
        Boolean fitted();
        /** The car has a memory recall for this setting, or does not say yet (not connected). */
        boolean mayRecall();
        /** Where an axis is, in the car's own 0..100; NaN when the car did not answer. */
        float position(int axis);
        /** Send an axis to a value (0..100, or the axis's stop value). @throws CarBackend.CarException if the car did not answer */
        void command(int axis, int value) throws CarBackend.CarException;
        /** Press the car's own button for an axis: 1 raises its reading, 2 lowers it. {@link #jog} lets go. */
        void press(int axis, int direction) throws CarBackend.CarException;
        /** The car's own "finger lifted" for an axis that has one. */
        void jog(int axis);
        /** The car's own "go to memory position N". @throws CarBackend.CarException if the car did not answer */
        void recall(int slot) throws CarBackend.CarException;
        /** The car read this instant, not a state seconds old. */
        CarState freshState();
    }

    /** Where a move's progress goes: the debug dump, and the loader that wants to know how it ended. */
    public interface Outcomes {
        void moving(Setting s);
        /** @param text how the move ended, for the dump; problem is null when it arrived */
        void ended(Setting s, String text, String problem);
    }

    private final Setting s;
    private final Car car;
    private final Scheduler scheduler;
    private final Outcomes outcomes;
    private final Consumer<String> log;
    private final boolean parkRules;
    private final Axis[] axes;
    private boolean known;
    private volatile int generation;
    private volatile Map<Integer, Integer> travelling;

    /** @param parkRules seat and mirrors: only in Park, at a standstill, door shut, behind the Settings switch; the sunshade is not */
    public Movement(Setting s, Car car, Scheduler scheduler, Outcomes outcomes, Consumer<String> log, boolean parkRules, Axis... axes) {
        this.s = s; this.car = car; this.scheduler = scheduler; this.outcomes = outcomes; this.log = log; this.parkRules = parkRules; this.axes = axes;
    }

    @Override public Setting setting() { return s; }

    @Override public boolean isSupported() {
        if (parkRules && !car.enabled()) return false;   // the owner has not turned movement on (Settings)
        return present();   // no connection yet: what was last seen, so the setting does not vanish for a moment
    }

    /** Whether the car has it, whatever the movement switch says: what the check panel lists, which asks for the switch when it gets there. */
    public boolean present() {
        Boolean fit = car.fitted();
        if (fit == null) return known;
        known = fit;
        return known;
    }

    @Override public Set<String> fields() {
        Set<String> f = new LinkedHashSet<>();
        for (Axis x : axes) f.add(x.field);
        if (car.mayRecall()) f.add("recall");
        return f;
    }

    /** Is a reading on the scale this app moves by, 0..100 (with a little room for rounding). */
    static boolean onScale(float f) { return f >= -0.5f && f <= 100.5f; }

    /** Where an axis is, 0..100. Anything else means the car doesn't count the way this code assumes: refuse rather than guess. */
    private float position(int i) throws CarBackend.CarException {
        float f = car.position(i);
        if (f != f) throw new CarBackend.CarException("the car didn't answer " + axes[i].getter);
        if (!onScale(f)) throw new CarBackend.CarException(axes[i].getter + " answered " + f + ", outside the 0 to 100 this app expects; nothing was moved");
        return f;
    }

    @Override public Map<String, Object> read() throws CarBackend.CarException {
        if (!car.connected()) throw new CarBackend.CarException("the car isn't connected yet");
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < axes.length; i++) m.put(axes[i].field, Math.round(position(i)));
        return m;
    }

    @Override public boolean asyncWrite() { return true; }   // the motors take seconds: the watch reports how it ended

    @Override public void write(Map<String, Object> v) throws CarBackend.CarException {
        if (parkRules && !car.enabled()) throw new CarBackend.CarException("Movement is turned off in Settings");
        if (!car.connected()) throw new CarBackend.CarException("the car isn't connected yet");
        if (parkRules) { CarState st = car.freshState(); if (!st.movementAllowed()) throw new CarBackend.CarException("Not moved. " + cap(whyNot(st)) + "."); }
        final int slot = Setting.recallSlot(v);
        if (slot > 0) { recall(slot); return; }
        final Map<Integer, Integer> targets = new LinkedHashMap<>();
        for (int i = 0; i < axes.length; i++) {
            if (!(v.get(axes[i].field) instanceof Number)) continue;
            position(i);   // every axis must read sanely before any is commanded
            targets.put(i, Math.max(0, Math.min(100, ((Number) v.get(axes[i].field)).intValue())));
        }
        final int gen = ++generation;   // a newer write takes over from an older move
        travelling = targets;
        boolean held = false;
        for (int i : targets.keySet()) held |= axes[i].held;
        if (held) {
            outcomes.moving(s);
            log.accept("movement " + s + " started");
            final Hold h = new Hold(gen, targets, scheduler.now() + HELD_TIMEOUT_MS);
            scheduler.after(0, new Runnable() { @Override public void run() { nextAxis(h); } });
            return;
        }
        for (Map.Entry<Integer, Integer> t : targets.entrySet()) {
            if (Math.abs(position(t.getKey()) - t.getValue()) <= Setting.MOVEMENT_TOLERANCE) continue;   // already there: don't wake the motor
            car.command(t.getKey(), t.getValue());
        }
        outcomes.moving(s);
        log.accept("movement " + s + " started");
        final long deadline = scheduler.now() + TIMEOUT_MS;
        scheduler.after(0, new Runnable() { @Override public void run() { watch(gen, targets, deadline); } });
    }

    private void watch(final int gen, final Map<Integer, Integer> targets, final long deadline) {
        if (gen != generation) return;   // superseded by a newer move of the same thing
        if (parkRules) {
            CarState st = car.freshState();
            if (!st.movementAllowed()) { stop(targets); end(gen, Lang.t("move.stopped.why", cap(whyNot(st)))); return; }
        }
        String far = null;
        try {
            for (Map.Entry<Integer, Integer> t : targets.entrySet()) {
                float p = position(t.getKey());
                if (Math.abs(p - t.getValue()) > Setting.MOVEMENT_TOLERANCE && far == null) far = Lang.t("move.far", Lang.field(axes[t.getKey()].field), Math.round(p), t.getValue());
            }
        } catch (CarBackend.CarException e) { stop(targets); end(gen, Lang.t("move.stopped.error", Lang.detail(cap(e.getMessage())))); return; }
        if (far == null) { end(gen, null); return; }
        if (scheduler.now() > deadline) { stop(targets); end(gen, Lang.t("move.notreached", cap(far))); return; }
        scheduler.after(POLL_MS, new Runnable() { @Override public void run() { watch(gen, targets, deadline); } });
    }

    /** A move by holding buttons: one axis at a time, each held until it is nearly there. */
    private final class Hold {
        final int gen;
        final Map<Integer, Integer> targets;
        final java.util.Iterator<Integer> rest;
        final long until;
        int axis, direction, holds;
        float best;
        long pressed, progressed;
        Hold(int gen, Map<Integer, Integer> targets, long until) {
            this.gen = gen; this.targets = targets; this.until = until; this.rest = new java.util.ArrayList<>(targets.keySet()).iterator();
        }
    }

    private void nextAxis(Hold h) {
        if (h.gen != generation) return;
        if (!h.rest.hasNext()) { end(h.gen, null); return; }
        h.axis = h.rest.next();
        h.holds = 0;
        startHold(h);
    }

    /** Press, unless the axis is already close enough. */
    private void startHold(final Hold h) {
        if (h.gen != generation) return;
        if (parkRules) {
            CarState st = car.freshState();
            if (!st.movementAllowed()) { end(h.gen, Lang.t("move.stopped.why", cap(whyNot(st)))); return; }
        }
        try {
            float p = position(h.axis);
            int target = h.targets.get(h.axis);
            if (Math.abs(p - target) <= Setting.MOVEMENT_TOLERANCE) { nextAxis(h); return; }
            if (h.holds++ >= HOLDS) { short_(h, p); return; }
            h.direction = target > p ? 1 : 2;
            h.best = p;
            h.progressed = h.pressed = scheduler.now();
            car.press(h.axis, h.direction);
            scheduler.after(HOLD_POLL_MS, new Runnable() { @Override public void run() { holding(h); } });
        } catch (CarBackend.CarException e) { failed(h, e); }
    }

    /** While the button is down. A newer move or a halt lets go here too. */
    private void holding(final Hold h) {
        final int i = h.axis;
        if (h.gen != generation) { car.jog(i); return; }
        if (parkRules) {
            CarState st = car.freshState();
            if (!st.movementAllowed()) { car.jog(i); end(h.gen, Lang.t("move.stopped.why", cap(whyNot(st)))); return; }
        }
        try {
            float p = position(i);
            int up = h.direction == 1 ? 1 : -1;
            long now = scheduler.now();
            if ((h.targets.get(i) - p) * up <= LEAD) {
                car.jog(i);
                scheduler.after(SETTLE_MS, new Runnable() { @Override public void run() { startHold(h); } });
                return;
            }
            if ((p - h.best) * up < -1) throw new CarBackend.CarException(axes[i].getter + " went the wrong way");
            if ((p - h.best) * up >= 0.5f) { h.best = p; h.progressed = now; }
            if (now - h.progressed >= STALL_MS || now > h.until) { car.jog(i); short_(h, p); return; }
            if (now - h.pressed >= REPEAT_MS) { car.press(i, h.direction); h.pressed = now; }
            scheduler.after(HOLD_POLL_MS, new Runnable() { @Override public void run() { holding(h); } });
        } catch (CarBackend.CarException e) { failed(h, e); }
    }

    private void short_(Hold h, float p) {
        end(h.gen, Lang.t("move.notreached", cap(Lang.t("move.far", Lang.field(axes[h.axis].field), Math.round(p), h.targets.get(h.axis)))));
    }

    private void failed(Hold h, CarBackend.CarException e) {
        car.jog(h.axis);
        end(h.gen, Lang.t("move.stopped.error", Lang.detail(cap(e.getMessage()))));
    }

    /** Stop whatever the last write set moving: the driver's own "stop". */
    public void halt() {
        Map<Integer, Integer> t = travelling;
        if (t == null) return;
        generation++;   // the watch of that move ends with it
        travelling = null;
        stop(t);
    }

    private void end(int gen, String problem) {
        if (gen != generation) return;
        outcomes.ended(s, problem == null ? Lang.t("move.reached") : problem, problem);
        log.accept("movement " + s + ": " + (problem == null ? "reached" : problem));
    }

    /**
     * Stop what is still travelling, with the car's own stop command where it has one: the seat's jog call (what My Car
     * sends when a finger lifts), the sunshade's 254 (My Car's "tap again to stop"). A mirror has no stop command in the
     * jar, so it is sent to where it is now. Axes already at their target are left alone. Best effort.
     */
    private void stop(Map<Integer, Integer> targets) {
        for (Map.Entry<Integer, Integer> t : targets.entrySet()) {
            int i = t.getKey();
            Axis x = axes[i];
            float f = car.position(i);
            if (f == f && Math.abs(f - t.getValue()) < 1f) continue;   // arrived: nothing to stop
            try {
                if (x.jog) car.jog(i);
                else if (x.stopValue != Integer.MIN_VALUE) car.command(i, x.stopValue);
                else if (f == f && f >= 0 && f <= 100) car.command(i, Math.round(f));
            } catch (CarBackend.CarException ignored) { /* best effort */ }
        }
    }

    /** The jog stop on every axis that has one. */
    private void stopAll() { for (int i = 0; i < axes.length; i++) if (axes[i].jog) car.jog(i); }

    private void recall(final int slot) throws CarBackend.CarException {
        if (!car.mayRecall()) throw new CarBackend.CarException("this car has no seat memory to recall");
        for (int i = 0; i < axes.length; i++) position(i);   // every axis must read sanely before the car is told to move
        final int gen = ++generation;
        car.recall(slot);
        outcomes.moving(s);
        log.accept("movement " + s + " recall position " + slot + " started");
        final RecallWatch w = new RecallWatch(gen, slot, scheduler.now());
        scheduler.after(0, new Runnable() { @Override public void run() { watchRecall(w); } });
    }

    private final class RecallWatch {
        final int gen, slot;
        final long t0, deadline;
        float[] first = new float[axes.length], last = new float[axes.length];
        boolean haveFirst, moved;
        int still;
        RecallWatch(int gen, int slot, long t0) { this.gen = gen; this.slot = slot; this.t0 = t0; this.deadline = t0 + TIMEOUT_MS; }
    }

    private void watchRecall(final RecallWatch w) {
        if (w.gen != generation) return;
        CarState st = car.freshState();
        if (!st.movementAllowed()) { stopAll(); endRecall(w, Lang.t("move.stopped.why", cap(whyNot(st))), null); return; }
        float[] now = new float[axes.length];
        try { for (int i = 0; i < axes.length; i++) now[i] = position(i); }
        catch (CarBackend.CarException e) { stopAll(); endRecall(w, Lang.t("move.stopped.error", Lang.detail(cap(e.getMessage()))), null); return; }
        if (!w.haveFirst) { w.first = now.clone(); w.last = now.clone(); w.haveFirst = true; }
        boolean change = false;
        for (int i = 0; i < now.length; i++) {
            if (Math.abs(now[i] - w.last[i]) > 0.3f) change = true;
            if (Math.abs(now[i] - w.first[i]) > Setting.MOVEMENT_TOLERANCE) w.moved = true;
        }
        w.still = change ? 0 : w.still + 1;
        w.last = now;
        long el = scheduler.now() - w.t0;
        if (w.moved && w.still >= 5) { endRecall(w, null, null); return; }                       // travelled, then stood still for a second
        if (!w.moved && el > 3000) { endRecall(w, null, Lang.t("move.nothing", w.slot)); return; }
        if (scheduler.now() > w.deadline) { stopAll(); endRecall(w, Lang.t("move.notfinished", w.slot), null); return; }
        scheduler.after(POLL_MS, new Runnable() { @Override public void run() { watchRecall(w); } });
    }

    private void endRecall(RecallWatch w, String problem, String note) {
        if (w.gen != generation) return;
        outcomes.ended(s, problem == null ? (note == null ? Lang.t("move.reached") : Lang.t("move.reached.note", note)) : problem, problem);
        log.accept("movement " + s + " recall position " + w.slot + ": " + (problem == null ? (note == null ? "arrived" : note) : problem));
    }

    @Override public void addListener(CarBackend.SettingListener l) { }

    @Override public void removeListener(CarBackend.SettingListener l) { }

    /** First letter capital, for a message that starts a sentence. */
    private static String cap(String s) { return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    private static String whyNot(CarState st) {
        if (st.gear != CarState.Gear.P || st.speedKph != 0) return Lang.t("move.why.park");
        if (st.driverDoorOpen) return Lang.t("move.why.door");
        return Lang.t("move.why.switch");
    }
}
