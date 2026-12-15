package com.chrisfriday.driverprofiles.profiles;

/**
 * Automatic HUD brightness: decides, drive by drive, which HUD level (1..11) to show from the light outside. Pure: it is handed the
 * time, the sun's height, the car's light level and the level the car reports now, and answers with a level to write or nothing. The caller
 * owns the clock, the sensors and the car.
 *
 * <p>The light is turned into a fraction 0..1 and the fraction picked out of the driver's own Minimum..Maximum:
 * <ul>
 * <li>Sun alone: 0 at -12 degrees (nautical twilight) rising smoothly to 1 at +6, so dusk and dawn are a long ramp, not a switch.
 * <li>With the car's light level (1..5, assumed 5 = brightest, which the probe must confirm): the sun sets a ceiling and the level sits under
 * it, so a tunnel at noon goes dark, and a lit car park at night cannot push the HUD past a quarter of its range.
 * <li>The level moves one step per {@link #RAMP_MS_PER_LEVEL} and a new level is written only once the smooth value is {@link #HYSTERESIS}
 * past the one shown, so it never chatters between two neighbours.
 * <li>A level the car reports that is not the one last written means the driver turned it by hand: automatic stops for the rest of the drive.
 * </ul>
 */
public final class HudAuto {
    public static final int LEVEL_MIN = 1, LEVEL_MAX = 11;
    public static final double SUN_DARK_DEG = -12, SUN_BRIGHT_DEG = 6;
    /** At night the sun leaves this much of the range to the car's sensor. */
    public static final double NIGHT_CEILING = 0.25;
    public static final long RAMP_MS_PER_LEVEL = 20_000;
    public static final double HYSTERESIS = 0.6;

    private final int min, max;
    private double smooth = Double.NaN;
    private long lastMs = -1;
    private Integer written;
    private boolean paused;

    /** The driver's Minimum and Maximum; clamped to 1..11 and put in order. */
    public HudAuto(int minLevel, int maxLevel) {
        int a = clamp(minLevel), b = clamp(maxLevel);
        min = Math.min(a, b);
        max = Math.max(a, b);
    }

    public int min() { return min; }

    public int max() { return max; }

    /** True once the driver has changed the HUD by hand this drive. */
    public boolean paused() { return paused; }

    /** The level last written, or null. */
    public Integer written() { return written; }

    /** 0..1 from the sun's height alone, smooth between {@link #SUN_DARK_DEG} and {@link #SUN_BRIGHT_DEG}. */
    public static double sunFraction(double elevationDeg) {
        double x = (elevationDeg - SUN_DARK_DEG) / (SUN_BRIGHT_DEG - SUN_DARK_DEG);
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    /** 0..1 from the car's light level 1..5, or -1 when there is no usable reading (null, outside 1..5). */
    public static double sensorFraction(int level) {
        return level < 1 || level > 5 ? -1 : (level - 1) / 4.0;
    }

    /** The share of the range the light asks for: the sun alone, or the sensor under the sun's ceiling. */
    public static double fraction(double elevationDeg, int sensorLevel) {
        double sun = sunFraction(elevationDeg), sensor = sensorFraction(sensorLevel);
        if (sensor < 0) return sun;
        return Math.min(sensor, NIGHT_CEILING + (1 - NIGHT_CEILING) * sun);
    }

    /** The level the light asks for right now, before any smoothing (between Minimum and Maximum). */
    public double target(double elevationDeg, int sensorLevel) {
        return min + fraction(elevationDeg, sensorLevel) * (max - min);
    }

    /**
     * One look at the light. {@code carLevel} is the HUD level the car reports now (or null when it gave no answer). Returns the level to write, or
     * null when nothing should be written (no change worth making, or the driver has taken over).
     */
    public Integer tick(long nowMs, double elevationDeg, int sensorLevel, Integer carLevel) {
        if (paused) return null;
        if (written != null && carLevel != null && carLevel.intValue() != written.intValue()) { paused = true; return null; }
        double target = target(elevationDeg, sensorLevel);
        if (Double.isNaN(smooth)) smooth = carLevel != null ? clampToRange(carLevel) : target;
        else if (nowMs > lastMs) {
            double room = (nowMs - lastMs) / (double) RAMP_MS_PER_LEVEL;
            smooth += Math.max(-room, Math.min(room, target - smooth));
        }
        lastMs = nowMs;
        int wanted = (int) Math.round(smooth);
        if (written == null || Math.abs(smooth - written) >= HYSTERESIS) {
            if (written == null || wanted != written) { written = wanted; return wanted; }
        }
        return null;
    }

    /** The write of the level {@link #tick} returned failed: forget it, so the next look tries again and does not take the car's old level for the driver's hand. */
    public void rejected() { written = null; }

    private double clampToRange(int level) { return Math.max(min, Math.min(max, level)); }

    private static int clamp(int v) { return Math.max(LEVEL_MIN, Math.min(LEVEL_MAX, v)); }
}
