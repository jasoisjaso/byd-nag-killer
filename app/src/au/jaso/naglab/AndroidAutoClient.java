package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * One command to the car's Android Auto service (#50): wireless Android Auto on this phone, the
 * same idea as CarPlayClient. The service and its command were read from the car's own app; no car
 * has been seen taking it from here yet. The command number is read from that app too; without it
 * nothing is sent. Blocking: off the main thread.
 */
final class AndroidAutoClient {
    private static final String PKG = "com.ts.androidauto.projectionservice", CLS = PKG + ".AndroidAutoService",
            DESC = "com.ts.androidauto.sdk.aidl.IAndroidAutoService",
            STUB = "Lcom/ts/androidauto/sdk/aidl/IAndroidAutoService$Stub;";
    /** By the user, as a tap in the car's phone list is: the car turns an automatic request down
     *  while another phone still has the screen, and with this one it turns the other phone's
     *  automatic return down instead. */
    private static final int BY_USER = 1;
    private static Integer code;

    private final Context ctx;
    private volatile IBinder svc;

    AndroidAutoClient(Context c) {
        ctx = c.getApplicationContext();
    }

    PhoneFollow.Reply connect(String devId) {
        if (devId == null) return new PhoneFollow.Reply(false, "lost the car's id");
        synchronized (AndroidAutoClient.class) {
            if (code == null) {
                Map<String, Integer> all = Codes.inPackage(ctx, PKG, STUB);
                code = all.get("connectAndroidAuto");
            }
        }
        if (code == null) return new PhoneFollow.Reply(false, "no command number");
        final CountDownLatch up = new CountDownLatch(1);
        ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName n, IBinder b) {
                svc = b;
                up.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName n) {
                svc = null;
            }
        };
        boolean bound = false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            bound = ctx.bindService(new Intent().setClassName(PKG, CLS), conn, Context.BIND_AUTO_CREATE);
            if (!bound || !up.await(4, TimeUnit.SECONDS) || svc == null) return new PhoneFollow.Reply(false, "no service");
            d.writeInterfaceToken(DESC);
            d.writeString(devId);
            d.writeInt(BY_USER);
            if (!svc.transact(code, d, r, 0)) return new PhoneFollow.Reply(false, "transact false");
            r.readException();
            return new PhoneFollow.Reply(true, "sent");   // the car gives no answer to this one
        } catch (Exception e) {
            Log.w(DmsClient.TAG, "android auto service: " + e.getClass().getName());
            return new PhoneFollow.Reply(false, "threw " + e.getClass().getName());
        } finally {
            d.recycle();
            r.recycle();
            try {
                if (bound) ctx.unbindService(conn);
            } catch (RuntimeException ignored) {
            }
        }
    }
}
