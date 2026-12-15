package com.chrisfriday.driverprofiles.profiles;

import java.util.HashMap;
import java.util.Map;

/** A {@link SettingsStore} that lives in memory: for tests and the fake car. */
public final class MapSettingsStore implements SettingsStore {
    private final Map<String, Object> m = new HashMap<>();

    @Override public synchronized boolean getBoolean(String key, boolean def) { Object v = m.get(key); return v instanceof Boolean ? (Boolean) v : def; }
    @Override public synchronized int getInt(String key, int def) { Object v = m.get(key); return v instanceof Integer ? (Integer) v : def; }
    @Override public synchronized String getString(String key, String def) { Object v = m.get(key); return v instanceof String ? (String) v : def; }
    @Override public synchronized boolean contains(String key) { return m.containsKey(key); }
    @Override public synchronized void putBoolean(String key, boolean v) { m.put(key, v); }
    @Override public synchronized void putInt(String key, int v) { m.put(key, v); }
    @Override public synchronized void putString(String key, String v) { m.put(key, v); }
    @Override public synchronized void putBooleanNow(String key, boolean v) { m.put(key, v); }
}
