package com.chrisfriday.driverprofiles.profiles;

/**
 * What the car backend asks of the background service, and nothing else: a change it cannot make itself (the service holds the car's connection)
 * is handed over as a request. The app's adapter queues it in {@link DriveStart} and wakes the service; a test records it.
 */
public interface DriveRequests {
    /** Switch an Alert off (true) or back to how it was (false), once. Nothing keeps it that way afterwards. */
    void alert(Setting alert, boolean off);

    /** Set a seat fan now ({@link SeatFans} levels). */
    void seat(boolean driver, int level);

    /** Start the service, or have it reconnect to the car. */
    void ensureService();
}
