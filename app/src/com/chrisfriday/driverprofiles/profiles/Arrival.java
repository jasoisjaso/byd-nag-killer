package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;

/**
 * An Arrival: the moment the car comes on. The app does not try to tell who is driving: it puts the floating picker up
 * and the driver taps their name (or opens the app and picks there). Pure Java: the caller supplies the clock and the
 * car state in {@link Facts}, and carries out the {@link Decision}. Every method is synchronized, so one decision reads
 * one snapshot of the state.
 */
public final class Arrival {
    public enum Kind {
        /** Put the floating picker up; nothing is loaded until someone taps. */
        SHOW_PICKER,
        /** Do nothing; {@link Decision#summary} says why. */
        SKIP
    }

    public static final class Decision {
        public final Kind kind;
        /** For SHOW_PICKER: the driver loaded last, who gets the highlight; null when nobody has been loaded. */
        public final String preselectId;
        /** What was decided, as logged ("start-up: ..."). */
        public final String decided;
        /** The car is on and the picker was put up: the last switch-off needs no further asking. */
        public boolean answersSwitchOn() { return answersSwitchOn; }
        private boolean answersSwitchOn;
        /** What the last start-up decided, for DUMP. */
        public final String summary;

        private Decision(Kind kind, String preselectId, String decided) {
            this.kind = kind; this.preselectId = preselectId; this.decided = decided; this.summary = decided;
        }
    }

    /** What the caller knows at the moment of deciding. */
    public static final class Facts {
        public final CarState state;
        /** The floating picker can be shown (the app may draw over other apps). */
        public final boolean floating;

        public Facts(CarState state, boolean floating) { this.state = state; this.floating = floating; }
    }

    private String lastDecision = "none";

    /** What the last start-up decided, for DUMP. */
    public synchronized String lastDecision() { return lastDecision; }

    /** What to do now the car has come on. */
    public synchronized Decision decide(ProfileStore store, Facts f) throws IOException {
        Decision out;
        if (f.state.mode != null) out = new Decision(Kind.SKIP, null, "skip: " + f.state.mode.label() + " mode is on");
        else if (f.state.power == CarState.Power.OFF) out = new Decision(Kind.SKIP, null, "skip: the car is off");
        else if (!f.floating) out = new Decision(Kind.SKIP, null, "skip: the floating picker is not allowed, pick in the app");
        else if (!f.state.isParked()) out = new Decision(Kind.SKIP, null, "skip: not parked, picker not shown");
        else out = new Decision(Kind.SHOW_PICKER, store.lastUsedId(), "picker: floating, last driver highlighted");
        out.answersSwitchOn = out.kind != Kind.SKIP;
        lastDecision = out.summary;
        return out;
    }
}
