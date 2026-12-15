package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.os.SystemClock;

import com.chrisfriday.driverprofiles.profiles.CarPlayCheck;
import com.chrisfriday.driverprofiles.profiles.CarPlayMove;
import com.chrisfriday.driverprofiles.profiles.CarPlaySwitch;

import java.util.ArrayList;
import java.util.List;

/** The car's connection manager and CarPlay service, as {@link CarPlayMove} (and so the profile load and the check panel) uses them. Blocks: call it off the main thread. */
final class CarPlayLink implements CarPlayCheck.Car {
    /** Asked between waits: true once whoever holds the link wants it to stop (the check panel closing). */
    interface Stop { boolean now(); }
    private Stop stop = () -> false;
    void stopWhen(Stop s) { stop = s; }

    private final DcmClient dcm;
    private final CarPlayProbe carPlay;
    private boolean up;
    private CarPlayProbe.Active active = null;

    private final Context ctx;

    CarPlayLink(Context c) {
        ctx = c.getApplicationContext();
        dcm = new DcmClient(c);
        carPlay = new CarPlayProbe(c);
    }

    /** Bind both. False, with the reason in {@link #why}, when either is not there or refused us. */
    boolean open() {
        if (!dcm.connect(5000)) { why = "the car's phone service did not answer"; return false; }
        if (!carPlay.connect(5000)) { why = "the car's CarPlay service did not answer"; return false; }
        up = true;
        return true;
    }

    String why = "";

    /** As {@link #open}, saying which of the two services was not there. */
    @Override public Open connect() {
        if (open()) return Open.UP;
        return why.contains("CarPlay") ? Open.NO_CARPLAY : Open.NO_PHONE_SERVICE;
    }

    @Override public void close() {
        dcm.disconnect();
        carPlay.disconnect();
        up = false;
    }

    /** The phones the car lists, as the rules take them; null when it did not answer. */
    static List<CarPlaySwitch.Phone> phones(DcmClient dcm) {
        List<DcmClient.Phone> all = dcm.phones();
        if (all == null) return null;
        List<CarPlaySwitch.Phone> out = new ArrayList<>();
        for (DcmClient.Phone p : all) out.add(new CarPlaySwitch.Phone(p.devId, p.mac, p.label(), p.online, p.wirelessCarPlay));
        return out;
    }

    @Override public List<CarPlaySwitch.Phone> phones() { return up ? phones(dcm) : null; }

    @Override public boolean activeKnown() { active = up ? carPlay.activeWireless() : null; return active != null && active.answered; }

    @Override public String activeMac() { return active == null ? null : active.mac; }

    @Override public boolean send(CarPlaySwitch.Phone phone) { return up && CarPlayMove.letGoAndConnect(this, phone, "load") == null; }

    @Override public boolean letGo(CarPlaySwitch.Phone phone) { return carPlay.disconnectWireless(phone.id); }

    @Override public boolean connect(CarPlaySwitch.Phone phone) { return carPlay.connectWireless(phone.id); }

    @Override public String failure() { return carPlay.failure(); }

    @Override public void log(String line) { CarPlayLog.write(ctx, line); }

    @Override public boolean sleep(long ms) { SystemClock.sleep(ms); return !Thread.currentThread().isInterrupted() && !stop.now(); }

    CarPlayProbe carPlay() { return carPlay; }
    DcmClient dcm() { return dcm; }
}
