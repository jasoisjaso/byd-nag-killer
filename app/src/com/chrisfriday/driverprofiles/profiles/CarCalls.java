package com.chrisfriday.driverprofiles.profiles;

/**
 * The car's own calls by name, as far as the Sealion's adapters need them: send or ask a call that takes ints and answers an int, and ask whether this
 * car's jar has a call at all. The seam under the Sealion backend's adapters; the app's {@code AdasClient} is the real one, a table of answers is the
 * Mac tests' (see {@code SealionPartsPortTest}). A call that cannot be made (no service, no such call, no answer) gives {@link Gates#NO_ANSWER}.
 */
public interface CarCalls {
    /** Any call that takes ints and answers an int, by service and name: {@code raw("setting", "setIALColor", 3, 64, 0)}. */
    int raw(String svc, String method, int... args);

    /** True when this car has the call at all, whether or not its service is attached yet. */
    boolean has(String svc, String method);
}
