package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * The car's cluster service (com.ts.appservice.cluster), which carries what the head unit and
 * the dash say to each other about navigation. The app sends it one thing: the size of the
 * dash's navigation display, with the message the car's own Instrument settings page sends when
 * the driver picks a size there (BYDAutoInstrumentDevice.setInsNaviDisplayMode ->
 * IClusterCommService.sendCommand(16, Live.navMessage)). Live on the dash needs that display at
 * Full, so the app asks for it when the owner switches Live on the dash on (NagService.navTo).
 *
 * The command is sent one way: the service doesn't answer. What the dash made of it is read
 * back from Settings.Global (Live.NAV_MODE_KEY), which the same service keeps. The command
 * number is looked up by name in the car's own library (Codes.cluster); a car that isn't the
 * Sealion 7 family, or whose library has no such command, is sent nothing.
 */
final class ClusterClient {
    private static final String TAG = DmsClient.TAG;
    private static final String DESC = "com.ts.lib.cluster.common.IClusterCommService";
    private static final String SERVICE = "com.ts.appservice.cluster/.service.ClusterCoreService";
    /** The service's own number for "about navigation" (its other commands are music and calls). */
    private static final int CMD_NAVI = 16;

    private final Context ctx;
    private volatile IBinder service;
    private boolean bound;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            service = b;
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            service = null;
        }
    };

    ClusterClient(Context c) {
        ctx = c.getApplicationContext();
    }

    boolean isReady() {
        return service != null;
    }

    /** Can this car be asked at all? Its library has the command and the app may change things. */
    static boolean able() {
        Codes c = Codes.get();
        return c.code(c.cluster, "sendCommand") > 0;
    }

    synchronized void connect() {
        if (bound) return;
        Intent i = new Intent();
        i.setComponent(ComponentName.unflattenFromString(SERVICE));
        try {
            bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) {
            Log.w(TAG, "cluster bind failed: " + e);
            bound = false;
        }
        Log.w(TAG, "cluster bindService -> " + bound);
    }

    synchronized void disconnect() {
        service = null;
        if (!bound) return;
        try {
            ctx.unbindService(conn);
        } catch (RuntimeException ignored) {
        }
        bound = false;
    }

    /** Asks the dash for a navigation display size (Live.NAV_*). False when nothing was sent. */
    boolean navMode(int mode) {
        IBinder b = service;
        Codes c = Codes.get();
        int code = c.code(c.cluster, "sendCommand");
        if (b == null || code <= 0 || mode < Live.NAV_OFF || mode > Live.NAV_FULL) return false;
        Bundle msg = new Bundle();
        int[] v = Live.navMessage(mode);
        for (int i = 0; i < v.length; i++) msg.putInt(Live.NAV_MESSAGE_KEYS[i], v[i]);
        Parcel d = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            d.writeInt(CMD_NAVI);
            d.writeInt(1);
            msg.writeToParcel(d, 0);
            return b.transact(code, d, null, IBinder.FLAG_ONEWAY);
        } catch (Exception e) {
            Log.w(TAG, "cluster sendCommand(" + code + ") failed: " + e);
            return false;
        } finally {
            d.recycle();
        }
    }
}
