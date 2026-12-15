package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Fields checked by the owner at the car, from the panel that floats over BYD's own Settings; those of one page go through together. The same three
 * steps as the Mac tool (VALIDATE.md), with as little to tap as possible: does the car show what the app reads; a change made on the car is seen by the
 * app (no question, the app watches); and the app's own write shows on the car. Everything written is put back, also after a skip or an error.
 *
 * <p>A thing that moves ({@link #move}) shows no number to compare, so it is checked by movement: the owner moves it a little with the car's own
 * switch, the app must see that, and then the app takes it back where it was, a short step first, only on the owner's tap.
 *
 * <p>Blocking: run it off the main thread. Pure Java.
 */
public final class CheckRun {
    public enum Answer { YES, NO, NOT_ON_CAR, SKIP }
    public enum Outcome { PASSED, FAILED, NOT_ON_CAR, SKIPPED, HELD }
    /** What is asked: the app's readings; the app's writes; the originals put back; the app's move. */
    public enum Ask { SHOWS, WROTE, BACK, MOVED }
    /** What is waited for: the owner changing it on the car; putting it back; moving it with the car's switch; the car catching up with the app. */
    public enum Wait { CHANGE, RETURN, NUDGE, CAR }

    /** One field to check. */
    public static final class Subject {
        public final Setting setting;
        public final String field;
        final CarBackend.Capability car;
        final boolean offOnly;
        public Subject(Setting setting, String field, CarBackend.Capability car, boolean offOnly) {
            this.setting = setting; this.field = field; this.car = car; this.offOnly = offOnly;
        }
    }

    /** A field and the value a question or a wait is about. */
    public static final class Row {
        public final Setting setting;
        public final String field;
        public final Object value;
        Row(Setting setting, String field, Object value) { this.setting = setting; this.field = field; this.value = value; }
    }

    /** The person at the car. The calls block until there is an answer. */
    public interface Owner {
        /** One answer for each row, in order. */
        List<Answer> review(Ask what, List<Row> rows);
        /** Say what is being waited for. */
        void waiting(Wait what, List<Row> rows);
        /** One of the rows waited for has happened. */
        void seen(Row row);
        /** The owner gave up on these. */
        boolean skipped();
        /** While waiting for the owner: they say it is done, and the app has not moved on. */
        boolean changedUnseen();
        /** What the car shows for a row, picked from {@code options}; null when the owner cannot say. */
        Object shows(Row row, List<Object> options);
        /** Ask the owner to set the car to {@code value}, so its number can be noted. False to stop. */
        boolean setOnCar(Row row, Object value);
        /** Something to do by hand on the car; returns when the owner says it is done. */
        void putRight(Setting setting, String field, Object value);
        /** The app is about to move something from one position to another. True to go ahead; nothing moves without it. */
        boolean allowMove(Row row, int from, int to);
    }

    public interface Clock {
        long now();
        /** False when interrupted. */
        boolean sleep(long ms);
    }

    /** Where each result goes besides the app's own store (the log the Mac applies). */
    public interface Record {
        void mark(Setting s, String field, ValidationStore.State state, String note);
        /** What was found out about a failure. */
        default void detail(Setting s, String field, Map<String, Object> found) {}
    }

    public static final class Result {
        public final Outcome outcome;
        public final String note;
        Result(Outcome outcome, String note) { this.outcome = outcome; this.note = note; }
    }

    /** How long the car gets to show a write in its readings. A real car confirms late. */
    static final long CAR_MS = 12_000;
    /** The ambient lighting takes the car longer than 12 s to show a change (brightness 0 on 2026-12-07 was on the car after the wait ended): it gets this long. */
    static final long SLOW_CAR_MS = 30_000;

    private static long carWait(List<Track> tracks) {
        for (Track t : tracks) if (t.s.setting == Setting.AMBIENT) return SLOW_CAR_MS;
        return CAR_MS;
    }
    /** How long the owner gets to change something on the car. */
    static final long OWNER_MS = 90_000;
    static final long POLL_MS = 300;
    /** How much longer the car gets once the owner says the change is made. */
    static final long SETTLE_MS = 4_000;
    /** A move by hand smaller than this is taken for noise. */
    static final int NOTICED = 4;
    /** How far the app's first step goes. */
    static final int STEP = 6;
    /** How long a reading must hold still before a move by hand is taken as finished, and the longest that is waited for. */
    static final long STILL_MS = 1_500, STILL_MAX_MS = 20_000;
    static final long MOVE_MS = 15_000;

    private final ProfileLoader loader;
    private final ValidationStore store;
    private final Owner owner;
    private final Clock clock;
    private final Record record;
    private final Runnable refresh;
    private final Function<Setting, Map<String, String>> numbers;

    /**
     * @param refresh has the car read again first, for the settings whose readings come from a slow poll
     * @param numbers the car's own numbers behind a setting, by getter name, as they are now
     */
    public CheckRun(ProfileLoader loader, ValidationStore store, Owner owner, Clock clock, Record record, Runnable refresh,
                    Function<Setting, Map<String, String>> numbers) {
        this.loader = loader;
        this.store = store;
        this.owner = owner;
        this.clock = clock;
        this.record = record;
        this.refresh = refresh;
        this.numbers = numbers;
    }

    // ---- things that are set ----------------------------------------------------------------------------

    /** Where one field of a batch has got to. */
    private static final class Track {
        final Subject s;
        final Setting.Field f;
        Object was;
        List<Object> points;
        ValidationWrite write;
        ProfileLoader.Result load;
        /** The mark it had before it was let through to be written; {@code let} says whether it was. */
        ValidationStore.Entry before;
        boolean let, sent, passed;
        String problem;
        Result result;
        Track(Subject s) { this.s = s; this.f = s.setting.field(s.field); }
        Row row(Object value) { return new Row(s.setting, s.field, value); }
    }

    /** Check these together. One result for each, in order. */
    public List<Result> run(List<Subject> subjects) {
        List<Track> all = new ArrayList<>();
        for (Subject s : subjects) all.add(new Track(s));
        String broke = null;
        try {
            check(all);
        } catch (CarBackend.CarException | RuntimeException e) {
            broke = "the car did not answer: " + e.getMessage();
        } finally {
            putBack(all);
        }
        List<Result> out = new ArrayList<>();
        for (Track t : all) out.add(finish(t, broke));
        return out;
    }

    private void check(List<Track> all) throws CarBackend.CarException {
        refresh.run();
        List<Track> live = new ArrayList<>();
        for (Track t : all) {
            try {
                Map<String, Object> reading = t.s.car.read();
                if (!reading.containsKey(t.f.key)) {   // not proof that the car lacks it: it may answer a number the app does not understand yet
                    Map<String, String> now = numbers.apply(t.s.setting);
                    found(t, "no reading", "numbers", now);
                    t.result = new Result(Outcome.HELD, "the app can't read this one yet. Its numbers are saved: " + now);
                    continue;
                }
                t.was = reading.get(t.f.key);
                live.add(t);
            } catch (CarBackend.CarException | RuntimeException e) {
                t.result = new Result(Outcome.HELD, "the car did not answer: " + e.getMessage());
            }
        }
        if (live.isEmpty()) return;

        // does the car show what the app reads
        List<Row> rows = new ArrayList<>();
        for (Track t : live) rows.add(t.row(t.was));
        List<Answer> answers = owner.review(Ask.SHOWS, rows);
        List<Track> next = new ArrayList<>();
        for (int i = 0; i < live.size(); i++) {
            Track t = live.get(i);
            switch (answers.get(i)) {
                case SKIP: t.result = new Result(Outcome.SKIPPED, ""); break;
                case NOT_ON_CAR: t.result = mark(t, ValidationStore.State.NOT_ON_CAR, Outcome.NOT_ON_CAR, "not on the car's screen"); break;
                case NO: t.result = readFailure(t); break;
                default:
                    t.points = points(t.f, t.was, t.s.offOnly);
                    if (t.points.isEmpty()) { t.result = new Result(Outcome.HELD, "the app can only switch this off. Switch it on at the car, then test it again"); break; }
                    t.write = ValidationWrite.begin(loader, t.s.car, store, t.s.setting, t.f.key);
                    String held = t.write.carDecides();
                    if (held != null) t.result = new Result(Outcome.HELD, held);
                    else next.add(t);
            }
        }
        live = next;
        if (live.isEmpty()) return;

        // the car to the app
        Map<Track, Map<String, String>> atStart = new LinkedHashMap<>();
        for (Track t : live) atStart.put(t, numbers.apply(t.s.setting));
        rows = new ArrayList<>();
        for (Track t : live) rows.add(t.row(t.was));
        owner.waiting(Wait.CHANGE, rows);
        List<Track> unseen = waitAll(live, t -> t.was, false, OWNER_MS, true);
        if (owner.skipped()) {
            for (Track t : live) if (!same(t.s.car.read().get(t.f.key), t.was)) owner.putRight(t.s.setting, t.f.key, t.was);
            return;
        }
        for (Track t : unseen) {
            Object set = owner.shows(t.row(t.was), options(t.f));
            Map<String, String> after = numbers.apply(t.s.setting);
            found(t, "change not seen", "appRead", t.was, "carShows", set, "before", atStart.get(t), "after", after);
            String note = "a change made on the car was not seen (car shows " + said(set) + "; numbers that moved: " + moved(atStart.get(t), after) + ")";
            if (set != null && !same(set, t.was)) owner.putRight(t.s.setting, t.f.key, t.was);
            t.result = mark(t, ValidationStore.State.FAILED, Outcome.FAILED, note);
        }
        live.removeAll(unseen);
        if (live.isEmpty()) return;
        rows = new ArrayList<>();
        for (Track t : live) rows.add(t.row(t.was));
        owner.waiting(Wait.RETURN, rows);
        List<Track> away = waitAll(live, t -> t.was, true, OWNER_MS, true);
        if (!away.isEmpty()) {
            for (Track t : away) owner.putRight(t.s.setting, t.f.key, t.was);
            for (Track t : waitAll(away, x -> x.was, true, carWait(away), true)) {
                t.result = new Result(Outcome.HELD, "the app did not see it put back");
                live.remove(t);
            }
        }
        if (owner.skipped()) return;

        // the app to the car: let through only for the write, since a setting lights up in the app when the whole check has passed
        for (Track t : live) {
            t.before = store.get(t.s.setting, t.f.key);
            t.let = true;
            mark(t, ValidationStore.State.READ_OK, null, "read and car change seen");
        }
        for (int k = 0; !live.isEmpty(); k++) {
            List<Track> batch = new ArrayList<>();
            for (Track t : live) if (k < t.points.size()) batch.add(t);
            if (batch.isEmpty()) break;
            rows = new ArrayList<>();
            for (Track t : batch) rows.add(t.row(t.points.get(k)));
            owner.waiting(Wait.CAR, rows);
            for (Track t : new ArrayList<>(batch)) {
                ValidationWrite.Sent out = t.write.send(t.points.get(k), clock.now());
                if (out.held != null) { t.result = new Result(Outcome.HELD, out.held); batch.remove(t); live.remove(t); continue; }
                t.sent = true;
                t.load = out.load;
            }
            final int point = k;
            List<Track> late = waitAll(batch, t -> t.points.get(point), true, carWait(batch), true);
            if (owner.skipped()) return;
            for (Track t : late) {
                Object p = t.points.get(k);
                String said = t.load.failures.get(t.s.setting);
                Object reads = t.s.car.read().get(t.f.key);
                Map<String, String> now = numbers.apply(t.s.setting);   // before the owner is asked: what the car held when the wait ended
                Object shows = owner.shows(t.row(p), options(t.f));
                found(t, "write not read back", "wrote", p, "appRead", reads, "carShows", shows, "numbers", now);
                t.problem = "wrote " + p + ", the car still reads " + reads + " and shows " + said(shows) + (said == null ? "" : " (" + said + ")") + "; numbers " + now;
                batch.remove(t);
                live.remove(t);
            }
            if (batch.isEmpty()) continue;
            rows = new ArrayList<>();
            for (Track t : batch) rows.add(t.row(t.points.get(k)));
            answers = owner.review(Ask.WROTE, rows);
            for (int i = 0; i < batch.size(); i++) {
                Track t = batch.get(i);
                if (answers.get(i) == Answer.SKIP) { t.result = new Result(Outcome.SKIPPED, ""); live.remove(t); }
                else if (answers.get(i) != Answer.YES) {
                    Object p = t.points.get(k);
                    Object shows = owner.shows(t.row(p), options(t.f));
                    Map<String, String> now = numbers.apply(t.s.setting);
                    found(t, "write not shown", "wrote", p, "carShows", shows, "numbers", now);
                    t.problem = "wrote " + p + ", the car shows " + said(shows) + "; numbers " + now;
                    live.remove(t);
                }
            }
        }
        for (Track t : live) t.passed = true;
    }

    /** Send the originals back, see that the car has them, ask about the ones that went well, and note siblings the car changed by itself. */
    private void putBack(List<Track> all) {
        List<Track> sent = new ArrayList<>();
        for (Track t : all) if (t.sent) sent.add(t);
        if (sent.isEmpty()) return;
        try {
            List<Row> rows = new ArrayList<>();
            for (Track t : sent) rows.add(t.row(t.was));
            owner.waiting(Wait.CAR, rows);
            for (Track t : sent) t.write.restore(clock.now());
            // a skip must not cut the wait short here: the originals have to be seen back
            for (Track t : waitAll(sent, x -> x.was, true, carWait(sent), false)) lose(t, "restore: the app could not put it back");
            List<Track> clean = new ArrayList<>();
            for (Track t : sent) if (t.passed && t.problem == null) clean.add(t);
            if (!clean.isEmpty() && !owner.skipped()) {
                rows = new ArrayList<>();
                for (Track t : clean) rows.add(t.row(t.was));
                List<Answer> answers = owner.review(Ask.BACK, rows);
                for (int i = 0; i < clean.size(); i++) if (answers.get(i) == Answer.NO) lose(clean.get(i), "restore: the car does not show it as it was");
            }
            Set<String> ours = new HashSet<>();
            for (Track t : sent) ours.add(t.s.setting.key + "." + t.f.key);
            Set<String> told = new HashSet<>();
            for (Track t : sent) {
                for (Map.Entry<String, List<Object>> c : t.write.check(t.s.setting.tolerance()).changed.entrySet()) {
                    String tag = t.s.setting.key + "." + c.getKey();
                    if (!ours.contains(tag) && told.add(tag)) owner.putRight(t.s.setting, c.getKey(), c.getValue().get(0));
                }
            }
        } catch (CarBackend.CarException | RuntimeException e) {
            for (Track t : sent) lose(t, "restore: " + e.getMessage());
        }
    }

    private void lose(Track t, String why) {
        owner.putRight(t.s.setting, t.f.key, t.was);
        t.problem = t.problem == null ? why : t.problem + "; " + why;
    }

    private Result finish(Track t, String broke) {
        Result r;
        if (t.problem != null) r = mark(t, ValidationStore.State.FAILED, Outcome.FAILED, t.problem);
        else if (t.result != null) r = t.result;
        else if (broke != null) r = new Result(Outcome.HELD, broke);
        else if (t.passed) r = mark(t, ValidationStore.State.VALIDATED, Outcome.PASSED, "checked from the panel at the car");
        else r = new Result(Outcome.SKIPPED, "");
        // a pass or a hold says what the car's own numbers were, so a result can be understood from the log alone (a fail already does)
        if (r.outcome == Outcome.PASSED || r.outcome == Outcome.HELD) {
            Object raw;
            try { raw = numbers.apply(t.s.setting); } catch (RuntimeException e) { raw = "not readable: " + e.getMessage(); }
            found(t, r.outcome == Outcome.PASSED ? "passed" : "held", "numbers", raw, "note", r.note);
        }
        if (t.let && r.outcome != Outcome.PASSED && r.outcome != Outcome.FAILED) takeBack(t);
        return r;
    }

    private void takeBack(Track t) {
        ValidationStore.Entry b = t.before;
        if (b == null) store.remove(t.s.setting, t.f.key);
        else store.mark(t.s.setting, t.f.key, b.state, b.how, b.tolerance, b.note, b.at);
        record.mark(t.s.setting, t.f.key, b == null ? null : b.state, "the check was not finished");
    }

    /**
     * The app reads the car wrongly. Note what the car shows beside its numbers, then have the owner set each value on the car in turn and note the
     * numbers for each: that is usually the whole right table. The car is the owner's to change here; the app writes nothing.
     */
    private Result readFailure(Track t) {
        Object shows = owner.shows(t.row(t.was), options(t.f));
        Map<String, String> first = numbers.apply(t.s.setting);
        found(t, "read", "appRead", t.was, "carShows", shows, "numbers", first);
        List<String> table = new ArrayList<>();
        if (shows != null) table.add(shows + " = " + first);
        Object last = shows;
        for (Object value : options(t.f)) {
            if (shows != null && same(value, shows)) continue;
            if (!owner.setOnCar(t.row(value), value)) break;
            clock.sleep(POLL_MS);
            refresh.run();
            Map<String, String> now = numbers.apply(t.s.setting);
            found(t, "set on the car", "carShows", value, "numbers", now);
            table.add(value + " = " + now);
            last = value;
        }
        if (shows != null && !same(last, shows)) owner.putRight(t.s.setting, t.f.key, shows);
        return mark(t, ValidationStore.State.FAILED, Outcome.FAILED,
                "read: the app says " + t.was + ", the car shows " + said(shows) + (table.isEmpty() ? "; numbers " + first : "; " + String.join("; ", table)));
    }

    // ---- things that move -------------------------------------------------------------------------------

    /**
     * Check one axis of the seat, a mirror or the sunshade.
     *
     * @param halt stops whatever the app has set moving
     */
    public Result move(Subject s, Runnable halt) {
        Track t = new Track(s);
        Result r;
        try {
            r = moveCheck(t, halt);
        } catch (CarBackend.CarException | RuntimeException e) {
            halt.run();
            r = new Result(Outcome.HELD, String.valueOf(e.getMessage()));
        }
        // stopped, skipped or held part way: it is not where the owner had it
        if ((r.outcome == Outcome.SKIPPED || r.outcome == Outcome.HELD) && t.was != null) {
            try {
                if (Math.abs(position(t) - (Integer) t.was) > Setting.MOVEMENT_TOLERANCE) owner.putRight(s.setting, s.field, t.was);
            } catch (CarBackend.CarException | RuntimeException e) {
                owner.putRight(s.setting, s.field, t.was);
            }
        }
        return r;
    }

    private Result moveCheck(Track t, Runnable halt) throws CarBackend.CarException {
        final int a = position(t);
        t.was = a;
        Map<String, String> atStart = numbers.apply(t.s.setting);
        owner.waiting(Wait.NUDGE, Collections.singletonList(t.row(a)));
        boolean told = false;
        long end = clock.now() + OWNER_MS;
        int b = a;
        while (Math.abs(b - a) < NOTICED) {
            if (owner.skipped()) return new Result(Outcome.SKIPPED, "");
            if (!told && owner.changedUnseen()) { told = true; end = Math.min(end, clock.now() + SETTLE_MS); }
            if (clock.now() >= end || !clock.sleep(POLL_MS)) {
                Map<String, String> after = numbers.apply(t.s.setting);
                // the app saw it move, only not far enough to judge: not a failure
                if (b != a) return new Result(Outcome.HELD, "it only moved from " + a + " to " + b + ". Move it further and leave it there");
                found(t, "move not seen", "appRead", a, "before", atStart, "after", after);
                return mark(t, ValidationStore.State.FAILED, Outcome.FAILED, "moving it on the car was not seen: it reads " + b + " (it was " + a + "); numbers that moved: " + moved(atStart, after));
            }
            b = position(t);
        }
        long still = clock.now(), longest = clock.now() + STILL_MAX_MS;
        while (clock.now() - still < STILL_MS && clock.now() < longest && clock.sleep(POLL_MS)) {
            int now = position(t);
            if (now != b) { b = now; still = clock.now(); }
        }
        if (Math.abs(b - a) < NOTICED) return new Result(Outcome.HELD, "it ended where it started. Move it a little and leave it there");
        owner.seen(t.row(b));

        // back towards where it was: a short step first, which also shows that the app's numbers and the car's agree
        int step = Math.abs(a - b) <= STEP ? a : b + (a > b ? STEP : -STEP);
        List<Integer> targets = new ArrayList<>(Collections.singletonList(step));
        if (Math.abs(a - step) > Setting.MOVEMENT_TOLERANCE) targets.add(a);
        for (int target : targets) {
            int from = position(t);
            if (!owner.allowMove(t.row(target), from, target)) return new Result(Outcome.SKIPPED, "");
            from = position(t);
            owner.waiting(Wait.CAR, Collections.singletonList(t.row(target)));
            t.s.car.write(Collections.<String, Object>singletonMap(t.f.key, target));
            long until = clock.now() + MOVE_MS;
            while (true) {
                int now = position(t);
                if (Math.abs(now - target) <= Setting.MOVEMENT_TOLERANCE) break;
                if (owner.skipped()) { halt.run(); return new Result(Outcome.SKIPPED, "stopped"); }
                boolean wrongWay = (now - from) * Integer.signum(target - from) < -NOTICED;
                boolean past = (now - target) * Integer.signum(target - from) > STEP;
                if (wrongWay || past || clock.now() >= until || !clock.sleep(POLL_MS)) {
                    halt.run();
                    String how = wrongWay ? "it moved the wrong way" : past ? "it went past" : "it did not get there";
                    found(t, "move", "from", from, "asked", target, "reads", now, "numbers", numbers.apply(t.s.setting));
                    Result r = mark(t, ValidationStore.State.FAILED, Outcome.FAILED, "asked to move from " + from + " to " + target + ", " + how + " (reads " + now + ")");
                    owner.putRight(t.s.setting, t.f.key, a);
                    return r;
                }
            }
            if (owner.review(Ask.MOVED, Collections.singletonList(t.row(target))).get(0) != Answer.YES) {
                found(t, "move not seen on the car", "from", from, "asked", target, "numbers", numbers.apply(t.s.setting));
                Result r = mark(t, ValidationStore.State.FAILED, Outcome.FAILED, "moved from " + from + " to " + target + " by the app's reading, the owner did not see it");
                owner.putRight(t.s.setting, t.f.key, a);
                return r;
            }
        }
        store.mark(t.s.setting, t.f.key, ValidationStore.State.VALIDATED, "within", Setting.MOVEMENT_TOLERANCE, "moved from the panel at the car", clock.now());
        record.mark(t.s.setting, t.f.key, ValidationStore.State.VALIDATED, "moved from the panel at the car");
        return new Result(Outcome.PASSED, "");
    }

    private int position(Track t) throws CarBackend.CarException {
        refresh.run();
        Object v = t.s.car.read().get(t.f.key);
        if (!(v instanceof Number)) throw new CarBackend.CarException("the car gives no position for " + t.f.key);
        return ((Number) v).intValue();
    }

    // ---- shared -----------------------------------------------------------------------------------------

    /** What the car's screen can show for a field: every choice, both positions of a switch, the ends of a range. */
    static List<Object> options(Setting.Field f) {
        List<Object> out = new ArrayList<>();
        if (f.kind == Setting.Field.Kind.SWITCH) { out.add(true); out.add(false); }
        else if (f.kind == Setting.Field.Kind.CHOICE) out.addAll(Arrays.asList((Object[]) f.choices));
        else { out.add(f.min); out.add(f.max); }
        return out;
    }

    /** The values the app write tries, besides the original that putting it back sends: every other option, or the two ends of a range. */
    static List<Object> points(Setting.Field f, Object was, boolean offOnly) {
        List<Object> all = new ArrayList<>();
        if (f.kind == Setting.Field.Kind.SWITCH) {
            if (offOnly) { if (Boolean.TRUE.equals(was)) all.add(false); }
            else all.add(!Boolean.TRUE.equals(was));
            return all;
        }
        if (offOnly) {
            if (!"off".equals(was) && f.choices != null) for (String c : f.choices) if (c.equals("off")) all.add(c);
            return all;
        }
        if (f.kind == Setting.Field.Kind.CHOICE) {
            for (String c : f.choices) if (!c.equals(was)) all.add(c);
            return all;
        }
        for (int v : new int[]{f.min, f.max}) if (!(was instanceof Number) || ((Number) was).intValue() != v) all.add(v);
        return all;
    }

    private static String said(Object shows) { return shows == null ? "something else" : String.valueOf(shows); }

    private static String moved(Map<String, String> before, Map<String, String> after) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : after.entrySet())
            if (!Objects.equals(before.get(e.getKey()), e.getValue())) out.add(e.getKey() + " " + before.get(e.getKey()) + " -> " + e.getValue());
        return out.isEmpty() ? "none" : String.join(", ", out);
    }

    private void found(Track t, String what, Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("what", what);
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
        record.detail(t.s.setting, t.f.key, m);
    }

    /**
     * Poll until every field is (or is no longer) its value, ticking each off as it happens. @return those that never did, when time ran out or (when
     * {@code skippable}) the owner skipped
     */
    private List<Track> waitAll(List<Track> tracks, Function<Track, Object> value, boolean equal, long ms, boolean skippable) throws CarBackend.CarException {
        List<Track> pending = new ArrayList<>(tracks);
        // saying "I changed them" shortens the wait from that moment, so it is applied once
        boolean told = false;
        long end = clock.now() + ms;
        while (true) {
            refresh.run();
            for (Track t : new ArrayList<>(pending)) {
                Object now = t.s.car.read().get(t.f.key);
                if (now != null && same(now, value.apply(t)) == equal) { pending.remove(t); owner.seen(t.row(value.apply(t))); }
            }
            if (pending.isEmpty()) return pending;
            if (skippable && !told && owner.changedUnseen()) { told = true; end = Math.min(end, clock.now() + SETTLE_MS); }
            if (skippable && owner.skipped() || clock.now() >= end || !clock.sleep(POLL_MS)) return pending;
        }
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Number && b instanceof Number) return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        return Objects.equals(a, b);
    }

    private Result mark(Track t, ValidationStore.State state, Outcome outcome, String note) {
        store.mark(t.s.setting, t.f.key, state, "exact", 0, note, clock.now());
        record.mark(t.s.setting, t.f.key, state, note);
        return outcome == null ? null : new Result(outcome, note);
    }
}
