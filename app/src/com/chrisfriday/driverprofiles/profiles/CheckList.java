package com.chrisfriday.driverprofiles.profiles;

import java.util.HashSet;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CheckList {
    public static final class Item {
        public final Setting setting;
        public final String field;
        /** BYD's own name for the row, or null: use the app's words for the setting and field. */
        public final String name;
        /** Where on the car, or "" when not known. */
        public final String page;
        Item(Setting s, String field, String name, String page) { this.setting = s; this.field = field; this.name = name; this.page = page; }
        public String tag() { return setting.key + "." + field; }
        /** A seat axis, a mirror axis or the sunshade: checked by moving it, one at a time. */
        public boolean moves() { return MovementWire.has(setting); }
        /** What the owner asked to have done first: the seat, mirrors, head-up display, sunshade, and easy entry and exit. */
        public boolean priority() { return moves() || setting == Setting.HUD || setting == Setting.EASY_ENTRY; }
    }

    /** Most that go through together: more rows would not fit beside the car's own page. */
    static final int GROUP_MAX = 4;

    private static final String SEAT = "Driver's seat switches", MIRRORS = "Mirror switches on the driver's door", SHADE = "Sunshade button";
    private static final Map<String, String> PAGES = new HashMap<>();
    private static final Map<String, String> NAMES = new HashMap<>();
    private static final Map<String, int[]> OPEN = new HashMap<>();
    /** The places in the order they are walked; unknown ones come last. The first four are what the owner put first. */
    private static final String[] ORDER = {SEAT, MIRRORS, "Vehicle > HUD", SHADE, "Vehicle > Comfort Driving", "ADAS > Safety Assist",
            "ADAS > Driving Assist", "Vehicle > Locks", "Vehicle > Light", "Vehicle > Intelligent Chassis", "Vehicle > A/C", "Vehicle > Instrument",
            "Vehicle > Notifications", "Vehicle > Cabin Perception", "Energy > Energy Management", "System > Display", "System > System"};

    private static void page(String page, String... keys) { for (String k : keys) PAGES.put(k, page); }
    private static void name(String tag, String name) { NAMES.put(tag, name); }
    private static void open(String page, int tab, int sub) { OPEN.put(page, new int[]{tab, sub}); }

    static {
        page(SEAT, "body.seat");
        page(MIRRORS, "body.mirrors");
        page(SHADE, "body.sunshade");
        page("ADAS > Safety Assist", "adas.chime", "adas.speedwarn", "adas.aeb", "adas.fctb", "adas.elka", "adas.bsd", "adas.dow", "adas.rcw", "adas.fcw", "adas.fcta",
                "adas.rcta", "adas.rctb", "adas.lane", "body.adaptivelight", "drive.signs", "drive.speedcontrol", "drive.lanealert");
        page("ADAS > Driving Assist", "drive.cruiseassist");
        page("Vehicle > Comfort Driving", "body.autowiper", "body.easyentry", "body.mirrorfold");
        page("Vehicle > Locks", "body.windowshortcuts", "body.lockbehaviour");
        page("Vehicle > Light", "body.headlightheight", "body.homelights", "cabin.welcome");
        page("Vehicle > Intelligent Chassis", "drive.comfortparking", "drive.steering", "drive.brake");
        page("Vehicle > A/C", "cabin.acextras");
        page("Climate screen", "cabin.climate");   // temperatures and fan are not on BYD Settings' A/C page
        page("Vehicle > Seats", "cabin.seatclimate");
        page("Vehicle > Light > Ambient Light", "cabin.ambient");
        page("System > Audio", "audio.volume", "audio.navvolume", "audio.eq", "audio.effect");
        page("Vehicle > HUD", "cabin.hud");
        page("Vehicle > Instrument", "cabin.instrument", "cabin.clusterbrightness");
        page("Vehicle > Notifications", "audio.promptsound", "audio.keysound", "audio.spokenalerts");
        page("Vehicle > Cabin Perception", "adas.dms", "adas.fatigue", "adas.distraction", "adas.cpd");
        page("Energy > Energy Management", "cabin.rangedisplay", "drive.regen");
        page("System > Display", "cabin.adaptivebrightness", "cabin.displaymode", "cabin.screensaver", "cabin.screenbrightness");
        page("System > System", "cabin.timeformat");

        open("ADAS > Driving Assist", 2, 0);
        open("ADAS > Safety Assist", 2, 1);
        open("Vehicle > Intelligent Chassis", 4, 0);
        open("Vehicle > Light", 4, 1);
        open("Vehicle > Comfort Driving", 4, 2);
        open("Vehicle > HUD", 4, 5);
        open("Vehicle > Instrument", 4, 6);
        open("Vehicle > A/C", 4, 7);
        open("Vehicle > Locks", 4, 9);
        open("Vehicle > Notifications", 4, 10);
        open("Vehicle > Cabin Perception", 4, 12);
        open("Vehicle > Seats", 4, 8);
        open("Energy > Energy Management", 3, 3);
        open("System > Audio", 1, 1);
        open("System > Display", 1, 2);
        open("System > System", 1, 4);

        name("body.seat.horizontal", "Driver's seat, forward and back");
        name("body.seat.backrest", "Driver's seat backrest");
        name("body.seat.height", "Driver's seat height");
        name("body.mirrors.xLeft", "Left mirror, side to side");
        name("body.mirrors.yLeft", "Left mirror, up and down");
        name("body.mirrors.xRight", "Right mirror, side to side");
        name("body.mirrors.yRight", "Right mirror, up and down");
        name("body.sunshade.position", "Sunshade");
        name("body.easyentry.on", "Automatic Driver Seat");
        name("body.easyentry.entryDistance", "Easy entry distance");
        name("body.easyentry.exitDistance", "Easy exit distance");
        name("cabin.hud.on", "HUD");
        name("cabin.hud.height", "HUD, Height");
        name("cabin.hud.brightness", "HUD, Brightness");
        name("cabin.hud.rotation", "HUD, Angle");
        name("cabin.hud.displayMode", "HUD, Mode Settings");
        name("cabin.hud.safeDriving", "Optional Display Content, ADAS");
        name("cabin.hud.navigation", "Optional Display Content, Navi");
        name("adas.dms.on", "Driver Monitoring System");
        name("adas.fatigue.on", "Fatigue Driving Warning");
        name("adas.distraction.on", "Distraction Driving Warning");
        name("adas.cpd.on", "Child Presence Detection (CPD)");
        name("adas.chime.on", "Speed Limit Change Prompt Tone");
        name("adas.speedwarn.on", "Intelligent Speed Limit Warning");
        name("adas.aeb.on", "Automatic Emergency Braking");
        name("adas.fctb.on", "Front Cross Traffic Brake");
        name("adas.elka.on", "Emergency Lane Keeping Assist");
        name("adas.bsd.on", "Blind Spot Detection");
        name("adas.dow.on", "Door Open Warning");
        name("adas.rcw.on", "Rear Collision Warning");
        name("adas.fcta.on", "Front Cross Traffic Alert");
        name("adas.rcta.on", "Rear Cross Traffic Alert");
        name("adas.rctb.on", "Rear Cross Traffic Brake");
        name("adas.fcw.warning", "Forward Collision Warning");
        name("body.adaptivelight.on", "Adaptive Front Light");
        name("drive.signs.on", "Traffic Sign Recognition");
        name("drive.speedcontrol.on", "Intelligent Speed Limit Control");
        name("drive.cruiseassist.on", "Intelligent Cruise Control");
        name("drive.comfortparking.on", "Comfort Parking");
        name("audio.keysound.on", "System Key Sound");
        name("audio.spokenalerts.safetyBroadcast", "Safety Alert Broadcast");
        name("body.autowiper.on", "Auto Wiper");
        name("body.mirrorfold.autoFold", "Auto-fold");
        name("body.mirrorfold.reverseTilt", "Tilt While Reversing");
        name("body.windowshortcuts.keyClose", "Long Press Key Fob to Lock and Close Windows");
        name("body.windowshortcuts.keyOpen", "Long Press Key Fob to Unlock and Open Windows");
        name("body.windowshortcuts.microClose", "Long Press Microswitch to Lock and Close Windows");
        name("body.windowshortcuts.microOpen", "Long Press Microswitch to Unlock and Open Windows");
        name("cabin.welcome.lights", "Intelligent Courtesy Light");
        name("cabin.acextras.purification", "Automatic Purification");
        name("cabin.acextras.parkingRecirculation", "Auto Internal Circulation upon Parking");
        name("cabin.acextras.callFanReduction", "Auto Fan Speed Reduction During Bluetooth Calls");
        name("cabin.adaptivebrightness.on", "Adaptive Brightness");
        name("adas.lane.mode", "Lane Departure Assist, Assist Mode");
        name("drive.lanealert.alert", "Alert Mode");
        name("drive.regen.level", "Regenerative Braking");
        name("cabin.rangedisplay.mode", "Range Display Mode");
        name("drive.steering.feel", "Steering Assist Mode");
        name("drive.brake.feel", "Brake Assist Mode");
        name("body.headlightheight.level", "Headlight Height");
        name("body.lockbehaviour.closeWindows", "Auto Close Windows after Locking");
        name("body.homelights.afterExit", "Headlights after Exit");
        name("body.homelights.beforeEnter", "Headlights before Enter");
        name("cabin.instrument.navDisplay", "Instrument Navigation Display");
        name("cabin.instrument.mileage", "Always Display Mileage");
        name("cabin.clusterbrightness.level", "Brightness");
        name("cabin.screenbrightness.level", "Brightness");
        name("cabin.displaymode.mode", "Mode");
        name("audio.volume.level", "Media Volume");
        name("audio.navvolume.level", "Navigation Volume");
        name("audio.eq.preset", "Dynaudio Sound");
        name("audio.effect.effect", "Dynaudio Focus");
        name("audio.promptsound.style", "Vehicle Prompt Sound");
        name("cabin.timeformat.format", "Time Format");
        name("cabin.screensaver.style", "Screensaver");
        name("cabin.acextras.autoMode", "A/C Auto Mode");
        name("cabin.acextras.remoteMinutes", "Remote A/C Schedule (min)");
        name("audio.spokenalerts.powerFail", "Alert when Vehicle Power-on or Power-off Fails");
        name("audio.spokenalerts.keyBattery", "Alert of Low Key Power");
        name("audio.spokenalerts.doorUnlocked", "Alert when Door Unlocked");
        name("audio.spokenalerts.parkingBrake", "Alert when Parking Brake Not Released");
        name("audio.spokenalerts.seatbelt", "Alert when Seatbelt Unfastened");
        name("audio.spokenalerts.nightLight", "Alert of Turning On Night Light");
        name("audio.spokenalerts.leaveNotInP", "Alert when Leaving the Vehicle Not in Gear P");
        name("audio.spokenalerts.noKey", "Alert when No Key Detected");
        name("audio.spokenalerts.driverMonitor", "Alert of driver monitoring assist");
    }

    private CheckList() {}

    public static String section(Item i) {
        switch (i.setting) {
            case ADAS_LANE: case LANE_ALERT: return "Lane Departure Assist";
            case ADAS_AEB: case ADAS_RCW: case ADAS_FCW: return "Collision Avoidance Assist";
            case ADAS_FCTA: case ADAS_FCTB: case ADAS_RCTA: case ADAS_RCTB: return "Cross Traffic Collision Avoidance Assist";
            case SIGN_RECOGNITION: case ADAS_CHIME: case ADAS_SPEED_WARN: case SPEED_CONTROL: return "Traffic Sign Recognition";
            case WELCOME: return "Light Signal Preview";
            case SPOKEN_ALERTS: return i.field.equals("safetyBroadcast") ? null : "Intelligent Broadcast Settings";
            default: return null;
        }
    }

    /** Rows the car greys out until Traffic Sign Recognition is on (seen on its own page). */
    public static boolean needsSignRecognition(Setting s) { return s == Setting.ADAS_CHIME || s == Setting.ADAS_SPEED_WARN || s == Setting.SPEED_CONTROL; }

    /** The car's own word for a choice, where the app's differs; null: the app's word is the car's. */
    public static String carWord(Setting s, Object value) {
        if (s != Setting.ADAS_LANE) return null;
        if ("off".equals(value)) return "OFF";
        return "alert".equals(value) ? "Warning" : "assist".equals(value) ? "Prevent or Both" : null;
    }

    static int rank(String page) {
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i].equals(page)) return i;
        return ORDER.length;
    }

    /** BYD Settings' two page numbers for a page, or null when the panel cannot open it. */
    public static int[] openAt(String page) { return OPEN.get(page); }

    public static Item item(Setting s, String field) {
        String page = PAGES.get(s.key);
        return new Item(s, field, NAMES.get(s.key + "." + field), page == null ? "" : page);
    }

    /** Whether the panel can check this field at all. */
    public static boolean checkable(Setting s, String field) {
        return !ValidationWrite.writeOnly(s, field) && HudAutoBrightness.follows(s, field) == null;
    }

    /** A switch that greys out the rows beside it when it is thrown: tested by itself. */
    private static boolean alone(Item i) { return i.moves() || i.setting == Setting.HUD && i.field.equals("on") || i.setting == Setting.DRIVE_MODE || master(i); }

    /**
     * Safety Alert Broadcast: with it off, BYD's page takes the six Intelligent Broadcast Settings off the screen, so they cannot be checked then. It is
     * tested by itself, after them (it goes back on when its own test ends).
     */
    private static boolean master(Item i) { return i.setting == Setting.SPOKEN_ALERTS && i.field.equals("safetyBroadcast"); }

    /** A seat runs its heating or its ventilation, never both: the two of one seat cannot be set, or changed on the car, in the same test. */
    private static boolean clashes(List<Item> in, Item i) {
        if (i.setting != Setting.SEAT_CLIMATE) return false;
        String seat = seat(i.field);
        for (Item x : in) if (x.setting == Setting.SEAT_CLIMATE && seat(x.field).equals(seat)) return true;
        return false;
    }

    private static String seat(String field) { return field.endsWith("Heat") ? field.substring(0, field.length() - 4) : field.endsWith("Vent") ? field.substring(0, field.length() - 4) : field; }

    /** The ones to check together: the first of {@code left}, and those that follow it on the same page. Empty when {@code left} is. */
    public static List<Item> group(List<Item> left) {
        List<Item> out = new ArrayList<>();
        for (Item i : left) {
            if (!out.isEmpty()) {
                Item first = out.get(0);
                if (alone(first) || alone(i) || first.page.isEmpty() || !first.page.equals(i.page) || out.size() == GROUP_MAX) break;
                if (clashes(out, i)) break;
            }
            out.add(i);
        }
        return out;
    }

    /**
     * @param has     the fields the car's backend offers, per setting, supported settings only
     * @param skipped tags skipped this session: they go to the back
     */
    public static List<Item> left(Map<Setting, List<String>> has, ValidationStore store, final Set<String> skipped) {
        List<Item> out = new ArrayList<>();
        for (Map.Entry<Setting, List<String>> e : has.entrySet()) {
            for (String field : e.getValue()) {
                if (!checkable(e.getKey(), field)) continue;
                ValidationStore.Entry mark = store.get(e.getKey(), field);
                if (mark != null && (mark.state == ValidationStore.State.VALIDATED || mark.state == ValidationStore.State.NOT_ON_CAR) && !store.stale(mark)) continue;
                out.add(item(e.getKey(), field));
            }
        }
        // stable: fields of one page keep the order they came in. A failed or outdated one waits until the untested ones have had their turn.
        Collections.sort(out, Comparator.<Item>comparingInt(i -> group(i, store, skipped)).thenComparingInt(i -> i.priority() ? 0 : 1)
                .thenComparingInt(i -> rank(i.page)).thenComparingInt(i -> i.setting.ordinal()).thenComparingInt(i -> master(i) ? 1 : 0));
        return out;
    }

    /** The priorities still waiting for their first try this session. */
    public static int priorities(List<Item> left, Set<String> skipped) {
        int n = 0;
        for (Item i : left) if (i.priority() && !skipped.contains(i.tag())) n++;
        return n;
    }

    /** Failed or unfinished at the car on or before 2026-12-07 and worth another try since: these go first, until tried again. */
    private static final Set<String> RETEST = new HashSet<>(Arrays.asList("adas.lane.mode", "adas.chime.on", "adas.speedwarn.on", "drive.speedcontrol.on",
            "cabin.timeformat.format", "cabin.ambient.brightness", "cabin.instrument.mileage", "cabin.clusterbrightness.level"));
    /** 2026-12-07, 8 pm: a mark made after this is a try of the fixed app. */
    static final long RETEST_BEFORE = 1796634000000L;

    public static boolean retest(Item i, ValidationStore store) {
        if (!RETEST.contains(i.tag())) return false;
        ValidationStore.Entry mark = store.get(i.setting, i.field);
        return mark == null || mark.at < RETEST_BEFORE;
    }

    private static int group(Item i, ValidationStore store, Set<String> skipped) {
        if (skipped.contains(i.tag())) return 2;
        if (retest(i, store)) return -1;
        ValidationStore.Entry mark = store.get(i.setting, i.field);
        return mark != null && (mark.state == ValidationStore.State.FAILED || store.stale(mark)) ? 1 : 0;
    }
}
