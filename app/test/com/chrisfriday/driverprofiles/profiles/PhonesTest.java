package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Mac-side tests for Phones, with a scripted source. Run by test/run.sh. */
public class PhonesTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static final class Script implements Phones.Source {
        List<Phones.Known> car, paired = new ArrayList<>();
        int carCalls = 0, pairedCalls = 0;
        public List<Phones.Known> car() { carCalls++; return car; }
        public List<Phones.Known> paired() { pairedCalls++; return paired; }
    }

    public static void main(String[] args) {
        TestLang.en();

        // the car answers: its phones, with a status each, and the paired list is not asked
        Script a = new Script();
        a.car = Arrays.asList(new Phones.Known("AA:01", "Alex's phone", true, true), new Phones.Known("AA:02", "Sam's phone", false, true), new Phones.Known("AA:03", "Old phone", false, false));
        Phones.Listing l = Phones.load(a, null, null);
        check(l.fromCar && l.choices.size() == 3 && a.pairedCalls == 0, "the car answers: its three phones, the paired list is not asked");
        check(l.choices.get(0).status.equals(Lang.t("phone.status.connected")) && l.choices.get(1).status.equals(Lang.t("phone.status.paired")) && l.choices.get(2).status.equals(Lang.t("phone.status.known")), "status: connected, paired, known");

        // the car does not answer: the paired phones, all "paired", and the screen is told it is not from the car
        Script b = new Script();
        b.paired = Arrays.asList(new Phones.Known("BB:01", "Pixel", false, true));
        Phones.Listing lb = Phones.load(b, null, null);
        check(!lb.fromCar && lb.choices.size() == 1 && lb.choices.get(0).name.equals("Pixel") && lb.choices.get(0).status.equals(Lang.t("phone.status.paired")), "no answer from the car: the paired phones, marked as paired, not from the car");

        // the car answers with no phones: that is an answer, not a failure
        Script e = new Script();
        e.car = new ArrayList<>();
        e.paired = Arrays.asList(new Phones.Known("BB:01", "Pixel", false, true));
        check(Phones.load(e, null, null).fromCar && Phones.load(e, null, null).choices.isEmpty(), "an empty list from the car is an answer: the paired phones are not used");

        // the saved phone: kept visible when the car does not list it, first, with its saved name
        Phones.Listing lu = Phones.load(a, "ZZ:99", "Gone phone");
        check(lu.choices.size() == 4 && lu.choices.get(0).mac.equals("ZZ:99") && lu.choices.get(0).name.equals("Gone phone") && lu.choices.get(0).status.equals(Lang.t("phone.status.unlisted")), "saved phone the car no longer lists: kept, first, marked unlisted");
        Phones.Listing ls = Phones.load(a, "aa:02", "Sam");
        check(ls.choices.size() == 3 && ls.choices.get(1).status.equals(Lang.t("phone.status.paired")), "saved phone the car lists (any letter case): not added twice");
        Phones.Listing lc = Phones.load(b, "CC:05", null);
        check(lc.choices.size() == 2 && lc.choices.get(0).name.isEmpty(), "saved phone with no stored name: kept with an empty name");

        // find
        check(Phones.find(l.choices, "aa:03").name.equals("Old phone") && Phones.find(l.choices, "nope") == null && Phones.find(l.choices, null) == null, "find: by address, any case; none when unknown or null");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
