package com.chrisfriday.driverprofiles.profiles;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** The "save these changes?" question while it waits for an answer: asked again, it takes in what has happened since. Run from app/ by test/run.sh. */
public class ChangePromptTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Map<String, Object> m(Object... kv) { return FakeCarBackend.m(kv); }

    static Profile driver(String id) {
        Profile p = new Profile();
        p.id = id;
        p.name = id;
        p.offerSaveChanges = true;
        for (Setting s : new Setting[] {Setting.DRIVE_MODE, Setting.ADAS_LANE, Setting.ADAS_AEB}) {
            p.entry(s.key).ticked = true;
            p.entry(s.key).lastUsed = false;
        }
        p.entry(Setting.DRIVE_MODE.key).config = m("mode", "eco");
        p.entry(Setting.ADAS_LANE.key).config = m("mode", "off");
        p.entry(Setting.ADAS_AEB.key).config = m("on", true);
        return p;
    }

    /** The car's readings: the drive mode and lane assist given (null: cannot be read), emergency braking as given. */
    static Map<Setting, Map<String, Object>> car(String drive, String lane, boolean aeb) {
        Map<Setting, Map<String, Object>> now = new EnumMap<>(Setting.class);
        if (drive != null) now.put(Setting.DRIVE_MODE, m("mode", drive));
        if (lane != null) now.put(Setting.ADAS_LANE, m("mode", lane));
        now.put(Setting.ADAS_AEB, m("on", aeb));
        return now;
    }

    static String listed(ChangeDetector.Prompt p) {
        if (p == null) return "none";
        StringBuilder s = new StringBuilder();
        for (ChangeDetector.Change c : p.changes) s.append(c.setting.name()).append('=').append(new LinkedHashMap<>(c.current).values()).append(p.ticked.contains(c.setting) ? "+ " : "- ");
        return s.toString().trim();
    }

    public static void main(String[] args) {
        TestLang.en();
        CarState parked = new CarState(CarState.Gear.P, 0, CarState.Power.ON, false, false, null);
        Profile alex = driver("alex"), sam = driver("sam");

        ChangeDetector d = new ChangeDetector();
        ChangeDetector.Prompt first = d.check(alex, parked, false, car("eco", "assist", false));
        check(listed(first).equals("ADAS_LANE=[assist]+ ADAS_AEB=[false]-") && first.profileId.equals("alex") && d.waiting() == first,
                "asked, and waiting for an answer; a safety system starts unticked: " + listed(first));
        first.ticked.remove(Setting.ADAS_LANE);
        first.ticked.add(Setting.ADAS_AEB);

        ChangeDetector.Prompt second = d.check(alex, parked, false, car("sport", "assist", false));
        check(listed(second).equals("ADAS_LANE=[assist]- ADAS_AEB=[false]+ DRIVE_MODE=[sport]+") && d.waiting() == second,
                "asked again unanswered: everything that differs, the driver's ticks kept: " + listed(second));
        ChangeDetector.Prompt same = d.check(alex, parked, false, car("sport", "assist", false));
        check(same != null && same.sameQuestion(second) && !second.sameQuestion(first), "nothing new: the same question");

        second.ticked.add(Setting.ADAS_LANE);
        ChangeDetector.Prompt moved = d.check(alex, parked, false, car("sport", "warn", true));
        check(listed(moved).equals("ADAS_LANE=[warn]+ DRIVE_MODE=[sport]+"), "put back since: dropped; changed again: asked with the new value, ticked as usual: " + listed(moved));
        moved.ticked.remove(Setting.DRIVE_MODE);
        ChangeDetector.Prompt unread = d.check(alex, parked, false, car(null, "warn", true));
        check(listed(unread).equals("ADAS_LANE=[warn]+ DRIVE_MODE=[sport]-"), "one that cannot be read just now is still asked: " + listed(unread));

        CarState driving = new CarState(CarState.Gear.D, 30, CarState.Power.ON, false, false, null);
        check(d.check(alex, driving, false, car("eco", "off", true)) == null && d.waiting() == unread, "a check that cannot be made leaves the question waiting");
        check(d.check(alex, parked, false, car("eco", "off", true)) == null && d.waiting() == null, "everything put back: nothing left to ask");

        d = new ChangeDetector();
        ChangeDetector.Prompt asked = d.check(alex, parked, false, car("sport", "off", true));
        d.answered(asked);
        check(d.waiting() == null && d.check(alex, parked, false, car("sport", "off", true)) == null, "answered: not asked again for the same values");

        d = new ChangeDetector();
        ChangeDetector.Prompt old = d.check(alex, parked, false, car("sport", "off", true));
        ChangeDetector.Prompt newer = d.check(alex, parked, false, car("sport", "assist", true));
        d.answered(old);
        check(d.waiting() == newer, "answering an older question leaves the newer one waiting");

        d = new ChangeDetector();
        d.check(alex, parked, false, car("sport", "off", true));
        ChangeDetector.Prompt others = d.check(sam, parked, false, car("eco", "assist", true));
        check(listed(others).equals("ADAS_LANE=[assist]+") && others.profileId.equals("sam"), "another driver's question is their own: " + listed(others));
        d.reset();
        check(d.waiting() == null, "another driver loaded: nothing waits");

        ChangeDetector r = new ChangeDetector();
        Map<Setting, Map<String, Object>> tilted = car("sport", null, true);
        tilted.put(Setting.MIRROR_POSITION, m("yLeft", 20));
        check(r.holdTiltedMirrors(tilted, 100) == 0 && tilted.containsKey(Setting.MIRROR_POSITION), "no reversing: the mirrors are compared");
        r.gear(CarState.Gear.R, 1000);
        r.gear(CarState.Gear.P, 5000);
        check(r.holdTiltedMirrors(tilted, 5800) == ChangeDetector.MIRROR_SETTLE_MS - 800 && !tilted.containsKey(Setting.MIRROR_POSITION)
                && tilted.containsKey(Setting.DRIVE_MODE), "reversed into the space: the tilted mirrors are left out, the rest are compared");
        tilted.put(Setting.MIRROR_POSITION, m("yLeft", 50));
        check(r.holdTiltedMirrors(tilted, 5000 + ChangeDetector.MIRROR_SETTLE_MS) == 0 && tilted.containsKey(Setting.MIRROR_POSITION), "once they are back they are compared again");

        if (fails > 0) { System.out.println(fails + " FAILED"); System.exit(1); }
        System.out.println("all passed");
    }
}
