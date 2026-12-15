package com.chrisfriday.driverprofiles.profiles;

/**
 * What a car backend says about a write that finishes after the Load has moved on (a seat still travelling, a write waiting on the car's shell).
 * {@link ProfileLoader} is the one that listens.
 */
public interface LateReport {
    /** The write went out but the car does not have the value; {@code problem} null means it does, and nothing is recorded. */
    void lateMismatch(Setting s, String problem);

    /** The write did not go out. */
    void lateFailure(Setting s, String problem);
}
