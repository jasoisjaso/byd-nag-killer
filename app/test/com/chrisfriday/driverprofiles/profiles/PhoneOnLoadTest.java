package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.List;

public class PhoneOnLoadTest {
    static int fails;
    static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) fails++; }

    /** A car that records what it was asked; CarPlay is on the wanted phone already when {@code there}. */
    static final class FakeCar implements PhoneOnLoad.Car {
        final List<String> log = new ArrayList<>(), calls = new ArrayList<>();
        PhoneOnLoad.Answer answer = new PhoneOnLoad.Answer(true, "done");
        boolean opens = true, there = true, closed, wanted = true, overtaken;
        int sends;
        RuntimeException boom;
        @Override public PhoneOnLoad.Answer preferPhone(String mac, boolean drop) { calls.add("prefer " + mac + " drop=" + drop); if (boom != null) throw boom; return answer; }
        @Override public CarPlayFollow.Env openCarPlay() {
            calls.add("open");
            if (!opens) return null;
            return new CarPlayFollow.Env() {
                @Override public List<CarPlaySwitch.Phone> phones() {
                    if (there) return null;
                    if (overtaken) wanted = false;   // a newer load arrives while this one is looking
                    return java.util.Arrays.asList(new CarPlaySwitch.Phone("1", "AA", "A", true, true));
                }
                @Override public boolean activeKnown() { return true; }
                @Override public String activeMac() { return there ? "AA" : null; }
                @Override public boolean send(CarPlaySwitch.Phone p) { sends++; return true; }
                @Override public boolean sleep(long ms) { return false; }   // stops the follow at once
            };
        }
        @Override public String whyNot() { return "no CarPlay here"; }
        @Override public void closeCarPlay() { closed = true; calls.add("close"); }
        @Override public void log(String line) { log.add(line); }
        CarPlayFollow.Why told;
        boolean moving;
        @Override public boolean moving() { return moving; }
        @Override public void stayed(CarPlayFollow.Why why) { told = why; }
        boolean logged(String part) { for (String l : log) if (l.contains(part)) return true; return false; }
    }

    public static void main(String[] a) {
        FakeCar c = new FakeCar();
        PhoneOnLoad.run(c, "AA", true, true, false, () -> true);
        check("connect only: the phone is asked, drop passed on", c.calls.equals(java.util.Arrays.asList("prefer AA drop=true")));
        check("connect only: CarPlay not opened", !c.calls.contains("open"));
        check("connect only: result logged", c.logged("your phone (ok): done"));

        c = new FakeCar(); c.answer = new PhoneOnLoad.Answer(false, "not paired");
        PhoneOnLoad.run(c, "AA", true, false, true, () -> true);
        check("a refused phone is logged as FAILED", c.logged("your phone (FAILED): not paired"));
        check("a refused phone does not stop CarPlay following", c.calls.contains("open"));

        c = new FakeCar();
        PhoneOnLoad.run(c, "AA", false, false, true, () -> true);
        check("CarPlay only: the phone is not asked", !c.calls.contains("prefer AA drop=false"));
        check("CarPlay only: followed and closed", c.calls.contains("open") && c.closed);
        check("CarPlay only: outcome logged", c.logged("load: CarPlay "));
        check("a stopped follow says nothing on screen", c.told == null);

        c = new FakeCar(); c.opens = false;
        PhoneOnLoad.run(c, "AA", false, false, true, () -> true);
        check("CarPlay cannot open: left alone, reason logged", c.logged("CarPlay left alone, no CarPlay here"));
        check("CarPlay cannot open: nothing to close", !c.closed);
        check("CarPlay cannot open: said on screen", c.told == CarPlayFollow.Why.NO_SERVICE);

        c = new FakeCar();
        PhoneOnLoad.run(c, "AA", false, false, false, () -> true);
        check("nothing asked for: the car is not touched", c.calls.isEmpty() && c.log.isEmpty());

        c = new FakeCar(); c.boom = new IllegalStateException("service gone");
        PhoneOnLoad.run(c, "AA", true, false, true, () -> true);
        check("a crash is only logged, and CarPlay is not tried", c.logged("service gone") && !c.calls.contains("open"));

        c = new FakeCar();
        PhoneOnLoad.run(c, "AA", true, false, true, () -> false);
        check("overtaken before it starts: the car is not touched", c.calls.isEmpty());

        c = new FakeCar(); c.there = false;
        PhoneOnLoad.run(c, "AA", false, false, true, () -> true);
        check("still wanted: the move is asked", c.sends == 1);

        c = new FakeCar(); c.there = false; c.overtaken = true;
        final FakeCar car = c;
        PhoneOnLoad.run(c, "AA", false, false, true, () -> car.wanted);
        check("overtaken while looking: no move asked, link closed", c.sends == 0 && c.closed);
        check("overtaken: nothing said on screen", c.told == null);

        c = new FakeCar(); c.there = false; c.moving = true;
        PhoneOnLoad.run(c, "AA", false, false, true, () -> true);
        check("the car is moving: no move asked", c.sends == 0);
        check("the car is moving: logged, nothing said on screen", c.logged("the car is moving") && c.told == null);

        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("All PhoneOnLoad tests passed");
    }
}
