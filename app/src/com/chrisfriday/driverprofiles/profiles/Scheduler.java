package com.chrisfriday.driverprofiles.profiles;

/**
 * A clock and a way to run something later, on whichever thread the owner works on. now() is whichever clock the
 * owner needs: LoadFlow stamps records, so it gets wall time; AlertTick compares against DriveStart's settle window,
 * so it gets the monotonic clock. Real adapters wrap a Handler; the test adapter is stepped by hand.
 */
public interface Scheduler {
    long now();
    void after(long delayMs, Runnable r);
}
