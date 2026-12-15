package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.List;

import com.chrisfriday.driverprofiles.profiles.CarPlaySwitch.Phone;
import com.chrisfriday.driverprofiles.profiles.CarPlaySwitch.Step;

/** When a request to move CarPlay may go out. Run from app/ by test/run.sh. */
public class CarPlaySwitchTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) {
        Phone a = new Phone("d1", "AA:AA", "Alex's", true, true), b = new Phone("d2", "bb:bb", "Sam's", true, true);
        List<Phone> both = Arrays.asList(a, b);
        check(CarPlaySwitch.decide(both, "BB:BB", true, "AA:AA") == Step.GO, "another phone that is here: go (addresses match whatever the case)");
        check(CarPlaySwitch.decide(both, "AA:AA", true, "aa:aa") == Step.ALREADY_ON, "the phone already on CarPlay: nothing to ask");
        check(CarPlaySwitch.decide(both, "BB:BB", true, null) == Step.GO, "nobody on CarPlay: asking for a phone that is here is fine");
        check(CarPlaySwitch.decide(both, "BB:BB", false, null) == Step.UNKNOWN, "the car did not say what is on CarPlay: not asked");
        Phone gone = new Phone("d2", "BB:BB", "Sam's", false, true);
        check(CarPlaySwitch.decide(Arrays.asList(a, gone), "BB:BB", true, "AA:AA") == Step.NOT_HERE, "a phone not connected: never asked for (it would drop the other)");
        Phone plain = new Phone("d2", "BB:BB", "Sam's", true, false);
        check(CarPlaySwitch.decide(Arrays.asList(a, plain), "BB:BB", true, "AA:AA") == Step.NOT_HERE, "a phone that cannot do wireless CarPlay: not asked");
        check(CarPlaySwitch.decide(Arrays.asList(a), "BB:BB", true, "AA:AA") == Step.NOT_HERE, "a phone the car does not list: not asked");
        check(CarPlaySwitch.decide(both, null, true, "AA:AA") == Step.NOT_HERE, "no phone named: not asked");
        check(CarPlaySwitch.other(both, "AA:AA") == b && CarPlaySwitch.other(both, "BB:BB") == a, "the other phone is the ready one that is not on CarPlay");
        check(CarPlaySwitch.other(Arrays.asList(a, gone), "AA:AA") == null, "no other phone when the second is not connected");
        check(CarPlaySwitch.ready(Arrays.asList(a, gone, plain)) == 1, "ready counts connected phones that can do wireless CarPlay");
        check(CarPlaySwitch.find(both, "BB:BB") == b && CarPlaySwitch.find(both, "CC") == null, "a phone is found by address");
        check(CarPlaySwitch.miss("BB:BB", "bb:bb") == null, "arrived: nothing to say");
        check(CarPlaySwitch.miss("BB:BB", null) != null && CarPlaySwitch.miss("BB:BB", "AA:AA") != null, "not arrived: said in words");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
