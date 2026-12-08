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
        // the real car-wide seat keys (NagService.KEY_SEAT_PASS / KEY_SEAT_REAR_* / KEY_WHEEL_HEAT)
        eq(DriverKeys.owned("seat_pass"), false);
        eq(DriverKeys.owned("seat_rear_left"), false);
        eq(DriverKeys.owned("wheel_level"), false);
        // every nag's Keep off key and button-set key belongs to the driver (docs/adr/0002)
        for (String k : new String[]{"dms_off", "lane_off", "tone_off", "cpd_off", "fctb_off", "elka_off", "aeb_off"}) {
            eq(k + " " + DriverKeys.owned(k), k + " true");
        }
        for (String n : new String[]{"dms", "lane", "chime", "cpd", "fctb", "elka", "aeb"}) {
            eq(DriverKeys.owned("btn_" + n), true);
        }

        // A new driver starts from a copy, minus the safety systems (ADR 0002: each driver confirms)
        Map<String, Object> mine = new HashMap<>();
        mine.put("aeb_off", true);
        mine.put("cpd_off", true);
        mine.put("fctb_off", true);
        mine.put("elka_off", true);
        mine.put("btn_aeb", true);
        mine.put("btn_cpd", true);
        mine.put("dms_off", true);
        mine.put("btn_dms", true);
        mine.put("seat_driver", 3);
        mine.put("price_home", 30);
        Map<String, Object> fresh = DriverKeys.forNewDriver(mine);
        eq(DriverKeys.safetyOff(fresh).isEmpty(), true);
        eq(fresh.containsKey("btn_aeb"), false);
        eq(fresh.containsKey("btn_cpd"), false);
        eq(fresh.get("dms_off"), true);
        eq(fresh.get("btn_dms"), true);
        eq(fresh.get("seat_driver"), 3);
        eq(fresh.containsKey("price_home"), false);
        eq(mine.get("aeb_off"), true);           // the current driver's own settings untouched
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
        // always named, never "3 safety systems"
        eq(DriverKeys.safetyLine(DriverKeys.safetyOff(s), "off"), "Emergency lane keeping, emergency braking and child detection off");
        s.put("fctb_off", true);
        eq(DriverKeys.safetyLine(DriverKeys.safetyOff(s), "kept off"),
                "Emergency lane keeping, cross traffic brake, emergency braking and child detection kept off");
        s.put("fctb_off", false);
        s.put("cpd_off", false);
        eq(DriverKeys.safetyOff(s).size(), 2);
        eq(DriverKeys.safetyLine(Collections.<String>emptyList(), "off"), "");

        // The driver button's first spot: with the quick button (80 px quick, 56 px button, 12 gap)
        eq(Arrays.toString(DriverKeys.besideQuick(366, 111, 80, 56, 12, 1920, 1080)), "[378, 203]");   // under it
        eq(Arrays.toString(DriverKeys.besideQuick(1800, 1000, 80, 56, 12, 1920, 1080)), "[1812, 932]"); // no room below: above
        eq(Arrays.toString(DriverKeys.besideQuick(1800, 20, 80, 56, 12, 1920, 100)), "[1732, 32]");    // neither: beside, inwards
        eq(Arrays.toString(DriverKeys.besideQuick(0, 20, 80, 56, 12, 1920, 100)), "[92, 32]");
        eq(Arrays.toString(DriverKeys.besideQuick(1890, 111, 80, 56, 12, 1920, 1080)), "[1864, 203]"); // kept on screen

        // Regen braking is each driver's own (#29)
        eq(DriverKeys.owned("regen_mode"), true);
        eq(DriverKeys.owned("drive_mode"), false);

        // Bluetooth auto-select driver matching
        eq(DriverKeys.matchBluetooth("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66",
                new java.util.HashSet<>(Arrays.asList("aa:bb:cc:11:22:33"))), 1);
        eq(DriverKeys.matchBluetooth("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66",
                new java.util.HashSet<>(Arrays.asList("DD:EE:FF:44:55:66"))), 2);
        eq(DriverKeys.matchBluetooth("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66",
                new java.util.HashSet<>(Arrays.asList("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66"))), 0); // both -> ambiguous
        eq(DriverKeys.matchBluetooth("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66",
                new java.util.HashSet<>(Arrays.asList("11:22:33:44:55:66"))), 0);

        eq(DriverKeys.matchBluetooth(null, "DD:EE:FF:44:55:66",
                new java.util.HashSet<>(Arrays.asList("DD:EE:FF:44:55:66"))), 2);   // only one driver has a phone
        eq(DriverKeys.matchBluetooth("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", null), 0);

        // A phone only picks the driver in Park, standing still, and once per start
        java.util.Set<String> phone2 = new java.util.HashSet<>(Arrays.asList("DD:EE:FF:44:55:66"));
        eq(DriverKeys.bluetoothDriver("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", phone2, Seats.GEAR_PARK, 0f, false), 2);
        eq(DriverKeys.bluetoothDriver("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", phone2, 4, 0f, false), 0);      // in D
        eq(DriverKeys.bluetoothDriver("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", phone2, Seats.GEAR_PARK, 3f, false), 0); // rolling
        eq(DriverKeys.bluetoothDriver("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", phone2, -1, 0f, false), 0);     // gear unknown
        eq(DriverKeys.bluetoothDriver("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", phone2, Seats.GEAR_PARK, 0f, true), 0);  // settled
        eq(DriverKeys.bluetoothDriver("AA:BB:CC:11:22:33", "DD:EE:FF:44:55:66", phone2, Seats.GEAR_PARK, Float.NaN, false), 2);

        eq(DriverKeys.REGEN_WORDS.length, DriverKeys.REGEN_HIGH + 1);
        eq(DriverKeys.REGEN_WORDS[DriverKeys.REGEN_LEAVE], "Don't set");

        // Profile colours never use a colour that means something else in the app
        eq(DriverKeys.COLOURS.length, DriverKeys.IAL_COLOURS.length);
        eq(DriverKeys.COLOURS.length, DriverKeys.COLOUR_NAMES.length);
        eq(DriverKeys.ialForIndex(7), DriverKeys.IAL_COLOURS[0]);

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
