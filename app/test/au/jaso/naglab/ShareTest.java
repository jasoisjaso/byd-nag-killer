package au.jaso.naglab;

import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;

/** What a shared battery test result contains, and how the collector's answer is read. */
public class ShareTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        Calendar cal = Calendar.getInstance();
        cal.set(2026, Calendar.NOVEMBER, 15, 7, 37, 0);

        // The owner's own test: 15 Nov 2026, 8% to 100%, 82.6 kWh full at 5,560 km, charger 81.4.
        Share.Result r = new Share.Result();
        r.id = "0123456789abcdef0123456789abcdef";
        r.pack = 82.56f;
        r.full = 82.6f;
        r.lowPct = 8;
        r.odo = 5560.4f;
        r.endWall = cal.getTimeInMillis();
        r.charger = 81.4f;
        r.life100 = 17.94f;
        r.dcShare = 0.125f;
        r.charges = 16;
        r.model = "BYD DiLink";
        r.build = "13.1.32.2507200.1 \"x\"";
        r.app = "0.10.0-exp2";
        r.codes = new LinkedHashMap<>();
        r.codes.put("setCpdStatus", 185);
        r.codes.put("getCpdStatus", 187);

        String j = Share.json(r, cal);
        check(j.equals("{\"id\":\"0123456789abcdef0123456789abcdef\",\"pack_kwh\":82.56,\"full_kwh\":82.6,\"low_pct\":8,"
                + "\"odo_km\":6000,\"test_month\":\"2026-11\",\"charger_kwh\":81.4,\"life_kwh100\":17.9,\"dc_share\":0.13,"
                + "\"charges\":16,\"model\":\"BYD DiLink\",\"build\":\"13.1.32.2507200.1 \\\"x\\\"\",\"app\":\"0.10.0-exp2\","
                + "\"codes\":{\"setCpdStatus\":185,\"getCpdStatus\":187}}"), "the result as sent: " + j);
        check(!j.contains("5560") && !j.contains("-15") && !j.toLowerCase().contains("vin"),
                "the exact odometer and the day of the test are not in it, and no VIN");
        r.into = 75.6f;
        check(Share.json(r, cal).contains("\"charger_kwh\":81.4,\"into_kwh\":75.6,"), "what went into the battery is sent with the charger figure");
        r.into = Float.NaN;

        // Nothing typed for the charger, no charges logged, the car's figures missing: left out.
        Share.Result bare = new Share.Result();
        bare.id = r.id;
        bare.pack = 91.3f;
        bare.full = 88.04f;
        bare.lowPct = 10;
        bare.odo = 41499f;
        bare.endWall = r.endWall;
        bare.app = "0.10.0";
        check(Share.json(bare, cal).equals("{\"id\":\"0123456789abcdef0123456789abcdef\",\"pack_kwh\":91.30,"
                + "\"full_kwh\":88.0,\"low_pct\":10,\"odo_km\":41000,\"test_month\":\"2026-11\",\"app\":\"0.10.0\"}"),
                "a bare result leaves out what it doesn't have: " + Share.json(bare, cal));
        check(r.key().equals(r.endWall + ":81.4") && bare.key().equals(r.endWall + ":"),
                "typing in the charger's figure later counts as a change to send");

        List<String[]> shown = Share.shown(r, cal);
        StringBuilder all = new StringBuilder();
        for (String[] row : shown) all.append(row[0]).append('=').append(row[1]).append('\n');
        check(all.toString().contains("Battery health=100% (82.6 of 82.6 kWh)")
                && all.toString().contains("The test=from 8%, Nov 2026, charger gave 81.4 kWh")
                && all.toString().contains("Odometer=about 6,000 km")
                && all.toString().contains("Fast charging=13% of 16 charges")
                && all.toString().contains("the 2 command numbers"), "what the owner is shown matches what is sent:\n" + all);

        String id = Share.newId(new java.util.Random(1));
        check(id.matches("[a-f0-9]{32}") && !id.equals(Share.newId(new java.util.Random(2))), "the id is 32 random hex digits");

        // The collector's real answers (copied from its own test run).
        Share.Baseline first = Share.reply("{\"ok\":true,\"shared\":1,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                + "\"from_km\":0,\"to_km\":20000,\"results\":1,\"enough\":false}}");
        check(first != null && first.shared == 1 && !first.enough && first.results == 1, "first to share: no baseline yet");
        check(Share.line(first).startsWith("Yours is the first result shared."), "and the page says so");

        Share.Baseline few = Share.reply("{\"ok\":true,\"shared\":7,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                + "\"from_km\":0,\"to_km\":20000,\"results\":5,\"enough\":false}}");
        check(Share.line(few).equals("7 owners have shared a result. Others at this distance show here once there are 20."),
                "a few have shared: " + Share.line(few));

        Share.Baseline full = Share.reply("{\"ok\":true,\"shared\":21,\"min_results\":20,\"band\":{\"pack_kwh\":82.56,"
                + "\"from_km\":0,\"to_km\":20000,\"results\":20,\"enough\":true,\"low\":95.4,\"mid\":97.4,\"high\":98.8}}");
        check(full.enough && full.shared == 21 && full.results == 20 && full.low == 95.4f && full.high == 98.8f,
                "20 in the band: the baseline is read");
        check(Share.line(full).equals("Most Sealion 7s between 0 and 20,000 km: 95 to 99% (20 cars)"), Share.line(full));

        check(Share.reply("{\"ok\":false,\"error\":\"busy, try tomorrow\"}") == null && Share.reply("<html>502</html>") == null
                && Share.reply(null) == null, "a refusal or an error page is not an answer");
        Share.Baseline odd = Share.reply("{\"ok\":true,\"shared\":30,\"band\":{\"pack_kwh\":82.56,\"from_km\":0,\"to_km\":20000,"
                + "\"results\":25,\"enough\":true,\"low\":99,\"mid\":97,\"high\":98}}");
        check(odd != null && !odd.enough, "figures out of order are not shown as a baseline");
        Share.Baseline cut = Share.reply("{\"ok\":true,\"shared\":30,\"band\":{\"pack_kwh\":82.56,\"from_km\":0,\"to_");
        check(cut != null && !cut.enough && cut.shared == 30, "an answer cut off part way still counts as sent, with no baseline");
        check(Share.key(r.endWall, 81.4f, false).equals(r.key()) && Share.key(r.endWall, Float.NaN, false).equals(bare.key()),
                "the has-it-gone check and the result agree on what was sent");

        // The baseline bundled with an update, for owners who haven't shared.
        String all2 = "{\"shared\":64,\"min_results\":20,\"bands\":[{\"pack_kwh\":82.56,\"from_km\":0,\"to_km\":20000,"
                + "\"results\":31,\"enough\":true,\"low\":96.1,\"mid\":98,\"high\":99.6},{\"pack_kwh\":91.3,\"from_km\":20000,"
                + "\"to_km\":40000,\"results\":22,\"enough\":true,\"low\":93,\"mid\":95.5,\"high\":97.2}]}";
        Share.Baseline mine = Share.bundled(all2, 82.56f, 5560f);
        check(mine != null && mine.results == 31 && mine.mid == 98f, "the bundled baseline: this car's band is found");
        check(Share.bundled(all2, 91.3f, 25000f).high == 97.2f, "the big battery has its own bands");
        check(Share.bundled(all2, 82.56f, 25000f) == null && Share.bundled(all2, 91.3f, 5000f) == null,
                "a band nobody has filled gives nothing");
        check(Share.bundled(Share.BUNDLED, 82.56f, 5560f) == null && Share.line(null) == null,
                "the baseline this version ships with is empty, and nothing is shown for it");

        // A car set to miles (issue #36): the car's figures are miles, the collector gets km.
        Units.use(true);
        Share.Result uk = new Share.Result();
        uk.id = r.id;
        uk.pack = 91.3f;
        uk.full = 88.04f;
        uk.lowPct = 10;
        uk.odo = 3455f;          // miles: 5,560 km
        uk.life100 = 28.87f;     // kWh/100mi: 17.94 kWh/100km
        uk.endWall = r.endWall;
        uk.app = "0.10.6";
        String ju = Share.json(uk, cal);
        check(ju.contains("\"odo_km\":6000,") && ju.contains("\"life_kwh100\":17.9,"),
                "miles car: the collector still gets km and kWh/100km: " + ju);
        StringBuilder su = new StringBuilder();
        for (String[] row : Share.shown(uk, cal)) su.append(row[0]).append('=').append(row[1]).append('\n');
        check(su.toString().contains("Odometer=about 3,000 mi") && su.toString().contains("28.9 kWh/100mi"),
                "miles car: the owner is shown their own unit:\n" + su);
        check(Share.bundled(all2, 82.56f, 3455f) != null && Share.bundled(all2, 82.56f, 3455f).results == 31
                        && Share.bundled(all2, 91.3f, 11000f) == null
                        && Share.bundled(all2, 91.3f, 15000f) != null,
                "miles car: the band is found by km (15,000 mi = 24,140 km is in 20,000-40,000)");
        check(Share.line(full).equals("Most Sealion 7s between 0 and 12,400 mi: 95 to 99% (20 cars)"),
                "miles car: the band in miles, to 100: " + Share.line(full));
        Units.use(false);

        // ---- car reports sent from About > Car report
        String rj = Share.reportJson("Nag Killer car report\napp  \"x\" \\ 0.10.16 – Fahrzeug ü\t!", "0.10.16-exp6",
                "56.1.2.2608110.1", "Shark 6");
        check(rj.startsWith("{\"report\":\"Nag Killer car report\\napp  \\\"x\\\" \\\\ 0.10.16 \\u2013 Fahrzeug \\u00fc\\t!\""),
                "report: new lines, quotes, backslash and any letter survive as JSON: " + rj);
        check(rj.endsWith(",\"app\":\"0.10.16-exp6\",\"build\":\"56.1.2.2608110.1\",\"car\":\"Shark 6\"}"),
                "report: app, software and car go with it: " + rj);
        check(Share.reportJson("Nag Killer car report", null, null, null).endsWith("\"app\":\"\",\"build\":\"\",\"car\":\"\"}"),
                "report: nothing missing breaks it");
        StringBuilder huge = new StringBuilder("Nag Killer car report\n");
        while (huge.length() < Share.REPORT_MAX + 500) huge.append("0123456789");
        check(Share.reportJson(huge.toString(), "a", "b", "c").length() < Share.REPORT_MAX + 100,
                "report: an oversized report is cut to what the collector takes");
        check("K7QX2M".equals(Share.reportCode("{\"ok\":true,\"code\":\"K7QX2M\",\"days\":90}")), "report: the code is read");
        check(Share.reportCode("{\"ok\":false,\"error\":\"report\"}") == null, "report: a refusal has no code");
        check(Share.reportCode(null) == null && Share.reportCode("") == null, "report: no answer, no code");
        check(Share.reportCode("{\"ok\":true,\"code\":\"K7QX0M\"}") == null, "report: a code with a 0 in it isn't ours");

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("ShareTest OK");
    }
}
