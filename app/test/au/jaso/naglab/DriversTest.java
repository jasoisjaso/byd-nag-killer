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
        eq(DriverKeys.owned("open_media_2"), true);
        eq(DriverKeys.owned("live_dash"), true);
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
        // #77: a copy saved before live_dash was per driver doesn't turn the dash off on update
        Map<String, Object> l2 = new HashMap<>();
        l2.put("live_dash", true);
        Map<String, Object> out2 = new HashMap<>();
        Map<String, Object> old2 = new HashMap<>();
        old2.put("seat_driver", 1);
        DriverKeys.swap(l2, out2, old2);
        eq(l2.get("live_dash"), true);
        eq(out2.get("live_dash"), true);
        // a driver who chose it off keeps it off
        Map<String, Object> l3 = new HashMap<>();
        l3.put("live_dash", true);
        Map<String, Object> off3 = new HashMap<>();
        off3.put("live_dash", false);
        DriverKeys.swap(l3, new HashMap<>(), off3);
        eq(l3.get("live_dash"), false);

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
        // Issue #38: what a car start shows. The Who's driving box only if picked; without the
        // overlay permission nothing can float, so a driver with a safety system off still gets a
        // notification (docs/adr/0002), and anyone else gets nothing.
        eq(DriverKeys.atStart(false, true, false), DriverKeys.START_BAR);
        eq(DriverKeys.atStart(true, true, false), DriverKeys.START_BOX);
        eq(DriverKeys.atStart(true, true, true), DriverKeys.START_BOX);      // the tiles name it
        eq(DriverKeys.atStart(true, false, true), DriverKeys.START_NOTIFICATION);
        eq(DriverKeys.atStart(false, false, true), DriverKeys.START_NOTIFICATION);
        eq(DriverKeys.atStart(true, false, false), DriverKeys.START_NOTHING);
        eq(DriverKeys.atStart(false, false, false), DriverKeys.START_NOTHING);

        // Issue #37: a floating button dragged into the car's status bar strip can't be grabbed
        // again (the touch pulls the car's menu down). The top strip (here 96 px) is off limits.
        eq(String.valueOf(DriverKeys.floatY(0, 84, 1080, 96)), "96");      // dragged to the very top
        eq(String.valueOf(DriverKeys.floatY(50, 84, 1080, 96)), "96");     // partly in the strip
        eq(String.valueOf(DriverKeys.floatY(111, 84, 1080, 96)), "111");   // the owner's spot: left alone
        eq(String.valueOf(DriverKeys.floatY(2000, 84, 1080, 96)), "996");  // off the bottom: on screen
        eq(String.valueOf(DriverKeys.floatY(0, 84, 150, 96)), "66");       // a screen too short: bottom wins
        eq(Arrays.toString(DriverKeys.besideQuick(1800, 20, 80, 56, 12, 1920, 1080, 96)), "[1812, 112]"); // beside a quick button: below the strip

        // Regen braking and drive mode are each driver's own (#29)
        eq(DriverKeys.owned("regen_mode"), true);
        eq(DriverKeys.owned("drive_mode"), true);
        eq(DriverKeys.owned(DriverKeys.KEY_REGEN), true);
        eq(DriverKeys.owned(DriverKeys.KEY_DRIVE_MODE), true);
        eq(DriverKeys.pickCount(DriverKeys.KEY_DRIVE_MODE), 4);
        eq(DriverKeys.pickCount(DriverKeys.KEY_REGEN), 3);

        // Values from the car test of 9 Dec 2026: regen 2 Standard / 3 High on the setting
        // service; drive mode writes 1 Normal / 2 Eco / 3 Sport, reads back one less.
        eq(Arrays.toString(DriverKeys.REGEN_WRITE), "[0, 2, 3]");
        eq(Arrays.toString(DriverKeys.DRIVE_WRITE), "[0, 1, 2, 3]");
        eq(DriverKeys.REGEN_WORDS.length, DriverKeys.REGEN_WRITE.length);
        eq(DriverKeys.DRIVE_WORDS.length, DriverKeys.DRIVE_WRITE.length);
        eq(DriverKeys.DRIVE_WORDS[3], "Sport");
        eq(DriverKeys.driveModeRead(3), 2);
        eq(DriverKeys.driveModeRead(3, false), 2);
        // Shark 6: setting.getDriveMode reads back the number written (1 Normal, 2 Eco, 3 Sport)
        eq(DriverKeys.driveModeRead(1, true), Live.SHARK_DM + 1);
        eq(DriverKeys.driveModeRead(3, true), Live.SHARK_DM + 3);
        eq(DriverKeys.REGEN_WORDS[DriverKeys.LEAVE], "Don't set");
        eq(DriverKeys.DRIVE_WORDS[DriverKeys.LEAVE], "Don't set");

        // Sent only in Park and standing still; with one driver or no pick, never
        int[] rw = DriverKeys.REGEN_WRITE, dw = DriverKeys.DRIVE_WRITE;
        int P = Seats.GEAR_PARK;
        eq(DriverKeys.parkWrite(2, rw, true, P, 0f), 3);                      // High, in Park
        eq(DriverKeys.parkWrite(1, rw, true, P, Float.NaN), 2);               // speed unread, gear says Park
        eq(DriverKeys.parkWrite(3, dw, true, P, 0f), 3);                      // Sport
        int[] bw = DriverKeys.BRAKE_WRITE;                                    // brake feel: BYD's own writes
        eq(DriverKeys.parkWrite(1, bw, true, P, 0f), 2);                      // Comfort writes 2
        eq(DriverKeys.parkWrite(2, bw, true, P, 0f), 1);                      // Sport writes 1
        eq(DriverKeys.brakeRead(2), 0);
        eq(DriverKeys.brakeRead(1), 1);
        // HUD per driver (#42): only readings BYD's sliders can give are kept or sent
        eq(DriverKeys.hudOk(8, 11), true);
        eq(DriverKeys.hudOk(1, 1), true);
        eq(DriverKeys.hudOk(21, 11), true);
        eq(DriverKeys.hudOk(0, 6), false);     // 0 = the car gave no reading
        eq(DriverKeys.hudOk(11, 0), false);
        eq(DriverKeys.hudOk(22, 6), false);
        eq(DriverKeys.hudOk(11, 12), false);
        eq(DriverKeys.hudOk(Integer.MIN_VALUE, 6), false);   // the call failed
        // Ambient brightness and driver temperature per driver: only values BYD's own controls give
        eq(DriverKeys.ambientBrightOk(6), true);
        eq(DriverKeys.ambientBrightOk(1), true);
        eq(DriverKeys.ambientBrightOk(0), false);
        eq(DriverKeys.ambientBrightOk(7), false);
        eq(DriverKeys.ambientBrightOk(Integer.MIN_VALUE), false);
        eq(DriverKeys.tempOk(24), true);
        eq(DriverKeys.tempOk(17), true);
        eq(DriverKeys.tempOk(33), true);
        eq(DriverKeys.tempOk(0), false);
        eq(DriverKeys.tempOk(16), false);
        eq(DriverKeys.tempOk(34), false);
        eq(DriverKeys.tempOk(Integer.MIN_VALUE), false);
        // the temperature never switches the A/C on, and waits out Hot day start's Max minute
        eq(DriverKeys.tempNow(1, false), true);
        eq(DriverKeys.tempNow(2, false), false);     // A/C off
        eq(DriverKeys.tempNow(0, false), false);     // no value yet
        eq(DriverKeys.tempNow(1, true), false);      // Hot day start cooling
        eq(DriverKeys.parkWrite(2, bw, true, 4, 0f), DriverKeys.WAIT);        // never in D
        eq(DriverKeys.pickCount(DriverKeys.KEY_BRAKE_FEEL), 3);
        eq(DriverKeys.owned(DriverKeys.KEY_BRAKE_FEEL), true);
        eq(DriverKeys.parkWrite(2, rw, true, 4, 0f), DriverKeys.WAIT);        // in D at the lights
        eq(DriverKeys.parkWrite(2, rw, true, 2, 0f), DriverKeys.WAIT);        // in R
        eq(DriverKeys.parkWrite(2, rw, true, P, 3f), DriverKeys.WAIT);        // rolling
        eq(DriverKeys.parkWrite(3, dw, true, -1, 0f), DriverKeys.WAIT);       // gear unknown
        eq(DriverKeys.parkWrite(2, rw, false, P, 0f), DriverKeys.NOTHING);    // one driver
        eq(DriverKeys.parkWrite(0, rw, true, P, 0f), DriverKeys.NOTHING);     // Don't set
        eq(DriverKeys.parkWrite(0, rw, true, 4, 0f), DriverKeys.NOTHING);     // Don't set never waits
        eq(DriverKeys.parkWrite(4, dw, true, P, 0f), DriverKeys.NOTHING);     // Snow / unknown pick: never sent
        eq(DriverKeys.parkWrite(-1, dw, true, P, 0f), DriverKeys.NOTHING);

        // Ambient colours: Mickey's dark re-check (9 Dec)
        eq(Arrays.toString(DriverKeys.IAL_COLOURS), "[12, 36, 5, 108]");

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
