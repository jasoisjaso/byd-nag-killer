package au.jaso.naglab;

/**
 * Hot day start (issue #41): on a hot day, at the car start, the A/C goes on with Max cooling
 * and the front windows open a little for the first minute to let the hot air out, then close.
 * BYD's own manual says the same (Sealion 7 AU handbook, A/C: "drive for a few minutes with the
 * windows open to exhaust hot air and speed up A/C cooling"). One switch, one temperature, one
 * tick for the windows: the car's own climate does the rest.
 *
 * Plain Java, no Android, so host-side unit tests cover every decision. NagService does the
 * reading and writing.
 *
 * Car values (static, from BYD's own climate app, BydHvac.apk, and CarAdapterService):
 *   hvac getAcStartState     1 on, 2 off (0 = no value yet)
 *   hvac start(0) / stop(0)  what BYD's A/C button sends
 *   hvac getAcMaxCoolingState / setAcMaxCoolingState   1 on, 2 off
 *   body getWindowOpenPercent* / setWindowOpenPercent* 0 shut .. 100 open, per window
 *   body getDoorLockStatusRightFront                   1 unlocked, 2 locked
 */
final class HotStart {
    private HotStart() {
    }

    /** Default and bounds (°C) for "above". */
    static final int DEFAULT_ABOVE = 28, MIN_TEMP = 20, MAX_TEMP = 40;
    /** How far the windows open, how long they stay open, how long Max cooling runs. */
    static final int VENT_PCT = 15;
    static final long VENT_MS = 60_000L, MAX_COOL_MS = 60_000L;   // Max for the airing minute only (owner, 14 Dec 2026: 5 min was too long)
    /** Only the two front windows (left front, right front: BYD's areas 1-2). The rear ones
     *  stay shut: kids in the back (owner's call, 14 Dec 2026). */
    static final int WINDOWS = 2;

    /** Decision results. */
    static final int WAIT = -1, NO = 0, YES = 1;

    /** Car readings. */
    static final int AC_ON = 1, AC_OFF = 2, COOL_ON = 1, COOL_OFF = 2, LOCKED = 2;

    static int clampTemp(int t) {
        return Math.max(MIN_TEMP, Math.min(MAX_TEMP, t));
    }

    /** Whether this car start is a hot one: YES, NO, or WAIT (outside temperature not read yet).
     *  A locked car is never a start: BYD's app pre-cooling a parked car powers it up locked. */
    static int decide(boolean on, float outsideTemp, int above, int lockRaw) {
        if (!on) return NO;
        if (lockRaw == LOCKED) return NO;
        if (Float.isNaN(outsideTemp)) return WAIT;
        return outsideTemp >= clampTemp(above) ? YES : NO;
    }

    /** Send the A/C on only when it doesn't already read on (0 / unknown: send, it's BYD's button). */
    static boolean acNeedsOn(int acRaw) {
        return acRaw != AC_ON;
    }

    static boolean coolNeedsOn(int coolRaw) {
        return coolRaw != COOL_ON;
    }

    /** Max cooling goes back off after MAX_COOL_MS, but only if the app put it on and it still
     *  reads on: a driver who switched it off (or on) by hand has taken over. */
    static boolean coolOffNow(boolean weTurnedItOn, int coolRaw, long sinceMs) {
        return weTurnedItOn && coolRaw == COOL_ON && sinceMs >= MAX_COOL_MS;
    }

    /** On the owner's AU car (14 Dec 2026, 2609) getAcMaxCoolingState reads 2 even with Max on:
     *  BYD's Max is "coldest set temperature + top fan" (17 C / fan 7 with Max, 24 C / fan 1 after).
     *  So Max also counts as on when the set temperature and fan are still where Max put them
     *  (tempAtOn/windAtOn = read a few seconds after the app switched it on; <= 0 = not read). */
    static boolean coolOffNow(boolean weTurnedItOn, int coolRaw, long sinceMs,
                              int tempNow, int windNow, int tempAtOn, int windAtOn) {
        if (!weTurnedItOn || sinceMs < MAX_COOL_MS) return false;
        if (coolRaw == COOL_ON) return true;
        return tempAtOn > 0 && windAtOn > 0 && tempNow == tempAtOn && windNow == windAtOn;
    }

    /** Coldest set temperature and top fan as BYD's Max sets them on the owner's car. */
    static final int MAX_LOOK_TEMP = 17, MAX_LOOK_WIND = 7;

    /** The driver already has Max-like cooling (coldest + top fan): leave it, don't own it. */
    static boolean looksMax(int coolRaw, int temp, int wind) {
        return coolRaw == COOL_ON || (temp == MAX_LOOK_TEMP && wind == MAX_LOOK_WIND);
    }

    /** The windows only open in Park, standing still. Gear 1 = Park, -1 = unknown. */
    static boolean mayOpen(int gear, float speed) {
        return gear == 1 && !(speed > 0.5f);
    }

    /** Open one window only if the car says where it is and it's short of the airing gap.
     *  A window already further open is left as it is (opening to 20% would close it some). */
    static boolean openThis(int pct) {
        return openThis(pct, VENT_PCT);
    }

    static boolean openThis(int pct, int target) {
        return pct >= 0 && pct <= 100 && pct < target - 3;
    }

    /** How far the front windows open: the owner picks 15, 25 or 50 % (14 Dec 2026). */
    static final int[] VENT_CHOICES = {15, 25, 50};

    static int ventPct(int p) {
        for (int c : VENT_CHOICES) if (c == p) return p;
        return VENT_PCT;
    }

    /** "Back to" after Max: 0 = what it was before Max, else a set temperature (C). */
    static final int AFTER_BEFORE = 0, AFTER_MIN = 17, AFTER_MAX = 28;

    static int clampAfter(int t) {
        if (t < AFTER_MIN) return AFTER_BEFORE;
        return Math.min(AFTER_MAX, t);
    }

    /** One step of the Back to stepper: below AFTER_MIN is "as before". */
    static int stepAfter(int t, int d) {
        int c = clampAfter(t);
        if (c == AFTER_BEFORE) return d > 0 ? AFTER_MIN : AFTER_BEFORE;
        return clampAfter(c + d);
    }

    /** The temperature to put back after Max, or 0 = nothing to write.
     *  pick = clampAfter value, before = set temp read before Max went on (<= 0 unknown),
     *  now = set temp read after Max went off. Never writes outside BYD's 17-33. */
    static int afterTarget(int pick, int before, int now) {
        int want = clampAfter(pick) == AFTER_BEFORE ? before : clampAfter(pick);
        if (want < 17 || want > 33) return 0;
        return want == now ? 0 : want;
    }

    /** Whether the aired windows stay open now. Shut them the moment any of these is true:
     *  the minute is up, the car isn't in Park, it moves, it's off or can't be read. */
    static boolean keepOpen(long sinceMs, int gear, float speed, boolean carOn) {
        return keepOpen(sinceMs, gear, speed, carOn, false);
    }

    /** Above this the aired windows always shut, even with "keep the minute" picked. */
    static final float DRIVE_MAX_KMH = 60f;   // owner, 14 Dec 2026: 40 was too low

    /** whileDriving = the owner picked "keep the minute" when you drive off (owner's call,
     *  14 Dec 2026): leaving Park no longer shuts them, but the minute, power off, an
     *  unreadable speed or going over DRIVE_MAX_KMH still do. */
    static boolean keepOpen(long sinceMs, int gear, float speed, boolean carOn, boolean whileDriving) {
        if (!carOn) return false;
        if (sinceMs >= VENT_MS) return false;
        if (!whileDriving) return mayOpen(gear, speed);
        return !Float.isNaN(speed) && speed <= DRIVE_MAX_KMH;
    }

    /** Close a window the app opened, unless someone has opened it further by hand since
     *  (then it's theirs). An unreadable window gets the close: a stuck-open window is worse. */
    static boolean closeThis(int pct) {
        return closeThis(pct, VENT_PCT);
    }

    static boolean closeThis(int pct, int target) {
        return !(pct > target + 5 && pct <= 100);
    }

    /** Bit mask of the windows the app opened (remembered across a restart: BYD force-stops
     *  the app at power-off, so the next start of the app closes what's still open). */
    static int maskWith(int mask, int window) {
        return mask | (1 << window);
    }

    static boolean inMask(int mask, int window) {
        return (mask & (1 << window)) != 0;
    }

    /** Value shown on the Start-up row. */
    static String summary(boolean on, int above) {
        return on ? Words.f("pure_hot_above", clampTemp(above)) : Words.t("off");
    }

    /** Live explanation at the top of the box. */
    static String nowLine(boolean on, float outsideTemp, int above, boolean vent) {
        if (!on) return Words.t("pure_hot_now_off");
        if (Float.isNaN(outsideTemp)) return Words.t("pure_no_outside_temp");
        int t = Math.round(outsideTemp), a = clampTemp(above);
        if (outsideTemp >= a) return Words.f(vent ? "pure_hot_now_hot_vent" : "pure_hot_now_hot", t, a);
        return Words.f("pure_hot_now_mild", t, a);
    }

    /** "Last time" line: what the last hot start did. when = Trips-style clock text. */
    static String lastLine(String when, int temp, boolean aired) {
        if (when == null) return Words.t("pure_hot_last_never");
        return Words.f(aired ? "pure_hot_last_aired" : "pure_hot_last_cooled", when, temp);
    }
}
