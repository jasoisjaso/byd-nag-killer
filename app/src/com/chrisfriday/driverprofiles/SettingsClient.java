package com.chrisfriday.driverprofiles;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

final class SettingsClient {
    static final String TAG = DmsClient.TAG;
    private static final String PKG = "com.ts.appservice.settings", CLS = "com.ts.appservice.settings.SettingsService";
    private static final String ACTION = "com.ts.lib.settings.ISettingsAdapterService";
    private static final String TIPS_DESC = "com.ts.lib.settings.cartips.ICartipsSettingsService";

    private final Context ctx;
    private IBinder svc, tips;
    private boolean bound;
    private final Object lock = new Object();
    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) { synchronized (lock) { svc = b; lock.notifyAll(); } }
        @Override public void onServiceDisconnected(ComponentName n) { synchronized (lock) { svc = null; tips = null; } }
    };

    SettingsClient(Context c) { ctx = c.getApplicationContext(); }

    /** Bind and wait; what happened is in the returned text ("ok" when the car-tips interface is in hand). */
    String connect(long timeoutMs) {
        synchronized (lock) {
            if (tips != null) return "ok";
            if (!bound) {
                Intent i = new Intent(ACTION);
                i.setClassName(PKG, CLS);
                try { bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE); }
                catch (RuntimeException e) { return "the car refused the bind: " + e; }
                if (!bound) return "the settings service isn't there or refused the bind";
            }
            long end = SystemClock.uptimeMillis() + timeoutMs;
            while (svc == null) {
                long left = end - SystemClock.uptimeMillis();
                if (left <= 0) return "the settings service didn't connect in time";
                try { lock.wait(left); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return "interrupted"; }
            }
            BinderCall ask = BinderCall.to(svc, ACTION, 2).quiet().writeString("cartips");
            tips = ask.readBinder();
            if (ask.refused()) return "the settings service didn't understand getSettingsAdapterService";
            if (ask.thrown() != null) return "asking for the car-tips interface failed: " + ask.thrown();
            return tips == null ? "the settings service has no car-tips interface" : "ok";
        }
    }

    void disconnect() {
        synchronized (lock) {
            if (bound) { try { ctx.unbindService(conn); } catch (RuntimeException ignored) { } }
            bound = false; svc = null; tips = null;
        }
    }

    /** The car's car-tips sound type, or Integer.MIN_VALUE when it can't be read. */
    int getType() {
        IBinder t; synchronized (lock) { t = tips; }
        if (t == null) return Integer.MIN_VALUE;
        return BinderCall.to(t, TIPS_DESC, 2).label("getCarTipsSoundType").readInt(Integer.MIN_VALUE);
    }

    /** setCarTipsSoundType(value): the car's return value, or Integer.MIN_VALUE when the call failed. */
    int setType(int value) {
        IBinder t; synchronized (lock) { t = tips; }
        if (t == null) return Integer.MIN_VALUE;
        return BinderCall.to(t, TIPS_DESC, 1).label("setCarTipsSoundType").writeInt(value).readInt(Integer.MIN_VALUE);
    }
}
