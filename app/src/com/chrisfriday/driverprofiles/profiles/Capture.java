package com.chrisfriday.driverprofiles.profiles;

/**
 * Reading a Setting's value from the car into a Profile's entry (see GLOSSARY: Capture). One place knows the two things a capture can mean and what it
 * leaves alone when the car cannot be read; the screens only decide what to tell the driver.
 *
 * THE INTERFACE: {@link #initial} (the first tick of a Setting: start from what the car has), {@link #tick} (putting that into the saved entry), {@link #save} (store exactly what the car has now), and for
 * the driver's seat and mirrors {@link #canSavePositions} and {@link #positions}. A failed read is reported as UNREADABLE and the entry is left as it
 * was, except that {@link #initial} still defaults {@code lastUsed} (a Setting that can apply "whatever was last used" needs no stored value to do so).
 * Pure Java; the car is a {@link CarBackend}.
 */
public final class Capture {
    private Capture() {}

    public enum Result { READ, UNREADABLE }

    /** The Settings the "Save driver's seat and mirror positions" button saves: nothing else is ticked, changed or copied by it. */
    public static final Setting[] POSITIONS = {Setting.SEAT_POSITION, Setting.MIRROR_POSITION};

    /**
     * The first tick of a Setting: when its entry holds no value yet, take the car's, and let a Setting that can apply "whatever was last used" do so.
     * An entry that already holds a value is not touched and the car is not asked. Ticking itself is the caller's.
     */
    public static Result initial(CarBackend car, Setting s, Profile.Entry e) {
        if (!e.config.isEmpty()) return Result.READ;
        e.lastUsed = s.lastUsedCapable;
        try {
            e.config = car.capability(s).read();
            return Result.READ;
        } catch (CarBackend.CarException ex) {
            return Result.UNREADABLE;
        }
    }

    /**
     * A tick, put into the saved entry: it is ticked, and takes {@code read} (what {@link #initial} got from the car) only while it still holds no value.
     * @param read null when the car was not asked
     */
    public static void tick(Profile.Entry saved, Profile.Entry read) {
        saved.ticked = true;
        if (read == null || !saved.config.isEmpty()) return;
        saved.lastUsed = read.lastUsed;
        saved.config = new java.util.LinkedHashMap<>(read.config);
    }

    /** An explicit save: the entry is ticked, holds exactly what the car has now, and no longer applies "whatever was last used". Unreadable: nothing changes. */
    public static Result save(CarBackend car, Setting s, Profile.Entry e) {
        try {
            java.util.Map<String, Object> now = car.capability(s).read();
            e.config = now;
            e.ticked = true;
            e.lastUsed = false;
            return Result.READ;
        } catch (CarBackend.CarException ex) {
            return Result.UNREADABLE;
        }
    }

    /**
     * Copies EVERY Setting the car supports into the Profile, as an explicit save each (debug tooling and the Evo checks use it). A Setting the car cannot read now is
     * unticked. Returns how many were read; the caller saves the Profile.
     */
    public static int all(CarBackend car, Profile p) {
        int n = 0;
        for (Setting s : car.supported()) {
            Profile.Entry e = p.entry(s.key);
            if (save(car, s, e) == Result.READ) { e.lastUsed = s.lastUsedCapable; n++; }
            else e.ticked = false;
        }
        return n;
    }

    /** True when this car can report at least one of the {@link #POSITIONS} (the button is hidden otherwise, like any Setting the car does not have). */
    public static boolean canSavePositions(CarBackend car) {
        for (Setting s : POSITIONS) if (car.capability(s).isSupported()) return true;
        return false;
    }

    /** Saves where the driver's seat and mirrors are now into the Profile, and nothing else. Returns how many were saved; one the car cannot report now is left as it was. */
    public static int positions(CarBackend car, Profile p) {
        int saved = 0;
        for (Setting s : POSITIONS) {
            if (!car.capability(s).isSupported()) continue;
            if (save(car, s, p.entry(s.key)) == Result.READ) saved++;
        }
        return saved;
    }
}
