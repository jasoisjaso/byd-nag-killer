package com.chrisfriday.driverprofiles.profiles;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A Setting made of Parts (see GLOSSARY): which Parts this car has, how a value is read from them, in what order and which of them are
 * written, and what a read-back should not compare. One module for both real backends: BydCarBackend and EvoCarBackend each give it their
 * table of Parts and a {@link Port} that makes the car's calls. Behind the {@link CarBackend.Capability} interface, the callers never see
 * the order the Climate parts go in, that the speed alarm is one call written through two Parts, or what a failed read does.
 *
 * Not in here, and left to each adapter: how a change by the driver is noticed (the Sealion hears the car's own event and filters the echo of
 * its own writes; the Evo polls). The adapter tells the Port's {@link Port#listening} when anyone is waiting, and passes what it finds to
 * {@link #changed}.
 *
 * Two behaviours differ between the cars, as one named {@link Policy}, because the Sealion's is proven on a car and the Evo's is not:
 * <ul>
 * <li>STRICT (Sealion): a number the car answers that no codec understands, or a call that fails, fails the whole read, unless the Part is a probed
 *     one, which is left out (the read fails only when nothing is left); a Part the car lacks is not written.</li>
 * <li>TOLERANT (Evo): such a Part is left out of the read (logged once), and the read fails only when nothing answered; a Part is written
 *     whether or not it answers.</li>
 * </ul>
 * Pure Java, no Android, tested on the Mac. Call it from any thread; the listener list is thread-safe.
 */
public final class PartsCapability implements CarBackend.Capability {

    public enum Policy { STRICT, TOLERANT }

    /** One field of a Setting: its codec, and the call that carries it. {@code target} is the adapter's own word for where the call goes (the Sealion's service, the Evo's device category). */
    public static class Part {
        public final String field, target, getter, setter;
        public final Wire.Codec codec;
        /** Arguments the setter takes before the value. */
        public int[] pre = {};
        /** True when this Part must be left out of a write, judged from the whole value being written. */
        public Predicate<Map<String, Object>> skip;
        /** True when this Part is offered only while the car's answer is one the codec understands (STRICT: a row the car cannot fill in is hidden, not an error). */
        public boolean probe;
        /** An answer the codec does not know is left out of the reading instead of failing the whole Setting (the fan reads 0 while the climate is off). */
        public boolean lenient;

        public Part(String field, Wire.Codec codec, String target, String getter, String setter) {
            this.field = field; this.codec = codec; this.target = target; this.getter = getter; this.setter = setter;
        }

        public Part pre(int... args) { this.pre = args; return this; }

        public Part skip(Predicate<Map<String, Object>> s) { this.skip = s; return this; }

        public Part probe() { this.probe = true; return this; }
        public Part lenient() { this.lenient = true; return this; }
    }

    /** What this module needs of the car. */
    public interface Port {
        /** False when there is no connection at this instant: read and write fail, and {@link #isSupported} and {@link #fields} keep their last answer. */
        boolean connected();
        /** Is the Setting there on this car at all (the Sealion's overall gate, the Evo's platform check). */
        boolean settingFitted();
        /** Is this Part there on this car. */
        boolean fitted(Part p);
        /** The raw number the car answers for the Part's getter. */
        int read(Part p) throws CarBackend.CarException;
        /** Send one raw number to the Part's setter, with its leading arguments; a refusal throws. */
        void write(Part p, int raw) throws CarBackend.CarException;
        /** Can this Part be changed right now (the car may lock it, as BYD's own page greys it out)? A write to a locked Part is refused. */
        default boolean writable(Part p) { return true; }
        /** Someone started waiting for changes (true) or the last one stopped (false): the adapter starts or stops watching the car. */
        void listening(boolean any);
    }

    private final Setting s;
    private final List<? extends Part> parts;
    private final Port port;
    private final Policy policy;
    private final Consumer<String> log;
    private final boolean asyncWrite;
    private final Function<Map<String, Object>, Set<String>> notCompared;
    private final CopyOnWriteArrayList<CarBackend.SettingListener> listeners = new CopyOnWriteArrayList<>();
    private final Set<String> loggedLeftOut = Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    private volatile boolean known;
    private volatile Set<String> knownFields;

    public PartsCapability(Setting s, List<? extends Part> parts, Port port, Policy policy, Consumer<String> log) {
        this(s, parts, port, policy, log, false, null);
    }

    /**
     * @param asyncWrite true when a write is only handed on, so reading straight back would show the old value
     * @param notCompared parts of a written value the car decides for itself, or null for none
     */
    public PartsCapability(Setting s, List<? extends Part> parts, Port port, Policy policy, Consumer<String> log, boolean asyncWrite,
                           Function<Map<String, Object>, Set<String>> notCompared) {
        this.s = s; this.parts = parts; this.port = port; this.policy = policy; this.log = log;
        this.asyncWrite = asyncWrite; this.notCompared = notCompared;
    }

    @Override public Setting setting() { return s; }

    /** The value of one Part, or null when it is left out (not fitted; or, TOLERANT or a probed Part, no answer or an answer nobody understands). */
    private Object readPart(Part p) throws CarBackend.CarException {
        if (!port.fitted(p)) return null;
        if (policy == Policy.STRICT && !p.probe) {
            Object v = p.codec.decode(port.read(p));
            if (v == null && p.lenient) { leftOut(p, "a value this app doesn't know"); return null; }
            if (v == null) throw new CarBackend.CarException(s.label() + ": The car answered a value this app doesn't know for " + p.field);
            return v;
        }
        try {
            Object v = p.codec.decode(port.read(p));
            if (v == null) leftOut(p, "a value this app doesn't know");
            return v;
        } catch (CarBackend.CarException e) {
            leftOut(p, e.getMessage());
            return null;
        }
    }

    private void leftOut(Part p, String why) {
        if (loggedLeftOut.add(p.field + "/" + p.getter)) log.accept(s.key + "." + p.field + " not readable (" + why + ")");   // once per call, not every read
    }

    /** STRICT: the Part is fitted and, when it asks to be probed, the car answers with a value the codec understands. */
    private boolean offered(Part p) {
        if (!port.fitted(p)) return false;
        if (!p.probe) return true;
        try { return p.codec.decode(port.read(p)) != null; } catch (CarBackend.CarException e) { return false; }
    }

    @Override public boolean isSupported() {
        if (!port.connected()) return known;   // no connection this instant: keep the last answer
        known = port.settingFitted() && !fields().isEmpty();
        return known;
    }

    @Override public Set<String> fields() {
        if (!port.connected()) return knownFields == null ? Collections.<String>emptySet() : knownFields;
        Set<String> f = new LinkedHashSet<>();
        for (Part p : parts) {
            try {
                if (policy == Policy.STRICT ? offered(p) : readPart(p) != null) f.add(p.field);
            } catch (CarBackend.CarException e) { /* STRICT never throws here: fitted() is not a read */ }
        }
        knownFields = f;
        return f;
    }

    @Override public Map<String, Object> read() throws CarBackend.CarException {
        if (!port.connected()) throw new CarBackend.CarException("the car isn't connected yet");
        Map<String, Object> out = new LinkedHashMap<>();
        boolean unreadable = false;
        for (Part p : parts) {
            if (out.containsKey(p.field)) continue;   // a field carried by two Parts (the Climate's Auto, first and last) is read once
            Object v = readPart(p);
            if (v != null) out.put(p.field, v);
            else if (p.probe && port.fitted(p)) unreadable = true;
        }
        if (out.isEmpty() && (policy == Policy.TOLERANT || unreadable)) {
            String why = whyUnreadable();
            log.accept(s.key + " read came back empty: " + why);
            throw new CarBackend.CarException(s.label() + ": the car gave no answer this app understands (" + why + ")");
        }
        return out;
    }

    /** For a read that came back empty: for each part, whether it counted as not fitted, the call failed (and how), or the answer is one the codec does not know. */
    private String whyUnreadable() {
        StringBuilder b = new StringBuilder();
        for (Part p : parts) {
            if (b.length() > 0) b.append("; ");
            b.append(p.field).append(" ").append(p.getter).append(": ");
            try {
                if (!port.fitted(p)) { b.append("not fitted (the car's method list or the fitment check said no)"); continue; }
                int raw = port.read(p);
                b.append(p.codec.decode(raw) == null ? "the car answered " + raw + ", which the app does not know" : "answered " + raw + " now, but was empty a moment ago");
            } catch (CarBackend.CarException | RuntimeException e) {
                b.append("the call failed: ").append(e.getMessage());
            }
        }
        return b.toString();
    }

    /** In the order of the table; a field the value does not hold is left as the car has it. */
    @Override public void write(Map<String, Object> value) throws CarBackend.CarException {
        if (!port.connected()) throw new CarBackend.CarException("the car isn't connected yet");
        for (Part p : parts) {
            if (!value.containsKey(p.field) || (p.skip != null && p.skip.test(value))) continue;
            if (policy == Policy.STRICT && !port.fitted(p)) continue;
            Integer raw = p.codec.encode(value.get(p.field));
            if (raw == null) throw new CarBackend.CarException(s.label() + ": '" + value.get(p.field) + "' isn't something this car has for " + p.field);
            if (!port.writable(p)) throw new CarBackend.CarException(s.label() + " can't be changed right now (the car has it locked)");
            try {
                port.write(p, raw);
                log.accept("write " + s.key + "." + p.field + ": " + p.setter + (p.pre.length == 0 ? "" : " " + java.util.Arrays.toString(p.pre)) + " " + raw + " sent for '" + value.get(p.field) + "', the call returned without error");
            } catch (CarBackend.CarException e) {
                log.accept("write " + s.key + "." + p.field + ": " + p.setter + " " + raw + " for '" + value.get(p.field) + "' FAILED: " + e.getMessage());
                throw e;
            }
        }
    }

    @Override public boolean asyncWrite() { return asyncWrite; }

    @Override public Set<String> notCompared(Map<String, Object> written) {
        return notCompared == null ? Collections.<String>emptySet() : notCompared.apply(written);
    }

    @Override public synchronized void addListener(CarBackend.SettingListener l) {
        boolean first = listeners.isEmpty();
        listeners.add(l);
        if (first) port.listening(true);
    }

    @Override public synchronized void removeListener(CarBackend.SettingListener l) {
        if (listeners.remove(l) && listeners.isEmpty()) port.listening(false);
    }

    /** The adapter noticed the driver changed this Setting on the car: tell everyone listening. */
    public void changed(Map<String, Object> now) {
        for (CarBackend.SettingListener l : listeners) l.onSettingChanged(s, new LinkedHashMap<>(now), true);
    }
}
