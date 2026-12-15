package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** What a ticked Setting offers on the edit page. Run from app/ by test/run.sh. */
public class SettingRowTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static String keys(List<Setting.Field> l) {
        StringBuilder sb = new StringBuilder();
        for (Setting.Field f : l) { if (sb.length() > 0) sb.append(","); sb.append(f.key); }
        return sb.toString();
    }

    public static void main(String[] args) {
        // the whole list, once: every Setting's answers agree with its schema
        int inline = 0;
        for (Setting s : Setting.values()) {
            Setting.Field in = SettingRow.inlineField(s);
            if (in != null) {
                inline++;
                check(s.fields.length == 1 && s.fields[0] == in, s + ": an inline field is the Setting's only field");
                check(!s.lastUsedCapable && !s.readOnlySaved, s + ": an inline Setting is not last-used or read-only");
            }
            Setting.Field on = SettingRow.onField(s);
            if (on != null) check(on.kind == Setting.Field.Kind.SWITCH && on.key.equals("on"), s + ": an on field is a switch called on");
            if (SettingRow.offersMoveNow(s)) check(SettingRow.offersSaveCurrent(s), s + ": a Setting with Move now also has Save current");
            for (Setting.Field f : s.fields) check(f.kind == Setting.Field.Kind.SWITCH || f.kind == Setting.Field.Kind.CHOICE || f.kind == Setting.Field.Kind.RANGE, s + "." + f.key + ": a drawable kind");
        }
        check(inline > 0, "some Settings sit in their row (" + inline + ")");

        // the ones with their own editor never sit inline
        check(SettingRow.inlineField(Setting.AMBIENT) == null && SettingRow.inlineField(Setting.HUD) == null && SettingRow.inlineField(Setting.SUNSHADE) == null, "ambient, HUD and sunshade have their own editors");
        check(SettingRow.inlineField(Setting.CLIMATE) == null && SettingRow.onField(Setting.CLIMATE) == null, "last-used climate has neither an inline field nor an on in the row");

        // buttons
        check(SettingRow.offersSaveCurrent(Setting.AMBIENT) && SettingRow.offersSaveCurrent(Setting.HUD) && SettingRow.offersSaveCurrent(Setting.SUNSHADE), "ambient, HUD, sunshade can save the current value");
        check(SettingRow.offersMoveNow(Setting.SUNSHADE) && !SettingRow.offersMoveNow(Setting.AMBIENT) && !SettingRow.offersMoveNow(Setting.HUD), "only motion Settings can move now");
        check(SettingRow.offersMoveNow(Setting.SEAT_POSITION) && SettingRow.offersSaveCurrent(Setting.SEAT_POSITION), "the seat is read-only saved: both buttons");
        check(!SettingRow.offersSaveCurrent(Setting.DRIVE_MODE) && !SettingRow.offersMoveNow(Setting.DRIVE_MODE), "an ordinary Setting has neither button");

        // editor fields: the car's own, in the Setting's order, without an on that sits in the row
        List<Setting.Field> all = SettingRow.editorFields(Setting.AMBIENT, null, false);
        check(all.size() == Setting.AMBIENT.fields.length, "no car filter: every field");
        check(keys(SettingRow.editorFields(Setting.AMBIENT, null, true)).equals(keys(all).replaceFirst("^on,", "").replace(",on,", ",")), "on in the row: left out of the editor");
        check(keys(SettingRow.editorFields(Setting.AMBIENT, new HashSet<>(Arrays.asList("area", "colour")), false)).equals("area,colour"), "the car's fields only, in schema order");
        check(SettingRow.editorFields(Setting.AMBIENT, new HashSet<String>(), false).isEmpty(), "a car with none of the fields: an empty editor");
        check(SettingRow.pairable(Setting.AMBIENT.field("area")) && !SettingRow.pairable(Setting.AMBIENT.field("brightness")), "choices pair, ranges do not");

        // ambient values
        Profile.Entry e = new Profile.Entry();
        SettingRow.ambientDefaults(e);
        check(e.config.get("rhythm") instanceof Boolean && e.config.get("area") instanceof String && e.config.get("rhythmStyle") instanceof String, "defaults fill the switches and styles");
        e.config.put("area", "front");
        e.config.put("rhythm", Boolean.TRUE);
        SettingRow.ambientDefaults(e);
        check("front".equals(e.config.get("area")) && Boolean.TRUE.equals(e.config.get("rhythm")), "defaults never overwrite stored values");
        e.config.put("brightness", 10_000);
        check(SettingRow.clampedBrightness(e) == Setting.AMBIENT.field("brightness").max, "brightness is clamped to the Setting's range");
        e.config.put("colour", 120);
        check(SettingRow.clampedColour(e, 7) == 7, "a colour from a bigger palette lands on the last of a smaller one");
        e.config.put("colour", -3);
        check(SettingRow.clampedColour(e, 7) == 1, "a colour below 1 lands on 1");
        e.config.remove("colour");
        check(SettingRow.clampedColour(e, 127) == (Integer) Setting.AMBIENT.field("colour").def, "no stored colour: the default");

        // The HUD's Automatic brightness: Minimum and Maximum show only while it is on, indented; Brightness is greyed while it is on
        Profile.Entry he = new Profile.Entry(); he.ticked = true;
        check(SettingRow.hidden(Setting.HUD, he, "autoMinimum") && SettingRow.hidden(Setting.HUD, he, "autoMaximum"), "auto: Minimum and Maximum are left out while Automatic brightness is off");
        check(!SettingRow.hidden(Setting.HUD, he, "brightness") && !SettingRow.hidden(Setting.HUD, he, "autoBrightness") && !SettingRow.hidden(Setting.HUD, he, "height"), "auto: and nothing else on the HUD is left out");
        check(SettingRow.disabledNote(Setting.HUD, he, "brightness") == null, "auto: Brightness is live while it is off");
        he.config.put("autoBrightness", true);
        check(!SettingRow.hidden(Setting.HUD, he, "autoMinimum") && !SettingRow.hidden(Setting.HUD, he, "autoMaximum"), "auto: Minimum and Maximum appear when it is on");
        check("panel.hud.autoowns".equals(SettingRow.disabledNote(Setting.HUD, he, "brightness")), "auto: and Brightness is greyed with its reason");
        check(SettingRow.disabledNote(Setting.HUD, he, "autoMinimum") == null && SettingRow.disabledNote(Setting.HUD, he, "height") == null, "auto: nothing else is greyed");
        check(SettingRow.indented(Setting.HUD, "autoMinimum") && SettingRow.indented(Setting.HUD, "autoMaximum") && !SettingRow.indented(Setting.HUD, "autoBrightness") && !SettingRow.indented(Setting.HUD, "brightness"), "auto: Minimum and Maximum are indented, the switch and Brightness are not");
        check(!SettingRow.hidden(Setting.HUD, null, "brightness") && SettingRow.disabledNote(Setting.HUD, null, "brightness") == null, "auto: no entry, nothing hidden or greyed");
        check(!SettingRow.hidden(Setting.AMBIENT, he, "autoMinimum") && !SettingRow.indented(Setting.AMBIENT, "autoMinimum") && SettingRow.disabledNote(Setting.AMBIENT, he, "brightness") == null, "auto: another setting is never touched");

                Profile.Entry te = new Profile.Entry();
        check(SettingRow.tickPlan(Setting.HUD, te) == SettingRow.Tick.TICK, "tick: an unticked ordinary Setting is added at once");
        check(SettingRow.tickPlan(Setting.ADAS_FCTB, te) == SettingRow.Tick.CONFIRM_THEN_TICK && SettingRow.tickPlan(Setting.ADAS_AEB, te) == SettingRow.Tick.CONFIRM_THEN_TICK, "tick: an unticked safety system asks first");
        te.ticked = true;
        check(SettingRow.tickPlan(Setting.HUD, te) == SettingRow.Tick.UNTICK && SettingRow.tickPlan(Setting.ADAS_FCTB, te) == SettingRow.Tick.UNTICK, "tick: a ticked Setting is taken out without asking, safety or not");
        int safety = 0;
        for (Setting x : Setting.values()) if (x.isSafety()) { safety++; check(SettingRow.tickPlan(x, new Profile.Entry()) == SettingRow.Tick.CONFIRM_THEN_TICK, "tick: safety system " + x.key + " asks first"); }
        check(safety > 0, "tick: there are safety systems to ask about");
        // one value set by the driver
        Profile.Entry one = new Profile.Entry();
        SettingRow.put(one, Setting.CLIMATE.key, "fan", 3);
        check(one.config.size() == 1 && Integer.valueOf(3).equals(one.config.get("fan")), "put: one value, nothing else");
        SettingRow.put(one, Setting.CLIMATE.key, "fan", null);
        check(one.config.isEmpty(), "put: no value takes it out");
        Profile.Entry amb = new Profile.Entry();
        SettingRow.put(amb, Setting.AMBIENT.key, "area", "rear");
        check("rear".equals(amb.config.get("area")) && !amb.config.containsKey("on") && amb.config.get("dynamicStyle") instanceof String,
                "put: ambient lighting is stored whole, with the defaults the editor shows, and the driver's value wins");

        // the car runs a seat's fan or its heating, never both
        String seats = Setting.SEAT_CLIMATE.key;
        Profile.Entry sc = new Profile.Entry();
        SettingRow.put(sc, seats, "driverVent", "high");
        SettingRow.put(sc, seats, "passengerVent", "low");
        check(sc.config.size() == 2, "seat: a fan with nothing stored for the heating adds no heating");
        check(SettingRow.switchesOff(sc, seats, "driverHeat", "low"), "seat: heating on a seat whose fan is on will switch the fan off");
        SettingRow.put(sc, seats, "driverHeat", "low");
        check("low".equals(sc.config.get("driverHeat")) && "off".equals(sc.config.get("driverVent")), "seat: and it does");
        check("low".equals(sc.config.get("passengerVent")), "seat: the other seat is left alone");
        check(SettingRow.switchesOff(sc, seats, "driverVent", "high"), "seat: the fan switches the heating off in turn");
        SettingRow.put(sc, seats, "driverVent", "high");
        check("high".equals(sc.config.get("driverVent")) && "off".equals(sc.config.get("driverHeat")), "seat: and it does");
        SettingRow.put(sc, seats, "passengerHeat", "high");
        check("off".equals(sc.config.get("passengerVent")), "seat: the passenger seat follows the same rule");
        check(!SettingRow.switchesOff(sc, seats, "passengerVent", "off"), "seat: switching one off changes nothing else");
        SettingRow.put(sc, seats, "passengerVent", "off");
        check("high".equals(sc.config.get("passengerHeat")), "seat: and the other stays as it was");
        check(!SettingRow.switchesOff(sc, seats, "driverVent", "low"), "seat: nothing to switch off when the other is already off");
        check(!SettingRow.switchesOff(sc, Setting.CLIMATE.key, "driverHeat", "low"), "seat: another setting is never touched");

System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
