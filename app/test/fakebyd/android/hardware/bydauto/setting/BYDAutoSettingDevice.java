package android.hardware.bydauto.setting;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.bydauto.AbsBYDAutoDevice;
import android.hardware.bydauto.BYDAutoFeatureIds.Setting;

/** Test fake, like the car: getInstance refuses a Context without the BYD permission. Starts
 *  the way kosmos5457's car was in DV8244 (all on). DMS master: write 3 -> reads 2 and the car
 *  takes the two warnings with it (his note). CPD: write 2 -> reads 2. */
public class BYDAutoSettingDevice extends AbsBYDAutoDevice {
    private static BYDAutoSettingDevice sInstance;

    private BYDAutoSettingDevice(Context c) {
        super(c);
        values.put(Setting.SETTING_DMS_STUDY_CONFIG, 1);
        values.put(Setting.SETTING_DMS_CONFIG_MODE, 0);
        values.put(Setting.SETTING_FATIGUE_RELIEF_SWITCH_S, 1);
        values.put(Setting.SETTING_DISTRACTION_SWITCH_S, 1);
        values.put(Setting.SETTING_CPD_CONFIG, 1);
        values.put(Setting.SETTING_CPD_SWITCH_STATE, 1);
        values.put(Setting.SETTING_DMS_DRIVER_MONITOR_ASSISTANCE_STATUS, 65535);
    }

    public static synchronized BYDAutoSettingDevice getInstance(Context c) {
        if (c.checkCallingOrSelfPermission("android.permission.BYDAUTO_SETTING_GET") != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("BYDAUTO_SETTING_GET");
        }
        if (sInstance == null) sInstance = new BYDAutoSettingDevice(c);
        return sInstance;
    }

    public static synchronized void forget() {
        sInstance = null;
        longFeatureList = false;
    }

    /** For the size check: a car that lists very many features with long names. */
    public static boolean longFeatureList;

    /** Seat getters as in DV8244's method list (the values are made up). */
    public int[] getFeatureList() {
        if (longFeatureList) {
            int[] all = new int[400];
            for (int i = 0; i < all.length; i++) all[i] = 900000000 + i;
            return all;
        }
        return new int[]{5, 1276186678};
    }

    public int getSeatHeatingState(int seat) {
        return 10 + seat;
    }

    public int getSeatHeatingState1(int seat) {
        return 20 + seat;
    }

    public int getSeatVentilatingState(int seat) {
        return 30 + seat;
    }

    public int getMassageMode(int seat) {
        return 40 + seat;
    }

    public int getMassageLevel(int seat) {
        return 50 + seat;
    }

    public int getDriverSeatAutoReturn() {
        return 61;
    }

    public int getDriverSeatBack() {
        return 62;
    }

    public int setSeatHeatingState(int seat, int level) {
        writes.add("heat " + seat + "=" + level);
        return 0;
    }

    @Override
    protected String perm() {
        return "android.permission.BYDAUTO_SETTING";
    }

    @Override
    public int getType() {
        return 1023;
    }

    @Override
    protected void react(int id, int value) {
        if (id == Setting.SETTING_DMS_CONFIG_MODE_SET && value == 3) {
            values.put(Setting.SETTING_DMS_CONFIG_MODE, 2);
            values.put(Setting.SETTING_FATIGUE_RELIEF_SWITCH_S, 2);
            values.put(Setting.SETTING_DISTRACTION_SWITCH_S, 2);
        } else if (id == Setting.SETTING_FATIGUE_RELIEF_SWITCH_S_SET) {
            values.put(Setting.SETTING_FATIGUE_RELIEF_SWITCH_S, value);
        } else if (id == Setting.SETTING_DISTRACTION_SWITCH_S_SET) {
            values.put(Setting.SETTING_DISTRACTION_SWITCH_S, value);
        } else if (id == Setting.SETTING_CPD_SWITCH_SET) {
            values.put(Setting.SETTING_CPD_SWITCH_STATE, value);
        }
    }
}
