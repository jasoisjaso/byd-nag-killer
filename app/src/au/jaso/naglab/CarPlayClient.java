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
 * One command to the car's CarPlay service (#50): wireless CarPlay on this phone. That a car app
 * may ask, and how, is from @chrisfriday's Driver Profiles (MIT). The command number is read from
 * the car's own CarPlay app; without it nothing is sent. Blocking: off the main thread.
 */
final class CarPlayClient {
    private static final String PKG = "com.ts.carplay", CLS = "com.ts.carplay.CarPlayService",
            DESC = "com.ts.carplay.common.aidl.ICarPlayService",
            STUB = "Lcom/ts/carplay/common/aidl/ICarPlayService$Stub;";
    /** ConnectRequest: by the user, over the air. */
    private static final int BY_USER = 1, WIRELESS = 3;
    private static Integer code;

    private final Context ctx;
    private volatile IBinder svc;

    CarPlayClient(Context c) {
        ctx = c.getApplicationContext();
    }

    PhoneFollow.Reply connect(String devId) {
        if (devId == null) return new PhoneFollow.Reply(false, "lost the car's id");
        synchronized (CarPlayClient.class) {
            if (code == null) {
                Map<String, Integer> all = Codes.inPackage(ctx, PKG, STUB);
                code = all.get("connectCarPlay");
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
            d.writeInt(1);          // a request follows
            d.writeString(devId);
            d.writeInt(BY_USER);
            d.writeInt(WIRELESS);
            if (!svc.transact(code, d, r, 0)) return new PhoneFollow.Reply(false, "transact false");
            r.readException();
            return new PhoneFollow.Reply(true, "sent");   // the car gives no answer to this one
        } catch (Exception e) {
            Log.w(DmsClient.TAG, "carplay service: " + e.getClass().getName());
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
