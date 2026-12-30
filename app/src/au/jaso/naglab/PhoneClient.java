package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ts.car.dcm.common.data.ConnDevice;

/**
 * The car's own phone connection service (issue #50): which phones it knows, and asking it to
 * prefer and connect one. Found and first used by @chrisfriday in Driver Profiles (discussion
 * #58, MIT); this is a smaller copy of his DcmClient.
 *
 * Command numbers are read from the car's phone service itself; if any of the ones used here
 * can't be found, nothing is sent (a wrong number is a different command). Blocking: call it off
 * the main thread.
 */
final class PhoneClient implements PhoneFollow.Car {
    private static final String TAG = DmsClient.TAG;
    private static final String DESC = "ts.car.dcm.common.aidl.IConnectionManagementService";
    static final String PKG = "com.ts.car.dcm.dccontroller";
    private static final String CLS = "com.ts.car.dcm.dccontroller.connectionmanagerservice.CmService";
    private static final String STUB = "Lts/car/dcm/common/aidl/IConnectionManagementService$Stub;";
    static final String[] USED = {"getDevices", "getOnlineDevices", "setFavoritePhone", "connectBtProfile",
            "disconnectProjection"};

    private final Context ctx;
    private final Object lock = new Object();
    private IBinder svc;
    private boolean bound;
    /** Read once per app run: parsing the service's .apk takes a moment. */
    private static Map<String, Integer> codes;
    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            synchronized (lock) {
                svc = b;
                lock.notifyAll();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            synchronized (lock) {
                svc = null;
            }
        }
    };

    PhoneClient(Context c) {
        ctx = c.getApplicationContext();
    }

    /** Null when every command is there, else what's missing (for the log and car report). */
    @Override
    public String missing() {
        synchronized (PhoneClient.class) {
            if (codes == null || codes.isEmpty()) codes = Codes.inPackage(ctx, PKG, STUB);
        }
        if (codes.isEmpty()) return "couldn't read the phone service's command numbers";
        StringBuilder sb = new StringBuilder();
        for (String u : USED) if (!codes.containsKey(u)) sb.append(sb.length() == 0 ? "" : ", ").append(u);
        return sb.length() == 0 ? null : "not on this car: " + sb;
    }

    boolean connect(long timeoutMs) {
        synchronized (lock) {
            if (svc != null) return true;
            if (!bound) {
                Intent i = new Intent();
                i.setClassName(PKG, CLS);
                try {
                    bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
                } catch (RuntimeException e) {
                    Log.w(TAG, "phone service bind failed: " + e);
                    return false;
                }
                if (!bound) return false;
            }
            long end = SystemClock.uptimeMillis() + timeoutMs;
            while (svc == null) {
                long left = end - SystemClock.uptimeMillis();
                if (left <= 0) break;
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return svc != null;
        }
    }

    @Override
    public void disconnect() {
        synchronized (lock) {
            if (bound) {
                try {
                    ctx.unbindService(conn);
                } catch (RuntimeException ignored) {
                }
            }
            bound = false;
            svc = null;
        }
    }

    /** Car-side id per phone, kept from the last phones() (the write calls need it). */
    private final Map<String, String> ids = new java.util.HashMap<>();
    private boolean onlineKnown;

    @Override
    public boolean onlineKnown() {
        return onlineKnown;
    }

    /** Phones with a Bluetooth address, null if the car didn't answer. */
    @Override
    public List<PhonePlan.Phone> phones() {
        if (missing() != null || !connect(4000)) return null;
        Map<String, ConnDevice> all = bundle(codes.get("getDevices"));
        if (all == null) return null;
        Map<String, ConnDevice> online = bundle(codes.get("getOnlineDevices"));
        onlineKnown = online != null;
        List<PhonePlan.Phone> out = new ArrayList<>();
        ids.clear();
        for (Map.Entry<String, ConnDevice> e : all.entrySet()) {
            ConnDevice d = e.getValue();
            if (d == null || d.btAddr == null || d.btAddr.isEmpty()) continue;   // USB-only entries
            ids.put(d.btAddr.toUpperCase(java.util.Locale.ROOT), e.getKey());
            out.add(new PhonePlan.Phone(d.btAddr, d.friendlyName, online != null && online.containsKey(e.getKey()), d.favorite,
                    runs(d, PhonePlan.AIR_CARPLAY) ? PhonePlan.AIR_CARPLAY : runs(d, PhonePlan.AIR_ANDROID) ? PhonePlan.AIR_ANDROID : 0,
                    isOn(d, PhonePlan.AIR_CARPLAY) || isOn(d, PhonePlan.AIR_ANDROID),
                    runs(d, CABLE_CARPLAY) || runs(d, CABLE_ANDROID), d.wirelessCarPlayAt > 0,
                    d.wirelessAndroidAutoAt > 0));
        }
        return out;
    }

    private static final int CABLE_CARPLAY = 64, CABLE_ANDROID = 128;

    /** On its way up (3), on (4) or on its way down (2): the car keeps a state per kind. */
    private static boolean runs(ConnDevice d, int kind) {
        Object s = ((Map<?, ?>) d.activeCapabilityState).get(kind);
        return s instanceof Integer && (Integer) s >= 2 && (Integer) s <= 4;
    }

    /** Only 4 is on: BYD's Android Auto service (AutoConnectManager) goes by that too. */
    private static boolean isOn(ConnDevice d, int kind) {
        return Integer.valueOf(4).equals(((Map<?, ?>) d.activeCapabilityState).get(kind));
    }

    private String id(PhonePlan.Phone p) {
        return ids.get(p.mac.toUpperCase(java.util.Locale.ROOT));
    }

    @Override
    public boolean knows(PhonePlan.Phone p) {
        return id(p) != null;
    }

    @Override
    public PhoneFollow.Reply setFavorite(PhonePlan.Phone p) {
        return call(codes.get("setFavoritePhone"), id(p));
    }

    /** The car's numbers: hands-free profile, and "the user disconnected it",
     *  as a tap in the car's own phone list sends it. */
    private static final int HANDS_FREE = 1, USER_DISCONNECT = 3;

    /** connectBtDevice is an empty command on this car (always 0): the hands-free profile is what
     *  brings a phone on. */
    @Override
    public PhoneFollow.Reply connect(PhonePlan.Phone p) {
        return call(codes.get("connectBtProfile"), id(p), p.mac, HANDS_FREE);
    }

    @Override
    public PhoneFollow.Reply letGo(PhonePlan.Phone p) {
        return call(codes.get("disconnectProjection"), id(p), p.air, USER_DISCONNECT);
    }

    @Override
    public PhoneFollow.Reply carPlay(PhonePlan.Phone p) {
        return new CarPlayClient(ctx).connect(id(p));
    }

    @Override
    public PhoneFollow.Reply androidAuto(PhonePlan.Phone p) {
        return new AndroidAutoClient(ctx).connect(id(p));
    }

    /** Done = the service answered a non-zero int; raw says exactly what happened instead. */
    private PhoneFollow.Reply call(int code, Object... args) {
        IBinder s;
        synchronized (lock) {
            s = svc;
        }
        if (s == null) return new PhoneFollow.Reply(false, "no service");
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            for (Object a : args) {
                if (a instanceof Integer) d.writeInt((Integer) a);
                else d.writeString((String) a);
            }
            if (!s.transact(code, d, r, 0)) return new PhoneFollow.Reply(false, "transact false");
            r.readException();
            int v = r.readInt();
            return new PhoneFollow.Reply(v != 0, String.valueOf(v));
        } catch (Exception e) {
            Log.w(TAG, "phone service " + code + ": " + e);
            // the car's message may quote the address: this line ends up in the car report
            return new PhoneFollow.Reply(false, "threw " + String.valueOf(e)
                    .replaceAll("(?:[0-9A-Fa-f]{2}[:_-]){5}[0-9A-Fa-f]{2}", "(address)"));
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private Map<String, ConnDevice> bundle(int code) {
        IBinder s;
        synchronized (lock) {
            s = svc;
        }
        if (s == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(DESC);
            if (!s.transact(code, d, r, 0)) return null;
            r.readException();
            if (r.readInt() == 0) return null;
            Bundle b = Bundle.CREATOR.createFromParcel(r);
            b.setClassLoader(ConnDevice.class.getClassLoader());
            Map<String, ConnDevice> m = new java.util.LinkedHashMap<>();
            for (String k : b.keySet()) {
                Object o = b.get(k);
                if (o instanceof ConnDevice) m.put(k, (ConnDevice) o);
            }
            return m;
        } catch (Exception e) {
            Log.w(TAG, "phone service list " + code + ": " + e);
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }
}
