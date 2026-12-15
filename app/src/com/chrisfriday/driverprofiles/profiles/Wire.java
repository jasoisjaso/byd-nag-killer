package com.chrisfriday.driverprofiles.profiles;

/**
 * How the settings the real backend added in the twenty-first pass are written to and read from the car: the numbers on the wire,
 * kept in one place with no Android in it so they can be unit-tested on the Mac.
 */
public final class Wire {
    private Wire() {}

    /** How far a codec's numbers are trusted. Same words as a Vehicle definition's setting status. */
    public enum Status { PROVEN, SEEN, ASSUMED }

    public interface Decode { Object of(int raw); }
    public interface Encode { Integer of(Object value); }

    /** The numbers of one field of one Setting, and where they come from. */
    public static final class Codec {
        public final Status status;
        public final String source;
        private final Decode decode;
        private final Encode encode;
        Codec(Status status, String source, Decode decode, Encode encode) { this.status = status; this.source = source; this.decode = decode; this.encode = encode; }
        /** The value for a number the car answered; null when the number is not understood. */
        public Object decode(int raw) { return decode.of(raw); }
        /** The number to send for a value; null when it cannot be sent. */
        public Integer encode(Object value) { return encode.of(value); }
    }

    /** The codec of a field, or null when the real backend has none for it. */
    public static Codec codec(Setting s, String field) { return table().get(s.name() + "." + field); }

    /** Every codec, by "SETTING.field". */
    public static java.util.Map<String, Codec> all() { return java.util.Collections.unmodifiableMap(table()); }

    private static java.util.Map<String, Codec> table;

    private static synchronized java.util.Map<String, Codec> table() {
        if (table != null) return table;
        java.util.Map<String, Codec> t = new java.util.LinkedHashMap<>();
        final String page = "Recorded by the maintainer.";
        final String hvac = "Recorded by the maintainer.";
        final Status E = Status.SEEN, A = Status.ASSUMED;

        // one call, one value
        put(t, Setting.REGEN, "level", E, page + ": 2 Standard, 3 High (4 Super is other markets)",
                raw -> raw == 2 ? "standard" : raw == 3 || raw == 4 ? "high" : null, v -> number(v, "standard", 2, "high", 3));
        put(t, Setting.STEERING_FEEL, "feel", E, page + ": 1 Comfort, 3 Sport",
                raw -> raw == 1 || raw == 2 ? "comfort" : raw == 3 || raw == 4 ? "sport" : null, v -> number(v, "comfort", 1, "sport", 3));
        put(t, Setting.BRAKE_FEEL, "feel", E, page + ": writes 2 Comfort, 1 Sport; reads 1 as Sport and every other number as Comfort",
                raw -> raw == 1 ? "sport" : raw >= 0 ? "comfort" : null, v -> number(v, "comfort", 2, "sport", 1));
        put(t, Setting.AUTO_WIPER, "on", E, page + ": 1 on, 2 off written; reads 1 as on, anything else not negative as off",
                raw -> raw < 0 ? null : (Object) (raw == 1), ON_OFF_WRITE);
        put(t, Setting.MIRROR_FOLD, "autoFold", E, page + ": 1 on, 2 off written; reads 1 as on, anything else not negative as off",
                raw -> raw < 0 ? null : (Object) (raw == 1), ON_OFF_WRITE);
        put(t, Setting.HEADLIGHT_HEIGHT, "level", E, page + ": 1 to 11, shown as (value - 1) / 2; reads 0 as 1",
                raw -> raw == 0 ? (Object) 1 : raw >= 1 && raw <= 11 ? (Object) raw : null, held(1, 11));

        put(t, Setting.WINDOW_SHORTCUTS, "keyClose", E, page + " (Vehicle > Locks): 1 on, 2 off; reads 1 as on, 2 as off", ON_OFF_READ, ON_OFF_WRITE);
        put(t, Setting.WINDOW_SHORTCUTS, "keyOpen", E, page + " (Vehicle > Locks): 1 on, 2 off; reads 1 as on, 2 as off", ON_OFF_READ, ON_OFF_WRITE);
        put(t, Setting.WINDOW_SHORTCUTS, "microClose", E, page + " (Vehicle > Locks): 1 on, 2 off; reads 1 as on, 2 as off", ON_OFF_READ, ON_OFF_WRITE);
        put(t, Setting.WINDOW_SHORTCUTS, "microOpen", E, page + " (Vehicle > Locks): 1 on, 2 off; reads 1 as on, 2 as off", ON_OFF_READ, ON_OFF_WRITE);
        put(t, Setting.HOME_LIGHTS, "afterExit", E, page + " (Vehicle > Light, Headlights after Exit): 1 to 6 steps of 10 s, 7 off", Wire::homeLightRead, Wire::homeLightWrite);
        put(t, Setting.HOME_LIGHTS, "beforeEnter", E, page + " (Vehicle > Light, Headlights before Enter): 1 to 6 steps of 10 s, 7 off", Wire::homeLightRead, Wire::homeLightWrite);
        final String assist = "Recorded by the maintainer.";
        put(t, Setting.ADAS_BSD, "on", A, assist + " (setBlindMonitorState, read getBlindMonitorState1)", ASSIST_READ, ASSIST_WRITE);
        put(t, Setting.ADAS_DOW, "on", A, assist + " (setOpenDoorAlertState, read getOpenDoorAlertState)", ASSIST_READ, ASSIST_WRITE);
        put(t, Setting.ADAPTIVE_LIGHT, "on", A, assist + " (setAiDistanceLightState, read getAiDistanceLight2B4State)", ASSIST_READ, ASSIST_WRITE);
        // HANDOFF 94: the rest of BYD's ADAS pages. The same family as the three above (written 1 off and 2 on, read 0 off and 1 or 2 on)
        final String assist94 = "Recorded by the maintainer.";
        for (Setting s : new Setting[]{Setting.CRUISE_ASSIST, Setting.ADAS_RCW, Setting.ADAS_FCTA, Setting.ADAS_RCTA, Setting.ADAS_RCTB})
            put(t, s, "on", A, assist94, ASSIST_READ, ASSIST_WRITE);
        put(t, Setting.SIGN_RECOGNITION, "on", A, assist94 + " (the page reads getTrafficSignRecognize316State here: 1 to 3 on, 4 unavailable; a car with CAN message 141 or 137 uses another getter, see BydParts.signals)",
                raw -> raw == 0 ? Boolean.FALSE : raw >= 1 && raw <= 3 ? (Object) Boolean.TRUE : null, ASSIST_WRITE);
        put(t, Setting.SPEED_CONTROL, "on", E, "Recorded by the maintainer.",
                raw -> raw == 1 ? Boolean.TRUE : raw == 2 ? (Object) Boolean.FALSE : null, ASSIST_WRITE);
        put(t, Setting.LANE_ALERT, "alert", E, "Recorded by the maintainer.",
                raw -> raw == 0 ? "vibration" : raw == 1 ? "audio" : raw == 2 ? (Object) "both" : null, v -> number(v, "vibration", 1, "audio", 2, "both", 3));
        put(t, Setting.ADAS_FCW, "warning", E, "Recorded by the maintainer.",
                raw -> raw == 0 ? "off" : raw == 1 ? "late" : raw == 2 ? "moderate" : raw == 3 ? (Object) "early" : null, v -> number(v, "off", 1, "late", 2, "moderate", 3, "early", 4));
        put(t, Setting.CLUSTER_BRIGHTNESS, "level", E, page + " (Vehicle > Instrument, Brightness on the cabin service): writes 1 to 11 for 0 to 100 percent; reads the same, or 12 to 22 for the same eleven levels",
                raw -> raw >= 1 && raw <= 11 ? (Object) raw : raw >= 12 && raw <= 22 ? (Object) (raw - 11) : null, held(1, 11));
        put(t, Setting.KEY_SOUND, "on", E, "Recorded by the maintainer.",
                raw -> raw == 1 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null, v -> v instanceof Boolean ? (Boolean) v ? 1 : 0 : null);
        final String spoken = "Recorded by the maintainer.";
        for (Setting.Field f : Setting.SPOKEN_ALERTS.fields)
            put(t, Setting.SPOKEN_ALERTS, f.key, E, spoken + (f.key.equals("safetyBroadcast") ? "" : (f.key.equals("driverMonitor") ? "; a key the car has not written yet (-1) shows as off, BYD's page default for this one" : "; a key the car has not written yet (-1) shows as on")),
                    f.key.equals("safetyBroadcast") ? ON_OFF_READ : f.key.equals("driverMonitor") ? raw -> raw == -1 ? Boolean.FALSE : ON_OFF_READ.of(raw) : raw -> raw == -1 ? Boolean.TRUE : ON_OFF_READ.of(raw), v -> v instanceof Boolean ? (Boolean) v ? 1 : 2 : null);
        final String sys = "Recorded by the maintainer.";
        put(t, Setting.DISPLAY_MODE, "mode", E, sys + " (Mode, global ui_night_mode): Dark 2, Light 1, Auto 0, the same numbers both ways",
                raw -> raw == 0 ? "auto" : raw == 1 ? "light" : raw == 2 ? (Object) "dark" : null, v -> number(v, "auto", 0, "light", 1, "dark", 2));
        put(t, Setting.SCREENSAVER, "style", E, sys + " (Screensaver, global byd_screensaver_mode): 0 off, 1 to 3 Clock 1 to 3, the same numbers both ways",
                raw -> raw == 0 ? "off" : raw >= 1 && raw <= 3 ? (Object) ("clock " + raw) : null, v -> number(v, "off", 0, "clock 1", 1, "clock 2", 2, "clock 3", 3));
        put(t, Setting.ADAPTIVE_BRIGHTNESS, "on", E, sys + " (Adaptive Brightness, system multimedia_brightness_linkage, written by the shell user): 1 on, 0 off; -1 means the setting does not exist",
                raw -> raw == 1 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null, v -> v instanceof Boolean ? (Boolean) v ? 1 : 0 : null);
        put(t, Setting.INSTRUMENT, "navDisplay", A, "Recorded by the maintainer.",
                raw -> raw == 0 || raw == 1 ? "off" : raw == 2 ? "simple" : raw == 3 ? "small" : raw == 4 ? (Object) "full" : null, v -> number(v, "off", 1, "simple", 2, "small", 3, "full", 4));
        put(t, Setting.INSTRUMENT, "mileage", E, page + " (Vehicle > Instrument, Always Display Mileage on the cabin service): READ 1 ODO, 2 TRIP A, 3 TRIP B (seen on the car 2026-12-15: tapping the second item reads back 2); WRITTEN 1 ODO, 4 TRIP A, 5 TRIP B. BYD's page (InstrumentFragment.e0) sends the first number of each item and shows the second: ODO 1/1, TRIP HEV 2/4, TRIP EV 3/5, TRIP A 4/2, TRIP B 5/3. Writing 2 or 3 asks for TRIP HEV or TRIP EV, which a car without a hybrid battery ignores (the car returned 0 and did not change, 2026-12-15). Read 4 and 5 are those two, hybrids only, so they are not mapped",
                raw -> raw == 1 ? "odo" : raw == 2 ? "trip a" : raw == 3 ? (Object) "trip b" : null, v -> number(v, "odo", 1, "trip a", 4, "trip b", 5));
        put(t, Setting.RANGE_DISPLAY, "mode", E, page + " (Energy > Energy Management, Range Display Mode on the body service): 1 Standard, 2 Dynamic, the same numbers both ways",
                raw -> raw == 1 ? "standard" : raw == 2 ? (Object) "dynamic" : null, v -> number(v, "standard", 1, "dynamic", 2));
        put(t, Setting.COMFORT_PARKING, "on", E, page + " (Vehicle > Intelligent Chassis): 1 on, 2 off; reads 1 as on, anything else not negative as off", LENIENT_READ, ON_OFF_WRITE);
        put(t, Setting.AC_EXTRAS, "autoMode", E, page + " (Vehicle > A/C, A/C Auto Mode): 1 ECO, 2 Comfort",
                raw -> raw == 1 ? "eco" : raw == 2 ? (Object) "comfort" : null, v -> number(v, "eco", 1, "comfort", 2));
        put(t, Setting.AC_EXTRAS, "remoteMinutes", E, page + " (Vehicle > A/C, Remote A/C Schedule): 1 to 5 for 10, 15, 20, 25 and 30 minutes",
                raw -> raw >= 1 && raw <= 5 ? (Object) raw : null, held(1, 5));
        put(t, Setting.AC_EXTRAS, "purification", E, page + " (Vehicle > A/C, Automatic Purification): 1 on, 2 off; reads 1 as on, anything else not negative as off", LENIENT_READ, ON_OFF_WRITE);
        put(t, Setting.AC_EXTRAS, "parkingRecirculation", E, page + " (Vehicle > A/C, Auto Internal Circulation upon Parking): 1 on, 2 off; reads 1 as on, anything else not negative as off", LENIENT_READ, ON_OFF_WRITE);
        put(t, Setting.AC_EXTRAS, "callFanReduction", A, "Seen: BYD's page sends 1 for on (Vehicle > A/C, Auto Fan Speed Reduction During Bluetooth Calls). ASSUMED: 2 for off, as every other switch, and read through getACBTWind (the interface has no getter of the setter's own name; BYD has one setter per platform: this page sent S4E3)",
                LENIENT_READ, ON_OFF_WRITE);
        put(t, Setting.MIRROR_FOLD, "reverseTilt", A, "Seen: BYD's page sends 1 for on (Vehicle > Comfort Driving, Tilt While Reversing). ASSUMED: 2 for off, and the read through getRearViewMirrorFlip as the Atto 3 Evo's page does",
                LENIENT_READ, ON_OFF_WRITE);
        put(t, Setting.EASY_ENTRY, "on", E, page + " (Vehicle > Comfort Driving, Automatic Driver Seat): 1 on, 2 off", ON_OFF_READ, ON_OFF_WRITE);

        // the other two Android settings: not calls on the car, but numbers the app writes all the same
        put(t, Setting.TIME_FORMAT, "format", E, "Recorded by the maintainer.",
                raw -> raw == 24 ? "24h" : raw == 12 ? (Object) "12h" : null, v -> number(v, "24h", 24, "12h", 12));
        put(t, Setting.SCREEN_BRIGHTNESS, "level", E, "Recorded by the maintainer.",
                raw -> Brightness.percentOf(raw) < 0 ? null : (Object) Brightness.percentOf(raw), v -> v instanceof Number ? Brightness.rawOf(((Number) v).intValue()) : null);

        // HUD
        final String hud = page + " (Settings > Vehicle > HUD)";
        put(t, Setting.HUD, "on", E, hud + ": 1 on, 2 off", ON_OFF_READ, ON_OFF_WRITE);
        put(t, Setting.HUD, "brightness", E, hud + ": 1 to 11; reads 0 as 6", level(1, 11, 6), held(1, 11));
        put(t, Setting.HUD, "height", E, hud + ": 1 to 21; reads 0 as 11", level(1, 21, 11), held(1, 21));
        put(t, Setting.HUD, "rotation", E, hud + ": 1 to 11; reads 0 as 6", level(1, 11, 6), held(1, 11));
        put(t, Setting.HUD, "displayMode", E, hud + ": 1 classic, 2 snow; reads 1 and below as classic",
                raw -> raw <= 1 ? "classic" : raw == 2 ? "snow" : null, v -> number(v, "classic", 1, "snow", 2));
        put(t, Setting.HUD, "safeDriving", E, hud + ": 1 on, 2 off", ON_OFF_READ, ON_OFF_WRITE);
        put(t, Setting.HUD, "navigation", E, hud + ": 1 on, 2 off", ON_OFF_READ, ON_OFF_WRITE);

        // issue 11: nothing below has been seen on a BYD screen or a car
        t.put(key(Setting.DRIVE_MODE, "mode"), new Codec(A, "Recorded by the maintainer.", Wire::driveMode, Wire::driveModeWrite));
        t.put(key(Setting.CREEP, "on"), new Codec(A, "ASSUMED to match BYD's sibling switches (1 on, 2 off); SPEC once said the reverse", Wire::onOff, Wire::onOffWrite));
        t.put(key(Setting.LOCK_BEHAVIOUR, "autoLock"), new Codec(A, "ASSUMED 1 on, 2 off, as creep", Wire::onOff, Wire::onOffWrite));
        t.put(key(Setting.LOCK_BEHAVIOUR, "closeWindows"), new Codec(A, "ASSUMED 1 on, 2 off, as creep", Wire::onOff, Wire::onOffWrite));
        t.put(key(Setting.WELCOME, "lights"), new Codec(E, page + " (Vehicle > Light, Intelligent Courtesy Light): 1 on, 2 off, and the page shows it on at 1", ON_OFF_READ, ON_OFF_WRITE));
        t.put(key(Setting.ADAS_SPEED_WARN, "on"), new Codec(A, "BYD's own Settings code (SPEED_REMINDER_*): 60 to 240 km/h, 241 off; not run", Wire::speedAlarmOn, Wire::speedAlarmOffWrite));
        t.put(key(Setting.ADAS_SPEED_WARN, "speed"), new Codec(A, "BYD's own Settings code (SPEED_REMINDER_*): 60 to 240 km/h, 241 off; not run", Wire::speed, Wire::speedWrite));

        // climate
        final String[] air = Setting.CLIMATE.field("distribution").choices;
        Decode temp = raw -> raw >= 17 && raw <= 33 ? (Object) raw : null;
        Decode auto = raw -> raw == 2 ? Boolean.TRUE : raw == 1 ? (Object) Boolean.FALSE : null;
        Encode autoW = v -> Boolean.TRUE.equals(v) ? 2 : 1;
        put(t, Setting.CLIMATE, "sync", E, hvac + ": 1 synced, 2 separate, the same numbers both ways",
                raw -> raw == 1 ? Boolean.TRUE : raw == 2 ? (Object) Boolean.FALSE : null, v -> Boolean.TRUE.equals(v) ? 1 : 2);
        put(t, Setting.CLIMATE, "driverTemp", E, hvac + ": whole degrees Celsius, 17 to 33", temp, held(17, 33));
        put(t, Setting.CLIMATE, "passengerTemp", E, hvac + ": whole degrees Celsius, 17 to 33", temp, held(17, 33));
        put(t, Setting.CLIMATE, "auto", E, hvac + ": 2 auto, 1 manual, the same numbers both ways", auto, autoW);
        put(t, Setting.CLIMATE, "fan", E, hvac + ": 1 to 7", raw -> raw >= 1 && raw <= 7 ? (Object) raw : null, held(1, 7));
        put(t, Setting.CLIMATE, "distribution", E, hvac + ": 1 to 7 in the order of the setting's choices",
                raw -> raw >= 1 && raw <= air.length ? air[raw - 1] : null,
                v -> { for (int i = 0; i < air.length; i++) if (air[i].equals(v)) return i + 1; return null; });
        put(t, Setting.CLIMATE, "ac", E, hvac + ": ASYMMETRIC. Writes 2 on, 1 off; reads 1 on, 0 off",
                raw -> raw == 1 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null, v -> Boolean.TRUE.equals(v) ? 2 : 1);
        put(t, Setting.CLIMATE, "recirculation", E, hvac + ": ASYMMETRIC. Writes 1 recirculate, 2 fresh; reads 2 recirculate, 1 fresh",
                raw -> raw == 2 ? Boolean.TRUE : raw == 1 ? (Object) Boolean.FALSE : null, v -> Boolean.TRUE.equals(v) ? 1 : 2);
        for (String k : PROVEN_ON_CAR) {
            Codec c = t.get(k);
            if (c == null) throw new IllegalStateException("PROVEN_ON_CAR names no codec: " + k);
            t.put(k, new Codec(Status.PROVEN, c.source + " Confirmed on a car.", c.decode, c.encode));
        }
        table = t;
        return t;
    }

    /**
     * The codecs a person confirmed on a real car with tools/validation/validate-car.py (the field passed its read, car-to-app and app-to-car checks).
     * "SETTING.field", one per line. tools/apply-validation.py adds to the block between the markers; edit it by hand only to take one out.
     */
    private static final String[] PROVEN_ON_CAR = {
            // BEGIN PROVEN_ON_CAR
            "AC_EXTRAS.autoMode",   // 2026-12-09 sealion7-premium-au
            "AC_EXTRAS.parkingRecirculation",   // 2026-12-09 sealion7-premium-au
            "AC_EXTRAS.purification",   // 2026-12-09 sealion7-premium-au
            "AC_EXTRAS.remoteMinutes",   // 2026-12-09 sealion7-premium-au
            "ADAPTIVE_BRIGHTNESS.on",   // 2026-12-15 sealion7-premium-au
            "ADAS_FCW.warning",   // 2026-12-07 sealion7-premium-au
            "ADAS_SPEED_WARN.on",   // 2026-12-09 sealion7-premium-au
            "AUTO_WIPER.on",   // 2026-12-07 sealion7-premium-au
            "BRAKE_FEEL.feel",   // 2026-12-07 sealion7-premium-au
            "CLIMATE.ac",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.auto",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.distribution",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.driverTemp",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.fan",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.passengerTemp",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.recirculation",   // 2026-12-15 sealion7-premium-au
            "CLIMATE.sync",   // 2026-12-15 sealion7-premium-au
            "CLUSTER_BRIGHTNESS.level",   // 2026-12-15 sealion7-premium-au
            "COMFORT_PARKING.on",   // 2026-12-07 sealion7-premium-au
            "DISPLAY_MODE.mode",   // 2026-12-07 sealion7-premium-au
            "EASY_ENTRY.on",   // 2026-12-07 sealion7-premium-au
            "HEADLIGHT_HEIGHT.level",   // 2026-12-07 sealion7-premium-au
            "HOME_LIGHTS.afterExit",   // 2026-12-07 sealion7-premium-au
            "HOME_LIGHTS.beforeEnter",   // 2026-12-07 sealion7-premium-au
            "HUD.brightness",   // 2026-12-07 sealion7-premium-au
            "HUD.displayMode",   // 2026-12-07 sealion7-premium-au
            "HUD.height",   // 2026-12-07 sealion7-premium-au
            "HUD.navigation",   // 2026-12-07 sealion7-premium-au
            "HUD.on",   // 2026-12-07 sealion7-premium-au
            "HUD.rotation",   // 2026-12-07 sealion7-premium-au
            "HUD.safeDriving",   // 2026-12-07 sealion7-premium-au
            "INSTRUMENT.mileage",   // 2026-12-15 sealion7-premium-au
            "INSTRUMENT.navDisplay",   // 2026-12-15 sealion7-premium-au
            "KEY_SOUND.on",   // 2026-12-07 sealion7-premium-au
            "LANE_ALERT.alert",   // 2026-12-07 sealion7-premium-au
            "MIRROR_FOLD.autoFold",   // 2026-12-07 sealion7-premium-au
            "RANGE_DISPLAY.mode",   // 2026-12-07 sealion7-premium-au
            "REGEN.level",   // 2026-12-07 sealion7-premium-au
            "SCREENSAVER.style",   // 2026-12-07 sealion7-premium-au
            "SCREEN_BRIGHTNESS.level",   // 2026-12-07 sealion7-premium-au
            "SIGN_RECOGNITION.on",   // 2026-12-07 sealion7-premium-au
            "STEERING_FEEL.feel",   // 2026-12-07 sealion7-premium-au
            "TIME_FORMAT.format",   // 2026-12-15 sealion7-premium-au
            "WELCOME.lights",   // 2026-12-07 sealion7-premium-au
            "WINDOW_SHORTCUTS.keyClose",   // 2026-12-09 sealion7-premium-au
            "WINDOW_SHORTCUTS.keyOpen",   // 2026-12-09 sealion7-premium-au
            "WINDOW_SHORTCUTS.microClose",   // 2026-12-09 sealion7-premium-au
            "WINDOW_SHORTCUTS.microOpen",   // 2026-12-09 sealion7-premium-au
            // END PROVEN_ON_CAR
    };

    private static String key(Setting s, String field) { return s.name() + "." + field; }

    private static void put(java.util.Map<String, Codec> t, Setting s, String field, Status st, String source, Decode d, Encode e) {
        t.put(key(s, field), new Codec(st, source, d, e));
    }

    /** The number for a choice, from pairs of (choice, number); null for a choice that is not listed. (A chained ?: of ints would unbox the null.) */
    private static Integer number(Object v, Object... pairs) {
        for (int i = 0; i < pairs.length; i += 2) if (pairs[i].equals(v)) return (Integer) pairs[i + 1];
        return null;
    }

    /** 1 on, 2 off as the HUD's switches were SEEN to be, so changing {@link #ON} and {@link #OFF} (the unproven switches) cannot move them. */
    private static final Decode ON_OFF_READ = raw -> raw == 1 ? Boolean.TRUE : raw == 2 ? (Object) Boolean.FALSE : null;
    private static final Encode ON_OFF_WRITE = v -> Boolean.TRUE.equals(v) ? 1 : 2;
    /** 1 on, 2 off written; a state the car has not set yet (0) reads as off, as the auto wipers do. Used where BYD's page does not gate the row on the state reading 1 or 2. */
    private static final Decode LENIENT_READ = raw -> raw < 0 ? null : (Object) (raw == 1);
    /** The assist service's switches: written 1 off and 2 on, read 0 off and 1 or 2 on (the same family as lane assist, which reads 0 off and writes 1 off). */
    private static final Decode ASSIST_READ = raw -> raw == 0 ? Boolean.FALSE : raw == 1 || raw == 2 ? (Object) Boolean.TRUE : null;
    private static final Encode ASSIST_WRITE = v -> v instanceof Boolean ? (Boolean) v ? 2 : 1 : null;

    /** lo to hi as they are; 0 means {@code whenZero} (a level the car has not set yet). */
    private static Decode level(int lo, int hi, int whenZero) { return raw -> raw == 0 ? (Object) whenZero : raw >= lo && raw <= hi ? (Object) raw : null; }

    /** A whole number held to lo..hi; anything that is not a number cannot be sent. */
    private static Encode held(int lo, int hi) { return v -> v instanceof Number ? Math.max(lo, Math.min(hi, ((Number) v).intValue())) : null; }

    // ---- the on/off convention of the unproven switches -----------------------------------------

    public static final int ON = 1, OFF = 2;   // the ASSUMED switches only: creep, lock behaviour, welcome. The ones seen on BYD's pages have their own literals.

    /** 1 on, 2 off; anything else is not understood. */
    public static Object onOff(int raw) { return raw == ON ? Boolean.TRUE : raw == OFF ? (Object) Boolean.FALSE : null; }

    /** True is 1, false is 2; anything that is not a switch value cannot be sent. */
    public static Integer onOffWrite(Object v) { return v instanceof Boolean ? (Boolean) v ? ON : OFF : null; }

    // ---- headlights after exit / before entering ------------------------------------------------

    /** The car's step 1 to 6 is that many times 10 seconds, and 7 is off, which the setting calls step 0. Anything else (0 included, a car that has not set it) is not understood. */
    public static Object homeLightRead(int raw) { return raw >= 1 && raw <= 6 ? (Object) raw : raw == 7 ? (Object) 0 : null; }

    /** Step 0 to 6 as the car's number: 0 (off) is 7. */
    public static Integer homeLightWrite(Object v) {
        if (!(v instanceof Number)) return null;
        int n = Math.max(0, Math.min(6, ((Number) v).intValue()));
        return n == 0 ? 7 : n;
    }

    // ---- drive mode ------------------------------------------------------------------------------

    /** In the car's numbering: the position plus one is the value. Muddy (5) and Sand (6) are the car's, and not offered here. */
    public static final String[] DRIVE_MODES = {"normal", "eco", "sport", "snow"};

    public static Object driveMode(int raw) { return raw >= 1 && raw <= DRIVE_MODES.length ? DRIVE_MODES[raw - 1] : null; }

    public static Integer driveModeWrite(Object v) {
        for (int i = 0; i < DRIVE_MODES.length; i++) if (DRIVE_MODES[i].equals(v)) return i + 1;
        return null;
    }

    // ---- speed alarm -----------------------------------------------------------------------------

    public static final int SPEED_MIN = 60, SPEED_MAX = 240, SPEED_OFF = 241, SPEED_DEFAULT = 120;

    /** On when the car holds a speed, off at 241. */
    public static Object speedAlarmOn(int raw) { return raw >= SPEED_MIN && raw <= SPEED_MAX ? Boolean.TRUE : raw == SPEED_OFF ? (Object) Boolean.FALSE : null; }

    /** Only "off" is a write of its own (241); switching on is done by writing the speed, so this is null for anything else. */
    public static Integer speedAlarmOffWrite(Object on) { return Boolean.FALSE.equals(on) ? SPEED_OFF : null; }

    /** The alarm speed the car holds. While it is off the car holds no speed (241), so the default is shown; the app does not compare it then. */
    public static Object speed(int raw) { return raw >= SPEED_MIN && raw <= SPEED_MAX ? (Object) raw : raw == SPEED_OFF ? (Object) SPEED_DEFAULT : null; }

    /** A whole speed, held to the car's own 60 to 240 (241 is the "off" marker and must never be sent as a speed). */
    public static Integer speedWrite(Object v) {
        return v instanceof Number ? Math.max(SPEED_MIN, Math.min(SPEED_MAX, ((Number) v).intValue())) : null;
    }

    // ---- media volume ----------------------------------------------------------------------------

    /** A percentage as a step of a stream that has {@code max} steps (0 stays 0, 100 is the top step). */
    public static int volumeIndex(int percent, int max) {
        int p = Math.max(0, Math.min(100, percent));
        return Math.max(0, Math.min(max, (p * max + 50) / 100));
    }

    /** The step as a percentage, rounded to the nearest. */
    public static int volumePercent(int index, int max) {
        if (max <= 0) return 0;
        return Math.max(0, Math.min(100, (Math.max(0, Math.min(max, index)) * 100 + max / 2) / max));
    }
}
