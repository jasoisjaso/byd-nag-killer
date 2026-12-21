package android.hardware.bydauto.gearbox;

import android.content.Context;

/** Test fake: gear (1 = P). */
public class BYDAutoGearboxDevice {
    public static int gear = 1;
    private static final BYDAutoGearboxDevice I = new BYDAutoGearboxDevice();

    public static BYDAutoGearboxDevice getInstance(Context c) {
        return I;
    }

    public int getGearboxAutoModeType() {
        return gear;
    }
}
