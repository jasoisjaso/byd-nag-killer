package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A shared result: one finished battery test, sent to the collector so owners can see how their
 * battery sits against other cars with the same battery at a similar distance (the baseline).
 * Pure Java: what is sent, what the owner is shown before it goes, and how the answer is read.
 *
 * Nothing in it identifies the car or the owner: no VIN, no place, no trips, no name. The id is
 * random (it only lets a retest replace the earlier result), the odometer is rounded to the
 * nearest 1,000 km and the date to the month. The collector keeps no address either; it only
 * notes the country the connection came from.
 */
final class Share {
    private Share() {
    }

    /** The collector. Baked into every installed copy: it has to stay where it is. */
    static final String URL = "https://nag-killer.tbsonline.workers.dev";
    /** The baseline as it stood when this version was made (the collector's /v1/baseline), for
     *  owners who haven't shared. Updated at release. */
    static final String BUNDLED = "{\"shared\":1,\"min_results\":20,\"bands\":[]}";

    static final String KEY_ON = "share_on", KEY_ID = "share_id", KEY_SENT = "share_sent",
            KEY_DUE = "share_due", KEY_DUE_FOR = "share_due_for", KEY_PACK = "share_pack",
            KEY_REPLY = "share_reply", KEY_FORGET = "share_forget";
    /** From the notice first being on screen to the result going: time to say "Don't share". */
    static final long WAIT_MS = 60_000;
    /** After a failed try (the car is often offline) leave it this long. */
    static final long RETRY_MS = 10 * 60_000L;

    static final class Result {
        String id, model, build, app;
        float pack, full, charger = Float.NaN, odo, life100 = Float.NaN, dcShare = Float.NaN;
        /** What went into the battery in the test (TestRun.kwhIn): the charger check on the
         *  online page uses it, so it agrees with the car's own report. */
        float into = Float.NaN;
        /** The driving check (Trips.driveAfter), only once DRIVE_MIN_KWH has been driven. */
        float driveKwh = Float.NaN, driveBat = Float.NaN;
        int lowPct, charges = -1;
        long endWall;
        Map<String, Integer> codes;

        /** The odometer as shown to the owner: the car's unit, to the nearest 1,000. */
        int odoRounded() {
            return Math.round(odo / 1000f) * 1000;
        }

        /** The odometer as sent: km, to the nearest 1,000 (a miles car's figure converted). */
        int odoKmRounded() {
            return Math.round(Units.toKm(odo) / 1000f) * 1000;
        }

        String month(Calendar cal) {
            cal.setTimeInMillis(endWall);
            return String.format(Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1);
        }

        /** What has been sent, as one word: a new test or a changed charger figure sends again. */
        String key() {
            return Share.key(endWall, charger, !Float.isNaN(driveBat));
        }
    }

    /** Result.key() from its parts, for checking "has this gone?" without building a result.
     *  A test sent before its driving check was ready goes again once it is. */
    static String key(long endWall, float charger, boolean drive) {
        return endWall + ":" + (Float.isNaN(charger) ? "" : Trips.one(charger)) + (drive ? ":d" : "");
    }

    /** The 8-character code the collector gave this test (its report page), or null. */
    static String verifyCode(String reply) {
        if (reply == null || !reply.contains("\"ok\":true")) return null;
        Matcher m = Pattern.compile("\"verify\":\"([A-HJKMNP-Z2-9]{8})\"").matcher(reply);
        return m.find() ? m.group(1) : null;
    }

    static String newId(java.util.Random rnd) {
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) sb.append(Character.forDigit(rnd.nextInt(16), 16));
        return sb.toString();
    }

    private static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c >= 0x20 && c < 0x7f) sb.append(c);
            else sb.append(' ');   // the collector only takes plain letters here anyway
        }
        return sb.append('"').toString();
    }

    // ---- Car reports (About > Car report > Send). Only ever on the owner's tap: the report is
    // the text the car has just shown them, sent as it is, and the collector answers with a
    // short code for them to post with their question. Read back only by the developer.

    /** The longest report the collector takes (characters). */
    static final int REPORT_MAX = 96 * 1024;

    /** What goes to the collector's /v1/report. The text is kept whole: new lines and any
     *  letter in any language. */
    static String reportJson(String report, String app, String build, String car) {
        String r = report.length() > REPORT_MAX ? report.substring(0, REPORT_MAX) : report;
        return "{\"report\":" + text(r) + ",\"app\":" + q(app == null ? "" : app)
                + ",\"build\":" + q(build == null ? "" : build) + ",\"car\":" + q(car == null ? "" : car) + "}";
    }

    /** The code in the collector's answer ("K7QX2M"), or null when it didn't take the report. */
    static String reportCode(String reply) {
        if (reply == null || !reply.contains("\"ok\":true")) return null;
        Matcher m = Pattern.compile("\"code\":\"([A-HJKMNP-Z2-9]{6})\"").matcher(reply);
        return m.find() ? m.group(1) : null;
    }

    /** A JSON string that keeps everything (q() above keeps plain letters only). */
    private static String text(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 64).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\t') sb.append("\\t");
            else if (c < 0x20 || c > 0x7e) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static String f(float v, int places) {
        return String.format(Locale.US, "%." + places + "f", v);
    }

    /** Exactly what goes to the collector. */
    static String json(Result r, Calendar cal) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"id\":").append(q(r.id));
        sb.append(",\"pack_kwh\":").append(f(r.pack, 2));
        sb.append(",\"full_kwh\":").append(f(r.full, 1));
        sb.append(",\"low_pct\":").append(r.lowPct);
        sb.append(",\"odo_km\":").append(r.odoKmRounded());
        sb.append(",\"test_month\":").append(q(r.month(cal)));
        if (!Float.isNaN(r.charger)) sb.append(",\"charger_kwh\":").append(f(r.charger, 1));
        if (!Float.isNaN(r.into) && r.into > 0) sb.append(",\"into_kwh\":").append(f(r.into, 1));
        if (!Float.isNaN(r.life100)) sb.append(",\"life_kwh100\":").append(f(Units.per100Km(r.life100), 1));
        if (!Float.isNaN(r.driveKwh) && !Float.isNaN(r.driveBat)) {
            sb.append(",\"drive_kwh\":").append(f(r.driveKwh, 1)).append(",\"drive_bat\":").append(f(r.driveBat, 1));
        }
        if (!Float.isNaN(r.dcShare) && r.charges > 0) {
            sb.append(",\"dc_share\":").append(f(r.dcShare, 2)).append(",\"charges\":").append(r.charges);
        }
        if (r.model != null) sb.append(",\"model\":").append(q(r.model));
        if (r.build != null) sb.append(",\"build\":").append(q(r.build));
        if (r.app != null) sb.append(",\"app\":").append(q(r.app));
        if (r.codes != null && !r.codes.isEmpty()) {
            sb.append(",\"codes\":{");
            boolean first = true;
            for (Map.Entry<String, Integer> e : r.codes.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(q(e.getKey())).append(':').append(e.getValue());
            }
            sb.append('}');
        }
        return sb.append('}').toString();
    }

    /** The same thing in words, for "See what's shared": label and value, in the order sent. */
    static List<String[]> shown(Result r, Calendar cal) {
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{Words.t("pure_share_health"), Words.f("pure_share_health_value",
                Math.round(r.full / r.pack * 100f), Trips.one(r.full), Trips.one(r.pack))});
        String month = Trips.months()[monthIndex(r, cal)];
        l.add(new String[]{Words.t("pure_share_test"), Float.isNaN(r.charger)
                ? Words.f("pure_share_test_value", r.lowPct, month, year(r, cal))
                : Words.f("pure_share_test_value_charger", r.lowPct, month, year(r, cal), Trips.one(r.charger))});
        l.add(new String[]{Words.t("pure_share_odo"), Words.f("pure_share_odo_value", String.format(Locale.US, "%,d", r.odoRounded()))});
        if (!Float.isNaN(r.life100)) l.add(new String[]{Words.t("pure_share_life"), Words.f("pure_share_life_value", Trips.one(r.life100))});
        if (!Float.isNaN(r.driveBat)) l.add(new String[]{Words.t("pure_share_drive"),
                Words.f("pure_share_drive_value", Trips.one(r.driveKwh), Trips.one(r.driveBat))});
        if (!Float.isNaN(r.dcShare) && r.charges > 0) {
            int dc = Math.round(r.dcShare * 100f);
            l.add(new String[]{Words.t("pure_share_dc"), r.charges == 1 ? Words.f("pure_share_dc_one", dc, r.charges)
                    : Words.f("pure_share_dc_n", dc, r.charges)});
        }
        String build = r.build == null ? Words.t("pure_share_unknown") : r.build;
        boolean codes = r.codes != null && !r.codes.isEmpty();
        int nCodes = codes ? r.codes.size() : 0;
        String car;
        if (r.model == null) {
            car = codes ? Words.f("pure_share_car_codes", build, nCodes) : Words.f("pure_share_car", build);
        } else {
            car = codes ? Words.f("pure_share_car_model_codes", r.model, build, nCodes)
                    : Words.f("pure_share_car_model", r.model, build);
        }
        l.add(new String[]{Words.t("pure_share_car_label"), car});
        l.add(new String[]{Words.t("pure_share_app"), "Nag Killer " + r.app});
        l.add(new String[]{Words.t("pure_share_country"), Words.t("pure_share_country_value")});
        return l;
    }

    private static int monthIndex(Result r, Calendar cal) {
        cal.setTimeInMillis(r.endWall);
        return cal.get(Calendar.MONTH);
    }

    private static int year(Result r, Calendar cal) {
        cal.setTimeInMillis(r.endWall);
        return cal.get(Calendar.YEAR);
    }

    // ---- The answer

    /** How other cars' results sit for one battery size and odometer band. */
    static final class Baseline {
        /** How many cars have shared in all (-1 = not told). */
        int shared = -1;
        int results, fromKm, toKm;
        boolean enough;
        float low, mid, high;
    }

    private static float num(String obj, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").matcher(obj);
        return m.find() ? Float.parseFloat(m.group(1)) : Float.NaN;
    }

    private static Baseline band(String obj) {
        Baseline b = new Baseline();
        float n = num(obj, "results"), from = num(obj, "from_km"), to = num(obj, "to_km");
        if (Float.isNaN(n) || Float.isNaN(from) || Float.isNaN(to)) return b;
        b.results = (int) n;
        b.fromKm = (int) from;
        b.toKm = (int) to;
        b.low = num(obj, "low");
        b.mid = num(obj, "mid");
        b.high = num(obj, "high");
        // only believed when the figures are all there and in order
        b.enough = obj.contains("\"enough\":true") && !Float.isNaN(b.low) && !Float.isNaN(b.mid) && !Float.isNaN(b.high)
                && b.low <= b.mid && b.mid <= b.high && b.low >= 30 && b.high <= 110;
        return b;
    }

    /** The collector's answer to a shared result: this car's own band. null = not an answer. */
    static Baseline reply(String json) {
        if (json == null || !json.contains("\"ok\":true")) return null;
        int at = json.indexOf("\"band\":{");
        int end = at < 0 ? -1 : json.indexOf('}', at);
        if (at >= 0 && end < 0) at = -1;   // cut off mid-answer: counted as sent, with no band
        Baseline b = at < 0 ? new Baseline() : band(json.substring(at, end + 1));
        float shared = num(at < 0 ? json : json.substring(0, at), "shared");
        b.shared = Float.isNaN(shared) ? -1 : (int) shared;
        return b;
    }

    /** From a whole baseline (the bundled one): the band for this battery and odometer (in the
     *  car's unit; the bands are km), if it has enough results; else null. */
    static Baseline bundled(String json, float pack, float odo) {
        if (json == null || Float.isNaN(odo)) return null;
        float odoKm = Units.toKm(odo);
        int at = json.indexOf("\"bands\":[");
        if (at < 0) return null;
        Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(json.substring(at));
        while (m.find()) {
            String obj = m.group();
            Baseline b = band(obj);
            float p = num(obj, "pack_kwh");
            if (b.enough && Math.abs(p - pack) < 0.05f && odoKm >= b.fromKm && odoKm < b.toKm) return b;
        }
        return null;
    }

    /** The line on the Health page. null = nothing to say. */
    static String line(Baseline b) {
        if (b == null) return null;
        if (b.enough) {
            return Words.f("pure_share_baseline", shownDistance(b.fromKm), shownDistance(b.toKm),
                    Math.round(b.low), Math.round(b.high), b.results);
        }
        if (b.shared < 0) return null;
        return b.shared <= 1 ? Words.t("pure_share_first")
                : Words.f("pure_share_n_owners", b.shared);
    }

    /** A band edge (km) in the car's unit: as is in km, to the nearest 100 in miles. */
    static int shownDistance(int km) {
        return Units.miles() ? Math.round(Units.fromKm(km) / 100f) * 100 : km;
    }
}
