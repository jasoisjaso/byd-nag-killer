package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Mac-side tests for the Setting schema. The "golden" values below are the defaults, choices and ranges as they were
 * before the schema existed: saved profiles depend on these exact keys and values, so they must not drift.
 */
public class SettingSchemaTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> o = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    static Map<Setting, Map<String, Object>> golden() {
        Map<Setting, Map<String, Object>> g = new java.util.EnumMap<>(Setting.class);
        for (Setting s : new Setting[]{Setting.ADAS_DMS, Setting.ADAS_FATIGUE, Setting.ADAS_DISTRACTION, Setting.ADAS_CHIME, Setting.ADAS_CPD,
                Setting.ADAS_AEB, Setting.ADAS_FCTB, Setting.ADAS_ELKA}) g.put(s, m("on", Boolean.TRUE));
        g.put(Setting.ADAS_LANE, m("mode", "alert"));
        g.put(Setting.ADAS_SPEED_WARN, m("on", Boolean.TRUE, "speed", 120));   // the alarm speed was added in the twenty-first pass (migrate fills it in for older profiles)
        g.put(Setting.CREEP, m("on", Boolean.TRUE));
        g.put(Setting.LOCK_BEHAVIOUR, m("autoLock", Boolean.TRUE, "closeWindows", Boolean.TRUE));
        g.put(Setting.WELCOME, m("lights", Boolean.TRUE));
        g.put(Setting.DRIVE_MODE, m("mode", "normal"));
        g.put(Setting.REGEN, m("level", "standard"));
        g.put(Setting.STEERING_FEEL, m("feel", "comfort"));
        g.put(Setting.BRAKE_FEEL, m("feel", "comfort"));
        g.put(Setting.CLIMATE, m("driverTemp", 22, "passengerTemp", 22, "sync", Boolean.TRUE, "fan", 3,
                "distribution", "face", "ac", Boolean.TRUE, "recirculation", Boolean.FALSE, "auto", Boolean.TRUE));
        g.put(Setting.SEAT_CLIMATE, m("driverHeat", "off", "driverVent", "off", "passengerHeat", "off", "passengerVent", "off"));
        g.put(Setting.WHEEL_HEAT, m("level", "off"));
        g.put(Setting.AMBIENT, m("area", "whole", "colour", 16, "brightness", 3,
                "dynamicMulticolour", Boolean.FALSE, "dynamicStyle", "Sea and stars",
                "rhythm", Boolean.FALSE, "rhythmStyle", "Distinctive Charm"));
        g.put(Setting.HUD, m("on", Boolean.TRUE, "brightness", 6, "autoBrightness", Boolean.FALSE, "autoMinimum", 3, "autoMaximum", 9, "height", 11, "rotation", 6,
                "displayMode", "classic", "navigation", Boolean.TRUE, "safeDriving", Boolean.TRUE));
        g.put(Setting.PROMPT_SOUND, m("style", "standard"));
        g.put(Setting.SCREEN_BRIGHTNESS, m("level", 70));
        g.put(Setting.HEADLIGHT_HEIGHT, m("level", 1));
        check(Setting.HEADLIGHT_HEIGHT.field("level").show(6).equals("2.5") && Setting.HEADLIGHT_HEIGHT.field("level").show(11).equals("5") && Setting.HEADLIGHT_HEIGHT.field("level").show(1).equals("0"), "headlight height reads as the car's page shows it: 0 to 5 in half steps");
        g.put(Setting.MEDIA_VOLUME, m("level", 30));
        g.put(Setting.NAV_VOLUME, m("level", 50));
        g.put(Setting.EQUALIZER, m("preset", "custom"));
        g.put(Setting.SOUND_EFFECT, m("effect", "whole"));
        g.put(Setting.CLUSTER_THEME, m("theme", "default"));
        g.put(Setting.CLUSTER_CENTRE, m("content", "default"));
        g.put(Setting.AUTO_WIPER, m("on", Boolean.TRUE));
        g.put(Setting.MIRROR_FOLD, m("autoFold", Boolean.TRUE, "reverseTilt", Boolean.FALSE));
        g.put(Setting.ADAS_BSD, m("on", Boolean.TRUE));
        g.put(Setting.ADAS_DOW, m("on", Boolean.TRUE));
        for (Setting s : new Setting[]{Setting.ADAS_RCW, Setting.ADAS_FCTA, Setting.ADAS_RCTA, Setting.ADAS_RCTB, Setting.CRUISE_ASSIST, Setting.SIGN_RECOGNITION, Setting.SPEED_CONTROL, Setting.KEY_SOUND}) g.put(s, m("on", Boolean.TRUE));
        g.put(Setting.ADAS_FCW, m("warning", "moderate"));
        g.put(Setting.LANE_ALERT, m("alert", "vibration"));
        g.put(Setting.CLUSTER_BRIGHTNESS, m("level", 8));
        g.put(Setting.SPOKEN_ALERTS, m("safetyBroadcast", Boolean.TRUE, "powerFail", Boolean.TRUE, "parkingBrake", Boolean.TRUE, "doorUnlocked", Boolean.TRUE, "seatbelt", Boolean.TRUE, "leaveNotInP", Boolean.TRUE, "keyBattery", Boolean.TRUE, "nightLight", Boolean.TRUE, "noKey", Boolean.TRUE, "driverMonitor", Boolean.FALSE));
        g.put(Setting.ADAPTIVE_LIGHT, m("on", Boolean.TRUE));
        g.put(Setting.WINDOW_SHORTCUTS, m("keyClose", Boolean.TRUE, "keyOpen", Boolean.FALSE, "microClose", Boolean.TRUE, "microOpen", Boolean.FALSE));
        g.put(Setting.HOME_LIGHTS, m("afterExit", 1, "beforeEnter", 1));
        g.put(Setting.COMFORT_PARKING, m("on", Boolean.TRUE));
        g.put(Setting.INSTRUMENT, m("navDisplay", "off", "mileage", "odo"));
        g.put(Setting.DISPLAY_MODE, m("mode", "auto"));
        g.put(Setting.SCREENSAVER, m("style", "off"));
        g.put(Setting.ADAPTIVE_BRIGHTNESS, m("on", Boolean.TRUE));
        g.put(Setting.TIME_FORMAT, m("format", "24h"));
        g.put(Setting.RANGE_DISPLAY, m("mode", "standard"));
        g.put(Setting.AC_EXTRAS, m("autoMode", "eco", "remoteMinutes", 1, "purification", Boolean.FALSE, "parkingRecirculation", Boolean.FALSE, "callFanReduction", Boolean.FALSE));
        g.put(Setting.SUNSHADE, m("position", 0));
        g.put(Setting.EASY_ENTRY, m("on", Boolean.TRUE, "entryDistance", 50, "exitDistance", 50));
        g.put(Setting.SEAT_POSITION, m("horizontal", 50, "backrest", 40, "height", 30, "headrestH", 50,
                "headrestV", 50, "legholder", 20, "sitpoint", 50, "lumbar", 30, "recall", "saved"));
        java.util.Map<String, Object> old = m("preset", "jazz"); Setting.EQUALIZER.migrate(old);
        check("custom".equals(old.get("preset")), "migrate: an old placeholder equaliser word becomes the car's default");
        check(Setting.recallSlot(m("recall", "position 2")) == 2 && Setting.recallSlot(m("recall", "saved")) == 0 && Setting.recallSlot(m("horizontal", 5)) == 0, "recall: slot read from the seat configuration");
        g.put(Setting.MIRROR_POSITION, m("xLeft", 50, "yLeft", 50, "xRight", 50, "yRight", 50));
        return g;
    }

    public static void main(String[] args) {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();
        Map<Setting, Map<String, Object>> g = golden();

        boolean all = g.keySet().equals(EnumSet.allOf(Setting.class));
        check(all, "every setting has golden values");
        boolean same = true;
        for (Setting s : Setting.values()) {
            Map<String, Object> d = s.defaults();
            if (!d.equals(g.get(s)) || !new java.util.ArrayList<>(d.keySet()).equals(new java.util.ArrayList<>(g.get(s).keySet()))) {
                same = false;
                System.out.println("  differs: " + s + " " + d + " vs " + g.get(s));
            }
        }
        check(same, "defaults: every key, value and order is exactly what profiles were saved with");

        boolean shape = true;
        for (Setting s : Setting.values()) {
            Set<String> keys = new HashSet<>();
            if (s.fields.length == 0) shape = false;
            for (Setting.Field f : s.fields) {
                if (!keys.add(f.key)) shape = false;
                switch (f.kind) {
                    case CHOICE: if (!Arrays.asList(f.choices).contains(f.def)) shape = false; break;
                    case RANGE: if (!(f.def instanceof Integer) || (Integer) f.def < f.min || (Integer) f.def > f.max || f.min >= f.max) shape = false; break;
                    case SWITCH: if (!(f.def instanceof Boolean)) shape = false; break;
                    default: if (!(f.def instanceof Integer)) shape = false;
                }
                if (!shape) System.out.println("  bad field: " + s + "." + f.key);
            }
        }
        check(shape, "schema: every setting has fields, keys are unique, and each default sits inside its own choices or range");

        // choices and ranges the editor used to hold in its own tables
        check(Arrays.equals(Setting.ADAS_LANE.field("mode").choices, new String[]{"off", "alert", "assist"}), "choices: lane assist");
        check(Arrays.equals(Setting.DRIVE_MODE.field("mode").choices, new String[]{"eco", "normal", "sport", "snow"}), "choices: driving mode");
        check(Arrays.equals(Setting.CLIMATE.field("distribution").choices, new String[]{"face", "face+feet", "feet", "feet+windscreen", "windscreen", "face+feet+windscreen", "face+windscreen"}), "choices: air distribution, the car's seven modes in the car's order");
        check(Setting.HUD.field("content") == null, "head-up display: the guessed 'content' choice is gone (the car has two content switches)");
        check(Setting.HUD.field("height").show(18).equals("+7") && Setting.HUD.field("height").show(11).equals("0") && Setting.HUD.field("height").show(1).equals("-10"), "head-up display: height reads as the car's page shows it (level - 11)");
        check(Setting.HUD.field("rotation").show(8).equals("0.8\u00b0") && Setting.HUD.field("rotation").show(6).equals("0\u00b0") && Setting.HUD.field("rotation").show(1).equals("-2\u00b0"), "head-up display: angle reads in degrees, 0.4 a step");
        check(Arrays.equals(Setting.SEAT_CLIMATE.field("driverVent").choices, new String[]{"off", "low", "high"})
                && Arrays.equals(Setting.WHEEL_HEAT.field("level").choices, new String[]{"off", "low", "high"}), "choices: levels");
        check(Setting.CLIMATE.field("driverTemp").min == 17 && Setting.CLIMATE.field("driverTemp").max == 33
                && Setting.CLIMATE.field("passengerTemp").min == 17 && Setting.CLIMATE.field("fan").min == 1 && Setting.CLIMATE.field("fan").max == 7
                && Setting.SUNSHADE.field("position").min == 0 && Setting.SUNSHADE.field("position").max == 100, "ranges: climate and sunshade");

        // traits that used to be separate lists
        Set<Setting> last = EnumSet.noneOf(Setting.class), ro = EnumSet.noneOf(Setting.class), mv = EnumSet.noneOf(Setting.class);
        for (Setting s : Setting.values()) { if (s.lastUsedCapable) last.add(s); if (s.readOnlySaved) ro.add(s); if (s.movement) mv.add(s); }
        check(last.equals(EnumSet.of(Setting.CLIMATE, Setting.SEAT_CLIMATE, Setting.WHEEL_HEAT)), "last-used: climate, seat climate, wheel heat");
        check(ro.equals(EnumSet.of(Setting.SEAT_POSITION, Setting.MIRROR_POSITION)), "read-only in the editor: seat and mirror positions");
        check(mv.equals(EnumSet.of(Setting.SEAT_POSITION, Setting.MIRROR_POSITION)), "movement: seat and mirrors only; the sunshade applies in any gear");
        check(Setting.SEAT_POSITION.tolerance() == 3 && Setting.SUNSHADE.tolerance() == 3 && Setting.DRIVE_MODE.tolerance() == 0,
                "tolerance: one rule, every movement setting allows motor noise");

        // the fake car starts from the schema
        FakeCarBackend car = new FakeCarBackend();
        check(FakeCarBackend.NOT_ON_THE_PREMIUM.equals(EnumSet.of(Setting.WHEEL_HEAT, Setting.CLUSTER_THEME, Setting.NAV_VOLUME))
                && car.supported().contains(Setting.EASY_ENTRY) && !car.supported().contains(Setting.NAV_VOLUME) && car.supported().contains(Setting.AMBIENT) && car.supported().contains(Setting.HUD),
                "fake car: starts as the AU Premium (no wheel heating, cluster theme or navigation volume; the same list as the test car's fitment profile)");
        for (Setting x : FakeCarBackend.NOT_ON_THE_PREMIUM) car.support(x, true);
        car.support(Setting.WHEEL_HEAT, true);   // the fake car leaves this unsupported by default (not fitted to the Premium trim)
        boolean fake = true;
        for (Setting s : Setting.values()) {
            try {
                if (!car.capability(s).read().equals(g.get(s))) { fake = false; System.out.println("  fake differs: " + s); }
            } catch (CarBackend.CarException e) { fake = false; }
        }
        check(fake, "fake car: starts with exactly the schema's defaults");

        // migration hook
        Map<String, Object> old = m("on", Boolean.TRUE, "mode", "multicolour");
        Setting.AMBIENT.migrate(old);
        check(!old.containsKey("mode") && Boolean.TRUE.equals(old.get("dynamicMulticolour")), "migrate: ambient's old mode is converted");
        // ambient lighting is sent to the car as the car takes it (spec 9.9): a palette index, an area, brightness 0-5
        Setting.Field colour = Setting.AMBIENT.field("colour"), bright = Setting.AMBIENT.field("brightness"), area = Setting.AMBIENT.field("area");
        check(colour != null && colour.kind == Setting.Field.Kind.RANGE && colour.min == 1 && colour.max == 127 && Setting.AMBIENT.field("color") == null,
                "ambient: the colour is a palette index 1-127, not RGB");
        check(bright.min == 0 && bright.max == 5, "ambient: brightness is the car's 0-5");
        check(java.util.Arrays.equals(area.choices, new String[]{"whole", "front", "rear"}), "ambient: lit area is whole, front or rear");
        check(java.util.Arrays.equals(Setting.AMBIENT.field("dynamicStyle").choices, new String[]{"Sea and stars", "Tropical Flair", "Colorful Spectra"})
                && java.util.Arrays.equals(Setting.AMBIENT.field("rhythmStyle").choices, new String[]{"Distinctive Charm", "Sea and stars", "Tropical Flair", "Colorful Spectra"}),
                "ambient: styles are in the car's own order (value = position + 1)");
        check(AmbientPalette.count(3) == 7 && AmbientPalette.count(4) == 31 && AmbientPalette.count(5) == 64 && AmbientPalette.count(6) == 127,
                "ambient palettes: 7, 31, 64 and 127 colours for tiers 3 to 6");
        check(AmbientPalette.fitted(6) && AmbientPalette.fitted(3) && !AmbientPalette.fitted(0) && !AmbientPalette.fitted(8), "ambient: only tiers 3 to 6 mean the car has it");
        check(AmbientPalette.nearest(6, 0xFFFFFF) == 116 && AmbientPalette.rgb(6, 1) == 0xDF85FF && AmbientPalette.rgb(6, 999) == 0x65F0FF, "ambient palette: nearest colour and clamping");
        Map<String, Object> rgb = m("on", Boolean.TRUE, "color", 0x0024EC, "brightness", 80, "frontColor", 0xFF0000, "rearBrightness", 20);
        Setting.AMBIENT.migrate(rgb);
        check(Integer.valueOf(12).equals(rgb.get("colour")) && !rgb.containsKey("color") && !rgb.containsKey("frontColor") && !rgb.containsKey("rearBrightness")
                && Integer.valueOf(4).equals(rgb.get("brightness")) && "whole".equals(rgb.get("area")), "migrate: an RGB ambient colour becomes the nearest palette index, zones become one area");
        Map<String, Object> other = m("mode", "sport");
        Setting.DRIVE_MODE.migrate(other);
        check("sport".equals(other.get("mode")), "migrate: other settings are left alone");
        check(Setting.byKey("cabin.ambient") == Setting.AMBIENT && Setting.byKey("nope") == null, "lookup by key still works");

        // ---- migrations of profiles saved by earlier versions ------------------------------------------------------------------
        // ambient lighting: the older style name, the "music" mode, an empty configuration, and brightness kept when it is already the car's 0-5
        Map<String, Object> styles = m("on", Boolean.TRUE, "dynamicStyle", "Colorful spectrum", "rhythmStyle", "Colorful spectrum");
        Setting.AMBIENT.migrate(styles);
        check("Colorful Spectra".equals(styles.get("dynamicStyle")) && "Colorful Spectra".equals(styles.get("rhythmStyle")), "migrate: ambient's old 'Colorful spectrum' style becomes the car's 'Colorful Spectra'");
        Map<String, Object> keepStyle = m("on", Boolean.TRUE, "dynamicStyle", "Sea and stars", "rhythmStyle", "Tropical Flair");
        Setting.AMBIENT.migrate(keepStyle);
        check("Sea and stars".equals(keepStyle.get("dynamicStyle")) && "Tropical Flair".equals(keepStyle.get("rhythmStyle")), "migrate: ambient styles the car has are kept");
        Map<String, Object> music = m("on", Boolean.TRUE, "mode", "music");
        Setting.AMBIENT.migrate(music);
        check(!music.containsKey("mode") && Boolean.TRUE.equals(music.get("rhythm")) && !music.containsKey("dynamicMulticolour"), "migrate: ambient's old 'music' mode becomes Rhythm Ambient");
        Map<String, Object> single = m("on", Boolean.TRUE, "mode", "single");
        Setting.AMBIENT.migrate(single);
        check(!single.containsKey("mode") && !single.containsKey("rhythm") && !single.containsKey("dynamicMulticolour"), "migrate: ambient's old 'single' mode turns nothing on");
        Map<String, Object> noAmbient = new java.util.LinkedHashMap<>();
        Setting.AMBIENT.migrate(noAmbient);
        check(noAmbient.isEmpty(), "migrate: an empty ambient configuration stays empty (it is 'left alone', not given an area)");
        Map<String, Object> dark = m("on", Boolean.TRUE, "brightness", 0, "area", "front");
        Setting.AMBIENT.migrate(dark);
        check(Integer.valueOf(0).equals(dark.get("brightness")) && "front".equals(dark.get("area")), "migrate: ambient brightness 0 (dark) and a chosen area are kept");
        Map<String, Object> full = m("on", Boolean.TRUE, "brightness", 100);
        Setting.AMBIENT.migrate(full);
        check(Integer.valueOf(5).equals(full.get("brightness")), "migrate: ambient brightness 100 percent becomes the car's top step, 5");

        Map<String, Object> wasOff = m("on", Boolean.FALSE, "brightness", 4);
        Setting.AMBIENT.migrate(wasOff);
        check(Integer.valueOf(0).equals(wasOff.get("brightness")) && !wasOff.containsKey("on"), "migrate: an ambient light saved as off becomes brightness 0");

        // climate: the car's own limits are 17 to 33
        Map<String, Object> temps = m("driverTemp", 10, "passengerTemp", 40, "fan", 3);
        Setting.CLIMATE.migrate(temps);
        check(Integer.valueOf(17).equals(temps.get("driverTemp")) && Integer.valueOf(33).equals(temps.get("passengerTemp")) && Integer.valueOf(3).equals(temps.get("fan")), "migrate: climate temperatures are held to 17 to 33, other values untouched");
        Map<String, Object> okTemps = m("driverTemp", 17, "passengerTemp", 33);
        Setting.CLIMATE.migrate(okTemps);
        check(Integer.valueOf(17).equals(okTemps.get("driverTemp")) && Integer.valueOf(33).equals(okTemps.get("passengerTemp")), "migrate: climate temperatures on the limits are kept");
        Map<String, Object> lo = m("driverTemp", "Lo");
        Setting.CLIMATE.migrate(lo);
        check("Lo".equals(lo.get("driverTemp")), "migrate: a climate temperature that is not a number is left alone");

        // audio lists: a word the car has is kept, an old placeholder becomes the default
        Map<String, Object> effect = m("effect", "stadium");
        Setting.SOUND_EFFECT.migrate(effect);
        check("whole".equals(effect.get("effect")), "migrate: an old placeholder sound effect becomes the car's default");
        Map<String, Object> goodEffect = m("effect", "surround");
        Setting.SOUND_EFFECT.migrate(goodEffect);
        check("surround".equals(goodEffect.get("effect")), "migrate: a sound effect the car has is kept");
        Map<String, Object> goodEq = m("preset", "soft");
        Setting.EQUALIZER.migrate(goodEq);
        check("soft".equals(goodEq.get("preset")), "migrate: an equaliser preset the car has is kept");

        // brake feel: the car's own word for 'standard' is 'comfort'
        Map<String, Object> brake = m("feel", "standard");
        Setting.BRAKE_FEEL.migrate(brake);
        check("comfort".equals(brake.get("feel")), "migrate: brake feel 'standard' becomes the car's 'comfort'");
        Map<String, Object> sportBrake = m("feel", "sport");
        Setting.BRAKE_FEEL.migrate(sportBrake);
        check("sport".equals(sportBrake.get("feel")), "migrate: brake feel 'sport' is kept");
        Map<String, Object> noBrake = new java.util.LinkedHashMap<>();
        Setting.BRAKE_FEEL.migrate(noBrake);
        check(noBrake.isEmpty(), "migrate: an empty brake feel configuration stays empty");

        // HUD: levels, not percentages: brightness 1-11, height 1-21, rotation 1-11; the old 'content' guess goes
        Map<String, Object> hud = m("on", Boolean.TRUE, "brightness", 80, "height", 50, "rotation", 100, "content", "speed");
        Setting.HUD.migrate(hud);
        check(Integer.valueOf(9).equals(hud.get("brightness")) && Integer.valueOf(11).equals(hud.get("height")) && Integer.valueOf(11).equals(hud.get("rotation")) && !hud.containsKey("content"),
                "migrate: HUD percentages become the car's levels (80 to 9 of 11, 50 to 11 of 21, 100 to 11 of 11) and the old 'content' goes");
        Map<String, Object> hudLevels = m("brightness", 6, "height", 21, "rotation", 11);
        Setting.HUD.migrate(hudLevels);
        check(Integer.valueOf(6).equals(hudLevels.get("brightness")) && Integer.valueOf(21).equals(hudLevels.get("height")) && Integer.valueOf(11).equals(hudLevels.get("rotation")),
                "migrate: HUD levels already in the car's range are kept, including the top of each");
        Map<String, Object> hudZero = m("brightness", 0, "height", 0, "rotation", 0);
        Setting.HUD.migrate(hudZero);
        check(Integer.valueOf(1).equals(hudZero.get("brightness")) && Integer.valueOf(1).equals(hudZero.get("height")) && Integer.valueOf(1).equals(hudZero.get("rotation")), "migrate: a HUD value below 1 becomes the lowest level, 1");
        Map<String, Object> hudText = m("brightness", "bright");
        Setting.HUD.migrate(hudText);
        check("bright".equals(hudText.get("brightness")), "migrate: a HUD value that is not a number is left alone");

        // a current configuration is never changed by migrating it, and migrating twice gives the same as once
        boolean untouched = true;
        java.util.List<String> moved = new java.util.ArrayList<>();
        for (Setting st : Setting.values()) {
            Map<String, Object> d = st.defaults(), c = new java.util.LinkedHashMap<>(d);
            st.migrate(c);
            if (!c.equals(d)) { untouched = false; moved.add(st.toString()); }
        }
        check(untouched, "migrate: every Setting's own defaults are left exactly as they are" + (moved.isEmpty() ? "" : " (changed: " + moved + ")"));
        Map<String, Object> h1 = m("brightness", 80, "height", 50, "rotation", 100, "content", "speed"), h2;
        Setting.HUD.migrate(h1); h2 = new java.util.LinkedHashMap<>(h1); Setting.HUD.migrate(h2);
        Map<String, Object> a1 = m("on", Boolean.TRUE, "color", 0x0024EC, "brightness", 80, "mode", "multicolour", "dynamicStyle", "Colorful spectrum"), a2;
        Setting.AMBIENT.migrate(a1); a2 = new java.util.LinkedHashMap<>(a1); Setting.AMBIENT.migrate(a2);
        check(h1.equals(h2) && a1.equals(a2), "migrate: running a migration again changes nothing (HUD, ambient)");

        // a Setting that is not in the load order is never applied: every one appears exactly once
        java.util.Map<Setting, Integer> seen = new java.util.EnumMap<>(Setting.class);
        for (Setting s : ProfileLoader.LOAD_ORDER) seen.merge(s, 1, Integer::sum);
        java.util.List<String> notOnce = new java.util.ArrayList<>();
        for (Setting s : Setting.values()) if (seen.getOrDefault(s, 0) != 1) notOnce.add(s + " x" + seen.getOrDefault(s, 0));
        check(notOnce.isEmpty(), "load order: every Setting appears exactly once (" + Setting.values().length + " Settings)" + (notOnce.isEmpty() ? "" : " but " + notOnce));

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
