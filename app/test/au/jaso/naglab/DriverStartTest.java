package au.jaso.naglab;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The Who's driving box and the driver button: what each driver's tile says, what a tap or a
 * close does, how long the box waits, and where the button may float.
 */
public final class DriverStartTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static final String HOME = "com.android.launcher3", CARPLAY = "com.ts.carplay.app";

    public static void main(String[] a) {
        // How long the box waits at a start, from the switch and the time kept since 0.10.10:
        // nobody's choice changes with the update
        check(DriverStart.boxSecs(false, 30) == 0, "box switched off: off, whatever time was kept");
        check(DriverStart.boxSecs(true, 30) == 30 && DriverStart.boxSecs(true, 60) == 60, "box on: the time that was picked");
        check(DriverStart.boxSecs(true, 12) == 10 && DriverStart.boxSecs(true, 0) == 10, "box on with a time that isn't a choice: the shortest");
        check(Arrays.toString(DriverStart.BOX_SECS).equals("[0, 10, 20, 30, 60]"), "the choices: Off, 10, 20, 30, 60 s");

        // The driver button: Off / Home only / Always. A car that had it on gets Home only
        // (like the mini window); one that switched it off keeps it off.
        check(DriverStart.button(false, DriverStart.BUTTON_ALWAYS) == DriverStart.BUTTON_OFF, "button switched off stays off");
        check(DriverStart.button(true, Integer.MIN_VALUE) == DriverStart.BUTTON_HOME && DriverStart.button(true, 7) == DriverStart.BUTTON_HOME,
                "button on, never chosen where: Home only");
        check(DriverStart.button(true, DriverStart.BUTTON_ALWAYS) == DriverStart.BUTTON_ALWAYS, "Always when picked");

        check(!DriverStart.buttonShown(DriverStart.BUTTON_OFF, true, false, HOME, HOME), "off: never shown");
        check(DriverStart.buttonShown(DriverStart.BUTTON_ALWAYS, true, false, CARPLAY, HOME), "always: over CarPlay too");
        check(DriverStart.buttonShown(DriverStart.BUTTON_HOME, true, false, HOME, HOME), "home only: on the home screen");
        check(!DriverStart.buttonShown(DriverStart.BUTTON_HOME, true, false, CARPLAY, HOME), "home only: not over CarPlay");
        check(!DriverStart.buttonShown(DriverStart.BUTTON_HOME, true, false, "com.neusoft.na.navigation", HOME), "home only: not over a map");
        // unknown is not "somewhere else": with no way to tell what's in front it shows, as before
        check(DriverStart.buttonShown(DriverStart.BUTTON_HOME, true, false, null, HOME)
                && DriverStart.buttonShown(DriverStart.BUTTON_HOME, true, false, HOME, null), "home only, can't tell what's in front: shown");
        check(!DriverStart.buttonShown(DriverStart.BUTTON_ALWAYS, true, true, HOME, HOME), "never over the app's own pages");
        check(!DriverStart.buttonShown(DriverStart.BUTTON_ALWAYS, false, false, HOME, HOME), "no permission to float: not shown");

        // Home only is the button's rule: when another app comes to the front the button steps
        // aside by itself, and a Who's driving box that is up stays (DriverOverlay). Switched
        // off, the app's own page open or no permission to float isn't stepping aside: then
        // everything of the button's goes, as before.
        check(DriverStart.steppedAside(DriverStart.BUTTON_HOME, true, false, CARPLAY, HOME), "home only, CarPlay came to the front: stepped aside");
        check(DriverStart.steppedAside(DriverStart.BUTTON_HOME, true, false, "com.neusoft.na.navigation", HOME), "home only, a map came to the front: stepped aside");
        check(!DriverStart.steppedAside(DriverStart.BUTTON_HOME, true, false, HOME, HOME), "on the home screen: not stepped aside, it's showing");
        check(!DriverStart.steppedAside(DriverStart.BUTTON_HOME, true, false, null, HOME)
                && !DriverStart.steppedAside(DriverStart.BUTTON_HOME, true, false, CARPLAY, null), "can't tell what's in front: not stepped aside, it's showing");
        check(!DriverStart.steppedAside(DriverStart.BUTTON_ALWAYS, true, false, CARPLAY, HOME), "always: it never steps aside");
        check(!DriverStart.steppedAside(DriverStart.BUTTON_OFF, true, false, CARPLAY, HOME), "switched off isn't stepping aside");
        check(!DriverStart.steppedAside(DriverStart.BUTTON_HOME, true, true, CARPLAY, HOME), "the app's own page open isn't stepping aside");
        check(!DriverStart.steppedAside(DriverStart.BUTTON_HOME, false, false, CARPLAY, HOME), "no permission to float isn't stepping aside");

        // A tap on a tile: the driver already driving = close, the other = switch
        check(DriverStart.tap(1, 1) == DriverStart.CLOSE && DriverStart.tap(2, 2) == DriverStart.CLOSE, "tap who's already driving: closes");
        check(DriverStart.tap(2, 1) == DriverStart.SWITCH && DriverStart.tap(1, 2) == DriverStart.SWITCH, "tap the other driver: switches");

        // The countdown: whole seconds left, never below 0
        check(DriverStart.secsLeft(1_000, 1_000, 20) == 20, "just shown: all 20 s");
        check(DriverStart.secsLeft(1_000, 1_001, 20) == 20 && DriverStart.secsLeft(1_000, 2_000, 20) == 19, "a second gone at the second, not before");
        check(DriverStart.secsLeft(1_000, 20_999, 20) == 1 && DriverStart.secsLeft(1_000, 21_000, 20) == 0, "the last second, then 0");
        check(DriverStart.secsLeft(1_000, 99_000, 20) == 0 && DriverStart.secsLeft(5_000, 1_000, 20) == 20, "long over: 0; a clock that went back: not more than the whole time");
        // the bar along the bottom: full when shown, empty when the time is up, never outside that
        check(DriverStart.barLeft(1_000, 1_000, 20) == 1f && DriverStart.barLeft(1_000, 21_000, 20) == 0f, "bar: full at the start, empty at the end");
        check(Math.abs(DriverStart.barLeft(1_000, 6_000, 20) - 0.75f) < 0.001f, "bar: three quarters left after a quarter of the time");
        check(DriverStart.barLeft(1_000, 99_000, 20) == 0f && DriverStart.barLeft(5_000, 1_000, 20) == 1f && DriverStart.barLeft(0, 0, 0) == 0f,
                "bar: long over, a clock that went back, no time at all");
        check(DriverStart.stays("Jaso", 20).equals("Jaso stays in 20 s"), "the line under the tiles (" + DriverStart.stays("Jaso", 20) + ")");

        // What a tile says
        check(DriverStart.state(true).equals("Driving now") && DriverStart.state(false).equals("Tap to switch"), "who's driving / tap to switch");
        // the seat: only a position that was saved for them, on a car with seat memory
        check("Position 2".equals(DriverStart.seat(true, true, 2)), "seat saved: its position");
        check(DriverStart.seat(true, false, 2) == null, "seat never saved: nothing said");
        check(DriverStart.seat(false, true, 1) == null, "a car without seat memory: nothing said");
        // the cabin light: only when it follows the driver and one was kept; unknown says nothing
        check("Teal".equals(DriverStart.light(true, 36)) && "Car colour 61".equals(DriverStart.light(true, 61)), "light kept: its name or number");
        check(DriverStart.light(true, 0) == null && DriverStart.light(true, 200) == null, "no light kept: nothing said, never a made-up colour");
        check(DriverStart.light(false, 36) == null, "light shared by both: not on a driver's tile");
        // the temperature the same
        check("24°".equals(DriverStart.temp(true, 24)), "temperature kept");
        check(DriverStart.temp(true, 0) == null && DriverStart.temp(true, 40) == null && DriverStart.temp(false, 24) == null,
                "no temperature kept, or shared: nothing said");

        // Safety systems kept off: named on the other driver's tile, every one of them. The
        // driver already driving chose theirs and is told by the bar after the box.
        List<String> off = Arrays.asList("Emergency braking", "Child alarm");
        check(DriverStart.safety(false, off).equals("Emergency braking and child alarm kept off"), "the other driver's tile names them (" + DriverStart.safety(false, off) + ")");
        check(DriverStart.safety(true, off).isEmpty(), "not on the tile of who's driving");
        check(DriverStart.safety(false, Collections.<String>emptyList()).isEmpty(), "none off: no line");

        System.out.println("DriverStartTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
