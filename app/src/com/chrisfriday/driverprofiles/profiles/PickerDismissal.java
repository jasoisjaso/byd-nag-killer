package com.chrisfriday.driverprofiles.profiles;

import java.util.function.Consumer;

/**
 * When a picker or bubble must go away: the car leaves Park, switches off, or enters a special mode. The floating window, the loaded bubble and the check panel listen through this, so the rule is written once. The reason given is the word the log and the DUMP show. Calls come from
 * the car's thread: the Consumer is where the screen moves to its own.
 *
 *
 * THE INTERFACE: the constructor, and register it as a {@link CarBackend.CarListener}.
 */
public final class PickerDismissal implements CarBackend.CarListener {
    private final Consumer<String> dismiss;

    public PickerDismissal(Consumer<String> dismiss) { this.dismiss = dismiss; }

    @Override public void onGear(CarState.Gear g, int kph) { if (!CarState.parked(g, kph)) dismiss.accept("left Park"); }
    @Override public void onPower(CarState.Power p) { if (p == CarState.Power.OFF) dismiss.accept("car off"); }
    @Override public void onSpecialMode(SpecialMode m, boolean on) { if (on) dismiss.accept("special mode"); }
}
