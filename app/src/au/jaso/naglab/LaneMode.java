package au.jaso.naglab;

/**
 * What "Lane assist: Keep off" switches off (#83, obewil). Pure, no Android.
 *
 * OFF (the default, as before): Lane Departure Assist off completely.
 * WARNING: Assist Mode "Warning" = warnings only, no steering. The car puts Assist Mode back to
 * Both at every start, so it is set again like Off.
 *
 * Alert Mode (Audio / Vibration / Both, the row under Assist Mode) is a separate choice the car
 * keeps across starts, so it is only written when it differs. Shown by BYD only on some cars
 * (carsettings: IStudyConfig.c(12)); offered only when the car answers getAlarmType.
 *
 * All codes from the car's settings app (t1.l sbg_lane_assist / sbg_lane_assist_alarm_mode) and
 * checked on the owner's AU Sealion 7 22 Dec 2026, parked, screen read after every write:
 *   setLaneAssistType 2 -> read 1, screen Warning; after car off/on read 3 (Both) again.
 *   setAlarmType 2 / 1 / 3 -> read 1 / 0 / 2, screen Audio / Vibration / Both; kept after off/on.
 * Not yet checked: a real lane warning while driving on Warning.
 */
final class LaneMode {
    static final String KEY = "lane_mode", ALERT_KEY = "lane_alert";
    static final int OFF = 0, WARNING = 1;
    /** Alert Mode as the car READS it; LEAVE = don't touch. */
    static final int ALERT_LEAVE = -1, ALERT_VIBRATION = 0, ALERT_AUDIO = 1, ALERT_BOTH = 2;

    private LaneMode() {
    }

    static int clean(int mode) {
        return mode == WARNING ? WARNING : OFF;
    }

    static int cleanAlert(int a) {
        return a == ALERT_VIBRATION || a == ALERT_AUDIO || a == ALERT_BOTH ? a : ALERT_LEAVE;
    }

    /** setLaneAssistType value for Keep off. */
    static int write(int mode) {
        return clean(mode) == WARNING ? 2 : 1;   // 1 = AdasClient.LANE_OFF_WRITE
    }

    /** The nag as the Nags page sees it: 1 = what we keep off is on, 0 = done, -1 = unknown. */
    static int state(int mode, int read) {
        if (read < 0 || read > 3) return -1;
        if (clean(mode) == WARNING) return read == 2 || read == 3 ? 1 : 0;
        return read == 0 ? 0 : 1;
    }

    /** May this reading be kept as the owner's own mode for "back on"? */
    static boolean remember(int mode, int read) {
        if (clean(mode) == WARNING) return read == 2 || read == 3;
        return read >= 1 && read <= 3;
    }

    /** setAlarmType value for a wanted Alert Mode, -1 for none. */
    static int alertWrite(int want) {
        switch (cleanAlert(want)) {
            case ALERT_VIBRATION: return 1;
            case ALERT_AUDIO: return 2;
            case ALERT_BOTH: return 3;
            default: return -1;
        }
    }

    /** Does the car's Alert Mode need writing? Only with a wanted value and a real reading. */
    static boolean alertNeeds(int want, int read) {
        int w = cleanAlert(want);
        return w != ALERT_LEAVE && read >= 0 && read <= 2 && read != w;
    }
}
