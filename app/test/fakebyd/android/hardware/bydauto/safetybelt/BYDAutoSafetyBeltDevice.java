package android.hardware.bydauto.safetybelt;

import android.content.Context;
import android.hardware.bydauto.AbsBYDAutoDevice;

/** Test fake: type 1042 as in SAZF5M. */
public class BYDAutoSafetyBeltDevice extends AbsBYDAutoDevice {
    private static BYDAutoSafetyBeltDevice made;

    private BYDAutoSafetyBeltDevice(Context c) {
        super(c);
    }

    public static synchronized BYDAutoSafetyBeltDevice getInstance(Context c) {
        if (made == null) made = new BYDAutoSafetyBeltDevice(c);
        return made;
    }

    @Override
    protected String perm() {
        return "android.permission.BYDAUTO_SAFETYBELT";
    }

    @Override
    public int getType() {
        return 1042;
    }

    public int getSafetyBeltStatus(int seat) {
        return 70 + seat;
    }

    /** 0 nobody, 1 somebody (the classic SDK's meaning is unconfirmed; the app prints it raw). */
    public int getPassengerStatus(int seat) {
        return seat == 1 ? 1 : 0;
    }
}
