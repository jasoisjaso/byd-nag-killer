package com.chrisfriday.driverprofiles;

import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

import dalvik.system.PathClassLoader;

final class EventPacket {
    static final String ASSIST = "com.ts.lib.caradapter.assist.CarAssistPacket", SETTING = "com.ts.lib.caradapter.setting.SettingPacket";

    private final String name;
    private final Class<?> type;
    private final Parcelable.Creator<?> creator;
    /** Why the values can't be read, or null when they can. */
    final String error;

    EventPacket(String className) {
        name = className;
        Class<?> k = null;
        Parcelable.Creator<?> c = null;
        String why = null;
        try {
            k = new PathClassLoader(Codes.JAR, ClassLoader.getSystemClassLoader().getParent()).loadClass(className);
            c = (Parcelable.Creator<?>) k.getField("CREATOR").get(null);
        } catch (Throwable t) {
            why = String.valueOf(t);
            Log.w(DmsClient.TAG, "probe: can't load " + className + ": " + t);
        }
        type = k;
        creator = c;
        error = why;
    }

    /** The field's value, from a parcel positioned at the packet; null when there is no packet or it can't be read. */
    String read(Parcel data, PacketField f) {
        if (f == null || creator == null) return null;
        try {
            if (data.readInt() == 0) return null;
            Object packet = creator.createFromParcel(data);
            return PacketField.valueOf(type.getMethod(f.getter).invoke(packet));
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "probe: " + name + " " + f.id + ": " + t);
            return null;
        }
    }
}
