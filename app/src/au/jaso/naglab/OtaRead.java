package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * #69: the battery temperature from the car's T-box side. Nothing the app reads through the
 * car adapter moves with the cell temperature (pama84 and syonius, 19 Dec). Another DiLink 5 app
 * reads the average battery temperature as getBatteryTemp(0) on the car's own update service
 * (com.ts.ota.otasdkmgr), which no probe of ours had touched.
 *
 * Reads only, for the car report: a fixed list of getters, never anything else on that
 * service. Binds without BIND_AUTO_CREATE, so it never starts the service, only talks to it
 * if it's already running, and unbinds straight after.
 */
final class OtaRead {
    private static final String TAG = "naglab";
    static final String PKG = "com.ts.ota.otasdkmgr";
    static final String ACTION = "android.Otasdk.OtaTsUpdateService";
    static final String DESC = "com.ts.ota.otasdkmgr.IOtaSdkManager";
    static final String STUB = "Lcom/ts/ota/otasdkmgr/IOtaSdkManager$Stub;";
    static final long WAIT_MS = 3_000;

    static final Object[][] READS = BatteryProbe.OTA_READS;

    private OtaRead() {
    }

    static String label(Object[] r) {
        return r[0] + "(" + (r[1] == null ? "" : r[1]) + ")";
    }

    /** Report lines. Not on the main thread. */
    static List<String> lines(Context c) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> codes;
        try {
            codes = DexConsts.read(new File(Codes.JAR), STUB);
        } catch (Throwable t) {
            out.add("no numbers for it (" + t.getClass().getSimpleName() + ")");
            return out;
        }
        final IBinder[] got = new IBinder[1];
        CountDownLatch done = new CountDownLatch(1);
        ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName n, IBinder b) {
                got[0] = b;
                done.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName n) {
            }
        };
        Context app = c.getApplicationContext();
        boolean bound = false;
        try {
            Intent i = new Intent(ACTION).setPackage(PKG);
            bound = app.bindService(i, 0, Executors.newSingleThreadExecutor(), conn);   // 0: never starts it
            if (!bound) {
                out.add("not reachable (bind refused or not on this car)");
                return out;
            }
            if (!done.await(WAIT_MS, TimeUnit.MILLISECONDS) || got[0] == null) {
                out.add("not running, left alone");
                return out;
            }
            for (Object[] r : READS) {
                Integer code = codes.get("TRANSACTION_" + r[0]);
                out.add(String.format(Locale.US, "%-34s %s", label(r),
                        code == null ? "not on this car" : show(call(got[0], code, (Integer) r[1]))));
            }
            // The 12 V battery: getBatteryVoltage gives whole volts only. This one gives a
            // decimal; whether it's the 12 V or the big battery isn't known until a car answers
            // (BYD's "power battery" often means the big one).
            Integer pv = codes.get("TRANSACTION_getBatteryPowerVoltage");
            out.add(String.format(Locale.US, "%-34s %s", "getBatteryPowerVoltage()",
                    pv == null ? "not on this car" : showD(callDouble(got[0], pv))));
        } catch (SecurityException e) {
            out.add("not allowed (" + e.getMessage() + ")");
        } catch (Throwable t) {
            out.add("failed (" + t.getClass().getSimpleName() + ")");
        } finally {
            if (bound) {
                try {
                    app.unbindService(conn);
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static final java.util.concurrent.Executor VOLTS_EXEC = Executors.newSingleThreadExecutor();
    private static volatile Integer voltsCode;
    private static volatile boolean voltsMissing;

    /**
     * The car's 12 V reading, whole volts (getBatteryVoltage(0)), or -1 if it can't be read.
     * Binds only if the service is already running and unbinds straight after. Can wait up
     * to WAIT_MS, so never on the main thread or the dash loop.
     */
    static int volts(Context c) {
        if (voltsMissing) return -1;
        if (voltsCode == null) {
            try {
                Integer code = DexConsts.read(new File(Codes.JAR), STUB).get("TRANSACTION_getBatteryVoltage");
                if (code == null) {
                    voltsMissing = true;
                    return -1;
                }
                voltsCode = code;
            } catch (Throwable t) {
                return -1;   // the library couldn't be read this time: try again next minute
            }
        }
        final IBinder[] got = new IBinder[1];
        CountDownLatch done = new CountDownLatch(1);
        ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName n, IBinder b) {
                got[0] = b;
                done.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName n) {
            }
        };
        Context app = c.getApplicationContext();
        boolean bound = false;
        try {
            bound = app.bindService(new Intent(ACTION).setPackage(PKG), 0, VOLTS_EXEC, conn);
            if (!bound || !done.await(WAIT_MS, TimeUnit.MILLISECONDS) || got[0] == null) return -1;
            int v = call(got[0], voltsCode, 0);
            return v == Integer.MIN_VALUE ? -1 : v;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (bound) {
                try {
                    app.unbindService(conn);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static String show(int v) {
        return v == Integer.MIN_VALUE ? "no answer" : String.valueOf(v);
    }

    static String showD(double v) {
        return Double.isNaN(v) ? "no answer" : String.format(Locale.US, "%.2f", v);
    }

    private static double callDouble(IBinder b, int code) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            if (!b.transact(code, d, r, 0)) return Double.NaN;
            r.readException();
            return r.readDouble();
        } catch (Exception e) {
            Log.w(TAG, "ota read " + code + " failed: " + e);
            return Double.NaN;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static int call(IBinder b, int code, Integer arg) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            if (arg != null) d.writeInt(arg);
            if (!b.transact(code, d, r, 0)) return Integer.MIN_VALUE;
            r.readException();
            return r.readInt();
        } catch (Exception e) {
            Log.w(TAG, "ota read " + code + " failed: " + e);
            return Integer.MIN_VALUE;
        } finally {
            d.recycle();
            r.recycle();
        }
    }
}
