package com.chrisfriday.driverprofiles;

import android.content.Context;

import com.chrisfriday.driverprofiles.profiles.Phones;

import java.util.ArrayList;
import java.util.List;

/** Phones' sources for real: the car's connection manager (DcmClient), and the phones paired with this device. Both block: call off the main thread. */
final class PhoneSource implements Phones.Source {
    private final Context app;

    PhoneSource(Context app) { this.app = app; }

    @Override public List<Phones.Known> car() {
        DcmClient dcm = new DcmClient(app);
        try {
            List<DcmClient.Phone> ph = dcm.connect(4000) ? dcm.phones() : null;
            if (ph == null) return null;
            List<Phones.Known> out = new ArrayList<>();
            for (DcmClient.Phone x : ph) out.add(new Phones.Known(x.mac, x.name, x.online, x.paired));
            return out;
        } finally { dcm.disconnect(); }
    }

    @Override public List<Phones.Known> paired() {
        List<Phones.Known> out = new ArrayList<>();
        try {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (a != null && a.isEnabled()) for (android.bluetooth.BluetoothDevice d : a.getBondedDevices()) out.add(new Phones.Known(d.getAddress(), d.getName(), false, true));
        } catch (SecurityException ignored) { }
        return out;
    }
}
