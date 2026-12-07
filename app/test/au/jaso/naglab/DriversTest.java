package au.jaso.naglab;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public final class DriversTest {
    private static int fails;

    public static void main(String[] a) {
        // What belongs to a driver, and what stays car-wide
        eq(DriverKeys.owned("aeb_off"), true);
        eq(DriverKeys.owned("seat_driver"), true);
        eq(DriverKeys.owned("btn_lane"), true);
        eq(DriverKeys.owned("open_first"), true);
        eq(DriverKeys.owned("seat_passenger"), false);
        eq(DriverKeys.owned("price_home"), false);
        eq(DriverKeys.owned("drivers"), false);          // the profile list itself is car-wide
        eq(DriverKeys.owned("driver_current"), false);
        eq(DriverKeys.owned(null), false);

        // The swap: live is the current driver; their copy gets saved, the other's loaded
        Map<String, Object> live = new HashMap<>();
        live.put("aeb_off", true);
        live.put("seat_driver", 2);
        live.put("btn_set", new HashSet<>(Arrays.asList("lane", "dms")));
        live.put("seat_passenger", 1);          // car-wide: untouched
        live.put("drivers", 2);
        Map<String, Object> one = new HashMap<>();
        one.put("stale", 9);                     // the old copy is replaced, not added to
        Map<String, Object> two = new HashMap<>();
        two.put("lane_off", true);
        two.put("seat_driver", 0);
        two.put("price_home", 30);               // junk in a copy is never loaded
        DriverKeys.swap(live, one, two);
        eq(one.get("aeb_off"), true);
        eq(one.get("seat_driver"), 2);
        eq(one.containsKey("stale"), false);
        eq(one.containsKey("seat_passenger"), false);
        eq(live.containsKey("aeb_off"), false);  // driver 2 never had it: back to the default
        eq(live.containsKey("btn_set"), false);
        eq(live.get("lane_off"), true);
        eq(live.get("seat_driver"), 0);
        eq(live.get("seat_passenger"), 1);
        eq(live.get("drivers"), 2);
        eq(live.containsKey("price_home"), false);
        // and back again: nothing lost
        Map<String, Object> twoAgain = new HashMap<>();
        DriverKeys.swap(live, twoAgain, one);
        eq(live.get("aeb_off"), true);
        eq(live.get("seat_driver"), 2);
        eq(live.containsKey("lane_off"), false);
        eq(twoAgain.get("lane_off"), true);

        // Names
        eq(DriverKeys.clean("  Jess   May ", 2), "Jess May");
        eq(DriverKeys.clean("", 2), "Driver 2");
        eq(DriverKeys.clean(null, 1), "Driver 1");
        eq(DriverKeys.clean("Abcdefghijklmnopqrst", 1).length(), 16);
        eq(DriverKeys.initials("Jaso", "Mia"), "J");
        eq(DriverKeys.initials("jaso", "Jess"), "Ja");
        eq(DriverKeys.initials("Jess", "Jaso"), "Je");
        eq(DriverKeys.initials("Driver 1", "Jess"), "1");
        eq(DriverKeys.initials("J", "Jess"), "J");
        eq(DriverKeys.initials("", "Jess"), "?");
        eq(DriverKeys.possessive("Jaso"), "Jaso's");

        // Safety words for the notice
        Map<String, Object> s = new HashMap<>();
        eq(DriverKeys.safetyLine(DriverKeys.safetyOff(s), "kept off"), "");
        s.put("lane_off", true);                 // a nag, not a safety system
        eq(DriverKeys.safetyOff(s).isEmpty(), true);
        s.put("aeb_off", true);
        eq(DriverKeys.safetyLine(DriverKeys.safetyOff(s), "kept off"), "Emergency braking kept off");
        s.put("elka_off", true);
        eq(DriverKeys.safetyLine(DriverKeys.safetyOff(s), "off"), "Emergency lane keeping and emergency braking off");
        s.put("cpd_off", true);
        eq(DriverKeys.safetyLine(DriverKeys.safetyOff(s), "off"), "3 safety systems off");
        s.put("cpd_off", false);
        eq(DriverKeys.safetyOff(s).size(), 2);
        eq(DriverKeys.safetyLine(Collections.<String>emptyList(), "off"), "");

        // The driver button's first spot: with the quick button (80 px quick, 56 px button, 12 gap)
        eq(Arrays.toString(DriverKeys.besideQuick(366, 111, 80, 56, 12, 1920, 1080)), "[378, 203]");   // under it
        eq(Arrays.toString(DriverKeys.besideQuick(1800, 1000, 80, 56, 12, 1920, 1080)), "[1812, 932]"); // no room below: above
        eq(Arrays.toString(DriverKeys.besideQuick(1800, 20, 80, 56, 12, 1920, 100)), "[1732, 32]");    // neither: beside, inwards
        eq(Arrays.toString(DriverKeys.besideQuick(0, 20, 80, 56, 12, 1920, 100)), "[92, 32]");
        eq(Arrays.toString(DriverKeys.besideQuick(1890, 111, 80, 56, 12, 1920, 1080)), "[1864, 203]"); // kept on screen

        if (fails > 0) {
            System.out.println("DriversTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("DriversTest: all passed");
    }

    private static void eq(Object got, Object want) {
        if (got == null ? want != null : !got.equals(want)) {
            fails++;
            System.out.println("FAIL: got " + got + ", want " + want + "  at "
                    + Thread.currentThread().getStackTrace()[2].getLineNumber());
        }
    }
}
