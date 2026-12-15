package com.chrisfriday.driverprofiles.profiles;

import java.util.List;

/**
 * Moving wireless CarPlay to a phone, as the car wants it done (SPEC 9.12): the phone that is on CarPlay is let go first (the car's CarPlay keeps one
 * device), CarPlay is given time to be idle, the new phone is asked for, and then, for {@link #moveTo}, the wait for CarPlay to arrive. The request
 * only goes out when {@link CarPlaySwitch} allows it. Both the profile load ({@link CarPlayFollow}) and the check panel move CarPlay through here, so
 * what the car taught us lives in one place. Pure Java: the car is behind {@link Env}. The log never holds a phone's name or address: phones are numbered.
 */
public final class CarPlayMove {
    /** The car, as far as moving needs it. Calls block; {@code sleep} returns false when the thread is told to stop. */
    public interface Env extends CarPlayFollow.Env {
        /** Ask the car to let this phone go from CarPlay. False when the request was refused. */
        boolean letGo(CarPlaySwitch.Phone phone);
        /** Ask the car for CarPlay on this phone. False when the car refused. */
        boolean connect(CarPlaySwitch.Phone phone);
        /** Why the car's last request failed, for the log and the message; may be null. */
        String failure();
        /** A line in the CarPlay log. */
        void log(String line);
    }

    public enum Outcome {
        /** CarPlay is on the phone. */
        ARRIVED,
        /** The car's phone service gave no list. */
        NO_SERVICE,
        /** The car did not say which phone is on CarPlay: nothing was asked. */
        UNKNOWN,
        /** The phone is not connected and ready: nothing was asked. */
        NOT_HERE,
        /** The car did not take the request; {@link Result#detail} is its reason. */
        REFUSED,
        /** Asked, but CarPlay did not come; {@link Result#detail} says what became of it. */
        DID_NOT_ARRIVE,
        /** The thread was told to stop. */
        STOPPED
    }

    public static final class Result {
        public final Outcome outcome;
        public final String detail;
        Result(Outcome o, String detail) { this.outcome = o; this.detail = detail; }
    }

    /** Up to 20 s for CarPlay to be idle after the phone on it was let go. */
    static final int IDLE_SECONDS = 20;
    /** Up to 60 s (CarPlay starts its own link, so it can take most of a minute) for CarPlay to arrive. */
    static final long ARRIVE_STEP_MS = 1500;
    static final int ARRIVE_STEPS = 40;

    private CarPlayMove() {}

    /** "phone 1", "phone 2" in the order the car lists them. */
    public static String number(List<CarPlaySwitch.Phone> phones, CarPlaySwitch.Phone p) { return "phone " + (phones.indexOf(p) + 1); }

    /** Every phone the car lists, numbered, with the one on CarPlay marked. */
    public static String describe(List<CarPlaySwitch.Phone> phones, String activeMac) {
        StringBuilder d = new StringBuilder();
        for (CarPlaySwitch.Phone p : phones) {
            if (d.length() > 0) d.append("; ");
            d.append(number(phones, p)).append(p.is(activeMac) ? " (on CarPlay)" : "").append(": connected ").append(p.connected ? "yes" : "no")
                    .append(", wireless ").append(p.wireless ? "yes" : "no");
        }
        return d.toString();
    }

    /**
     * Let go of the phone on CarPlay, wait for CarPlay to be idle, then ask for {@code phone}. Null when the car took the request; REFUSED when it
     * did not, STOPPED when the thread was told to stop on the way. Does not wait for CarPlay to arrive and does not check the rules: see {@link #moveTo}.
     */
    public static Outcome letGoAndConnect(Env env, CarPlaySwitch.Phone phone, String prefix) {
        List<CarPlaySwitch.Phone> phones = env.phones();
        boolean known = env.activeKnown();
        String activeMac = env.activeMac();
        CarPlaySwitch.Phone cur = phones == null || !known || activeMac == null ? null : CarPlaySwitch.find(phones, activeMac);
        env.log(prefix + ": asking for the phone; another phone is on CarPlay: " + (cur != null));
        if (cur != null) {
            boolean let = env.letGo(cur);
            env.log(prefix + ": disconnectCarPlay " + (let ? "taken by the car" : "REFUSED: " + env.failure()));
            for (int i = 0; let && i < IDLE_SECONDS; i++) {
                if (!env.sleep(1000)) return Outcome.STOPPED;
                if (env.activeKnown() && env.activeMac() == null) { env.log(prefix + ": CarPlay idle after " + (i + 1) + " s"); break; }
            }
        }
        boolean sent = env.connect(phone);
        env.log(prefix + ": connectCarPlay " + (sent ? "taken by the car" : "REFUSED: " + env.failure()));
        return sent ? null : Outcome.REFUSED;
    }

    /** Move CarPlay to {@code target} and wait for it to arrive, asking only once the rules let the request out. Blocks. */
    public static Result moveTo(Env env, CarPlaySwitch.Phone target, String prefix) {
        List<CarPlaySwitch.Phone> phones = env.phones();
        if (phones == null) return new Result(Outcome.NO_SERVICE, "");
        boolean known = env.activeKnown();
        String activeMac = env.activeMac();
        CarPlaySwitch.Step step = CarPlaySwitch.decide(phones, target.mac, known, activeMac);
        CarPlaySwitch.Phone listed = CarPlaySwitch.find(phones, target.mac);
        env.log(prefix + ": wanted " + number(phones, listed == null ? target : listed) + ", step " + step + ", the car lists " + describe(phones, activeMac));
        if (step == CarPlaySwitch.Step.UNKNOWN) return new Result(Outcome.UNKNOWN, "");
        if (step == CarPlaySwitch.Step.NOT_HERE) return new Result(Outcome.NOT_HERE, "");
        if (step == CarPlaySwitch.Step.GO) {
            Outcome sent = letGoAndConnect(env, listed, prefix);
            if (sent == Outcome.STOPPED) return new Result(sent, "");
            if (sent != null) return new Result(sent, String.valueOf(env.failure()));
        }
        String miss = "", lastSaid = null;
        for (int i = 0; i < ARRIVE_STEPS; i++) {
            if (!env.sleep(ARRIVE_STEP_MS)) return new Result(Outcome.STOPPED, "");
            boolean answered = env.activeKnown();
            String mac = env.activeMac();
            miss = answered ? CarPlaySwitch.miss(target.mac, mac) : "CarPlay did not answer";
            List<CarPlaySwitch.Phone> now = env.phones();
            String on = !answered ? "CarPlay did not answer (" + env.failure() + ")"
                    : "on CarPlay: " + (mac == null ? "none" : now == null || CarPlaySwitch.find(now, mac) == null ? "an unlisted phone" : number(now, CarPlaySwitch.find(now, mac)));
            String said = on + (now == null ? "; no list" : "; the car lists " + describe(now, mac));
            if (!said.equals(lastSaid)) { env.log("wait " + (i + 1) * 1.5 + " s: " + said); lastSaid = said; }
            if (miss == null) { env.log(prefix + ": CarPlay arrived"); return new Result(Outcome.ARRIVED, ""); }
        }
        String detail = miss.isEmpty() ? "no answer" : miss;
        env.log(prefix + ": CarPlay did not arrive: " + detail);
        return new Result(Outcome.DID_NOT_ARRIVE, detail);
    }
}
