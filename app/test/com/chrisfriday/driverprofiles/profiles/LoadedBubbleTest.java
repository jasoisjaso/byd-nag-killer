package com.chrisfriday.driverprofiles.profiles;

import java.util.List;

/** The lines under the "Loaded" bubble's headline. Run from app/ by test/run.sh. */
public class LoadedBubbleTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static ProfileLoader.Result result() {
        Profile p = new Profile();
        p.id = "p1";
        p.name = "Alex";
        return new ProfileLoader.Result(p, 0);
    }

    public static void main(String[] args) {
        TestLang.en();

        check(LoadedBubble.details(result()).isEmpty(), "a clean Load has no detail lines");
        Profile own = new Profile();
        own.color = 0xD93B6A;
        check(new ProfileLoader.Result(own, 0).colour == 0xD93B6A, "a Load remembers its driver's colour, which the bubble wears");

        ProfileLoader.Result r = result();
        r.skippedForMode.add(Setting.CLIMATE);
        r.mode = SpecialMode.CAMPING;
        List<String> d = LoadedBubble.details(r);
        check(d.size() == 1 && d.get(0).equals("Left alone, " + SpecialMode.CAMPING.label().toLowerCase(java.util.Locale.ROOT) + " mode: " + Setting.CLIMATE.label() + "."), "left alone names the mode and the Settings: " + d);

        r = result();
        r.skippedForMode.add(Setting.CLIMATE);
        d = LoadedBubble.details(r);
        check(d.size() == 1 && d.get(0).startsWith("Left alone, special mode: "), "an unknown mode reads as special: " + d);

        r = result();
        r.movementSkipped.add(Setting.DRIVE_MODE);
        d = LoadedBubble.details(r);
        check(d.size() == 1 && d.get(0).equals("Seat and mirrors not moved."), "movement skipped is told on every screen: " + d);

        r = result();
        r.queued.add(Setting.CLIMATE);
        r.queued.add(Setting.DRIVE_MODE);
        d = LoadedBubble.details(r);
        check(d.size() == 1 && d.get(0).equals("Waiting for Park: " + Setting.CLIMATE.label() + ", " + Setting.DRIVE_MODE.label() + "."), "queued Settings are joined by commas: " + d);

        r = result();
        r.skippedForMode.add(Setting.CLIMATE);
        r.movementSkipped.add(Setting.DRIVE_MODE);
        r.queued.add(Setting.CLIMATE);
        r.mismatches.put(Setting.REGEN, "x");
        r.failures.put(Setting.CREEP, "y");
        d = LoadedBubble.details(r);
        check(d.size() == 5, "every kind adds one line: " + d);
        check(d.get(0).startsWith("Left alone") && d.get(1).startsWith("Seat and mirrors") && d.get(2).startsWith("Waiting for Park")
                && d.get(3).startsWith("The car didn't keep") && d.get(4).startsWith("Failed"), "lines come in a fixed order: " + d);

        // problems that arrive after the Load: their own lines, for the Drivers screen
        r = result();
        r.mismatches.put(Setting.REGEN, "x");
        check(LoadedBubble.lateLines(r).isEmpty(), "a problem known at the time of the Load is not repeated on the Drivers screen");
        r.failures.put(Setting.CREEP, "y");
        r.late.add(Setting.CREEP);
        r.mismatches.put(Setting.SUNSHADE, "z");
        r.late.add(Setting.SUNSHADE);
        d = LoadedBubble.lateLines(r);
        check(d.size() == 2 && d.get(0).equals("The car didn't keep: " + Setting.SUNSHADE.label() + ".") && d.get(1).equals("Failed: " + Setting.CREEP.label() + "."), "late problems are said in the bubble's words: " + d);

        // a bubble drawn again for a late problem: Undo only while there is time to press it, and always long enough to read
        r = result();   // loaded at 0
        check(LoadedBubble.offersUndo(r, 0) && LoadedBubble.shownFor(r, 0) == ProfileLoader.UNDO_WINDOW_MS, "at the Load: Undo, for the whole window");
        check(LoadedBubble.offersUndo(r, 4000) && LoadedBubble.shownFor(r, 4000) == ProfileLoader.UNDO_WINDOW_MS - 4000, "drawn again within the window: Undo for what is left of it");
        check(!LoadedBubble.offersUndo(r, 8000) && LoadedBubble.shownFor(r, 8000) == ProfileLoader.UNDO_WINDOW_MS, "too little left to press: no Undo, shown long enough to read");
        check(!LoadedBubble.offersUndo(r, 25_000) && LoadedBubble.shownFor(r, 25_000) == ProfileLoader.UNDO_WINDOW_MS, "long after: no Undo");
        r.undone = true;
        check(!LoadedBubble.offersUndo(r, 0), "an undone Load offers no Undo");

        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("all passed");
    }
}
