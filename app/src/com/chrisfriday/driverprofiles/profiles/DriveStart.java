package com.chrisfriday.driverprofiles.profiles;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What the loaded Profile applies to the car at the start of a drive, and when to apply it again.
 *
 * A Profile is applied once at the drive start. The car resets some settings by itself at power-on, so a
 * setting that was just applied is applied again if the car switches it back inside a short settle window.
 * After that the driver is in charge: nothing is ever forced back, so turning lane assist on mid-drive sticks.
 * Seat fans follow the same lifecycle: armed when the car is off, applied once, retried a few times until the
 * car reads the level, then left alone.
 *
 * Pure Java: the clock and the car's readings come in, decisions come out, and the Android side only carries
 * them out. See GLOSSARY.md for the terms. All methods are safe to call from any thread.
 */
public final class DriveStart {
    /** After a setting is applied, the car may switch it back for this long and it is applied again. */
    public static final long SETTLE_MS = 20_000;
    /** After the service starts or the screen wakes, a first apply is allowed for this long. */
    public static final long START_WINDOW_MS = 180_000;
    /** Seat fan: how many extra passes after the first before giving up on the car answering. */
    public static final int SEAT_RETRIES = 3;

    public static final int ON = 1, OFF = 0, UNKNOWN = -1;
    public static final int FAN_OFF = SeatFans.OFF, FAN_LOW = SeatFans.LOW, FAN_HIGH = SeatFans.HIGH;

    /** The Alerts a Profile can switch off, in the order they are checked. */
    public static final Setting[] ALERTS = Alerts.ALL;

    /** What the car says right now. */
    public static final class Readings {
        /** Whether the power state could be read at all, and if so whether the car is on. */
        public boolean powerKnown, carOn;
        /** Per alert: ON, OFF or UNKNOWN (not read yet, or not fitted). Missing = UNKNOWN. */
        public final Map<Setting, Integer> alerts = new EnumMap<>(Setting.class);
        /** Seat fan level read back: FAN_* or UNKNOWN. */
        public int seatDriver = UNKNOWN, seatPass = UNKNOWN;
    }

    /** Something the Android side should do. */
    public static final class Action {
        public enum Type { ALERT_OFF, ALERT_RESTORE, SEAT_FAN }

        public final Type type;
        public final Setting setting;   // the alert; null for SEAT_FAN
        public final boolean driver;    // SEAT_FAN: the driver's seat (else the passenger's)
        public final int level;         // SEAT_FAN: FAN_*

        private Action(Type type, Setting setting, boolean driver, int level) {
            this.type = type;
            this.setting = setting;
            this.driver = driver;
            this.level = level;
        }

        @Override public String toString() {
            return type == Type.SEAT_FAN ? "seat " + (driver ? "driver" : "passenger") + " -> " + level : type + " " + setting.key;
        }
    }

    private final Map<Setting, Long> appliedAt = new EnumMap<>(Setting.class);
    private final List<Action> requests = new ArrayList<>();
    private long startWindowEnd;   // 0 = no start seen yet
    private boolean seatsDone;
    private int seatTries;

    // ---- events -----------------------------------------------------------------------------------

    /** The service started or the screen woke: a drive may be starting. Opens the window for a first apply. */
    public synchronized void onStart(long now) {
        startWindowEnd = now + START_WINDOW_MS;
    }

    /** The car was read as off: the next drive applies the Profile afresh. */
    public synchronized void onCarOff() {
        appliedAt.clear();
        seatsDone = false;
        seatTries = 0;
    }

    /** The screen went off: re-arm the seat fans for the next start (the alerts re-arm when the car reads off). */
    public synchronized void onScreenOff() {
        seatsDone = false;
    }

    /**
     * A Profile is about to be loaded: forget what was applied. The load's own requests follow straight after
     * and re-record what it sends.
     */
    public synchronized void onProfileLoad() {
        appliedAt.clear();
        seatsDone = false;
        seatTries = 0;
    }

    // ---- requests: the Profile load, and Undo, sending a setting now ------------------------------

    /** Switch an alert off now (true) or back to how it was (false). Applied, so the settle window starts. */
    public synchronized void requestAlert(Setting s, boolean off, long now) {
        if (off) appliedAt.put(s, now); else appliedAt.remove(s);
        requests.add(new Action(off ? Action.Type.ALERT_OFF : Action.Type.ALERT_RESTORE, s, false, 0));
    }

    /** Set a seat fan now. */
    public synchronized void requestSeat(boolean driver, int level) {
        requests.add(new Action(Action.Type.SEAT_FAN, null, driver, level));
    }

    /** The requests made since the last call, oldest first. */
    public synchronized List<Action> drainRequests() {
        List<Action> out = new ArrayList<>(requests);
        requests.clear();
        return out;
    }

    // ---- the poll -----------------------------------------------------------------------------------

    /**
     * Call on every poll with the loaded Profile (or null), the car's readings and the clock.
     * @return what to switch right now, which may be nothing
     */
    public synchronized List<Action> tick(Profile profile, Readings r, long now) {
        List<Action> out = new ArrayList<>();
        if (r.powerKnown && !r.carOn) onCarOff();
        for (Setting s : ALERTS) {
            if (!wantedOff(profile, s)) continue;
            Long at = appliedAt.get(s);
            if (at == null && now >= startWindowEnd) continue;    // a start is over: nothing more to apply
            if (at != null && now - at > SETTLE_MS) continue;     // settled: the driver is in charge now
            Integer st = r.alerts.get(s);
            if (st == null || st < 0) continue;                   // no reading yet: try again next poll
            if (at == null) appliedAt.put(s, now);
            if (st == ON) out.add(new Action(Action.Type.ALERT_OFF, s, false, 0));   // the car has it on: switch it off
        }
        if (r.powerKnown && r.carOn && !seatsDone) seatPass(profile, r, out);
        return out;
    }

    private void seatPass(Profile profile, Readings r, List<Action> out) {
        int wantD = seatLevel(profile, true), wantP = seatLevel(profile, false);
        if (wantD == FAN_OFF && wantP == FAN_OFF) return;
        boolean ok = true;
        if (wantD != FAN_OFF && r.seatDriver != wantD) { ok = false; out.add(new Action(Action.Type.SEAT_FAN, null, true, wantD)); }
        if (wantP != FAN_OFF && r.seatPass != wantP) { ok = false; out.add(new Action(Action.Type.SEAT_FAN, null, false, wantP)); }
        if (ok || ++seatTries > SEAT_RETRIES) {
            seatsDone = true;
            seatTries = 0;
        }
    }

    // ---- what a Profile wants ---------------------------------------------------------------------

    /** Does this Profile want the alert off? Ticked, a fixed value (not "last used"), and set to off. */
    public static boolean wantedOff(Profile p, Setting s) {
        if (p == null) return false;
        Profile.Entry e = p.settings.get(s.key);
        if (e == null || !e.ticked || e.lastUsed) return false;
        return Alerts.isOff(s, e.config);
    }

    /** The seat fan level this Profile wants for a seat: FAN_OFF when it leaves seat climate alone. */
    public static int seatLevel(Profile p, boolean driver) {
        if (p == null) return FAN_OFF;
        Profile.Entry e = p.settings.get(Setting.SEAT_CLIMATE.key);
        if (e == null || !e.ticked) return FAN_OFF;
        return SeatFans.level(e.config.get(driver ? "driverVent" : "passengerVent"));
    }
}
