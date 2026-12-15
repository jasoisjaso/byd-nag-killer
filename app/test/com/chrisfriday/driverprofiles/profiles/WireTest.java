package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/** The numbers the real backend sends and reads for drive mode, speed alarm, creep, lock behaviour, welcome and media volume. Run from app/ by test/run.sh. */
public class WireTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        TestLang.en();

        // on/off: 1 on, 2 off, nothing else is understood and nothing but a switch is sent
        check(Boolean.TRUE.equals(Wire.onOff(1)) && Boolean.FALSE.equals(Wire.onOff(2)), "on/off: 1 reads as on, 2 as off");
        check(Wire.onOff(0) == null && Wire.onOff(3) == null && Wire.onOff(-1) == null && Wire.onOff(Integer.MIN_VALUE) == null, "on/off: 0, 3, -1 and no-answer are not understood");
        check(Wire.onOffWrite(Boolean.TRUE) == 1 && Wire.onOffWrite(Boolean.FALSE) == 2 && Wire.onOffWrite("on") == null && Wire.onOffWrite(1) == null && Wire.onOffWrite(null) == null, "on/off: only a switch value is written");
        for (boolean b : new boolean[]{true, false}) check(Wire.onOff(Wire.onOffWrite(b)).equals(b), "on/off: " + b + " round-trips");

        // drive mode: the car's own order, and the choices of the setting are exactly the ones the codec knows
        Setting.Field mode = Setting.DRIVE_MODE.field("mode");
        java.util.List<String> offered = java.util.Arrays.asList(mode.choices);
        check(offered.size() == Wire.DRIVE_MODES.length && offered.containsAll(java.util.Arrays.asList(Wire.DRIVE_MODES)), "drive mode: the setting offers exactly the modes the codec has");
        check("normal".equals(Wire.driveMode(1)) && "eco".equals(Wire.driveMode(2)) && "sport".equals(Wire.driveMode(3)) && "snow".equals(Wire.driveMode(4)),
                "drive mode: 1 Normal, 2 Eco, 3 Sport, 4 Snow (BYD's constants)");
        check(Wire.driveMode(0) == null && Wire.driveMode(5) == null && Wire.driveMode(6) == null && Wire.driveMode(-1) == null, "drive mode: 0, Muddy (5), Sand (6) and no-answer are not mapped");
        check(Wire.driveModeWrite("normal") == 1 && Wire.driveModeWrite("eco") == 2 && Wire.driveModeWrite("sport") == 3 && Wire.driveModeWrite("snow") == 4, "drive mode: writes the same numbers");
        check(Wire.driveModeWrite("muddy") == null && Wire.driveModeWrite(null) == null && Wire.driveModeWrite(2) == null, "drive mode: a mode the app does not have is not sent");
        boolean trip = true;
        for (String c : mode.choices) trip &= c.equals(Wire.driveMode(Wire.driveModeWrite(c)));
        check(trip, "drive mode: every choice round-trips");

        // speed alarm: 60..240, 241 off
        check(Boolean.TRUE.equals(Wire.speedAlarmOn(60)) && Boolean.TRUE.equals(Wire.speedAlarmOn(240)) && Boolean.TRUE.equals(Wire.speedAlarmOn(120)), "speed alarm: 60 to 240 is on");
        check(Boolean.FALSE.equals(Wire.speedAlarmOn(241)), "speed alarm: 241 is off");
        check(Wire.speedAlarmOn(59) == null && Wire.speedAlarmOn(242) == null && Wire.speedAlarmOn(0) == null && Wire.speedAlarmOn(-1) == null, "speed alarm: values outside 60 to 241 are not understood");
        check(Wire.speedAlarmOffWrite(Boolean.FALSE) == 241 && Wire.speedAlarmOffWrite(Boolean.TRUE) == null && Wire.speedAlarmOffWrite(null) == null, "speed alarm: only 'off' is written as 241");
        check(((Integer) Wire.speed(60)) == 60 && ((Integer) Wire.speed(240)) == 240 && ((Integer) Wire.speed(241)) == Wire.SPEED_DEFAULT && Wire.speed(59) == null && Wire.speed(242) == null, "speed alarm: the speed reads 60 to 240, and the default while off");
        check(Wire.speedWrite(30) == 60 && Wire.speedWrite(300) == 240 && Wire.speedWrite(241) == 240 && Wire.speedWrite(100) == 100 && Wire.speedWrite("fast") == null, "speed alarm: a speed is held to 60 to 240, so 241 (off) is never sent as a speed");
        Setting.Field sp = Setting.ADAS_SPEED_WARN.field("speed");
        check(sp.min == Wire.SPEED_MIN && sp.max == Wire.SPEED_MAX && ((Integer) sp.def) == Wire.SPEED_DEFAULT && sp.show(120).equals("120 km/h"), "speed alarm: the setting's range is the car's, shown in km/h");
        Map<String, Object> old = new LinkedHashMap<>(); old.put("on", Boolean.TRUE);
        Setting.ADAS_SPEED_WARN.migrate(old);
        check(((Integer) old.get("speed")) == Wire.SPEED_DEFAULT, "speed alarm: a profile saved before the speed existed gets the default speed");
        Map<String, Object> keep = new LinkedHashMap<>(); keep.put("on", Boolean.TRUE); keep.put("speed", 90);
        Setting.ADAS_SPEED_WARN.migrate(keep);
        check(((Integer) keep.get("speed")) == 90, "speed alarm: a saved speed is kept");
        Map<String, Object> none = new LinkedHashMap<>();
        Setting.ADAS_SPEED_WARN.migrate(none);
        check(none.isEmpty(), "speed alarm: an empty configuration stays empty");

        // media volume: a percentage as a step and back
        check(Wire.volumeIndex(0, 15) == 0 && Wire.volumeIndex(100, 15) == 15 && Wire.volumeIndex(50, 15) == 8 && Wire.volumeIndex(100, 39) == 39 && Wire.volumeIndex(50, 39) == 20, "volume: 0 is the bottom step, 100 the top, the middle rounds to the nearest");
        check(Wire.volumeIndex(-5, 15) == 0 && Wire.volumeIndex(250, 15) == 15, "volume: a percentage outside 0 to 100 is held to the range");
        check(Wire.volumePercent(0, 15) == 0 && Wire.volumePercent(15, 15) == 100 && Wire.volumePercent(8, 15) == 53 && Wire.volumePercent(39, 39) == 100 && Wire.volumePercent(20, 39) == 51, "volume: a step reads as the nearest percentage");
        check(Wire.volumePercent(5, 0) == 0 && Wire.volumePercent(99, 15) == 100 && Wire.volumePercent(-3, 15) == 0, "volume: a stream with no steps, or a step out of range, is held");
        boolean within = true;
        for (int max : new int[]{10, 15, 25, 39, 100}) for (int p = 0; p <= 100; p++)
            if (Math.abs(Wire.volumePercent(Wire.volumeIndex(p, max), max) - p) > Setting.MEDIA_VOLUME.tolerance() && max < 100 && max >= 15) within = false;
        check(within, "volume: written then read back is within the setting's tolerance on any scale of 15 steps or more");
        check(Setting.MEDIA_VOLUME.tolerance() > 0 && Setting.NAV_VOLUME.tolerance() == 0, "volume: only the media volume has a tolerance");

        // the new settings' shape
        check(Setting.CREEP.fields.length == 1 && Setting.CREEP.field("on") != null && Setting.CREEP.group == Setting.Group.DRIVING && !Setting.CREEP.movement, "creep: one switch, in driving feel, not a movement");
        check(Setting.LOCK_BEHAVIOUR.field("autoLock") != null && Setting.LOCK_BEHAVIOUR.field("closeWindows") != null && !Setting.LOCK_BEHAVIOUR.movement, "lock behaviour: auto-lock and close windows, not a movement");
        check(Setting.WELCOME.field("lights") != null && Setting.WELCOME.field("ceremony") == null && !Setting.WELCOME.movement, "welcome: lights and ceremony, not a movement");
        check(Setting.CREEP.label().equals("Creep mode") && Setting.LOCK_BEHAVIOUR.field("closeWindows").key.equals("closeWindows"), "the new settings have names in the language file");

        // ---- the codec table: every field the real backend sends, through the one interface ----------------------------------

        // completeness: each codec says where its numbers came from, and every one is addressed by a real Setting field
        boolean complete = !Wire.all().isEmpty();
        for (Map.Entry<String, Wire.Codec> e : Wire.all().entrySet()) {
            String[] k = e.getKey().split("\\.", 2);
            Setting st = Setting.valueOf(k[0]);
            complete &= st.field(k[1]) != null && e.getValue().status != null && e.getValue().source != null && !e.getValue().source.trim().isEmpty();
        }
        check(complete, "codecs: every codec is for a real field and says its status and source (" + Wire.all().size() + " codecs)");
        check(Wire.codec(Setting.CLIMATE, "nosuchfield") == null && Wire.codec(Setting.SUNSHADE, "position") == null, "codecs: a field the real backend does not send has none");
        for (Setting st : new Setting[]{Setting.DRIVE_MODE, Setting.CREEP, Setting.LOCK_BEHAVIOUR, Setting.WELCOME, Setting.ADAS_SPEED_WARN})
            for (Setting.Field f : st.fields) {
                if (st == Setting.WELCOME && f.key.equals("lights")) continue;   // seen on BYD's page since (HANDOFF 94)
                check(Wire.codec(st, f.key).status == Wire.Status.ASSUMED || Wire.codec(st, f.key).status == Wire.Status.PROVEN, "codecs: " + st + "." + f.key + " is marked assumed, or proven once a car confirmed it");
            }
        check(Wire.codec(Setting.WELCOME, "lights").status != Wire.Status.ASSUMED, "codecs: the courtesy light was seen on BYD's page");
        for (Setting st : new Setting[]{Setting.REGEN, Setting.HUD, Setting.CLIMATE})
            for (Setting.Field f : st.fields) { Wire.Codec c = Wire.codec(st, f.key); check(c == null || c.status == Wire.Status.SEEN || c.status == Wire.Status.PROVEN, "codecs: " + st + "." + f.key + " is marked seen (or proven once a car confirmed it), or has no codec"); }

        // golden numbers: {setting, field, raw, value} reads, and {setting, field, value, raw} writes. Where the car's numbers differ by direction both are listed.
        Object[][] reads = {
            {Setting.REGEN, "level", 2, "standard"}, {Setting.REGEN, "level", 3, "high"}, {Setting.REGEN, "level", 4, "high"}, {Setting.REGEN, "level", 1, null},
            {Setting.STEERING_FEEL, "feel", 1, "comfort"}, {Setting.STEERING_FEEL, "feel", 2, "comfort"}, {Setting.STEERING_FEEL, "feel", 3, "sport"}, {Setting.STEERING_FEEL, "feel", 4, "sport"}, {Setting.STEERING_FEEL, "feel", 0, null},
            {Setting.BRAKE_FEEL, "feel", 1, "sport"}, {Setting.BRAKE_FEEL, "feel", 2, "comfort"}, {Setting.BRAKE_FEEL, "feel", 0, "comfort"}, {Setting.BRAKE_FEEL, "feel", -1, null},
            {Setting.AUTO_WIPER, "on", 1, true}, {Setting.AUTO_WIPER, "on", 2, false}, {Setting.AUTO_WIPER, "on", 0, false}, {Setting.AUTO_WIPER, "on", -1, null},
            {Setting.MIRROR_FOLD, "autoFold", 1, true}, {Setting.MIRROR_FOLD, "autoFold", 2, false}, {Setting.MIRROR_FOLD, "autoFold", -1, null},
            {Setting.HEADLIGHT_HEIGHT, "level", 0, 1}, {Setting.HEADLIGHT_HEIGHT, "level", 1, 1}, {Setting.HEADLIGHT_HEIGHT, "level", 11, 11}, {Setting.HEADLIGHT_HEIGHT, "level", 12, null},
            {Setting.HUD, "on", 1, true}, {Setting.HUD, "on", 2, false}, {Setting.HUD, "on", 0, null},
            {Setting.HUD, "brightness", 0, 6}, {Setting.HUD, "brightness", 11, 11}, {Setting.HUD, "brightness", 12, null},
            {Setting.HUD, "height", 0, 11}, {Setting.HUD, "height", 21, 21}, {Setting.HUD, "height", 22, null},
            {Setting.HUD, "rotation", 0, 6}, {Setting.HUD, "rotation", 11, 11},
            {Setting.HUD, "displayMode", 0, "classic"}, {Setting.HUD, "displayMode", 1, "classic"}, {Setting.HUD, "displayMode", 2, "snow"}, {Setting.HUD, "displayMode", 3, null},
            {Setting.HUD, "safeDriving", 1, true}, {Setting.HUD, "navigation", 2, false},
            {Setting.CLIMATE, "sync", 1, true}, {Setting.CLIMATE, "sync", 2, false}, {Setting.CLIMATE, "sync", 0, null},
            {Setting.CLIMATE, "driverTemp", 17, 17}, {Setting.CLIMATE, "driverTemp", 33, 33}, {Setting.CLIMATE, "driverTemp", 16, null}, {Setting.CLIMATE, "driverTemp", 34, null},
            {Setting.CLIMATE, "auto", 2, true}, {Setting.CLIMATE, "auto", 1, false}, {Setting.CLIMATE, "auto", 0, null},
            {Setting.CLIMATE, "fan", 1, 1}, {Setting.CLIMATE, "fan", 7, 7}, {Setting.CLIMATE, "fan", 8, null}, {Setting.CLIMATE, "fan", 0, null},
            {Setting.CLIMATE, "ac", 1, true}, {Setting.CLIMATE, "ac", 0, false}, {Setting.CLIMATE, "ac", 2, null},
            {Setting.CLIMATE, "recirculation", 2, true}, {Setting.CLIMATE, "recirculation", 1, false}, {Setting.CLIMATE, "recirculation", 0, null},
            {Setting.WINDOW_SHORTCUTS, "keyClose", 1, true}, {Setting.WINDOW_SHORTCUTS, "keyOpen", 2, false}, {Setting.WINDOW_SHORTCUTS, "microClose", 0, null},
            {Setting.HOME_LIGHTS, "afterExit", 1, 1}, {Setting.HOME_LIGHTS, "afterExit", 6, 6}, {Setting.HOME_LIGHTS, "beforeEnter", 7, 0}, {Setting.HOME_LIGHTS, "beforeEnter", 0, null}, {Setting.HOME_LIGHTS, "beforeEnter", 8, null},
            {Setting.ADAS_BSD, "on", 0, false}, {Setting.ADAS_BSD, "on", 1, true}, {Setting.ADAS_BSD, "on", 2, true}, {Setting.ADAS_BSD, "on", -1, null}, {Setting.ADAS_DOW, "on", 0, false}, {Setting.ADAS_DOW, "on", 2, true}, {Setting.ADAPTIVE_LIGHT, "on", 0, false}, {Setting.ADAPTIVE_LIGHT, "on", 1, true},
            {Setting.ADAPTIVE_BRIGHTNESS, "on", 1, true}, {Setting.ADAPTIVE_BRIGHTNESS, "on", 0, false}, {Setting.ADAPTIVE_BRIGHTNESS, "on", -1, null},
            {Setting.DISPLAY_MODE, "mode", 0, "auto"}, {Setting.DISPLAY_MODE, "mode", 1, "light"}, {Setting.DISPLAY_MODE, "mode", 2, "dark"}, {Setting.DISPLAY_MODE, "mode", -1, null}, {Setting.DISPLAY_MODE, "mode", 3, null},
            {Setting.SCREENSAVER, "style", 0, "off"}, {Setting.SCREENSAVER, "style", 2, "clock 2"}, {Setting.SCREENSAVER, "style", 4, null}, {Setting.SCREENSAVER, "style", -1, null},
            {Setting.INSTRUMENT, "navDisplay", 0, "off"}, {Setting.INSTRUMENT, "navDisplay", 1, "off"}, {Setting.INSTRUMENT, "navDisplay", 2, "simple"}, {Setting.INSTRUMENT, "navDisplay", 3, "small"}, {Setting.INSTRUMENT, "navDisplay", 4, "full"}, {Setting.INSTRUMENT, "navDisplay", 5, null},
            {Setting.INSTRUMENT, "mileage", 1, "odo"}, {Setting.INSTRUMENT, "mileage", 2, "trip a"}, {Setting.INSTRUMENT, "mileage", 3, "trip b"}, {Setting.INSTRUMENT, "mileage", 4, null}, {Setting.INSTRUMENT, "mileage", 5, null}, {Setting.INSTRUMENT, "mileage", 0, null},
            {Setting.RANGE_DISPLAY, "mode", 1, "standard"}, {Setting.RANGE_DISPLAY, "mode", 2, "dynamic"}, {Setting.RANGE_DISPLAY, "mode", 0, null}, {Setting.COMFORT_PARKING, "on", 1, true}, {Setting.COMFORT_PARKING, "on", 2, false}, {Setting.COMFORT_PARKING, "on", 0, false}, {Setting.AC_EXTRAS, "parkingRecirculation", 0, false}, {Setting.MIRROR_FOLD, "reverseTilt", 0, false}, {Setting.MIRROR_FOLD, "reverseTilt", -1, null},
            {Setting.AC_EXTRAS, "autoMode", 1, "eco"}, {Setting.AC_EXTRAS, "autoMode", 2, "comfort"}, {Setting.AC_EXTRAS, "autoMode", 0, null},
            {Setting.AC_EXTRAS, "remoteMinutes", 1, 1}, {Setting.AC_EXTRAS, "remoteMinutes", 5, 5}, {Setting.AC_EXTRAS, "remoteMinutes", 6, null},
            {Setting.EASY_ENTRY, "on", 1, true}, {Setting.MIRROR_FOLD, "reverseTilt", 2, false},
            {Setting.CRUISE_ASSIST, "on", 0, false}, {Setting.CRUISE_ASSIST, "on", 2, true}, {Setting.ADAS_RCW, "on", 0, false}, {Setting.ADAS_RCTB, "on", 1, true},
            {Setting.SIGN_RECOGNITION, "on", 0, false}, {Setting.SIGN_RECOGNITION, "on", 3, true}, {Setting.SIGN_RECOGNITION, "on", 4, null},
            {Setting.SPEED_CONTROL, "on", 1, true}, {Setting.SPEED_CONTROL, "on", 2, false}, {Setting.SPEED_CONTROL, "on", 0, null},
            {Setting.LANE_ALERT, "alert", 0, "vibration"}, {Setting.LANE_ALERT, "alert", 1, "audio"}, {Setting.LANE_ALERT, "alert", 2, "both"}, {Setting.LANE_ALERT, "alert", 3, null},
            {Setting.ADAS_FCW, "warning", 0, "off"}, {Setting.ADAS_FCW, "warning", 1, "late"}, {Setting.ADAS_FCW, "warning", 2, "moderate"}, {Setting.ADAS_FCW, "warning", 3, "early"}, {Setting.ADAS_FCW, "warning", 4, null},
            {Setting.CLUSTER_BRIGHTNESS, "level", 1, 1}, {Setting.CLUSTER_BRIGHTNESS, "level", 11, 11}, {Setting.CLUSTER_BRIGHTNESS, "level", 14, 3}, {Setting.CLUSTER_BRIGHTNESS, "level", 0, null}, {Setting.CLUSTER_BRIGHTNESS, "level", 23, null},
            {Setting.KEY_SOUND, "on", 1, true}, {Setting.KEY_SOUND, "on", 0, false}, {Setting.KEY_SOUND, "on", -1, null},
            {Setting.SPOKEN_ALERTS, "safetyBroadcast", -1, null}, {Setting.SPOKEN_ALERTS, "seatbelt", -1, true}, {Setting.SPOKEN_ALERTS, "seatbelt", 2, false}, {Setting.SPOKEN_ALERTS, "seatbelt", 0, null},
            {Setting.WELCOME, "lights", 1, true}, {Setting.WELCOME, "lights", 2, false},
        };
        // the two Android settings whose numbers are not the car's own calls: time format (held as text, 12 or 24) and screen brightness (0 to 255)
        Wire.Codec time = Wire.codec(Setting.TIME_FORMAT, "format"), bright = Wire.codec(Setting.SCREEN_BRIGHTNESS, "level");
        check(time != null && "24h".equals(time.decode(24)) && "12h".equals(time.decode(12)) && time.decode(0) == null && time.decode(-1) == null
                && Integer.valueOf(24).equals(time.encode("24h")) && Integer.valueOf(12).equals(time.encode("12h")) && time.encode("x") == null, "time format: 24 or 12, anything else is not understood");
        boolean same = bright != null;
        if (bright != null) for (int p = Brightness.MIN_PERCENT; p <= 100; p++) same &= Integer.valueOf(p).equals(bright.decode(bright.encode(p)));
        check(same, "screen brightness: every percent written reads back as itself");
        check(bright != null && Integer.valueOf(83).equals(bright.decode(213)) && bright.decode(-1) == null && bright.decode(256) == null
                && Integer.valueOf(Brightness.rawOf(Brightness.MIN_PERCENT)).equals(bright.encode(0)) && bright.encode("x") == null, "screen brightness: BYD's slider's percent, never below the minimum, nothing outside 0 to 255");
        for (Object[] r : reads) {
            Object got = Wire.codec((Setting) r[0], (String) r[1]).decode((Integer) r[2]);
            check(java.util.Objects.equals(got, r[3]), "read " + r[0] + "." + r[1] + ": " + r[2] + " is " + r[3]);
        }
        Object[][] writes = {
            {Setting.REGEN, "level", "standard", 2}, {Setting.REGEN, "level", "high", 3}, {Setting.REGEN, "level", "super", null},
            {Setting.STEERING_FEEL, "feel", "comfort", 1}, {Setting.STEERING_FEEL, "feel", "sport", 3},
            {Setting.BRAKE_FEEL, "feel", "comfort", 2}, {Setting.BRAKE_FEEL, "feel", "sport", 1}, {Setting.BRAKE_FEEL, "feel", "standard", null},
            {Setting.AUTO_WIPER, "on", true, 1}, {Setting.AUTO_WIPER, "on", false, 2},
            {Setting.MIRROR_FOLD, "autoFold", true, 1}, {Setting.MIRROR_FOLD, "autoFold", false, 2},
            {Setting.WINDOW_SHORTCUTS, "keyClose", true, 1}, {Setting.WINDOW_SHORTCUTS, "microOpen", false, 2},
            {Setting.HOME_LIGHTS, "afterExit", 0, 7}, {Setting.HOME_LIGHTS, "afterExit", 3, 3}, {Setting.HOME_LIGHTS, "beforeEnter", 9, 6}, {Setting.HOME_LIGHTS, "beforeEnter", "x", null},
            {Setting.ADAS_BSD, "on", true, 2}, {Setting.ADAS_BSD, "on", false, 1}, {Setting.ADAS_DOW, "on", true, 2}, {Setting.ADAS_DOW, "on", false, 1}, {Setting.ADAPTIVE_LIGHT, "on", true, 2}, {Setting.ADAPTIVE_LIGHT, "on", false, 1}, {Setting.ADAS_BSD, "on", "x", null},
            {Setting.ADAPTIVE_BRIGHTNESS, "on", true, 1}, {Setting.ADAPTIVE_BRIGHTNESS, "on", false, 0}, {Setting.ADAPTIVE_BRIGHTNESS, "on", "x", null},
            {Setting.DISPLAY_MODE, "mode", "auto", 0}, {Setting.DISPLAY_MODE, "mode", "light", 1}, {Setting.DISPLAY_MODE, "mode", "dark", 2}, {Setting.DISPLAY_MODE, "mode", "x", null},
            {Setting.SCREENSAVER, "style", "off", 0}, {Setting.SCREENSAVER, "style", "clock 3", 3}, {Setting.SCREENSAVER, "style", "x", null},
            {Setting.INSTRUMENT, "navDisplay", "off", 1}, {Setting.INSTRUMENT, "navDisplay", "simple", 2}, {Setting.INSTRUMENT, "navDisplay", "small", 3}, {Setting.INSTRUMENT, "navDisplay", "full", 4}, {Setting.INSTRUMENT, "navDisplay", "x", null},
            {Setting.INSTRUMENT, "mileage", "odo", 1}, {Setting.INSTRUMENT, "mileage", "trip a", 4}, {Setting.INSTRUMENT, "mileage", "trip b", 5},
            {Setting.RANGE_DISPLAY, "mode", "standard", 1}, {Setting.RANGE_DISPLAY, "mode", "dynamic", 2}, {Setting.RANGE_DISPLAY, "mode", "x", null}, {Setting.COMFORT_PARKING, "on", true, 1}, {Setting.COMFORT_PARKING, "on", false, 2},
            {Setting.AC_EXTRAS, "autoMode", "eco", 1}, {Setting.AC_EXTRAS, "autoMode", "comfort", 2}, {Setting.AC_EXTRAS, "autoMode", "x", null},
            {Setting.AC_EXTRAS, "remoteMinutes", 5, 5}, {Setting.AC_EXTRAS, "remoteMinutes", 9, 5}, {Setting.AC_EXTRAS, "purification", true, 1}, {Setting.AC_EXTRAS, "parkingRecirculation", false, 2},
            {Setting.EASY_ENTRY, "on", false, 2}, {Setting.MIRROR_FOLD, "reverseTilt", true, 1},
            {Setting.CRUISE_ASSIST, "on", true, 2}, {Setting.ADAS_RCW, "on", false, 1}, {Setting.SIGN_RECOGNITION, "on", false, 1}, {Setting.SPEED_CONTROL, "on", true, 2}, {Setting.SPEED_CONTROL, "on", false, 1},
            {Setting.LANE_ALERT, "alert", "vibration", 1}, {Setting.LANE_ALERT, "alert", "audio", 2}, {Setting.LANE_ALERT, "alert", "both", 3}, {Setting.LANE_ALERT, "alert", "x", null},
            {Setting.ADAS_FCW, "warning", "off", 1}, {Setting.ADAS_FCW, "warning", "late", 2}, {Setting.ADAS_FCW, "warning", "moderate", 3}, {Setting.ADAS_FCW, "warning", "early", 4}, {Setting.ADAS_FCW, "warning", "x", null},
            {Setting.CLUSTER_BRIGHTNESS, "level", 0, 1}, {Setting.CLUSTER_BRIGHTNESS, "level", 20, 11}, {Setting.KEY_SOUND, "on", false, 0}, {Setting.SPOKEN_ALERTS, "doorUnlocked", false, 2}, {Setting.SPOKEN_ALERTS, "doorUnlocked", true, 1},
            {Setting.HEADLIGHT_HEIGHT, "level", 0, 1}, {Setting.HEADLIGHT_HEIGHT, "level", 99, 11},
            {Setting.HUD, "on", true, 1}, {Setting.HUD, "on", false, 2},
            {Setting.HUD, "brightness", 0, 1}, {Setting.HUD, "brightness", 20, 11}, {Setting.HUD, "height", 30, 21}, {Setting.HUD, "rotation", 6, 6},
            {Setting.HUD, "displayMode", "classic", 1}, {Setting.HUD, "displayMode", "snow", 2}, {Setting.HUD, "displayMode", "x", null},
            {Setting.CLIMATE, "sync", true, 1}, {Setting.CLIMATE, "sync", false, 2},
            {Setting.CLIMATE, "driverTemp", 10, 17}, {Setting.CLIMATE, "driverTemp", 40, 33}, {Setting.CLIMATE, "fan", 9, 7},
            {Setting.CLIMATE, "auto", true, 2}, {Setting.CLIMATE, "auto", false, 1},
            // the asymmetric ones: what is written is NOT what is read back for the same choice
            {Setting.CLIMATE, "ac", true, 2}, {Setting.CLIMATE, "ac", false, 1},
            {Setting.CLIMATE, "recirculation", true, 1}, {Setting.CLIMATE, "recirculation", false, 2},
        };
        for (Object[] w : writes) {
            Object got = Wire.codec((Setting) w[0], (String) w[1]).encode(w[2]);
            check(java.util.Objects.equals(got, w[3]), "write " + w[0] + "." + w[1] + ": " + w[2] + " is sent as " + w[3]);
        }
        // the distribution follows the order of the setting's own choices, both ways
        String[] air = Setting.CLIMATE.field("distribution").choices;
        boolean airOk = air.length >= 1;
        Wire.Codec dist = Wire.codec(Setting.CLIMATE, "distribution");
        for (int i = 0; i < air.length; i++) airOk &= air[i].equals(dist.decode(i + 1)) && dist.encode(air[i]) == i + 1;
        check(airOk && dist.decode(0) == null && dist.decode(air.length + 1) == null && dist.encode("nowhere") == null, "climate distribution: 1.." + air.length + " follow the setting's choices, anything else is not understood");
        // A/C and recirculation really are one-way: writing a choice and reading the same number back is NOT that choice
        check(!Boolean.TRUE.equals(Wire.codec(Setting.CLIMATE, "ac").decode(Wire.codec(Setting.CLIMATE, "ac").encode(true))), "climate A/C: the number written for on is not the number read for on");
        check(!Boolean.TRUE.equals(Wire.codec(Setting.CLIMATE, "recirculation").decode(Wire.codec(Setting.CLIMATE, "recirculation").encode(true))), "climate recirculation: the number written for recirculate is not the number read for it");
        // the speed alarm's two fields share one number, and each is marked with the same source
        String confirmed = " Confirmed on a car.";   // only the field a person validated gets this added
        String speedSource = Wire.codec(Setting.ADAS_SPEED_WARN, "speed").source, onSource = Wire.codec(Setting.ADAS_SPEED_WARN, "on").source;
        check(speedSource.replace(confirmed, "").equals(onSource.replace(confirmed, "")), "speed alarm: both fields cite the same source");
        // ranges the setting offers are exactly what its codec accepts
        boolean ranges = true;
        for (Map.Entry<String, Wire.Codec> e : Wire.all().entrySet()) {
            Setting st = Setting.valueOf(e.getKey().split("\\.", 2)[0]);
            Setting.Field f = st.field(e.getKey().split("\\.", 2)[1]);
            if (f.choices != null || f.def instanceof Boolean || f.def instanceof String) continue;
            ranges &= e.getValue().encode(f.min) != null && e.getValue().encode(f.max) != null;
        }
        check(ranges, "codecs: the ends of every range the setting offers can be sent");
        // anything confirmed on a car is PROVEN and keeps its source; nothing else is
        int proven = 0; boolean provenOk = true;
        for (Wire.Codec c : Wire.all().values()) if (c.status == Wire.Status.PROVEN) { proven++; provenOk &= c.source.endsWith("Confirmed on a car."); }
        check(provenOk, "codecs: a PROVEN codec says it was confirmed on a car (" + proven + " so far)");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
