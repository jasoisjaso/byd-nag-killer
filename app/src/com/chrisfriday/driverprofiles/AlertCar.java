package com.chrisfriday.driverprofiles;

import android.content.Context;

import com.chrisfriday.driverprofiles.profiles.AlertTick;
import com.chrisfriday.driverprofiles.profiles.AlertWire;
import com.chrisfriday.driverprofiles.profiles.Alerts;

/** AlertTick's car, for real: the adapter service (AdasClient) for the Alerts and seat fans, and driver monitoring's service (DmsClient). */
final class AlertCar implements AlertTick.Car {
    private final Context app;
    private final AdasClient adas;
    private final DmsClient dms;
    private final CarLink link;

    AlertCar(Context app, AdasClient adas, DmsClient dms, CarLink link) {
        this.app = app;
        this.adas = adas;
        this.dms = dms;
        this.link = link;
    }

    @Override public boolean ready() { return adas.isReady(); }

    @Override public void connect() { adas.connect(); }

    @Override public void read(Alerts.Readings r) { AlertWire.read(m -> adas.assistCall(m, null), r); }

    @Override public void readCarState() {
        CarReading r = link.readNow();
        if (r != null) Cars.onCarReading(app, r);   // a change since the last reading becomes a car event (gear, power, unlock)
    }

    @Override public int powerRaw() { return adas.powerRaw(); }

    @Override public int seatFan(boolean driver) { return adas.seatFan(driver); }

    @Override public int setSeatFan(boolean driver, int level) { return adas.setSeatFan(driver, level); }

    @Override public int write(AlertTick.Line line, int value) { return adas.assistCall(AlertWire.setter(line), value); }

    @Override public boolean dmsReady() { return dms.isReady(); }

    @Override public boolean setDms(int value) { return dms.setAll(value); }

    @Override public void connectDms() { dms.connect(); }

    @Override public void queryDms() { dms.query(); }
}
