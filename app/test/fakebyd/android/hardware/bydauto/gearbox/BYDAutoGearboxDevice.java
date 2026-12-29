package android.hardware.bydauto.gearbox;

import android.content.Context;

/** Test fake: gear (1 = P). */
public class BYDAutoGearboxDevice {
    public static int gear = 1;
    /** A driver who shifts during a test, null = gear. The time comes from the test's side:
     *  Robolectric stops System.nanoTime in android.* classes, this one included. */
    public static java.util.function.IntSupplier driver;
    private static final BYDAutoGearboxDevice I = new BYDAutoGearboxDevice();

    public static BYDAutoGearboxDevice getInstance(Context c) {
        return I;
    }

    public int getGearboxAutoModeType() {
        return driver != null ? driver.getAsInt() : gear;
    }
}
