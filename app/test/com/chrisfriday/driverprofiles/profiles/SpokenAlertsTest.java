package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/** Spoken alerts: which system setting each field is, what is read, what the one shell line says; and what counts as switching a safety value off. */
public class SpokenAlertsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        TestLang.en();
        boolean keyed = true;
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Setting.Field f : Setting.SPOKEN_ALERTS.fields) keyed &= SpokenAlerts.key(f.key) != null && keys.add(SpokenAlerts.key(f.key)) && Wire.codec(Setting.SPOKEN_ALERTS, f.key) != null;
        check(keyed, "every field has a system setting of its own and a codec");

        Map<String, Integer> car = new LinkedHashMap<>();
        check(SpokenAlerts.read(k -> car.getOrDefault(k, -1)).isEmpty(), "a car without the master switch has none of it");
        car.put("byd_report_toggle", 1);
        Map<String, Object> v = SpokenAlerts.read(k -> car.getOrDefault(k, -1));
        check(v.size() == Setting.SPOKEN_ALERTS.fields.length && Boolean.FALSE.equals(v.remove("driverMonitor")) && !v.containsValue(Boolean.FALSE),
                "with the master switch, an alert the car has never written reads as on, as BYD's page shows it; the driver monitoring one reads as off, its page default");
        car.put("dms_waring_tips", 1);
        check(Boolean.TRUE.equals(SpokenAlerts.read(k -> car.getOrDefault(k, -1)).get("driverMonitor")), "driver monitoring: 1 is on");
        car.remove("dms_waring_tips");
        car.put("byd_door_toggle", 2);
        car.put("byd_seatbelt_toggle", 7);
        v = SpokenAlerts.read(k -> car.getOrDefault(k, -1));
        check(Boolean.FALSE.equals(v.get("doorUnlocked")) && !v.containsKey("seatbelt"), "2 is off; a number nobody knows leaves the field out");

        Map<String, Object> w = new LinkedHashMap<>();
        w.put("doorUnlocked", false);
        w.put("safetyBroadcast", true);
        check("settings put system byd_report_toggle 1; settings put system byd_door_toggle 2".equals(SpokenAlerts.command(w)), "one shell line, only the fields held, in the page's order: " + SpokenAlerts.command(w));
        check(SpokenAlerts.command(new LinkedHashMap<>()) == null, "nothing to write is no command");

        check(!Setting.SPOKEN_ALERTS.switchesSafetyOff(w) && !Setting.ADAS_CPD.switchesSafetyOff(SettingSchemaTest.m("on", false)), "safety off: no reminder for spoken alerts or child detection");
        for (Setting s : new Setting[]{Setting.ADAS_AEB, Setting.ADAS_FCTB, Setting.ADAS_RCTB, Setting.ADAS_ELKA})
            check(s.switchesSafetyOff(SettingSchemaTest.m("on", false)) && !s.switchesSafetyOff(SettingSchemaTest.m("on", true)), "safety off: " + s.key + " is named when off");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
