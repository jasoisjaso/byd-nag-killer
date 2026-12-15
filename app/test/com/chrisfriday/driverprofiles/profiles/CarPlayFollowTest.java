package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.chrisfriday.driverprofiles.profiles.CarPlayFollow.Outcome;
import com.chrisfriday.driverprofiles.profiles.CarPlaySwitch.Phone;

/** CarPlay following a profile's phone. Run from app/ by test/run.sh. */
public class CarPlayFollowTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    /** A car whose phone list and CarPlay phone come from a script of steps. */
    static final class Car implements CarPlayFollow.Env {
        int step = 0, sends = 0;
        boolean known = true, takes = true, stop = false;
        String active = "AA:AA";
        List<Phone> phones;
        int arriveAfterSend = -1;   // steps after a send until CarPlay is on the phone (-1: never)
        int sentStep = -1;
        /** From this step the second phone is connected. */
        int readyFrom = 0;
        @Override public List<Phone> phones() {
            return Arrays.asList(new Phone("d1", "AA:AA", "A", true, true), new Phone("d2", "BB:BB", "B", step >= readyFrom, true));
        }
        @Override public boolean activeKnown() { return known; }
        @Override public String activeMac() {
            if (sentStep >= 0 && arriveAfterSend >= 0 && step - sentStep >= arriveAfterSend) return "BB:BB";
            return active;
        }
        @Override public boolean send(Phone p) { sends++; if (takes && sentStep < 0) sentStep = step; return takes; }
        @Override public boolean sleep(long ms) { step++; return !stop; }
    }

    public static void main(String[] args) {
        Car c = new Car();
        c.arriveAfterSend = 3;
        CarPlayFollow.Result r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.MOVED && c.sends == 1, "a ready phone: asked once, and CarPlay arrives: " + r.text);

        c = new Car();
        c.active = "BB:BB";
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.ALREADY_THERE && c.sends == 0, "CarPlay is on the phone already: nothing asked");

        c = new Car();
        c.readyFrom = 5; c.arriveAfterSend = 2;
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.MOVED && c.sends == 1 && c.sentStep == 5, "the phone connects later: asked only once it is there (step " + c.sentStep + ")");

        c = new Car();
        c.readyFrom = 1000;
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.LEFT_ALONE && c.sends == 0, "the phone never connects: CarPlay left alone, nothing asked");
        check(r.why == CarPlayFollow.Why.NOT_READY, "the reason: the phone was not connected");
        check(CarPlayFollow.run(new Car(), "CC:CC").why == CarPlayFollow.Why.NOT_LISTED, "the reason: the car does not list the phone");

        c = new Car();
        c.known = false;
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.LEFT_ALONE && c.sends == 0, "the car never says what is on CarPlay: nothing asked");
        check(r.why == CarPlayFollow.Why.ACTIVE_UNKNOWN, "the reason: the car did not say which phone is on CarPlay");

        c = new Car();
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.DID_NOT_ARRIVE && c.sends == 2, "CarPlay never arrives: asked twice, no more: " + r.text);
        check(r.why == CarPlayFollow.Why.NOT_ARRIVED, "the reason: CarPlay did not switch");

        c = new Car();
        c.takes = false;
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.LEFT_ALONE && c.sends > 0, "the request cannot be made: said, not a crash");
        check(r.why == CarPlayFollow.Why.REFUSED, "the reason: the car did not take the request");

        c = new Car();
        c.stop = true;
        r = CarPlayFollow.run(c, "BB:BB");
        check(r.outcome == Outcome.STOPPED, "told to stop: it stops");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
