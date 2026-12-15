package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mac-side tests for Capture and MoveNow, with a hand-made car whose Settings can be unreadable. Run by test/run.sh. */
public class CaptureTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static Map<String, Object> m(Object... kv) { Map<String, Object> o = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); return o; }

    static final class Cap implements CarBackend.Capability {
        final Setting s;
        boolean supported = true, readable = true, async = true;
        String writeFails;
        Map<String, Object> value = m("v", 1);
        int reads = 0;
        final List<Map<String, Object>> writes = new ArrayList<>();
        Cap(Setting s) { this.s = s; }
        public Setting setting() { return s; }
        public boolean isSupported() { return supported; }
        public Map<String, Object> read() throws CarBackend.CarException { reads++; if (!readable) throw new CarBackend.CarException("not readable"); return new LinkedHashMap<>(value); }
        public void write(Map<String, Object> v) throws CarBackend.CarException { if (writeFails != null) throw new CarBackend.CarException(writeFails); writes.add(new LinkedHashMap<>(v)); }
        public void addListener(CarBackend.SettingListener l) {}
        public void removeListener(CarBackend.SettingListener l) {}
        @Override public boolean asyncWrite() { return async; }
        /** As the Climate does: the fan is the car's own while Auto is on. */
        boolean autoOwnsFan;
        @Override public java.util.Set<String> notCompared(Map<String, Object> v) {
            return autoOwnsFan && Boolean.TRUE.equals(v.get("auto")) ? java.util.Collections.singleton("fan") : java.util.Collections.<String>emptySet();
        }
    }

    static final class Car implements CarBackend {
        CarState state = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        final Map<Setting, Cap> caps = new EnumMap<>(Setting.class);
        public String name() { return "stub"; }
        public Cap capability(Setting s) { Cap c = caps.get(s); if (c == null) { c = new Cap(s); caps.put(s, c); } return c; }
        public CarState state() { return state; }
        public void addCarListener(CarListener l) {}
        public void removeCarListener(CarListener l) {}
    }

    public static void main(String[] args) {
        TestLang.en();

        // save: the entry ends up ticked, holding the car's value, off "last used"
        Car car = new Car();
        car.capability(Setting.CLIMATE).value = m("fan", 3);
        Profile.Entry e = new Profile.Entry();
        e.lastUsed = true;
        check(Capture.save(car, Setting.CLIMATE, e) == Capture.Result.READ && e.ticked && !e.lastUsed && e.config.equals(m("fan", 3)), "save: ticked, the car's value, no longer last used");

        // save, unreadable: nothing changes
        car.capability(Setting.CLIMATE).readable = false;
        Profile.Entry u = new Profile.Entry();
        u.config = m("fan", 1);
        u.lastUsed = true;
        check(Capture.save(car, Setting.CLIMATE, u) == Capture.Result.UNREADABLE && !u.ticked && u.lastUsed && u.config.equals(m("fan", 1)), "save, unreadable: the entry is left exactly as it was");

        // initial: an empty entry starts from the car; a Setting that can apply "last used" does
        Car c2 = new Car();
        c2.capability(Setting.CLIMATE).value = m("fan", 5);
        c2.capability(Setting.HUD).value = m("on", true);
        Profile.Entry ic = new Profile.Entry(), ih = new Profile.Entry();
        check(Capture.initial(c2, Setting.CLIMATE, ic) == Capture.Result.READ && ic.config.equals(m("fan", 5)) && ic.lastUsed && !ic.ticked, "initial: climate starts from the car and applies last used; ticking is the caller's");
        check(Capture.initial(c2, Setting.HUD, ih) == Capture.Result.READ && ih.config.equals(m("on", true)) && !ih.lastUsed, "initial: HUD starts from the car, not last used");

        // initial: an entry that already has a value is not touched and the car is not asked
        Profile.Entry has = new Profile.Entry();
        has.config = m("fan", 2);
        int before = c2.capability(Setting.CLIMATE).reads;
        check(Capture.initial(c2, Setting.CLIMATE, has) == Capture.Result.READ && has.config.equals(m("fan", 2)) && c2.capability(Setting.CLIMATE).reads == before, "initial: an existing value is kept and the car is not asked");

        // initial, unreadable: no value, but last used still defaults for a Setting that can
        Car c3 = new Car();
        c3.capability(Setting.CLIMATE).readable = false;
        Profile.Entry iu = new Profile.Entry();
        check(Capture.initial(c3, Setting.CLIMATE, iu) == Capture.Result.UNREADABLE && iu.config.isEmpty() && iu.lastUsed, "initial, unreadable: UNREADABLE, no value, but a Setting that can apply last used still does");

        // tick: the saved entry takes what was read only while it holds nothing
        Profile.Entry saved = new Profile.Entry(), read = new Profile.Entry();
        read.config = m("fan", 5); read.lastUsed = true;
        Capture.tick(saved, read);
        check(saved.ticked && saved.lastUsed && saved.config.equals(m("fan", 5)), "tick: an empty saved entry is ticked with what the car had");
        Profile.Entry kept = new Profile.Entry();
        kept.config = m("fan", 2);
        Capture.tick(kept, read);
        check(kept.ticked && !kept.lastUsed && kept.config.equals(m("fan", 2)), "tick: values saved meanwhile are kept");
        Profile.Entry quiet = new Profile.Entry();
        quiet.config = m("fan", 4);
        Capture.tick(quiet, null);
        check(quiet.ticked && quiet.config.equals(m("fan", 4)), "tick: with nothing read it is only ticked");

        // positions: seat and mirrors only
        Car p = new Car();
        p.capability(Setting.SEAT_POSITION).value = m("horizontal", 40);
        p.capability(Setting.MIRROR_POSITION).value = m("xLeft", 60);
        p.capability(Setting.CLIMATE).value = m("fan", 4);
        Profile prof = new Profile();
        check(Capture.canSavePositions(p), "positions: can be saved when the car reports them");
        check(Capture.positions(p, prof) == 2 && prof.entry("body.seat").ticked && prof.entry("body.seat").config.equals(m("horizontal", 40)) && prof.entry("body.mirrors").config.equals(m("xLeft", 60)), "positions: both saved and ticked");
        check(!prof.settings.containsKey("cabin.climate") && p.capability(Setting.CLIMATE).reads == 0, "positions: nothing else is read or copied");
        p.capability(Setting.MIRROR_POSITION).supported = false;
        p.capability(Setting.SEAT_POSITION).readable = false;
        Profile prof2 = new Profile();
        check(Capture.positions(p, prof2) == 0 && !prof2.entry("body.seat").ticked && !prof2.entry("body.mirrors").ticked, "positions: one unsupported, one unreadable: none saved, none ticked");
        check(Capture.canSavePositions(p), "positions: still offered while the seat is supported");
        p.capability(Setting.SEAT_POSITION).supported = false;
        check(!Capture.canSavePositions(p) && Capture.positions(p, new Profile()) == 0, "positions: nothing the car reports, the button is hidden");

        // move now: seat in Park goes, with the stop warning
        Car mv = new Car();
        Profile.Entry seat = new Profile.Entry(true, m("horizontal", 70));
        check(MoveNow.run(mv, Setting.SEAT_POSITION, seat).equals(Lang.t("panel.move.moving.stop")) && mv.capability(Setting.SEAT_POSITION).writes.size() == 1, "move now: seat in Park is sent");
        // not in Park, or door open: blocked, nothing sent
        mv.state = new CarState(CarState.Gear.D, 0, CarState.Power.ON, false, false, null);
        mv.capability(Setting.SEAT_POSITION).writes.clear();
        check(MoveNow.run(mv, Setting.SEAT_POSITION, seat).equals(Lang.t("panel.move.blocked")) && mv.capability(Setting.SEAT_POSITION).writes.isEmpty(), "move now: seat in Drive is refused, nothing sent");
        mv.state = new CarState(CarState.Gear.P, 0, CarState.Power.ON, true, false, null);
        check(MoveNow.run(mv, Setting.MIRROR_POSITION, new Profile.Entry(true, m("xLeft", 1))).equals(Lang.t("panel.move.blocked")), "move now: door open is refused");
        // the sunshade is not under the park rule
        Profile.Entry shade = new Profile.Entry(true, m("position", 50));
        mv.state = new CarState(CarState.Gear.D, 40, CarState.Power.ON, false, false, null);
        check(MoveNow.run(mv, Setting.SUNSHADE, shade).equals(Lang.t("panel.move.moving")) && mv.capability(Setting.SUNSHADE).writes.size() == 1, "move now: the sunshade goes whatever the gear");
        mv.capability(Setting.SUNSHADE).async = false;
        check(MoveNow.run(mv, Setting.SUNSHADE, shade).equals(Lang.t("panel.move.done")), "move now: a write that is already done says so");
        // failure
        mv.capability(Setting.SUNSHADE).writeFails = "the car didn't answer";
        check(MoveNow.run(mv, Setting.SUNSHADE, shade).equals(Lang.t("panel.move.failed") + " The car didn't answer."), "move now: a failed write says so, the reason capitalised");

        // all: every supported Setting is saved; one that cannot be read is unticked; last-used Settings stay on "last used"
        Car every = new Car();
        for (Setting x : Setting.values()) if (x != Setting.REGEN && x != Setting.CLIMATE) every.capability(x).supported = true;
        every.capability(Setting.REGEN).supported = false;
        every.capability(Setting.CLIMATE).readable = false;
        Profile pa = new Profile();
        pa.entry(Setting.CLIMATE.key).ticked = true;
        int nAll = Capture.all(every, pa);
        check(nAll == Setting.values().length - 2, "all: counts what was read (not the unsupported, not the unreadable): " + nAll);
        check(!pa.entry(Setting.CLIMATE.key).ticked, "all: an unreadable Setting is unticked");
        check(!pa.settings.containsKey(Setting.REGEN.key), "all: an unsupported Setting is not touched");
        check(pa.entry(Setting.SEAT_CLIMATE.key).ticked && pa.entry(Setting.SEAT_CLIMATE.key).lastUsed == Setting.SEAT_CLIMATE.lastUsedCapable, "all: a saved Setting is ticked, last-used where it can be");

        // readings for the changes prompt: only what the Profile manages, supported and readable
        Car rc = new Car();
        Profile pr = new Profile();
        pr.entry(Setting.DRIVE_MODE.key).ticked = true;
        pr.entry(Setting.CLIMATE.key).ticked = true; pr.entry(Setting.CLIMATE.key).lastUsed = true;   // saves itself: not compared
        pr.entry(Setting.CREEP.key).ticked = false;                                                   // not managed
        pr.entry(Setting.BRAKE_FEEL.key).ticked = true; rc.capability(Setting.BRAKE_FEEL).readable = false;
        pr.entry(Setting.STEERING_FEEL.key).ticked = true; rc.capability(Setting.STEERING_FEEL).supported = false;
        Map<Setting, Map<String, Object>> got = ChangeDetector.readings(pr, rc);
        check(got.keySet().equals(java.util.EnumSet.of(Setting.DRIVE_MODE)), "readings: only ticked, fixed-value, supported, readable Settings: " + got.keySet());

        // a field the car decides for itself is not a change
        Car ac = new Car();
        ac.capability(Setting.CLIMATE).autoOwnsFan = true;
        Profile auto = new Profile();
        auto.entry(Setting.CLIMATE.key).ticked = true;
        auto.entry(Setting.CLIMATE.key).config = m("auto", true, "fan", 3, "driverTemp", 21);
        ac.capability(Setting.CLIMATE).value = m("auto", true, "fan", 5, "driverTemp", 21);
        check(new ChangeDetector().check(auto, ac.state, false, ChangeDetector.readings(auto, ac)) == null, "car's own field: the fan on Auto is not asked about");
        ac.capability(Setting.CLIMATE).value = m("auto", true, "fan", 5, "driverTemp", 24);
        ChangeDetector.Prompt asked = new ChangeDetector().check(auto, ac.state, false, ChangeDetector.readings(auto, ac));
        check(asked != null && asked.changes.get(0).current.equals(m("auto", true, "fan", 3, "driverTemp", 24)),
                "car's own field: another change is asked about, and saving it keeps the saved fan");
        ac.capability(Setting.CLIMATE).value = m("auto", false, "fan", 5, "driverTemp", 21);
        asked = new ChangeDetector().check(auto, ac.state, false, ChangeDetector.readings(auto, ac));
        check(asked != null && Integer.valueOf(5).equals(asked.changes.get(0).current.get("fan")), "car's own field: with Auto switched off by the driver, their fan counts");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
