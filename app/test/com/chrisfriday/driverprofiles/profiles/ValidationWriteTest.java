package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The app's write test of one field at the car (#20), through the real gate and Load, over the real Sealion Parts (BydParts) and the car of
 * LoaderPartsTest, plus a seat for the recall. Run by test/run.sh.
 */
public class ValidationWriteTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static Map<String, Object> m(Object... kv) { return LoaderPartsTest.m(kv); }

    /** The car's Parts, with a record of what was written. */
    static final class Port implements PartsCapability.Port {
        final LoaderPartsTest.CarPort car = new LoaderPartsTest.CarPort();
        final List<String> writes = new ArrayList<>();
        public boolean connected() { return true; }
        public boolean settingFitted() { return true; }
        public boolean fitted(PartsCapability.Part p) { return true; }
        public int read(PartsCapability.Part p) { return car.read(p); }
        public void write(PartsCapability.Part p, int value) { writes.add(p.setter + "=" + value); car.write(p, value); }
        public void listening(boolean any) {}
        int raw(String getter) { return car.raw.get(getter); }
    }

    /** A seat that goes where its own memory says, as the car does: it reports positions and no "recall". */
    static final class Seat implements CarBackend.Capability {
        final Map<String, Object> at = m("horizontal", 50, "backrest", 40);
        final List<Map<String, Object>> writes = new ArrayList<>();
        public Setting setting() { return Setting.SEAT_POSITION; }
        public boolean isSupported() { return true; }
        public Map<String, Object> read() { return new LinkedHashMap<>(at); }
        public void write(Map<String, Object> v) {
            writes.add(new LinkedHashMap<>(v));
            if (Setting.recallSlot(v) == 1) at.putAll(m("horizontal", 35, "backrest", 25));
            for (String k : at.keySet()) if (v.containsKey(k)) at.put(k, v.get(k));
        }
        public boolean asyncWrite() { return true; }
        public void addListener(CarBackend.SettingListener l) {}
        public void removeListener(CarBackend.SettingListener l) {}
    }

    /** The car as the validation tool meets it: the raw capabilities, and a Load that goes through the gate to them. */
    static final class Bench {
        final Port port = new Port();
        final Seat seat = new Seat();
        final ValidationStore store = new ValidationStore(null);
        final Map<Setting, CarBackend.Capability> raw = new java.util.EnumMap<>(Setting.class);
        final ProfileLoader loader;
        Bench() {
            for (Setting s : new Setting[]{Setting.CLIMATE, Setting.ADAS_SPEED_WARN})
                raw.put(s, new PartsCapability(s, s == Setting.ADAS_SPEED_WARN ? new java.util.ArrayList<PartsCapability.Part>(EvoWire.parts(s)) : BydParts.parts(s), port, PartsCapability.Policy.STRICT, x -> { }, false, BydParts.notCompared(s)));
            raw.put(Setting.SEAT_POSITION, seat);
            final FakeCarBackend inner = new FakeCarBackend();
            inner.setPower(CarState.Power.ON);
            loader = new ProfileLoader(new CarBackend() {
                public String name() { return "bench"; }
                public Capability capability(Setting s) { return new GatedCapability(raw.get(s), store); }
                public CarState state() { return inner.state(); }
                public void addCarListener(CarListener l) {}
                public void removeCarListener(CarListener l) {}
            });
        }
        void mark(Setting s, ValidationStore.State state, String... fields) { for (String f : fields) store.mark(s, f, state, "exact", 0, "", 0L); }
        ValidationWrite begin(Setting s, String field) throws Exception { return ValidationWrite.begin(loader, raw.get(s), store, s, field); }
    }

    public static void main(String[] args) throws Exception {
        TestLang.en();

        // only the tested field is sent: a sibling that passed keeps what the car has
        Bench b = new Bench();
        b.port.car.raw.put("getTempratureMain", 19);
        b.port.car.raw.put("getTempratureDeputy", 25);
        b.port.car.raw.put("getAcTemperatureControlMode", 2);
        b.mark(Setting.CLIMATE, ValidationStore.State.VALIDATED, "driverTemp", "auto", "sync");
        b.mark(Setting.CLIMATE, ValidationStore.State.READ_OK, "passengerTemp");
        ValidationWrite w = b.begin(Setting.CLIMATE, "passengerTemp");
        ValidationWrite.Sent sent = w.send(21, 0);
        check(sent.held == null && sent.load.applied.contains(Setting.CLIMATE) && sent.load.mismatches.isEmpty(), "passenger temperature: sent and kept: " + sent.held);
        check(b.port.writes.equals(Arrays.asList("setAcTemperatureDeputy=21")), "...and nothing else was written, though three siblings had passed: " + b.port.writes);
        check(w.restore(0) != null && b.port.raw("getTempratureDeputy") == 25 && b.port.raw("getTempratureMain") == 19, "restore: the original goes back, the driver's temperature never moved");
        ValidationWrite.Check c = w.check(0);
        check(c.back && c.changed.isEmpty(), "check: back as it was, nothing else changed: " + c.changed);

        // the car decides the field itself: held, nothing sent, and the owner is told what to change
        Bench a = new Bench();
        a.port.car.raw.put("getAcControlMode", 2);   // on Auto
        a.mark(Setting.CLIMATE, ValidationStore.State.VALIDATED, "auto");
        a.mark(Setting.CLIMATE, ValidationStore.State.READ_OK, "fan");
        ValidationWrite fan = a.begin(Setting.CLIMATE, "fan");
        String why = fan.carDecides();
        check(why != null && why.contains("on the car: auto = off"), "climate on Auto: the fan is held, and the reason says to turn auto off: " + why);
        ValidationWrite.Sent held = fan.send(4, 0);
        check(held.held != null && held.load == null && a.port.writes.isEmpty(), "...and sending it writes nothing: " + a.port.writes);
        a.port.car.raw.put("getAcControlMode", 1);
        check(fan.carDecides() == null && fan.send(4, 0).held == null && a.port.writes.equals(Arrays.asList("setAcWindLevel=4")), "off Auto the fan goes out: " + a.port.writes);
        Bench s = new Bench();
        s.port.car.raw.put("getAcTemperatureControlMode", 1);   // synced
        String synced = s.begin(Setting.CLIMATE, "passengerTemp").carDecides();
        check(synced != null && synced.contains("on the car: sync = off"), "synced: the passenger temperature is held: " + synced);
        check(s.begin(Setting.CLIMATE, "sync").carDecides() == null && s.begin(Setting.CLIMATE, "driverTemp").carDecides() == null, "...but Sync and the driver's temperature are not");
        Bench off = new Bench();
        off.port.car.raw.put("getSpeedReminderValue", 241);
        String alarmOff = off.begin(Setting.ADAS_SPEED_WARN, "speed").carDecides();
        check(alarmOff != null && alarmOff.contains("on the car: on = on"), "speed alarm off: its speed is held: " + alarmOff);

        // speed alarm On is sent as a speed, so it waits for Speed to pass and then carries the car's speed
        Bench sp = new Bench();
        sp.port.car.raw.put("getSpeedReminderValue", 241);
        sp.mark(Setting.ADAS_SPEED_WARN, ValidationStore.State.READ_OK, "on", "speed");
        ValidationWrite on = sp.begin(Setting.ADAS_SPEED_WARN, "on");
        ValidationWrite.Sent early = on.send(true, 0);
        check(early.held != null && early.held.contains("speed") && sp.port.writes.isEmpty(), "speed alarm On, speed only read ok: held: " + early.held);
        sp.mark(Setting.ADAS_SPEED_WARN, ValidationStore.State.VALIDATED, "speed");
        ValidationWrite.Sent now = on.send(true, 0);
        check(now.held == null && sp.port.writes.equals(Arrays.asList("setSpeedReminderValue=" + Wire.SPEED_DEFAULT)), "once speed has passed, On goes out with the car's speed: " + sp.port.writes);
        on.restore(0);
        check(sp.port.raw("getSpeedReminderValue") == 241 && on.check(0).back, "restore: the alarm is off again");
        Bench kept = new Bench();
        kept.port.car.raw.put("getSpeedReminderValue", 90);
        kept.mark(Setting.ADAS_SPEED_WARN, ValidationStore.State.VALIDATED, "on", "speed");
        ValidationWrite toOff = kept.begin(Setting.ADAS_SPEED_WARN, "on");
        toOff.send(false, 0);
        toOff.restore(0);
        check(kept.port.raw("getSpeedReminderValue") == 90, "an alarm that was on at 90 comes back at 90, not at the default: " + kept.port.raw("getSpeedReminderValue"));

        // the car did not come back: the check says what it had and what it has
        Bench d = new Bench();
        d.mark(Setting.CLIMATE, ValidationStore.State.READ_OK, "driverTemp");
        ValidationWrite dt = d.begin(Setting.CLIMATE, "driverTemp");
        dt.send(25, 0);
        d.port.car.dead.add("setAcTemperatureMain");
        dt.restore(0);
        ValidationWrite.Check lost = dt.check(0);
        check(!lost.back && Integer.valueOf(20).equals(lost.was) && Integer.valueOf(25).equals(lost.is), "a restore the car ignores is reported: was " + lost.was + ", is " + lost.is);
        check(dt.check(5).back, "within the owner's tolerance counts as back");

        // another field changing is listed, whether or not it has been checked
        Bench o = new Bench();
        o.mark(Setting.CLIMATE, ValidationStore.State.READ_OK, "auto");
        ValidationWrite au = o.begin(Setting.CLIMATE, "auto");
        au.send(true, 0);   // the car picks its own fan and air direction
        au.restore(0);
        ValidationWrite.Check side = au.check(0);
        check(side.back && side.changed.keySet().equals(new java.util.LinkedHashSet<>(Arrays.asList("fan", "distribution")))
                && Integer.valueOf(1).equals(side.changed.get("fan").get(0)) && Integer.valueOf(7).equals(side.changed.get("fan").get(1)),
                "testing Auto: the fan and air direction it moved are listed: " + side.changed.keySet());
        Bench auto = new Bench();
        auto.port.car.raw.put("getAcControlMode", 2);
        auto.mark(Setting.CLIMATE, ValidationStore.State.READ_OK, "ac");
        ValidationWrite ac = auto.begin(Setting.CLIMATE, "ac");
        auto.port.car.raw.put("getAcWindLevel", 4);
        check(ac.check(0).changed.isEmpty(), "while the car stays on Auto, its own fan changes are not listed");

        // seat recall: nothing to read, so nothing to put back; the seat that moved is listed
        Bench r = new Bench();
        check(ValidationWrite.writeOnly(Setting.SEAT_POSITION, "recall") && !ValidationWrite.writeOnly(Setting.SEAT_POSITION, "backrest"), "only the seat's recall is write-only");
        r.mark(Setting.SEAT_POSITION, ValidationStore.State.VALIDATED, "backrest");
        r.mark(Setting.SEAT_POSITION, ValidationStore.State.READ_OK, "recall");
        ValidationWrite rec = r.begin(Setting.SEAT_POSITION, "recall");
        ValidationWrite.Sent go = rec.send("position 1", 0);
        check(rec.carDecides() == null && go.load.applied.contains(Setting.SEAT_POSITION) && r.seat.writes.equals(Arrays.asList(m("recall", "position 1"))),
                "recall: only the recall is sent: " + r.seat.writes);
        check(rec.restore(0) == null && r.seat.writes.size() == 1, "...nothing is sent to put it back");
        ValidationWrite.Check moved = rec.check(0);
        check(moved.back && moved.changed.keySet().equals(new java.util.LinkedHashSet<>(Arrays.asList("horizontal", "backrest"))), "...and the positions it moved are listed: " + moved.changed.keySet());

        boolean bad = false;
        try { b.begin(Setting.CLIMATE, "nope"); } catch (IllegalArgumentException e) { bad = true; }
        check(bad, "a field the setting does not have is refused");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
