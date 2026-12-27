package au.jaso.naglab;

/**
 * The driver page (#67), the parts with no Android in them (DriverPageTest): what each tile
 * shows, what a tap writes, where the write goes and what the car said back.
 *
 * One rule runs through it: a reading the car didn't give is "No reading". It is never shown
 * as 0, as off, or as the value the app kept, and a step is never taken from it.
 */
final class DriverPage {
    private DriverPage() {
    }

    /** What a tile has to show: the value, or why there isn't one. */
    static final int KNOWN = 0, NO_READING = 1, NOT_KEPT = 2;

    static final class Shown {
        final int state;
        /** The value (HUD: height); b = HUD brightness. Only when state is KNOWN. */
        final int a, b;

        Shown(int state, int a, int b) {
            this.state = state;
            this.a = a;
            this.b = b;
        }

        boolean known() {
            return state == KNOWN;
        }
    }

    private static Shown known(int a, int b) {
        return new Shown(KNOWN, a, b);
    }

    private static final Shown NO = new Shown(NO_READING, 0, 0), NONE = new Shown(NOT_KEPT, 0, 0);

    /** fromCar: the driver at the wheel's page, or a setting shared by both: the car's reading is
     *  the truth. Otherwise the other driver's page: what the app kept for them. */
    static Shown temp(boolean fromCar, int carRead, int kept) {
        if (fromCar) return DriverKeys.tempOk(carRead) ? known(carRead, 0) : NO;
        return DriverKeys.tempOk(kept) ? known(kept, 0) : NONE;
    }

    static Shown bright(boolean fromCar, int carRead, int kept) {
        if (fromCar) return DriverKeys.ambientBrightOk(carRead) ? known(carRead, 0) : NO;
        return DriverKeys.ambientBrightOk(kept) ? known(kept, 0) : NONE;
    }

    /** The light colour as the car numbers it, 1-127. */
    static Shown colour(boolean fromCar, int carRead, int kept) {
        if (fromCar) return colourOk(carRead) ? known(carRead, 0) : NO;
        return colourOk(kept) ? known(kept, 0) : NONE;
    }

    static boolean colourOk(int raw) {
        return raw >= 1 && raw <= 127;
    }

    /** The colour the cabin has now, for More colours to put back: the colour just tapped for
     *  the car on this page while its answer is still out (the car's reading lags a write by
     *  about a second, so it would still be the colour before that tap), else the car's
     *  reading. toCar = this page's taps go to the car. 0 = not known. */
    static int cabinHas(Pending p, boolean toCar, int reading) {
        if (toCar && p.out > 0 && colourOk(p.a)) return p.a;
        return colourOk(reading) ? reading : 0;
    }

    static Shown hud(boolean fromCar, int[] carRead, int[] kept) {
        int[] v = fromCar ? carRead : kept;
        if (v != null && v.length == 2 && DriverKeys.hudOk(v[0], v[1])) return known(v[0], v[1]);
        return fromCar ? NO : NONE;
    }

    /** HUD power (issue #100): DriverKeys.HUD_POWER_OFF (1) or HUD_POWER_ON (2). */
    static Shown hudPower(boolean fromCar, int carRead, int kept) {
        if (fromCar) return DriverKeys.hudPowerOk(carRead) ? known(carRead, 0) : NO;
        return DriverKeys.hudPowerOk(kept) ? known(kept, 0) : NONE;
    }

    /** Target power value when tapping On/Off, or 0 = write nothing (no reading). */
    static int hudPowerPick(Shown s, boolean wantOn) {
        if (s.state == NO_READING) return 0;
        return wantOn ? DriverKeys.HUD_POWER_ON : DriverKeys.HUD_POWER_OFF;
    }

    /** Where a temperature never kept for a driver starts from. */
    static final int TEMP_START = 22;
    /** A HUD never kept: BYD's middle height (shows 0) and a middle brightness. */
    static final int HUD_START_HEIGHT = 11, HUD_START_BRIGHT = 6;

    /** The temperature a - or + tap writes, or 0 = write nothing (no reading to step from). */
    static int tempStep(Shown s, int d) {
        if (s.state == NO_READING) return 0;
        int base = s.known() ? s.a : TEMP_START;
        return Math.max(DriverKeys.TEMP_MIN, Math.min(DriverKeys.TEMP_MAX, base + d));
    }

    /** The {height, brightness} a tap writes (which 0 = height, 1 = brightness), or null. */
    static int[] hudStep(Shown s, int which, int d) {
        if (s.state == NO_READING) return null;
        int[] v = s.known() ? new int[]{s.a, s.b} : new int[]{HUD_START_HEIGHT, HUD_START_BRIGHT};
        int max = which == 0 ? DriverKeys.HUD_HEIGHT_MAX : DriverKeys.HUD_BRIGHT_MAX;
        v[which] = Math.max(1, Math.min(max, v[which] + d));
        return v;
    }

    /** HUD height as BYD's own HUD screen shows it: raw 11 is 0, with a real minus sign. */
    static String hudHeight(int raw) {
        int v = raw - HUD_START_HEIGHT;
        return v > 0 ? "+" + v : v < 0 ? "\u2212" + (-v) : "0";
    }

    /**
     * Taps on one tile that the car hasn't answered yet. While any is out, the tile shows the
     * last value asked for, and the next tap steps from it: the car's reading lags each write by
     * about a second, and stepping from it sent the same value twice (car test 25 Dec). When the
     * last answer is in, the car is read again and its reading is shown.
     */
    static final class Pending {
        private int a, b, out;

        void sent(int a, int b) {
            this.a = a;
            this.b = b;
            out++;
        }

        /** True when exactly one tap is still waiting for its answer. */
        boolean isLast() {
            return out == 1;
        }

        /** One answer in. True when it was the last: time to read the car again. */
        boolean answered() {
            if (out == 0) return false;
            return --out == 0;
        }

        Shown over(Shown s) {
            return out > 0 ? known(a, b) : s;
        }
    }

    // ---- Where a change goes

    static final int CAR = 0, KEEP = 1;

    /** follow: the setting follows the driver (not shared by both). n: whose page. */
    static int route(boolean follow, int n, int current) {
        return follow && n != current ? KEEP : CAR;
    }

    // ---- What happened to a change: one word for the tile

    /** The car reads what was sent / reads something else / gave no reading after (can't tell). */
    static final int TOOK = 10, DIDNT_TAKE = 11, NOT_READ = 12;
    /** Kept for the other driver, nothing sent. */
    static final int KEPT = 13;
    /** Not sent yet: the A/C reads off / Hot day start is in its Max minute / moving / the car
     *  gave no reading to decide on. Each goes in by itself later. */
    static final int WAIT_AC = 14, WAIT_HOT = 15, WAIT_MOVING = 16, WAIT_NO_READING = 17;
    /** Nag Killer's car connection isn't up. */
    static final int NO_CAR = 18;
    /** The car took it, and BYD's own light effects were on and are off now / still read on. */
    static final int EFFECTS_OFF = 20, EFFECTS_ON = 21;
    /** tempNow / hudNow: send it now. */
    static final int NOW = 19;

    static int verdict(int sent, int read, boolean readOk) {
        if (!readOk) return NOT_READ;
        return read == sent ? TOOK : DIDNT_TAKE;
    }

    static int tempVerdict(int sent, int read) {
        return verdict(sent, read, DriverKeys.tempOk(read));
    }

    static int colourVerdict(int sent, int read) {
        return verdict(sent, read, colourOk(read));
    }

    static int brightVerdict(int sent, int read) {
        return verdict(sent, read, DriverKeys.ambientBrightOk(read));
    }

    static int hudVerdict(int[] sent, int[] read) {
        if (read == null || read.length != 2 || !DriverKeys.hudOk(read[0], read[1])) return NOT_READ;
        return read[0] == sent[0] && read[1] == sent[1] ? TOOK : DIDNT_TAKE;
    }

    static int hudPowerVerdict(int sent, int read) {
        return verdict(sent, read, DriverKeys.hudPowerOk(read));
    }

    /** A/C 1 on, 2 off (HotStart); anything else is no reading. */
    static int tempNow(int acRaw, boolean hotCooling) {
        if (acRaw == 2) return WAIT_AC;
        if (acRaw != 1) return WAIT_NO_READING;
        return hotCooling ? WAIT_HOT : NOW;
    }

    /** km/h, NaN = no reading. */
    static int hudNow(float speed) {
        if (Float.isNaN(speed)) return WAIT_NO_READING;
        return speed < 1f ? NOW : WAIT_MOVING;
    }

    /** What a result says in the header. name = whose page. A change the car took says nothing
     *  (null): the tile already shows it, and "The car took it" on top read as odd (owner,
     *  25 Dec). The ones that didn't go in, wait, or weren't read back are what need saying. */
    static String say(int result, String name) {
        switch (result) {
            case TOOK: return null;
            case DIDNT_TAKE: return Words.t("dp_didnt_take");
            case NOT_READ: return Words.t("dp_not_read");
            case EFFECTS_OFF: return Words.t("dp_effects_off");
            case EFFECTS_ON: return Words.t("dp_effects_on");
            case KEPT: return Words.f("dp_kept", name);
            case WAIT_AC: return Words.t("dp_wait_ac");
            case WAIT_HOT: return Words.t("dp_wait_hot");
            case WAIT_MOVING: return Words.t("dp_wait_moving");
            case WAIT_NO_READING: return Words.t("dp_wait_no_reading");
            default: return Words.t("dp_no_car");
        }
    }

    /** The header's line after a change: what was changed, then what happened to it. null =
     *  no line (the car took it): the header shows what it showed before any change. */
    static String line(String what, int result, String name) {
        String said = say(result, name);
        return said == null ? null : what + ": " + said;
    }

    // ---- What a car gets

    static final String LIGHTS = "lights", TEMP = "temp", HUD = "hud", SEAT = "seat", DRIVE = "drive", PHONE = "phone";

    static String[] tiles(CarModel car) {
        return car.seatMemory ? new String[]{LIGHTS, TEMP, HUD, SEAT, DRIVE, PHONE}
                : new String[]{LIGHTS, TEMP, HUD, DRIVE, PHONE};
    }

    private static final String[] FEEL_ALL = {DriverKeys.KEY_DRIVE_MODE, DriverKeys.KEY_REGEN,
            DriverKeys.KEY_STEER_FEEL, DriverKeys.KEY_BRAKE_FEEL};

    /** The Driving tile's rows: drive mode only where the app sets it (CarModel.setsDriveMode). */
    static String[] feelKeys(CarModel car) {
        return car.setsDriveMode ? FEEL_ALL.clone() : java.util.Arrays.copyOfRange(FEEL_ALL, 1, FEEL_ALL.length);
    }

    /** Which of the app's four light colours this car number is, or -1. */
    static int colourIndex(int raw) {
        for (int i = 0; i < DriverKeys.IAL_COLOURS.length; i++) if (DriverKeys.IAL_COLOURS[i] == raw) return i;
        return -1;
    }
}
