package au.jaso.naglab;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The settings backup the remover saves and the installer puts back: nothing may get lost or
 *  change type on the way, and a damaged or cut-short copy must never be half put back. */
public class SettingsFileTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean refused(String text) {
        try {
            SettingsFile.read(text);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /** The anonymous car ID, the last BYD software seen and the helper hand-off state belong to
     *  one car and one install. A backup put on another car must not give two cars one ID, log a
     *  software change that never happened, or stop the helper being handed over; an old backup
     *  put back on the same car must not take the car's ID away. */
    static void thisCarOnly() {
        String[] keys = {"car_anon_id", "byd_software_last", "byd_software_change",
                "helper_handed_vc", "helper_try_vc", "helper_tries"};
        SettingsFile.Data d = new SettingsFile.Data();
        Map<String, Object> main = new HashMap<>();
        main.put("keep_wifi_on", true);
        main.put("car_anon_id", "3f2b8c1e-5a4d-4e6f-9a7b-0c1d2e3f4a5b");
        main.put("byd_software_last", "13.1.32.2507310.1");
        main.put("byd_software_change", "13.1.30 -> 13.1.32.2507310.1");
        main.put("helper_handed_vc", 141);
        main.put("helper_try_vc", 141);
        main.put("helper_tries", 2);
        d.prefs.put("naglab", main);
        String text = SettingsFile.write(d);
        boolean written = false;
        for (String k : keys) written |= text.contains(k);
        check(!written && text.contains("keep_wifi_on"), "car ID, software seen and helper hand-off are not written to the backup");

        // a backup that has them all the same (made by a build that still wrote them)
        String old = SettingsFile.HEAD + "\napp\t0.10.23\nmade\t1766000000000\n"
                + "pref\tnaglab\ts\tbyd_software_change\t13.1.30 -> 13.1.32\n"
                + "pref\tnaglab\ts\tbyd_software_last\t13.1.32\n"
                + "pref\tnaglab\ts\tcar_anon_id\t3f2b8c1e-5a4d-4e6f-9a7b-0c1d2e3f4a5b\n"
                + "pref\tnaglab\ti\thelper_handed_vc\t141\n"
                + "pref\tnaglab\ti\thelper_tries\t2\n"
                + "pref\tnaglab\ti\thelper_try_vc\t141\n"
                + "pref\tnaglab\tb\tkeep_wifi_on\ttrue\n"
                + "end\n";
        Map<String, Object> m = SettingsFile.read(old).prefs.get("naglab");
        check(m != null && m.size() == 1 && Boolean.TRUE.equals(m.get("keep_wifi_on")),
                "a backup that has another car's ID, software and hand-off state: only the choices are read");

        // this car has all six; the backup (older, or from another car) has none of them
        Set<String> now = new HashSet<>(Arrays.asList(keys));
        now.add("keep_wifi_on");
        now.add("old_thing");
        Map<String, Object> saved = new HashMap<>();
        saved.put("keep_wifi_on", true);
        check(SettingsFile.toRemove(now, saved).equals(Arrays.asList("old_thing")),
                "restore leaves this car's ID, software seen and hand-off state on the car");
    }

    public static void main(String[] args) {
        check(!SettingsFile.skipKey("live_dash_open_nav"), "open BYD navigation at start is a choice: backed up");
        check(SettingsFile.skipKey(CabinLight.Try.KEY_BEFORE) && SettingsFile.skipKey(CabinLight.Try.KEY_LAST),
                "a colour on trial in the cabin is this moment on this car: never backed up, never put back on another");
        check(!SettingsFile.skipKey("driver_button_where"), "where the driver button floats is a choice: backed up");
        SettingsFile.Data d = new SettingsFile.Data();
        d.app = "0.10.17-exp5";
        d.made = 1766000000123L;
        Map<String, Object> main = new HashMap<>();
        main.put("keep_wifi_on", true);
        main.put("drivers", 2);
        main.put("update_seen_at", 99L);              // a moment, not a choice: not kept
        main.put("helper_ping_elapsed", 5L);
        main.put("share_due", 1766000000000L);
        main.put("price_ratio", 0.1f);
        main.put("lang_code", "th");
        main.put("note", "tab\there\nnew line \\ back, ไทย, Zażółć");
        main.put("empty", "");
        Set<String> set = new LinkedHashSet<>(Arrays.asList("b", "a\tb", ""));
        main.put("hidden", set);
        main.put("none", new HashSet<String>());
        d.prefs.put("naglab", main);
        Map<String, Object> drv = new HashMap<>();
        drv.put("driver_name_1", "Mum");
        drv.put("driver_temp_1", 21);
        d.prefs.put("naglab_driver_1", drv);
        d.prefs.put("WebViewChromiumPrefs", new HashMap<>(main));   // not ours
        byte[] trips = "1766000000\t12.5\t18\t2.1\n".getBytes(StandardCharsets.UTF_8);
        d.files.put("trips.tsv", trips);
        d.files.put("adbkey", new byte[]{1, 2, 3});                   // never leaves the car

        String text = SettingsFile.write(d);
        check(text.startsWith(SettingsFile.HEAD + "\n") && text.endsWith("end\n"), "starts with the header, ends with end");
        check(!text.contains("adbkey") && !text.contains("WebViewChromium"), "only our settings and files");
        check(!text.contains("update_seen_at") && !text.contains("helper_ping"), "moment-only keys left out");

        SettingsFile.Data r = SettingsFile.read(text);
        check("0.10.17-exp5".equals(r.app) && r.made == 1766000000123L, "app version and time come back");
        Map<String, Object> m = r.prefs.get("naglab");
        check(m != null && Boolean.TRUE.equals(m.get("keep_wifi_on")), "boolean");
        check(Integer.valueOf(2).equals(m.get("drivers")), "int stays an int");
        check(Long.valueOf(1766000000000L).equals(m.get("share_due")), "long stays a long");
        check(Float.valueOf(0.1f).equals(m.get("price_ratio")), "float comes back exactly");
        check("th".equals(m.get("lang_code")) && "".equals(m.get("empty")), "strings, empty too");
        check("tab\there\nnew line \\ back, ไทย, Zażółć".equals(m.get("note")), "tabs, new lines, backslashes and other scripts");
        check(set.equals(m.get("hidden")), "string set, with a tab and an empty one");
        check(new HashSet<String>().equals(m.get("none")), "empty set");
        check(!m.containsKey("update_seen_at"), "skipped key not read back");
        check(new TreeMap<>(drv).equals(r.prefs.get("naglab_driver_1")), "driver settings");
        check(r.prefs.size() == 2 && r.files.size() == 1 && Arrays.equals(trips, r.files.get("trips.tsv")), "trip history, byte for byte");
        check(r.settings() == 11, "counts 11 settings (" + r.settings() + ")");

        check(SettingsFile.read("\uFEFF" + text.replace("\n", "\r\n")).settings() == 11, "a copy that went through Windows (BOM, CRLF) still reads");
        check(refused(text.substring(0, text.length() - 4)), "cut short: refused");
        check(refused(text.replace("end\n", "")), "no end line: refused");
        check(refused("hello\nend\n") && refused(""), "not a settings file: refused");
        check(refused(text.replace("\ti\tdrivers\t2", "\ti\tdrivers\ttwo")), "a damaged number: refused");
        check(refused(text.replace("\tb\tkeep_wifi_on\ttrue", "\tb\tkeep_wifi_on\tyes")), "a damaged true/false: refused");
        check(refused(text.replace("note\ttab\\t", "note\ttab\\x")), "a damaged escape: refused");
        String newer = text.replace("end\n", "colour\tred\npref\tnaglab\tZ\tfuture\t1\nend\n");
        check(SettingsFile.read(newer).settings() == 11, "lines and types from a newer app are skipped");

        List<String> gone = SettingsFile.toRemove(new HashSet<>(Arrays.asList("drivers", "old_thing", "helper_ping_boot")), m);
        check(gone.equals(Arrays.asList("old_thing")), "restore removes keys the backup doesn't have, not the moment-only ones");

        thisCarOnly();

        check(SettingsFile.prefsName("naglab") && SettingsFile.prefsName("naglab_driver_12")
                && !SettingsFile.prefsName("naglab/../x") && !SettingsFile.prefsName("other"), "settings file names");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("SettingsFileTest OK");
    }
}
