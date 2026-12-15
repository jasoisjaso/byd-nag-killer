package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The Sealion's Parts port over an in-memory car: what is fitted, what a write sends, and which changes are the driver's. Run from app/ by test/run.sh. */
public class SealionPartsPortTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** A car that answers by "svc.method[args]", has the calls it was given, and records what it was sent. */
    static final class Car implements CarCalls {
        final Map<String, Integer> answers = new HashMap<>();
        final Set<String> has = new HashSet<>();
        final List<String> sent = new ArrayList<>();
        Car answer(String svc, String m, int v, int... args) { answers.put(key(svc, m, args), v); return this; }
        Car has(PartsCapability.Part p) { has.add(p.target + "." + p.setter); has.add(p.target + "." + p.getter); return this; }
        static String key(String svc, String m, int... args) { return svc + "." + m + Arrays.toString(args); }
        @Override public int raw(String svc, String m, int... args) {
            sent.add(key(svc, m, args));
            Integer v = answers.get(key(svc, m, args));
            return v == null ? Gates.NO_ANSWER : v;
        }
        @Override public boolean has(String svc, String m) { return has.contains(svc + "." + m); }
    }

    static final class Clock implements Scheduler {
        long t = 10_000;
        @Override public long now() { return t; }
        @Override public void after(long d, Runnable r) { throw new UnsupportedOperationException(); }
    }

    static final class Rig {
        final Car car = new Car();
        final Clock clock = new Clock();
        final List<String> log = new ArrayList<>();
        boolean connected = true, nav = false;
        final SealionPartsPort port;
        Rig(Setting s) { port = new SealionPartsPort(s, () -> connected ? car : null, () -> nav, clock, log::add); }
    }

    static PartsCapability.Part part(Setting s, String field) {
        for (PartsCapability.Part p : BydParts.parts(s)) if (p.field.equals(field)) return p;
        throw new IllegalArgumentException(s + "." + field);
    }

    public static void main(String[] args) throws Exception {
        PartsCapability.Part hudOn = part(Setting.HUD, "on");

        // not connected
        Rig off = new Rig(Setting.HUD);
        off.connected = false;
        check(!off.port.connected() && !off.port.settingFitted() && !off.port.fitted(hudOn), "not connected: not connected, not fitted");
        try { off.port.read(hudOn); check(false, "not connected: read throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().equals("the car isn't connected yet"), "not connected: read says so"); }
        try { off.port.write(hudOn, 1); check(false, "not connected: write throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().equals("the car isn't connected yet"), "not connected: write says so"); }
        check(off.port.writable(hudOn), "not connected: a Part is not called locked");

        // the Setting's own gate: the HUD page exists when body.hasMessage(156) reads 1
        Rig hud = new Rig(Setting.HUD);
        check(!hud.port.settingFitted(), "settingFitted: the gate gets no answer: not fitted");
        hud.car.answer("body", "hasMessage", 0, 156);
        check(!hud.port.settingFitted(), "settingFitted: the gate reads 0: not fitted");
        hud.car.answer("body", "hasMessage", 1, 156);
        check(hud.port.settingFitted(), "settingFitted: the gate reads 1: fitted");
        check(BydParts.settingGate(Setting.WELCOME) == null && new Rig(Setting.WELCOME).port.settingFitted(), "settingFitted: a Setting with no gate of its own is fitted once connected");

        // a Part needs its setter and its getter
        check(!hud.port.fitted(hudOn), "fitted: the car has neither call: not on the car");
        hud.car.has.add(hudOn.target + "." + hudOn.setter);
        check(!hud.port.fitted(hudOn), "fitted: a setter without its getter: not on the car");
        hud.car.has(hudOn);
        check(hud.port.fitted(hudOn), "fitted: both calls and no gate of its own: on the car");

        // a Part's own gate, and the navigation app
        PartsCapability.Part rotation = part(Setting.HUD, "rotation"), navi = part(Setting.HUD, "navigation");
        hud.car.has(rotation).has(navi);
        check(!hud.port.fitted(rotation), "fitted: the HUD's full controls are not confirmed: rotation is not on the car");
        hud.car.answer("setting", "getHudModeParams", 1);
        check(hud.port.fitted(rotation), "fitted: getHudModeParams reads 1: rotation is on the car");
        check(!hud.port.fitted(navi), "fitted: the Navi Part needs an installed navigation app");
        hud.nav = true;
        check(hud.port.fitted(navi) && hud.port.fitted(rotation), "fitted: with a navigation app the Navi Part is on, and rotation does not need one");

        // writable follows its own gate
        PartsCapability.Part feel = part(Setting.STEERING_FEEL, "feel");
        Rig st = new Rig(Setting.STEERING_FEEL);
        check(!st.port.writable(feel), "writable: the gate gets no answer: locked");
        st.car.answer("setting", "getSteerAssisSupported", 1);
        check(!st.port.writable(feel), "writable: the gate reads 1: locked");
        st.car.answer("setting", "getSteerAssisSupported", 0);
        check(st.port.writable(feel), "writable: the gate reads 0: free");
        check(hud.port.writable(hudOn), "writable: a Setting with no gate on writing is free");

        // read
        hud.car.answer("setting", hudOn.getter, 1);
        check(hud.port.read(hudOn) == 1, "read: the car's number");
        try { hud.port.read(part(Setting.HUD, "height")); check(false, "read: no answer throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().equals("the car didn't answer getHudHeight"), "read: no answer names the getter"); }

        // write: the leading arguments go first
        PartsCapability.Part sync = part(Setting.CLIMATE, "sync");
        Rig cl = new Rig(Setting.CLIMATE);
        cl.car.answer("hvac", sync.setter, 0, 0, 2);
        cl.port.write(sync, 2);
        check(cl.car.sent.equals(Arrays.asList("hvac.setAcTemperatureControlMode[0, 2]")), "write: the leading 0 goes before the number: " + cl.car.sent);
        try { cl.port.write(part(Setting.CLIMATE, "ac"), 1); check(false, "write: no answer throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().equals("the car didn't answer setAcCompressorMode"), "write: a refusal names the setter"); }

        // the Echo window: the Climate watches the car, and the app's own write is not the driver's
        Rig e = new Rig(Setting.CLIMATE);
        e.car.has(sync);
        PartsCapability cap = new PartsCapability(Setting.CLIMATE, Arrays.asList(sync), e.port, PartsCapability.Policy.STRICT, x -> { }, false, null);
        e.port.bind(cap);
        List<Object> heard = new ArrayList<>();
        e.car.answer("hvac", sync.getter, 1);
        e.port.carChanged();
        check(heard.isEmpty(), "echo: nobody is listening: carChanged does nothing");
        cap.addListener((s, v, driver) -> heard.add(v.get("sync")));
        e.car.answer("hvac", sync.getter, 1);
        e.port.carChanged();
        check(heard.isEmpty(), "echo: the first listener seeds the reading, so the same value is not a change");
        e.car.answer("hvac", sync.getter, 2);
        e.port.carChanged();
        check(heard.size() == 1, "echo: a change nobody wrote is the driver's: " + heard);
        check(e.log.size() == 1 && e.log.get(0).startsWith("car changed " + Setting.CLIMATE.key + " (the driver)"), "echo: the driver's change is logged: " + e.log);
        e.car.answer("hvac", sync.setter, 0, 0, 1);
        e.port.write(sync, 1);
        e.car.answer("hvac", sync.getter, 1);
        e.clock.t += 2_900;
        e.port.carChanged();
        check(heard.size() == 1, "echo: the car's echo of our own write, 2.9 s later, is not the driver's");
        e.car.answer("hvac", sync.getter, 2);
        e.clock.t += 200;
        e.port.carChanged();
        check(heard.size() == 2, "echo: past 3 s the same kind of change is the driver's");

        // only the Climate seeds the filter on listening
        Rig other = new Rig(Setting.HUD);
        PartsCapability hudCap = new PartsCapability(Setting.HUD, Arrays.asList(hudOn), other.port, PartsCapability.Policy.STRICT, x -> { }, false, null);
        other.port.bind(hudCap);
        other.car.has(hudOn).answer("setting", hudOn.getter, 1);
        List<Object> hudHeard = new ArrayList<>();
        hudCap.addListener((s, v, driver) -> hudHeard.add(v));
        other.car.answer("setting", hudOn.getter, 2);
        other.port.carChanged();
        check(hudHeard.isEmpty(), "echo: another Setting is not seeded, so its first reading is not a change");

        {   // BYD's page picks the getter by the car's CAN messages
            PartsCapability.Part signs = part(Setting.SIGN_RECOGNITION, "on"), warning = part(Setting.ADAS_FCW, "warning");
            Rig r = new Rig(Setting.SIGN_RECOGNITION);
            r.car.has(signs).answer("assist", "getTrafficSignRecognize316State", 7);
            check(r.port.fitted(signs) && r.port.read(signs) == 7, "signals: no message answered: the Part's own getter");
            r.car.answer("body", "hasMessage", 1, 137).answer("assist", "getTrafficSignRecognize2B4State", 2);
            check(!r.port.fitted(signs), "signals: the other getter is not on the car: not fitted");
            r.car.has.add("assist.getTrafficSignRecognize2B4State");
            check(r.port.fitted(signs) && Boolean.TRUE.equals(signs.codec.decode(r.port.read(signs))), "signals: message 137: the 2B4 getter");
            r.car.answer("body", "hasMessage", 1, 141).answer("assist", "getTrafficSignRecognize2D5State", 5);
            r.car.has.add("assist.getTrafficSignRecognize2D5State");
            check(Boolean.TRUE.equals(signs.codec.decode(r.port.read(signs))), "signals: message 141 comes first, and 2D5 reads 5 as on");
            r.car.answer("assist", "getTrafficSignRecognize2D5State", 6);
            check(signs.codec.decode(r.port.read(signs)) == null, "signals: 2D5 reading 6 is unavailable");
            Rig f = new Rig(Setting.ADAS_FCW);
            f.car.has(warning).answer("body", "hasMessage", 1, 112).answer("assist", "getPredictCrashAlert32DMode", 2).answer("assist", "getPredictCrashAlert138Mode", 3);
            f.car.has.add("assist.getPredictCrashAlert138Mode");
            check("early".equals(warning.codec.decode(f.port.read(warning))), "signals: message 112: the forward warning is read from 138");
        }

        // a Part that is an Android Global setting: read and written as a setting, never as a call to the car
        final Map<String, Integer> sys = new HashMap<>();
        final boolean[] may = {true};
        final boolean[] takes = {true};
        SealionPartsPort g = new SealionPartsPort(Setting.INSTRUMENT, () -> new Car(), () -> true, new Clock(), line -> { });
        g.useGlobals(new SealionPartsPort.Globals() {
            @Override public int get(String key) { return sys.containsKey(key) ? sys.get(key) : 0; }
            @Override public boolean canWrite() { return may[0]; }
            @Override public boolean put(String key, int v) { if (takes[0]) sys.put(key, v); return takes[0]; }
        });
        PartsCapability.Part nav = null;
        for (PartsCapability.Part p : BydParts.parts(Setting.INSTRUMENT)) if (p.field.equals("navDisplay")) nav = p;
        check(nav != null && SealionPartsPort.GLOBAL.equals(nav.target), "the navigation display is a Global setting Part");
        check(g.fitted(nav), "a Global Part is there while the app may write settings");
        try { g.write(nav, 4); check(sys.get(nav.setter) == 4, "a Global Part writes the setting"); } catch (CarBackend.CarException ex) { check(false, "a Global Part writes the setting: " + ex); }
        try { check(g.read(nav) == 4, "...and reads it back"); } catch (CarBackend.CarException ex) { check(false, "a Global Part reads the setting: " + ex); }
        takes[0] = false;
        try { g.write(nav, 2); check(false, "a refused write throws"); } catch (CarBackend.CarException ex) { check(true, "a refused write throws: " + ex.getMessage()); }
        may[0] = false;
        check(!g.fitted(nav), "without the grant the Part is not offered");
        try { g.write(nav, 2); check(false, "no grant: a write throws"); } catch (CarBackend.CarException ex) { check(true, "no grant: a write throws and says how to fix it: " + ex.getMessage()); }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
