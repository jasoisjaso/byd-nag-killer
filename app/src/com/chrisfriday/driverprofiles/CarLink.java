package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.AlertState;

/**
 * The app's live link to the car, in one place: the service's connection to the car's adapter, the last reading of the
 * car's gear and power, whether driver monitoring's service is connected, and what was last read for the Alerts and
 * the seat fans. The service fills it in; the car backend, the car report and the vehicle lookup read it.
 * There is one, {@link Cars#link}.
 */
final class CarLink {
    /** The service's connection to the car, for the settings that call it directly; null while the service isn't running. */
    volatile AdasClient car;
    /** Latest gear, speed, power and lock the app read, so "is the car parked" can be answered without asking the car. */
    volatile CarReading live;
    /** Driver monitoring's service, for its two warning switches; null while the service isn't running. */
    volatile DmsClient dms;
    /** Driver monitoring's service is connected. */
    volatile boolean connected;
    /** Raw numbers last read for the Alerts, and the seat fan levels. */
    final AlertState alerts = new AlertState();

    /**
     * Read the car now and keep it as {@link #live}: the only place that stores a reading. Null while there is no
     * connection, so callers treat the car as not parked.
     */
    CarReading readNow() {
        AdasClient a = car;
        if (a == null || !a.isReady()) return null;
        CarReading r = a.readCar();
        live = r;
        return r;
    }
}
