package com.chrisfriday.driverprofiles;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

/**
 * Feeds real Bluetooth phone connections into driver detection (spec 8.1, source 2): live
 * connect/disconnect events, plus the phones already connected when our process starts (the phone
 * usually joins the car before the app is revived). Works on any car.
 */
final class BtWatcher extends BroadcastReceiver {
    private BtWatcher() {}

    static void start(final Context app) {
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        app.registerReceiver(new BtWatcher(), f);
        seed(app);
    }

    @Override public void onReceive(Context c, Intent i) {
        BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (d == null) return;
        report(c, BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction()), d);
    }

    private static void report(Context c, boolean connected, BluetoothDevice d) {
        String name = null;
        try { name = d.getName(); } catch (SecurityException ignored) { }
        Log.i(Cars.TAG, "bluetooth " + (connected ? "connected " : "disconnected ") + d.getAddress());
        CarProbe.heardBluetooth(connected);
        Cars.startup(c).onBluetooth(connected, name == null ? "" : name, d.getAddress());
    }

    /** Phones that are already connected (audio or hands-free) when we start. */
    private static void seed(final Context c) {
        final BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) return;
        for (int profile : new int[]{BluetoothProfile.A2DP, BluetoothProfile.HEADSET}) {
            try {
                a.getProfileProxy(c, new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                        try { for (BluetoothDevice d : proxy.getConnectedDevices()) report(c, true, d); }
                        catch (SecurityException ignored) { }
                        a.closeProfileProxy(p, proxy);
                    }
                    @Override public void onServiceDisconnected(int p) { }
                }, profile);
            } catch (RuntimeException e) {
                Log.w(Cars.TAG, "bluetooth seed: " + e);
            }
        }
    }
}
