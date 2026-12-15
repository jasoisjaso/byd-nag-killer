package com.chrisfriday.driverprofiles;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ts.car.dcm.common.data.ConnDevice;

/**
 * Raw-binder client for the car's device connection manager: which phones the car knows, which is
 * connected, and asking it to prefer / connect one (spec 9.12, "your phone").
 */
final class DcmClient {
    static final String TAG = DmsClient.TAG;
    private static final String DESC = "ts.car.dcm.common.aidl.IConnectionManagementService";
    private static final String PKG = "com.ts.car.dcm.dccontroller";
    private static final String CLS = "com.ts.car.dcm.dccontroller.connectionmanagerservice.CmService";
    private static final int SET_FAVORITE = 7, GET_FAVORITE = 8, IS_PROJECTION_SUPPORT = 9, GET_DEVICES = 13,
            GET_ONLINE = 14, GET_PRIORITY = 19, CONNECT_BT = 32, DISCONNECT_OTHERS = 34;
    private static final String STUB = "Lts/car/dcm/common/aidl/IConnectionManagementService$Stub;";
    /** The commands this class sends, by the car's name for them, with the number built in above. */
    private static final Object[][] USED = {{"setFavoritePhone", SET_FAVORITE}, {"isProjectionSupport", IS_PROJECTION_SUPPORT}, {"getDevices", GET_DEVICES},
            {"getOnlineDevices", GET_ONLINE}, {"connectBtDevice", CONNECT_BT}, {"disconnectOtherBtDevices", DISCONNECT_OTHERS}};
    /** The numbers the reads use: the built-in ones until {@link #useCarNumbers} finds this car's. */
    private int devicesCode = GET_DEVICES, onlineCode = GET_ONLINE, supportCode = IS_PROJECTION_SUPPORT;

    /** One phone the car knows about. */
    static final class Phone {
        final String devId, name, mac;
        final boolean online, favorite, paired;
        final int capability;
        /** The car lists wireless CarPlay (512) among what this phone can do. */
        final boolean wirelessCarPlay;
        Phone(String devId, String name, String mac, boolean online, boolean favorite, boolean paired, int capability, boolean wirelessCarPlay) {
            this.devId = devId; this.name = name == null ? "" : name; this.mac = mac;
            this.online = online; this.favorite = favorite; this.paired = paired; this.capability = capability; this.wirelessCarPlay = wirelessCarPlay;
        }
        String label() { return name.isEmpty() ? (mac == null ? devId : mac) : name; }
    }

    /** What happened, in words the person (and the log) can read. */
    static final class Outcome {
        final boolean ok;
        final String text;
        Outcome(boolean ok, String text) { this.ok = ok; this.text = text; }
    }

    private final Context ctx;
    private IBinder svc;
    private boolean bound;
    private final Object lock = new Object();
    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) { synchronized (lock) { svc = b; lock.notifyAll(); } }
        @Override public void onServiceDisconnected(ComponentName n) { synchronized (lock) { svc = null; } }
    };

    DcmClient(Context c) { ctx = c.getApplicationContext(); }

    /** Bind and wait. False if the service isn't there or refused us. */
    boolean connect(long timeoutMs) {
        synchronized (lock) {
            if (svc != null) return true;
            if (!bound) {
                Intent i = new Intent();
                i.setClassName(PKG, CLS);
                try {
                    bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
                } catch (RuntimeException e) {   // a SecurityException here is the car refusing a third-party app
                    Log.w(TAG, "dcm bind failed: " + e);
                    return false;
                }
                Log.w(TAG, "dcm bindService -> " + bound);
                if (!bound) return false;
            }
            long end = SystemClock.uptimeMillis() + timeoutMs;
            while (svc == null) {
                long left = end - SystemClock.uptimeMillis();
                if (left <= 0) break;
                try { lock.wait(left); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            return svc != null;
        }
    }

    void disconnect() {
        synchronized (lock) {
            if (bound) { try { ctx.unbindService(conn); } catch (RuntimeException ignored) { } }
            bound = false;
            svc = null;
        }
    }

    // ---- reads ----------------------------------------------------------------------------------

    /**
     * For the car probe: send the reads with the numbers in this car's own connection manager, and say where its numbers differ from the built-in ones
     * (the commands that change things still use the built-in numbers, so a difference matters).
     */
    String useCarNumbers() {
        Map<String, Integer> car = Codes.inPackage(ctx, PKG, STUB);
        if (car.isEmpty()) return "command numbers: couldn't read this car's, so the app's built-in ones are used";
        devicesCode = car.containsKey("getDevices") ? car.get("getDevices") : GET_DEVICES;
        onlineCode = car.containsKey("getOnlineDevices") ? car.get("getOnlineDevices") : GET_ONLINE;
        supportCode = car.containsKey("isProjectionSupport") ? car.get("isProjectionSupport") : IS_PROJECTION_SUPPORT;
        StringBuilder differ = new StringBuilder();
        for (Object[] u : USED) {
            Integer n = car.get((String) u[0]);
            if (!u[1].equals(n)) differ.append(differ.length() == 0 ? "" : ", ").append(u[0]).append(" (car ").append(n == null ? "has none" : n).append(", app ").append(u[1]).append(')');
        }
        return differ.length() == 0 ? "command numbers: read from this car, all " + USED.length + " the app uses match"
                : "command numbers: read from this car; DIFFERENT for " + differ + ". 'Your phone' would send the wrong command here";
    }

    /** For the car probe: every phone with the states that might follow it leaving the car. Null if the car didn't answer. */
    List<ProbePhones.Phone> snapshot() {
        Map<String, ConnDevice> all = bundle(devicesCode), online = all == null ? null : bundle(onlineCode);
        if (online == null) return null;
        List<ProbePhones.Phone> out = new ArrayList<>();
        for (Map.Entry<String, ConnDevice> e : all.entrySet()) {
            ConnDevice d = e.getValue();
            if (d == null || d.btAddr == null || d.btAddr.isEmpty()) continue;
            out.add(new ProbePhones.Phone(e.getKey(), d.btAddr, online.containsKey(e.getKey()), d.paired, d.favorite, d.connectedState,
                    d.connectedTypeState, d.activeCapabilityState, d.btProfileState));
        }
        return out;
    }

    /** Every phone the car lists (paired, online or not), connected ones flagged. Null if the car didn't answer. */
    List<Phone> phones() {
        Map<String, ConnDevice> all = bundle(devicesCode);
        if (all == null) return null;
        Map<String, ConnDevice> online = bundle(onlineCode);
        List<Phone> out = new ArrayList<>();
        for (Map.Entry<String, ConnDevice> e : all.entrySet()) {
            ConnDevice d = e.getValue();
            if (d == null || d.btAddr == null || d.btAddr.isEmpty()) continue;   // USB-only entries have no Bluetooth address
            out.add(new Phone(e.getKey(), d.friendlyName, d.btAddr, online != null && online.containsKey(e.getKey()), d.favorite, d.paired, d.capability,
                    (d.capability & 512) != 0 || (d.availableCapability & 512) != 0));
        }
        return out;
    }

    private Map<String, ConnDevice> bundle(int code) {
        return call(code).read(r -> {
            if (r.readInt() == 0) return null;
            Bundle b = Bundle.CREATOR.createFromParcel(r);
            b.setClassLoader(ConnDevice.class.getClassLoader());
            Map<String, ConnDevice> m = new LinkedHashMap<>();
            for (String k : b.keySet()) {
                Object o = b.get(k);
                if (o instanceof ConnDevice) m.put(k, (ConnDevice) o);
            }
            return m;
        }, null);
    }

    // ---- writes ---------------------------------------------------------------------------------

    /**
     * Make this phone the car's preferred one and ask the car to connect it; optionally drop other phones.
     * Looks the phone up by Bluetooth address (the profile stores that, the car's own id for it is internal).
     */
    Outcome preferPhone(String mac, boolean connect, boolean dropOthers) {
        if (!connect(4000)) return new Outcome(false, "the car's phone connection service didn't answer");
        List<Phone> all = phones();
        if (all == null) return new Outcome(false, "the car didn't list its phones");
        Phone p = null;
        for (Phone x : all) if (mac.equalsIgnoreCase(x.mac)) p = x;
        if (p == null) return new Outcome(false, "the car doesn't know that phone (not paired with the car?)");
        StringBuilder sb = new StringBuilder();
        boolean ok = true;
        boolean fav = callBool(SET_FAVORITE, p.devId, null);
        sb.append("favourite ").append(fav ? "set" : "refused");
        ok &= fav;
        if (connect && !p.online) {
            boolean c = callBool(CONNECT_BT, p.devId, p.mac);
            sb.append(", connect ").append(c ? "requested" : "refused");
            ok &= c;
        } else if (connect) sb.append(", already connected");
        if (dropOthers) {
            boolean o = callBool(DISCONNECT_OTHERS, p.devId, p.mac);
            sb.append(", other phones ").append(o ? "dropped" : "not dropped");
            ok &= o;
        }
        Log.w(TAG, "dcm preferPhone: " + sb);
        return new Outcome(ok, sb.toString());
    }

    private boolean callBool(int code, String a, String b) {
        BinderCall c = call(code).writeString(a);
        if (b != null) c.writeString(b);
        return c.readBoolean(false);
    }

    /** A call to the connection service; with no connection it fails like any other call. */
    private BinderCall call(int code) {
        IBinder s;
        synchronized (lock) { s = svc; }
        return BinderCall.to(s, DESC, code).label("dcm transact " + code);
    }

    // ---- probe ----------------------------------------------------------------------------------

    /**
     * READ-ONLY report on whether this route works from an installed app, for the car probe. Counts and flags only:
     * no addresses, no phone names (the probe file gets shared).
     */
    List<String> probe() {
        List<String> out = new ArrayList<>();
        packageNote(out);
        if (!connect(5000)) { out.add("bind CmService: REFUSED or not running (the route is closed, or ts-dcm-service isn't up)"); return out; }
        out.add("bind CmService: OK (an installed app can bind it)");
        out.add(useCarNumbers());
        BinderCall support = call(supportCode).quiet().writeInt(1);
        boolean carPlay = support.readBoolean(false);
        out.add(support.thrown() == null && !support.refused() ? "isProjectionSupport(CarPlay): " + carPlay
                : "isProjectionSupport: " + (support.refused() ? "the service did not know the call" : support.thrown()));
        Map<String, ConnDevice> all = bundle(devicesCode), online = bundle(onlineCode);
        if (all == null) { out.add("getDevices: no usable reply (transaction numbers or parcel layout differ on this build)"); return out; }
        int bt = 0, paired = 0, fav = 0, cp = 0;
        for (ConnDevice c : all.values()) {
            if (c.btAddr != null && !c.btAddr.isEmpty()) bt++;
            if (c.paired) paired++;
            if (c.favorite) fav++;
            if ((c.capability & 512) != 0 || (c.availableCapability & 512) != 0) cp++;
        }
        out.add("getDevices: " + all.size() + " device(s), " + bt + " with a Bluetooth address, " + paired + " paired, "
                + cp + " wireless-CarPlay capable, " + fav + " favourite");
        out.add("getOnlineDevices: " + (online == null ? "no usable reply" : online.size() + " connected now"));
        List<Phone> ph = phones();
        out.add("phones usable for 'your phone': " + (ph == null ? 0 : ph.size()));
        return out;
    }

    private void packageNote(List<String> out) {
        try {
            android.content.pm.PackageInfo p = ctx.getPackageManager().getPackageInfo(PKG, 0);
            out.add("ts-dcm-service installed: " + p.versionName + " (" + p.getLongVersionCode() + ")");
        } catch (Exception e) {
            out.add("ts-dcm-service installed: NO (" + PKG + " not found)");
        }
    }
}
