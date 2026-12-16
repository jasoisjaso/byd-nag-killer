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
        Live.Energy e = new Live.Energy();
        e.add(100, 0);
        e.add(100, 3_600);           // 100 kW for 3.6 s = 0.1 kWh out
        e.add(-50, 7_200);           // -50 kW for 3.6 s = 0.05 kWh back
        check(Math.abs(e.outKwh - 0.1) < 1e-6 && Math.abs(e.inKwh - 0.05) < 1e-6, "energy: out and back added up");
        check(e.backPct() == 50 && e.peakOut == 100 && e.peakIn == 50, "energy: 50 % won back, peaks held");
        e.add(-50, 60_000);          // page was closed: the gap is skipped
        check(Math.abs(e.inKwh - 0.05) < 1e-6, "energy: a gap is not guessed");
        e.add(10, 60_000 + 31 * 60_000L);
        check(e.outKwh == 0 && e.peakOut == 10, "energy: 30 min with nothing = a new drive");
        check(new Live.Energy().backPct() == -1, "energy: nothing to say yet");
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
