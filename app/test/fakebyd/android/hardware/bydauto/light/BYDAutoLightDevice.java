package android.hardware.bydauto.light;

import android.content.Context;
import android.hardware.bydauto.AbsBYDAutoDevice;
import android.hardware.bydauto.BYDAutoFeatureIds;

/** Test fake of the light device. The names are made up: no D50F has shown us its own yet. */
public class BYDAutoLightDevice extends AbsBYDAutoDevice {
    private static BYDAutoLightDevice sInstance;
    public int setterCalls;

    private BYDAutoLightDevice(Context c) {
        super(c);
        values.put(BYDAutoFeatureIds.Light.LIGHT_INTERIOR_FRONT, 1);
    }

    public static synchronized BYDAutoLightDevice getInstance(Context c) {
        if (sInstance == null) sInstance = new BYDAutoLightDevice(c);
        return sInstance;
    }

    @Override
    protected String perm() {
        return "android.permission.BYDAUTO_LIGHT";
    }

    @Override
    public int getType() {
        return 1004;
    }

    public int getLightStatus(int which) {
        return 30 + which;
    }

    public int getInteriorLightMode() {
        return 2;
    }

    public int setInteriorLight(int which, int on) {
        setterCalls++;
        return 0;
    }
}
