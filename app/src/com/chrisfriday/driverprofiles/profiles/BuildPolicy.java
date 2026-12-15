package com.chrisfriday.driverprofiles.profiles;

/**
 * What the app decides from how it was built and what the car itself says, before any screen: which car backend to use, whether the validation gate is on
 * by default, and which side the driver sits on. Pure Java, so these rules are tested on the Mac; Cars reads the preferences and the car's properties and asks here.
 */
public final class BuildPolicy {
    private BuildPolicy() {}

    public enum Backend { FAKE, EVO, SEALION }

    /**
     * Debug builds use the in-app fake car unless the owner turned on "dev_real_car"; with it, the Evo's bypass backend when the bydauto platform is there, otherwise
     * the Sealion's. A release build ALWAYS gets the Sealion's (spec 4.1), whatever the preference or the platform say.
     */
    public static Backend backend(boolean debug, boolean devRealCar, boolean evoPlatform) {
        if (!debug) return Backend.SEALION;
        if (!devRealCar) return Backend.FAKE;
        return evoPlatform ? Backend.EVO : Backend.SEALION;
    }

    /** Release builds show only what the owner has validated on this car; debug builds skip it. The owner's saved choice (null when there is none) wins. */
    public static boolean validationGate(boolean debug, Boolean saved) { return saved != null ? saved : !debug; }
}
