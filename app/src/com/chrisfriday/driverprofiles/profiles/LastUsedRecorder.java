package com.chrisfriday.driverprofiles.profiles;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spec 7.3: for settings in "last used" mode (climate, seat climate, wheel heat), keep the
 * profile's saved values in step with what the driver does, a few seconds after each change, so
 * power loss or a killed app loses nothing. Never records while a special mode is active.
 * Time is passed in; the Android side calls {@link #flush} from a handler.
 */
public final class LastUsedRecorder {
    public static final long DEBOUNCE_MS = 3000;

    /** A changed value waiting out its debounce. */
    private static final class Waiting {
        final Map<String, Object> value;
        final long since;
        Waiting(Map<String, Object> value, long since) { this.value = value; this.since = since; }
    }

    /** What waits to be saved, by the id of the driver who was loaded when the change was made: it is theirs, whoever is loaded when it is saved. */
    private final Map<String, Map<Setting, Waiting>> pending = new LinkedHashMap<>();

    /** A setting changed. Only changes the driver made with the car's own controls are recorded. */
    public synchronized void onChange(Setting s, Map<String, Object> value, boolean external,
                                      long now, CarState st, Profile active) {
        if (!external || active == null || !s.lastUsedCapable) return;
        if (st.mode != null) return;                       // a mode is steering these; keep the earlier values
        Profile.Entry e = active.settings.get(s.key);
        if (e == null || !e.ticked || !e.lastUsed) return;
        Map<Setting, Waiting> theirs = pending.get(active.id);
        if (theirs == null) pending.put(active.id, theirs = new EnumMap<>(Setting.class));
        theirs.put(s, new Waiting(new LinkedHashMap<>(value), now));
    }

    /** A special mode began: whatever was waiting in the debounce window came from the mode. */
    public synchronized void onModeStart() { pending.clear(); }

    /** Write the values whose debounce has passed into their drivers' profiles. Returns the settings written. */
    public synchronized List<Setting> flush(long now, ProfileStore store) throws IOException {
        final List<Setting> done = new ArrayList<>();
        for (String id : new ArrayList<>(pending.keySet())) {
            Map<Setting, Waiting> theirs = pending.get(id);
            final Map<Setting, Map<String, Object>> due = new EnumMap<>(Setting.class);
            for (Setting s : new ArrayList<>(theirs.keySet())) {
                if (now - theirs.get(s).since < DEBOUNCE_MS) continue;
                due.put(s, theirs.remove(s).value);
            }
            if (theirs.isEmpty()) pending.remove(id);
            if (due.isEmpty()) continue;
            store.change(id, p -> {   // a driver deleted meanwhile: nothing is saved
                for (Map.Entry<Setting, Map<String, Object>> d : due.entrySet()) {
                    Profile.Entry e = p.settings.get(d.getKey().key);
                    if (e == null || !e.ticked || !e.lastUsed) continue;
                    e.config = new LinkedHashMap<>(d.getValue());
                    done.add(d.getKey());
                }
            });
        }
        return done;
    }

    public synchronized boolean hasPending() { return !pending.isEmpty(); }
}
