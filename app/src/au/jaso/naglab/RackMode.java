package au.jaso.naglab;

/**
 * Bike rack or trailer, this drive only (#49). A rack or a trailer behind the car sets the rear
 * parking sensors beeping every time you reverse, and can set off rear cross traffic alert and
 * its brake. The car has no rack setting, and its Towing Mode only shows on cars with a factory
 * towbar. Idea, car findings and the first version: Mickey (@m1ckyb), in BYD Pulse, his fork
 * (v2026.12.3) and his write-up in #49; this is our own take on it.
 *
 * One switch, on for this drive only (off again at car off, and after MAX_ON_MS whatever
 * happens), with two parts, each kept as its own choice:
 * - Quiet parking sensors in reverse. BYD's pull-down tile is a press that flips the sensors
 *   on or off, and the car turns them back on by itself at every shift into R (Mickey's car).
 *   So at every shift into R the app reads them and presses once only when they read on, then
 *   presses once more when the car leaves R and they read off, so nothing stays off outside
 *   reverse (the front sensors are on the same switch).
 * - Rear cross traffic alert and brake off, put back as they were when the mode ends.
 *
 * What the app switched off it owes back. The debt is kept in prefs (BYD stops the app at
 * every power-off), paid at the next look that can, and only ever with a reading that shows
 * the thing off: unknown is never off, and a press is never sent twice on one reading.
 * No Android here.
 */
final class RackMode {
    private RackMode() {
    }

    /** When the switch went on (wall ms), 0 = off. */
    static final String KEY_ON = "rack_on";
    /** The two parts (both on until the driver takes one out). */
    static final String KEY_QUIET = "rack_quiet", KEY_RCT = "rack_rct";
    /** "Switch off at the next start" (on unless the driver takes it out): with it out, the mode
     *  stays on across drives and the screen says so at every start, so whoever drives next
     *  knows the sensors and cross traffic alert aren't there (owner, 1 Jan). */
    static final String KEY_ONCE = "rack_once";
    /** Last look with the car on and the mode on (wall ms): a start after a longer gap is a new
     *  start, even when the app never saw the car off (the head unit slept straight away). */
    static final String KEY_SEEN = "rack_seen";
    /** A Tow button on the home screen's comfort card (off until the driver asks for it). */
    static final String KEY_CARD = "rack_card";
    /** What the app switched off and still has to put back. */
    static final String KEY_OWED_RADAR = "rack_owed_radar", KEY_OWED_RCTA = "rack_owed_rcta",
            KEY_OWED_RCTB = "rack_owed_rctb";

    /** A backstop for a car that went to sleep before the app saw it off: "this drive" never
     *  lasts past this. */
    static final long MAX_ON_MS = 12 * 60 * 60_000L;
    /** The car was off at least this long between two looks: a new start. Longer than BYD's
     *  force-stop and restart (about a second) and an app update mid-drive. */
    static final long NEW_START_GAP_MS = 60_000L;

    /** Words the box uses (RackModeTest checks every language has them). */
    static final String[] WORDS = {"rack_title", "rack_note", "rack_switch", "rack_quiet", "rack_quiet_sub",
            "rack_rct", "rack_card_sub", "rack_on_drive", "rack_home", "comfort_tow", "rack_once", "rack_once_sub", "rack_warn_on", "rack_warn_quiet",
            "rack_warn_rct", "rack_switch_off"};

    /** Gear (AdasClient.gear): 1 P, 2 R (Mickey's car, and Live's P R N D). */
    static final int GEAR_R = 2;

    /** ICarSensorService.getNewReverseRadarSwitchState: BYD's tile lights at 1 (ReversingRadar /
     *  RadarManagerImpl); Mickey's car read 1 on, 0 off. */
    static final int RADAR_ON = 1, RADAR_OFF = 0;
    /** setReverseRadarSwitchState takes a press, not a value: BYD's tile always sends 1. */
    static final int RADAR_PRESS = 1;
    /** How often the gear is looked at while the mode is on (the beeps start at the shift). */
    static final long LOOK_MS = 250;
    /** Pressing this soon after the shift is seen. The sensors read on going into R (the app put
     *  them back on when it left R last time), so an early press is safe; if the car turns them
     *  on again itself a moment later, the read-back sees it and quietAgain presses once more.
     *  (The owner's first try, 1 Jan, pressed about 1.5 s in: too late, it beeped.) */
    static final long QUIET_AFTER_MS = 150;
    static final int QUIET_PRESSES = 2;

    /** After a press in R: the read-back shows them on and the car is still in R = one more press
     *  (the car undid it), never more than QUIET_PRESSES in one shift into R. */
    static boolean quietAgain(int pressesSoFar, int gearNow, int radar) {
        return pressesSoFar < QUIET_PRESSES && gearNow == GEAR_R && radar == RADAR_ON;
    }
    /** The read-back after any write. */
    static final long CHECK_AFTER_MS = 700;
    /** No putting back within this long of our own write: a reading taken that soon is the old
     *  value, and "already on, send nothing" would then let the late write switch it off for good. */
    static final long SETTLE_MS = 3000;

    /** Rear cross traffic alert / brake (getRearTrafficCrossAlertState, getRearTrafficBrakeAlertState):
     *  BYD's screen shows the switch on at 1 or 2, off at 0, greyed out at 3
     *  (DriverAssistModel.isDefaultChecked); it writes 2 on, 1 off (ActiveSafe switch: z ? 2 : 1). */
    static final int RCT_WRITE_ON = 2, RCT_WRITE_OFF = 1;

    static boolean rctOn(int raw) {
        return raw == 1 || raw == 2;
    }

    static boolean rctOff(int raw) {
        return raw == 0;
    }

    /** Is the switch on now? Off when never set; for this drive only, also off when set in the
     *  future (clock moved) or too old. Kept on across starts, only the driver switches it off. */
    static boolean on(long onAt, long now, boolean once) {
        if (onAt <= 0) return false;
        return !once || (now >= onAt && now - onAt < MAX_ON_MS);
    }

    /** At a start (the car reads on after not being on): what the mode does. */
    static final int START_NOTHING = 0, START_SWITCH_OFF = 1, START_WARN = 2;

    static int atStart(boolean on, boolean once, long seen, long now) {
        if (!on) return START_NOTHING;
        if (!once) return START_WARN;   // kept on: whoever drives is told, every start
        boolean gap = seen <= 0 || now < seen || now - seen >= NEW_START_GAP_MS;
        return gap ? START_SWITCH_OFF : START_NOTHING;   // no gap: the app restarted mid-drive
    }

    /** Switching a part off: only when it reads on. */
    static boolean rctSwitchOff(boolean wanted, int raw) {
        return wanted && rctOn(raw);
    }

    /** Putting a part back: only when it is owed and reads off. */
    static boolean rctPutBack(boolean owed, int raw) {
        return owed && rctOff(raw);
    }

    /** Is the debt settled by this reading (put back, or the car or the driver did it)?
     *  No reading leaves it owed. */
    static boolean rctSettled(int raw) {
        return rctOn(raw) || rctOff(raw);
    }

    /** What a gear look asks the service to do. */
    static final int NOTHING = 0, QUIET = 1, PUT_BACK = 2;

    /**
     * The sensors through a drive, one per process, on the service's handler thread. Each look
     * gives the gear; a look with no gear reading changes nothing (one odd read mid-reverse
     * must not look like a new shift into R).
     */
    static final class Reverse {
        private int gear = -1;
        private boolean triedThisR;

        /** A look: QUIET = read the sensors after QUIET_AFTER_MS and press if they read on (once
         *  per shift into R); PUT_BACK = out of R with a press owed: read and press if off. */
        int look(int gearNow, boolean quietWanted, boolean owed) {
            if (gearNow <= 0) return NOTHING;
            boolean newR = gearNow == GEAR_R && gear != GEAR_R;
            gear = gearNow;
            if (gearNow == GEAR_R) {
                if (newR) triedThisR = false;
                if (!quietWanted || triedThisR) return NOTHING;
                triedThisR = true;
                return QUIET;
            }
            return owed ? PUT_BACK : NOTHING;
        }

        /** Car off, or the switch turned on again: the next look starts afresh. */
        void reset() {
            gear = -1;
            triedThisR = false;
        }
    }

    /** The delayed read in R: press only if still in R and the sensors read on. */
    static boolean pressToQuiet(int gearNow, int radar) {
        return gearNow == GEAR_R && radar == RADAR_ON;
    }

    /** Out of R with a press owed: press only if they read off. */
    static boolean pressToPutBack(int gearNow, int radar) {
        return gearNow > 0 && gearNow != GEAR_R && radar == RADAR_OFF;
    }

    /** The sensor debt ends at a reading that is on (the car or the driver put them back) or
     *  once our one press went out; no reading leaves it owed for the next look. */
    static boolean radarSettled(int radar, boolean pressed) {
        return pressed || radar == RADAR_ON;
    }

    /** A reading in words for the event lines: "on", "off", or the raw number. */
    static String radarWord(int raw) {
        return raw == RADAR_ON ? "on" : raw == RADAR_OFF ? "off" : raw == Integer.MIN_VALUE ? "no reading" : "reads " + raw;
    }

    static String rctWord(int raw) {
        return rctOn(raw) ? "on" : rctOff(raw) ? "off" : raw == 3 ? "not available" : raw == Integer.MIN_VALUE ? "no reading" : "reads " + raw;
    }
}
