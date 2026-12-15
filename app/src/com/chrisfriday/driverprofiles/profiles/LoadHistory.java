package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Who is loaded, and whether the car has been switched off since. Also remembers what all of that was just before the
 * last load, so Undo can put it back: the picker then highlights who was loaded before.
 *
 * Pure Java over a small storage port; the stored keys are the ones the app has always used, so nothing changes
 * for an existing install. The snapshot for Undo lives in memory only: after a restart there is nothing to undo.
 */
public final class LoadHistory {
    /** Where the records are kept (the app's preferences on the car). A null value removes the key. */
    public interface Storage {
        String string(String key);
        long number(String key);
        /** Write all changes together. Values are String, Long or null. */
        void write(Map<String, Object> changes);
    }

    static final String ACTIVE = "active", ACTIVE_AT = "active_at", HIST_OFF = "hist_off";

    private static final class Before {
        String activeId, lastUsedId;
        long activeAt;
        java.util.List<String> recent;
    }

    private final Storage kv;
    private final ProfileStore store;
    private final Consumer<String> warn;
    private Before before;

    public LoadHistory(Storage kv, ProfileStore store, Consumer<String> warn) {
        this.kv = kv;
        this.store = store;
        this.warn = warn;
    }

    /** The loaded profile's id, or null when nobody is loaded. */
    public synchronized String activeId() { return kv.string(ACTIVE); }

    /** When the loaded profile was loaded (0 when nobody is). */
    public synchronized long activeAt() { return kv.number(ACTIVE_AT); }

    /** Make a profile the loaded one, or nobody (null). */
    public synchronized void setActive(String id, long now) {
        Map<String, Object> w = new LinkedHashMap<>();
        w.put(ACTIVE, id);
        w.put(ACTIVE_AT, now);
        kv.write(w);
    }

    /** The car has been switched off since the last switch-on was dealt with. */
    public synchronized boolean isSwitchedOff() { return kv.number(HIST_OFF) != 0; }

    /** The car was switched off. Kept in storage: the app may be restarted before the car is on again. */
    public synchronized void switchedOff() { write(HIST_OFF, 1L); }

    /** The switch-on that followed has been dealt with (a load does this too). */
    public synchronized void switchOnAnswered() { write(HIST_OFF, null); }

    private void write(String key, Object value) {
        Map<String, Object> w = new LinkedHashMap<>();
        w.put(key, value);
        kv.write(w);
    }

    /**
     * A profile has just been loaded: remember how things were before (for Undo), then record it as the loaded
     * profile, the last one used, and the last load.
     */
    public synchronized void loaded(String profileId, long now) {
        Before b = new Before();
        b.activeId = kv.string(ACTIVE);
        b.activeAt = kv.number(ACTIVE_AT);
        b.lastUsedId = store.lastUsedId();
        b.recent = store.recentIds();
        before = b;
        Map<String, Object> w = new LinkedHashMap<>();
        w.put(ACTIVE, profileId);
        w.put(ACTIVE_AT, now);
        w.put(HIST_OFF, null);
        kv.write(w);
        try { store.setLastUsed(profileId); } catch (IOException e) { warn.accept("last used: " + e); }
    }

    /**
     * Put the records back as they were before the last load. Only if that load was of {@code profileId} and nothing
     * has been loaded since; otherwise a later load would be wiped out.
     * @return true if the records were put back
     */
    public synchronized boolean undo(String profileId) {
        if (before == null || profileId == null || !profileId.equals(kv.string(ACTIVE))) return false;
        Before b = before;
        before = null;
        Map<String, Object> w = new LinkedHashMap<>();
        w.put(ACTIVE, b.activeId);
        w.put(ACTIVE_AT, b.activeId == null ? null : (Object) b.activeAt);
        kv.write(w);
        try { store.restoreUsed(b.lastUsedId, b.recent); }
        catch (IOException e) { warn.accept("undo last used: " + e); }
        return true;
    }
}
