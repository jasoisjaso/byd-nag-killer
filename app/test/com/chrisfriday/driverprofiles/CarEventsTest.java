package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend.CarListener;
import com.chrisfriday.driverprofiles.profiles.CarState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Mac-side tests for CarEvents: readings in, car events out. Run by test/run.sh. */
public class CarEventsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static CarReading r(int power, int gear, float speed, int lock) {
        CarReading c = new CarReading();
        c.power = power; c.gear = gear; c.speed = speed; c.lock = lock;
        return c;
    }

    static boolean driverRight = false;

    static void rawDecode() {
        check(CarReading.power(1) == 1 && CarReading.power(2) == 2 && CarReading.power(3) == 3 && CarReading.power(0) == -1 && CarReading.power(4) == -1 && CarReading.power(-1) == -1, "raw power: 1..3 kept, anything else unknown");
        check(CarReading.lock(1) == 1 && CarReading.lock(2) == 2 && CarReading.lock(0) == -1 && CarReading.lock(3) == -1 && CarReading.lock(-1) == -1, "raw lock: 1 and 2 kept, anything else unknown");
    }

    static List<String> run(CarReading prev, CarReading cur) {
        final List<String> ev = new ArrayList<>();
        CarListener l = new CarListener() {
            @Override public void onPower(CarState.Power p) { ev.add("power " + p); }
            @Override public void onGear(CarState.Gear g, int kph) { ev.add("gear " + g + " " + kph); }
            @Override public void onUnlock(String type, String id) { ev.add("unlock " + type + " " + id); }
            @Override public void onDriverDoor(boolean open) { ev.add("door " + (open ? "open" : "closed")); }
        };
        CarEvents.diff(prev, cur, Collections.singletonList(l), driverRight);
        return ev;
    }

    public static void main(String[] args) {
        rawDecode();
        check(run(null, r(3, 1, 0, 2)).isEmpty(), "the first reading emits nothing");
        check(run(r(3, 1, 0, 2), r(3, 1, 0, 2)).isEmpty(), "an unchanged reading emits nothing");
        check(run(r(3, 1, 0, 2), r(1, 1, 0, 2)).equals(Collections.singletonList("power OFF")), "power 3 -> 1 is OFF");
        check(run(r(1, 1, 0, 2), r(2, 1, 0, 2)).equals(Collections.singletonList("power ACC")), "power 1 -> 2 is ACC");
        check(run(r(2, 1, 0, 2), r(3, 1, 0, 2)).equals(Collections.singletonList("power ON")), "power 2 -> 3 is ON");
        check(run(r(-1, 1, 0, 2), r(3, 1, 0, 2)).isEmpty(), "an unknown power reading is not a change");
        check(run(r(3, 1, 0, 2), r(3, 4, 0, 2)).equals(Collections.singletonList("gear D 0")), "P -> D is a gear event");
        check(run(r(3, 4, 0, 2), r(3, 4, 30, 2)).equals(Collections.singletonList("gear D 30")), "starting to roll in D is an event (speed crosses 0)");
        check(run(r(3, 4, 30, 2), r(3, 4, 45, 2)).isEmpty(), "speed changing while rolling is not an event");
        check(run(r(3, 4, 30, 2), r(3, 1, 0, 2)).equals(Collections.singletonList("gear P 0")), "back to P is an event");
        check(run(r(3, 4, Float.NaN, 2), r(3, 4, 0, 2)).isEmpty(), "no speed reading counts as still");
        check(run(r(3, -1, 0, 2), r(3, 4, 0, 2)).isEmpty(), "an unknown gear is not a change");
        check(run(r(3, 1, 0, 2), r(3, 1, 0, 1)).equals(Collections.singletonList("unlock unknown null")), "lock 2 -> 1 is an unlock without a key identity");
        check(run(r(3, 1, 0, 1), r(3, 1, 0, 2)).isEmpty(), "locking again emits nothing");
        check(run(r(3, 1, 0, -1), r(3, 1, 0, 1)).isEmpty(), "an unknown lock reading is not an unlock");
        List<String> both = run(r(1, 1, 0, 2), r(3, 1, 0, 1));
        check(both.contains("power ON") && both.contains("unlock unknown null"), "power on and unlock in one step give both events");
        CarReading a = r(3, 1, 0, 2), b = r(3, 1, 0, 2);
        a.doorLF = 0; a.doorRF = 0; b.doorLF = 1; b.doorRF = 0;
        driverRight = false;
        check(run(a, b).equals(Collections.singletonList("door open")), "left-hand drive: left front door opening is the driver's door");
        driverRight = true;
        check(run(a, b).isEmpty(), "right-hand drive: the left front door is the passenger's, no event");
        b.doorLF = 0; b.doorRF = 1;
        check(run(a, b).equals(Collections.singletonList("door open")), "right-hand drive: right front door opening is the driver's door");
        check(run(b, a).equals(Collections.singletonList("door closed")), "the driver's door closing is an event");
        a.doorRF = -1;
        check(run(a, b).isEmpty(), "an unknown door reading is not a change");
        driverRight = false;
        check(CarEvents.doorFromRaw(2) == 1 && CarEvents.doorFromRaw(1) == 0 && CarEvents.doorFromRaw(0) == -1 && CarEvents.doorFromRaw(255) == -1, "door: adapter raw 2 is open, 1 is closed, 0 and anything else unknown");
        // state: never more optimistic than the evidence
        long now = 1_000_000L;
        CarReading g = r(3, 1, 0, 2); g.wall = now - 5_000;
        check(CarEvents.stateOf(g, now, false).movementAllowed(), "state: a fresh P at 0 km/h allows movement");
        check(!CarEvents.stateOf(null, now, false).movementAllowed() && !CarEvents.stateOf(null, now, false).isParked(), "state: no reading means not parked");
        g.wall = now - 200_000;
        check(!CarEvents.stateOf(g, now, false).movementAllowed(), "state: a reading from 200 s ago (service stopped) is not trusted");
        g.wall = now + 60_000;
        check(!CarEvents.stateOf(g, now, false).movementAllowed(), "state: a reading from the future (clock jump) is not trusted");
        g.wall = now - 5_000; g.gear = -1;
        check(!CarEvents.stateOf(g, now, false).movementAllowed(), "state: unknown gear is not parked");
        g.gear = 1; g.speed = 12;
        check(!CarEvents.stateOf(g, now, false).movementAllowed(), "state: P with speed 12 is not parked");
        g.speed = Float.NaN;
        check(CarEvents.stateOf(g, now, false).isParked(), "state: P with no speed reading counts as parked");
        g.gear = 4; g.speed = Float.NaN;
        check(!CarEvents.stateOf(g, now, false).isParked(), "state: D with no speed reading is not parked");
        g.gear = 1; g.speed = 0; g.doorLF = 1; g.doorRF = 0;
        check(!CarEvents.stateOf(g, now, false).movementAllowed() && CarEvents.stateOf(g, now, true).movementAllowed(), "state: an open driver door blocks movement, the other front door does not");
        g.doorLF = -1; g.doorRF = -1;
        check(CarEvents.stateOf(g, now, false).movementAllowed(), "state: an unknown door reading does not block for ever");
        g.power = 1;
        check(CarEvents.stateOf(g, now, false).power == CarState.Power.OFF, "state: power level 1 is OFF");
        g.power = -1;
        check(CarEvents.stateOf(g, now, false).power == CarState.Power.ON, "state: unknown power stays ON");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
