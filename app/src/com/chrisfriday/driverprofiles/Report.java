package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.AlertRound;
import com.chrisfriday.driverprofiles.profiles.Alerts;
import com.chrisfriday.driverprofiles.profiles.Lang;

import java.util.List;

/**
 * Words for what a switch-off did, shared by the app screen.
 * Pure Java so test/run.sh checks it on the Mac.
 */
final class Report {
    static final String SWITCHED_OFF = "switched off", ALREADY_OFF = "already off",
            STILL_ON = "still on", SWITCHED_ON = "switched on", ALREADY_ON = "already on",
            STILL_OFF = "still off", NO_ANSWER = "no answer";

    /** Card verdicts. The worst one in the set wins: still on, then no answer. */
    static final int NOTHING = 0, ALL_OFF = 1, UNKNOWN = 2, FAILED = 3;

    private Report() {
    }

    /** The outcome as the driver reads it, in the language in use. The constants above are identities for the logic, never shown. */
    static String word(String outcome) {
        switch (outcome) {
            case SWITCHED_OFF: return Lang.t("report.out.switchedoff");
            case ALREADY_OFF: return Lang.t("report.out.alreadyoff");
            case STILL_ON: return Lang.t("report.out.stillon");
            case SWITCHED_ON: return Lang.t("report.out.switchedon");
            case ALREADY_ON: return Lang.t("report.out.alreadyon");
            case STILL_OFF: return Lang.t("report.out.stilloff");
            default: return Lang.t("report.out.noanswer");
        }
    }

    /** One alert's result. States: 1 on, 0 off, -1 unknown. kill = we asked for off. */
    static String outcome(int before, int after, boolean kill) {
        int want = kill ? 0 : 1;
        if (after == want) {
            if (before == want) return kill ? ALREADY_OFF : ALREADY_ON;
            return kill ? SWITCHED_OFF : SWITCHED_ON;
        }
        if (after < 0) return NO_ANSWER;
        return kill ? STILL_ON : STILL_OFF;
    }

    /** What the app screen says after an Alert round: "Name word · Name word", or that there was nothing to do. */
    static String summary(List<AlertRound.Outcome> outcomes, boolean kill) {
        if (outcomes.isEmpty()) return Lang.t("service.nothing");
        StringBuilder sum = new StringBuilder();
        for (AlertRound.Outcome o : outcomes) {
            if (sum.length() > 0) sum.append(" · ");
            sum.append(Alerts.label(o.alert)).append(" ").append(word(outcome(o.before, o.after, kill)));
        }
        return sum.toString();
    }

    static boolean isOff(String outcome) {
        return SWITCHED_OFF.equals(outcome) || ALREADY_OFF.equals(outcome);
    }

    static int verdict(List<String> outcomes) {
        if (outcomes.isEmpty()) return NOTHING;
        int v = ALL_OFF;
        for (String o : outcomes) {
            if (STILL_ON.equals(o)) return FAILED;
            if (NO_ANSWER.equals(o)) v = UNKNOWN;
        }
        return v;
    }

    /** Card header: one or two words, read at a glance. */
    static String header(int verdict) {
        switch (verdict) {
            case ALL_OFF: return Lang.t("report.head.alloff");
            case UNKNOWN: return Lang.t("report.head.unknown");
            case FAILED: return Lang.t("report.head.failed");
            default: return Lang.t("report.head.nothing");
        }
    }
}
