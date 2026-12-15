package com.chrisfriday.driverprofiles;

import android.content.SharedPreferences;

import com.chrisfriday.driverprofiles.profiles.SettingsStore;

/** The device's {@link SettingsStore}: one SharedPreferences file. */
final class PrefsStore implements SettingsStore, com.chrisfriday.driverprofiles.profiles.AlertSwitch.Memory {
    private final SharedPreferences p;

    PrefsStore(SharedPreferences p) { this.p = p; }

    @Override public boolean getBoolean(String key, boolean def) { return p.getBoolean(key, def); }
    @Override public int getInt(String key, int def) { return p.getInt(key, def); }
    @Override public String getString(String key, String def) { return p.getString(key, def); }
    @Override public boolean contains(String key) { return p.contains(key); }
    @Override public void putBoolean(String key, boolean v) { p.edit().putBoolean(key, v).apply(); }
    @Override public void putInt(String key, int v) { p.edit().putInt(key, v).apply(); }
    @Override public void putString(String key, String v) { p.edit().putString(key, v).apply(); }
    @Override public void putBooleanNow(String key, boolean v) { p.edit().putBoolean(key, v).commit(); }
}
