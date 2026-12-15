package com.chrisfriday.driverprofiles.profiles;

/**
 * What the app last read from the car for the Alerts and the seat fans. One writer (AlertTick), many readers (the
 * car backend, the screens, the car report). Plain fields: a reader on another thread sees the latest values.
 */
public final class AlertState {
    /** The raw numbers last read for the Alerts (Alerts says what they mean). */
    public final Alerts.Readings readings = new Alerts.Readings();
    /** Seat fan levels as last read: DriveStart.FAN_* or -1 not read. */
    public volatile int seatDriver = -1, seatPass = -1;
}
