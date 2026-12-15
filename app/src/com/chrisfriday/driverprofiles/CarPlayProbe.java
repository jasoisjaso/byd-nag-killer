package com.chrisfriday.driverprofiles;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * The car's CarPlay service, for the car probe and the check panel (SPEC 9.12): can an installed app reach it, which phone does it say is on
 * wireless CarPlay, and (only from the check panel, {@link #connectWireless}) move CarPlay to another phone. The probe reads only. Both commands take
 * their number from the car's own CarPlay app, and with no number nothing is called: numbers move between builds, and a wrong one could be a command
 * that changes something. Everything here blocks: call it off the main thread.
 */
final class CarPlayProbe {
    private static final String PKG = "com.ts.carplay", CLS = "com.ts.carplay.CarPlayService", DESC = "com.ts.carplay.common.aidl.ICarPlayService";
    private static final String STUB = "Lcom/ts/carplay/common/aidl/ICarPlayService$Stub;", ACTIVE = "getActivedWirelessDevice", CONNECT = "connectCarPlay", DISCONNECT = "disconnectCarPlay";   // the car's spelling
    private static final String PERMISSION = "car.permission.CARPLAY_DEVICE_LIST";

    /** The service's answer: {@code mac} is null when no phone is on wireless CarPlay. */
    static final class Active {
        final boolean answered;
        final String mac;
        private Active(boolean answered, String mac) { this.answered = answered; this.mac = mac; }
    }

    private final Context app;
    private final Object lock = new Object();
    private IBinder svc;
    private boolean bound;
    private Integer activeCode, connectCode, disconnectCode;
    private String failure;
    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) { synchronized (lock) { svc = b; lock.notifyAll(); } }
        @Override public void onServiceDisconnected(ComponentName n) { synchronized (lock) { svc = null; } }
    };

    CarPlayProbe(Context c) { app = c.getApplicationContext(); }

    /** Read the command number, bind and wait. False if the service isn't there or refused us. */
    boolean connect(long timeoutMs) {
        java.util.Map<String, Integer> numbers = Codes.inPackage(app, PKG, STUB);
        activeCode = numbers.get(ACTIVE);
        connectCode = numbers.get(CONNECT);
        disconnectCode = numbers.get(DISCONNECT);
        synchronized (lock) {
            if (!bound) {
                try {
                    bound = app.bindService(new Intent().setClassName(PKG, CLS), conn, Context.BIND_AUTO_CREATE);
                } catch (RuntimeException e) {
                    Log.w(DmsClient.TAG, "carplay bind failed: " + e);
                }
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
            if (bound) { try { app.unbindService(conn); } catch (RuntimeException ignored) { } }
            bound = false;
            svc = null;
        }
    }

    /** Which phone is on wireless CarPlay. Not answered when there is no connection, no command number, or the service refused. */
    Active activeWireless() {
        IBinder s;
        synchronized (lock) { s = svc; }
        if (s == null || activeCode == null) return new Active(false, null);
        BinderCall call = BinderCall.to(s, DESC, activeCode).quiet();
        Active a = call.read(r -> {
            if (r.readInt() == 0) return new Active(true, null);
            r.readString();                              // the phone's name: not wanted
            r.readString();                              // its USB serial number: not wanted
            return new Active(true, r.readString());     // its Bluetooth address, only ever turned into "phone n"
        }, new Active(false, null));
        failure = a.answered ? null : call.refused() ? "the service did not know the command"
                : call.thrown() == null ? "no answer" : call.thrown().getClass().getSimpleName();
        return a;
    }

    boolean connectWireless(String devId) {
        IBinder s;
        synchronized (lock) { s = svc; }
        if (s == null || connectCode == null || devId == null) return false;
        BinderCall call = BinderCall.to(s, DESC, connectCode).label("carplay connect").writeInt(1).writeString(devId).writeInt(1).writeInt(3);
        boolean sent = call.sent();
        failure = sent ? null : call.refused() ? "the service did not know the command" : call.thrown() == null ? "no answer" : call.thrown().getClass().getSimpleName();
        return sent;
    }

    /**
     * Let go of the phone that is on wireless CarPlay, by the connection manager's id for it. Needed before CarPlay is asked to move to another phone:
     * the car's CarPlay service keeps one device, and asking for a second overwrites it, so its own disconnect of the first finds nothing ("is not my
     * memory", read from the car's log 2026-12-09) and the move fails with nobody on CarPlay. False when there is no connection or number, or the call failed.
     */
    boolean disconnectWireless(String devId) {
        IBinder s;
        synchronized (lock) { s = svc; }
        if (s == null || disconnectCode == null || devId == null) { failure = "no disconnect command"; return false; }
        BinderCall call = BinderCall.to(s, DESC, disconnectCode).label("carplay disconnect").writeString(devId);
        boolean sent = call.sent();
        failure = sent ? null : call.refused() ? "the service did not know the command" : call.thrown() == null ? "no answer" : call.thrown().getClass().getSimpleName();
        return sent;
    }

    /** Why the last call did not go through, or null. */
    String failure() { return failure; }

    /** The report's lines. Connects, asks once and disconnects; the phone is named only as {@code phones} numbers it. */
    List<String> report(ProbePhones phones) {
        List<String> out = new ArrayList<>();
        try {
            android.content.pm.PackageInfo p = app.getPackageManager().getPackageInfo(PKG, 0);
            out.add("CarPlay service installed: " + p.versionName + " (" + p.getLongVersionCode() + ")");
        } catch (Exception e) {
            out.add("CarPlay service installed: NO (" + PKG + " not found)");
            return out;
        }
        out.add("permission " + PERMISSION + ": " + (app.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED ? "granted" : "NOT granted"));
        try {
            if (!connect(5000)) { out.add("bind CarPlayService: REFUSED or not running"); return out; }
            out.add("bind CarPlayService: OK (an installed app can bind it)");
            if (activeCode == null) { out.add("phone on wireless CarPlay: NOT ASKED (couldn't read the command number from this car's CarPlay app)"); return out; }
            Active a = activeWireless();
            out.add("phone on wireless CarPlay now (command " + activeCode + ", read from this car): " + (a.answered ? phones.name(a.mac) : "no answer: " + failure));
        } finally {
            disconnect();
        }
        return out;
    }
}
