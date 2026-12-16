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
        check(!Live.awd(8191, 138) && Live.awd(3200, 50) && Live.awd(8191, 300), "AWD: front motor or over 240 kW");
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
}
