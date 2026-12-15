package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.chrisfriday.driverprofiles.profiles.CarPlayCheck.Choice;
import com.chrisfriday.driverprofiles.profiles.CarPlayCheck.Exit;
import com.chrisfriday.driverprofiles.profiles.CarPlayCheck.Status;
import com.chrisfriday.driverprofiles.profiles.CarPlaySwitch.Phone;

/** The CarPlay check: the sequence around the move, against a car that is a few fields and an owner that is a script. Run from app/ by test/run.sh. */
public class CarPlayCheckTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    /** A car with two phones. CarPlay goes where it is asked, one sleep later, unless that phone's request is refused. */
    static final class FakeCar implements CarPlayCheck.Car {
        final List<Phone> phones = new ArrayList<>(Arrays.asList(new Phone("d1", "AA:AA", "Anna", true, true), new Phone("d2", "BB:BB", "Ben", true, true)));
        String active = "AA:AA", pending;
        CarPlayCheck.Car.Open open = Open.UP;
        boolean phonesAnswer = true, known = true;
        final List<String> refused = new ArrayList<>(), calls = new ArrayList<>();
        int opened = 0, closed = 0;
        @Override public Open connect() { opened++; return open; }
        @Override public void close() { closed++; }
        @Override public List<Phone> phones() { return phonesAnswer ? phones : null; }
        @Override public boolean activeKnown() { return known; }
        @Override public String activeMac() { return active; }
        @Override public boolean letGo(Phone p) { calls.add("letGo " + p.id); active = null; return true; }
        @Override public boolean connect(Phone p) {
            calls.add("connect " + p.id);
            if (refused.contains(p.id)) return false;
            pending = p.mac;
            return true;
        }
        @Override public boolean send(Phone p) { return CarPlayMove.letGoAndConnect(this, p, "load") == null; }
        @Override public String failure() { return "the car said no"; }
        @Override public void log(String line) { }
        @Override public boolean sleep(long ms) { if (pending != null) { active = pending; pending = null; } return true; }
    }

    /** An owner that taps what it is told, in order, and keeps what it was shown. */
    static final class Script implements CarPlayCheck.Owner {
        final List<Choice> taps;
        final List<String> shown = new ArrayList<>(), log = new ArrayList<>();
        final List<CarPlayCheck.Verdict> verdicts = new ArrayList<>();
        final List<String> owed = new ArrayList<>();
        int paid = 0;
        boolean stopped;
        /** Stop (as a closing panel does) once this many asks have been answered. */
        int stopAfterAsks = -1, asks = 0;
        Script(Choice... taps) { this.taps = new ArrayList<>(Arrays.asList(taps)); }
        @Override public Choice ask(String head, String more, Choice... options) {
            shown.add(more);
            if (taps.isEmpty()) throw new IllegalStateException("asked with nothing left to tap: " + more);
            Choice c = taps.remove(0);
            if (!Arrays.asList(options).contains(c)) throw new IllegalStateException(c + " is not offered with: " + more);
            if (++asks == stopAfterAsks) stopped = true;
            return c;
        }
        @Override public void say(String head, String more) { shown.add(more); }
        @Override public boolean stopped() { return stopped; }
        @Override public void owe(String head) { owed.add(head); }
        @Override public void owedPaid() { paid++; }
        @Override public void result(CarPlayCheck.Verdict v) { verdicts.add(v); }
        @Override public void log(String line) { log.add(line); }
        CarPlayCheck.Verdict last() { return verdicts.isEmpty() ? null : verdicts.get(verdicts.size() - 1); }
    }

    static Exit run(FakeCar car, Script s) { return new CarPlayCheck(() -> car, s).run(); }

    public static void main(String[] args) {
        TestLang.en();

        // the full pass
        FakeCar car = new FakeCar();
        Script s = new Script(Choice.TEST, Choice.GO, Choice.YES, Choice.NEXT);
        check(run(car, s) == Exit.NEXT, "a pass moves on");
        check(s.last() != null && s.last().status == Status.VALIDATED && s.last().note.isEmpty(), "a seen move that came back is VALIDATED, with no note");
        check(s.last().phones.equals("phone 1 to phone 2 and back"), "the phones are only numbered: " + s.last().phones);
        check(car.calls.equals(Arrays.asList("letGo d1", "connect d2", "letGo d2", "connect d1")) && car.active.equals("AA:AA"), "CarPlay goes to the other phone and back: " + car.calls);
        check(s.owed.size() == 1 && s.paid == 1, "what is owed is set before the move and paid when CarPlay is back");
        check(car.opened == car.closed, "every opened car is closed");

        // the other phone is not there: only one is ready, so nothing is asked of the car
        car = new FakeCar();
        car.phones.set(1, new Phone("d2", "BB:BB", "Ben", false, true));
        s = new Script(Choice.TEST, Choice.CLOSE);
        check(run(car, s) == Exit.CLOSED, "one ready phone: the owner can only close or look again");
        check(s.last().status == Status.NEED_TWO && car.calls.isEmpty() && s.owed.isEmpty(), "one ready phone: NEED_TWO is logged, nothing is sent, nothing is owed");

        // the phone service is silent
        car = new FakeCar();
        car.open = CarPlayCheck.Car.Open.NO_PHONE_SERVICE;
        s = new Script(Choice.TEST, Choice.SKIP);
        check(run(car, s) == Exit.SKIPPED, "a silent phone service can be skipped");
        check(s.shown.contains(Lang.t("check.cp.noservice")) && s.verdicts.isEmpty() && car.closed == car.opened, "a silent phone service: said so, no verdict, car closed");

        // looking again after a held look
        car = new FakeCar();
        car.open = CarPlayCheck.Car.Open.NO_CARPLAY;
        s = new Script(Choice.TEST, Choice.LOOK_AGAIN, Choice.SKIP);
        run(car, s);
        check(s.shown.contains(Lang.t("check.cp.nocarplay")) && car.opened == 2, "Look again asks the car again");

        // the car refuses the move: the owner is not asked what was seen, and CarPlay still goes back
        car = new FakeCar();
        car.refused.add("d2");
        s = new Script(Choice.TEST, Choice.GO, Choice.NEXT, Choice.NEXT);
        s.taps.remove(Choice.NEXT);   // only one NEXT: the verdict screen
        check(run(car, s) == Exit.NEXT, "a refused move still ends on the verdict");
        check(s.last().status == Status.FAILED && s.last().note.startsWith("move: "), "a refused move FAILED with the move's reason: " + s.last().note);
        check(s.paid == 1 && car.active.equals("AA:AA"), "a refused move: CarPlay is back where it was, and the debt is paid");
        check(!s.shown.contains(Lang.t("check.cp.saw", "Ben")), "a refused move: nobody is asked whether the car showed it");

        // moved, but the car did not show it
        car = new FakeCar();
        s = new Script(Choice.TEST, Choice.GO, Choice.NO, Choice.NEXT);
        run(car, s);
        check(s.last().status == Status.FAILED && s.last().note.equals("move: the car did not show it"), "a move not seen FAILED: " + s.last().note);
        check(s.paid == 1, "a move not seen still goes back");

        // seen, but back fails: the owner stays owed
        car = new FakeCar();
        car.refused.add("d1");
        s = new Script(Choice.TEST, Choice.GO, Choice.YES, Choice.NEXT);
        run(car, s);
        check(s.last().status == Status.FAILED && s.last().note.startsWith("back: "), "a failed return FAILED: " + s.last().note);
        check(s.owed.size() == 1 && s.paid == 0, "a failed return keeps the debt");

        // Again after a failure goes back to looking, not to the question
        car = new FakeCar();
        s = new Script(Choice.TEST, Choice.GO, Choice.NO, Choice.AGAIN, Choice.GO, Choice.YES, Choice.NEXT);
        run(car, s);
        check(s.verdicts.size() == 2 && s.verdicts.get(0).status == Status.FAILED && s.verdicts.get(1).status == Status.VALIDATED, "Again after a fail runs the check again and can pass");

        // the panel closes while CarPlay is on the other phone: the debt stays and nothing is logged as a result
        car = new FakeCar();
        s = new Script(Choice.TEST, Choice.GO);
        s.stopAfterAsks = 2;
        check(run(car, s) == Exit.CLOSED, "a closing panel ends the check");
        check(s.owed.size() == 1 && s.paid == 0 && s.verdicts.isEmpty(), "a closing panel leaves the debt and no verdict");

        // not on this car
        car = new FakeCar();
        s = new Script(Choice.NOT_ON_CAR);
        check(run(car, s) == Exit.NEXT && s.last().status == Status.NOT_ON_CAR && car.opened == 0, "Not on this car is logged without touching the car");

        // skip at the start
        s = new Script(Choice.SKIP);
        check(run(new FakeCar(), s) == Exit.SKIPPED && s.verdicts.isEmpty(), "Skip at the start leaves no verdict");

        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("All CarPlayCheck tests passed.");
    }
}
