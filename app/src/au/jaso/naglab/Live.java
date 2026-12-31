package au.jaso.naglab;

/**
 * The Live page's numbers (#53). Pure, no Android: what counts as a real reading and how it's
 * written. Nothing here goes on screen unless the car gave a sane value.
 */
final class Live {
    private Live() {
    }

    /** Power, raw from getEnginePower. Unproven: the owner's drive read 0, -13, -36, -22, -33,
     *  so it may be kW with drive as negative, or something else. Shown only as a test figure,
     *  as the car gives it, until it's been lined up with the dash. */
    static boolean powerOk(float raw) {
        return !Float.isNaN(raw) && raw > -500 && raw < 800;
    }

    /** Power with drive positive and regen negative, which is how the car gives it: on the
     *  owner's lap (16 Dec, 23:04) it read +82 to +138 while speeding up and -11 to -32 while
     *  slowing down. */
    static float drive(float raw) {
        return powerOk(raw) ? raw : Float.NaN;
    }

    /** Drive mode as getOperationMode reads it: 0 Normal, 1 Eco, 2 Sport, 3 Snow. Null = unknown. */
    static String modeKey(int m) {
        switch (modeCanon(m)) {
            case 0: return "pure_drive_normal";
            case 1: return "pure_drive_eco";
            case 2: return "pure_drive_sport";
            case 3: return "live_drive_snow";
            case TERRAIN: return "live_drive_terrain";
            case SAND: return "live_drive_sand";
            case MUD: return "live_drive_mud";
            case MOUNTAIN: return "live_drive_mountain";
            case WADING: return "live_drive_wading";
            case RAGE: return "live_drive_rage";
            default: return null;
        }
    }

    /** The Shark 6's terrain modes (Sand, Snow, Mountain, Mud): all read 0 there. */
    static final int TERRAIN = 4;

    /** The Shark 6's own modes, numbered as its setting.getDriveMode reads them. */
    static final int SAND = 5, MUD = 6, MOUNTAIN = 7, WADING = 9, RAGE = 23;

    /** AdasClient.driveMode() on a Shark 6: SHARK_DM + setting.getDriveMode, which names every
     *  mode (Peter's 11 reports, 20 Dec: 1 Normal, 2 Eco, 3 Sport, 4 Snow, 5 Sand, 6 Mud,
     *  7 Mountain, 9 Wading, 23 Rage; HEV and Towing read as Normal). Under SHARK_DM = the
     *  older getOperationMode answer, used when getDriveMode gives nothing. */
    static final int SHARK_DM = 100;

    /** getOperationMode in the Sealion 7's numbers (0 Normal, 1 Eco, 2 Sport, 3 Snow), or TERRAIN.
     *  The Shark 6 reads 1 Eco, 2 Sport, 3 Normal and 0 for every terrain mode (pvandenh switched
     *  through them parked and sent a report in each, #57, 19 Dec: P5TVHU Sand, TTSHER Snow,
     *  BJ4W7P Mountain, SXVRDH Mud). Only for names and colours. MIN_VALUE = unknown. */
    static int modeCanon(int raw) {
        if (Trips.CAR == CarModel.SHARK_6) {
            if (raw > SHARK_DM) {
                switch (raw - SHARK_DM) {
                    case 1: return 0;
                    case 2: return 1;
                    case 3: return 2;
                    case 4: return 3;
                    case 5: return SAND;
                    case 6: return MUD;
                    case 7: return MOUNTAIN;
                    case 9: return WADING;
                    case 23: return RAGE;
                    default: return TERRAIN;   // a mode not seen yet: still the car's own, not road
                }
            }
            switch (raw) {
                case 0: return TERRAIN;
                case 1: return 1;
                case 2: return 2;
                case 3: return 0;
                default: return Integer.MIN_VALUE;
            }
        }
        if (!Trips.CAR.driveModes) return Integer.MIN_VALUE;   // another car's numbers
        return raw >= 0 && raw <= 3 ? raw : Integer.MIN_VALUE;
    }

    /** The look a mode shares: the Shark's terrain modes take Terrain's amber, Rage Sport's red. */
    static int family(int raw) {
        int m = modeCanon(raw);
        if (m == SAND || m == MUD || m == MOUNTAIN || m == WADING) return TERRAIN;
        return m == RAGE ? 2 : m;
    }

    /** The battery % colour, as the car's own display does it (#53, pama84): yellow at 20% and
     *  under, red at 10% and under, else def. */
    /** MainActivity.WARN, the app's yellow. */
    static final int SOC_LOW = 0xFFF2B65A;

    static int socColor(int soc, int def) {
        if (soc < 0) return def;
        return soc <= 10 ? 0xFFFF4D3D : soc <= 20 ? SOC_LOW : def;
    }

    /** Regen level as getEnergyFeedback reads it: 2 Standard, 3 High. Null = unknown. */
    static String regenKey(int r) {
        return r == 2 ? "pure_regen_standard" : r == 3 ? "pure_regen_high" : null;
    }

    /**
     * This drive's motor energy, added up by the service once a second while the car is in gear
     * or moving (NagService.energyLoop). A gap over 5 s is skipped, not guessed. A drive ends
     * after 10 minutes parked: the next move starts a new one. Each step also goes into the
     * by-mode totals (stats).
     */
    static final class Energy {
        static final long GAP_MS = 5_000, NEW_DRIVE_MS = 10 * 60_000L;
        double outKwh, inKwh, km;
        float peakOut, peakIn;
        /** This drive's top speed in km/h (Pama's ask on #53). 0 until it moves. */
        float topSpeed;
        long last = -1, lastMove = -1;
        final Stats stats;

        Energy(Stats stats) {
            this.stats = stats;
        }

        /** kw: drive +, regen -. mode/regen as the car reads them (Integer.MIN_VALUE = unknown). */
        synchronized void add(float kw, float speed, int mode, int regen, long now) {
            if (Float.isNaN(kw)) return;
            boolean moving = !Float.isNaN(speed) && speed >= 1;
            if (moving && lastMove >= 0 && now - lastMove > NEW_DRIVE_MS) reset();
            if (last >= 0 && now > last && now - last <= GAP_MS) {
                long dt = now - last;
                double e = kw * dt / 3_600_000.0;
                double d = moving ? speed * dt / 3_600_000.0 : 0;
                double o = e > 0 ? e : 0, in = e < 0 ? -e : 0;
                outKwh += o;
                inKwh += in;
                km += d;
                if (stats != null) stats.add(mode, regen, d, o, in);
            }
            last = now;
            if (moving) lastMove = now;
            if (kw > peakOut) peakOut = kw;
            if (-kw > peakIn) peakIn = -kw;
            if (!Float.isNaN(speed) && speed < SPEED_MAX && speed > topSpeed) topSpeed = speed;
        }

        synchronized void reset() {
            outKwh = inKwh = km = 0;
            peakOut = peakIn = topSpeed = 0;
            last = -1;
        }

        /** How much of what went out came back through regen, in %. -1 until there's enough. */
        synchronized int backPct() {
            return Live.backPct(outKwh, inKwh);
        }
    }

    /** Above this a speed reading is the car's "no data" filler, not a speed. */
    static final float SPEED_MAX = 300;

    // ---- kW or PS (#53). The car gives kW; PS is metric horsepower, 1 kW = 1.35962 PS.
    static final String KEY_PS = "live_ps";
    static final double PS_PER_KW = 1.35962;

    /** A power figure in the unit the owner picked. NaN stays NaN. */
    static float power(float kw, boolean ps) {
        return ps ? (float) (kw * PS_PER_KW) : kw;
    }

    /** Mini window, "Home screen only" (#53): shown when the home screen is in front. When the
     *  app in front can't be known (no usage access yet) it shows, as it did before. */
    static boolean miniShown(boolean homeOnly, String front, String home) {
        if (!homeOnly || front == null || home == null) return true;
        return front.equals(home);
    }

    // ---- Which side the driver sits (#53, pama84 21 Dec): Live's settings button goes on the
    // driver's side, top right on right-hand drive cars (as it always was), bottom left on
    // left-hand drive. The screen's language can't tell (the owner's AU car is en-US), so it goes
    // by BYD's own market props, then the time zone, and the owner's switch beats both.
    static final String KEY_DRIVER_SIDE = "live_driver_side";
    static final int SIDE_AUTO = 0, SIDE_LEFT = 1, SIDE_RIGHT = 2;
    /** Dialling codes of right-hand drive countries (persist.sys.byd.countrycode holds one). */
    private static final String[] RHD_CODES = {
            "44", "353", "61", "64", "81", "66", "60", "65", "91", "27", "852", "853", "62", "673", "94",
            "92", "880", "977", "975", "960", "254", "255", "256", "260", "263", "264", "266", "267",
            "268", "230", "248", "356", "357", "670", "675", "677", "679", "685", "676", "592", "597",
            "1876", "1868", "1246", "1242", "1441", "1345", "1284", "1340", "1758", "1784", "1473",
            "1767", "1869", "1268", "1264", "500", "290"};
    /** Time zones of right-hand drive places, for a car without BYD's props. */
    private static final String[] RHD_ZONES = {
            "Australia/", "Pacific/Auckland", "Pacific/Chatham", "Pacific/Fiji", "Pacific/Port_Moresby",
            "Pacific/Guadalcanal", "Pacific/Apia", "Pacific/Tongatapu", "Europe/London", "Europe/Dublin",
            "Europe/Isle_of_Man", "Europe/Jersey", "Europe/Guernsey", "Europe/Malta", "Asia/Nicosia",
            "Europe/Nicosia", "Asia/Famagusta", "Asia/Tokyo", "Asia/Bangkok", "Asia/Kuala_Lumpur",
            "Asia/Kuching", "Asia/Singapore", "Asia/Kolkata", "Asia/Calcutta", "Asia/Hong_Kong",
            "Asia/Macau", "Asia/Jakarta", "Asia/Makassar", "Asia/Jayapura", "Asia/Pontianak",
            "Asia/Brunei", "Asia/Colombo", "Asia/Karachi", "Asia/Dhaka", "Asia/Kathmandu",
            "Asia/Thimphu", "Asia/Dili", "Indian/Maldives", "Indian/Mauritius", "Indian/Mahe",
            "Africa/Johannesburg", "Africa/Nairobi", "Africa/Dar_es_Salaam", "Africa/Kampala",
            "Africa/Lusaka", "Africa/Harare", "Africa/Windhoek", "Africa/Maseru", "Africa/Gaborone",
            "Africa/Mbabane", "America/Jamaica", "America/Port_of_Spain", "America/Barbados",
            "America/Nassau", "America/Guyana", "America/Paramaribo", "Atlantic/Bermuda",
            "Atlantic/Stanley", "Atlantic/St_Helena"};

    /** Does the driver sit on the left? area = persist.sys.area_prefix ("au", "eu"), code =
     *  persist.sys.byd.countrycode (a dialling code), zone = the car's time zone id, saved = the
     *  owner's switch (SIDE_*; anything else = auto). With nothing to go on: right, as before. */
    static boolean driverLeft(String area, String code, String zone, int saved) {
        if (saved == SIDE_LEFT) return true;
        if (saved == SIDE_RIGHT) return false;
        String c = code == null ? "" : code.trim();
        if (c.matches("[0-9]{1,4}")) {
            for (String r : RHD_CODES) if (r.equals(c)) return false;
            return true;
        }
        if ("au".equalsIgnoreCase(area == null ? "" : area.trim())) return false;
        String z = zone == null ? "" : zone.trim();
        if (z.indexOf('/') < 0 || z.startsWith("Etc/")) return false;
        for (String r : RHD_ZONES) if (r.endsWith("/") ? z.startsWith(r) : z.equals(r)) return false;
        return true;
    }

    /** The mini window's card colour at a solidness of 20..100 %. */
    static int miniBg(int solidPct) {
        int a = Math.round(Math.max(20, Math.min(100, solidPct)) * 255 / 100f);
        return (a << 24) | 0x101114;
    }

    /** Regen side of the power dials, in kW: 150 kW, or 200 PS when showing PS (#53: the
     *  Sealion 7 regenerates up to about 150 kW, pama84-spec). */
    static float regenDialMax(boolean ps) {
        return ps ? (float) (200 / PS_PER_KW) : 150;
    }

    /** Top of the speed dial: 200, 220 on all-wheel drive (215 km/h top speed), 260 once the
     *  needle gets within 10 of it. */
    static int speedDialMax(boolean awd, float speed) {
        int max = awd ? 220 : 200;
        return !Float.isNaN(speed) && speed > max - 10 ? 260 : max;
    }

    /** psWord: PS (KM in Polish), from the strings. */
    /** The power as a figure, with a minus while regen braking (#53, pama84; the dash's hub
     *  already had it): "-42", "118", "0". */
    static String powerFigure(float kw, boolean ps) {
        long v = Math.round(Math.abs(power(kw, ps)));
        return (kw < 0 && v > 0 ? "\u2212" : "") + v;
    }

    static String powerUnit(boolean ps, String psWord) {
        return ps ? psWord : "kW";
    }

    /** "Top 128 km/h  ·  Peak 142 kW  ·  Regen 45 kW" for this drive, "" before it has moved. */
    static String peaks(float topSpeed, float peakOut, float peakIn, boolean ps, String psWord, String top, String peak, String regen) {
        if (topSpeed < 1 && peakOut < 1) return "";
        StringBuilder b = new StringBuilder();
        if (topSpeed >= 1) b.append(top).append(' ').append(Math.round(topSpeed)).append(" km/h");
        String u = powerUnit(ps, psWord);
        if (peakOut >= 1) {
            if (b.length() > 0) b.append("  ·  ");
            b.append(peak).append(' ').append(Math.round(power(peakOut, ps))).append(' ').append(u);
        }
        if (peakIn >= 1) {
            if (b.length() > 0) b.append("  ·  ");
            b.append(regen).append(' ').append(Math.round(power(peakIn, ps))).append(' ').append(u);
        }
        return b.toString();
    }

    static int backPct(double out, double in) {
        if (out < 0.02) return -1;
        return (int) Math.round(in / out * 100);
    }

    /** Motor kWh per 100 km (out less what regen gave back). -1 under 1 km. */
    static float per100(double km, double out, double in) {
        if (km < 1) return -1;
        return (float) ((out - in) / km * 100);
    }

    /** This drive's use as the dash and the mini window show it (#89). */
    static final class DriveUse {
        /** kWh/100 km, -1 until there's a kilometre to go on. */
        float per100 = -1;
        /** The distance shown with it. */
        float km;
        /** The motor-only figure, for a second line under the car's: -1 = no second line. */
        float motor100 = -1;
        /** per100 and km are the car's own trip counter's. */
        boolean car;
    }

    /**
     * #89: the car's own trip counter first, the same figure as the Trips tab's This trip. It
     * counts everything that left the battery, aircon and all; the app's own sum (Energy) only
     * counts the motor, so on prochford783's drive the dash said 16.4 and the Trips tab 21.4.
     * The motor figure stays as a second line. trip = NagService.tripNow: not used while it is
     * the last drive's counters read again (stale) or read back from the file and not yet seen
     * going on (unseen), nor under a km or without a kWh figure; then it's the motor, as before.
     */
    static DriveUse driveUse(Trips.Trip trip, double motorKm, double out, double in) {
        DriveUse u = new DriveUse();
        float motor = per100(motorKm, out, in);
        float carUse = trip == null || trip.stale || trip.unseen ? Float.NaN : trip.efficiency();
        if (!Float.isNaN(carUse)) {
            u.car = true;
            u.per100 = carUse;
            u.km = trip.km;
            u.motor100 = motor;
        } else {
            u.per100 = motor;
            u.km = (float) motorKm;
        }
        return u;
    }

    /** This drive against recent (or the car's lifetime) use, for the dash and the Live page. */
    static final class Compare {
        /** kWh/100 km; mine -1 until there's a kilometre to go on, ref NaN when the car gives none. */
        float mine = -1, ref = Float.NaN, diff = Float.NaN;

        boolean hasMine() {
            return mine >= 0;
        }

        boolean hasDiff() {
            return !Float.isNaN(diff);
        }

        /** Under half a kWh either way counts as the same. */
        boolean same() {
            return Math.abs(diff) < 0.5f;
        }

        /** The marker's place on the scale, 0 to 1: the middle is "the same", each end 4 kWh/100
         *  better or worse. */
        float place() {
            return 0.5f + Math.max(-1f, Math.min(1f, diff / 4f)) / 2f;
        }
    }

    static Compare compare(float mine, float ref) {
        Compare c = new Compare();
        c.mine = mine;
        c.ref = ref;
        if (mine >= 0 && consumptionOk(ref)) c.diff = mine - ref;
        return c;
    }

    /** Totals per drive mode and regen level, kept across drives (saved by the service), so
     *  Normal, Eco and Sport, Standard and High regen can be set side by side. */
    static final class Stats {
        /** key = mode * 10 + regen; {km, out kWh, in kWh} */
        final java.util.TreeMap<Integer, double[]> rows = new java.util.TreeMap<>();
        boolean changed;

        static int key(int mode, int regen) {
            return mode * 10 + regen;
        }

        /** One number per mode for filing: a Shark's older getOperationMode answer (1 Eco,
         *  2 Sport, 3 Normal), from before 0.10.20 or when getDriveMode gives nothing, goes
         *  under its getDriveMode number, so Normal isn't split over two rows. */
        static int fileMode(int mode) {
            if (Trips.CAR != CarModel.SHARK_6) return mode;
            switch (mode) {
                case 1: return SHARK_DM + 2;
                case 2: return SHARK_DM + 3;
                case 3: return SHARK_DM + 1;
                default: return mode;
            }
        }

        synchronized void add(int mode, int regen, double km, double out, double in) {
            if (modeKey(mode) == null || regenKey(regen) == null) return;
            mode = fileMode(mode);
            double[] r = rows.get(key(mode, regen));
            if (r == null) rows.put(key(mode, regen), r = new double[3]);
            r[0] += km;
            r[1] += out;
            r[2] += in;
            changed = true;
        }

        synchronized String save() {
            StringBuilder b = new StringBuilder();
            for (java.util.Map.Entry<Integer, double[]> e : rows.entrySet()) {
                double[] r = e.getValue();
                b.append(e.getKey()).append(':').append(r[0]).append(':').append(r[1]).append(':').append(r[2]).append(';');
            }
            changed = false;
            return b.toString();
        }

        synchronized void load(String s) {
            rows.clear();
            if (s == null) return;
            for (String part : s.split(";")) {
                String[] f = part.split(":");
                if (f.length != 4) continue;
                try {
                    rows.put(Integer.parseInt(f[0]), new double[]{Double.parseDouble(f[1]),
                            Double.parseDouble(f[2]), Double.parseDouble(f[3])});
                } catch (NumberFormatException ignored) {
                }
            }
        }

        /** A copy, for the screen: {mode, regen, km, out, in} per row, most driven first. */
        synchronized java.util.List<double[]> list() {
            // Rows saved before fileMode existed are merged here, not rewritten.
            java.util.Map<Integer, double[]> merged = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<Integer, double[]> e : rows.entrySet()) {
                double[] r = e.getValue();
                int mode = fileMode(e.getKey() / 10), regen = e.getKey() % 10;
                double[] m = merged.get(key(mode, regen));
                if (m == null) merged.put(key(mode, regen), new double[]{mode, regen, r[0], r[1], r[2]});
                else { m[2] += r[0]; m[3] += r[1]; m[4] += r[2]; }
            }
            java.util.List<double[]> out = new java.util.ArrayList<>(merged.values());
            out.sort((a, b) -> Double.compare(b[2], a[2]));
            return out;
        }
    }

    static final Stats stats = new Stats();
    /** The one running count, fed by the service. */
    static final Energy drive = new Energy(stats);

    /** The car's drive configuration (AdasClient.driveConfig) in the words of BYD's own data
     *  app, which sends it on as the car's motor layout: 1 front drive, 2 dual drive, 3 rear
     *  drive, 4 four-wheel drive, 5 front drive with two motors (hybrids), 0 not known. The
     *  owner's rear-drive car reads 3 in every snapshot. No all-wheel-drive car has been read
     *  yet: the car report prints the figure so the first one settles it. */
    static final int DRIVE_FRONT = 1, DRIVE_DUAL = 2, DRIVE_REAR = 3, DRIVE_FOUR = 4, DRIVE_FRONT_TWO = 5;

    /** All-wheel drive? Yes when the car's drive configuration says a motor on each axle, or
     *  when the drive shows it: a front-motor speed, or more power than one rear motor has
     *  (230 kW). The second way alone got the all-wheel-drive cars in #53 wrong: they give no
     *  motor speed either (8191, like the rear-drive car), and one peaked at 192 kW. It stays,
     *  as that much power is all-wheel drive whatever the configuration turns out to read. */
    static boolean awd(int driveConfig, float motorRaw, float peakOut) {
        return driveConfig == DRIVE_DUAL || driveConfig == DRIVE_FOUR
                || rpmOk(motorRaw) && motorRaw > 0 || peakOut > 240;
    }

    /** Rear-wheel drive, to write under the car on the Live page? Only on the car's own word
     *  (3), and not when the drive itself shows a second motor. When the car hasn't said, the
     *  page says neither: an all-wheel-drive car that answers something else isn't called
     *  rear-wheel drive (#53). */
    static boolean rwd(int driveConfig, float motorRaw, float peakOut) {
        return driveConfig == DRIVE_REAR && !awd(driveConfig, motorRaw, peakOut);
    }

    /** For the car report: the drive configuration in words, "" for a figure not in BYD's list. */
    static String driveWord(int driveConfig) {
        switch (driveConfig) {
            case 0: return "not known to the car";
            case DRIVE_FRONT: return "front-wheel drive";
            case DRIVE_DUAL: return "dual drive";
            case DRIVE_REAR: return "rear-wheel drive";
            case DRIVE_FOUR: return "four-wheel drive";
            case DRIVE_FRONT_TWO: return "front-wheel drive, two motors";
            default: return "";
        }
    }

    /** Where the power dial ends, kW: 250 with one motor (the rear-drive car has 230), 400 with
     *  two (390), or once the drive itself has gone past what one motor gives. */
    static float driveDialMax(boolean awd, float kwNow, float peakOut) {
        return awd || Math.max(peakOut, Float.isNaN(kwNow) ? 0 : kwNow) > 245 ? 400 : 250;
    }

    /** Where the charging dial ends, kW: 25 on AC (the car takes 11 at most), 250 on a fast
     *  charger (the big-battery car takes up to 230, see Trips.BIG_PACK_KW). */
    static float chargeDialMax(float kw) {
        return kw > 22 ? 250 : 25;
    }

    // ---- Live on the dash (LiveDash)

    /** The dash's navigation display, which the car's cluster service keeps in Settings.Global
     *  for any app to read: 1 off, 2 simple, 3 small, 4 full (BYDAutoInstrumentDevice.NAV_*, the
     *  same four the car's own Instrument settings page offers). The owner's car read 4 with
     *  Full picked there (16 Dec 2026). The dash shows a picture of ours only inside that
     *  display. Nothing is written here: the app only reads it. */
    static final String NAV_MODE_KEY = "moet_extension_navi_display_mode";
    static final int NAV_OFF = 1, NAV_SIMPLE = 2, NAV_SMALL = 3, NAV_FULL = 4;

    /** For the car report: the navigation display in words, "" for a figure not in BYD's list. */
    static String navWord(int mode) {
        switch (mode) {
            case NAV_OFF: return "off";
            case NAV_SIMPLE: return "simple";
            case NAV_SMALL: return "small";
            case NAV_FULL: return "full";
            default: return "";
        }
    }

    /** Ask the dash for its full navigation display? Only when Live on the dash is wanted and the
     *  car keeps the setting at something else. The picture is drawn for the full size, the one
     *  it was measured at on the owner's car (17 Dec 2026). */
    static boolean navAsk(boolean wanted, int nav) {
        return wanted && nav >= NAV_OFF && nav < NAV_FULL;
    }

    /** Live on the dash is switched off: the size to put back (was = what it read before the app
     *  asked for full), 0 for none. Only while it still reads full: a size the driver has picked
     *  since is the driver's. */
    static int navBack(int was, int nav) {
        return nav == NAV_FULL && was >= NAV_OFF && was < NAV_FULL ? was : 0;
    }

    /** After an ask for a size the app reads the setting back every 1.5 s (the command gets no
     *  answer). It sends up to NAV_SENDS times, a look apart, and keeps looking for NAV_LOOKS
     *  looks (30 s) before it gives up: a car can take longer to move the setting than the
     *  sends take to go out (9CR8SX: not moved after 13 s). */
    static final int NAV_SENDS = 3, NAV_LOOKS = 20;

    /** Send the size (again) at this look? sends = how many have gone out. */
    static boolean navSend(int sends) {
        return sends < NAV_SENDS;
    }

    /** Stop waiting for the dash? look = this look's number, from 1. */
    static boolean navGiveUp(int look) {
        return look > NAV_LOOKS;
    }

    /** The message for a navigation display size, as the car's own Instrument settings page sends
     *  it to the cluster service (BYDAutoInstrumentDevice.setInsNaviDisplayMode): navigation,
     *  "set mode", data type 30, the size. Keys and values in step. */
    static final String[] NAV_MESSAGE_KEYS = {"msgType", "subtype", "DataType", "mode"};

    static int[] navMessage(int mode) {
        return new int[]{3, 3, 30, mode};
    }

    /** The kinds of window LiveDash can put on the dash display. */
    static final int DASH_WINDOW = 1, DASH_DISPLAY = 2, DASH_OVERLAY = 3;

    /** Which kinds to try, in order. BYD's own dash map is a presentation window, and of two
     *  presentation windows the one added last is on top (ours showed on 17 Dec 2026 because
     *  it was added after the map), so a map put up again later would cover ours. An app
     *  overlay ("display over other apps", the quick button's permission) is above every
     *  presentation window whenever it was added, so it goes first when the app may draw one.
     *  CarPlay's and Android Auto's dash maps are system windows, above both. */
    static int[] dashWays(boolean overlayAllowed) {
        return overlayAllowed ? new int[]{DASH_OVERLAY, DASH_WINDOW, DASH_DISPLAY} : new int[]{DASH_WINDOW, DASH_DISPLAY};
    }

    /** Above the phone's map too: an accessibility overlay, which only the app's accessibility
     *  service (NagAccess) can add. Never in dashWays: it needs that service, see LiveDash.show. */
    static final int DASH_TOP = 4;

    /** May the picture be up? focus = whose map has the dash (0 and 1 BYD's, 2 CarPlay, 3 Android
     *  Auto). Over a phone's map only when the owner chose that and the service is there (top). */
    static boolean dashUp(boolean carAnswers, int focus, boolean top) {
        return carAnswers && (focus <= 1 || top);
    }

    /** Android's list of enabled accessibility services (colon-separated, null when empty) with
     *  ours put in or taken out. Everybody else's stay, in the order they were. ours = the full
     *  name to write; it may stand in the list in either spelling (pkg/.Name, pkg/pkg.Name). */
    static String accessList(String list, String pkg, String cls, boolean in) {
        StringBuilder out = new StringBuilder();
        String full = pkg + "/" + pkg + "." + cls, brief = pkg + "/." + cls;
        for (String s : (list == null || list.equals("null") ? "" : list).split(":")) {
            if (s.isEmpty() || s.equals(full) || s.equals(brief)) continue;
            out.append(out.length() == 0 ? "" : ":").append(s);
        }
        if (in) out.append(out.length() == 0 ? "" : ":").append(full);
        return out.toString();
    }

    /** Is ours in that list, in either spelling? */
    static boolean accessListed(String list, String pkg, String cls) {
        for (String s : (list == null ? "" : list).split(":")) {
            if (s.equals(pkg + "/" + pkg + "." + cls) || s.equals(pkg + "/." + cls)) return true;
        }
        return false;
    }

    /** How long after a car start the picture is put up afresh, ms: the first look, and the later
     *  one for a presentation window. */
    static final long[] DASH_AFRESH_MS = {5_000, 30_000};

    /** At a car start, is the picture taken down and put straight back up at this look (0 the
     *  first, 1 the later one)? The first, always: a picture left from before the car slept may
     *  no longer be on the dash. The later one only for a presentation window, which BYD's map
     *  covers if the map is put up after it. */
    static boolean dashAfresh(int look, boolean overlay) {
        return look == 0 || look == 1 && !overlay;
    }

    /** Where Live on the dash stands, for the tester line on the Live page and the car report.
     *  how = the kind of window that is up, null when none is; why = what the last try to put
     *  one up ran into, null when nothing has; nav = NAV_MODE_KEY, MIN_VALUE when the car
     *  doesn't keep it. */
    static String dashState(boolean wanted, String how, boolean carAnswers, int focus, String why, int nav) {
        String s;
        if (!wanted) {
            s = "off";
        } else if (how != null) {
            s = how;
        } else if (focus > 1) {
            s = "waiting, map " + focus;          // the phone's map has the dash (2 CarPlay, 3 Android Auto)
        } else if (!carAnswers) {
            s = "waiting for the car";
        } else {
            s = why == null ? "starting" : why;
        }
        return nav == Integer.MIN_VALUE ? s : s + ", nav " + nav;
    }

    /** Colour of each drive mode: Normal white, Eco a cool green, Sport red, Snow ice blue. */
    static int modeColor(int mode) {
        switch (family(mode)) {
            case 1: return 0xFF5ED6A9;
            case 2: return 0xFFFF4D3D;
            case 3: return 0xFF7CC8FF;
            case TERRAIN: return 0xFFE8B45A;
            default: return 0xFFF2F2F2;
        }
    }

    /** The dash is in its day colours: Android's night bit (0x30 of Configuration.uiMode) reads
     *  "not night" (0x10). On the owner's car that bit follows sunrise and sunset (night mode
     *  "auto", read 17 Dec 2026), as BYD's own screens do. Night, or not known, is the dark
     *  picture: a light picture on a dark dash would glare at night, a dark one on a light
     *  dash only looks odd. */
    static boolean dashDay(int uiMode) {
        return (uiMode & 0x30) == 0x10;
    }

    static DashLook dashLook(boolean day) {
        return day ? DashLook.DAY : DashLook.NIGHT;
    }

    /** The colours of the picture on the dash, one set for night and one for day. */
    static final class DashLook {
        /** The picture as it has always been, on black, for the dash's dark theme. */
        static final DashLook NIGHT = new DashLook(false);
        /** For the dash's light theme: on the grey BYD's own dash map has by day (0xDFE1E3, read
         *  off the owner's car on 17 Dec 2026), with each colour darkened until it reads on it.
         *  The figure after a day colour is its contrast against that grey. */
        static final DashLook DAY = new DashLook(true);

        final boolean day;
        /** What the whole picture sits on. */
        final int bg;
        /** Figures; labels and units; ticks and outlines (never text). */
        final int text, sub, dim;
        /** The arc's hairline, and the fainter ring inside it. */
        final int track, inner;
        /** The top of the power range: ticks and fill; that stretch of the track; its figures. */
        final int red, redZone, redFigure;
        /** Regen orange: fills; text. */
        final int accent, accentText;
        /** The regen side: ticks; small figures; the track's tint at regen High. */
        final int regenTick, regenFigure, regenHigh;
        /** The bar across the tip of the fill, and how strong the glow around it is (0-255). */
        final int marker, glow;

        private DashLook(boolean day) {
            this.day = day;
            bg = day ? 0xFFDFE1E3 : 0xFF000000;
            text = day ? 0xFF16181C : 0xFFF4F5F7;          // 13.6:1
            sub = day ? 0xFF555B63 : 0xFF9BA0A8;           // 5.2:1
            dim = day ? 0xFF7A8088 : 0xFF6B7078;           // 3.0:1
            track = day ? 0xFFB4B9BF : 0xFF2C2E33;
            inner = day ? 0xFFCDD1D5 : 0xFF17181B;
            red = day ? 0xFFCF2217 : 0xFFFF3B30;           // 4.1:1
            redZone = day ? 0x99CF2217 : 0x66FF3B30;
            redFigure = 0xFFB0443C;                        // 4.3:1 by day, 3.7:1 on black
            accent = day ? 0xFFC9520A : 0xFFE2620E;        // 3.4:1
            accentText = day ? 0xFFA03E06 : 0xFFF2894A;    // 5.0:1
            regenTick = day ? 0xFFA8754F : 0xFF6B4A33;     // 3.0:1
            regenFigure = day ? 0xFF8F5326 : 0xFFB0764E;   // 4.7:1
            regenHigh = day ? 0xB3C9520A : 0x80E2620E;
            marker = day ? 0xFF16181C : 0xFFFFFFFF;
            glow = day ? 56 : 110;
        }

        /** Colour of each drive mode. Night: Normal white, Eco a cool green, Sport red, Snow ice
         *  blue (modeColor). Day: Normal is the ink, the other three darkened for the grey. */
        int mode(int mode) {
            if (!day) return modeColor(mode);
            switch (family(mode)) {
                case 1: return 0xFF0B7552;   // 4.3:1
                case 2: return 0xFFCF2217;   // 4.1:1
                case 3: return 0xFF1670B8;   // 4.0:1
                case TERRAIN: return 0xFF8A5600;
                default: return text;
            }
        }
    }

    /** Motor speed: 8191 (all ones) = none, seen on the owner's RWD. */
    static boolean rpmOk(float raw) {
        return !Float.isNaN(raw) && raw >= 0 && raw < 8000;
    }

    /** kWh/100km: 102.3 / 0 = no data, as the lifetime figure. */
    static boolean consumptionOk(float v) {
        return !Float.isNaN(v) && v >= 5 && v <= 60;
    }

    /** Tyres: the car gives tenths of whatever unit its own tyre page uses (bar, psi or kPa):
     *  442 = 44.2 psi on the owner's car. 0 and all-ones = nothing. */
    static float tyre(float raw) {
        if (Float.isNaN(raw) || raw <= 0 || raw >= 10000) return Float.NaN;
        return raw / 10f;
    }

    static String tyreText(float raw) {
        float v = tyre(raw);
        if (Float.isNaN(v)) return "–";
        return v >= 100 ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.US, "%.1f", v);
    }

    static boolean tyreTempOk(float c) {
        return !Float.isNaN(c) && c > -40 && c < 120;
    }

    /** Range the charge is adding per hour at this power and this driving: kW over kWh/100km.
     *  -1 when either isn't known. (Power at the car, so a little over what reaches the battery.) */
    static int kmPerHour(float kw, float per100) {
        if (Float.isNaN(kw) || kw <= 0 || kw > 400 || !consumptionOk(per100)) return -1;
        return Math.round(kw / per100 * 100f);
    }

    /** Charging view or driving view: a charging plug in (AC, DC or both). V2L is not charging. */
    static boolean charging(int plug) {
        return plug >= 1 && plug <= 3;
    }
}
