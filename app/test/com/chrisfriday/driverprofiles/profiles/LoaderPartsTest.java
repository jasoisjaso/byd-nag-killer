package com.chrisfriday.driverprofiles.profiles;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * ProfileLoader's read-back over the real Sealion Parts (BydParts) through PartsCapability, with a scripted car that behaves like the Climate does: on Auto the
 * car chooses the fan and air distribution itself. Pins that the loader leaves out what the capability says the car now decides (notCompared), and still
 * reports a real mismatch. Everything else on the car is the in-app fake. Run by test/run.sh.
 */
public class LoaderPartsTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static Map<String, Object> m(Object... kv) { Map<String, Object> o = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); return o; }

    /** The car's numbers by getter. A write sets its getter; on Auto the car picks the fan and distribution; a "dead" setter is accepted and ignored. */
    static final class CarPort implements PartsCapability.Port {
        final Map<String, Integer> raw = new HashMap<>();
        final Set<String> dead = new HashSet<>();
        CarPort() {
            raw.put("getAcTemperatureControlMode", 2); raw.put("getTempratureMain", 20); raw.put("getTempratureDeputy", 20); raw.put("getAcControlMode", 1);
            raw.put("getAcWindLevel", 1); raw.put("getAcWindMode", 1); raw.put("getAcCompressorMode", 1); raw.put("getAcCycleMode", 1); raw.put("getSpeedReminderValue", 100);
        }
        public boolean connected() { return true; }
        public boolean settingFitted() { return true; }
        public boolean fitted(PartsCapability.Part p) { return true; }
        public int read(PartsCapability.Part p) { return raw.get(p.getter); }
        public void write(PartsCapability.Part p, int value) {
            if (dead.contains(p.setter)) return;
            raw.put(p.getter, value);
            if (p.setter.equals("setAcControlMode") && value == 2) { raw.put("getAcWindLevel", 7); raw.put("getAcWindMode", 5); }   // Auto: the car chooses
        }
        public void listening(boolean any) {}
    }

    static CarBackend car(final CarBackend.Capability climate, final CarBackend.Capability speed, final FakeCarBackend inner) {
        return new CarBackend() {
            public String name() { return "parts"; }
            public Capability capability(Setting s) { return s == Setting.CLIMATE ? climate : s == Setting.ADAS_SPEED_WARN ? speed : inner.capability(s); }
            public CarState state() { return inner.state(); }
            public void addCarListener(CarListener l) { inner.addCarListener(l); }
            public void removeCarListener(CarListener l) { inner.removeCarListener(l); }
        };
    }

    /** Load a profile holding one ticked Setting; returns what the loader found. @param keepExcuses false = the capability excuses nothing (to show the loader consults it) */
    static ProfileLoader.Result load(Setting s, Map<String, Object> config, CarPort port, boolean keepExcuses) throws Exception {
        FakeCarBackend inner = new FakeCarBackend();
        inner.setPower(CarState.Power.ON);
        PartsCapability climate = new PartsCapability(Setting.CLIMATE, BydParts.parts(Setting.CLIMATE), port, PartsCapability.Policy.STRICT, x -> { }, false, keepExcuses ? BydParts.notCompared(Setting.CLIMATE) : null);
        PartsCapability speed = new PartsCapability(Setting.ADAS_SPEED_WARN, new java.util.ArrayList<PartsCapability.Part>(EvoWire.parts(Setting.ADAS_SPEED_WARN)), port, PartsCapability.Policy.STRICT, x -> { }, false, keepExcuses ? BydParts.notCompared(Setting.ADAS_SPEED_WARN) : null);
        Profile p = new Profile(); p.id = "p"; p.name = "P";
        Profile.Entry e = p.entry(s.key);
        e.ticked = true;
        e.config = config;
        return new ProfileLoader(car(climate, speed, inner)).load(p, 0);
    }

    public static void main(String[] args) throws Exception {
        TestLang.en();
        String air = Setting.CLIMATE.field("distribution").choices[0];

        // on Auto the car picks the fan and distribution: they differ from what the profile holds, and that is not a mismatch
        CarPort a = new CarPort();
        ProfileLoader.Result r = load(Setting.CLIMATE, m("sync", false, "driverTemp", 21, "passengerTemp", 24, "auto", true, "fan", 3, "distribution", air), a, true);
        check(r.applied.contains(Setting.CLIMATE) && a.raw.get("getAcControlMode") == 2 && a.raw.get("getAcWindLevel") == 7, "climate on Auto: applied, and the car chose its own fan (" + a.raw.get("getAcWindLevel") + ")");
        check(r.mismatches.isEmpty(), "climate on Auto: the fan and distribution the car chose are not reported as not kept: " + r.mismatches);
        // the same load, with nothing excused: the loader does report them, so it is the capability's excuse that keeps it quiet
        ProfileLoader.Result r2 = load(Setting.CLIMATE, m("sync", false, "driverTemp", 21, "passengerTemp", 24, "auto", true, "fan", 3, "distribution", air), new CarPort(), false);
        check(r2.mismatches.containsKey(Setting.CLIMATE) && r2.mismatches.get(Setting.CLIMATE).contains("fan"), "climate on Auto, nothing excused: the fan is reported (" + r2.mismatches.get(Setting.CLIMATE) + ")");

        // off Auto a fan the car did not take IS reported
        CarPort b = new CarPort();
        b.dead.add("setAcWindLevel");
        ProfileLoader.Result r3 = load(Setting.CLIMATE, m("auto", false, "fan", 3), b, true);
        check(r3.mismatches.containsKey(Setting.CLIMATE) && r3.mismatches.get(Setting.CLIMATE).contains("fan"), "climate off Auto: a fan the car did not keep is reported (" + r3.mismatches.get(Setting.CLIMATE) + ")");

        // synced: only the driver's temperature is sent, so the passenger's is not compared; separate, a passenger temperature not kept is reported
        CarPort c = new CarPort();
        ProfileLoader.Result r4 = load(Setting.CLIMATE, m("sync", true, "driverTemp", 21, "passengerTemp", 24), c, true);
        check(c.raw.get("getTempratureMain") == 21 && c.raw.get("getTempratureDeputy") == 20 && r4.mismatches.isEmpty(), "climate synced: only the driver's temperature is sent, and the passenger's is not reported: " + r4.mismatches);
        CarPort d = new CarPort();
        d.dead.add("setAcTemperatureDeputy");
        ProfileLoader.Result r5 = load(Setting.CLIMATE, m("sync", false, "driverTemp", 21, "passengerTemp", 24), d, true);
        check(r5.mismatches.containsKey(Setting.CLIMATE) && r5.mismatches.get(Setting.CLIMATE).contains("passengerTemp"), "climate separate: a passenger temperature the car did not keep is reported (" + r5.mismatches.get(Setting.CLIMATE) + ")");

        // the speed alarm: off is one write of 241 and the car then holds no speed, so the speed is not compared; on, the speed is written and compared
        CarPort e = new CarPort();
        ProfileLoader.Result r6 = load(Setting.ADAS_SPEED_WARN, m("on", false, "speed", 130), e, true);
        check(e.raw.get("getSpeedReminderValue") == 241 && r6.applied.contains(Setting.ADAS_SPEED_WARN) && r6.mismatches.isEmpty(), "speed alarm off: 241 is written, and the speed it no longer holds is not reported: " + r6.mismatches);
        ProfileLoader.Result r7 = load(Setting.ADAS_SPEED_WARN, m("on", false, "speed", 130), new CarPort(), false);
        check(r7.mismatches.containsKey(Setting.ADAS_SPEED_WARN), "speed alarm off, nothing excused: the speed is reported, so the excuse is doing the work");
        CarPort f = new CarPort();
        ProfileLoader.Result r8 = load(Setting.ADAS_SPEED_WARN, m("on", true, "speed", 150), f, true);
        check(f.raw.get("getSpeedReminderValue") == 150 && r8.mismatches.isEmpty(), "speed alarm on: the speed is written and kept");
        CarPort g = new CarPort();
        g.dead.add("setSpeedReminderValue");
        ProfileLoader.Result r9 = load(Setting.ADAS_SPEED_WARN, m("on", true, "speed", 150), g, true);
        check(r9.mismatches.containsKey(Setting.ADAS_SPEED_WARN), "speed alarm on: a speed the car did not keep is reported");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
