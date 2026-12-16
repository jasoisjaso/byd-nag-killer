package au.jaso.naglab;

import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * BYD ADB Rescue — automatically restores standard Android ADB and BYD Wireless ADB after
 * head-unit reboots.
 *
 * Adapted from BYD-ADB-Unlock (https://github.com/DottoreTozzi/BYD-ADB-Unlock)
 * Copyright (c) 2026 Stephan Schreiber (@DottoreTozzi), SPDX-License-Identifier: MIT.
 */
final class AdbRescue {
    static final String TAG = DmsClient.TAG;
    static final String KEY_ENABLED = "pulse_adb_rescue";
    static final String KEY_KEEP_WIFI = "pulse_keep_wifi_on";
    private static final KeepWifi keepWifi = new KeepWifi();
    private static volatile boolean wifiBusy, wifiGaveUpLogged;
    static final String ADB_ENABLED = "adb_enabled";
    static final String BYD_WIRELESS_ENABLED = "persist.sys.adb.wiress.enable";
    static final String BYD_WIRELESS_CONNECTION = "sys.connect.adb.wiress";
    static final String WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String UNKNOWN_PROP = "—";

    static final class Status {
        final boolean hasPermission;
        final int adbEnabled;
        final String wirelessEnabled;
        final String wirelessConnect;
        final String lastAction;

        Status(boolean hasPermission, int adbEnabled, String wirelessEnabled,
               String wirelessConnect, String lastAction) {
            this.hasPermission = hasPermission;
            this.adbEnabled = adbEnabled;
            this.wirelessEnabled = wirelessEnabled;
            this.wirelessConnect = wirelessConnect;
            this.lastAction = lastAction;
        }
    }

    private static volatile String lastSummary = "Not run yet";

    private AdbRescue() {
    }

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, on).apply();
    }

    static boolean isKeepWifiEnabled(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_KEEP_WIFI, false);
    }

    static void setKeepWifiEnabled(Context c, boolean on) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_KEEP_WIFI, on).apply();
        keepWifi.reset();
        wifiGaveUpLogged = false;
    }

    static void resetKeepWifiGuard() {
        keepWifi.reset();
        wifiGaveUpLogged = false;
    }

    /**
     * When opted in, re-enables Android Wi-Fi via local ADB (never prompting from background)
     * when wireless CarPlay / Android Auto turns it off. Uses KeepWifi rules (4 goes in 10 min,
     * reschedule inside 15 s gap). Returns wait ms if caller should reschedule, else 0.
     */
    static long ensureWifiEnabledIfNeeded(final Context ctx, final String trigger) {
        if (ctx == null || !isKeepWifiEnabled(ctx) || wifiBusy) return 0;
        final boolean force = "toggle".equals(trigger);
        boolean wifiOff = false;
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && !wm.isWifiEnabled()) wifiOff = true;
        } catch (Throwable t) {
            Log.w(TAG, "keep-wifi: WifiManager check failed: " + t.getMessage());
            int s = Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.WIFI_ON, 1);
            if (s == 0) wifiOff = true;
        }
        if (!wifiOff) return 0;
        if (!force) {
            long now = android.os.SystemClock.elapsedRealtime();
            long wait = keepWifi.next(now);
            if (wait == KeepWifi.GIVE_UP) {
                if (!wifiGaveUpLogged) {
                    wifiGaveUpLogged = true;
                    Log.w(TAG, "keep-wifi (" + trigger + "): car keeps switching Wi-Fi off ("
                            + KeepWifi.MAX_IN_WINDOW + " times), leaving off until next start");
                }
                return 0;
            }
            if (wait > 0) return wait;
        }
        wifiBusy = true;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                // offerKey=false: never pop up "Allow USB debugging?" from a background service
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, false, 10_000, null);
                if (!force) {
                    String resumed = adb.shell(AutoOpen.RESUMED);
                    if (!KeepWifi.phoneLinked(resumed, adb.shell(KeepWifi.LINKS))) {
                        Log.w(TAG, "keep-wifi (" + trigger + "): Wi-Fi off without CarPlay/AA -> leaving off");
                        return;
                    }
                }
                String out = adb.shell("cmd wifi set-wifi-enabled enabled 2>&1");
                keepWifi.switchedOn(android.os.SystemClock.elapsedRealtime());
                Log.w(TAG, "keep-wifi (" + trigger + "): re-enabled via local ADB"
                        + (out == null || out.trim().isEmpty() ? "" : " -> " + out.trim()));
            } catch (Throwable t) {
                Log.w(TAG, "keep-wifi (" + trigger + "): local ADB failed: " + t.getMessage());
            } finally {
                if (adb != null) adb.close();
                wifiBusy = false;
            }
        }, "bydpulse-keep-wifi").start();
        return 0;
    }

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    static Status inspect(Context c) {
        int adb = Settings.Global.getInt(c.getContentResolver(), ADB_ENABLED, -1);
        String wEn = getProp(BYD_WIRELESS_ENABLED, UNKNOWN_PROP);
        String wCon = getProp(BYD_WIRELESS_CONNECTION, UNKNOWN_PROP);
        return new Status(hasPermission(c), adb, wEn, wCon, lastSummary);
    }

    static void onBoot(Context c, String action) {
        if (!isEnabled(c)) return;
        enableBoth(c, "boot:" + action);
    }

    /** Check and restore standard ADB (adb_enabled=1) and BYD Wireless ADB properties. */
    static Status enableBoth(Context c, String trigger) {
        boolean perm = hasPermission(c);
        int beforeAdb = Settings.Global.getInt(c.getContentResolver(), ADB_ENABLED, -1);
        int afterAdb = beforeAdb;
        boolean adbChanged = false;
        if (beforeAdb != 1 && perm) {
            try {
                Settings.Global.putInt(c.getContentResolver(), ADB_ENABLED, 1);
                afterAdb = Settings.Global.getInt(c.getContentResolver(), ADB_ENABLED, -1);
                adbChanged = true;
            } catch (Throwable t) {
                Log.w(TAG, "adb rescue: failed writing adb_enabled: " + t.getMessage());
            }
        }

        String wEn = getProp(BYD_WIRELESS_ENABLED, UNKNOWN_PROP);
        if (!isTruthy(wEn)) {
            setProp(BYD_WIRELESS_ENABLED, "true");
            wEn = getProp(BYD_WIRELESS_ENABLED, UNKNOWN_PROP);
        }

        String wCon = getProp(BYD_WIRELESS_CONNECTION, UNKNOWN_PROP);
        if (!"1".equals(wCon)) {
            setProp(BYD_WIRELESS_CONNECTION, "1");
            wCon = getProp(BYD_WIRELESS_CONNECTION, UNKNOWN_PROP);
        }

        lastSummary = trigger + " -> adb=" + afterAdb
                + (adbChanged ? " (restored)" : "")
                + ", wiress=" + wEn + "/" + wCon;
        Log.w(TAG, "adb rescue: " + lastSummary);
        return new Status(perm, afterAdb, wEn, wCon, lastSummary);
    }

    /** Use local ADB (127.0.0.1:5555) to grant WRITE_SECURE_SETTINGS and enable both ADB modes. */
    static void grantAndEnableViaLocalAdb(final Context ctx, final Runnable onDone) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, true, 15_000, null);
                String pkg = app.getPackageName();
                adb.shell("pm grant " + HelperScript.quote(pkg) + " " + WRITE_SECURE_SETTINGS + " 2>&1; "
                        + "settings put global adb_enabled 1 2>&1; "
                        + "setprop " + BYD_WIRELESS_ENABLED + " true 2>&1; "
                        + "setprop " + BYD_WIRELESS_CONNECTION + " 1 2>&1");
                enableBoth(app, "local-adb");
            } catch (Throwable t) {
                Log.w(TAG, "adb rescue local-adb failed: " + t.getMessage());
                enableBoth(app, "manual");
            } finally {
                if (adb != null) adb.close();
                if (onDone != null) onDone.run();
            }
        }, "bydpulse-adb-rescue").start();
    }

    static boolean isTruthy(String v) {
        return "1".equals(v) || "true".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v);
    }

    private static String getProp(String key, String fallback) {
        try {
            Class<?> cls = Class.forName("android.os.SystemProperties");
            Method m = cls.getDeclaredMethod("get", String.class, String.class);
            m.setAccessible(true);
            Object v = m.invoke(null, key, fallback);
            String s = v == null ? "" : String.valueOf(v).trim();
            return s.isEmpty() ? fallback : s;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static boolean setProp(String key, String value) {
        try {
            Class<?> cls = Class.forName("android.os.SystemProperties");
            Method m = cls.getDeclaredMethod("set", String.class, String.class);
            m.setAccessible(true);
            m.invoke(null, key, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
