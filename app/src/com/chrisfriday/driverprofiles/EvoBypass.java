package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.content.ContextWrapper;

import com.chrisfriday.driverprofiles.profiles.CarBackend.CarException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.Map;

final class EvoBypass {

    enum Category {
        SETTING("android.hardware.bydauto.setting.BYDAutoSettingDevice", "android.permission.BYDAUTO_SETTING_COMMON"),
        AC("android.hardware.bydauto.ac.BYDAutoAcDevice", "android.permission.BYDAUTO_AC_COMMON"),
        BODYWORK("android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice", "android.permission.BYDAUTO_BODYWORK_COMMON"),
        DOORLOCK("android.hardware.bydauto.doorlock.BYDAutoDoorLockDevice", "android.permission.BYDAUTO_DOOR_LOCK_COMMON"),
        // Issue 23 (telemetry for the Park rule and the changes prompt). Same bypass; unchecked on a car like the rest.
        GEARBOX("android.hardware.bydauto.gearbox.BYDAutoGearboxDevice", "android.permission.BYDAUTO_GEARBOX_COMMON"),
        SPEED("android.hardware.bydauto.speed.BYDAutoSpeedDevice", "android.permission.BYDAUTO_SPEED_COMMON"),
        // Issue 11 (settings the real backend did not offer): drive mode and the ADAS switches.
        ENERGY("android.hardware.bydauto.energy.BYDAutoEnergyDevice", "android.permission.BYDAUTO_ENERGY_COMMON"),
        ADAS("android.hardware.bydauto.adas.BYDAutoADASDevice", "android.permission.BYDAUTO_ADAS_COMMON");

        final String className, commonPermission;
        Category(String className, String commonPermission) { this.className = className; this.commonPermission = commonPermission; }
    }

    private static final class GrantAllContext extends ContextWrapper {
        GrantAllContext(Context base) { super(base); }
        /** The ADAS and Energy device classes call getApplicationContext() on the context they are given and keep that one, so a wrapper that returns the real Application loses the bypass for them. */
        @Override public Context getApplicationContext() { return this; }
        @Override public int checkPermission(String permission, int pid, int uid) { return 0 /* PackageManager.PERMISSION_GRANTED */; }
        @Override public int checkCallingPermission(String permission) { return 0; }
        @Override public int checkCallingOrSelfPermission(String permission) { return 0; }
        @Override public void enforcePermission(String permission, int pid, int uid, String message) { /* granted */ }
        @Override public void enforceCallingPermission(String permission, String message) { /* granted */ }
        @Override public void enforceCallingOrSelfPermission(String permission, String message) { /* granted */ }
    }

    private final Context granted;
    private final Map<Category, Object> instances = new EnumMap<>(Category.class);

    EvoBypass(Context app) { this.granted = new GrantAllContext(app.getApplicationContext()); }

    /** True when this device even has the Evo's bydauto classes at all (false on the Sealion and any other platform). */
    static boolean platformPresent() {
        try { Class.forName(Category.SETTING.className); return true; }
        catch (Throwable t) { return false; }
    }

    private synchronized Object device(Category cat) throws CarException {
        Object instance = instances.get(cat);
        if (instance != null) return instance;
        try {
            Class<?> cls = Class.forName(cat.className);
            Method getInstance = cls.getMethod("getInstance", Context.class);
            instance = getInstance.invoke(null, granted);
            if (instance == null) throw new CarException(cat + ".getInstance() returned null");
            instances.put(cat, instance);
            return instance;
        } catch (ClassNotFoundException e) {
            throw new CarException("not the Evo platform: " + cat.className + " not found", e);
        } catch (InvocationTargetException e) {
            throw new CarException(cat + ".getInstance() threw " + describe(e.getCause()), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new CarException(cat + ".getInstance() failed: " + describe(e), e);
        }
    }

    /** Calls a no-argument getter, bypassing its BYDAUTO_*_GET check the same way. */
    int getInt(Category cat, String method) throws CarException { return (Integer) invoke(cat, method, new Class<?>[0]); }

    /** Calls a no-argument getter taking one int (a door/zone index, as getDoorState(int)/getDoorLockStatus(int) do). */
    int getInt(Category cat, String method, int arg) throws CarException { return (Integer) invoke(cat, method, new Class<?>[]{int.class}, arg); }

    /** Calls a no-argument getter that answers a double (BYDAutoSpeedDevice.getCurrentSpeed). */
    double getDouble(Category cat, String method) throws CarException { return (Double) invoke(cat, method, new Class<?>[0]); }

    /** Calls a one-int setter, bypassing its BYDAUTO_*_SET check the same way. Returns the call's own result (not verified against a read-back). */
    int setInt(Category cat, String method, int value) throws CarException { return (Integer) invoke(cat, method, new Class<?>[]{int.class}, value); }

    // ---- raw feature ids ("dig for calls"): BYD's newer CarSetting pages do not use the named SDK methods but HalGetter/HalSetter with a feature id from
    // BYDAutoFeatureIds (top level or a nested class such as Setting or Adas). The same two protected calls the typed methods end in (AbsBYDAutoDevice.get(device, id)
    // and set(device, id, value)) are reached by reflection, with the id resolved BY NAME on the car's own BYDAutoFeatureIds, so the protocol branch (CANFD, Toyota, other)
    // is whatever the car runs and no number is copied into this app.
    private final Map<String, Integer> idCache = new java.util.HashMap<>();

    private synchronized int idOf(String name) throws CarException {
        Integer c = idCache.get(name);
        if (c != null) return c;
        try {
            Class<?> ids = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds");
            java.lang.reflect.Field f = null;
            try { f = ids.getDeclaredField(name); } catch (NoSuchFieldException e) {
                for (Class<?> n : ids.getDeclaredClasses()) { try { f = n.getDeclaredField(name); break; } catch (NoSuchFieldException ignored) { } }
            }
            if (f == null) throw new CarException("no feature id named " + name);
            f.setAccessible(true);
            int v = f.getInt(null);
            idCache.put(name, v);
            return v;
        } catch (ReflectiveOperationException e) { throw new CarException("feature id " + name + ": " + describe(e), e); }
    }

    /** Calls hasFeature("X") on a device (BYD's own fitment question; 1 yes, 0 no, 65535 unknown on some devices). */
    int hasFeature(Category cat, String feature) throws CarException { return (Integer) invoke(cat, "hasFeature", new Class<?>[]{String.class}, feature); }

    /** Reads a feature id by name straight from the device (the car's own "no answer" is a large negative number). */
    int rawGet(Category cat, String idName) throws CarException {
        Object dev = device(cat);
        try {
            int type = (Integer) dev.getClass().getMethod("getType").invoke(dev);
            Method g = Class.forName("android.hardware.bydauto.AbsBYDAutoDevice").getDeclaredMethod("get", int.class, int.class);
            g.setAccessible(true);
            return (Integer) g.invoke(dev, type, idOf(idName));
        } catch (InvocationTargetException e) { throw new CarException(cat + " raw get " + idName + " threw " + describe(e.getCause()), e.getCause());
        } catch (ReflectiveOperationException e) { throw new CarException(cat + " raw get " + idName + " failed: " + describe(e), e); }
    }

    /** Writes a feature id by name. Returns the call's own result (0 = accepted), not verified against a read-back. */
    int rawSet(Category cat, String idName, int value) throws CarException {
        Object dev = device(cat);
        try {
            int type = (Integer) dev.getClass().getMethod("getType").invoke(dev);
            Method m = Class.forName("android.hardware.bydauto.AbsBYDAutoDevice").getDeclaredMethod("set", int.class, int.class, int.class);
            m.setAccessible(true);
            return (Integer) m.invoke(dev, type, idOf(idName), value);
        } catch (InvocationTargetException e) { throw new CarException(cat + " raw set " + idName + " threw " + describe(e.getCause()), e.getCause());
        } catch (ReflectiveOperationException e) { throw new CarException(cat + " raw set " + idName + " failed: " + describe(e), e); }
    }

    private Object invoke(Category cat, String method, Class<?>[] argTypes, Object... args) throws CarException {
        Object instance = device(cat);
        try {
            Method m = instance.getClass().getMethod(method, argTypes);
            return m.invoke(instance, args);
        } catch (InvocationTargetException e) {
            throw new CarException(cat + "." + method + "() threw " + describe(e.getCause()), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new CarException(cat + "." + method + "() failed: " + describe(e), e);
        }
    }

    private static String describe(Throwable t) { return t == null ? "null" : t.getClass().getSimpleName() + ": " + t.getMessage(); }
}
