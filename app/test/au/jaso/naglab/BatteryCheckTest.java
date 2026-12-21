package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** The battery test's cross-checks: the driving check (trip counter against the battery's own
 *  figure over the drives after the test), the charger range, and what goes to the collector. */
public class BatteryCheckTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static long t0 = 1_763_000_000_000L;   // a test that finished here

    /** One drive, h hours after the test: trip counter kWh, battery figure start/end, soc start/end. */
    static Trips.Trip drive(float h, float kwh, float bat0, float bat1, int soc0, int soc1) {
        Trips.Trip t = new Trips.Trip();
        t.start = t0 + (long) (h * 3_600_000L);
        t.end = t.start + 20 * 60_000L;
        t.km = kwh * 5;
        t.kwh = kwh;
        t.batStart = bat0;
        t.batEnd = bat1;
        t.socStart = soc0;
        t.socEnd = soc1;
        return t;
    }

    public static void main(String[] args) {
        // A week of drives from full, the way prochford's car counts: trip counter about 94% of
        // the battery figure's drop (his 72 trips, Nov-Dec 2026: 0.92-0.95 per drive).
        List<Trips.Trip> trips = new ArrayList<>();
        trips.add(drive(-5, 3.0f, 60f, 56.8f, 73, 69));   // before the test: not counted
        float bat = 82.4f;
        int soc = 100;
        for (int i = 0; i < 9; i++) {
            float drop = 3.4f;
            trips.add(drive(2 + i * 12, Math.round(drop * 0.94f * 10) / 10f, bat, bat - drop, soc, soc - 4));
            bat -= drop;
            soc -= 4;
        }
        // the #28 stuck reading: driven 25 km, battery figure didn't move
        trips.add(drive(120, 4.4f, bat, bat - 0.1f, soc, soc));
        float[] d = Trips.driveAfter(trips, t0);
        check(d[2] == 8, "drives after the test counted until 25 kWh, the one before left out (" + (int) d[2] + ")");
        check(Math.abs(d[1] - 27.2f) < 0.05f, "stops at the drive that reaches 25 kWh: 27.2 (" + d[1] + ")");
        List<Trips.Trip> stuck = new ArrayList<>(trips.subList(0, 4));
        stuck.add(drive(50, 4.4f, 72f, 71.9f, 88, 88));
        check(Trips.driveAfter(stuck, t0)[2] == 3, "the #28 stuck reading is left out");
        float r = d[0] / d[1];
        check(Trips.driveAgrees(r), "trip counter at " + Math.round(r * 100) + "% of it agrees");
        check(d[3] == 0, "no charge in between");

        // A charge after the fourth drive ends the check there.
        List<Trips.Trip> charged = new ArrayList<>(trips.subList(0, 5));
        Trips.Trip back = drive(80, 3.2f, 75f, 71.6f, 91, 87);
        charged.add(back);
        float[] dc = Trips.driveAfter(charged, t0);
        check(dc[3] == 1 && dc[2] == 4, "a charge between drives ends the check (" + (int) dc[2] + " drives)");
        check(dc[1] < Trips.DRIVE_MIN_KWH, "so it never gets to " + Trips.DRIVE_MIN_KWH + " kWh");

        // A battery figure 8% high: the trip counter then counts only ~87% of its drop.
        List<Trips.Trip> high = new ArrayList<>();
        for (int i = 0; i < 9; i++) high.add(drive(2 + i * 12, 3.0f, 80f - i * 3.45f, 80f - (i + 1) * 3.45f, 100 - i * 4, 96 - i * 4));
        float[] dh = Trips.driveAfter(high, t0);
        check(!Trips.driveAgrees(dh[0] / dh[1]) && dh[0] / dh[1] < Trips.DRIVE_LO,
                "an overstated battery figure shows as low (" + Math.round(dh[0] / dh[1] * 100) + "%)");

        check(Trips.driveAfter(trips, 0)[2] == 0, "no test, no check");

        // The charger range: the owner's 15 Nov test (75.6 into the battery, charger 81.4).
        check(Trips.chargerAgrees(75.6f / 81.4f), "93% from the charger agrees");
        check(!Trips.chargerAgrees(75.6f / 75.0f) && !Trips.chargerAgrees(75.6f / 100f), "over 100% or 76% doesn't");

        // The car report's 30-day figure takes every checkable drive.
        float[] all = Trips.counterVsBattery(trips, t0 - 10 * 3_600_000L);
        check(all[2] == 10, "30-day figure: the drive before the test counts too, the stuck one doesn't (" + (int) all[2] + ")");

        // What goes to the collector, and that a resend with the driving check gets through.
        Calendar cal = Calendar.getInstance();
        Share.Result s = new Share.Result();
        s.id = "0123456789abcdef0123456789abcdef";
        s.pack = 82.56f;
        s.full = 82.6f;
        s.lowPct = 8;
        s.odo = 6000;
        s.endWall = t0;
        String before = s.key();
        String j0 = Share.json(s, cal);
        check(!j0.contains("drive_"), "no driving check until it's been driven");
        s.driveKwh = d[0];
        s.driveBat = d[1];
        String j1 = Share.json(s, cal);
        check(j1.contains("\"drive_kwh\":" + String.format(java.util.Locale.US, "%.1f", d[0])) && j1.contains("\"drive_bat\":27.2"),
                "then both figures go");
        check(!before.equals(s.key()), "and it counts as something new to send");
        check(before.equals(Share.key(t0, Float.NaN, false)), "a result sent by the last version isn't sent again just for this");

        check("K7QM4RXT".equals(Share.verifyCode("{\"ok\":true,\"shared\":7,\"verify\":\"K7QM4RXT\",\"verify_url\":\"https://x/v/K7QM4RXT\"}")),
                "the report code is read from the collector's answer");
        check(Share.verifyCode("{\"ok\":true,\"shared\":7}") == null && Share.verifyCode("{\"ok\":false,\"verify\":\"K7QM4RXT\"}") == null
                && Share.verifyCode("{\"ok\":true,\"verify\":\"K7QM0RXT\"}") == null, "no code, a refusal or a code with a 0 in it isn't one");

        // The report says the same as the Health page and gives the address.
        Trips.TestRun test = new Trips.TestRun();
        test.state = Trips.TestRun.DONE;
        test.lowSoc = 8;
        test.lowBat = 6.8f;
        test.endBat = 82.4f;
        test.fullKwh = 82.6f;
        test.endWall = t0;
        test.lowOdo = 6000;
        String html = Trips.report(trips, null, test, 81.4f, null, 6000, Float.NaN, Float.NaN, "0.10.20-exp1", t0 + 200 * 3_600_000L, cal, "K7QM4RXT");
        check(html.contains("On the 8 drives") && html.contains("Checked two ways") && html.contains("so it agrees"), "report: driving check");
        check(html.contains(Share.URL + "/v/K7QM4RXT"), "report: the address to check it");
        check(html.contains("normal for a home charger"), "report: charger check");
        String bare = Trips.report(trips, null, test, Float.NaN, null, 6000, Float.NaN, Float.NaN, "0.10.20-exp1", t0, cal);
        check(!bare.contains("/v/") , "not shared: no address");

        if (fails > 0) {
            System.out.println("BatteryCheckTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("BatteryCheckTest: all passed");
    }
}
