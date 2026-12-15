package com.chrisfriday.driverprofiles.profiles;

import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * One poll of the car for the Alerts and the seat fans, and what follows from it. It reads the raw numbers, keeps
 * them in {@link AlertState}, asks {@link DriveStart} what the loaded Profile wants applied now (or applied again,
 * inside the Settle window), sends those writes, and reads back a moment later. Behind {@link #tick()}, the callers
 * never see which write each Alert needs or how long to wait before reading it back.
 *
 * The car is behind the {@link Car} port: AdasClient and DmsClient in the app, a scripted car in the tests. Pure Java.
 * Call everything on one thread (the service's handler thread); the scheduler brings the read-backs back to it.
 */
public final class AlertTick {

    /** The car's alert lines that have a write of their own. The speed-limit chime is two lines, TONE and SLW. */
    public enum Line { LANE, TONE, SLW, CPD, FCTB, ELKA, AEB }

    /** The power level the car reports when it is on. */
    public static final int POWER_ON_RAW = 3;
    /** How long after a write, and after a seat fan write, the car is read again. */
    static final long READ_BACK_MS = 1_500, SEAT_READ_BACK_MS = 2_500;

    /** What this module needs of the car. */
    public interface Car {
        boolean ready();
        void connect();
        /** Fill in every raw number for the Alerts. */
        void read(Alerts.Readings into);
        /** The car's gear, power and lock reading, taken for the app's car events (gear, power, unlock). */
        void readCarState();
        /** The power level as the car reports it, or Integer.MIN_VALUE when it did not answer. */
        int powerRaw();
        int seatFan(boolean driver);
        int setSeatFan(boolean driver, int level);
        /** Send one write; the answer is the car's reply, only logged. */
        int write(Line line, int value);
        /** Driver monitoring goes through its own service. */
        boolean dmsReady();
        boolean setDms(int value);
        /** Driver monitoring's service is not bound yet: bind it (the write that found it unready waits for dmsConnected). */
        void connectDms();
        /** Ask driver monitoring's service for its switches now. */
        void queryDms();
    }

    private final Car car;
    private final DriveStart driveStart;
    private final AlertState state;
    private final AlertSwitch alertSwitch;
    private final Supplier<Profile> active;
    private final Scheduler scheduler;
    private final Consumer<String> log;
    private final LongSupplier wall;

    private volatile int fixCount;
    private volatile long lastFixWall;

    /**
     * @param alertSwitch switches an Alert off when the car has put it back
     * @param scheduler a monotonic clock: DriveStart's Settle window is measured on it
     * @param active the loaded driver's Profile, or null
     * @param wall wall-clock time, only for {@link #lastFixWall()}
     */
    public AlertTick(Car car, DriveStart driveStart, AlertState state, AlertSwitch alertSwitch, Supplier<Profile> active,
                     Scheduler scheduler, Consumer<String> log, LongSupplier wall) {
        this.car = car;
        this.driveStart = driveStart;
        this.state = state;
        this.alertSwitch = alertSwitch;
        this.active = active;
        this.scheduler = scheduler;
        this.log = log;
        this.wall = wall;
    }

    /** Alerts switched off again because the car had put them back, since the app started. */
    public int fixCount() { return fixCount; }

    public long lastFixWall() { return lastFixWall; }

    /** A switch-off the app sent for an Alert the car had on. */
    public void noteFix() {
        fixCount++;
        lastFixWall = wall.getAsLong();
    }

    /**
     * Read everything a poll reads from the car, and nothing more: no write, so none of the Profile's switch-offs goes with it.
     * @return false when the car is not connected (a connection is asked for)
     */
    public boolean refresh() {
        if (!car.ready()) {
            car.connect();
            return false;
        }
        readAlerts();
        car.readCarState();
        state.seatDriver = car.seatFan(true);
        state.seatPass = car.seatFan(false);
        return true;
    }

    /** Poll: read, and switch off what the loaded driver's Profile wants off if the car has just switched it back on. */
    public void tick() {
        if (!refresh()) return;
        DriveStart.Readings r = new DriveStart.Readings();
        int power = car.powerRaw();
        r.powerKnown = power != Integer.MIN_VALUE;
        r.carOn = power == POWER_ON_RAW;
        r.seatDriver = state.seatDriver;
        r.seatPass = state.seatPass;
        for (Setting n : Alerts.ALL) r.alerts.put(n, Alerts.state(n, state.readings));
        boolean wrote = false;
        for (DriveStart.Action a : driveStart.tick(active.get(), r, scheduler.now())) {
            if (a.type == DriveStart.Action.Type.SEAT_FAN) {
                applySeat(a.driver, a.level, "car start");
            } else if (a.type == DriveStart.Action.Type.ALERT_OFF) {   // the car has it on (its start-up reset): switch it off
                Setting n = a.setting;
                boolean sent = n == Setting.ADAS_DMS ? car.dmsReady() && car.setDms(0) : alertSwitch.kill(n);
                if (sent) {
                    wrote = true;
                    noteFix();
                }
            }
        }
        if (wrote) scheduler.after(READ_BACK_MS, new Runnable() { @Override public void run() { readAlerts(); } });
    }

    /** Read the Alerts' raw numbers from the car into the state; a change is logged. */
    public void readAlerts() {
        Alerts.Readings r = state.readings;
        int oldLane = r.lane, oldTone = Alerts.tone(r), oldSlw = Alerts.slw(r), oldCpd = Alerts.state(Setting.ADAS_CPD, r);
        int oldFctb = Alerts.state(Setting.ADAS_FCTB, r), oldElka = Alerts.state(Setting.ADAS_ELKA, r), oldAeb = Alerts.state(Setting.ADAS_AEB, r);
        car.read(r);
        int tone = Alerts.tone(r), slw = Alerts.slw(r), cpd = Alerts.state(Setting.ADAS_CPD, r), fctb = Alerts.state(Setting.ADAS_FCTB, r),
                elka = Alerts.state(Setting.ADAS_ELKA, r), aeb = Alerts.state(Setting.ADAS_AEB, r);
        if (r.lane != oldLane || tone != oldTone || slw != oldSlw || cpd != oldCpd
                || fctb != oldFctb || elka != oldElka || aeb != oldAeb) {
            log.accept("adas lane=" + r.lane + " tone=" + tone + " slw=" + slw + " cpd=" + cpd
                    + " fctb=" + fctb + " elka=" + elka + " aeb=" + aeb
                    + " (2d5=" + r.slw2d5 + " 2b4=" + r.slw2b4 + " cpdRaw=" + r.cpd + " fctbRaw=" + r.fctb
                    + " elka32f=" + r.elka32f + " elka2f0=" + r.elka2f0 + " aebRaw=" + r.aeb + ")");
        }
    }

    /** Set a seat fan, then read both seats again a moment later. Not connected yet: connect, nothing sent. */
    public void applySeat(boolean driver, int want, String why) {
        if (!car.ready()) {
            car.connect();
            return;
        }
        int r = car.setSeatFan(driver, want);
        log.accept("seat " + (driver ? "driver" : "passenger") + " -> " + want + " (" + why + ") reply " + r);
        scheduler.after(SEAT_READ_BACK_MS, new Runnable() {
            @Override public void run() {
                state.seatDriver = car.seatFan(true);
                state.seatPass = car.seatFan(false);
            }
        });
    }
}
