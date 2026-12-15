package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mac-side tests for PartsCapability: a scripted Port (what the car answers, what it was sent), parts shaped like the
 * Sealion's climate and speed alarm and the Evo's tolerant reads. Run by test/run.sh.
 */
public class PartsCapabilityTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> o = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    static List<String> l(String... s) { return Arrays.asList(s); }

    /** 1 on, 0 off, both ways. */
    static Wire.Codec sw() {
        return new Wire.Codec(Wire.Status.ASSUMED, "test", raw -> raw == 1 ? Boolean.TRUE : raw == 0 ? (Object) Boolean.FALSE : null,
                v -> v instanceof Boolean ? Integer.valueOf(((Boolean) v) ? 1 : 0) : null);
    }

    /** A whole number, any raw number understood. */
    static Wire.Codec num() {
        return new Wire.Codec(Wire.Status.ASSUMED, "test", raw -> raw < 0 ? null : (Object) Integer.valueOf(raw),
                v -> v instanceof Number ? Integer.valueOf(((Number) v).intValue()) : null);
    }

    static PartsCapability.Part part(String field, Wire.Codec c) {
        return new PartsCapability.Part(field, c, "dev", "get" + field, "set" + field);
    }

    /** The car: raw answers by getter, what was written (setter=raw, plus the part's leading arguments), what is fitted. */
    static final class ScriptedPort implements PartsCapability.Port {
        boolean connected = true, settingFitted = true;
        final Set<String> unfitted = new HashSet<>();
        final Map<String, Integer> answers = new HashMap<>();
        final Set<String> failingReads = new HashSet<>();
        String failingWrite;
        final List<String> writes = new ArrayList<>();
        final List<Boolean> listening = new ArrayList<>();
        public boolean connected() { return connected; }
        public boolean settingFitted() { return settingFitted; }
        public boolean fitted(PartsCapability.Part p) { return !unfitted.contains(p.field); }
        public int read(PartsCapability.Part p) throws CarBackend.CarException {
            if (failingReads.contains(p.field)) throw new CarBackend.CarException("no answer for " + p.getter);
            Integer v = answers.get(p.field);
            if (v == null) throw new CarBackend.CarException("not scripted: " + p.field);
            return v;
        }
        public void write(PartsCapability.Part p, int raw) throws CarBackend.CarException {
            if (p.field.equals(failingWrite)) throw new CarBackend.CarException("the car refused " + p.setter);
            writes.add(p.setter + "=" + raw + (p.pre.length > 0 ? "/pre" + Arrays.toString(p.pre) : ""));
        }
        public void listening(boolean any) { listening.add(any); }
        final Set<String> locked = new HashSet<>();
        public boolean writable(PartsCapability.Part p) { return !locked.contains(p.field); }
    }

    static PartsCapability make(ScriptedPort port, PartsCapability.Policy policy, List<String> log, PartsCapability.Part... parts) {
        return new PartsCapability(Setting.CLIMATE, Arrays.asList(parts), port, policy, log::add);
    }

    /** The value read, or the message when the read was refused. */
    static Object readOrWhy(PartsCapability c) {
        try { return c.read(); } catch (CarBackend.CarException e) { return e.getMessage(); }
    }

    public static void main(String[] args) throws Exception {
        TestLang.en();

        // STRICT read: fitted parts in table order, an unfitted part left out, a field named twice read once
        ScriptedPort a = new ScriptedPort();
        a.answers.put("on", 1); a.answers.put("level", 4); a.answers.put("gone", 1);
        a.unfitted.add("gone");
        PartsCapability sa = make(a, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("on", sw()), part("gone", sw()), part("level", num()), part("on", sw()));
        check(sa.read().equals(m("on", true, "level", 4)), "strict read: fitted parts in order, an unfitted part left out, a repeated field read once: " + sa.read());
        check(sa.fields().equals(new java.util.LinkedHashSet<>(l("on", "level"))), "strict fields: the fitted parts");
        check(sa.isSupported(), "strict: supported when the setting is fitted and a part is");

        // STRICT read: an unknown number, or a failed call, fails the whole read
        a.answers.put("on", 7);
        try { sa.read(); check(false, "strict read: an unknown number throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().contains("on"), "strict read: an unknown number throws and names the field: " + e.getMessage()); }
        a.answers.put("on", 1); a.failingReads.add("level");
        try { sa.read(); check(false, "strict read: a failed call throws"); }
        catch (CarBackend.CarException e) { check(true, "strict read: a failed call throws"); }
        a.failingReads.clear();

        // a lenient part: an answer nobody knows (the fan reads 0 while the climate is off) is left out, the rest of the reading still comes back
        a.answers.put("level", -1);
        PartsCapability lenientCap = make(a, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("on", sw()), part("level", num()).lenient());
        try {
            Map<String, Object> got = lenientCap.read();
            check(got.containsKey("on") && !got.containsKey("level"), "lenient part: the unknown answer is left out and the others are read: " + got);
        } catch (CarBackend.CarException e) { check(false, "lenient part: an unknown answer must not fail the read: " + e.getMessage()); }
        check(lenientCap.fields().contains("level"), "lenient part: the field is still offered");
        a.answers.put("level", 3);

        // not connected: read and write throw, supported and fields keep the last answer
        a.connected = false;
        try { sa.read(); check(false, "not connected: read throws"); } catch (CarBackend.CarException e) { check(e.getMessage().contains("connected"), "not connected: read says so"); }
        try { sa.write(m("on", true)); check(false, "not connected: write throws"); } catch (CarBackend.CarException e) { check(a.writes.isEmpty(), "not connected: write throws and sends nothing"); }
        check(sa.isSupported() && sa.fields().equals(new java.util.LinkedHashSet<>(l("on", "level"))), "not connected: supported and fields keep the last answer");
        a.connected = true;

        // the setting itself not fitted: not supported whatever the parts say
        a.settingFitted = false;
        check(!sa.isSupported(), "setting not fitted: not supported");
        a.settingFitted = true;
        ScriptedPort none = new ScriptedPort();
        none.unfitted.addAll(l("on", "level"));
        check(!make(none, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("on", sw()), part("level", num())).isSupported(), "no part fitted: not supported");

        // TOLERANT read: a part that fails or is not understood is left out, logged once per field, and an empty answer is an error
        ScriptedPort t = new ScriptedPort();
        t.answers.put("on", 1); t.answers.put("odd", 9); t.answers.put("level", 3);
        t.failingReads.add("broken");
        List<String> log = new ArrayList<>();
        PartsCapability st = make(t, PartsCapability.Policy.TOLERANT, log, part("on", sw()), part("broken", sw()), part("odd", sw()), part("level", num()));
        check(st.read().equals(m("on", true, "level", 3)), "tolerant read: parts that fail or are not understood are left out: " + st.read());
        st.read();
        int logged = 0;
        for (String x : log) if (x.contains("broken") || x.contains("odd")) logged++;
        check(logged == 2, "tolerant read: each part left out is logged once, not on every read (" + logged + " lines)");
        check(st.fields().equals(new java.util.LinkedHashSet<>(l("on", "level"))), "tolerant fields: the parts that answered");
        t.failingReads.addAll(l("on", "level")); t.answers.put("on", 9); t.answers.put("level", -1);
        try { st.read(); check(false, "tolerant read: nothing answered throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().contains("no answer"), "tolerant read: nothing answered throws: " + e.getMessage()); }
        check(!st.isSupported(), "tolerant: nothing answers, not supported");

        // write: table order, a field the value lacks is left alone, the Port sees each part's leading arguments
        ScriptedPort w = new ScriptedPort();
        PartsCapability sw1 = make(w, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("on", sw()), part("level", num()).pre(0), part("mode", num()));
        sw1.write(m("level", 5, "on", true));
        check(w.writes.equals(l("seton=1", "setlevel=5/pre[0]")), "write: in the table's order, leading arguments kept, an absent field untouched: " + w.writes);

        // write: a value the codec cannot send stops the write with an error naming the value
        w.writes.clear();
        try { sw1.write(m("on", "maybe", "level", 2)); check(false, "write: unsendable value throws"); }
        catch (CarBackend.CarException e) { check(e.getMessage().contains("maybe") && w.writes.isEmpty(), "write: an unsendable value throws, names it, and sends nothing before it: " + e.getMessage()); }
        // write: the car refusing one part stops the rest
        w.failingWrite = "on";
        try { sw1.write(m("on", true, "level", 2)); check(false, "write: a refused part throws"); }
        catch (CarBackend.CarException e) { check(w.writes.isEmpty(), "write: a refused part throws and the later parts are not sent"); }
        w.failingWrite = null;

        // write: STRICT leaves out a part this car lacks, TOLERANT sends it anyway (the Evo does not check fitment on write)
        ScriptedPort f = new ScriptedPort();
        f.unfitted.add("level");
        make(f, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("on", sw()), part("level", num())).write(m("on", true, "level", 2));
        check(f.writes.equals(l("seton=1")), "strict write: a part this car lacks is not sent: " + f.writes);
        f.writes.clear();
        make(f, PartsCapability.Policy.TOLERANT, new ArrayList<String>(), part("on", sw()), part("level", num())).write(m("on", true, "level", 2));
        check(f.writes.equals(l("seton=1", "setlevel=2")), "tolerant write: sent whether or not it answers: " + f.writes);

        // the speed alarm: one call, two Parts with opposite skips. Off writes only "on" (one number), on writes only the speed
        ScriptedPort sp = new ScriptedPort();
        PartsCapability speed = new PartsCapability(Setting.ADAS_SPEED_WARN, Arrays.asList(
                part("on", new Wire.Codec(Wire.Status.ASSUMED, "test", raw -> raw == 241 ? Boolean.FALSE : (Object) Boolean.TRUE, v -> Boolean.FALSE.equals(v) ? Integer.valueOf(241) : null)).skip(v -> !Boolean.FALSE.equals(v.get("on"))),
                part("speed", num()).skip(v -> Boolean.FALSE.equals(v.get("on")))), sp, PartsCapability.Policy.STRICT, x -> { },
                false, v -> Boolean.FALSE.equals(v.get("on")) ? Collections.singleton("speed") : Collections.<String>emptySet());
        speed.write(m("on", false, "speed", 100));
        check(sp.writes.equals(l("seton=241")), "speed alarm off: only the on part is sent: " + sp.writes);
        sp.writes.clear();
        speed.write(m("on", true, "speed", 100));
        check(sp.writes.equals(l("setspeed=100")), "speed alarm on: only the speed is sent: " + sp.writes);
        check(speed.notCompared(m("on", false, "speed", 100)).equals(Collections.singleton("speed")) && speed.notCompared(m("on", true)).isEmpty(), "speed alarm: the speed is not compared while it is off");

        // climate: the order that matters. Manual goes first, Auto goes last; on Auto the fan and distribution are not sent
        ScriptedPort cl = new ScriptedPort();
        java.util.function.Predicate<Map<String, Object>> onAuto = v -> Boolean.TRUE.equals(v.get("auto"));
        java.util.function.Predicate<Map<String, Object>> synced = v -> Boolean.TRUE.equals(v.get("sync"));
        PartsCapability climate = new PartsCapability(Setting.CLIMATE, Arrays.asList(
                part("sync", sw()),
                part("driverTemp", num()),
                part("passengerTemp", num()).skip(synced),
                part("auto", sw()).skip(onAuto),
                part("fan", num()).skip(onAuto),
                part("distribution", num()).skip(onAuto),
                part("ac", sw()),
                part("auto", sw()).skip(v -> !onAuto.test(v))), cl, PartsCapability.Policy.STRICT, x -> { }, false, v -> {
            Set<String> out = new HashSet<>();
            if (onAuto.test(v)) { out.add("fan"); out.add("distribution"); }
            if (synced.test(v)) out.add("passengerTemp");
            return out;
        });
        climate.write(m("auto", false, "fan", 3, "distribution", 2, "ac", true));
        check(cl.writes.equals(l("setauto=0", "setfan=3", "setdistribution=2", "setac=1")), "climate off Auto: Auto (manual) first, then fan and distribution: " + cl.writes);
        cl.writes.clear();
        climate.write(m("auto", true, "fan", 3, "distribution", 2, "ac", true));
        check(cl.writes.equals(l("setac=1", "setauto=1")), "climate on Auto: fan and distribution not sent, Auto goes last: " + cl.writes);
        cl.writes.clear();
        climate.write(m("sync", true, "driverTemp", 21, "passengerTemp", 24));
        check(cl.writes.equals(l("setsync=1", "setdriverTemp=21")), "climate synced: only the driver's temperature is sent: " + cl.writes);
        check(climate.notCompared(m("auto", true, "sync", true)).equals(new HashSet<>(l("fan", "distribution", "passengerTemp"))), "climate: fan, distribution and passenger temperature are not compared when Auto and synced");
        check(climate.notCompared(m("auto", false, "sync", false)).isEmpty(), "climate: nothing excused when manual and not synced");

        // async write: told by the adapter, default false
        check(!sa.asyncWrite() && new PartsCapability(Setting.CLIMATE, Collections.<PartsCapability.Part>emptyList(), a, PartsCapability.Policy.STRICT, x -> { }, true, null).asyncWrite(), "asyncWrite: false unless the adapter says so");
        check(sa.notCompared(m("anything", 1)).isEmpty(), "notCompared: nothing excused unless the adapter gives a rule");

        // listeners: the Port is told when the first listener comes and the last goes; the adapter pushes a change with changed()
        ScriptedPort ls = new ScriptedPort();
        PartsCapability sl = make(ls, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("on", sw()));
        final List<String> heard = new ArrayList<>();
        CarBackend.SettingListener l1 = (s, v, ext) -> heard.add("1:" + v + ext), l2 = (s, v, ext) -> heard.add("2:" + v + ext);
        sl.addListener(l1);
        sl.addListener(l2);
        check(ls.listening.equals(Arrays.asList(true)), "listeners: the Port hears about the first one only: " + ls.listening);
        sl.changed(m("on", false));
        check(heard.equals(l("1:{on=false}true", "2:{on=false}true")), "listeners: a change is passed on as the driver's: " + heard);
        sl.removeListener(l1);
        check(ls.listening.equals(Arrays.asList(true)), "listeners: one left, the Port is not told yet");
        sl.removeListener(l2);
        check(ls.listening.equals(Arrays.asList(true, false)), "listeners: none left, the Port is told: " + ls.listening);

        // probe: a Part that asks for it is offered only while the car answers something the codec understands (STRICT); the others are not read
        ScriptedPort pr = new ScriptedPort();
        pr.answers.put("lvl", -1); pr.answers.put("on", 1);
        PartsCapability pb = make(pr, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("lvl", num()).probe(), part("on", sw()));
        check(pb.fields().equals(new java.util.LinkedHashSet<>(l("on"))), "probe: a Part the car answers with an unknown value is not offered: " + pb.fields());
        pr.answers.put("lvl", 4);
        check(pb.fields().equals(new java.util.LinkedHashSet<>(l("lvl", "on"))), "probe: offered once the car answers a value the codec knows");
        pr.answers.clear(); pr.failingReads.add("lvl");
        PartsCapability only = make(pr, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("lvl", num()).probe());
        check(!only.isSupported() && only.fields().isEmpty(), "probe: a failed read means not offered, not an error");
        pr.failingReads.clear(); pr.answers.put("lvl", 7);
        check(only.isSupported(), "probe: supported once the car answers");
        pr.unfitted.add("lvl");
        check(!only.isSupported(), "probe: an unfitted Part is not offered however it answers");

        // ...and a read leaves such a Part out instead of failing the Setting's other Parts
        ScriptedPort half = new ScriptedPort();
        half.answers.put("lvl", -1); half.answers.put("on", 1);
        PartsCapability hp = make(half, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("lvl", num()).probe(), part("on", sw()));
        check(String.valueOf(readOrWhy(hp)).equals("{on=true}"), "probe: a read leaves out a Part the car answers with an unknown value: " + readOrWhy(hp));
        half.answers.clear(); half.answers.put("on", 1); half.failingReads.add("lvl");
        check(String.valueOf(readOrWhy(hp)).equals("{on=true}"), "probe: ...and one whose read fails: " + readOrWhy(hp));
        half.failingReads.clear(); half.answers.put("lvl", -1); half.unfitted.add("on");
        check(readOrWhy(hp) instanceof String, "probe: with nothing left to read it is an error, not an empty value: " + readOrWhy(hp));

        // writable: a locked Part refuses the write, nothing is sent; unlocked it goes through
        ScriptedPort lk = new ScriptedPort();
        PartsCapability sl2 = make(lk, PartsCapability.Policy.STRICT, new ArrayList<String>(), part("lvl", num()));
        lk.locked.add("lvl");
        String refused = null;
        try { sl2.write(m("lvl", 3)); } catch (CarBackend.CarException e) { refused = e.getMessage(); }
        check(refused != null && refused.contains("can't be changed right now") && lk.writes.isEmpty(), "writable: a locked Part is refused and nothing is sent: " + refused);
        lk.locked.clear();
        sl2.write(m("lvl", 3));
        check(lk.writes.equals(l("setlvl=3")), "writable: unlocked, the write goes through: " + lk.writes);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails != 0) System.exit(1);
    }
}
