package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.chrisfriday.driverprofiles.profiles.CarPlayMove.Outcome;
import com.chrisfriday.driverprofiles.profiles.CarPlaySwitch.Phone;

/** Moving CarPlay between phones: the let-go, the wait, the arrival. Run from app/ by test/run.sh. */
public class CarPlayMoveTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    /** A car whose CarPlay lets go and arrives after a set number of sleeps. */
    static final class Car implements CarPlayMove.Env {
        final List<String> log = new ArrayList<>(), calls = new ArrayList<>();
        int sleeps = 0, stopAt = -1, idleAfterLetGo = 2, arriveAfterConnect = 3, letGoAt = -1, connectAt = -1;
        boolean known = true, letGoTaken = true, connectTaken = true, phonesAnswer = true;
        String active = "AA:AA";
        Phone b = new Phone("d2", "BB:BB", "B", true, true);
        @Override public List<Phone> phones() { return phonesAnswer ? Arrays.asList(new Phone("d1", "AA:AA", "A", true, true), b) : null; }
        @Override public boolean activeKnown() { return known; }
        @Override public String activeMac() {
            if (connectAt >= 0 && sleeps - connectAt >= arriveAfterConnect) return "BB:BB";
            if (letGoAt >= 0 && sleeps - letGoAt >= idleAfterLetGo) return null;
            return active;
        }
        @Override public boolean letGo(Phone p) { calls.add("letGo " + p.id); if (letGoTaken) letGoAt = sleeps; return letGoTaken; }
        @Override public boolean connect(Phone p) { calls.add("connect " + p.id); if (connectTaken) connectAt = sleeps; return connectTaken; }
        @Override public boolean send(Phone p) { return CarPlayMove.letGoAndConnect(this, p, "load") == null; }
        @Override public String failure() { return "no reason"; }
        @Override public void log(String line) { log.add(line); }
        @Override public boolean sleep(long ms) { sleeps++; return stopAt < 0 || sleeps < stopAt; }
    }

    public static void main(String[] args) {
        Phone b = new Phone("d2", "BB:BB", "B", true, true);

        Car c = new Car();
        CarPlayMove.Result r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.ARRIVED, "a ready phone: CarPlay arrives");
        check(c.calls.equals(Arrays.asList("letGo d1", "connect d2")), "the phone on CarPlay is let go first, then the new one asked for: " + c.calls);
        check(c.sleeps > c.idleAfterLetGo, "CarPlay was given time to be idle before the request");

        c = new Car();
        c.active = "BB:BB";
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.ARRIVED && c.calls.isEmpty(), "already on the phone: nothing asked");

        c = new Car();
        c.known = false;
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.UNKNOWN && c.calls.isEmpty(), "the car did not say what is on CarPlay: nothing asked");

        c = new Car();
        c.b = new Phone("d2", "BB:BB", "B", false, true);
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.NOT_HERE && c.calls.isEmpty(), "the phone is not connected: nothing asked, so the phone on CarPlay is not dropped");

        c = new Car();
        c.phonesAnswer = false;
        check(CarPlayMove.moveTo(c, b, "send").outcome == Outcome.NO_SERVICE, "no phone list: no service");

        c = new Car();
        c.connectTaken = false;
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.REFUSED && r.detail.equals("no reason"), "the car refuses the request: why is passed on");

        c = new Car();
        c.letGoTaken = false;
        r = CarPlayMove.moveTo(c, b, "send");
        check(c.calls.equals(Arrays.asList("letGo d1", "connect d2")), "a refused let-go does not stop the request");

        c = new Car();
        c.arriveAfterConnect = 1000;
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.DID_NOT_ARRIVE && (r.detail.equals("CarPlay stayed on another phone") || r.detail.equals("CarPlay ended and no phone is on it")),
                "asked but CarPlay never comes: " + r.detail);

        c = new Car();
        c.stopAt = 2;
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.STOPPED && !c.calls.contains("connect d2"), "stopped while waiting for idle: the request is not sent");

        c = new Car();
        c.stopAt = 8; c.arriveAfterConnect = 1000;
        r = CarPlayMove.moveTo(c, b, "send");
        check(r.outcome == Outcome.STOPPED, "stopped while waiting for arrival");

        c = new Car();
        check(c.send(b) && c.calls.equals(Arrays.asList("letGo d1", "connect d2")), "the profile load's send uses the same let-go and connect");

        boolean named = false;
        c = new Car();
        CarPlayMove.moveTo(c, b, "send");
        for (String l : c.log) named |= l.contains("AA:AA") || l.contains("BB:BB") || l.contains(" A ") || l.contains(" B ");
        check(!named, "the log holds phone numbers, never a name or an address");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
