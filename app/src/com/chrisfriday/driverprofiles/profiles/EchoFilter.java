package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

/**
 * Tells the driver's change from the echo of the app's own write (see GLOSSARY, Echo window). When the car announces that a Setting changed, the
 * owner reads the Setting and asks {@link #driverChanged}; true means the driver did it on the car's own controls and "Settings last used" should
 * hear about it. No Android in it: the clock is the owner's {@link Scheduler#now()}, so it is tested on the Mac.
 *
 * THE INTERFACE: {@link #seed} the first reading, {@link #noteWrite} around every write the app makes, {@link #driverChanged} for each later reading.
 * Not thread-safe by itself; the owners call it from the thread that reads the car, and noteWrite from the writer's (both fields are volatile).
 */
public final class EchoFilter {
    private final Scheduler clock;
    private final long windowMs;
    private volatile Map<String, Object> lastSeen;
    private volatile long lastWrite = Long.MIN_VALUE / 2;   // never: far enough back that no window reaches it

    /** @param windowMs how long after a write of ours a change is taken as its echo. */
    public EchoFilter(Scheduler clock, long windowMs) {
        this.clock = clock;
        this.windowMs = windowMs;
    }

    /** The app is writing the Setting: call just before the car call and again just after it, so a slow write cannot age out its own echo. */
    public void noteWrite() { lastWrite = clock.now(); }

    /** The reading to compare the next one against. Ignored once there is one, so a late listener cannot hide a change that has happened. */
    public void seed(Map<String, Object> reading) {
        if (lastSeen == null) lastSeen = reading;
    }

    public boolean hasReading() { return lastSeen != null; }

    /** Always remembers {@code now}. True only when it is not the first reading, differs from the last one, and is outside the echo window. */
    public boolean driverChanged(Map<String, Object> now) {
        boolean own = clock.now() - lastWrite < windowMs;
        boolean changed = lastSeen != null && !now.equals(lastSeen);
        lastSeen = now;
        return changed && !own;
    }
}
