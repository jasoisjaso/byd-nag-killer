package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * The CarPlay check (GLOSSARY): the step of Check settings that moves CarPlay from the phone it is on to the other paired phone, asks whether
 * the car showed it, and moves it back (SPEC 9.12). The move itself is {@link CarPlayMove}; this is the sequence around it: look at the phones,
 * ask, move, ask what was seen, move back, the verdict, and what the owner is still owed while CarPlay is not where it was.
 * <p>
 * It blocks, on the thread the caller gives it. Everything the owner reads or taps goes through {@link Owner}; the car, through {@link Car}.
 * Pure Java: the panel draws, the phone and CarPlay services are behind the adapter. The log never holds a phone's name or address (phones are
 * numbered); the words come from {@link Lang}.
 */
public final class CarPlayCheck {
    /** The car for one use: the phone service and the CarPlay service, bound by {@link #connect} and let go by {@link #close}. */
    public interface Car extends CarPlayMove.Env {
        enum Open { UP, NO_PHONE_SERVICE, NO_CARPLAY }
        Open connect();
        void close();
    }

    /** What the owner can tap. The first one offered is the main one. */
    public enum Choice {
        TEST("check.test"), SKIP("check.skip"), NOT_ON_CAR("check.missing"), CLOSE("common.close"),
        LOOK_AGAIN("check.cp.again"), GO("check.cp.go"), YES("check.yes"), NO("check.no"), NEXT("check.next"), AGAIN("check.again");
        public final String key;
        Choice(String key) { this.key = key; }
    }

    /** How a run came out, for the log and for what the app remembers. */
    public enum Status {
        /** CarPlay went to the other phone, was seen, and came back. */
        VALIDATED,
        FAILED,
        /** Fewer than two phones are ready to move between. */
        NEED_TWO,
        /** The owner says the car has no CarPlay phone to move. */
        NOT_ON_CAR
    }

    public static final class Verdict {
        public final Status status;
        public final String note, phones;
        Verdict(Status status, String note, String phones) { this.status = status; this.note = note; this.phones = phones; }
    }

    /** What the panel does next. */
    public enum Exit {
        /** Carry on with the rest of the check. */
        NEXT,
        /** The owner skipped it: do not ask again in this panel. */
        SKIPPED,
        /** The owner closed the panel, or it is closing. */
        CLOSED
    }

    /** The owner of the check: the panel. Called on the thread that runs the check. */
    public interface Owner {
        /** Show a message with these choices (the first is the main one) and wait for one; null when the panel is closing. */
        Choice ask(String head, String more, Choice... options);
        /** Show a message with nothing to choose, while the check works. */
        void say(String head, String more);
        /** True once the panel wants the check to stop. */
        boolean stopped();
        /** CarPlay is about to leave its phone: remember, even if the panel closes, that the owner is owed it back. {@code head} says what. */
        void owe(String head);
        /** CarPlay is back where it was. */
        void owedPaid();
        /** A run came to this. */
        void result(Verdict v);
        /** A line in the CarPlay log. */
        void log(String line);
    }

    private final Supplier<Car> cars;
    private final Owner owner;
    private final String title = Lang.t("check.cp.title");

    public CarPlayCheck(Supplier<Car> cars, Owner owner) {
        this.cars = cars;
        this.owner = owner;
    }

    /** Ask, look, move, ask, move back, and say how it went, until the owner moves on. */
    public Exit run() {
        Choice first = owner.ask(title, Lang.t("check.cp.intro"), Choice.TEST, Choice.SKIP, Choice.NOT_ON_CAR, Choice.CLOSE);
        if (first == null || first == Choice.CLOSE) return Exit.CLOSED;
        if (first == Choice.SKIP) return Exit.SKIPPED;
        if (first == Choice.NOT_ON_CAR) {
            owner.result(new Verdict(Status.NOT_ON_CAR, "", ""));
            return Exit.NEXT;
        }
        while (true) {
            Looked looked = look();
            if (owner.stopped()) return Exit.CLOSED;
            Choice c = looked.held != null
                    ? owner.ask(title, looked.held, Choice.LOOK_AGAIN, Choice.SKIP, Choice.CLOSE)
                    : owner.ask(title, Lang.t("check.cp.move", looked.on.name, looked.to.name), Choice.GO, Choice.SKIP, Choice.CLOSE);
            if (c == null || c == Choice.CLOSE) return Exit.CLOSED;
            if (c == Choice.SKIP) return Exit.SKIPPED;
            if (c == Choice.LOOK_AGAIN) continue;
            Exit done = moveAndBack(looked.on, looked.to);
            if (done != null) return done;
        }
    }

    private static final class Looked {
        final CarPlaySwitch.Phone on, to;
        /** Why the move cannot be offered, else null. */
        final String held;
        Looked(CarPlaySwitch.Phone on, CarPlaySwitch.Phone to, String held) { this.on = on; this.to = to; this.held = held; }
        static Looked held(String why) { return new Looked(null, null, why); }
    }

    private Looked look() {
        owner.say(title, Lang.t("check.loading"));
        Car car = cars.get();
        try {
            owner.log("look: the check looks at the phones");
            Car.Open open = car.connect();
            if (open == Car.Open.NO_PHONE_SERVICE) { owner.log("look: the phone service did not answer"); return Looked.held(Lang.t("check.cp.noservice")); }
            if (open == Car.Open.NO_CARPLAY) { owner.log("look: the CarPlay service did not answer"); return Looked.held(Lang.t("check.cp.nocarplay")); }
            List<CarPlaySwitch.Phone> phones = car.phones();
            boolean answered = car.activeKnown();
            String mac = car.activeMac();
            if (phones == null || !answered) {
                owner.log("look: unknown (phones " + (phones == null ? "no answer" : phones.size()) + ", CarPlay answered " + answered + ", " + car.failure() + ")");
                return Looked.held(Lang.t("check.cp.unknown"));
            }
            owner.log("look: the car lists " + CarPlayMove.describe(phones, mac));
            CarPlaySwitch.Phone on = CarPlaySwitch.find(phones, mac), to = CarPlaySwitch.other(phones, mac);
            if (on == null) return Looked.held(Lang.t("check.cp.needon"));
            if (to == null) {
                String d = CarPlayMove.describe(phones, mac);
                owner.result(new Verdict(Status.NEED_TWO, "the car lists " + phones.size() + " phone(s)", d));
                return Looked.held(Lang.t("check.cp.needtwo", CarPlaySwitch.ready(phones), d));
            }
            return new Looked(on, to, null);
        } finally {
            car.close();
        }
    }

    /** Move to the other phone, ask what the car showed, move back. Null to look again or move on from here; else how the run ends. */
    private Exit moveAndBack(CarPlaySwitch.Phone on, CarPlaySwitch.Phone to) {
        // kept until CarPlay is back where it was: a panel closed on the way shows it first next time
        owner.owe(Lang.t("check.cp.owed", on.name));
        owner.say(title, Lang.t("check.cp.moving", to.name));
        String moveMiss = send(to);
        if (owner.stopped()) return Exit.CLOSED;
        Boolean saw = null;
        if (moveMiss == null) {
            Choice c = owner.ask(title, Lang.t("check.cp.saw", to.name), Choice.YES, Choice.NO);
            if (c == null) return Exit.CLOSED;
            saw = c == Choice.YES;
        }
        owner.say(title, Lang.t("check.cp.back", on.name));
        String backMiss = send(on);
        if (backMiss == null) owner.owedPaid();
        if (owner.stopped()) return Exit.CLOSED;

        boolean passed = moveMiss == null && Boolean.TRUE.equals(saw) && backMiss == null;
        boolean unseen = saw != null && !saw;
        String note = (moveMiss != null ? "move: " + moveMiss : unseen ? "move: the car did not show it" : "")
                + (backMiss != null ? (moveMiss != null || unseen ? "; " : "") + "back: " + backMiss : "");
        List<CarPlaySwitch.Phone> seen = Arrays.asList(on, to);
        owner.log("result: " + (passed ? "passed" : "FAILED") + (note.isEmpty() ? "" : " (" + note + ")"));
        owner.result(new Verdict(passed ? Status.VALIDATED : Status.FAILED, note,
                CarPlayMove.number(seen, on) + " to " + CarPlayMove.number(seen, to) + " and back"));
        String said = passed ? Lang.t("check.cp.passed", to.name)
                : Lang.t("check.cp.failed", moveMiss != null ? moveMiss : backMiss != null ? backMiss : Lang.t("check.cp.notshown"))
                + (backMiss != null && moveMiss != null ? "\n" + backMiss : "");
        Choice c = passed ? owner.ask(title, said, Choice.NEXT) : owner.ask(title, said, Choice.NEXT, Choice.AGAIN);
        if (c == null) return Exit.CLOSED;
        return c == Choice.AGAIN ? null : Exit.NEXT;
    }

    /** Ask for CarPlay on {@code target} and wait for it to arrive, once the rules let the request out. Null when CarPlay is there, else why not. */
    private String send(CarPlaySwitch.Phone target) {
        Car car = cars.get();
        try {
            Car.Open open = car.connect();
            if (open == Car.Open.NO_CARPLAY) return Lang.t("check.cp.nocarplay");
            if (open == Car.Open.NO_PHONE_SERVICE) return Lang.t("check.cp.noservice");
            CarPlayMove.Result r = CarPlayMove.moveTo(car, target, "send");
            switch (r.outcome) {
                case ARRIVED: return null;
                case NO_SERVICE: return Lang.t("check.cp.noservice");
                case UNKNOWN: return Lang.t("check.cp.unknown");
                case NOT_HERE: return Lang.t("check.cp.nothere", target.name);
                case REFUSED: return Lang.t("check.cp.refused", r.detail);
                case DID_NOT_ARRIVE: return Lang.t("check.cp.stayed", r.detail);
                default: return Lang.t("check.cp.stayed", "stopped");
            }
        } finally {
            car.close();
        }
    }
}
