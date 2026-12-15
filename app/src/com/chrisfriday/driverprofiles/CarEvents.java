package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend.CarListener;
import com.chrisfriday.driverprofiles.profiles.CarState;

import java.util.List;

/**
 * Turns the car readings the service already polls (CarReading: gear, speed, power level, door lock) into the events the profile logic
 * listens for (spec 4.2). The real car backend has no subscription to the car's own change events, so a change between two readings is
 * the event. Pure Java, tested on the Mac (CarEventsTest).
 */
final class CarEvents {
    private CarEvents() { }

    /** Which readings count as "no reading yet" for the first comparison: no events are emitted from the first reading. */
    static void diff(CarReading prev, CarReading cur, List<CarListener> out, boolean driverRight) {
        if (prev == null || cur == null) return;
        if (cur.power != -1 && prev.power != -1 && cur.power != prev.power) {
            CarState.Power p = cur.power == 3 ? CarState.Power.ON : cur.power == 2 ? CarState.Power.ACC : CarState.Power.OFF;
            for (CarListener l : out) l.onPower(p);
        }
        boolean gearChanged = cur.gear > 0 && prev.gear > 0 && cur.gear != prev.gear;
        boolean wasStill = prev.speed != prev.speed || prev.speed < 1, isStill = cur.speed != cur.speed || cur.speed < 1;   // NaN counts as still
        if (gearChanged || (wasStill != isStill && cur.gear > 0)) {
            CarState.Gear g = gear(cur.gear);
            int kph = cur.speed != cur.speed ? 0 : Math.round(cur.speed);
            for (CarListener l : out) l.onGear(g, kph);
        }
        int pd = driverRight ? prev.doorRF : prev.doorLF, cd = driverRight ? cur.doorRF : cur.doorLF;
        if (pd != -1 && cd != -1 && pd != cd) for (CarListener l : out) l.onDriverDoor(cd == 1);
        if (prev.lock == 2 && cur.lock == 1) for (CarListener l : out) l.onUnlock("unknown", null);
    }

    /** The adapter's raw door state to CarReading's: raw 2 = open, 1 = closed, 0 = unknown (BodyworkManagerImpl.getDoorState maps 1 -> closed, 2 -> open, 0 -> -1). */
    static int doorFromRaw(int raw) { return raw == 2 ? 1 : raw == 1 ? 0 : -1; }

    /** A reading older than this is not trusted (the service polls every 10 to 60 s; if it has stopped, the car may be doing anything). */
    static final long MAX_READING_AGE_MS = 150_000;

    /**
     * The car's state from the latest reading, never more optimistic than the evidence:
     *  - no reading, or one older than MAX_READING_AGE_MS: not parked (gear N, rolling), so no seat or mirror movement is allowed;
     *  - unknown gear: not parked; unknown speed counts as still only when the gear says P;
     *  - unknown power: ON (the car answered, so it is awake), as before;
     *  - unknown door: closed (the reading may not exist on this car; blocking movement for ever would be worse).
     */
    static CarState stateOf(CarReading r, long now, boolean driverRight) {
        if (r == null || now - r.wall > MAX_READING_AGE_MS || now < r.wall - 5_000)
            return new CarState(CarState.Gear.N, 1, CarState.Power.OFF, false, false, null);
        boolean parked = r.gear == CarReading.GEAR_P && !(r.speed == r.speed && r.speed >= 1);
        int kph = r.speed != r.speed ? 0 : Math.round(r.speed);
        CarState.Power power = r.power == 1 ? CarState.Power.OFF : r.power == 2 ? CarState.Power.ACC : CarState.Power.ON;
        boolean door = (driverRight ? r.doorRF : r.doorLF) == 1;
        return new CarState(parked ? CarState.Gear.P : CarState.Gear.D, parked ? 0 : Math.max(kph, 1), power, door, false, null);
    }

    /** BYDAutoGearboxDevice.GEARBOX_AUTO_MODE_*: P 1, R 2, N 3, D 4 (M 5 and S 6 are drive modes). */
    static CarState.Gear gear(int raw) {
        return raw == 1 ? CarState.Gear.P : raw == 2 ? CarState.Gear.R : raw == 3 ? CarState.Gear.N : CarState.Gear.D;
    }
}
