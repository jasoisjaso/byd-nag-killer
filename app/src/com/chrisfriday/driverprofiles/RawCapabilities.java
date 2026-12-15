package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.SettingFacts;

/**
 * What the validation tool needs of a real backend (BydCarBackend or EvoCarBackend), whichever it is: the capability as the backend builds it, before the
 * owner's checks hide anything, whether a Setting can only be switched off or put back (the Alerts), and what the backend knows about a Setting
 * (the trust in its numbers and the Fitment gates it asks about).
 */
interface RawCapabilities {
    CarBackend.Capability rawCapability(Setting s);
    boolean offOnly(Setting s);
    SettingFacts facts(Setting s);
}
