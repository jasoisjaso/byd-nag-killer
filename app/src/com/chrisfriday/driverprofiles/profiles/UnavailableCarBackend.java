package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

/**
 * Used by release builds until BydCarBackend exists, and whenever the car's service can't be bound:
 * every capability is unsupported, so the UI hides car settings instead of faking them.
 * Release builds never fall back to FakeCarBackend (spec 4.1).
 */
public final class UnavailableCarBackend implements CarBackend {
    private static final CarState PARKED_OFF = new CarState(CarState.Gear.P, 0, CarState.Power.OFF, false, false, null);

    @Override public String name() { return "none"; }

    @Override public Capability capability(final Setting s) {
        return new Capability() {
            @Override public Setting setting() { return s; }
            @Override public boolean isSupported() { return false; }
            @Override public Map<String, Object> read() throws CarException { throw new CarException("no car"); }
            @Override public void write(Map<String, Object> v) throws CarException { throw new CarException("no car"); }
            @Override public void addListener(SettingListener l) {}
            @Override public void removeListener(SettingListener l) {}
        };
    }

    @Override public CarState state() { return PARKED_OFF; }
    @Override public void addCarListener(CarListener l) {}
    @Override public void removeCarListener(CarListener l) {}
}
