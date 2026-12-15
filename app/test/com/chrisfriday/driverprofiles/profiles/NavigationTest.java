package com.chrisfriday.driverprofiles.profiles;

import com.chrisfriday.driverprofiles.profiles.Navigation.Depth;
import com.chrisfriday.driverprofiles.profiles.Navigation.Direction;
import com.chrisfriday.driverprofiles.profiles.Navigation.Screen;

import java.util.ArrayList;
import java.util.List;

/** Mac-side tests for Navigation: which way each move goes, what events redraw, and where Back goes. Run by test/run.sh. */
public class NavigationTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final List<String> ran = new ArrayList<>();

    static Runnable log(String s) { return () -> ran.add(s); }

    static Screen picker() { return Screen.of(Navigation.PICKER, Depth.HOME, log("picker.rebuild"), log("picker.reload"), null); }
    static Screen neu() { return Screen.of(Navigation.NEW, Depth.DEEPER, log("new.rebuild"), null, log("new.back")); }
    static Screen edit(String id) { return Screen.of(Navigation.edit(id), Depth.DEEPER, log("edit.rebuild"), log("edit.reload"), log("edit.back")); }
    static Screen phone(Runnable done) { return Screen.of(Navigation.PHONE, Depth.DEEPER, log("phone.rebuild"), null, done); }
    static Screen settings() { return Screen.of(Navigation.SETTINGS, Depth.DEEPER, log("settings.rebuild"), log("settings.reload"), log("settings.back")); }

    static Direction go(Navigation n, Screen from, Screen to) { n.show(from); return n.show(to).direction; }

    public static void main(String[] args) {
        // the first screen, and the same one again, move nothing
        Navigation n = new Navigation();
        check(n.show(picker()).direction == Direction.NONE, "first screen: nothing to move from");
        check(n.show(picker()).direction == Direction.NONE, "same screen again: no movement");
        check(n.kind().equals("picker") && n.on("picker") && !n.on("settings"), "kind: the screen showing");
        check(new Navigation().kind().equals(""), "kind: empty before any screen");

        // home to a deeper screen slides in; back from it slides away; two deeper screens are siblings
        check(go(new Navigation(), picker(), settings()) == Direction.DEEPER, "drivers to settings: deeper");
        check(go(new Navigation(), picker(), edit("a")) == Direction.DEEPER, "drivers to editor: deeper");
        check(go(new Navigation(), picker(), neu()) == Direction.DEEPER, "drivers to new driver: deeper");
        check(go(new Navigation(), settings(), picker()) == Direction.BACK, "settings to drivers: back");
        check(go(new Navigation(), edit("a"), picker()) == Direction.BACK, "editor to drivers: back");
        check(go(new Navigation(), edit("a"), settings()) == Direction.SIBLING, "editor to settings: sibling");
        check(go(new Navigation(), edit("a"), phone(null)) == Direction.SIBLING, "editor to phone picker: sibling");
        check(go(new Navigation(), phone(null), edit("a")) == Direction.SIBLING, "phone picker to editor: sibling");
        check(go(new Navigation(), edit("a"), edit("b")) == Direction.SIBLING, "one editor to another driver's: sibling");
        check(go(new Navigation(), edit("a"), edit("a")) == Direction.NONE, "the same editor drawn again: no movement");

        // leaving Settings is reported once, and only when leaving
        n = new Navigation();
        n.show(picker());
        check(!n.show(settings()).leftSettings, "settings: arriving is not leaving");
        check(!n.show(settings()).leftSettings, "settings: drawn again is not leaving");
        check(n.show(picker()).leftSettings, "settings: going home leaves it");
        check(!n.show(edit("a")).leftSettings, "settings: nothing to leave from the drivers screen");
        n.show(settings());
        check(n.show(edit("a")).leftSettings, "settings: going to an editor leaves it");

        // events: Drivers, editor and Settings draw again; new driver and phone picker are left alone
        n = new Navigation();
        n.show(picker()); ran.clear();
        check(n.reload() && ran.equals(List.of("picker.reload")), "event: drivers reloads");
        n.show(edit("a")); ran.clear();
        check(n.reload() && ran.equals(List.of("edit.reload")), "event: editor reloads");
        n.show(settings()); ran.clear();
        check(n.reload() && ran.equals(List.of("settings.reload")), "event: settings reloads");
        n.show(neu()); ran.clear();
        check(!n.reload() && ran.isEmpty(), "event: new driver is left alone, a half-typed name stays");
        n.show(phone(null)); ran.clear();
        check(!n.reload() && ran.isEmpty(), "event: phone picker is left alone, the choice stays");
        check(!new Navigation().reload(), "event: nothing showing yet, nothing to do");

        // a window that changed shape rebuilds the screen, even one that events leave alone
        n.show(neu()); ran.clear();
        n.rebuild();
        check(ran.equals(List.of("new.rebuild")), "window: new driver is built again as it is");
        n.show(phone(null)); ran.clear();
        n.rebuild();
        check(ran.equals(List.of("phone.rebuild")), "window: phone picker is built again as it is");
        new Navigation().rebuild();
        check(true, "window: nothing showing yet, no failure");

        // Back
        n = new Navigation();
        n.show(picker()); ran.clear();
        check(!n.back() && ran.isEmpty(), "back: from drivers, nowhere to go inside the app");
        n.show(settings()); ran.clear();
        check(n.back() && ran.equals(List.of("settings.back")), "back: from settings");
        n.show(neu()); ran.clear();
        check(n.back() && ran.equals(List.of("new.back")), "back: from new driver");
        n.show(phone(log("phone.done"))); ran.clear();
        check(n.back() && ran.equals(List.of("phone.done")), "back: the phone picker goes where its opener said");
        check(!new Navigation().back(), "back: nothing showing yet");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
