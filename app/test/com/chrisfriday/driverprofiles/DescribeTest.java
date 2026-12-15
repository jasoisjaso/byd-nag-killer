package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.EvoWire;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Setting;

import java.util.LinkedHashMap;
import java.util.Map;

/** Mac-side tests for Describe: how settings read in words. Run by test/run.sh. */
public class DescribeTest {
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

    static Profile.Entry entry(boolean ticked, Map<String, Object> cfg) {
        Profile.Entry e = new Profile.Entry();
        e.ticked = ticked;
        e.config = cfg;
        return e;
    }

    /** A car that answers nothing: only what it calls its fields matters here. */
    static class Names implements CarBackend {
        @Override public String name() { return "names"; }
        @Override public Capability capability(Setting s) { return null; }
        @Override public CarState state() { return null; }
        @Override public void addCarListener(CarListener l) { }
        @Override public void removeCarListener(CarListener l) { }
    }

    /** A car with the fields' own names, and one that names them as the Atto 3 Evo does. */
    static final CarBackend CAR = new Names(), EVO_NAMES = new Names() {
        @Override public String fieldWord(Setting s, String field) { return EvoWire.word(s, field); }
    };

    public static void main(String[] args) {
        com.chrisfriday.driverprofiles.profiles.TestLang.en();
        check("Left alone".equals(Describe.summary(CAR, Setting.DRIVE_MODE, entry(false, m("mode", "sport")))), "summary: unticked reads Left alone");
        Profile.Entry lu = entry(true, m("driverTemp", 21));
        lu.lastUsed = true;
        check("Settings last used".equals(Describe.summary(CAR, Setting.CLIMATE, lu)), "summary: last-used mode says so");
        check("Ready".equals(Describe.summary(CAR, Setting.DRIVE_MODE, entry(true, m()))), "summary: ticked with nothing saved is Ready");
        check("Sport".equals(Describe.summary(CAR, Setting.DRIVE_MODE, entry(true, m("mode", "sport")))), "summary: a choice is capitalised");
        check("Off".equals(Describe.summary(CAR, Setting.ADAS_DMS, entry(true, m("on", Boolean.FALSE)))), "summary: on/off reads On or Off");
        check("Shown".equals(Describe.summary(CAR, null, entry(true, m("visible", Boolean.TRUE)))) && "Hidden".equals(Describe.summary(CAR, null, entry(true, m("visible", Boolean.FALSE)))),
                "summary: the floating button reads Shown or Hidden");
        check("Reverse tilt on".equals(Describe.summary(CAR, Setting.MIRROR_FOLD, entry(true, m("reverseTilt", Boolean.TRUE)))), "summary: other switches name themselves");
        check("On  ·  Brightness 62  ·  Dynamic multicolour off …".equals(Describe.summary(CAR, Setting.AMBIENT,
                entry(true, m("on", Boolean.TRUE, "color", 255, "brightness", 62, "dynamicMulticolour", Boolean.FALSE, "rhythm", Boolean.FALSE)))),
                "summary: a colour is left out and more than three values are cut with an ellipsis");
        check("Horizontal 70  ·  Backrest 40".equals(Describe.summary(CAR, Setting.SEAT_POSITION, entry(true, m("horizontal", 70, "backrest", 40)))), "summary: numbers read as name and value");

        check("Headrest h".equals(Describe.words(CAR, null, "headrestH")) && "Driver temp".equals(Describe.words(CAR, null, "driverTemp")) && "Fan".equals(Describe.words(CAR, null, "fan")), "words: camelCase becomes a label");
        check("A/C".equals(Describe.words(CAR, null, "ac")) && "Driver temp".equals(Describe.words(CAR, null, "driverTemp")), "words: A/C is not 'Ac'");
        Profile.Entry lock = entry(true, m("autoLock", Boolean.TRUE));
        check("Auto-lock when walking away on".equals(Describe.summary(CAR, Setting.LOCK_BEHAVIOUR, lock)), "summary: auto-lock is walking away where the car's call is that");
        check("Lock while driving on".equals(Describe.summary(EVO_NAMES, Setting.LOCK_BEHAVIOUR, lock)), "summary: the Evo's auto-lock is named for what its call does");
        String driving = Describe.change(EVO_NAMES, Setting.LOCK_BEHAVIOUR, m("autoLock", Boolean.TRUE), m("autoLock", Boolean.FALSE));
        check(driving.equals("Lock while driving. Was: On, Now: Off"), "change: the Evo's auto-lock is named for what its call does: " + driving);
        check("Close windows on lock".equals(Describe.words(EVO_NAMES, Setting.LOCK_BEHAVIOUR, "closeWindows")), "words: the Evo keeps the other names");
        check("The car's own Position 2".equals(Describe.summary(CAR, Setting.SEAT_POSITION, entry(true, m("horizontal", 70, "recall", "position 2")))), "summary: a recalled seat memory is said in words");
        check("Horizontal 70    Backrest 40\nHeight 30".equals(Describe.readout(entry(true, m("horizontal", 70, "backrest", 40, "height", 30, "recall", "saved")))), "readout: the recall choice is not a number to show");
        check("Horizontal 70    Backrest 40\nHeight 30".equals(Describe.readout(entry(true, m("horizontal", 70, "backrest", 40, "height", 30)))), "readout: values laid out two to a line");

        check("Was: Off, Now: On".equals(Describe.change(CAR, Setting.CREEP, m("on", Boolean.FALSE), m("on", Boolean.TRUE))), "change: a switch reads Was: Off, Now: On");
        check("Changed".equals(Describe.change(CAR, Setting.SEAT_POSITION, m("horizontal", 70, "backrest", 40), m("horizontal", 85, "backrest", 40))), "change: a seat position shows no numbers");
        // a number reads as the editor words it, not as the car counts it
        String home = Describe.change(CAR, Setting.HOME_LIGHTS, m("afterExit", 3), m("afterExit", 0));
        check(home.equals("Headlights after exit. Was: 30 s, Now: Off"), "change: a home light delay is in seconds, and its lowest step Off: " + home);
        String remote = Describe.change(CAR, Setting.AC_EXTRAS, m("remoteMinutes", 4.0), m("remoteMinutes", 5));
        check(remote.equals("Remote A/C runs for. Was: 25 min, Now: 30 min"), "change: remote A/C is in minutes (a saved number may be a decimal): " + remote);
        String lamp = Describe.change(CAR, Setting.HEADLIGHT_HEIGHT, m("level", 6), m("level", 7));
        check(lamp.endsWith("Was: 2.5, Now: 3"), "change: headlight height reads as the car's page shows it: " + lamp);
        check(Describe.change(CAR, Setting.HOME_LIGHTS, m("gone", 3), m("gone", 4)).endsWith("Was: 3, Now: 4"), "change: a value the Setting no longer has is shown as it is");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
