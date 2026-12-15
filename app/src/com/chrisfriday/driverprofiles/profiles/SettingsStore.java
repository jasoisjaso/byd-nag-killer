package com.chrisfriday.driverprofiles.profiles;

/**
 * Where the app keeps its own small settings: named values that survive a restart. SharedPreferences on the device
 * ({@code PrefsStore}), a map in tests ({@link MapSettingsStore}).
 */
public interface SettingsStore {
    boolean getBoolean(String key, boolean def);
    int getInt(String key, int def);
    String getString(String key, String def);
    boolean contains(String key);
    void putBoolean(String key, boolean v);
    void putInt(String key, int v);
    void putString(String key, String v);
    /** Like {@link #putBoolean}, but on disk before it returns: for a value the next start reads straight away. */
    void putBooleanNow(String key, boolean v);
}
