package au.jaso.naglab;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the app's words: every name the code asks for is in the English file, and every other
 * language's file only has names English has, with the same gaps (%1$s ...) so a translation can't
 * crash a screen. Run from app/ (test/run.sh does).
 */
public class WordsTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static final Pattern GAP = Pattern.compile("%(\\d+)\\$([-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z])");
    private static final Pattern BARE_GAP = Pattern.compile("%(?!\\d+\\$|%)");

    /** The gaps in a line, e.g. {1$s, 2$d}. */
    static Set<String> gaps(String s) {
        Set<String> g = new TreeSet<>();
        Matcher m = GAP.matcher(s.replace("%%", ""));
        while (m.find()) g.add(m.group(1) + "$" + m.group(2).replaceAll("[^a-zA-Z]", ""));
        return g;
    }

    /** Names the code asks Words for: the first argument of every Words.t( / Words.f( call. */
    static Set<String> namesInCode(File dir) throws Exception {
        Set<String> out = new TreeSet<>();
        Pattern lit = Pattern.compile("\"([a-z][a-z0-9_]*)\"");
        for (File f : dir.listFiles()) {
            if (!f.getName().endsWith(".java") || f.getName().equals("Words.java")) continue;
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            int i = 0;
            while ((i = indexOfCall(src, i)) >= 0) {
                int open = src.indexOf('(', i), depth = 0, j = open;
                StringBuilder arg = new StringBuilder();
                for (; j < src.length(); j++) {
                    char c = src.charAt(j);
                    if (c == '(') depth++;
                    else if (c == ')' && --depth == 0) break;
                    else if (c == ',' && depth == 1) break;   // first argument only
                    if (j > open) arg.append(c);
                }
                Matcher m = lit.matcher(arg);
                while (m.find()) out.add(m.group(1));
                i = j;
            }
        }
        return out;
    }

    private static int indexOfCall(String src, int from) {
        int t = src.indexOf("Words.t(", from), f = src.indexOf("Words.f(", from);
        if (t < 0) return f;
        if (f < 0) return t;
        return Math.min(t, f);
    }

    public static void main(String[] args) throws Exception {
        File res = new File("res");
        Map<String, String> en = Words.read(new File(res, "values/strings.xml"));
        check(!en.isEmpty(), "English file read");

        // 1. Every name the code uses is in English.
        for (String n : namesInCode(new File("src/au/jaso/naglab"))) check(en.containsKey(n), "missing in values/strings.xml: " + n);

        // 2. English itself: no bare % (aapt2 and String.format both trip on it).
        for (Map.Entry<String, String> e : en.entrySet()) {
            check(!BARE_GAP.matcher(e.getValue().replace("%%", "")).find(), "English " + e.getKey() + ": use %1$s style gaps, %% for a percent sign");
        }

        // 3. Every other language: known names, same gaps, the bits the code splits up.
        List<String> codes = new ArrayList<>();
        for (File d : res.listFiles()) {
            if (!d.getName().startsWith("values-") || !new File(d, "strings.xml").isFile()) continue;
            String code = d.getName().substring(7);
            codes.add(code);
            Map<String, String> tr = Words.read(new File(d, "strings.xml"));
            check(code.equals(tr.get("lang_code")), code + ": lang_code says " + tr.get("lang_code"));
            check(tr.containsKey("lang_name"), code + ": lang_name missing");
            for (Map.Entry<String, String> e : tr.entrySet()) {
                String n = e.getKey(), v = e.getValue();
                check(en.containsKey(n), code + ": " + n + " isn't in English (renamed or a typo?)");
                if (!en.containsKey(n)) continue;
                check(gaps(v).equals(gaps(en.get(n))), code + ": " + n + " has gaps " + gaps(v) + ", English has " + gaps(en.get(n)));
                check(!BARE_GAP.matcher(v.replace("%%", "")).find(), code + ": " + n + " has a lone % (write %% for a percent sign)");
            }
            if (tr.containsKey("days_short")) check(tr.get("days_short").trim().split("\\s+").length == 7, code + ": days_short needs 7 names");
            if (tr.containsKey("months_short")) check(tr.get("months_short").trim().split("\\s+").length == 12, code + ": months_short needs 12 names");
            System.out.println(code + ": " + tr.size() + " of " + en.size() + " lines");
        }

        // 4. Lang.CODES lists exactly the languages that have a file (plus English).
        String lang = new String(Files.readAllBytes(new File("src/au/jaso/naglab/Lang.java").toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("CODES = \\{([^}]*)\\}").matcher(lang);
        check(m.find(), "Lang.CODES found");
        Set<String> listed = new TreeSet<>();
        for (String s : m.group(1).split(",")) listed.add(s.trim().replace("\"", ""));
        Set<String> have = new TreeSet<>(codes);
        have.add("en");
        check(listed.equals(have), "Lang.CODES " + listed + " vs language files " + have);

        // 5. The English words come through Words without Android (what the Mac tests rely on).
        check("Today".equals(Words.t("day_today")), "Words.t reads the English file");
        check("5 min".equals(Words.f("duration_min", 5)), "Words.f fills a gap");
        check("no_such_name".equals(Words.t("no_such_name")), "an unknown name comes back as itself");
        check("1 h 05 min".equals(Trips.duration(65)), "Trips.duration through Words");

        // 6. A stopped battery test's reason is stored in English and said again on screen: each of
        //    the four sentences must be recognised (in English it comes back exactly as stored).
        Trips.TestRun run = new Trips.TestRun();
        String[] reasons = {
                "A fast (DC) charger was plugged in. The test needs an AC charger.",
                "The car was driven at 63% before the battery was full.",
                "It charged faster than an AC charger can (40.2 kWh in 1 h 05 min). The test needs an AC charger.",
                "The car's numbers for this charge don't add up (12.3 kWh). Try again."};
        for (String r : reasons) {
            run.reason = r;
            check(r.equals(run.reasonShown()), "battery test reason read back: " + r + " -> " + run.reasonShown());
        }

        System.out.println("WordsTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
