package au.jaso.naglab;

import java.io.File;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * km or miles (issue #36). The car hands over distances in whatever unit its own screen is set
 * to, so the owner's pick only changes the words, except where a figure leaves the car (the
 * battery share, the petrol sum and the km bands other cars are grouped in), which always go in km.
 * Run from app/ (test/run.sh does).
 */
public class UnitsTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static final Pattern KM = Pattern.compile("(?<![A-Za-z])km(?![A-Za-z])");

    public static void main(String[] a) {
        // ---- km (the default): nothing changes ----
        Units.use(false);
        check(!Units.miles(), "km is the default");
        check(Units.word().equals("km"), "the word is km");
        check(Words.t("unit_km").equals("km"), "km car: unit_km says km");
        check(Words.f("batt_range", 312).equals("312 km range"), "km car: the range line is as before");
        check(Units.toKm(100f) == 100f && Units.fromKm(100f) == 100f, "km car: no conversion");

        // ---- miles ----
        Units.use(true);
        check(Units.miles(), "miles picked");
        check(Units.word().equals("mi"), "the word is mi");
        check(Words.t("unit_km").equals("mi"), "miles car: unit_km says mi");
        check(Words.t("unit_kwh_100km").equals("kWh/100mi"), "miles car: kWh/100mi");
        check(Words.f("batt_range", 194).equals("194 mi range"), "miles car: the range number is the car's, only the word changes");
        check(Words.f("pure_range_both", 194, 180).equals("194 mi (~180 mi)"), "every km in a line changes");
        check(Words.t("trips_km_left").equals("mi left"), "a line starting with km");
        check(Words.t("batt_price_l100").contains("100 km"),
                "petrol use stays in litres per 100 km (that's how the owner enters it)");
        check(Math.abs(Units.toKm(100f) - 160.934f) < 0.01f, "100 mi = 160.9 km");
        check(Math.abs(Units.fromKm(160.934f) - 100f) < 0.01f, "160.9 km = 100 mi");
        check(Float.isNaN(Units.toKm(Float.NaN)), "unknown stays unknown");
        // kWh per 100 mi -> per 100 km: the same energy over 1.609 times the distance
        check(Math.abs(Units.per100Km(28.0f) - 17.40f) < 0.01f, "28 kWh/100mi = 17.4 kWh/100km");
        // petrol: the owner's L/100km against the drive converted to km
        check(Math.abs(Trips.petrolCost(Units.toKm(62.137f), 80, 200) - 16.0f) < 0.01f,
                "62.1 mi at 8 L/100km and $2/L = $16");

        // Every line in every language: with miles on, no km is left except the ones kept on purpose.
        for (String dir : new String[]{"values", "values-pl", "values-de"}) {
            File f = new File("res/" + dir + "/strings.xml");
            if (!f.isFile()) continue;
            Map<String, String> m = Words.read(f);
            for (Map.Entry<String, String> e : m.entrySet()) {
                String said = Units.say(e.getKey(), e.getValue());
                boolean kept = Units.KEEP_KM.contains(e.getKey());
                if (kept) check(said.equals(e.getValue()), dir + " " + e.getKey() + ": kept in km");
                else check(!KM.matcher(said).find(), dir + " " + e.getKey() + ": no km left: " + said);
                // a fixed distance written into a line (a warranty's 160,000 km) must not turn into miles
                check(kept || !Pattern.compile("(?<![/\\d])\\d[\\d,. ]*\\s?km").matcher(e.getValue().replaceAll("%\\d+\\$[^ ]*", "")).find(),
                        dir + " " + e.getKey() + ": a fixed km figure needs KEEP_KM or a gap");
            }
        }
        Units.use(false);
        System.out.println("UnitsTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
