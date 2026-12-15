package com.chrisfriday.driverprofiles;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * Raw-binder client for BYD's DMS (driver monitoring) settings on the Sealion 7.
 */
final class DmsClient {
    interface Listener {
        void onConnected();
        void onDisconnected();
        /** which: "dms" (master), "fatigue", "attention". value 0 off, 1 on, -1 unknown. */
        void onSwitch(String which, int value);
    }

    static final String TAG = "DriverProfiles";

    private static final String ADAPTER_DESC = "com.ts.lib.settings.ISettingsAdapterService";
    private static final int ADAPTER_GET_SERVICE = 2;

    private static final String DMS_DESC = "com.ts.lib.settings.dms.IDmsSettingsService";
    private static final int SET_SWITCH = 2;
    private static final int SET_FATIGUE = 4;
    private static final int SET_ATTENTION = 5;
    private static final int GET_SWITCH = 6;
    private static final int QUERY_FATIGUE = 7;
    private static final int QUERY_ATTENTION = 8;
    private static final int SUBSCRIBE = 11;
    private static final int UNSUBSCRIBE = 12;

    private static final String CB_DESC = "com.ts.lib.settings.dms.IDmsSettingsCallback";

    private final Context ctx;
    private final Listener listener;
    private volatile IBinder dms;
    private boolean bound;
    private volatile boolean closed = true;   // true between disconnect() and the next connect()

    private final IBinder.DeathRecipient death = new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            Log.w(TAG, "SettingsService died");
            dms = null;
            if (!closed) listener.onDisconnected();
        }
    };

    private final Binder callback = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(CB_DESC);
                return true;
            }
            try {
                data.enforceInterface(CB_DESC);
            } catch (Throwable t) {
                return false;
            }
            String which = null;
            switch (code) {
                case 1: which = "dms"; break;
                case 2: which = "fatigue"; break;
                case 3: which = "attention"; break;
                default: break;
            }
            if (which != null) {
                int v = data.dataAvail() >= 4 ? data.readInt() : -1;
                if (!closed) listener.onSwitch(which, v);
            }
            if (reply != null) reply.writeNoException();
            return true;
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, final IBinder adapter) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    attach(adapter);
                }
            }, "driverprofiles-attach").start();
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            Log.w(TAG, "SettingsService disconnected");
            dms = null;
            if (!closed) listener.onDisconnected();
        }
    };

    private long bindAt;

    DmsClient(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    boolean isReady() {
        return dms != null;
    }

    /** Bind (or re-bind). Safe to call repeatedly. */
    synchronized void connect() {
        if (dms != null) return;
        // A bind is already on its way (attach runs on its own thread): rebinding now would
        // attach twice and subscribe our callback twice (seen on the car: every answer x2).
        if (bound && android.os.SystemClock.elapsedRealtime() - bindAt < 15_000) return;
        closed = false;
        bindAt = android.os.SystemClock.elapsedRealtime();
        if (bound) {
            try {
                ctx.unbindService(conn);
            } catch (Throwable ignored) {
            }
            bound = false;
        }
        Intent i = new Intent(ADAPTER_DESC);
        i.setClassName("com.ts.appservice.settings", "com.ts.appservice.settings.SettingsService");
        try {
            bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
            Log.w(TAG, "bindService -> " + bound);
        } catch (Throwable t) {
            Log.w(TAG, "bindService failed: " + t);
        }
    }

    synchronized void disconnect() {
        closed = true;
        IBinder b = dms;
        dms = null;
        if (b != null) unsubscribe(b);
        if (bound) {
            try {
                ctx.unbindService(conn);
            } catch (Throwable ignored) {
            }
            bound = false;
        }
    }

    private void unsubscribe(IBinder b) {
        BinderCall.to(b, DMS_DESC, UNSUBSCRIBE).quiet().writeBinder(callback).oneway();
        try { b.unlinkToDeath(death, 0); } catch (Throwable ignored) { }
    }

    /** The same service's way into the instrument cluster, for its clock: IClusterSettingsService.setTimeFormat, 0 = 12 hour, 1 = 24 hour. */
    private static final String CLUSTER_DESC = "com.ts.lib.settings.cluster.IClusterSettingsService";
    private static final int SET_TIME_FORMAT = 7;
    private volatile IBinder adapterBinder;

    /** What BYD's own time format switch tells the cluster after writing the Android setting. Not yet run on a car. */
    void setClusterTimeFormat(boolean hour24) {
        IBinder a = adapterBinder;
        if (a == null) { Log.w(TAG, "cluster time format: no SettingsService yet"); return; }
        IBinder cluster = BinderCall.to(a, ADAPTER_DESC, ADAPTER_GET_SERVICE).label("getSettingsAdapterService(cluster)").writeString("cluster").readBinder();
        if (cluster == null) { Log.w(TAG, "cluster time format: no cluster service"); return; }
        Log.w(TAG, "cluster time format -> " + (hour24 ? 24 : 12) + ": " + BinderCall.to(cluster, CLUSTER_DESC, SET_TIME_FORMAT).label("cluster time format").writeInt(hour24 ? 1 : 0).readInt(-1));
    }

    private void attach(IBinder adapter) {
        adapterBinder = adapter;
        IBinder b = BinderCall.to(adapter, ADAPTER_DESC, ADAPTER_GET_SERVICE).label("getSettingsAdapterService(dms)").writeString("dms").readBinder();
        if (b == null) {
            Log.w(TAG, "getSettingsAdapterService(dms) returned null");
            return;
        }
        try { b.linkToDeath(death, 0); }
        catch (Throwable t) {
            Log.w(TAG, "subscribe failed: " + t);
            return;
        }
        if (!BinderCall.to(b, DMS_DESC, SUBSCRIBE).label("subscribe").writeBinder(callback).oneway()) return;
        synchronized (this) {
            // disconnect() may have run while we were attaching, or a second
            // onServiceConnected may have beaten us: drop this one quietly.
            if (closed || dms != null) {
                unsubscribe(b);
                return;
            }
            dms = b;
        }
        Log.w(TAG, "DMS service attached");
        listener.onConnected();
    }

    /** Ask for the current state; answers arrive through Listener.onSwitch.
     *  Non-short-circuit & on purpose: fire all three even if one fails. */
    boolean query() {
        return call(GET_SWITCH, null) & call(QUERY_FATIGUE, null) & call(QUERY_ATTENTION, null);
    }

    /** One of the two warnings alone, then ask for the switches again so the readings follow. */
    boolean setWarning(boolean fatigue, int v) {
        boolean ok = call(fatigue ? SET_FATIGUE : SET_ATTENTION, v);
        Log.w(TAG, (fatigue ? "setFatigue(" : "setAttention(") + v + ") ok=" + ok);
        query();
        return ok;
    }

    /** The master switch alone: the two warnings are their own settings. */
    boolean setAll(int v) {
        boolean ok = call(SET_SWITCH, v);
        Log.w(TAG, "setAll(" + v + ") ok=" + ok);
        return ok;
    }

    private boolean call(int code, Integer arg) {
        IBinder b = dms;
        if (b == null) return false;
        BinderCall c = BinderCall.to(b, DMS_DESC, code).label("transact " + code);
        if (arg != null) c.writeInt(arg);
        return c.sent();
    }
}
