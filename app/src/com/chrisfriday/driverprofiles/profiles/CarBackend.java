package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

public interface CarBackend {

    /** Failure from a car call (the setter threw, the service is gone, ...). */
    class CarException extends Exception {
        public CarException(String m) { super(m); }
        public CarException(String m, Throwable cause) { super(m, cause); }
    }

    interface Capability {
        Setting setting();
        /** False when the car doesn't have this feature; the UI hides it (never shows it disabled). */
        boolean isSupported();
        Map<String, Object> read() throws CarException;
        void write(Map<String, Object> value) throws CarException;
        void addListener(SettingListener l);
        void removeListener(SettingListener l);
        /**
         * True when write() only hands the change to something that applies it a moment later (the
         * background service), so reading straight back would show the old value. The loader then skips
         * the immediate read-back for this setting rather than raising a false "car didn't keep it".
         */
        default boolean asyncWrite() { return false; }
        /**
         * The parts of the setting (field keys) this car has, or null for all of them. The editor leaves the others out,
         * and they are neither written nor compared: e.g. a car whose mirrors fold by themselves but don't tilt in reverse.
         */
        default java.util.Set<String> fields() { return null; }
        /**
         * Parts of a value just written that the car now decides for itself, so reading them back proves nothing:
         * the fan and air distribution while the climate is on Auto, the passenger temperature while the two sides are
         * synced. The loader leaves them out of its read-back comparison.
         */
        default java.util.Set<String> notCompared(Map<String, Object> written) { return java.util.Collections.emptySet(); }
    }

    interface SettingListener {
        /** @param external true when the driver changed it with the car's own controls, not this app */
        void onSettingChanged(Setting s, Map<String, Object> value, boolean external);
    }

    /** Events other than setting changes. All methods optional. */
    interface CarListener {
        default void onPower(CarState.Power power) {}
        default void onGear(CarState.Gear gear, int speedKph) {}
        default void onDriverDoor(boolean open) {}
        default void onManualSwitch(boolean inUse) {}
        default void onUnlock(String keyType, String keyId) {}
        default void onBluetooth(boolean connected, String name, String mac) {}
        default void onSpecialMode(SpecialMode mode, boolean active) {}
        default void onSupportChanged(Setting s, boolean supported) {}
        /** Memory-slot recall seen on the car (spec 8.1 source 4). */
        default void onMemorySlot(int slot) {}
    }

    /** "byd" or "fake"; shown in the debug footer so nobody mistakes one for the other. */
    String name();

    /** True for the in-app pretend car (the fake): the screens show its control panel, and a few things that only a real car can do are left out. */
    default boolean simulated() { return false; }

    Capability capability(Setting s);

    /** The name a part of a setting goes by on this car, for Lang.field: the field itself, unless this car's call does something else than that name says. */
    default String fieldWord(Setting s, String field) { return field; }

    /** The mirrors as they stand, with the car's own words on tilting and moving, for the log of what Reverse does to them. Null: nothing to say. */
    default String mirrorTiltReadings() { return null; }

    CarState state();

    /**
     * The car's state read from the car this instant, for the moment a seat, mirror or sunshade is about to move: a
     * reading that is seconds old is not good enough for that. A backend with nothing fresher answers state().
     */
    default CarState freshState() { return state(); }

    /** What this car's ambient lighting has, for the editor: the colour tier and which rows exist. A backend that asks no gates has everything. */
    default AmbientPalette.Fit ambientFit() { return AmbientPalette.EVERYTHING; }

    /** False while the backend has no reading of the car yet (so "parked" can't be trusted). */
    default boolean stateKnown() { return true; }

    /**
     * True once the backend can call the car directly. Until then a load can only hand the driver-assistance switches to
     * the service, and LoadFlow makes it again when this turns true. Backends that are always connected keep the default.
     */
    default boolean ready() { return true; }

    void addCarListener(CarListener l);

    void removeCarListener(CarListener l);

    /** Settings the car supports, in enum order. */
    default java.util.List<Setting> supported() {
        java.util.List<Setting> out = new java.util.ArrayList<>();
        for (Setting s : Setting.values()) if (capability(s).isSupported()) out.add(s);
        return out;
    }
}
