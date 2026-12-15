package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The check made from the floating panel at the car: CheckRun over the same bench as ValidationWriteTest, and what CheckList leaves to do. */
public class CheckRunTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static Map<String, Object> m(Object... kv) { return LoaderPartsTest.m(kv); }

    /** The owner and the clock: answers as told, and changes the pretend car's own switch when asked to. */
    static final class Owner implements CheckRun.Owner, CheckRun.Clock {
        final CarBackend.Capability car;
        final String field;
        final List<String> log = new ArrayList<>();
        CheckRun.Answer shows = CheckRun.Answer.YES, wrote = CheckRun.Answer.YES, back = CheckRun.Answer.YES;
        boolean obeys = true, skipWhenWaiting, skipped;
        Object original;
        long t;
        Owner(CarBackend.Capability car, String field) { this.car = car; this.field = field; }
        /** The fields of a group the owner's changes reach, and the row of a question that is answered No. */
        List<String> fields;
        String wrong;
        public List<CheckRun.Answer> review(CheckRun.Ask what, List<CheckRun.Row> rows) {
            List<CheckRun.Answer> out = new ArrayList<>();
            for (CheckRun.Row r : rows) {
                log.add(what + " " + r.value);
                CheckRun.Answer x = what == CheckRun.Ask.SHOWS ? shows : what == CheckRun.Ask.BACK ? back : wrote;
                out.add(what == CheckRun.Ask.WROTE && r.field.equals(wrong) ? CheckRun.Answer.NO : x);
            }
            return out;
        }
        public void waiting(CheckRun.Wait what, List<CheckRun.Row> rows) {
            for (CheckRun.Row r : rows) log.add("wait " + what + " " + r.value);
            if (what == CheckRun.Wait.CAR) return;
            if (skipWhenWaiting) { skipped = true; return; }
            if (!obeys) return;
            try {
                for (CheckRun.Row r : rows) {
                    Object to = what == CheckRun.Wait.CHANGE ? !(Boolean) r.value : what == CheckRun.Wait.NUDGE ? (Object) ((Integer) r.value + nudge) : r.value;
                    car.write(m(r.field, to));
                }
            } catch (CarBackend.CarException e) { throw new RuntimeException(e); }
        }
        public void seen(CheckRun.Row r) {}
        public boolean skipped() { return skipped; }
        boolean says;
        Object carShows;
        int settable = 9, nudge = 20;
        boolean move = true;
        public boolean changedUnseen() { return says; }
        public Object shows(CheckRun.Row r, List<Object> options) { log.add("shows " + options); return carShows; }
        public boolean setOnCar(CheckRun.Row r, Object v) { log.add("set " + v); return settable-- > 0; }
        public void putRight(Setting s, String f, Object v) { log.add("putRight " + f + " " + v); }
        public boolean allowMove(CheckRun.Row r, int from, int to) { log.add("move " + from + " " + to); if (car instanceof Seat) ((Seat) car).moving = true; return move; }
        public long now() { return t; }
        public boolean sleep(long ms) { t += ms; return true; }
    }

    static CheckRun check(ValidationWriteTest.Bench b, Owner o, List<String> marks) {
        return new CheckRun(b.loader, b.store, o, o, (s, f, state, note) -> marks.add(f + " " + state), () -> { },
                x -> { Map<String, String> n = new LinkedHashMap<>(); n.put("hvac.n", "7"); return n; });
    }

    static CheckRun.Result run(ValidationWriteTest.Bench b, Owner o, List<String> marks) {
        return check(b, o, marks).run(Collections.singletonList(new CheckRun.Subject(Setting.CLIMATE, o.field, o.car, false))).get(0);
    }

    /** A seat that is wherever it was last sent; {@code gain} below zero goes the wrong way. */
    static final class Seat implements CarBackend.Capability {
        int at = 50, gain = 1, halted;
        final List<Integer> sent = new ArrayList<>();
        public Setting setting() { return Setting.SEAT_POSITION; }
        public boolean isSupported() { return true; }
        public Map<String, Object> read() { return m("backrest", at); }
        public void write(Map<String, Object> v) {
            int to = (Integer) v.get("backrest");
            if (moving) { sent.add(to); at = at + gain * (to - at); }
            else at = to;
        }
        boolean moving;
        public boolean asyncWrite() { return true; }
        public void addListener(CarBackend.SettingListener l) {}
        public void removeListener(CarBackend.SettingListener l) {}
    }

    static CheckRun.Result move(Seat seat, Owner o) {
        ValidationWriteTest.Bench b;
        try { b = new ValidationWriteTest.Bench(); } catch (Exception e) { throw new RuntimeException(e); }
        return new CheckRun(b.loader, b.store, o, new CheckRun.Clock() {
            public long now() { return o.now(); }
            public boolean sleep(long ms) { return o.sleep(ms); }
        }, (s, f, state, note) -> {}, () -> { }, x -> new LinkedHashMap<>())
                .move(new CheckRun.Subject(Setting.SEAT_POSITION, "backrest", seat, false), () -> seat.halted++);
    }

    public static void main(String[] args) throws Exception {
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            CarBackend.Capability car = b.raw.get(Setting.CLIMATE);
            Object was = car.read().get("sync");
            Owner o = new Owner(car, "sync");
            List<String> marks = new ArrayList<>();
            CheckRun.Result r = run(b, o, marks);
            check(r.outcome == CheckRun.Outcome.PASSED, "a switch that reads, is seen to change and takes the app's write passes (" + r.outcome + " " + r.note + ")");
            check(marks.equals(Arrays.asList("sync READ_OK", "sync VALIDATED")), "it is let through to be written, then validated: " + marks);
            check(was.equals(car.read().get("sync")), "and is left as it was");
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            CarBackend.Capability car = b.raw.get(Setting.CLIMATE);
            Object was = car.read().get("sync");
            Owner o = new Owner(car, "sync");
            o.wrote = CheckRun.Answer.NO;
            CheckRun.Result r = run(b, o, new ArrayList<>());
            check(r.outcome == CheckRun.Outcome.FAILED, "a write the car does not show fails");
            check(was.equals(car.read().get("sync")), "and is still put back");
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            CarBackend.Capability car = b.raw.get(Setting.CLIMATE);
            Object was = car.read().get("sync");
            Owner o = new Owner(car, "sync");
            o.wrote = CheckRun.Answer.SKIP;
            List<String> marks = new ArrayList<>();
            CheckRun.Result r = run(b, o, marks);
            check(r.outcome == CheckRun.Outcome.SKIPPED && !marks.contains("sync FAILED"), "a skip after the write marks no failure");
            check(!b.store.visible(Setting.CLIMATE, "sync"), "and a check that was not finished lights nothing up");
            check(was.equals(car.read().get("sync")), "and puts the setting back");
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            Owner o = new Owner(b.raw.get(Setting.CLIMATE), "sync");
            o.skipWhenWaiting = true;
            List<String> marks = new ArrayList<>();
            check(run(b, o, marks).outcome == CheckRun.Outcome.SKIPPED && marks.isEmpty() && b.port.writes.size() == 0, "a skip while waiting for the owner marks and writes nothing");
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            Owner o = new Owner(b.raw.get(Setting.CLIMATE), "sync");
            o.obeys = false;
            check(run(b, o, new ArrayList<>()).outcome == CheckRun.Outcome.FAILED, "a change on the car that never reaches the app fails");
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            Owner o = new Owner(b.raw.get(Setting.CLIMATE), "sync");
            o.shows = CheckRun.Answer.NOT_ON_CAR;
            List<String> marks = new ArrayList<>();
            check(run(b, o, marks).outcome == CheckRun.Outcome.NOT_ON_CAR && marks.equals(Arrays.asList("sync NOT_ON_CAR")), "not on this car is remembered");
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            CarBackend.Capability car = b.raw.get(Setting.CLIMATE);
            Owner o = new Owner(car, "sync");
            o.shows = CheckRun.Answer.NO;
            o.carShows = !(Boolean) car.read().get("sync");
            CheckRun.Result r = run(b, o, new ArrayList<>());
            check(r.outcome == CheckRun.Outcome.FAILED && r.note.contains("the car shows " + o.carShows) && r.note.contains("hvac.n=7"),
                    "a wrong read keeps what the car shows and its numbers: " + r.note);
            check(o.log.contains("set " + !(Boolean) o.carShows) && o.log.contains("putRight sync " + o.carShows) && b.port.writes.isEmpty(),
                    "the owner steps through the other value, is asked to put it back, and the app writes nothing: " + o.log);
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            Owner o = new Owner(b.raw.get(Setting.CLIMATE), "sync");
            o.obeys = false;
            o.says = true;
            CheckRun.Result r = run(b, o, new ArrayList<>());
            check(r.outcome == CheckRun.Outcome.FAILED && r.note.contains("numbers that moved: none") && o.t < 10_000,
                    "saying the change is made ends the wait early and notes what moved: " + r.note + " at " + o.t);
        }
        {
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            CarBackend.Capability car = b.raw.get(Setting.CLIMATE);
            List<String> two = new ArrayList<>();
            for (Setting.Field f : Setting.CLIMATE.fields) {   // two switches this pretend car lets be thrown by themselves
                if (f.kind != Setting.Field.Kind.SWITCH || two.size() == 2) continue;
                ValidationWriteTest.Bench probe = new ValidationWriteTest.Bench();
                if (run(probe, new Owner(probe.raw.get(Setting.CLIMATE), f.key), new ArrayList<>()).outcome == CheckRun.Outcome.PASSED) two.add(f.key);
            }
            Map<String, Object> was = new LinkedHashMap<>(car.read());
            Owner o = new Owner(car, two.get(0));
            o.wrong = two.get(1);
            List<CheckRun.Subject> subjects = new ArrayList<>();
            for (String f : two) subjects.add(new CheckRun.Subject(Setting.CLIMATE, f, car, false));
            List<CheckRun.Result> r = check(b, o, new ArrayList<>()).run(subjects);
            check(r.get(0).outcome == CheckRun.Outcome.PASSED && r.get(1).outcome == CheckRun.Outcome.FAILED && r.get(1).note.contains("the car shows"),
                    "two together: the one the car shows passes, the one it does not fails (" + two + " " + r.get(0).outcome + " " + r.get(0).note + " / " + r.get(1).outcome + " " + r.get(1).note + ")");
            check(car.read().get(two.get(0)).equals(was.get(two.get(0))) && car.read().get(two.get(1)).equals(was.get(two.get(1))), "and both are put back");
        }
        {
            Seat seat = new Seat();
            ValidationWriteTest.Bench b = new ValidationWriteTest.Bench();
            Owner o = new Owner(seat, "backrest");
            seat.moving = false;
            Owner hand = o;
            hand.nudge = 20;
            CheckRun.Result r = move(seat, hand);
            check(r.outcome == CheckRun.Outcome.PASSED && seat.at == 50, "a seat moved by hand is taken back where it was: " + r.outcome + " " + r.note + " at " + seat.at);
            check(hand.log.contains("move 70 64") && hand.log.contains("move 64 50"), "a short step first, and each move only on a tap: " + hand.log);
        }
        {
            Seat seat = new Seat();
            Owner o = new Owner(seat, "backrest");
            o.move = false;
            CheckRun.Result r = move(seat, o);
            check(r.outcome == CheckRun.Outcome.SKIPPED && seat.at == 70, "without the tap nothing moves");
            check(o.log.contains("putRight backrest 50"), "and the owner is told it is not where they had it: " + o.log);
        }
        {
            final Seat seat = new Seat();
            Owner o = new Owner(seat, "backrest") ;
            seat.gain = -1;
            CheckRun.Result r = move(seat, o);
            check(r.outcome == CheckRun.Outcome.FAILED && seat.halted == 1 && seat.sent.size() == 1, "a seat that moves the wrong way is stopped and fails: " + r.outcome + " " + r.note);
        }
        {
            Seat seat = new Seat();
            Owner o = new Owner(seat, "backrest");
            o.obeys = false;
            check(move(seat, o).outcome == CheckRun.Outcome.FAILED && seat.sent.isEmpty(), "a move by hand the app never sees fails, and the app moves nothing");
        }
        {
            Map<Setting, List<String>> has = new LinkedHashMap<>();
            has.put(Setting.AUTO_WIPER, Arrays.asList("on"));
            has.put(Setting.HUD, Arrays.asList("on", "height", "brightness"));
            has.put(Setting.SEAT_POSITION, Arrays.asList("horizontal", "backrest", "recall"));
            has.put(Setting.ADAS_SPEED_WARN, Arrays.asList("on"));
            List<CheckList.Item> left = new ArrayList<>(CheckList.left(has, new ValidationStore(null), new HashSet<>()));
            List<String> groups = new ArrayList<>();
            while (!left.isEmpty()) {
                List<CheckList.Item> g = CheckList.group(left);
                List<String> tags = new ArrayList<>();
                for (CheckList.Item i : g) tags.add(i.tag());
                groups.add(String.join("+", tags));
                left.removeAll(g);
            }
            check(CheckList.priorities(CheckList.left(has, new ValidationStore(null), new HashSet<>()), new HashSet<>()) == 5, "five of these are priorities");
            check(groups.equals(Arrays.asList("adas.speedwarn.on", "body.seat.horizontal", "body.seat.backrest", "cabin.hud.on", "cabin.hud.height+cabin.hud.brightness", "body.autowiper.on")),
                    "the retest first, then seats one at a time, the HUD's switch alone, its page together: " + groups);
        }
        {
            // BYD's page hides the six Intelligent Broadcast Settings while Safety Alert Broadcast is off: that switch is tested alone, and last
            Map<Setting, List<String>> has = new LinkedHashMap<>();
            has.put(Setting.SPOKEN_ALERTS, Arrays.asList("safetyBroadcast", "powerFail", "parkingBrake", "doorUnlocked", "seatbelt", "leaveNotInP", "keyBattery", "nightLight", "noKey", "driverMonitor"));
            List<CheckList.Item> left = new ArrayList<>(CheckList.left(has, new ValidationStore(null), new HashSet<>()));
            List<List<String>> groups = new ArrayList<>();
            while (!left.isEmpty()) {
                List<CheckList.Item> g = CheckList.group(left);
                List<String> tags = new ArrayList<>();
                for (CheckList.Item i : g) tags.add(i.field);
                groups.add(tags);
                left.removeAll(g);
            }
            check(groups.get(groups.size() - 1).equals(Arrays.asList("safetyBroadcast")), "Safety Alert Broadcast is tested last and by itself: " + groups);
            boolean masterWithOthers = false;
            for (List<String> g : groups) if (g.contains("safetyBroadcast") && g.size() > 1) masterWithOthers = true;
            check(!masterWithOthers && groups.size() >= 2, "...and the nine are checked before it, while their rows are on the screen");
        }
        {
            Map<Setting, List<String>> has = new LinkedHashMap<>();
            has.put(Setting.SEAT_CLIMATE, Arrays.asList("driverHeat", "driverVent", "passengerHeat", "passengerVent"));
            List<CheckList.Item> left = new ArrayList<>(CheckList.left(has, new ValidationStore(null), new HashSet<>()));
            boolean clash = false;
            while (!left.isEmpty()) {
                List<CheckList.Item> g = CheckList.group(left);
                for (CheckList.Item a : g) for (CheckList.Item b : g)
                    if (a != b && a.field.substring(0, a.field.length() - 4).equals(b.field.substring(0, b.field.length() - 4))) clash = true;
                left.removeAll(g);
            }
            check(!clash, "a seat's heating and its ventilation are never in the same test");
        }
        {
            check(CheckRun.points(Setting.ADAS_AEB.field("on"), false, true).isEmpty(), "an off-only switch that is off has nothing to try");
            check(CheckRun.points(Setting.ADAS_AEB.field("on"), true, true).equals(Arrays.asList(false)), "an off-only switch that is on is switched off");
        }
        {
            ValidationStore st = new ValidationStore(null);
            Map<Setting, List<String>> has = new LinkedHashMap<>();
            has.put(Setting.AUTO_WIPER, Arrays.asList("on"));
            has.put(Setting.ADAS_BSD, Arrays.asList("on"));
            has.put(Setting.ADAS_DOW, Arrays.asList("on"));
            has.put(Setting.SUNSHADE, Arrays.asList("position"));
            st.mark(Setting.ADAS_BSD, "on", ValidationStore.State.VALIDATED, "exact", 0, "", 1);
            List<String> tags = new ArrayList<>();
            for (CheckList.Item i : CheckList.left(has, st, new HashSet<>())) tags.add(i.tag());
            check(tags.equals(Arrays.asList("body.sunshade.position", "body.autowiper.on", "adas.dow.on")), "done settings are left out, the rest go page by page: " + tags);
            tags.clear();
            for (CheckList.Item i : CheckList.left(has, st, new HashSet<>(Arrays.asList("adas.dow.on")))) tags.add(i.tag());
            check(tags.equals(Arrays.asList("body.sunshade.position", "body.autowiper.on", "adas.dow.on")), "a skipped one goes to the back: " + tags);
        }
        {
            ValidationStore st = new ValidationStore(null);
            Map<Setting, List<String>> has = new LinkedHashMap<>();
            has.put(Setting.SUNSHADE, Arrays.asList("position"));
            has.put(Setting.TIME_FORMAT, Arrays.asList("format"));
            has.put(Setting.ADAS_SPEED_WARN, Arrays.asList("on"));
            st.mark(Setting.TIME_FORMAT, "format", ValidationStore.State.FAILED, "exact", 0, "", 1);
            List<String> tags = new ArrayList<>();
            for (CheckList.Item i : CheckList.left(has, st, new HashSet<>())) tags.add(i.tag());
            check(tags.indexOf("body.sunshade.position") == 2, "fixed ones are retested before even the priorities: " + tags);
            st.mark(Setting.TIME_FORMAT, "format", ValidationStore.State.FAILED, "exact", 0, "", CheckList.RETEST_BEFORE + 1);
            tags.clear();
            for (CheckList.Item i : CheckList.left(has, st, new HashSet<>())) tags.add(i.tag());
            check(tags.get(2).equals("cabin.timeformat.format"), "one that fails again goes back with the failed ones: " + tags);
        }
        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("ALL PASS");
    }
}
