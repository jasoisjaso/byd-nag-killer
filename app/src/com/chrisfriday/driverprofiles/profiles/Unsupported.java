package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

/** A setting this car does not have: the UI hides it, and a read or write says so. Shared by every backend. */
public final class Unsupported implements CarBackend.Capability {
    private final Setting s;

    public Unsupported(Setting s) { this.s = s; }

    @Override public Setting setting() { return s; }
    @Override public boolean isSupported() { return false; }
    @Override public Map<String, Object> read() throws CarBackend.CarException { throw new CarBackend.CarException(s.label() + " isn't supported yet"); }
    @Override public void write(Map<String, Object> v) throws CarBackend.CarException { throw new CarBackend.CarException(s.label() + " isn't supported yet"); }
    @Override public void addListener(CarBackend.SettingListener l) { }
    @Override public void removeListener(CarBackend.SettingListener l) { }
}
