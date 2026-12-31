package au.jaso.naglab;

public final class LiveTest {
    private static int fails;

    public static void main(String[] a) {
        check(Live.powerOk(0) && Live.powerOk(-36) && Live.powerOk(150), "power: the owner's drive values pass");
        check(!Live.powerOk(Float.NaN) && !Live.powerOk(65535), "power: nothing / filler stays off screen");
        check(Live.drive(138) == 138 && Live.drive(-32) == -32 && Float.isNaN(Live.drive(Float.NaN)),
                "power: the car's sign as it is (lap 16 Dec: + speeding up, - slowing)");
        check("pure_drive_sport".equals(Live.modeKey(2)) && "live_drive_snow".equals(Live.modeKey(3))
                && Live.modeKey(-1) == null && Live.modeKey(Integer.MIN_VALUE) == null, "drive mode names");
        Trips.setCar(CarModel.SHARK_6);
        try {
            // The Shark 6 reads 3 in Normal (#57, 18 Dec): its numbers aren't the Sealion's, no name.
            check("pure_drive_normal".equals(Live.modeKey(3)) && "pure_drive_eco".equals(Live.modeKey(1))
                    && "pure_drive_sport".equals(Live.modeKey(2)) && "live_drive_terrain".equals(Live.modeKey(0))
                    && Live.modeKey(5) == null, "Shark 6: its own numbers (#57: 3 Normal, 0 any terrain mode)");
            check(Live.modeColor(3) == Live.modeColor(Integer.MIN_VALUE) && Live.modeColor(1) == 0xFF5ED6A9,
                    "Shark 6: Normal in Normal's colour, not Snow's blue");
            check(!CarModel.SHARK_6.driveModes && CarModel.SHARK_6.setsDriveMode,
                    "Shark 6: not the Sealion's read numbers, but drive mode per driver is set (Peter, 16 Dec)");
            int d = Live.SHARK_DM;
            check("pure_drive_normal".equals(Live.modeKey(d + 1)) && "pure_drive_eco".equals(Live.modeKey(d + 2))
                    && "pure_drive_sport".equals(Live.modeKey(d + 3)) && "live_drive_snow".equals(Live.modeKey(d + 4))
                    && "live_drive_sand".equals(Live.modeKey(d + 5)) && "live_drive_mud".equals(Live.modeKey(d + 6))
                    && "live_drive_mountain".equals(Live.modeKey(d + 7)) && "live_drive_wading".equals(Live.modeKey(d + 9))
                    && "live_drive_rage".equals(Live.modeKey(d + 23)) && "live_drive_terrain".equals(Live.modeKey(d + 8)),
                    "Shark 6: getDriveMode names every mode (Peter's reports, 20 Dec)");
            check(Live.modeColor(d + 5) == Live.modeColor(0) && Live.modeColor(d + 23) == Live.modeColor(2)
                    && Live.modeColor(d + 4) == 0xFF7CC8FF && Live.modeColor(d + 1) == Live.modeColor(3),
                    "Shark 6: terrain modes amber, Rage red, Snow blue, Normal white");
            Live.Stats ss = new Live.Stats();
            ss.load("32:10.0:2.0:0.5;");                 // Normal + Standard, saved by 0.10.19 (raw 3)
            ss.add(d + 1, 2, 5, 1, 0.25);                // Normal + Standard, the new number
            ss.add(3, 2, 5, 1, 0.25);                    // the same, from the older reading
            ss.add(d + 1, 3, 2, 0.5, 0);
            java.util.List<double[]> rows = ss.list();
            check(rows.size() == 2 && rows.get(0)[0] == d + 1 && rows.get(0)[1] == 2 && rows.get(0)[2] == 20
                    && rows.get(1)[1] == 3 && rows.get(1)[2] == 2,
                    "Shark 6 stats: one row per mode whichever reading filed it");
        } finally {
            Trips.setCar(CarModel.SEALION_7);
        }
        check(Live.modeKey(Live.SHARK_DM + 5) == null, "Sealion: the Shark's numbers mean nothing");
        check("\u221242".equals(Live.powerFigure(-42.4f, false)) && "118".equals(Live.powerFigure(118f, false))
                && "0".equals(Live.powerFigure(-0.3f, false)) && Live.powerFigure(-40f, true).startsWith("\u2212"),
                "power figure: a minus while regen braking (#53)");
        check(Live.socColor(21, 1) == 1 && Live.socColor(20, 1) == Live.SOC_LOW && Live.socColor(11, 1) == Live.SOC_LOW
                && Live.socColor(10, 1) == 0xFFFF4D3D && Live.socColor(-1, 1) == 1, "battery colours: yellow at 20%, red at 10% (#53)");
        check("pure_regen_high".equals(Live.regenKey(3)) && Live.regenKey(0) == null, "regen level names");
        Live.Stats st = new Live.Stats();
        Live.Energy e = new Live.Energy(st);
        e.add(100, 36, 0, 3, 0);
        e.add(100, 36, 0, 3, 3_600);           // 100 kW for 3.6 s = 0.1 kWh out, 36 m
        e.add(-50, 36, 0, 3, 7_200);           // -50 kW for 3.6 s = 0.05 kWh back
        check(Math.abs(e.outKwh - 0.1) < 1e-6 && Math.abs(e.inKwh - 0.05) < 1e-6, "energy: out and back added up");
        check(Math.abs(e.km - 0.072) < 1e-6, "energy: distance from speed");
        check(e.backPct() == 50 && e.peakOut == 100 && e.peakIn == 50, "energy: 50 % won back, peaks held");
        double[] row = st.rows.get(Live.Stats.key(0, 3));
        check(row != null && Math.abs(row[1] - 0.1) < 1e-6 && Math.abs(row[2] - 0.05) < 1e-6, "stats: Normal + High filled");
        e.add(-50, 36, 0, 3, 60_000);          // a gap: skipped
        check(Math.abs(e.inKwh - 0.05) < 1e-6, "energy: a gap is not guessed");
        e.add(0, 0, 0, 3, 61_000);             // parked
        e.add(10, 20, 2, 2, 61_000 + 11 * 60_000L);
        check(e.outKwh == 0 && e.peakOut == 10, "energy: moving after 10 min parked = a new drive");
        check(row[1] > 0.09, "stats: kept across drives");
        e.add(10, 20, Integer.MIN_VALUE, 2, 61_000 + 11 * 60_000L + 1000);
        check(st.rows.size() == 1, "stats: unknown mode not filed");
        Live.Stats st2 = new Live.Stats();
        st2.load(st.save());
        check(st2.rows.size() == 1 && Math.abs(st2.rows.get(3)[1] - row[1]) < 1e-9, "stats: saved and loaded");
        st2.load("junk;1:2;x:1:2:3");
        check(st2.rows.isEmpty(), "stats: junk ignored");
        check(new Live.Energy(null).backPct() == -1, "energy: nothing to say yet");
        check(Math.abs(Live.per100(10, 2, 0.4) - 16f) < 1e-4 && Live.per100(0.5, 1, 0) == -1, "kWh/100 per mode");
        // Which wheels drive: the car's own drive configuration says (3 on the owner's rear-drive
        // car, every snapshot). The all-wheel-drive cars in #53 give no front-motor speed (8191,
        // like the rear-drive car) and one peaked at 192 kW, so nothing the drive shows tells them apart.
        final int none = Integer.MIN_VALUE;
        check(Live.awd(4, 8191, 192) && Live.awd(2, 8191, 0) && Live.awd(4, Float.NaN, 0),
                "drive configuration 2 or 4: all-wheel drive, with no motor speed and under 240 kW");
        check(!Live.awd(3, 8191, 138) && !Live.awd(3, Float.NaN, 0) && !Live.awd(1, 8191, 138) && !Live.awd(5, 8191, 138)
                && !Live.awd(0, 8191, 138) && !Live.awd(none, 8191, 138) && !Live.awd(7, 8191, 138),
                "any other drive configuration, or none: not called all-wheel drive on that alone");
        check(Live.awd(none, 3200, 50) && Live.awd(none, 8191, 300) && Live.awd(3, 8191, 300) && Live.awd(0, 3200, 50),
                "a front-motor speed or over 240 kW is all-wheel drive whatever the configuration reads");
        check(Live.rwd(3, 8191, 138) && Live.rwd(3, Float.NaN, 0) && !Live.rwd(3, 8191, 300) && !Live.rwd(3, 3200, 50)
                && !Live.rwd(4, 8191, 192) && !Live.rwd(2, Float.NaN, 0),
                "under the car: rear-wheel drive on the car's own word (3), unless the drive shows a second motor");
        check(!Live.rwd(none, 8191, 138) && !Live.rwd(0, 8191, 138) && !Live.rwd(1, 8191, 138) && !Live.rwd(5, Float.NaN, 0)
                && !Live.rwd(7, 8191, 0),
                "under the car: neither when the car hasn't said which wheels drive (not rear-wheel drive by default)");
        check(Live.driveWord(3).equals("rear-wheel drive") && Live.driveWord(4).equals("four-wheel drive")
                && Live.driveWord(2).equals("dual drive") && Live.driveWord(0).equals("not known to the car")
                && Live.driveWord(9).isEmpty() && Live.driveWord(none).isEmpty(), "drive configuration in words, for the car report");
        check(Live.driveDialMax(false, 120f, 138f) == 250 && Live.driveDialMax(false, Float.NaN, 0f) == 250,
                "power dial: one motor runs to 250 kW");
        check(Live.driveDialMax(true, 0f, 0f) == 400 && Live.driveDialMax(true, Float.NaN, 192f) == 400,
                "power dial: all-wheel drive runs to 400 kW from the start (pama84-spec's peaked at 192)");
        check(Live.driveDialMax(false, 250f, 0f) == 400 && Live.driveDialMax(false, 10f, 251f) == 400,
                "power dial: past 245 kW it runs to 400 either way");
        check(Live.chargeDialMax(7f) == 25 && Live.chargeDialMax(22f) == 25 && Live.chargeDialMax(Float.NaN) == 25,
                "charging dial: AC runs to 25 kW");
        check(Live.chargeDialMax(91.2f) == 250 && Live.chargeDialMax(230f) == 250, "charging dial: a fast charger runs to 250 kW (the big battery takes 230)");
        check(!Live.rpmOk(8191) && Live.rpmOk(4500), "motor speed: 8191 means none");
        check(Live.consumptionOk(16.0f) && !Live.consumptionOk(102.3f) && !Live.consumptionOk(0), "kWh/100km: 102.3 and 0 are no data");

        check(Live.tyreText(442).equals("44.2"), "tyres: 442 = 44.2 (psi on the owner's car)");
        check(Live.tyreText(24).equals("2.4"), "tyres: a bar car");
        check(Live.tyreText(2900).equals("290"), "tyres: a kPa car, no decimals");
        check(Live.tyreText(0).equals("–") && Live.tyreText(Float.NaN).equals("–") && Live.tyreText(65535).equals("–"),
                "tyres: nothing to show");
        check(Live.tyreTempOk(29) && !Live.tyreTempOk(255), "tyre temperature: 255 = no data");

        check(Live.kmPerHour(7f, 16f) == 44, "7 kW at 16 kWh/100km = 44 km an hour");
        check(Live.kmPerHour(Float.NaN, 16f) == -1 && Live.kmPerHour(359.4f, 102.3f) == -1, "no figure without both");
        check(Live.kmPerHour(0, 16f) == -1, "not charging: nothing added");

        check(Live.charging(1) && Live.charging(2) && Live.charging(3), "AC, DC, both: charging view");
        check(!Live.charging(0) && !Live.charging(4) && !Live.charging(-1), "unplugged or V2L: driving view");

        // Live on the dash. The dash shows our picture only inside its navigation display, which
        // the car keeps where any app can read it: 1 off, 2 simple, 3 small, 4 full.
        check(Live.navWord(1).equals("off") && Live.navWord(2).equals("simple") && Live.navWord(3).equals("small")
                && Live.navWord(4).equals("full") && Live.navWord(0).isEmpty() && Live.navWord(none).isEmpty(),
                "dash navigation display in words, for the car report");
        check(Live.dashState(true, "overlay 2038", true, 0, null, 4).equals("overlay 2038, nav 4")
                && Live.dashState(true, "window context 2037", true, 1, "no dash display", none).equals("window context 2037"),
                "dash: up, and by which kind of window; the navigation display when the car keeps one");
        check(Live.dashState(true, null, true, 2, null, 4).equals("waiting, map 2, nav 4")
                && Live.dashState(true, null, false, 3, null, 4).equals("waiting, map 3, nav 4"),
                "dash: stepping aside for the phone's map (2 CarPlay, 3 Android Auto)");
        check(Live.dashState(true, null, false, 0, null, 1).equals("waiting for the car, nav 1")
                && Live.dashState(true, null, false, 1, "no dash display", 4).equals("waiting for the car, nav 4"),
                "dash: wanted, but the car isn't answering");
        check(Live.dashState(true, null, true, 0, "no dash display", 4).equals("no dash display, nav 4")
                && Live.dashState(true, null, true, 0, null, 4).equals("starting, nav 4"),
                "dash: wanted and the car answers, but the picture isn't up: why");
        check(Live.dashState(false, null, true, 0, null, 4).equals("off, nav 4")
                && Live.dashState(false, "overlay 2038", false, 2, "no dash display", none).equals("off"),
                "dash: switched off says off, whatever else is going on");
        check(java.util.Arrays.equals(Live.dashWays(true), new int[]{Live.DASH_OVERLAY, Live.DASH_WINDOW, Live.DASH_DISPLAY})
                && java.util.Arrays.equals(Live.dashWays(false), new int[]{Live.DASH_WINDOW, Live.DASH_DISPLAY}),
                "dash: an overlay window first when the app may draw one, else a presentation window");
        // Over the phone's map: only with the accessibility service there, never without the car.
        check(Live.dashUp(true, 0, false) && Live.dashUp(true, 1, false)
                && !Live.dashUp(true, 2, false) && !Live.dashUp(true, 3, false),
                "dash: makes way for CarPlay and Android Auto by default");
        check(Live.dashUp(true, 2, true) && Live.dashUp(true, 3, true) && !Live.dashUp(false, 3, true),
                "dash: stays over a phone's map with the service, but not when the car is quiet");
        String full = "au.x/au.x.NagAccess";
        check(Live.accessList(null, "au.x", "NagAccess", true).equals(full)
                && Live.accessList("null", "au.x", "NagAccess", true).equals(full)
                && Live.accessList("", "au.x", "NagAccess", false).isEmpty(),
                "accessibility list: ours alone in an empty one");
        check(Live.accessList("a/.B:c/.D", "au.x", "NagAccess", true).equals("a/.B:c/.D:" + full)
                && Live.accessList("a/.B:au.x/.NagAccess:c/.D", "au.x", "NagAccess", false).equals("a/.B:c/.D")
                && Live.accessList("a/.B:" + full, "au.x", "NagAccess", true).equals("a/.B:" + full),
                "accessibility list: everyone else's stay, ours is in once whichever way it was spelt");
        check(Live.accessListed("a/.B:" + full, "au.x", "NagAccess") && Live.accessListed("au.x/.NagAccess", "au.x", "NagAccess")
                && !Live.accessListed(null, "au.x", "NagAccess") && !Live.accessListed("a/.B:au.x/.NagAccess2", "au.x", "NagAccess"),
                "accessibility list: ours found in either spelling, not in somebody else's name");
        // The app is a fresh process at every start (BYD stops it at power-off), so its picture can
        // be on the dash display before BYD's own map is: put up afresh a few seconds in, and a
        // presentation window, which a later map covers, once more after that.
        check(Live.dashAfresh(0, true) && Live.dashAfresh(0, false), "dash: put up afresh once at every car start");
        check(Live.dashAfresh(1, false) && !Live.dashAfresh(1, true) && !Live.dashAfresh(2, false),
                "dash: a presentation window once more later in the start, an overlay not");
        // Day and night. 0x13 is what the owner's car reads by day (a car, not night); night and
        // "not known" both keep the dark picture, since a light one on a dark dash glares at night.
        check(Live.dashDay(0x13) && Live.dashDay(0x11) && !Live.dashDay(0x23) && !Live.dashDay(0x03) && !Live.dashDay(0),
                "dash: day colours only when the car says it is not night");
        check(Live.dashLook(true) == Live.DashLook.DAY && Live.dashLook(false) == Live.DashLook.NIGHT
                && Live.DashLook.NIGHT.bg == 0xFF000000 && Live.DashLook.DAY.bg == 0xFFDFE1E3,
                "dash: black at night, the grey of BYD's own day map by day");
        class Wcag {   // contrast of two colours, 1 (none) to 21 (black on white)
            double lum(int c) {
                double[] w = {0.2126, 0.7152, 0.0722};
                double l = 0;
                for (int i = 0; i < 3; i++) {
                    double v = ((c >> (16 - 8 * i)) & 0xFF) / 255.0;
                    l += w[i] * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
                }
                return l;
            }

            double ratio(int a, int b) {
                double x = lum(a), y = lum(b);
                return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
            }
        }
        Wcag wcag = new Wcag();
        for (Live.DashLook k : new Live.DashLook[]{Live.DashLook.NIGHT, Live.DashLook.DAY}) {
            String by = k.day ? "day" : "night";
            check(wcag.ratio(k.text, k.bg) >= 7 && wcag.ratio(k.sub, k.bg) >= 4.5 && wcag.ratio(k.accentText, k.bg) >= 4.5,
                    "dash by " + by + ": figures, labels and regen text read on the ground");
            check(wcag.ratio(k.regenFigure, k.bg) >= 3.5 && wcag.ratio(k.redFigure, k.bg) >= 3.5,
                    "dash by " + by + ": the small kW figures round the arc read");
            boolean fills = wcag.ratio(k.accent, k.bg) >= 3 && wcag.ratio(k.red, k.bg) >= 3 && wcag.ratio(k.marker, k.bg) >= 3;
            for (int m = 0; m <= 3; m++) fills &= wcag.ratio(k.mode(m), k.bg) >= 3;
            check(fills, "dash by " + by + ": the arc's fills, its marker and every drive mode's colour stand out");
            check(wcag.ratio(k.dim, k.bg) >= 2.5 && wcag.ratio(k.regenTick, k.bg) >= 2.5
                    && wcag.ratio(k.track, k.bg) > 1.2 && wcag.ratio(k.track, k.bg) < wcag.ratio(k.dim, k.bg),
                    "dash by " + by + ": the ticks show, the track stays a hairline behind them");
            check(k.mode(1) != k.mode(0) && k.mode(2) != k.mode(0) && k.mode(3) != k.mode(0) && k.mode(1) != k.mode(3),
                    "dash by " + by + ": each drive mode keeps a colour of its own");
        }
        // #53: kW or PS, this drive's top speed and peaks.
        check(Math.round(Live.power(100, true)) == 136 && Live.power(100, false) == 100 && Float.isNaN(Live.power(Float.NaN, true)),
                "100 kW is 136 PS; kW stays kW; no reading stays no reading");
        check(Live.powerUnit(true, "KM").equals("KM") && Live.powerUnit(false, "PS").equals("kW"), "unit word");
        check(Live.peaks(0, 0, 0, false, "PS", "Top", "Peak", "Regen").isEmpty(), "nothing before the drive moves");
        check(Live.peaks(128.4f, 142.2f, 45f, false, "PS", "Top", "Peak", "Regen").equals("Top 128 km/h  ·  Peak 142 kW  ·  Regen 45 kW"),
                "peaks line in kW: " + Live.peaks(128.4f, 142.2f, 45f, false, "PS", "Top", "Peak", "Regen"));
        check(Live.peaks(60, 100, 0, true, "PS", "Top", "Peak", "Regen").equals("Top 60 km/h  ·  Peak 136 PS"), "peaks line in PS");
        check(Live.regenDialMax(false) == 150 && Math.round(Live.power(Live.regenDialMax(true), true)) == 200,
                "regen side: 150 kW, or 200 PS");
        check(Live.speedDialMax(false, 120) == 200 && Live.speedDialMax(true, 120) == 220
                && Live.speedDialMax(false, 195) == 260 && Live.speedDialMax(true, 205) == 220 && Live.speedDialMax(true, 212) == 260
                && Live.speedDialMax(true, Float.NaN) == 220, "speed dial: 200, 220 on AWD, 260 near the top");
        check(Live.miniBg(100) == 0xFF101114 && (Live.miniBg(5) >>> 24) == Math.round(20 * 255 / 100f)
                && (Live.miniBg(80) & 0xFFFFFF) == 0x101114, "mini window background: never below 20 % solid");
        String L = "com.android.launcher3";
        check(Live.miniShown(true, L, L) && !Live.miniShown(true, "com.byd.tunein", L) && Live.miniShown(false, "com.byd.tunein", L),
                "home screen only: on the home screen yes, over another app no, switched off everywhere");
        check(Live.miniShown(true, null, L) && Live.miniShown(true, L, null),
                "home screen only, but the app in front can't be known: shows, as before");
        Live.Energy te = new Live.Energy(null);
        te.add(20, 50, 1, 1, 1000);
        te.add(20, 112, 1, 1, 2000);
        te.add(20, 655.35f, 1, 1, 3000);   // filler, not a speed
        te.add(20, Float.NaN, 1, 1, 4000);
        check(te.topSpeed == 112, "top speed is the highest real reading: " + te.topSpeed);
        te.reset();
        check(te.topSpeed == 0, "a new drive starts its top speed again");
        // The picture needs the dash's navigation display at Full. Asked for when Live on the dash
        // is switched on and once per start, with the message the car's own Instrument settings
        // page sends; put back when it is switched off.
        check(Live.navAsk(true, 1) && Live.navAsk(true, 2) && Live.navAsk(true, 3),
                "dash wanted, navigation display off, simple or small: ask the dash for full");
        check(!Live.navAsk(true, 4) && !Live.navAsk(false, 1) && !Live.navAsk(true, none) && !Live.navAsk(true, 0) && !Live.navAsk(true, 7),
                "already full, dash not wanted, or a car that doesn't keep the setting: nothing is sent");
        check(Live.navBack(1, 4) == 1 && Live.navBack(2, 4) == 2 && Live.navBack(3, 4) == 3,
                "dash switched off: back to the size it had before");
        check(Live.navBack(1, 2) == 0 && Live.navBack(4, 4) == 0 && Live.navBack(0, 4) == 0 && Live.navBack(none, 4) == 0
                && Live.navBack(2, none) == 0, "the driver picked another size since, or nothing was remembered: left alone");
        check(java.util.Arrays.equals(Live.NAV_MESSAGE_KEYS, new String[]{"msgType", "subtype", "DataType", "mode"})
                && java.util.Arrays.equals(Live.navMessage(4), new int[]{3, 3, 30, 4})
                && java.util.Arrays.equals(Live.navMessage(1), new int[]{3, 3, 30, 1}),
                "the navigation display message, as the car's Instrument settings page sends it");
        // The read-back, as NagService.navStep walks it on a dash that never changes: three
        // sends a look apart, then it keeps looking until 30 s are up (it used to stop one look
        // after the third send, at 4.5 s).
        int navSends = 0, navLook = 0;
        while (!Live.navGiveUp(++navLook)) if (Live.navSend(navSends)) navSends++;
        check(navSends == 3 && navLook == 21 && (navLook - 1) * 1500 == 30_000,
                "a dash that doesn't answer: 3 sends, 30 s of looking (" + navSends + " sends, gave up at look " + navLook + ")");

        driverSide();
        driveUse();
        compare();

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("LiveTest: all passed");
    }

    private static void check(boolean ok, String what) {
        if (ok) {
            System.out.println("PASS " + what);
        } else {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** #53 (pama84 21 Dec): Live's settings button on the driver's side. Values from real car
     *  reports (getprop): owner's AU car K5Y6TK area au / 61 / Australia/Brisbane (language en-US,
     *  so the language can't be used); NZ M6ZGG6 au / 61; UK Z49WX4 eu / 44; pama84 BX2PRR (Austria)
     *  eu / 31; Jordan MKEK2P none of them. */
    static void driverSide() {
        int A = Live.SIDE_AUTO, L = Live.SIDE_LEFT, R = Live.SIDE_RIGHT;
        check(!Live.driverLeft("au", "61", "Australia/Brisbane", A), "owner's AU car: right-hand drive, button stays top right");
        check(!Live.driverLeft("au", "61", "Pacific/Auckland", A), "NZ car (BYD's AU market, 61): right-hand drive");
        check(!Live.driverLeft("eu", "44", "Europe/London", A), "UK car (eu market, 44): right-hand drive");
        check(Live.driverLeft("eu", "31", "Europe/Vienna", A), "pama84's car (eu, 31): left-hand drive, button bottom left");
        check(Live.driverLeft("eu", "49", null, A) && Live.driverLeft("eu", "36", null, A), "Germany 49, Hungary 36: left");
        check(!Live.driverLeft("eu", "353", null, A) && !Live.driverLeft(null, "81", null, A), "Ireland 353, Japan 81: right");
        check(!Live.driverLeft("au", null, null, A), "AU market without a country code: right");
        check(Live.driverLeft(null, null, "Asia/Amman", A), "Jordan car (no BYD props): left by its time zone");
        check(!Live.driverLeft(null, null, "Australia/Perth", A) && !Live.driverLeft(null, null, "Europe/London", A),
                "no props: Australian or UK time zone, right");
        check(!Live.driverLeft(null, null, null, A) && !Live.driverLeft("", " ", "", A),
                "nothing known: right, where the button has always been");
        check(!Live.driverLeft(null, null, "GMT", A) && !Live.driverLeft(null, null, "Etc/UTC", A),
                "a time zone that says nothing about a country: right");
        check(Live.driverLeft("au", "61", "Australia/Brisbane", L) && !Live.driverLeft("eu", "31", "Europe/Vienna", R),
                "the owner's switch wins both ways");
        check(Live.driverLeft("eu", "31", null, 99) == Live.driverLeft("eu", "31", null, A), "a stray saved value counts as auto");
    }

    /** #89 (prochford783, report GUDRTJ): the dash said 16.4 kWh/100 km over 5.9 km while the
     *  Trips tab said 21.4 over 5.6 km (1.2 kWh) for the same drive. The dash only counted the
     *  motor; the car's trip counter counts everything that left the battery (A/C was on). The
     *  dash now leads with the car's trip, as the Trips tab does, and keeps the motor as a
     *  second line. */
    static void driveUse() {
        Trips.Trip t = new Trips.Trip();
        t.km = 5.6f;
        t.kwh = 1.2f;
        Live.DriveUse u = Live.driveUse(t, 5.9, 1.2, 0.232);
        check(u.car && Math.abs(u.per100 - 21.4f) < 0.05f && Math.abs(u.km - 5.6f) < 1e-4,
                "#89: the car's trip leads: 21.4 over 5.6 km, the Trips tab's figure");
        check(Math.abs(u.motor100 - 16.4f) < 0.05f, "#89: the motor-only 16.4 kept as the second line");

        Trips.Trip shortT = new Trips.Trip();
        shortT.km = 0.6f;
        shortT.kwh = 0.2f;
        u = Live.driveUse(shortT, 0.7, 0.15, 0);
        check(!u.car && u.per100 == -1 && Math.abs(u.km - 0.7f) < 1e-4 && u.motor100 == -1,
                "under a km on the car's trip: no figure yet (as before), motor km, no second line");

        Trips.Trip noKwh = new Trips.Trip();
        noKwh.km = 8f;
        u = Live.driveUse(noKwh, 8.2, 1.6, 0.2);
        check(!u.car && Math.abs(u.per100 - Live.per100(8.2, 1.6, 0.2)) < 1e-4 && u.motor100 == -1,
                "car gives no trip kWh: the motor figure, as before, and no second line");

        Trips.Trip stale = t.copy();
        stale.stale = true;
        u = Live.driveUse(stale, 2.0, 0.4, 0.05);
        check(!u.car && Math.abs(u.km - 2.0f) < 1e-4, "the last drive's counters read again after a start: not this drive");
        Trips.Trip unseen = t.copy();
        unseen.unseen = true;
        check(!Live.driveUse(unseen, 2.0, 0.4, 0.05).car, "a trip read back from the file, not yet seen going on: not this drive");

        u = Live.driveUse(null, 3.0, 0.6, 0.1);
        check(!u.car && Math.abs(u.per100 - Live.per100(3.0, 0.6, 0.1)) < 1e-4, "no car trip at all: the motor figure");

        u = Live.driveUse(t, 0.4, 0.1, 0);
        check(u.car && u.motor100 == -1, "car's trip ready but under a km of motor count: no second line");
        check(Live.driveUse(null, 0, 0, 0).per100 == -1, "nothing yet: no figure");
    }

    /** #118: the dash's comparison, now shared with the Live page. */
    static void compare() {
        Live.Compare c = Live.compare(17.3f, 18.5f);
        check(c.hasDiff() && Math.abs(c.diff + 1.2f) < 1e-3 && !c.same() && Math.abs(c.place() - 0.35f) < 1e-3, "1.2 better: left of the middle");
        c = Live.compare(18.7f, 18.5f);
        check(c.same() && c.place() > 0.5f, "0.2 apart is the same");
        check(Live.compare(40f, 18f).place() == 1f && Live.compare(6f, 18f).place() == 0f, "past 4 the marker stops at the end");
        c = Live.compare(-1, 18.5f);
        check(!c.hasMine() && !c.hasDiff(), "the first kilometre: nothing to show or compare");
        c = Live.compare(17.3f, Float.NaN);
        check(c.hasMine() && !c.hasDiff(), "no recent figure from the car: this drive alone");
        check(!Live.compare(17.3f, 0f).hasDiff(), "a recent figure of 0 is no reading, not 17.3 worse");
    }
}
