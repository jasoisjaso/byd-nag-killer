package com.chrisfriday.driverprofiles.profiles;

import java.util.Collections;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * {@link HudAutoTick}'s world for the app: the owner's choice from {@link AppSettings}, whether the car is on, the HUD's own capability
 * for its level, the light sensor, and the clocks. No Android: the car is a {@link BooleanSupplier} and a capability, the sensor a function that
 * answers the car's text or null, the monotonic clock the service's. What this decides itself: the sensor's text becomes a level 1..5 (no text or
 * a number nobody understands is 0, no usable reading), the HUD level is the number the car's HUD reads for {@code brightness} (null when the
 * read fails or has none), a write sends that one field, and with no position yet the place is guessed from the time zone.
 */
public final class HudAutoPort implements HudAutoTick.Port {
    private final AppSettings settings;
    private final BooleanSupplier carOn;
    private final Supplier<CarBackend.Capability> hud;
    private final Supplier<String> light;
    private final LongSupplier uptimeMs;
    private final Consumer<String> log;

    public HudAutoPort(AppSettings settings, BooleanSupplier carOn, Supplier<CarBackend.Capability> hud, Supplier<String> light, LongSupplier uptimeMs, Consumer<String> log) {
        this.settings = settings;
        this.carOn = carOn;
        this.hud = hud;
        this.light = light;
        this.uptimeMs = uptimeMs;
        this.log = log;
    }

    @Override public boolean enabled() { return settings.hudAuto(); }

    @Override public int minimum() { return settings.hudAutoMinimum(); }

    @Override public int maximum() { return settings.hudAutoMaximum(); }

    @Override public int generation() { return settings.hudAutoGeneration(); }

    @Override public boolean carOn() { return carOn.getAsBoolean(); }

    @Override public long wallMs() { return System.currentTimeMillis(); }

    @Override public long uptimeMs() { return uptimeMs.getAsLong(); }

    /** No position yet: the time zone's longitude and hemisphere (the car's GPS is a later step). */
    @Override public double[] place() {
        TimeZone tz = TimeZone.getDefault();
        return SunPosition.approximate(tz.getID(), tz.getRawOffset() / 60000);
    }

    @Override public int sensorLevel() {
        try {
            String v = light.get();
            return v == null ? 0 : (int) Math.round(Double.parseDouble(v));
        } catch (NumberFormatException e) { return 0; }
    }

    @Override public Integer hudLevel() {
        try {
            Object v = hud.get().read().get(HudAutoBrightness.BRIGHTNESS);
            return v instanceof Number ? ((Number) v).intValue() : null;
        } catch (CarBackend.CarException e) { return null; }
    }

    @Override public void writeLevel(int level) throws CarBackend.CarException {
        hud.get().write(Collections.<String, Object>singletonMap(HudAutoBrightness.BRIGHTNESS, level));
    }

    @Override public void log(String line) { log.accept(line); }
}
