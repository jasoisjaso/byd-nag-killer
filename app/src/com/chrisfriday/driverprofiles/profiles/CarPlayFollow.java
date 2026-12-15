package com.chrisfriday.driverprofiles.profiles;

import java.util.List;

/**
 * CarPlay following the loaded profile's phone (SPEC 9.12), once Check settings has shown the move works on this car. It waits for the phone to be
 * connected, asks the car to move CarPlay only when {@link CarPlaySwitch} lets the request out, asks once more if CarPlay was still starting, and
 * otherwise leaves CarPlay alone. Pure Java: the car is behind {@link Env}.
 */
public final class CarPlayFollow {
    /** The car, as far as this needs it. Calls block; {@code sleep} returns false when the thread is told to stop. */
    public interface Env {
        /** The phones the car lists; null when it did not answer. */
        List<CarPlaySwitch.Phone> phones();
        /** Whether the car said which phone is on wireless CarPlay, and its address (null for none). */
        boolean activeKnown();
        String activeMac();
        /** Ask the car to move CarPlay to this phone. False when the request could not be made. */
        boolean send(CarPlaySwitch.Phone phone);
        boolean sleep(long ms);
    }

    public enum Outcome { ALREADY_THERE, MOVED, LEFT_ALONE, DID_NOT_ARRIVE, STOPPED }

    /** Why CarPlay is not on the phone, as last seen; NONE when it is, or the follow was stopped. {@code text} is for the log. */
    public enum Why {
        NONE(""),
        NO_SERVICE("the car's CarPlay service could not be opened"),
        NO_PHONES("the car did not list its phones"),
        ACTIVE_UNKNOWN("the car did not say which phone is on CarPlay"),
        NOT_LISTED("the car does not list that phone"),
        NOT_READY("the phone was not connected for wireless CarPlay"),
        REFUSED("the car did not take the request"),
        NOT_ARRIVED("the car took the request, but CarPlay did not switch");

        public final String text;
        Why(String text) { this.text = text; }
    }

    public static final class Result {
        public final Outcome outcome;
        public final Why why;
        public final String text;
        Result(Outcome o, Why why, String text) { this.outcome = o; this.why = why; this.text = text; }
    }

    /** One look every 2 seconds, up to 4 minutes: a phone that comes into the car after it was switched on can take a couple of minutes to connect. A second request only if CarPlay has not arrived 30 seconds after the first. */
    static final long STEP_MS = 2000;
    static final int STEPS = 120, RETRY_AFTER = 15;

    private CarPlayFollow() {}

    public static Result run(Env env, String mac) {
        int sends = 0, sentAt = 0;
        boolean refused = false;
        Why why = Why.NO_PHONES;
        for (int i = 0; i < STEPS; i++) {
            List<CarPlaySwitch.Phone> phones = env.phones();
            if (phones == null) why = Why.NO_PHONES;
            else {
                CarPlaySwitch.Step step = CarPlaySwitch.decide(phones, mac, env.activeKnown(), env.activeMac());
                if (step == CarPlaySwitch.Step.ALREADY_ON)
                    return sends == 0 ? new Result(Outcome.ALREADY_THERE, Why.NONE, "CarPlay is on this phone already") : new Result(Outcome.MOVED, Why.NONE, "CarPlay moved to this phone");
                if (step == CarPlaySwitch.Step.UNKNOWN) why = Why.ACTIVE_UNKNOWN;
                else if (step == CarPlaySwitch.Step.NOT_HERE) why = CarPlaySwitch.find(phones, mac) == null ? Why.NOT_LISTED : Why.NOT_READY;
                else if (sends == 0 || sends == 1 && i - sentAt >= RETRY_AFTER) {
                    if (env.send(CarPlaySwitch.find(phones, mac))) { sends++; sentAt = i; }
                    else refused = true;
                }
            }
            if (!env.sleep(STEP_MS)) return new Result(Outcome.STOPPED, Why.NONE, "stopped");
        }
        if (sends > 0) return new Result(Outcome.DID_NOT_ARRIVE, Why.NOT_ARRIVED, "asked " + sends + " time" + (sends == 1 ? "" : "s") + ", but CarPlay did not arrive");
        if (refused) why = Why.REFUSED;
        return new Result(Outcome.LEFT_ALONE, why, "CarPlay was left alone: " + why.text);
    }
}
