package android.hardware.bydauto.adas;

import android.content.Context;
import android.hardware.bydauto.AbsBYDAutoDevice;
import android.hardware.bydauto.BYDAutoFeatureIds.Adas;

/** Test fake, like the car in DV8244: getInstance takes ANY Context and keeps the first device,
 *  so a device made with the plain Context refuses every read later. ELKA: on reads 2, write 1 -> 1. */
public class BYDAutoADASDevice extends AbsBYDAutoDevice {
    private static BYDAutoADASDevice sInstance;
    /** How a write to ADAS_ELKA_SWITCH_SET shows in the status: null = the value itself (echo),
     *  else {written, reads}. kosmos5457's car (6SCWHZ) reads 1 on / 0 off; what a write does is unknown. */
    public static int[] elkaWrite;
    /** Lane assist: written value -> what ADAS_LKS_MODE then reads; anything else does nothing.
     *  kosmos5457's Sealion 5 (NCN4M9, N5HDE4) reads what was written: 1 -> 1 from Both and from
     *  Prevention, 2 -> 2. 0 -> 0 and 3 -> 3 are this fake's guess, not seen on a car yet. */
    public static final java.util.Map<Integer, Integer> lksTakes = new java.util.HashMap<>();

    private BYDAutoADASDevice(Context c) {
        super(c);
        values.put(Adas.ADAS_ELKA_SWITCH_STATE, 2);
        values.put(Adas.ADAS_ELKA_CONFIG, 1);
        values.put(Adas.ADAS_LKS_MODE, 3);
        values.put(Adas.ADAS_SLW_FUNC_SWITCH_STATE, 2);
    }

    public static synchronized BYDAutoADASDevice getInstance(Context c) {
        if (sInstance == null) sInstance = new BYDAutoADASDevice(c);
        return sInstance;
    }

    public static synchronized void forget() {
        sInstance = null;
        elkaWrite = null;
        lksTakes.clear();
        for (int v = 0; v <= 3; v++) lksTakes.put(v, v);
    }

    @Override
    protected String perm() {
        return "android.permission.BYDAUTO_ADAS";
    }

    @Override
    public int getType() {
        return 1038;
    }

    @Override
    protected void react(int id, int value) {
        if (id == Adas.ADAS_LKS_MODE_SET && lksTakes.containsKey(value)) values.put(Adas.ADAS_LKS_MODE, lksTakes.get(value));
        if (id != Adas.ADAS_ELKA_SWITCH_SET) return;
        if (elkaWrite == null) values.put(Adas.ADAS_ELKA_SWITCH_STATE, value);
        else if (elkaWrite[0] == value) values.put(Adas.ADAS_ELKA_SWITCH_STATE, elkaWrite[1]);
    }

    public int getLKSMode() {
        if (mContext.checkCallingOrSelfPermission("android.permission.BYDAUTO_ADAS_GET") != 0) throw new SecurityException("x");
        return 3;
    }
}
