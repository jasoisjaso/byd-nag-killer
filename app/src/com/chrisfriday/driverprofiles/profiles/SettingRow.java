package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What a ticked Setting offers on the edit page, apart from how it is drawn: which of its fields sit in the row itself, which go in the editor
 * below it, in what order, which action buttons it has, and how the ambient lighting's stored values are brought onto this car. The settings
 * panel only turns the answers into Views. No Android in it, so it is tested on the Mac.
 *
 * THE INTERFACE: {@link #inlineField}, {@link #onField}, {@link #editorFields}, {@link #pairable}, {@link #offersSaveCurrent}, {@link #offersMoveNow},
 * {@link #put}, {@link #switchesOff}, {@link #ambientDefaults} and {@link #clampedBrightness} / {@link #clampedColour}.
 */
public final class SettingRow {
    private SettingRow() {}

    /**
     * The one field that is the Setting's whole control and sits in its row, so no editor opens: a single choice (Off / Alert / Assist, a short list)
     * or a lone On / Off. Null for anything else, including a "last used" Setting, one saved read-only, and the ones with their own editor.
     */
    public static Setting.Field inlineField(Setting s) {
        if (s.lastUsedCapable || s.readOnlySaved || s == Setting.AMBIENT || s == Setting.HUD || s == Setting.SUNSHADE) return null;
        if (s.fields.length != 1) return null;
        Setting.Field f = s.fields[0];
        boolean ok = f.kind == Setting.Field.Kind.CHOICE || (f.kind == Setting.Field.Kind.SWITCH && f.key.equals("on"));
        return ok ? f : null;
    }

    /** For a Setting with more controls below its row: its On / Off, which still sits in the row. Null when it has none or needs the full editor first. */
    public static Setting.Field onField(Setting s) {
        if (s.lastUsedCapable || s.readOnlySaved) return null;
        Setting.Field f = s.field("on");
        return f != null && f.kind == Setting.Field.Kind.SWITCH ? f : null;
    }

    /**
     * The fields the generic editor shows, in the Setting's own order: those the car has ({@code carFields} null means all of them), without "on"
     * when that already sits in the row.
     */
    public static List<Setting.Field> editorFields(Setting s, Set<String> carFields, boolean onInRow) {
        List<Setting.Field> out = new ArrayList<>();
        for (Setting.Field f : s.fields) {
            if (onInRow && f.key.equals("on")) continue;
            if (carFields != null && !carFields.contains(f.key)) continue;
            out.add(f);
        }
        return out;
    }

    /**
     * The words (a Lang key) for why a field is shown greyed out and cannot be changed, or null when it is live. With Automatic brightness on
     * in the HUD the app moves the level itself, so the HUD's own Brightness does nothing lasting. The value stays in the Profile, so it is there again
     * when the switch is flipped back.
     */
    public static String disabledNote(Setting s, Profile.Entry e, String field) {
        if (s == Setting.HUD && e != null && field.equals(HudAutoBrightness.BRIGHTNESS) && HudAutoBrightness.on(e)) return "panel.hud.autoowns";
        return null;
    }

    /** A field the editor leaves out for now: the HUD's Minimum and Maximum belong to Automatic brightness and show only while it is on. */
    public static boolean hidden(Setting s, Profile.Entry e, String field) {
        if (e != null && !field.equals("on") && s.field("on") != null && Boolean.FALSE.equals(e.config.get("on"))) return true;   // switched off: nothing else to set
        return s == Setting.HUD && HudAutoBrightness.isLimit(field) && !HudAutoBrightness.on(e);
    }

    /** A field drawn under the one it belongs to, set in from the left so the two read as a group. */
    public static boolean indented(Setting s, String field) { return s == Setting.HUD && HudAutoBrightness.isLimit(field); }

    
    /** What a tap on a Setting's tick does. */
    public enum Tick {
        /** Ticked: take it out of the Profile. */
        UNTICK,
        /** Not ticked: add it. */
        TICK,
        /** Not ticked, and a safety system: ask first (spec 4.4); only a yes adds it. */
        CONFIRM_THEN_TICK
    }

    /** The tap on a Setting's tick: a ticked one is taken out, an unticked one is added, and a safety system is added only after a yes. */
    public static Tick tickPlan(Setting s, Profile.Entry e) {
        if (e.ticked) return Tick.UNTICK;
        return s.isSafety() ? Tick.CONFIRM_THEN_TICK : Tick.TICK;
    }

    /** A field drawn as a label with one control, which two neighbours may share a line. */
    public static boolean pairable(Setting.Field f) { return f.kind == Setting.Field.Kind.CHOICE; }

    /** The editor has a "Save current" button: the Settings stored by reading the car rather than by choosing a value. */
    public static boolean offersSaveCurrent(Setting s) { return s.readOnlySaved || s == Setting.AMBIENT || s == Setting.HUD || s == Setting.SUNSHADE; }

    /** The editor has a "Move now" button: the Settings that are motion. */
    public static boolean offersMoveNow(Setting s) { return s.readOnlySaved || s == Setting.SUNSHADE; }

    /**
     * One value the driver has just set, put into a saved entry; a null value takes the field out. Ambient lighting is stored whole: what the editor shows
     * as defaults for it is stored with the driver's value, so a Load sends what was on screen. A seat's fan or heating switched on stores the other one
     * as off ({@link #switchesOff}).
     */
    public static void put(Profile.Entry e, String settingKey, String field, Object value) {
        if (Setting.AMBIENT.key.equals(settingKey)) ambientDefaults(e);
        if (switchesOff(e, settingKey, field, value)) e.config.put(rival(field), "off");
        if (value == null) e.config.remove(field); else e.config.put(field, value);
    }

    /**
     * Will storing this value change another field too, so the editor has to be redrawn? The car runs a seat's fan or its heating, never both (seen on
     * another owner's AU Sealion 7, 2026-11-26): switching one on while the Profile has the other on switches the other off.
     */
    public static boolean switchesOff(Profile.Entry e, String settingKey, String field, Object value) {
        if (!Setting.SEAT_CLIMATE.key.equals(settingKey) || SeatFans.level(value) == SeatFans.OFF) return false;
        String other = rival(field);
        return other != null && SeatFans.level(e.config.get(other)) != SeatFans.OFF;
    }

    /** The same seat's other control: heating for a fan, the fan for heating; null for any other field. */
    public static String rival(String field) {
        if (field.endsWith("Vent")) return field.substring(0, field.length() - 4) + "Heat";
        if (field.endsWith("Heat")) return field.substring(0, field.length() - 4) + "Vent";
        return null;
    }

    /** Fills the ambient lighting's switches and styles the profile has never stored with the Setting's defaults, so the editor and a Load see the same values. */
    public static void ambientDefaults(Profile.Entry e) {
        for (String k : new String[]{"dynamicMulticolour", "rhythm"}) {
            if (!(e.config.get(k) instanceof Boolean)) e.config.put(k, Setting.AMBIENT.field(k).def);
        }
        for (String k : new String[]{"area", "dynamicStyle", "rhythmStyle"}) {
            if (!(e.config.get(k) instanceof String)) e.config.put(k, Setting.AMBIENT.field(k).def);
        }
    }

    /** The stored ambient brightness within the Setting's own range; the default when none is stored. */
    public static int clampedBrightness(Profile.Entry e) {
        Setting.Field f = Setting.AMBIENT.field("brightness");
        return Math.max(f.min, Math.min(f.max, intOr(e, "brightness", (Integer) f.def)));
    }

    /** The stored ambient colour as a place on a palette of {@code paletteSize} colours: a profile made on a bigger palette is clamped onto this one. */
    public static int clampedColour(Profile.Entry e, int paletteSize) {
        return Math.max(1, Math.min(paletteSize, intOr(e, "colour", (Integer) Setting.AMBIENT.field("colour").def)));
    }

    private static int intOr(Profile.Entry e, String k, int d) {
        Object v = e.config.get(k);
        return v instanceof Number ? ((Number) v).intValue() : d;
    }
}
