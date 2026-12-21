package au.jaso.naglab;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sealion 5 / D50F test (discussion #63): which switches the test may touch, what their raw values
 * mean, and when a write is allowed. Pure Java, no Android: unit-tested on the Mac (D50fPlanTest).
 *
 * Every number here comes from a car:
 *  - DMS master + fatigue + distraction: the Seal D50F (same head unit, OverDrive #1252, proven off)
 *    and kosmos5457's Sealion 5 report DV8244, whose reads matched his screen (0 / 1 / 1 = all on).
 *  - Child presence: reads 1 = on on his car (screen said On). Off/Delay values and the write value
 *    are from a Seal U DM-i, never seen on a D50F: the switch test must show them on his car first.
 *  - Emergency lane keeping: never read on his car yet (SecurityException in DV8244). The write
 *    value 1 = off is a convention from other BYDs. The switch test must show it first.
 *
 * Ids are never numbers in here: they are looked up by NAME from the car's own BYDAutoFeatureIds.
 */
final class D50fPlan {
    private D50fPlan() {
    }

    /** BYD's "no value" answers: no reading, not fitted, command failed, invalid, wrong type. */
    static final int NONE = 65535, NOT_FITTED = -10011, WRONG_TYPE = -10013, FAILED = -2147482648,
            INVALID = -999999999;
    /** Our own "couldn't read": the call threw or there was no answer. */
    static final int UNREAD = Integer.MIN_VALUE;

    /** A reading the car really gave (not a sentinel, not our own failure). */
    static boolean real(int v) {
        return v != UNREAD && v != NONE && v != NOT_FITTED && v != WRONG_TYPE && v != FAILED && v != INVALID
                && v >= 0 && v < 1000;
    }

    /** One switch on the car's screen. */
    static final class Sw {
        final String key, label, group, status, set;
        /** Readings that mean "on" (proven), the reading that means off, the value written for off.
         *  onReads empty = not known yet: the switch test has to show it on this car. */
        final int[] onReads;
        final int offRead, offWrite;
        /** Must the switch test have seen this switch change on this car before a write? */
        final boolean needsWatch;
        /** Where the values come from. */
        final String source;

        Sw(String key, String label, String group, String status, String set, int[] onReads, int offRead,
           int offWrite, boolean needsWatch, String source) {
            this.key = key;
            this.label = label;
            this.group = group;
            this.status = status;
            this.set = set;
            this.onReads = onReads;
            this.offRead = offRead;
            this.offWrite = offWrite;
            this.needsWatch = needsWatch;
            this.source = source;
        }

        boolean isOn(int v) {
            for (int o : onReads) if (o == v) return true;
            return false;
        }

        /** Off as the car reads it. The DMS master reads 2 after the write of 3 (and 3 on some). */
        boolean isOff(int v) {
            return v == offRead || ("dms".equals(key) && v == 3);
        }
    }

    static final Sw FATIGUE = new Sw("fatigue", "Fatigue Driving Warning", "Setting",
            "SETTING_FATIGUE_RELIEF_SWITCH_S", "SETTING_FATIGUE_RELIEF_SWITCH_S_SET",
            new int[]{1}, 2, 2, false, "Seal D50F (proven off), Sealion 5 read 1 = on (DV8244)");
    static final Sw DISTRACTION = new Sw("distraction", "Distraction Driving Warning", "Setting",
            "SETTING_DISTRACTION_SWITCH_S", "SETTING_DISTRACTION_SWITCH_S_SET",
            new int[]{1}, 2, 2, false, "Seal D50F (proven off), Sealion 5 read 1 = on (DV8244)");
    static final Sw DMS = new Sw("dms", "Driver Monitoring System", "Setting",
            "SETTING_DMS_CONFIG_MODE", "SETTING_DMS_CONFIG_MODE_SET",
            new int[]{0, 1}, 2, 3, false, "Seal D50F (proven off: write 3, reads 2), Sealion 5 read 0 = on (DV8244)");
    static final Sw CPD = new Sw("cpd", "Child Presence Detection", "Setting",
            "SETTING_CPD_SWITCH_STATE", "SETTING_CPD_SWITCH_SET",
            new int[]{1}, 2, 2, true, "Sealion 5 read 1 = On (DV8244); off 2 / delay 3 / write 2 only seen on a Seal U DM-i");
    static final Sw ELKA = new Sw("elka", "Emergency Lane Keeping Assist", "Adas",
            "ADAS_ELKA_SWITCH_STATE", "ADAS_ELKA_SWITCH_SET",
            new int[]{}, -1, 1, true, "never read on a D50F yet; write 1 = off is the convention on other BYDs");

    /** The order the DMS ones go in (sub-switches first, then the master, as BYD's own page does). */
    static final Sw[] DMS_SET = {FATIGUE, DISTRACTION, DMS};
    static final Sw[] ALL = {FATIGUE, DISTRACTION, DMS, CPD, ELKA};

    /** Gates the test reads before it writes anything. */
    static final String DMS_PRESENT = "SETTING_DMS_STUDY_CONFIG";   // 1 = car has a DMS
    static final String CPD_FITTED = "SETTING_CPD_CONFIG";          // 1 = CPD fitted

    static Sw byKey(String key) {
        for (Sw s : ALL) if (s.key.equals(key)) return s;
        return null;
    }

    /** The only "group.NAME = value" writes the shell helper will make. Anything else is refused. */
    static boolean shellWriteAllowed(String group, String name, int value) {
        for (Sw s : ALL) {
            if (!s.group.equals(group) || !s.set.equals(name)) continue;
            // the off value, or the on value of the two warnings (put back)
            if (value == s.offWrite) return true;
            if ((s == FATIGUE || s == DISTRACTION) && value == 1) return true;
        }
        return false;
    }

    /** Motion gate: parked = gear P (1) or a speed reading of 3 km/h or less. Unknown both = not known. */
    static final int GEAR_P = 1;

    /** "parked", "moving ..." or "unknown". */
    static String motion(int gear, double speedKmh) {
        boolean gearKnown = gear >= 1 && gear <= 10;
        boolean speedKnown = !Double.isNaN(speedKmh) && speedKmh >= 0 && speedKmh < 400;
        if (speedKnown && speedKmh > 3) return String.format(Locale.US, "moving (%.0f km/h)", speedKmh);
        if (gearKnown && gear == GEAR_P) return "parked";
        if (speedKnown) return "parked";   // speed 0-3 and gear not P or unknown: standing still
        if (gearKnown) return "moving (gear " + gear + ", not P)";
        return "unknown";
    }

    // ---------------------------------------------------------------- switch test (watch) results

    /** One change the watch saw: when (ms since its start), which route, which id, from -> to. */
    static final class Change {
        final long ms;
        final String route, name;
        final int from, to;

        Change(long ms, String route, String name, int from, int to) {
            this.ms = ms;
            this.route = route;
            this.name = name;
            this.from = from;
            this.to = to;
        }
    }

    /** Watch log lines: "W\t<ms>\t<route>\t<group.NAME>\t<from>\t<to>". Others are skipped. */
    static List<Change> parse(String log) {
        List<Change> out = new ArrayList<>();
        if (log == null) return out;
        for (String line : log.split("\n")) {
            String[] p = line.split("\t");
            if (p.length != 6 || !"W".equals(p[0])) continue;
            try {
                out.add(new Change(Long.parseLong(p[1]), p[2], p[3], Integer.parseInt(p[4]), Integer.parseInt(p[5])));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    /** What the switch test showed for one switch on one route: its first real value ("on", as
     *  he left everything on before the test) and the first real different value ("off").
     *  Null when it never changed between two real values. */
    static int[] learned(List<Change> changes, String route, Sw s) {
        String name = s.group + "." + s.status;
        int prev = UNREAD;   // the last real value, so a "no value" blip in between doesn't count
        for (Change c : changes) {
            if (!c.route.equals(route) || !c.name.equals(name)) continue;
            if (!real(prev) && real(c.from)) prev = c.from;
            if (!real(c.to)) continue;
            if (real(prev) && c.to != prev) return new int[]{prev, c.to};
            prev = c.to;
        }
        return null;
    }

    /**
     * May the test write this switch off now? Returns null when yes, else why not (shown to him).
     * now = the switch's reading on the route that will write; dmsPresent / cpdFitted = gates;
     * learned = from the switch test (null = not seen); motion = motion() text; asked = he
     * confirmed he is parked (used only when motion is unknown).
     */
    static String whyNot(Sw s, int now, int gate, int[] learned, String motion, boolean asked) {
        if (motion.startsWith("moving")) return "the car is " + motion + ": parked only";
        if ("unknown".equals(motion) && !asked) return "the app can't tell if the car is parked";
        if (s == DMS || s == FATIGUE || s == DISTRACTION) {
            if (gate != 1) return "the car doesn't report its driver monitoring yet (" + show(gate) + ")";
        }
        if (s == CPD && gate != 1) return "the car doesn't report child presence as fitted (" + show(gate) + ")";
        if (!real(now)) return "can't read " + s.label + " (" + show(now) + ")";
        if (s.needsWatch) {
            if (learned == null) return "run the switch test first, so the app has seen " + s.label + " change on this car";
            if (now == learned[1]) return "already off (reads " + now + ")";
            if (now != learned[0]) return "reads " + now + ", not the on value " + learned[0] + " the switch test saw";
            return null;
        }
        if (s.isOff(now)) return "already off (reads " + now + ")";
        if (!s.isOn(now)) return "reads " + now + ", which isn't a known on value";
        return null;
    }

    /** Did it stick? The off reading this switch should show after the write. */
    static boolean stuck(Sw s, int read, int[] learned) {
        if (!real(read)) return false;
        if (s.needsWatch) return learned != null && read == learned[1];
        return s.isOff(read);
    }

    static String show(int v) {
        if (v == UNREAD) return "no answer";
        if (v == NONE) return "65535 = no value";
        if (v == NOT_FITTED) return "-10011 = not fitted";
        if (v == FAILED) return "command failed";
        if (v == INVALID) return "invalid";
        return String.valueOf(v);
    }

    /** Per id: its changes in order, "t+12s 1->2 (app)", for the report. */
    static Map<String, List<String>> timeline(List<Change> changes) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (Change c : changes) {
            List<String> l = m.get(c.name);
            if (l == null) m.put(c.name, l = new ArrayList<>());
            l.add(String.format(Locale.US, "t+%ds %s->%s (%s)", c.ms / 1000, show(c.from), show(c.to), c.route));
        }
        return m;
    }

    /** Ids the watch follows: status ids (never the _SET ones) whose names look like a nag, plus
     *  the gates. Group names it looks in. */
    static final String[] WATCH_GROUPS = {"Setting", "Adas", "Safety", "SafetyBelt", "Instrument", "Reminder", "Audio"};

    static final java.util.regex.Pattern WATCH_NAME = java.util.regex.Pattern.compile("(?i)"
            + "DMS|FATIGUE|DISTRACT|ATTENTION|DROWS|MONITOR"
            + "|CPD|CHILD"
            + "|ELKA|ELK|EMERGENCY_LANE|LKS|LKA|LDW|LDP|LANE_DEPARTURE|LANE_KEEP"
            + "|SLW|ISLA|ISLC|TSR|SPEED_?LIMIT"
            + "|FCTB|FCTA|AEB|FCW|BSD|DOW|RCTA|RCTB"
            + "|BELT|REMIND|VOICE|BROADCAST|CHIME|BUZZ|ALARM|WARN");

    static boolean watchName(String name) {
        if (name.endsWith("_SET") || name.contains("_SET_")) return false;
        return WATCH_NAME.matcher(name).find();
    }
}
