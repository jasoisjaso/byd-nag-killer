package com.chrisfriday.driverprofiles.profiles;

/**
 * The service's look at the light, every few seconds. It owns one {@link HudAuto} for the drive and the plumbing around it: only while
 * Auto is on and the car is on, a fresh HudAuto for each drive and whenever the owner changes Minimum or Maximum, the reading of the HUD held back
 * for a moment after a write of ours (so the car's old level is not taken for the driver's hand), and a failed write tried again. Pure: the clock, the
 * place, the sensor and the car are the {@link Port}.
 */
public final class HudAutoTick {
    /** How long after a write of ours the car's level is not compared: its read-back may still show the old one. */
    public static final long SETTLE_MS = 3_000;

    public interface Port {
        /** Automatic is switched on (the HUD Auto setting). */
        boolean enabled();
        int minimum();
        int maximum();
        /** Changes whenever the owner writes the setting, so a profile load starts afresh (a hand on the control no longer stops it). */
        int generation();
        boolean carOn();
        /** Wall clock, for the sun. */
        long wallMs();
        /** Monotonic clock, for the ramp. */
        long uptimeMs();
        /** {latitude, longitude}. */
        double[] place();
        /** The car's light level 1..5, or 0 when there is no usable reading. */
        int sensorLevel();
        /** The HUD level the car shows now, or null when it gave no answer. */
        Integer hudLevel();
        void writeLevel(int level) throws CarBackend.CarException;
        void log(String line);
    }

    private final Port port;
    private HudAuto auto;
    private int gen = Integer.MIN_VALUE, min, max;
    private boolean wasOn;
    private long settleUntil;
    private boolean pausedLogged;

    public HudAutoTick(Port port) { this.port = port; }

    /** The HudAuto in use, or null while not running (tests and the status line read it). */
    public HudAuto current() { return auto; }

    public void tick() {
        if (!port.enabled()) { auto = null; wasOn = false; return; }
        if (!port.carOn()) { wasOn = false; return; }
        int g = port.generation(), lo = port.minimum(), hi = port.maximum();
        if (auto == null || !wasOn || g != gen || lo != min || hi != max) {
            auto = new HudAuto(lo, hi);
            gen = g; min = lo; max = hi;
            pausedLogged = false;
            port.log("HUD auto: started, levels " + auto.min() + " to " + auto.max());
        }
        wasOn = true;
        long now = port.uptimeMs();
        double[] at = port.place();
        double elevation = SunPosition.elevation(port.wallMs(), at[0], at[1]);
        Integer car = now < settleUntil ? null : port.hudLevel();
        int sensor = port.sensorLevel();
        Integer level = auto.tick(now, elevation, sensor, car);
        if (auto.paused()) {
            if (!pausedLogged) { pausedLogged = true; port.log("HUD auto: the driver changed the HUD (car shows " + car + "), stopped for this drive"); }
            return;
        }
        if (level == null) return;
        try {
            port.writeLevel(level);
            settleUntil = now + SETTLE_MS;
            port.log("HUD auto: level " + level + " (sun " + Math.round(elevation) + " deg, light sensor " + (sensor == 0 ? "none" : sensor) + ")");
        } catch (CarBackend.CarException e) {
            auto.rejected();
            port.log("HUD auto: couldn't set level " + level + ": " + e.getMessage());
        }
    }
}
