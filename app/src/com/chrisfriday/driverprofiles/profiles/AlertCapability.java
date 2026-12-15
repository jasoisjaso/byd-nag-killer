package com.chrisfriday.driverprofiles.profiles;

import java.util.Map;

/**
 * One driver-assistance Alert as a Setting (spec 9.4 and 9.5): read from what the service has already read from the car ({@link AlertState}), and
 * written by asking the service ({@link DriveRequests}), which switches it off once or puts it back as it was. The app can only switch an Alert off or
 * restore it, never choose a mode; nothing keeps it that way afterwards. {@code asyncWrite} is true: the service applies the request a moment later.
 */
public final class AlertCapability implements CarBackend.Capability {
    private final Setting setting;
    private final AlertState state;
    private final DriveRequests requests;

    public AlertCapability(Setting setting, AlertState state, DriveRequests requests) {
        this.setting = setting;
        this.state = state;
        this.requests = requests;
    }

    @Override public Setting setting() { return setting; }

    private int reading() { return Alerts.state(setting, state.readings); }

    /** The service has read it from the car: unknown means not read yet, not fitted, or a number nobody understands. */
    @Override public boolean isSupported() { return reading() != Alerts.UNKNOWN; }

    /** The same interpretation the service switches Alerts off by ({@link Alerts}): on when any part of it is on. */
    @Override public Map<String, Object> read() throws CarBackend.CarException {
        int v = reading();
        if (v == Alerts.UNKNOWN) throw new CarBackend.CarException(setting.label() + " isn't readable on this car");
        return Alerts.config(setting, v, Alerts.laneMode(state.readings));
    }

    /** Off = switch it off once now; anything else = back to how it was. */
    @Override public void write(Map<String, Object> value) throws CarBackend.CarException {
        requests.alert(setting, Alerts.isOff(setting, value));
    }

    @Override public boolean asyncWrite() { return true; }

    @Override public void addListener(CarBackend.SettingListener l) { }

    @Override public void removeListener(CarBackend.SettingListener l) { }
}
