package com.chrisfriday.driverprofiles.profiles;

/** Immutable snapshot of the car's driving state, used by every safety rule. */
public final class CarState {
    public enum Gear { P, R, N, D }
    public enum Power { OFF, ACC, ON }

    public final Gear gear;
    public final int speedKph;
    public final Power power;
    public final boolean driverDoorOpen;
    /** True while a manual seat or mirror switch is pressed. */
    public final boolean manualSwitchInUse;
    /** Active special mode, or null. */
    public final SpecialMode mode;

    public CarState(Gear gear, int speedKph, Power power, boolean driverDoorOpen,
                    boolean manualSwitchInUse, SpecialMode mode) {
        this.gear = gear;
        this.speedKph = speedKph;
        this.power = power;
        this.driverDoorOpen = driverDoorOpen;
        this.manualSwitchInUse = manualSwitchInUse;
        this.mode = mode;
    }

    public boolean isParked() { return parked(gear, speedKph); }

    /** In Park and not rolling: the only time a window that covers the screen may be up. */
    public static boolean parked(Gear gear, int speedKph) { return gear == Gear.P && speedKph == 0; }

    /** Spec 4.4: movement only in P, at 0 km/h, no manual switch in use (and the door shut). */
    public boolean movementAllowed() {
        return isParked() && !manualSwitchInUse && !driverDoorOpen;
    }

    @Override public String toString() {
        return "gear=" + gear + " speed=" + speedKph + " power=" + power + " door=" + (driverDoorOpen ? "open" : "closed")
                + " manual=" + manualSwitchInUse + " mode=" + (mode == null ? "none" : mode.key);
    }
}
