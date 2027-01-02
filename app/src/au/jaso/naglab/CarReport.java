package au.jaso.naglab;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Car report: everything we need to sort out "it doesn't work on my car" from a GitHub issue.
 * Firmware and BYD app versions, which command numbers this car uses (and whether they differ
 * from the AU car the app was built on), the raw readings of every setting the app touches,
 * and the app's own state. Read-only: it never writes to the car.
 *
 * Saved to /sdcard/Android/data/au.jaso.naglab/files/car-report.txt (adb pull) and shown on
 * screen. No VIN, serial numbers, MAC addresses or phone names go in it; for #50 the phone section
 * names each paired phone by its role ("driver 1's phone", "other phone 1") and the last 4 of
 * its address.
 */
final class CarReport {
    static final String FILE = "car-report.txt";

    /** Readings in the report: the getters the app uses plus two BYD diagnostics. */
    private static final String[] READS = {
            "getLaneAssistType", "getTsrLitSpdChgSwitchState",
            "getIntelligentSpeedLimitAlert2D5State", "getIntelligentSpeedLimitAlert2B4State",
            "getCpdStatus", "getCpdDelayStatus", "getFrontTrafficBrakeAlertState",
            "getEmergencyLaneAssistance32FState", "getEmergencyLaneAssistance2F0State",
            "getAiEmergencyBrakeState", "getDmsSwitchStatus", "getADASOnlineState",
    };

    private static final Pattern PROP_KEEP = Pattern.compile(
            "^(ro\\.build\\.|ro\\.product\\.|ro\\.board\\.|ro\\.hardware|ro\\.vendor\\.build\\.)"
                    + "|version|region|country|market|area|sw|hw|carconfig|car_type|cartype"
                    // which model the car says it is (ro.vehicle.type, persist.sys.AutoType and the
                    // head unit's variant, 208 on the owner's Sealion 7): CarModel goes by the
                    // software version's first number, so far on one Shark 6's word
                    + "|vehicle\\.type|autotype|hut\\.variant");
    /** Command names that have to do with seats (positions, memory, the motors). */
    static final Pattern SEAT_CMD = Pattern.compile("(?i)seat|chair|mechanism|memory");
    /** Settings.Global names that have to do with the dash (moet_extension_navi_* on the Sealion 7). */
    static final Pattern DASH_SETTING = Pattern.compile("(?i)moet|cluster|instrument|navi|dashboard");
    /** Never in the report, whatever the value: a navigation setting can hold a place. */
    private static final Pattern DASH_DROP = Pattern.compile("(?i)addr|home|work|lat|lon|dest|poi|name|phone|city|street|route");
    /** Only plain numbers and switches: a setting holding text could be anything. */
    private static final Pattern DASH_VALUE = Pattern.compile("^(-?[0-9][0-9.]{0,11}|true|false)$");

    /** A Settings.Global row that goes in the report's dash list. */
    static boolean dashSetting(String name, String value) {
        return name != null && value != null && DASH_SETTING.matcher(name).find() && !DASH_DROP.matcher(name).find()
                && DASH_VALUE.matcher(value).matches();
    }
    private static final Pattern PROP_DROP = Pattern.compile(
            "serial|vin|imei|iccid|imsi|mac|addr|bt\\.name|ssid|phone|token|key|password|user");

    private CarReport() {
    }

    /** Is the boot receiver still switched on (BYD's Disable Autostart switches it off)? */
    private static String bootReceiver(Context c) {
        int s;
        try {
            s = c.getPackageManager().getComponentEnabledSetting(
                    new android.content.ComponentName(c, BootReceiver.class));
        } catch (RuntimeException e) {
            return "can't tell (" + e.getClass().getSimpleName() + ")";
        }
        boolean off = s == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                || s == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
        long fixed = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getLong(NagService.KEY_BOOT_FIXED, 0);
        return (off ? "OFF (the car's Disable Autostart list)" : "on")
                + (fixed > 0 ? ", last switched back on " + EventLog.stamp(fixed) : "");
    }

    /** Builds the report (blocking, up to ~10 s), saves it, returns {summary, path or error}. */
    static String[] make(Context c) {
        StringBuilder top = new StringBuilder(), rest = new StringBuilder();
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date());

        top.append("Nag Killer car report\n");
        top.append("app      ").append(version(c, c.getPackageName())).append('\n');
        top.append("time     ").append(now).append('\n');
        top.append("model    ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" / ").append(Build.PRODUCT).append(" / ").append(Build.DEVICE).append('\n');
        top.append("build    ").append(Build.DISPLAY).append('\n');
        // Android says the same thing on every BYD the app runs on, so which car this is taken
        // for goes by BYD's own software version: say both. The battery is what that model was
        // sold with, not the size the app works with: on a car sold with two, that one is only
        // settled once the Charging or Health page has been opened.
        String fw = bydSoftware();
        boolean classic = D50fProbe.looksLikeClassicSdk();
        if (classic) {
            top.append("car      NOT the Sealion 7 family: BYD classic SDK head unit (").append(Build.MODEL)
                    .append("), BYD software ").append(fw.isEmpty() ? "not given" : fw).append('\n');
        } else {
            top.append("car      taken for a ").append(Trips.CAR.name).append(" (battery new: ").append(Trips.CAR.sizes())
                    .append(" kWh), BYD software ").append(fw.isEmpty() ? "not given" : fw).append('\n');
        }
        // 0.10.23: which reports are one car (random, CarId), and the last BYD software update seen
        top.append(CarId.line(NagService.carId(c))).append('\n');
        String change = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(CarId.KEY_CHANGE, null);
        top.append("software ").append(change == null ? "no BYD software change seen (looked for since 0.10.23)" : change).append('\n');
        top.append("android  ").append(Build.VERSION.RELEASE).append(" (API ")
                .append(Build.VERSION.SDK_INT).append("), patch ")
                .append(Build.VERSION.SECURITY_PATCH).append('\n');
        top.append("adapter  ").append(version(c, "com.ts.appservice.caradapter")).append('\n');
        File jar = new File(Codes.JAR);
        top.append("library  ").append(Codes.JAR).append(jar.canRead() ? "  " + jar.length() + " bytes, "
                + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(jar.lastModified()))
                : "  NOT READABLE").append('\n');

        // Driver profiles: counts only, never names (the report gets shared).
        top.append("drivers  ").append(Drivers.count(c)).append(", driving: ")
                .append(Drivers.current(c)).append('\n');

        // D63: can this D50F have seat memory? This high up so the collector's limit can't cut it.
        if (classic) {
            try {
                top.append('\n').append(D50fSeats.report(c));
            } catch (Throwable t) {
                top.append("\nSeats on this car (D50F) failed: ").append(t).append('\n');
            }
            try {
                top.append('\n').append(D50fLights.report(c));
            } catch (Throwable t) {
                top.append("\nLights on this car (D50F) failed: ").append(t).append('\n');
            }
            try {
                top.append('\n').append(D50fPhones.report(c));
            } catch (Throwable t) {
                top.append("\nPhones on this car (D50F) failed: ").append(t).append('\n');
            }
        }

        Codes codes = Codes.get();
        top.append("\nCommand numbers: ").append("car".equals(codes.source)
                ? "read from this car (" + codes.assist.size() + " commands)"
                : "BUILT-IN AU numbers, couldn't read the car's list: " + codes.error).append('\n');
        top.append("writes   ").append(CarFamily.reportLine("car".equals(codes.source), Build.PRODUCT,
                Build.VERSION.SDK_INT)).append('\n');
        int moved = 0;
        for (String[] p : AdasClient.BUILT_IN) {
            int here = codes.shown(p[0]), au = codes.builtIn(p[0]);
            String mark = here < 0 ? "  MISSING on this car" : here != au ? "  moved (2604 firmware: " + au + ")" : "";
            if (here != au) moved++;
            top.append(String.format(Locale.US, "  %-40s %4s%s%n", p[0], here < 0 ? "-" : String.valueOf(here), mark));
        }
        top.append(moved == 0 ? "  same as the 2604 firmware\n" : "  " + moved + " differ from the 2604 firmware\n");

        top.append("\nReadings (raw values from the car, nothing is changed):\n");
        AdasClient adas = new AdasClient(c);
        adas.connect();
        long until = SystemClock.uptimeMillis() + 8000;
        while (!adas.isReady() && SystemClock.uptimeMillis() < until) SystemClock.sleep(100);
        if (!adas.isReady()) {
            top.append("  can't reach the car's ADAS service (CarAdapterService)\n");
        } else {
            for (String m : READS) {
                int v = adas.read(m);
                top.append(String.format(Locale.US, "  %-40s %s%n", m,
                        v == Integer.MIN_VALUE ? "no answer" : String.valueOf(v)));
            }
            float out = adas.outsideTemp();
            top.append(String.format(Locale.US, "  %-40s %s%n", "outside temperature (Auto seats)",
                    Float.isNaN(out) ? "no reading" : Math.round(out) + " C"));
            top.append(String.format(Locale.US, "  %-40s %s / gear %s%n", "steering wheel heat (381/512)",
                    adas.readSetting("getSteeringWheelHeatingState"),
                    adas.readSetting("getSteeringWheelHeatingGear")));
            top.append(String.format(Locale.US, "  %-40s %s (supported %s)%n", "steering feel (getSteerAssis)",
                    adas.readSetting("getSteerAssis"),
                    adas.readSetting("getSteerAssisSupported")));
            top.append(String.format(Locale.US, "  %-40s %s (0 Comfort, 1 Sport)%n", "brake feel (getBrakePedalMode)",
                    adas.readSetting("getBrakePedalMode")));
            // Raw, so another model's numbering can be worked out (the Shark 6 reads 3 in Normal, #57).
            top.append(String.format(Locale.US, "  %-40s %s (Sealion: 0 Normal, 1 Eco, 2 Sport, 3 Snow)%n",
                    "drive mode (getOperationMode)", ans(adas.operationMode())));
            if (Trips.CAR == CarModel.SHARK_6) {
                int m = adas.driveMode();
                String k = Live.modeKey(m);
                top.append(String.format(Locale.US, "  %-40s %s = %s%n", "Shark drive mode (Live)", ans(m),
                        k == null ? "no name" : Words.t(k)));
            }
            // Seats on other models (#57): what the front seats' own heat and fan readers answer.
            // The Sealion 7 gives 1 off / 2 low / 3 high; 0 or no answer = not fitted or not
            // these numbers. Read-only.
            top.append(String.format(Locale.US, "  %-40s %s / %s%n", "front seat heat drv/pass (1 off, 2 low, 3 high)",
                    ans(adas.readSetting("getSeatHeatingStateDriver")), ans(adas.readSetting("getSeatHeatingNotL1PState"))));
            top.append(String.format(Locale.US, "  %-40s %s / %s%n", "front seat fan drv/pass (1 off, 2 low, 3 high)",
                    ans(adas.readSetting("getSeatVentilatingState")), ans(adas.readSetting("getSeatVentilatingNotL1PState"))));
            top.append(String.format(Locale.US, "  %-40s %s / %s / %s%n", "someone sitting? pass/RL/RR (75/76/77)",
                    adas.seatTakenRaw(Seats.SEAT_PASSENGER), adas.seatTakenRaw(Seats.SEAT_REAR_LEFT),
                    adas.seatTakenRaw(Seats.SEAT_REAR_RIGHT)));
            top.append(String.format(Locale.US, "  %-40s %s / %s (alt %s / %s)%n", "rear seat heat L/R (457/458, 348/349)",
                    adas.readSetting("getSeatHeatingStateRearLeft"), adas.readSetting("getSeatHeatingStateRearRight"),
                    adas.readSetting("getSeatHeatingStateLeftRear"), adas.readSetting("getSeatHeatingStateRightRear")));
            int shadePct = adas.sunshadePercent();
            top.append(String.format(Locale.US, "  %-40s %s (state %s)%n", "sunshade open percent",
                    shadePct < 0 ? "no reading" : shadePct + "%", adas.sunshadeStateRaw()));
            // hot day start (#41): 1 on / 2 off for both, windows 0-100, lock 1 unlocked / 2 locked
            top.append(String.format(Locale.US, "  %-40s %s / %s%n", "A/C on, Max cooling (1 on, 2 off)",
                    adas.acStateRaw(), adas.maxCoolRaw()));
            top.append(String.format(Locale.US, "  %-40s %s / %s / %s / %s (lock %s)%n", "windows LF/RF/LR/RR percent",
                    adas.windowPercent(0), adas.windowPercent(1), adas.windowPercent(2), adas.windowPercent(3),
                    adas.lockRaw()));
            // follow the driver: driver set temp (C) and front ambient brightness (1-6), and what each driver keeps
            top.append(String.format(Locale.US, "  %-40s %s C / %s (kept: %s/%s C, %s/%s; follow temp %s)%n",
                    "driver temp / ambient brightness", adas.setTempMain(), adas.ambientBrightness(),
                    Drivers.temp(c, 1), Drivers.temp(c, 2), Drivers.ambientBright(c, 1), Drivers.ambientBright(c, 2),
                    Drivers.tempSync(c) ? "on" : "off"));
            int[] fx = adas.lightEffects();
            top.append(String.format(Locale.US, "  %-40s %s / %s (1 on, 2 off)%n", "BYD light effects: multi-colour, music", fx[0], fx[1]));
            // issue #47: which of these fill in while the battery heats or on a fast charger
            int[] bt = adas.batteryTempRaw();
            top.append(String.format(Locale.US, "  %-40s %s / %s / %s / %s%n", "battery temp: charge/limit/control/hvac",
                    bt[0], bt[1], bt[2], bt[3]));
            top.append(String.format(Locale.US, "  %-40s %s%n", "battery preheating (#69)", NagService.preheatLine()));
            // issue #69: everything battery / temperature / heating the car will answer (reads only).
            // Compare a report sent while the battery preheats or charges with one sent cold.
            top.append(String.format(Locale.US, "  battery probe (#69), %s%n",
                    NagService.plugged ? "plugged in" : "not plugged in"));
            for (String l : adas.batteryProbe()) top.append("    ").append(l).append('\n');
            // #69: the car's update service, the one place another app finds the average battery
            // temperature (getBatteryTemp(0)). Reads only, never starts the service.
            top.append("  battery temp, update service (#69)\n");
            for (String l : OtaRead.lines(c)) top.append("    ").append(l).append('\n');
            // The 12 V check (TwelveVolt): what it has seen while driving (whole volts only).
            top.append(String.format(Locale.US, "  %-40s %s%n", "12 V check",
                    NagService.twelve(c).line(System.currentTimeMillis())));
            top.append(String.format(Locale.US, "  %-40s %s%n", "", NagService.twelveReads()));
            // ...and whether Android itself sees a supply voltage (it may be the head unit's own
            // feed, or nothing): would give the decimals if it's the 12 V line.
            top.append("  power supply, as Android sees it (12 V check)\n");
            for (String l : powerSupply(c)) top.append("    ").append(l).append('\n');
            // #57: the Shark's terrain modes all read 0 as a drive mode. Send one report in each
            // (Normal, Sand, Snow, Mud, Mountain) and compare these (reads only).
            top.append(String.format(Locale.US, "  terrain probe (#57), drive mode %s%n", adas.driveMode()));
            for (String l : adas.terrainProbe()) top.append("    ").append(l).append('\n');
            // issue #53: which wheels drive. 3 on the owner's rear-drive car; what an all-wheel-drive
            // car answers is not known yet, and its Live page goes by it
            int dc = adas.driveConfig();
            String dw = Live.driveWord(dc);
            top.append(String.format(Locale.US, "  %-40s %s%s%n", "drive configuration (getDriveConfig)",
                    ans(dc), dw.isEmpty() ? "" : " (" + dw + ")"));
            // discussion #57, a plug-in hybrid: the Shark 6 gave something far over its battery's
            // size for the kWh in it, and what it gives for its fuel is not known yet
            float[] bk = adas.batteryKwhRaw();
            top.append(String.format(Locale.US, "  %-40s %s / %s%n", "battery kWh: getEvRemaining/getRemaining",
                    Float.isNaN(bk[0]) ? "no answer" : String.valueOf(bk[0]),
                    Float.isNaN(bk[1]) ? "no answer" : String.valueOf(bk[1])));
            // The battery test's driving check compares these two; each car's figure here is how
            // the range it's judged against gets narrowed (Trips.DRIVE_LO/HI, provisional).
            top.append(String.format(Locale.US, "  %-40s %s%n", "trip counter vs battery (30 days)", counterVsBattery(c)));
            int[] fu = adas.fuelRaw();
            top.append(String.format(Locale.US, "  %-40s %s / %s / %s%n", "fuel: range km/percent/with battery km",
                    ans(fu[0]), ans(fu[1]), ans(fu[2])));
            // #49 bike rack or trailer (RackMode): the switch, its parts, what it still owes, and
            // the car's readings (sensors 1 on 0 off; cross traffic 0 off, 1/2 on, 3 not available)
            top.append(String.format(Locale.US, "  %-40s %s%n", "bike rack mode", NagService.rackLine(c)
                    + "; reads sensors " + ans(adas.parkingSensors()) + ", alert " + ans(adas.rcta())
                    + ", brake " + ans(adas.rctb())));
            // issue #36: what a car set to miles answers here is not known yet (owner's car is km)
            top.append(String.format(Locale.US, "  %-40s %s (app set to %s)%n", "distance units: odo/range/trip/use/speed",
                    adas.readUnits(), Units.word()));
        }
        adas.disconnect();
        top.append("  DMS (driver monitoring) master/fatigue/attention  ")
                .append(NagService.dms).append('/').append(NagService.fatigue).append('/')
                .append(NagService.attention).append(NagService.connected ? "" : "  (not connected)")
                .append('\n');
        // #50: phone follows the driver. The counts, then what each switch logged: phones by role
        // and the last 4 of the address, never their names.
        {
            EventLog.drop(c.getFilesDir(), PhoneFollow.OLD_LOG);   // exp20's lines named the phones
            PhoneClient pc = new PhoneClient(c);
            String miss = pc.missing();
            String svc;
            if (miss != null) {
                svc = miss;
            } else {
                java.util.List<PhonePlan.Phone> ph = pc.phones();
                int online = 0, fav = 0;
                if (ph != null) for (PhonePlan.Phone p : ph) {
                    if (p.online) online++;
                    if (p.favourite) fav++;
                }
                boolean said = pc.onlineKnown();   // false: the car didn't say who is connected (not "0 connected")
                svc = ph == null ? "no answer" : ph.size() + " phones, " + (said ? String.valueOf(online) : "?") + " connected, " + fav + " favourite";
                if (ph != null) for (int n = 1; n <= 2; n++) {
                    String mac = Drivers.phoneMac(c, n);
                    if (mac == null) continue;
                    PhonePlan.Plan plan = PhonePlan.plan(ph, mac, said);
                    svc += "; driver " + n + ": " + plan.step;
                }
            }
            pc.disconnect();
            top.append(String.format(Locale.US, "  %-40s %s, picked %s/%s; car: %s%n", "phone follows the driver (#50)",
                    Drivers.phoneSync(c) ? "on" : "off", Drivers.phoneMac(c, 1) != null ? "yes" : "no",
                    Drivers.phoneMac(c, 2) != null ? "yes" : "no", svc));
            String looks = EventLog.tail(c.getFilesDir(), 80, PhoneFollow.LOG, true);
            if (!looks.isEmpty()) {
                top.append("  phone switches, every paired phone at 0, 8, 20 (and 45) s, newest last:\n");
                for (String l : looks.split("\n")) top.append("    ").append(l).append('\n');
            }
        }
        top.append("  DMS keep off switches off                ")
                .append(NagService.dmsMode == DmsMode.DISTRACTION ? "distraction only (1/1/0)" : "everything (0/0/0)")
                .append('\n');
        // Live on the dash (#53): is the picture up and by which kind of window, and the two
        // things the dash goes by, both kept by the car where any app can read them: which map
        // has the dash (0 none, 1 BYD's, 2 CarPlay, 3 Android Auto) and its navigation display.
        int nav = android.provider.Settings.Global.getInt(c.getContentResolver(), Live.NAV_MODE_KEY, Integer.MIN_VALUE);
        String navWord = Live.navWord(nav);
        top.append(String.format(Locale.US, "  %-40s %s%n", "Live on the dash", NagService.dashState(c)));
        // how smoothly the head unit draws it: frames while the needle moved, and the late ones
        int fr = LiveDash.Face.frames, sl = LiveDash.Face.slow;
        top.append(String.format(Locale.US, "  %-40s %d moving, %d late (%s), worst %d ms%n", "dash frames since app start",
                fr, sl, fr == 0 ? "-" : Math.round(100f * sl / fr) + "%", LiveDash.Face.worstMs));
        // how often the car really changes its power number while moving (the dash asks 10x a second)
        top.append(String.format(Locale.US, "  %-40s %s%n", "dash power reading", PowerCadence.DASH.line()));
        top.append(String.format(Locale.US, "  %-40s %s / %s%s%n", "dash: map shown / navigation display",
                ans(android.provider.Settings.Global.getInt(c.getContentResolver(), NagService.FOCUS_KEY, Integer.MIN_VALUE)),
                ans(nav), navWord.isEmpty() ? "" : " (" + navWord + ")"));
        // #53: on two EU cars the picture only shows once BYD's navigation has been opened.
        top.append(String.format(Locale.US, "  %-40s %s%n", "dash: BYD navigation app", NagService.bydNavState(c)));
        // #53: Keep Wi-Fi after a night parked. Whether the head unit slept with the app running
        // (it then wakes with last drive's memory), and what Keep Wi-Fi remembers right now.
        long el = SystemClock.elapsedRealtime(), up = SystemClock.uptimeMillis();
        top.append(String.format(Locale.US, "  %-40s %s on, %s awake, app up %s%n", "head unit",
                SleepGap.span(el), SleepGap.span(up), SleepGap.span(el - NagService.startedAt)));
        top.append(String.format(Locale.US, "  %-40s %s%n", "head unit sleeps with the app running",
                NagService.sleeps.line(el)));
        String ws = NagService.wifiStateLine();
        top.append(String.format(Locale.US, "  %-40s %s%s%n", "Keep Wi-Fi on",
                NagService.keepWifiOn(c) ? "on" : "off", ws == null ? "" : ": " + ws));
        synchronized (NagService.wifiNotes) {
            if (!NagService.wifiNotes.isEmpty()) {
                top.append("  Keep Wi-Fi on, last looks:\n");
                for (String l : NagService.wifiNotes) top.append("    ").append(l).append('\n');
            }
        }

        top.append("\nApp state:\n");
        StringBuilder kept = new StringBuilder();
        for (String n : NagService.NAGS) if (NagService.killed(c, n)) kept.append(n).append(' ');
        top.append("  kept off       ").append(kept.length() == 0 ? "nothing" : kept.toString().trim()).append('\n');
        // #83: what lane Keep off does, and the Alert Mode (read 0 Vibration, 1 Audio, 2 Both)
        top.append("  lane keep off  ").append(NagService.laneMode == LaneMode.WARNING ? "steering only (Warning)" : "completely")
                .append(", mode read ").append(ans(NagService.lane)).append(", alert read ").append(ans(NagService.alarm))
                .append(", alert wanted ").append(NagService.laneAlert == LaneMode.ALERT_LEAVE ? "car's own" : String.valueOf(NagService.laneAlert))
                .append('\n');
        top.append("  service        ").append(NagService.running ? "running" : "not running").append('\n');
        top.append("  helper         ").append(HelperPing.isAlive(c) ? "alive" : "not seen").append('\n');
        String helperErr = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(HelperSetup.KEY_LAST_ERROR, null);
        if (helperErr != null) top.append("  helper setup   ").append(helperErr.replace("\n", "\n                 ")).append('\n');
        top.append("  start at boot  ").append(bootReceiver(c)).append('\n');
        Integer adbFlag = NagService.adbFlag(c);
        top.append("  keep debugging ").append(NagService.adbKeepOn(c) ? "on" : "off")
                .append(", grant ").append(NagService.adbPermitted(c) ? "yes" : "no")
                .append(", debugging now ").append(AdbKeep.reads(adbFlag)).append('\n');
        String adbLast = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(AdbKeep.KEY_LAST, null);
        if (adbLast != null) top.append("  keep debugging last  ").append(adbLast).append('\n');
        String crash = EventLog.lastCrash(c.getFilesDir(), 30);
        if (crash != null) top.append("  last crash     ").append(crash.split("\n", 2)[0].replace("time", "").trim()).append('\n');
        String listeners = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        top.append("  revive grant   ").append(listeners != null && listeners.contains(c.getPackageName())
                ? "yes" : "no").append('\n');
        if (D50fTest.here()) {
            // D63: the Sealion 5's boot hook. "in list" = Android binds it at the next boot.
            String a11y = Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services");
            boolean in = a11y != null && (a11y.contains(c.getPackageName() + "/.NagAccess")
                    || a11y.contains(c.getPackageName() + "/" + c.getPackageName() + ".NagAccess"));
            top.append("  boot hook      ").append(in ? "in Android's list" : "not in the list")
                    .append(", accessibility ").append(Settings.Secure.getInt(c.getContentResolver(),
                            "accessibility_enabled", 0) == 1 ? "on" : "off").append('\n');
        } else if (NagService.dashOverOn(c)) {
            top.append("  dash over phone maps  on, service ").append(NagAccess.self != null ? "connected" : "not connected")
                    .append(NagService.hookListed(c) ? ", in Android's list" : ", not in the list").append('\n');
        }
        if (Trips.CAR == CarModel.SEALION_7) top.append("  side camera    ").append(NagService.sideCamLine(c)).append('\n');
        if (NagService.dashMediaOn(c)) top.append("  now playing    ").append(DashMedia.report(c)).append('\n');
        helperShell(c, top);
        String first = NagService.openPick(c, true), second = NagService.openPick(c, false),
                media = NagService.openMediaPick(c);
        top.append("  open at start  ").append(!NagService.openOn(c) ? "off"
                : (first == null ? "none" : first + (second != null ? " + " + second : ""))
                + (media != null ? ", background " + media : "")).append('\n');
        String lastOpen = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(AutoOpen.KEY_LAST, null);
        if (lastOpen != null) top.append("  last open      ").append(lastOpen).append('\n');
        java.util.List<Trips.Seen> seenCh = BatteryScreen.seen(c);
        java.text.SimpleDateFormat sf = new java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US);
        top.append("  charges seen   ").append(seenCh.size());
        for (int i = Math.max(0, seenCh.size() - 3); i < seenCh.size(); i++) {
            Trips.Seen s = seenCh.get(i);
            top.append(i == Math.max(0, seenCh.size() - 3) ? ": " : ", ")
                    .append(s.start == 0 ? "?" : sf.format(new java.util.Date(s.start))).append(" to ")
                    .append(s.end == 0 ? "? (last " + sf.format(new java.util.Date(s.last)) + ")" : sf.format(new java.util.Date(s.end)));
        }
        top.append('\n');
        try {
            byte[] log = java.nio.file.Files.readAllBytes(new File(c.getFilesDir(), AutoOpen.LOG_FILE).toPath());
            rest.append("\nOpen at start, what the car said last time:\n")
                    .append(new String(log, StandardCharsets.UTF_8)).append('\n');
        } catch (Exception ignored) {
            // never run yet, or not readable from the app
        }
        top.append("  seats          driver ").append(NagService.seatPick(c, true)).append(" passenger ")
                .append(NagService.seatPick(c, false)).append(", auto heat below ").append(NagService.seatHeatBelow(c))
                .append(" fan above ").append(NagService.seatFanAbove(c)).append(" level ")
                .append(NagService.seatAutoLevel(c)).append('\n');
        top.append("  only if sat in ").append(NagService.seatOccupancyOnly(c) ? "on" : "off").append('\n');
        // The picks themselves, not the Start-up row's words: those are in the app's language,
        // and the report is read in English.
        int shade = NagService.sunshadePick(c);
        top.append("  sunshade       ").append(Sunshade.valid(shade) ? Sunshade.WORDS[shade] : String.valueOf(shade))
                .append(", below ").append(NagService.sunshadeBelow(c)).append(" C, to ")
                .append(NagService.sunshadePercent(c)).append("%\n");
        top.append("  hot day start  ").append(NagService.hotOn(c) ? "on" : "off").append(", above ")
                .append(NagService.hotAbove(c)).append(" C, windows ").append(NagService.hotVent(c) ? NagService.hotVentPct(c) + "%" + (NagService.hotVentDrive(c) ? ", kept when driving off" : "") : "left").append(", back to ").append(NagService.hotAfter(c) == 0 ? "as before" : NagService.hotAfter(c) + " C")
                .append(", left-open mask ").append(c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                        .getInt(NagService.KEY_HOT_MASK, 0)).append("\n");

        if (crash != null) rest.append("\nLast crash:\n").append(crash);
        String events = EventLog.tail(c.getFilesDir(), 40, PhoneFollow.LOG, false);
        rest.append("\nApp events, newest last (kept across screen reboots):\n")
                .append(events.isEmpty() ? "  none yet\n" : events);

        rest.append("\nBYD / TS app versions:\n");
        List<String> pk = new ArrayList<>();
        for (PackageInfo p : c.getPackageManager().getInstalledPackages(0)) {
            if (p.packageName.startsWith("com.byd.") || p.packageName.startsWith("com.ts.")) {
                pk.add(String.format(Locale.US, "  %-45s %s (%d)", p.packageName, p.versionName,
                        p.getLongVersionCode()));
            }
        }
        Collections.sort(pk);
        for (String s : pk) rest.append(s).append('\n');

        rest.append("\nSystem properties (filtered, no serials or addresses):\n");
        rest.append(props());

        rest.append("\nAll assist commands on this car:\n");
        for (Map.Entry<String, Integer> e : codes.assist.entrySet()) {
            rest.append("  ").append(e.getValue()).append(' ').append(e.getKey()).append('\n');
        }

        // For other models (discussion #57): the seat commands this car has, to see whether a
        // seat position can be saved and recalled the way it is on the Sealion 7 (names and
        // numbers only, nothing is called)...
        rest.append("\nSeat commands on this car (names only, nothing called):\n");
        java.util.TreeMap<String, Integer> seat = new java.util.TreeMap<>();
        String[] where0 = {"body", "setting", "cabin"};
        Map<?, ?>[] lists = {codes.body, codes.setting, codes.cabin};
        for (int i = 0; i < lists.length; i++) {
            for (Map.Entry<?, ?> e : lists[i].entrySet()) {
                String k = String.valueOf(e.getKey());
                if (SEAT_CMD.matcher(k).find()) seat.put(where0[i] + "." + k, (Integer) e.getValue());
            }
        }
        if (seat.isEmpty()) rest.append("  none found\n");
        for (Map.Entry<String, Integer> e : seat.entrySet()) {
            rest.append("  ").append(e.getValue()).append(' ').append(e.getKey()).append('\n');
        }
        // ...and the screens and dash settings, for Live on the dash on a car whose dash isn't
        // the Sealion's 1920x720.
        rest.append("\nDisplays:\n");
        try {
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            for (android.view.Display d : dm.getDisplays()) {
                android.util.DisplayMetrics m = new android.util.DisplayMetrics();
                d.getRealMetrics(m);
                rest.append(String.format(Locale.US, "  %d %s %dx%d %ddpi state %d flags %d%n", d.getDisplayId(),
                        d.getName(), m.widthPixels, m.heightPixels, m.densityDpi, d.getState(), d.getFlags()));
            }
        } catch (Throwable t) {
            rest.append("  can't read: ").append(t).append('\n');
        }
        rest.append("\nDash settings the car keeps:\n");
        try (android.database.Cursor cur = c.getContentResolver().query(android.provider.Settings.Global.CONTENT_URI,
                new String[]{"name", "value"}, null, null, null)) {
            List<String> ds = new ArrayList<>();
            while (cur != null && cur.moveToNext()) {
                String n = cur.getString(0), v = cur.getString(1);
                if (dashSetting(n, v)) {
                    ds.add("  " + n + " = " + v);
                }
            }
            Collections.sort(ds);
            if (ds.isEmpty()) rest.append("  none found\n");
            for (String s : ds) rest.append(s).append('\n');
        } catch (Throwable t) {
            rest.append("  can't read: ").append(t).append('\n');
        }

        platform(c, rest);

        // Sealion 5 / D50F (discussion #63): what the classic BYD SDK exposes on this car, read only.
        if (classic) {
            String probe, test = "", d50fLists = "";
            try {
                if (D50fTest.here()) test = D50fTest.report(c) + "\n";
            } catch (Throwable t) {
                test = "Sealion 5 / D50F test report failed: " + t + "\n";
            }
            try {
                probe = D50fProbe.run(c);
            } catch (Throwable t) {
                probe = "Sealion 5 / D50F probe failed: " + t + "\n";
            }
            try {
                d50fLists = D50fProbe.runRest(c);
                if (D50fTest.here()) d50fLists += "\nSwitch test, first values (route name value [error]):\n" + D50fTest.initialValues(c);
            } catch (Throwable t) {
                d50fLists = "Sealion 5 / D50F lists failed: " + t + "\n";
            }
            // first so it survives the collector's size limit; the long lists go last
            top.append('\n').append(test).append(probe);
            rest.append(d50fLists);
        }

        String summary = top.toString(), full = summary + rest;
        String where;
        try {
            File dir = c.getExternalFilesDir(null);
            if (dir == null) throw new IllegalStateException("no app storage");
            File f = new File(dir, FILE);
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(full.getBytes(StandardCharsets.UTF_8));
            }
            where = f.getAbsolutePath();
        } catch (Exception e) {
            where = "couldn't save: " + e;
        }
        for (String line : summary.split("\n")) Log.w(DmsClient.TAG, "report: " + line);
        return new String[]{summary, where, full};
    }

    /** Read only, as the shell user: is the watchdog there, is NagService there, and the end of
     *  the watchdog's own log. Shows why the app did or didn't come back after the car was off
     *  (D63: on the Sealion 5 every start so far was the owner opening the app). */
    static final String HELPER_SHELL =
            "for d in /data/local/tmp /sdcard/Download/.naglab; do [ -f \"$d/naglab_watchdog.log\" ] || continue; "
            + "p=$(cat \"$d/naglab_watchdog.pid\" 2>/dev/null); "
            + "if [ -n \"$p\" ] && grep -q naglab_watchdog \"/proc/$p/cmdline\" 2>/dev/null; then echo \"watchdog running, pid $p, in $d\"; "
            + "else echo \"watchdog NOT running (pid file: ${p:-none}), in $d\"; fi; "
            + "echo \"app process: $(pidof au.jaso.naglab || echo none)\"; "
            + "dumpsys activity services au.jaso.naglab/.NagService 2>/dev/null | grep -q ServiceRecord "
            + "&& echo 'NagService: running' || echo 'NagService: not running'; "
            + "echo 'watchdog log, last 20 lines:'; tail -n 20 \"$d/naglab_watchdog.log\"; "
            // D63: what the car said the first time it refused a start (watchdog writes it).
            + "if [ -f \"$d/naglab_watchdog_why.log\" ]; then echo 'first refused start, what the car said:'; "
            + "head -n 24 \"$d/naglab_watchdog_why.log\"; fi; exit 0; done; "
            + "echo 'no watchdog log found'";

    private static void helperShell(Context c, StringBuilder top) {
        top.append("  helper (shell view):\n");
        String out;
        AdbLocal adb = null;
        try {
            adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000,
                    false, 15_000, null);
            out = adb.shell(HELPER_SHELL + " 2>&1");
        } catch (Throwable t) {
            out = "can't look: " + t;
        } finally {
            if (adb != null) adb.close();
        }
        String[] lines = out == null ? new String[0] : out.split("\n");
        int n = 0;
        for (String l : lines) {
            if (++n > 52) break;
            top.append("    ").append(l.replace("\r", "")).append('\n');
        }
        exitReasons(c, top);
    }

    /** D63: Android's own record of why the app's process ended, and by what (API 30+). Read only. */
    static void exitReasons(Context c, StringBuilder top) {
        if (Build.VERSION.SDK_INT < 30) return;
        top.append("  app stopped (Android's record, newest first):\n");
        try {
            android.app.ActivityManager am = c.getSystemService(android.app.ActivityManager.class);
            java.util.List<android.app.ApplicationExitInfo> list = am == null ? null
                    : am.getHistoricalProcessExitReasons(null, 0, 8);
            if (list == null || list.isEmpty()) {
                top.append("    nothing recorded\n");
                return;
            }
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
            for (android.app.ApplicationExitInfo e : list) {
                String d = e.getDescription();
                top.append("    ").append(f.format(new java.util.Date(e.getTimestamp())))
                        .append("  ").append(exitReason(e.getReason()))
                        .append(", importance ").append(e.getImportance())
                        .append(", status ").append(e.getStatus())
                        .append(d == null || d.isEmpty() ? "" : ", " + d.replace("\n", " "))
                        .append('\n');
            }
        } catch (Throwable t) {
            top.append("    can't read: ").append(t).append('\n');
        }
    }

    static String exitReason(int r) {
        switch (r) {
            case 1: return "exited itself";
            case 2: return "signalled (killed)";
            case 3: return "low memory";
            case 4: return "crash";
            case 5: return "native crash";
            case 6: return "not responding";
            case 7: return "failed to start";
            case 8: return "permission changed";
            case 9: return "too much resource use";
            case 10: return "user requested (force stop)";
            case 11: return "user stopped";
            case 12: return "dependency died";
            case 13: return "other";
            case 14: return "frozen";
            case 15: return "package state changed";
            case 16: return "package updated";
            default: return "unknown (" + r + ")";
        }
    }

    /** A raw reading, or "no answer" when the car has no such command or didn't reply. */
    private static String ans(int v) {
        return v == Integer.MIN_VALUE ? "no answer" : String.valueOf(v);
    }

    static String counterVsBattery(Context c) {
        try {
            java.util.List<Trips.Trip> trips = Trips.load(new java.io.File(c.getFilesDir(), NagService.TRIPS_FILE));
            float[] v = Trips.counterVsBattery(trips, System.currentTimeMillis() - 30L * 86_400_000L);
            if (v[2] == 0 || v[1] <= 0) return "no drives with both figures";
            return String.format(Locale.US, "%.1f / %.1f kWh = %d%% over %d drives", v[0], v[1], Math.round(v[0] / v[1] * 100f), (int) v[2]);
        } catch (Exception e) {
            return "can't read the trips (" + e.getClass().getSimpleName() + ")";
        }
    }

    private static String version(Context c, String pkg) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(pkg, 0);
            return p.versionName + " (" + p.getLongVersionCode() + ")";
        } catch (Exception e) {
            return "not installed";
        }
    }

    /** One system property, "" when missing. */
    /** BYD's software version as this report shows it (CarId.software): the one the start-up
     *  check for a BYD update compares too, so the Sealion 5 is covered. Runs getprop: not on
     *  the main thread. */
    static String bydSoftware() {
        boolean classic = D50fProbe.looksLikeClassicSdk();
        return CarId.software(classic, classic ? prop("persist.sys.version") : "", CarModel.firmware());
    }

    static String prop(String name) {
        try {
            Process p = new ProcessBuilder("getprop", name).redirectErrorStream(true).start();
            String v;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                v = r.readLine();
            }
            p.destroy();
            v = v == null ? "" : v.trim();
            return v.matches("[\\w.-]{1,40}") ? v : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String props() {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = new ProcessBuilder("getprop").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    int end = line.indexOf(']');
                    if (!line.startsWith("[") || end < 0) continue;
                    String key = line.substring(1, end).toLowerCase(Locale.US);
                    if (PROP_KEEP.matcher(key).find() && !PROP_DROP.matcher(key).find()) {
                        sb.append("  ").append(line).append('\n');
                    }
                }
            }
            p.waitFor();
        } catch (Exception e) {
            sb.append("  getprop failed: ").append(e).append('\n');
        }
        return sb.toString();
    }

    /**
     * Which BYD software family this is, for bringing the app to other models (Sealion 5, Atto 3,
     * Dolphin, Seal: D57/D63). Only reads: the car's system services and framework libraries with
     * car-like names, and whether BYD's older "auto" manager is there (DiLink 3 cars talk to it,
     * the Sealion 7 family doesn't). Nothing is called on any of them.
     */
    private static void platform(Context c, StringBuilder rest) {
        rest.append("\nPlatform (for other BYD models):\n");
        rest.append("  product ").append(android.os.Build.PRODUCT).append(", device ").append(android.os.Build.DEVICE)
                .append(", board ").append(android.os.Build.BOARD).append(", hardware ").append(android.os.Build.HARDWARE)
                .append(", API ").append(android.os.Build.VERSION.SDK_INT).append('\n');
        for (String k : new String[]{"android.hardware.BYDAutoManager", "android.hardware.bydauto.BYDAutoDeviceManager",
                "android.hardware.bydauto.AbsBYDAutoDevice",
                "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice", "android.hardware.bydauto.adas.BYDAutoADASDevice"}) {
            boolean there;
            try {
                Class.forName(k, false, CarReport.class.getClassLoader());
                there = true;
            } catch (Throwable t) {
                there = false;
            }
            rest.append("  class ").append(k.substring(k.lastIndexOf('.') + 1)).append(there ? " yes" : " no").append('\n');
        }
        Object auto = null;
        try {
            auto = c.getSystemService("auto");
        } catch (Throwable ignored) {
        }
        rest.append("  system service \"auto\": ").append(auto == null ? "none" : auto.getClass().getName()).append('\n');
        try {
            String[] all = (String[]) Class.forName("android.os.ServiceManager").getMethod("listServices").invoke(null);
            List<String> mine = new ArrayList<>();
            for (String n : all) if (CarFamily.carLike(n)) mine.add(n);
            Collections.sort(mine);
            rest.append("  services (").append(mine.size()).append(" of ").append(all.length).append("): ")
                    .append(mine.isEmpty() ? "none" : android.text.TextUtils.join(", ", mine)).append('\n');
        } catch (Throwable t) {
            rest.append("  services: can't list (").append(t.getClass().getSimpleName()).append(")\n");
        }
        java.io.File[] jars = new java.io.File("/system/framework").listFiles();
        List<String> lib = new ArrayList<>();
        if (jars != null) for (java.io.File f : jars) if (CarFamily.carLike(f.getName())) lib.add(f.getName() + " " + f.length());
        Collections.sort(lib);
        rest.append("  framework: ").append(lib.isEmpty() ? "none" : android.text.TextUtils.join(", ", lib)).append('\n');
    }

    /** The sticky battery broadcast and /sys/class/power_supply, read only. */
    static java.util.List<String> powerSupply(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            android.content.Intent b = c.registerReceiver(null,
                    new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            out.add(b == null ? "battery broadcast: none"
                    : String.format(Locale.US, "battery broadcast: present %s, plugged %d, voltage %d mV, level %d/%d, tech %s",
                    b.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, false),
                    b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, -1),
                    b.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, -1),
                    b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1),
                    b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1),
                    b.getStringExtra(android.os.BatteryManager.EXTRA_TECHNOLOGY)));
        } catch (Throwable t) {
            out.add("battery broadcast: can't read (" + t.getClass().getSimpleName() + ")");
        }
        java.io.File[] dirs = new java.io.File("/sys/class/power_supply").listFiles();
        if (dirs == null || dirs.length == 0) {
            out.add("/sys/class/power_supply: nothing readable");
            return out;
        }
        java.util.Arrays.sort(dirs);
        for (java.io.File d : dirs) {
            if (out.size() > 12) break;
            StringBuilder l = new StringBuilder(d.getName()).append(':');
            for (String n : new String[]{"type", "online", "present", "voltage_now", "voltage_avg", "status"}) {
                String v = readSmall(new java.io.File(d, n));
                if (v != null) l.append(' ').append(n).append('=').append(v);
            }
            out.add(l.toString());
        }
        return out;
    }

    private static String readSmall(java.io.File f) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f))) {
            String s = r.readLine();
            return s == null ? null : s.trim().length() > 40 ? s.trim().substring(0, 40) : s.trim();
        } catch (Throwable t) {
            return null;
        }
    }
}
