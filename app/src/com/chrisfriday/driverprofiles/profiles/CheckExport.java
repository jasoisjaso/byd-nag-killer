package com.chrisfriday.driverprofiles.profiles;

import java.util.List;
import java.util.Map;

/**
 * What the Car report says about "Check settings", so that a release build, whose own files nothing else can read, can hand the results over: the
 * marks now held, and the panel's log as it stands (the Mac takes the log back out of the report: tools/car-check.sh --collect). Pure Java.
 */
public final class CheckExport {
    /** The log's lines sit between a heading that starts with this and the {@link #END} line. tools/car-check.sh looks for both. */
    public static final String START = "Check panel log", END = "End of check panel log";
    static final int MAX_LINES = 5000;

    private CheckExport() {}

    /** For the top of the report: how many passed, failed and are not on this car, and which failed. */
    public static String summary(ValidationStore store) {
        StringBuilder failed = new StringBuilder();
        for (Map.Entry<String, Object> e : store.toMap().entrySet()) {
            Map<?, ?> m = (Map<?, ?>) e.getValue();
            if (!ValidationStore.State.FAILED.name().equals(m.get("state"))) continue;
            String note = String.valueOf(m.get("note")).replace('\n', ' ');
            failed.append("  failed  ").append(e.getKey().replace('|', '.')).append(note.isEmpty() ? "" : "  " + note).append('\n');
        }
        return "Check settings: " + store.count(ValidationStore.State.VALIDATED) + " passed, " + store.count(ValidationStore.State.FAILED) + " failed, "
                + store.count(ValidationStore.State.NOT_ON_CAR) + " not on this car\n"
                + (store.staleCount() == 0 ? "" : "  " + store.staleCount() + " of these were marked before the car's software changed\n") + failed;
    }

    /** For the file: the log's lines, the latest {@value #MAX_LINES} of them. */
    public static String log(List<String> lines) {
        int from = Math.max(0, lines.size() - MAX_LINES);
        StringBuilder out = new StringBuilder(START).append(" (").append(lines.size() - from).append(" lines").append(from > 0 ? ", the earliest left out" : "")
                .append("):\n");
        for (String line : lines.subList(from, lines.size())) out.append(line).append('\n');
        return out.append(END).append('\n').toString();
    }
}
