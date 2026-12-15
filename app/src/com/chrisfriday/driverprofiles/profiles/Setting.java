package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every car setting a profile can hold (spec section 9, v1: 9.1-9.11, 9.13, 9.14, plus audio 9.18). Adding a later
 * setting (9.12, 9.15-9.22) means adding one row here: its configuration fields, defaults, choices and ranges
 * are declared with it, and the editor, the fake car, the loader and the change detector all read them from here.
 */
public enum Setting {
    // 9.1 ADAS: one row per system so each can be ticked on its own
    ADAS_DMS("adas.dms", Group.ADAS, false, 0, sw("on", true)),
    // the two warnings under driver monitoring, each its own switch on the car (its own service, as the master)
    ADAS_FATIGUE("adas.fatigue", Group.ADAS, false, 0, sw("on", true)),
    ADAS_DISTRACTION("adas.distraction", Group.ADAS, false, 0, sw("on", true)),
    ADAS_LANE("adas.lane", Group.ADAS, false, 0, choice("mode", "alert", "off", "alert", "assist")),
    ADAS_CHIME("adas.chime", Group.ADAS, false, 0, sw("on", true)),
    // 9.20 Speed alarm: BYD's own call takes one number, 60 to 240 km/h, with 241 meaning off (Wire), so it is a switch and a speed
    ADAS_SPEED_WARN("adas.speedwarn", Group.ADAS, false, 0, sw("on", true), range("speed", 60, 240, 120).shown(v -> v + " km/h")),
    ADAS_CPD("adas.cpd", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_AEB("adas.aeb", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_FCTB("adas.fctb", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_ELKA("adas.elka", Group.SAFETY, false, 0, sw("on", true)),
    // Blind Spot Detection and Door Open Warning (Vehicle > ADAS > Safety Assist): safety systems on the car's assist service, like the Alerts but written
    // as ordinary Parts (numbers ASSUMED: BYD's page writes 1 off and 2 on and treats a read of 0 as off and 1 or 2 as on, the family lane assist is in)
    ADAS_BSD("adas.bsd", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_DOW("adas.dow", Group.SAFETY, false, 0, sw("on", true)),
    // The rest of BYD's Safety Assist page, as a real Premium shows it (HANDOFF 94): rear collision warning, forward collision warning (its four choices),
    // front cross traffic alert, rear cross traffic alert and brake. Ordinary Parts on the assist service, like the two above.
    ADAS_RCW("adas.rcw", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_FCW("adas.fcw", Group.SAFETY, false, 0, choice("warning", "moderate", "off", "late", "moderate", "early")),
    ADAS_FCTA("adas.fcta", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_RCTA("adas.rcta", Group.SAFETY, false, 0, sw("on", true)),
    ADAS_RCTB("adas.rctb", Group.SAFETY, false, 0, sw("on", true)),
    // Vehicle > Notifications, Safety Alert Broadcast and the nine Intelligent Broadcast Settings seen on the owner's car (BYD's page has up to twelve rows; Low Fuel, Auto Parking and Do Not Forget Your Phone are left out until a car shows them): what the car says out loud. BYD-private system settings, so
    // written through the on-car helper like Adaptive Brightness. In the Safety group: switching a reminder off asks first.
    SPOKEN_ALERTS("audio.spokenalerts", Group.SAFETY, false, 0, sw("safetyBroadcast", true), sw("powerFail", true), sw("parkingBrake", true),
            sw("doorUnlocked", true), sw("seatbelt", true), sw("leaveNotInP", true), sw("keyBattery", true), sw("nightLight", true), sw("noKey", true),
            sw("driverMonitor", false)),
    DRIVE_MODE("drive.mode", Group.DRIVING, false, 0, choice("mode", "normal", "eco", "normal", "sport", "snow")),
    // ADAS > Driving Assist and the driving-assistance choices on Safety Assist that are not safety systems (HANDOFF 94)
    CRUISE_ASSIST("drive.cruiseassist", Group.DRIVING, false, 0, sw("on", true)),
    SIGN_RECOGNITION("drive.signs", Group.DRIVING, false, 0, sw("on", true)),
    SPEED_CONTROL("drive.speedcontrol", Group.DRIVING, false, 0, sw("on", true)),
    // Lane Departure Assist, Alert Mode: how the car warns (the assist itself is ADAS_LANE)
    LANE_ALERT("drive.lanealert", Group.DRIVING, false, 0, choice("alert", "vibration", "audio", "vibration", "both")),
    // 9.15 Creep mode: a switch (the car's own creep forward when the brake is released)
    CREEP("drive.creep", Group.DRIVING, false, 0, sw("on", true)),
    REGEN("drive.regen", Group.DRIVING, false, 0, choice("level", "standard", "standard", "high")),
    STEERING_FEEL("drive.steering", Group.DRIVING, false, 0, choice("feel", "comfort", "comfort", "sport")),
    // BYD's own page calls these "Steering Assist Mode" and "Brake Assist Mode", each Comfort / Sport
    BRAKE_FEEL("drive.brake", Group.DRIVING, false, 0, choice("feel", "comfort", "comfort", "sport")),
    // As BydHvac has it: whole degrees Celsius 17 to 33 (the car's own limits), fan 1 to 7, and the car's seven air
    // distribution modes in the car's numbering (the position here plus one is the value the car takes).
    CLIMATE("cabin.climate", Group.CABIN, false, Flag.LAST_USED,
            range("driverTemp", 17, 33, 22).shown(v -> v + "\u00b0"), range("passengerTemp", 17, 33, 22).shown(v -> v + "\u00b0"), sw("sync", true), range("fan", 1, 7, 3),
            choice("distribution", "face", Styles.AIR),
            sw("ac", true), sw("recirculation", false), sw("auto", true)),
    SEAT_CLIMATE("cabin.seatclimate", Group.CABIN, false, Flag.LAST_USED,
            choice("driverHeat", "off", "off", "low", "high"), choice("driverVent", "off", "off", "low", "high"),
            choice("passengerHeat", "off", "off", "low", "high"), choice("passengerVent", "off", "off", "low", "high")),
    WHEEL_HEAT("cabin.wheelheat", Group.CABIN, false, Flag.LAST_USED,
            choice("level", "off", "off", "low", "high")),
    AMBIENT("cabin.ambient", Group.CABIN, false, 0,
            // As BYD's own screen (My Car > Ambient Light) has it: the lit area, a colour that is an INDEX into the car's
            // palette (1 to 127 on the largest; never RGB, see AmbientPalette) and brightness 0 to 5 (0 = dark).
            choice("area", "whole", "whole", "front", "rear"), range("colour", 1, 127, 16), range("brightness", 0, 5, 3),
            sw("dynamicMulticolour", false), choice("dynamicStyle", Styles.DYNAMIC[0], Styles.DYNAMIC),
            sw("rhythm", false), choice("rhythmStyle", Styles.RHYTHM[0], Styles.RHYTHM)),
    // As BYD's own page (Settings > Vehicle > HUD) has it: levels, not percentages. The page shows height as level - 11
    // (-10..+10) and the angle as (level - 6) x 0.4 degrees; the defaults are the middles the page itself falls back to.
    HUD("cabin.hud", Group.CABIN, false, 0,
            sw("on", true), range("brightness", 1, 11, 6),
            // Automatic brightness is not a call on the car: the app itself moves the level between Minimum and Maximum from the light outside
            // (HudAuto), and the Brightness above is then only where it starts. Kept in the app's own settings (HudAutoBrightness).
            sw("autoBrightness", false), range("autoMinimum", 1, 11, 3), range("autoMaximum", 1, 11, 9),
            range("height", 1, 21, 11).shown(v -> signed(v - 11)),
            range("rotation", 1, 11, 6).shown(v -> degrees((v - 6) * 4)),
            choice("displayMode", "classic", "classic", "snow"), sw("navigation", true), sw("safeDriving", true)),
    // 9.21 Centre screen brightness, as a percent like BYD's own slider (System > Display > Brightness). It is an Android
    // setting on this car (Settings.System screen_brightness, 0..255), not a call on the car's adapter.
    SCREEN_BRIGHTNESS("cabin.screenbrightness", Group.CABIN, false, 0, range("level", 5, 100, 70).shown(v -> v + "%")),
    // 9.18 Audio: one row each so volume, nav volume, equaliser and sound effect can be ticked on their own
    MEDIA_VOLUME("audio.volume", Group.AUDIO, false, 0, range("level", 0, 100, 30)),
    NAV_VOLUME("audio.navvolume", Group.AUDIO, false, 0, range("level", 0, 100, 50)),
    EQUALIZER("audio.eq", Group.AUDIO, false, 0, choice("preset", Styles.EQ[0], Styles.EQ)),
    SOUND_EFFECT("audio.effect", Group.AUDIO, false, 0, choice("effect", Styles.EFFECT[0], Styles.EFFECT)),
    // 9.17 Instrument cluster theme and 9.23 cluster centre display: lists are placeholders until the car's own are read
    CLUSTER_THEME("cabin.clustertheme", Group.CABIN, false, 0, choice("theme", Styles.CLUSTER_THEME[0], Styles.CLUSTER_THEME)),
    CLUSTER_CENTRE("cabin.clustercentre", Group.CABIN, false, 0, choice("content", Styles.CLUSTER_CENTRE[0], Styles.CLUSTER_CENTRE)),
    // 9b.8 (eleventh pass, ran in BYD's own Settings): prompt sound style is Standard / Brand. The prompt volume sibling is unresolved, so it is not offered.
    PROMPT_SOUND("audio.promptsound", Group.AUDIO, false, 0, choice("style", "standard", "standard", "brand")),
    // Headlight aim, as BYD's Vehicle > Light page has it: the car takes 1..11 and the page shows (value - 1) / 2 as
    // "Level" 0 to 5 in half steps.
    HEADLIGHT_HEIGHT("body.headlightheight", Group.BODY, false, 0,
            range("level", 1, 11, 1).shown(v -> ((v - 1) / 2) + ((v - 1) % 2 == 0 ? "" : ".5"))),
    // 9b.4, as BYD's Comfort Driving page has it: one switch, "Auto Wiper"
    AUTO_WIPER("body.autowiper", Group.BODY, false, 0, sw("on", true)),
    // 9.19 Lock behaviour: two switches, both the car's own settings
    LOCK_BEHAVIOUR("body.lockbehaviour", Group.BODY, false, 0, sw("autoLock", true), sw("closeWindows", true)),
    // 9.22 BYD's Intelligent Courtesy Light
    WELCOME("cabin.welcome", Group.CABIN, false, 0, sw("lights", true)),
    MIRROR_FOLD("body.mirrorfold", Group.BODY, false, 0,
            sw("autoFold", true), sw("reverseTilt", false)),
    WINDOW_SHORTCUTS("body.windowshortcuts", Group.BODY, false, 0,
            sw("keyClose", true), sw("keyOpen", false), sw("microClose", true), sw("microOpen", false)),
    // 9b.4 Headlights after exit / before entering, as the Vehicle > Light page has them: 10 s steps, 6 steps, and the lowest position is off
    HOME_LIGHTS("body.homelights", Group.BODY, false, 0,
            range("afterExit", 0, 6, 1).shown(Setting::delay), range("beforeEnter", 0, 6, 1).shown(Setting::delay)),
    // 9b.3 Comfort Parking (Vehicle > Intelligent Chassis): one switch
    COMFORT_PARKING("drive.comfortparking", Group.DRIVING, false, 0, sw("on", true)),
    // Adaptive Front Light (Vehicle > ADAS > Safety Assist): the headlights follow other traffic; a lighting feature, so not a safety system for the confirmation rule
    ADAPTIVE_LIGHT("body.adaptivelight", Group.BODY, false, 0, sw("on", true)),
    // Instrument cluster (Vehicle > Instrument): what the navigation display shows, and which mileage is always shown
    INSTRUMENT("cabin.instrument", Group.CABIN, false, 0,
            choice("navDisplay", "off", "off", "simple", "small", "full"), choice("mileage", "odo", "odo", "trip a", "trip b")),
    // Vehicle > Instrument, Brightness: the car takes 1 to 11 and the page shows (value - 1) x 10 percent
    CLUSTER_BRIGHTNESS("cabin.clusterbrightness", Group.CABIN, false, 0, range("level", 1, 11, 8).shown(v -> (v - 1) * 10 + "%")),
    // Vehicle > Notifications, System Key Sound: the Android system setting sound_effects_enabled
    KEY_SOUND("audio.keysound", Group.AUDIO, false, 0, sw("on", true)),
    // System > Display, Mode: the Android global setting ui_night_mode, as BYD's own page writes it (Dark 2, Light 1, Auto 0). Needs WRITE_SECURE_SETTINGS.
    DISPLAY_MODE("cabin.displaymode", Group.CABIN, false, 0, choice("mode", "auto", "auto", "light", "dark")),
    // System > Display, Screensaver: the global setting byd_screensaver_mode (0 off, 1 to 3 Clock 1 to 3). Needs WRITE_SECURE_SETTINGS.
    SCREENSAVER("cabin.screensaver", Group.CABIN, false, 0, choice("style", "off", "off", "clock 1", "clock 2", "clock 3")),
    // System > Display, Adaptive Brightness: the BYD-private system setting multimedia_brightness_linkage (1 on, 0 off). An ordinary app cannot write it, even with
    // WRITE_SECURE_SETTINGS, so the write goes through the car's shell (CarShell.run); it is offered only once the car has let the app's key in.
    ADAPTIVE_BRIGHTNESS("cabin.adaptivebrightness", Group.CABIN, false, 0, sw("on", true)),
    // System > System, Time Format: the Android system setting time_12_24
    TIME_FORMAT("cabin.timeformat", Group.CABIN, false, 0, choice("format", "24h", "24h", "12h")),
    // Range Display Mode (Energy > Energy Management): how the instrument range is worked out, Standard or Dynamic
    RANGE_DISPLAY("cabin.rangedisplay", Group.CABIN, false, 0, choice("mode", "standard", "standard", "dynamic")),
    // 9b.6 A/C extras, as the Vehicle > A/C page has them: Auto mode ECO / Comfort, how long a remote A/C start runs (steps of 5 from 10 min), and three switches
    AC_EXTRAS("cabin.acextras", Group.CABIN, false, 0,
            choice("autoMode", "eco", "eco", "comfort"), range("remoteMinutes", 1, 5, 1).shown(v -> (5 + 5 * v) + " min"),
            sw("purification", false), sw("parkingRecirculation", false), sw("callFanReduction", false)),
    SUNSHADE("body.sunshade", Group.BODY, false, 0, range("position", 0, 100, 0).shown(v -> v <= 0 ? "Closed" : v >= 100 ? "Open" : "Part open").ends("Closed", "Open")),
    // 9.16 Easy entry / exit: configuration only (the car moves the seat itself when the door opens), so not a movement setting
    EASY_ENTRY("body.easyentry", Group.BODY, false, 0,
            sw("on", true), range("entryDistance", 0, 100, 50), range("exitDistance", 0, 100, 50)),
    SEAT_POSITION("body.seat", Group.BODY, true, Flag.READ_ONLY,
            range("horizontal", 0, 100, 50), range("backrest", 0, 100, 40), range("height", 0, 100, 30),
            range("headrestH", 0, 100, 50), range("headrestV", 0, 100, 50), range("legholder", 0, 100, 20),
            range("sitpoint", 0, 100, 50), range("lumbar", 0, 100, 30),
            // "saved" = go to the positions stored in the profile; "position 1" / "position 2" = ask the car to recall its own
            // seat memory (BYD's own Position 1 / 2 button, setting.resetSeatParamsDriver). The car then decides where the
            // seat goes, so the stored numbers are not compared with anything.
            choice("recall", "saved", "saved", "position 1", "position 2")),
    MIRROR_POSITION("body.mirrors", Group.BODY, true, Flag.READ_ONLY,
            range("xLeft", 0, 100, 50), range("yLeft", 0, 100, 50), range("xRight", 0, 100, 50), range("yRight", 0, 100, 50));

    public enum Group {
        ADAS, SAFETY, DRIVING, CABIN, AUDIO, BODY;
        /** In the language in use (key "group.<NAME>"). */
        public String label() { return Lang.t("group." + name()); }
    }

    /** Traits a setting can have. */
    static final class Flag {
        static final int LAST_USED = 1, READ_ONLY = 2;
        private Flag() {}
    }

    /** Styles the car offers for ambient lighting's "Dynamic multi-colour" and "Rhythm Ambient" modes. */
    static final class Styles {
        /**
         * BYD's own labels (spec 9.9), IN THE CAR'S ORDER: the value the car takes is the position here plus one
         * (My Car's AmbientLightView3D; value 1 was seen live as "Sea and Stars" / "Distinctive"). The two lists differ.
         */
        static final String[] DYNAMIC = {"Sea and stars", "Tropical Flair", "Colorful Spectra"};
        static final String[] RHYTHM = {"Distinctive Charm", "Sea and stars", "Tropical Flair", "Colorful Spectra"};
        /**
         * Equaliser presets and sound effects: placeholders until the car's own lists are read (phase 6 probe).
         * Same as ambient styles: replace with the car's wording, keep the first entry as the default.
         */
        /** BYDAutoAcDevice.AC_WINDMODE_*: 1 face, 2 face+foot, 3 foot, 4 foot+defrost, 5 defrost, 6 face+foot+defrost, 7 face+defrost. */
        static final String[] AIR = {"face", "face+feet", "feet", "feet+windscreen", "windscreen", "face+feet+windscreen", "face+windscreen"};
        static final String[] EQ = {"custom", "acoustic", "dynamic", "soft", "speech"};
        static final String[] EFFECT = {"whole", "driver", "front passenger", "rear", "surround", "custom"};
        /** Instrument cluster themes and what the cluster's centre shows: placeholders until the car's own lists are read. */
        static final String[] CLUSTER_THEME = {"default", "classic", "sport", "eco"};
        static final String[] CLUSTER_CENTRE = {"default", "navigation", "media", "driving info"};
        private Styles() {}
    }

    /** One value inside a setting's configuration: what it is, what it can be, and what it is by default. */
    public static final class Field {
        public enum Kind { SWITCH, CHOICE, RANGE }

        public final String key;
        public final Kind kind;
        public final Object def;
        /** CHOICE: the options, in order. */
        public final String[] choices;
        /** RANGE: the lowest and highest value. */
        public final int min, max;
        /** RANGE: how the car's own screen words a value (null = the number itself). */
        private Shown shown;

        public interface Shown { String of(int value); }

        Field shown(Shown s) { this.shown = s; return this; }

        /** RANGE: words for the two ends of the slider, shown under it (null = none). */
        public String lowEnd, highEnd;

        Field ends(String low, String high) { this.lowEnd = low; this.highEnd = high; return this; }

        /** The value as the driver reads it on the car's own screen. */
        public String show(int value) { return shown == null ? String.valueOf(value) : shown.of(value); }

        private Field(String key, Kind kind, Object def, String[] choices, int min, int max) {
            this.key = key;
            this.kind = kind;
            this.def = def;
            this.choices = choices;
            this.min = min;
            this.max = max;
        }
    }

    private static Field sw(String key, boolean def) { return new Field(key, Field.Kind.SWITCH, def, null, 0, 0); }
    private static Field choice(String key, String def, String... options) { return new Field(key, Field.Kind.CHOICE, def, options, 0, 0); }
    private static Field range(String key, int min, int max, int def) { return new Field(key, Field.Kind.RANGE, def, null, min, max); }

    /** The home-light delay step as the page words it: the step times 10 seconds, and the lowest step is off. */
    private static String delay(int v) { return v == 0 ? "Off" : v * 10 + " s"; }

    private static String signed(int v) { return v > 0 ? "+" + v : String.valueOf(v); }

    /** Tenths of a degree as BYD's HUD page writes them: 0°, 0.8°, -1.2°, 2°. */
    private static String degrees(int tenths) {
        int t = Math.abs(tenths);
        return (tenths < 0 ? "-" : "") + t / 10 + (t % 10 == 0 ? "" : "." + t % 10) + "\u00b0";
    }

    /** Motors stop a little short or long; a read-back this close counts as a match. */
    public static final int MOVEMENT_TOLERANCE = 3;

    public final String key;
    public final Group group;
    /** Seat, mirror and steering movement: only under the safety rules (spec 4.4). The sunshade is NOT one: it applies whatever the gear (spec 4.4, 9.10). */
    public final boolean movement;
    /** Can follow whatever the driver last used instead of fixed values (climate, seat climate, wheel heat). */
    public final boolean lastUsedCapable;
    /** The editor shows the saved values as text and offers "Save current", not a control per value (seat, mirrors). */
    public final boolean readOnlySaved;
    /** Every value in the configuration, in the order the car reports them. */
    public final Field[] fields;

    Setting(String key, Group group, boolean movement, int flags, Field... fields) {
        this.key = key;
        this.group = group;
        this.movement = movement;
        this.lastUsedCapable = (flags & Flag.LAST_USED) != 0;
        this.readOnlySaved = (flags & Flag.READ_ONLY) != 0;
        this.fields = fields;
    }

    /** The name the driver reads, in the language in use (key "setting.<key>"). */
    public String label() { return Lang.t("setting." + key); }

    public boolean isSafety() { return group == Group.SAFETY; }

    /** Whether a saved value switches off braking or lane safety, which the "Loaded" bubble names. The other safety systems load without a reminder (owner's choice). */
    public boolean switchesSafetyOff(Map<String, Object> cfg) {
        boolean named = this == ADAS_AEB || this == ADAS_FCTB || this == ADAS_RCTB || this == ADAS_ELKA;
        return named && Boolean.FALSE.equals(cfg.get("on"));
    }

    /** How far a read-back may be from what was written and still count as a match. */
    public int tolerance() {
        if (this == MEDIA_VOLUME) return VOLUME_TOLERANCE;   // a percentage becomes a whole step of the car's volume scale and reads back as the nearest percentage
        return movement || this == SUNSHADE ? MOVEMENT_TOLERANCE : 0;   // the shade travels, so it also stops a little short or long
    }

    /** One step of a volume scale of 15 steps is about 7 percent, so a read-back within half of that is the same step. */
    public static final int VOLUME_TOLERANCE = 4;

    public Field field(String fieldKey) {
        for (Field f : fields) if (f.key.equals(fieldKey)) return f;
        return null;
    }

    /** A fresh configuration with every value at its default. */
    public Map<String, Object> defaults() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Field f : fields) out.put(f.key, f.def);
        return out;
    }

    /** The car's seat memory slot a seat configuration asks for (1 or 2), or 0 when it holds positions of its own. */
    public static int recallSlot(Map<String, Object> cfg) {
        Object r = cfg == null ? null : cfg.get("recall");
        return "position 1".equals(r) ? 1 : "position 2".equals(r) ? 2 : 0;
    }

    /** Bring a configuration saved by an earlier version up to the current shape. */
    public void migrate(Map<String, Object> cfg) {
        if (this == AMBIENT) {
            rescale(cfg, "brightness", 5);
            // the car has no on/off of its own: a saved "off" is brightness 0
            if (Boolean.FALSE.equals(cfg.remove("on"))) cfg.put("brightness", 0);
            // The colour used to be a free RGB value, which the car cannot take: it becomes the nearest colour of the car's
            // largest palette. The per-zone overrides go too: the car has one lit area with one colour and brightness.
            Object rgb = cfg.remove("color");
            if (rgb instanceof Number && !(cfg.get("colour") instanceof Number)) cfg.put("colour", AmbientPalette.nearest(6, ((Number) rgb).intValue()));
            for (String k : new String[]{"frontColor", "rearColor", "frontBrightness", "rearBrightness"}) cfg.remove(k);
            if (!cfg.isEmpty() && !(cfg.get("area") instanceof String)) cfg.put("area", "whole");
            for (String k : new String[]{"dynamicStyle", "rhythmStyle"}) if ("Colorful spectrum".equals(cfg.get(k))) cfg.put(k, "Colorful Spectra");
        }
        if (this == CLIMATE) for (String k : new String[]{"driverTemp", "passengerTemp"}) {   // the car's own limits are 17 to 33
            Object t = cfg.get(k);
            if (t instanceof Number) cfg.put(k, Math.max(17, Math.min(33, ((Number) t).intValue())));
        }
        // the audio lists were placeholders until the car's own were read: anything saved with an old word becomes the car's default
        if (this == EQUALIZER && cfg.containsKey("preset") && !java.util.Arrays.asList(Styles.EQ).contains(cfg.get("preset"))) cfg.put("preset", Styles.EQ[0]);
        if (this == SOUND_EFFECT && cfg.containsKey("effect") && !java.util.Arrays.asList(Styles.EFFECT).contains(cfg.get("effect"))) cfg.put("effect", Styles.EFFECT[0]);
        if (this == ADAS_SPEED_WARN && !cfg.isEmpty() && !(cfg.get("speed") instanceof Number)) cfg.put("speed", defaults().get("speed"));   // saved before the alarm speed existed
        if (this == BRAKE_FEEL && "standard".equals(cfg.get("feel"))) cfg.put("feel", "comfort");   // the car's own word for it
        if (this == HUD) {
            // Levels, not percentages: brightness 1-11, height 1-21, rotation 1-11 (spec 9.11)
            rescale(cfg, "brightness", 11);
            rescale(cfg, "height", 21);
            rescale(cfg, "rotation", 11);
            cfg.remove("content");   // was a guess (speed / speed+nav / nav); the car has the two content switches instead
        }
        if (this == AMBIENT) {
            // Ambient lighting used to be one "mode" (single / multicolour / music / follows drive mode). The car's
            // own screen has two separate switches instead, Dynamic multi-colour and Rhythm Ambient.
            Object mode = cfg.remove("mode");
            if ("multicolour".equals(mode)) cfg.put("dynamicMulticolour", Boolean.TRUE);
            if ("music".equals(mode)) cfg.put("rhythm", Boolean.TRUE);
        }
    }

    /** Profiles saved before a setting moved from 0-100 to the car's own levels: a value above the new top is scaled down. */
    private static void rescale(Map<String, Object> cfg, String key, int top) {
        Object v = cfg.get(key);
        if (!(v instanceof Number)) return;
        int n = ((Number) v).intValue();
        if (n > top) cfg.put(key, Math.max(1, Math.min(top, Math.round(n * top / 100f))));
        else if (n < 1 && top > 5) cfg.put(key, 1);
    }

    public static Setting byKey(String key) {
        for (Setting s : values()) if (s.key.equals(key)) return s;
        return null;
    }
}
