package com.chrisfriday.driverprofiles.profiles;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * "Your phone" (SPEC 9.12) when a profile loads: ask the car to prefer and connect the profile's phone, then, if CarPlay has been proven to move on this
 * car, have CarPlay follow it ({@link CarPlayFollow}). The favourite and connect calls do not move CarPlay, so the two are separate steps. Blocks: the
 * car's answers can take seconds, so the caller runs it off its own thread. Nothing here can fail the load: a problem is a line in the log.
 * One load's step runs at a time, and a step that has been overtaken by a newer choice leaves off, so two loads never pull CarPlay between two phones.
 * A move already under way is finished first: leaving it half done would leave no phone on CarPlay.
 * Pure Java: the car is behind {@link Car}.
 */
public final class PhoneOnLoad {
    /** What the car said to "prefer and connect this phone". */
    public static final class Answer {
        public final boolean ok;
        public final String text;
        public Answer(boolean ok, String text) { this.ok = ok; this.text = text; }
    }

    /** The car, as far as this needs it. */
    public interface Car {
        /** Prefer and connect the phone, and drop the others when asked. Connects and disconnects its own service link. */
        Answer preferPhone(String mac, boolean dropOthers);
        /** The car's CarPlay side, opened; null when it cannot be (then {@link #whyNot} says why). Every non-null answer is closed with {@link #closeCarPlay}. */
        CarPlayFollow.Env openCarPlay();
        String whyNot();
        void closeCarPlay();
        void log(String line);
        /** The car is not parked: CarPlay is not moved to another phone while it is. */
        boolean moving();
        /** CarPlay was asked to follow and is not on the phone: tell the people in the car why. */
        void stayed(CarPlayFollow.Why why);
    }

    private PhoneOnLoad() {}

    /**
     * @param connect  the profile's "connect this phone" choice
     * @param dropOthers whether the other phones are dropped with it
     * @param carPlay  whether CarPlay should follow: the profile asks for it and the check at the car has shown it works
     * @param stillWanted false once a newer load, Guest or an Undo has taken over
     */
    public static synchronized void run(Car car, String mac, boolean connect, boolean dropOthers, boolean carPlay, BooleanSupplier stillWanted) {
        try {
            if (!stillWanted.getAsBoolean()) return;
            if (connect) {
                Answer a = car.preferPhone(mac, dropOthers);
                car.log("load: your phone (" + (a.ok ? "ok" : "FAILED") + "): " + a.text);
            }
            if (!carPlay || !stillWanted.getAsBoolean()) return;
            CarPlayFollow.Env env = car.openCarPlay();
            if (env == null) {
                car.log("load: CarPlay left alone, " + car.whyNot());
                car.stayed(CarPlayFollow.Why.NO_SERVICE);
                return;
            }
            try {
                car.log("load: following the profile's phone");
                CarPlayFollow.Result r = CarPlayFollow.run(whileWanted(env, car, stillWanted), mac);
                car.log("load: CarPlay " + r.outcome + ", " + (r.outcome == CarPlayFollow.Outcome.STOPPED && car.moving() ? "the car is moving, CarPlay left where it is" : r.text));
                if (r.why != CarPlayFollow.Why.NONE && stillWanted.getAsBoolean()) car.stayed(r.why);
            } finally { car.closeCarPlay(); }
        } catch (RuntimeException e) {
            car.log("load: your phone stopped, " + e);
        }
    }

    /** The car as it is while this load is the latest and the car is parked; after that no more requests go out and the follow stops at its next wait. */
    private static CarPlayFollow.Env whileWanted(final CarPlayFollow.Env env, final Car car, final BooleanSupplier stillWanted) {
        return new CarPlayFollow.Env() {
            @Override public List<CarPlaySwitch.Phone> phones() { return env.phones(); }
            @Override public boolean activeKnown() { return env.activeKnown(); }
            @Override public String activeMac() { return env.activeMac(); }
            @Override public boolean send(CarPlaySwitch.Phone phone) { return stillWanted.getAsBoolean() && !car.moving() && env.send(phone); }
            @Override public boolean sleep(long ms) { return env.sleep(ms) && stillWanted.getAsBoolean() && !car.moving(); }
        };
    }
}
