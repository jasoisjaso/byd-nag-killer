package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shows the app only the parts of a setting the owner has validated on this car ({@link ValidationStore}). Reads and writes touch only those parts,
 * the editor lists only those parts (through {@link #fields()}), and a setting with none is reported as not supported, so it is hidden everywhere.
 * Keys that are not fields of the setting (such as a memory-slot recall) pass through untouched. Wraps the real capability; the validation tool
 * reaches the unwrapped one.
 */
public final class GatedCapability implements CarBackend.Capability {
    private final CarBackend.Capability inner;
    private final ValidationStore store;
    private final Map<CarBackend.SettingListener, CarBackend.SettingListener> listeners = new ConcurrentHashMap<>();

    public GatedCapability(CarBackend.Capability inner, ValidationStore store) {
        this.inner = inner;
        this.store = store;
    }

    private Set<String> hidden() {
        Set<String> out = new LinkedHashSet<>();
        for (Setting.Field f : inner.setting().fields) if (!store.visible(inner.setting(), f.key)) out.add(f.key);
        return out;
    }

    private Map<String, Object> keepVisible(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>(m);
        out.keySet().removeAll(hidden());
        return out;
    }

    @Override public Setting setting() { return inner.setting(); }

    @Override public boolean isSupported() { return !store.visibleFields(inner.setting()).isEmpty() && inner.isSupported(); }

    @Override public Map<String, Object> read() throws CarBackend.CarException { return keepVisible(inner.read()); }

    @Override public void write(Map<String, Object> value) throws CarBackend.CarException {
        Map<String, Object> w = keepVisible(value);
        boolean any = false;
        for (String k : w.keySet()) if (inner.setting().field(k) != null) any = true;
        if (any) inner.write(w);   // nothing the owner has validated is in this value: nothing is written
    }

    @Override public void addListener(final CarBackend.SettingListener l) {
        CarBackend.SettingListener f = (s, v, external) -> l.onSettingChanged(s, keepVisible(v), external);
        listeners.put(l, f);
        inner.addListener(f);
    }

    @Override public void removeListener(CarBackend.SettingListener l) {
        CarBackend.SettingListener f = listeners.remove(l);
        if (f != null) inner.removeListener(f);
    }

    @Override public boolean asyncWrite() { return inner.asyncWrite(); }

    @Override public Set<String> fields() {
        Set<String> vis = store.visibleFields(inner.setting());
        Set<String> has = inner.fields();
        if (has == null) return vis;
        Set<String> out = new LinkedHashSet<>(vis);
        out.retainAll(has);
        return out;
    }

    @Override public Set<String> notCompared(Map<String, Object> written) { return inner.notCompared(written); }
}
