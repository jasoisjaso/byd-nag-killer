package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the "your phone" screen shows for a choice. Run from app/ by test/run.sh. */
public class PhonePickTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static Profile profile(String mac, String name) {
        Profile p = new Profile();
        p.name = "Alex";
        p.phoneMac = mac;
        p.phoneName = name;
        return p;
    }

    public static void main(String[] args) {
        TestLang.en();
        List<Phones.Choice> found = Arrays.asList(new Phones.Choice("AA:01", "Alex's phone", "Connected"), new Phones.Choice("AA:02", "", "Paired"));
        Map<String, String> none = new HashMap<>();

        // the button's words
        check(PhonePick.view(profile(null, ""), true, found, true, false, null, none).goLabel.equals(Lang.t("phone.skip")), "label: a new driver with no phone chosen: Skip for now");
        check(PhonePick.view(profile(null, ""), false, found, true, false, null, none).goLabel.equals(Lang.t("common.done")), "label: nothing saved, nothing chosen: Done");
        check(PhonePick.view(profile("AA:01", "Alex's phone"), false, found, true, false, null, none).goLabel.equals(Lang.t("phone.none")), "label: a saved phone, none chosen: Don't use a phone");
        check(PhonePick.view(profile("aa:01", "Alex's phone"), false, found, true, false, "AA:01", none).goLabel.equals(Lang.t("common.done")), "label: the saved phone chosen again (case aside): Done");
        check(PhonePick.view(profile("AA:01", "Alex's phone"), true, found, true, false, "AA:01", none).goLabel.equals(Lang.t("phone.use", "Alex's phone")), "label: the saved phone on a fresh driver still says Use");
        check(PhonePick.view(profile(null, ""), false, found, true, false, "AA:01", none).goLabel.equals(Lang.t("phone.use", "Alex's phone")), "label: another phone: Use and its name");
        check(PhonePick.view(profile(null, ""), false, found, true, false, "AA:02", none).goLabel.equals(Lang.t("phone.use", "AA:02")), "label: a phone with no name: Use and its address");
        check(PhonePick.view(profile("AA:09", "Old"), false, found, true, false, "AA:09", none).goLabel.equals(Lang.t("common.done")), "label: the saved phone that is not listed: Done");
        check(PhonePick.view(profile(null, "Kept"), false, found, true, false, "AA:77", none).goLabel.equals(Lang.t("phone.use", "Kept")), "label: an unlisted phone is called by the Profile's stored name");
        check(PhonePick.view(profile(null, ""), false, found, true, false, "AA:77", none).goLabel.equals(Lang.t("phone.use", Lang.t("phone.thisphone"))), "label: an unlisted phone with no stored name: this phone");

        // the rows
        PhonePick.Screen s = PhonePick.view(profile(null, ""), false, found, true, false, "aa:02", none);
        check(s.rows.size() == 3 && s.rows.get(0).mac == null && s.rows.get(0).title.equals(Lang.t("phone.nophone")), "rows: No phone first, then each phone");
        check(s.rows.get(1).title.equals("Alex's phone") && s.rows.get(1).sub.equals("Connected") && s.rows.get(2).title.equals("AA:02"), "rows: name (or address) and status");
        check(s.start == 2, "start: the chosen phone's row, address compared without case");
        check(PhonePick.view(profile(null, ""), false, found, true, false, null, none).start == 0 && PhonePick.view(profile(null, ""), false, found, true, false, "AA:77", none).start == 0, "start: none chosen or not listed is No phone");

        // owners
        Map<String, String> owners = new HashMap<>();
        owners.put("AA:01", "Sam");
        PhonePick.Screen o = PhonePick.view(profile(null, ""), false, found, true, false, null, owners);
        check(o.rows.get(1).sub.equals("Connected" + Lang.t("phone.owned", "Sam", "Alex")) && o.rows.get(2).sub.equals("Paired"), "owner: only the other Profile's phone says it moves");

        // the note
        check(PhonePick.view(profile(null, ""), false, found, true, false, null, none).note.isEmpty(), "note: phones from the car: none");
        check(PhonePick.view(profile(null, ""), false, found, false, false, null, none).note.equals(Lang.t("phone.nocar")), "note: paired phones instead of the car's: says so");
        check(PhonePick.view(profile(null, ""), false, Collections.<Phones.Choice>emptyList(), true, false, null, none).note.equals(Lang.t("phone.empty")), "note: no phones at all");

        // loading
        PhonePick.Screen l = PhonePick.view(profile("AA:01", "x"), false, found, true, true, "AA:01", none);
        check(l.rows.isEmpty() && l.note.isEmpty() && l.start == 0 && l.goLabel.equals(Lang.t("common.done")), "loading: no rows and no note; the button still reads the choice");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
