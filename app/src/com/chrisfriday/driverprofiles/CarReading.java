package com.chrisfriday.driverprofiles;

/**
 * What the app reads from the car while it runs: gear and speed, so it knows whether the car is parked
 * before it changes anything (spec 4.4). NaN / -1 = the car didn't give a usable value.
 * Pure Java, tested on the Mac.
 */
final class CarReading {
    static final int GEAR_P = 1;

    /** Raw body getPowerLevel: 1 off, 2 ACC, 3 on (AdasClient notes; BodyworkManagerImpl maps them to 0/1/2). -1 unknown. */
    int power = -1;
    /** Raw cabin getDoorLockStatusAreaLeftFront: 2 locked, 1 unlocked (BydMyCar reads a door that way). -1 unknown. One door stands for the
     *  car: the others move together on the central lock. Unverified on a real car. */
    int lock = -1;

    /** Body getDoorStateLeftFront / RightFront decoded by CarEvents.doorFromRaw (the adapter says 2 open, 1 closed, 0 unknown): here 1 open, 0 closed. -1 unknown. Which of the two is the
     *  driver's depends on the driving side, so both are kept. Unverified on a real car. */
    int doorLF = -1, doorRF = -1;
    /** Raw body getMainSaveOrRecoverState (BYD's getSeatPositionSetInfo treats 1..7 as "a memory position", 0 none). Logged only: whether a value means
     *  saved or recalled, and which slot, is NOT known, so it is not turned into an event. -1 unknown. */
    int memSlot = -1;

    long wall;
    float speed = Float.NaN;
    int gear = -1;

    /** BYD uses all-ones values (300+, 2047, ...) for "no data". */
    static float speed(float v) {
        return v >= 0 && v < 300 ? v : Float.NaN;
    }

    /** The power level of a raw reading: 1 off, 2 ACC, 3 on; anything else is unknown (-1). */
    static int power(int raw) { return raw >= 1 && raw <= 3 ? raw : -1; }

    /** The lock state of a raw reading: 1 unlocked, 2 locked; anything else is unknown (-1). */
    static int lock(int raw) { return raw == 1 || raw == 2 ? raw : -1; }
}
