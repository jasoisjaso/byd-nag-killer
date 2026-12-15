package com.chrisfriday.driverprofiles.profiles;

/**
 * The Atto 3 Evo's gear, speed and power, from the numbers its bydauto devices answer with, and the events a change between two readings is.
 * ASSUMED-ENUM until a real car reports: the constants are the framework's own (BYDAutoGearboxDevice: P 1, R 2, N 3, D 4, M 5, S 6, where M and S count
 * as D; BYDAutoBodyworkDevice power level: OFF 0, ACC 1, ON 2, OK 3, FAKE_OK 4, where OK and FAKE_OK are ready-to-drive and count as ON; speed in km/h,
 * and a failure value of about -2.1e9). No Android in it, so it is tested on the Mac; EvoCarBackend does the device calls and the polling.
 *
 * THE INTERFACE: {@link #decode} and {@link #events}.
 */
public final class EvoTelemetry {
    private EvoTelemetry() {}

    /** The fastest reading believed; above it, or below zero, the car's answer is a failure value and not a speed. */
    public static final double MAX_SPEED_KPH = 400;

    /** The state those three answers describe, or null when the gear answer is not one of the six (the car is not answering). The driver's door is not read: closed. */
    public static CarState decode(int gearRaw, double speedKph, int powerLevel) {
        if (gearRaw < 1 || gearRaw > 6) return null;
        CarState.Gear gear = gearRaw == 1 ? CarState.Gear.P : gearRaw == 2 ? CarState.Gear.R : gearRaw == 3 ? CarState.Gear.N : CarState.Gear.D;
        int kph = speedKph < 0 || speedKph > MAX_SPEED_KPH ? 0 : (int) Math.round(speedKph);
        CarState.Power power = powerLevel == 1 ? CarState.Power.ACC : (powerLevel == 2 || powerLevel == 3 || powerLevel == 4) ? CarState.Power.ON : CarState.Power.OFF;
        return new CarState(gear, kph, power, false, false, null);
    }

    /** Tells each listener what changed from {@code was} to {@code now}: the power, and the gear or the speed. Nothing when there is no earlier reading. */
    public static void events(CarState was, CarState now, Iterable<? extends CarBackend.CarListener> listeners) {
        if (was == null || now == null) return;
        if (now.power != was.power) for (CarBackend.CarListener l : listeners) l.onPower(now.power);
        if (now.gear != was.gear || now.speedKph != was.speedKph) for (CarBackend.CarListener l : listeners) l.onGear(now.gear, now.speedKph);
    }
}
