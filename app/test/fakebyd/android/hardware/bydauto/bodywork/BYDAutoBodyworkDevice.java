package android.hardware.bydauto.bodywork;

import android.content.Context;
import android.hardware.bydauto.AbsBYDAutoDevice;

/** Test fake of a car without seat memory: all 7 seat-position ids answer -10013. */
public class BYDAutoBodyworkDevice extends AbsBYDAutoDevice {
    private static BYDAutoBodyworkDevice sInstance;

    private BYDAutoBodyworkDevice(Context c) {
        super(c);
        for (int id = 988807176; id <= 988807224; id += 8) values.put(id, -10013);
    }

    public static synchronized BYDAutoBodyworkDevice getInstance(Context c) {
        if (sInstance == null) sInstance = new BYDAutoBodyworkDevice(c);
        return sInstance;
    }

    public static synchronized void forget() {
        sInstance = null;
    }

    @Override
    protected String perm() {
        return "android.permission.BYDAUTO_BODYWORK";
    }

    @Override
    public int getType() {
        return 1001;
    }

    public int getSeatMemoryNothing() {
        return 0;
    }
}
