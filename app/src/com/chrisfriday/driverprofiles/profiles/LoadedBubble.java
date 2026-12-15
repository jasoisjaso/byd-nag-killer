package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the "Loaded" bubble says under its headline, apart from how it is drawn: which things the Load left undone and why, in a fixed order.
 * The bubble draws it wherever it is ({@link BubbleStage}), so a new kind of Load outcome is added here once. The headline is
 * {@link ProfileLoader.Result#bubble()}. The words come from the Language file. No Android in it, so it is tested on the Mac.
 *
 * THE INTERFACE: {@link #details}, {@link #lateLines} (the problems that came in after the Load, for the Drivers screen), and for a bubble drawn again
 * for one of those, {@link #offersUndo} and {@link #shownFor}.
 */
public final class LoadedBubble {
    private LoadedBubble() {}

    /** One line per thing the Load did not do as asked: left alone for a mode, movement not done, waiting for Park, not kept by the car, failed. Empty when all went well. */
    public static List<String> details(ProfileLoader.Result r) {
        List<String> lines = new ArrayList<>();
        if (!r.skippedForMode.isEmpty()) {
            lines.add(Lang.t("load.skipped", r.mode == null ? Lang.t("load.special") : r.mode.label().toLowerCase(Locale.ROOT), names(r.skippedForMode)));
        }
        if (!r.movementSkipped.isEmpty()) lines.add(Lang.t("load.notmoved"));
        if (!r.queued.isEmpty()) lines.add(Lang.t("load.queued", names(r.queued)));
        problems(lines, new ArrayList<>(r.mismatches.keySet()), new ArrayList<>(r.failures.keySet()));
        return lines;
    }

    /** The lines about problems that came in after the Load. Empty when there are none. */
    public static List<String> lateLines(ProfileLoader.Result r) {
        List<Setting> mismatched = new ArrayList<>(r.mismatches.keySet()), failed = new ArrayList<>(r.failures.keySet());
        mismatched.retainAll(r.late);
        failed.retainAll(r.late);
        List<String> lines = new ArrayList<>();
        problems(lines, mismatched, failed);
        return lines;
    }

    private static void problems(List<String> lines, List<Setting> mismatched, List<Setting> failed) {
        if (!mismatched.isEmpty()) lines.add(Lang.t("load.mismatch", names(mismatched)));
        if (!failed.isEmpty()) lines.add(Lang.t("load.failed", names(failed)));
    }

    /** Less Undo time than this and a button would be gone before a driver could press it. */
    private static final long UNDO_WORTH_OFFERING_MS = 3000;

    /** Should a bubble drawn now offer Undo? */
    public static boolean offersUndo(ProfileLoader.Result r, long now) { return r.undoAvailable(now + UNDO_WORTH_OFFERING_MS); }

    /** How long a bubble drawn now stays: what is left of the Undo window while it offers Undo, else a whole window, to be read. */
    public static long shownFor(ProfileLoader.Result r, long now) {
        return offersUndo(r, now) ? r.at + ProfileLoader.UNDO_WINDOW_MS - now : ProfileLoader.UNDO_WINDOW_MS;
    }

    private static String names(List<Setting> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) { if (i > 0) sb.append(", "); sb.append(l.get(i).label()); }
        return sb.toString();
    }
}
