package android.hardware.bydauto.speed;

import android.content.Context;

/** Test fake: speed in km/h. */
public class BYDAutoSpeedDevice {
    public static double speed = 0;
    private static final BYDAutoSpeedDevice I = new BYDAutoSpeedDevice();

    public static BYDAutoSpeedDevice getInstance(Context c) {
        return I;
    }

    public double getCurrentSpeed() {
        return speed;
    }
}
