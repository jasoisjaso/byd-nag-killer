package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The language files. Run from app/ by test/run.sh.
 * FAILS for: a key the schema needs that English lacks; a key used in the code ({@code Lang.t("...")}) that English lacks;
 * a key in another language that English does not have (a typo); a different set of {0} {1} placeholders from English.
 * REPORTS (does not fail) the keys a language is missing: English fills them in.
 */
public class LangTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static Map<String, String> read(File f) throws Exception {
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) { return Lang.parse(r); }
    }

    static Set<String> placeholders(String s) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("\\{\\d+\\}").matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> en = read(new File("lang/en.txt"));
        // 1. what the schema needs
        Set<String> need = new TreeSet<>();
        for (Setting s : Setting.values()) {
            need.add("setting." + s.key);
            need.add("group." + s.group.name());
            for (Setting.Field f : s.fields) {
                need.add("field." + f.key);
                if (f.choices != null) for (String c : f.choices) need.add("value." + c);
            }
        }
        for (SpecialMode m : SpecialMode.values()) need.add("mode." + m.key);
        // "on" is the setting's own row and shown as On / Off; "mode" etc. have no field key of their own
        Set<String> lacking = new TreeSet<>();
        for (String k : need) if (!en.containsKey(k)) lacking.add(k);
        check(lacking.isEmpty(), "English has every key the settings schema needs" + (lacking.isEmpty() ? "" : ": " + lacking));

        // 2. every key used in the code
        Pattern use = Pattern.compile("Lang\\.t\\(\\s*\"([^\"]+)\"");
        Set<String> used = new TreeSet<>(), missing = new TreeSet<>();
        for (File f : Files.walk(new File("src").toPath()).map(p -> p.toFile()).filter(f -> f.getName().endsWith(".java")).toArray(File[]::new)) {
            Matcher m = use.matcher(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            while (m.find()) { if (m.group(1).endsWith(".")) continue;   // a prefix; the key is built (checked in 1)
                used.add(m.group(1)); if (!en.containsKey(m.group(1))) missing.add(m.group(1) + " (" + f.getName() + ")"); }
        }
        check(missing.isEmpty(), "English has every key the code asks for (" + used.size() + " used)" + (missing.isEmpty() ? "" : ": " + missing));

        // 3. each other language
        File[] files = new File("lang").listFiles((d, n) -> n.endsWith(".txt") && !n.equals("en.txt"));
        if (files != null) java.util.Arrays.sort(files);
        for (File f : files == null ? new File[0] : files) {
            String code = f.getName().replace(".txt", "");
            Map<String, String> m = read(f);
            Set<String> extra = new TreeSet<>(), badPh = new TreeSet<>(), absent = new TreeSet<>(en.keySet());
            for (Map.Entry<String, String> kv : m.entrySet()) {
                absent.remove(kv.getKey());
                if (!en.containsKey(kv.getKey())) extra.add(kv.getKey());
                else if (!placeholders(en.get(kv.getKey())).equals(placeholders(kv.getValue()))) badPh.add(kv.getKey());
            }
            check(extra.isEmpty(), code + ": no key that English does not have" + (extra.isEmpty() ? "" : ": " + extra));
            check(badPh.isEmpty(), code + ": same {0} {1} placeholders as English" + (badPh.isEmpty() ? "" : ": " + badPh));
            check(m.containsKey("lang.name"), code + ": has lang.name (the language's own name)");
            System.out.println("INFO " + code + ": " + absent.size() + " of " + en.size() + " keys missing (English is shown for them)" + (absent.isEmpty() || absent.size() > 20 ? "" : ": " + absent));
        }
        // 4. English is the fallback for a key a language lacks; a key nobody has shows as itself; right-to-left languages are known
        Map<String, String> part = new java.util.HashMap<>(); part.put("picker.guest", "Fahrer");
        Lang.use("de", en, part);
        check(Lang.t("picker.guest").equals("Fahrer"), "a key the language has shows in that language");
        check(Lang.t("picker.head.late").equals(en.get("picker.head.late")), "a key the language lacks shows in English");
        check(Lang.t("no.such.key").equals("no.such.key"), "a key in no file shows as the key");
        check(!Lang.rtl("de") && Lang.rtl("ar") && Lang.rtl("he"), "Arabic and Hebrew are right to left, German is not");
        Lang.use("en", en, en);
        // full stops: one on a sentence, never two
        check(Lang.sentence("Moved").equals("Moved.") && Lang.sentence("Moved.").equals("Moved.") && Lang.sentence("Why?").equals("Why?") && Lang.sentence("").isEmpty(),
                "sentence: adds a full stop only where one is missing");
        check(Lang.detail("Can't delete the last profile.").equals("Can't delete the last profile") && Lang.detail(null).isEmpty(), "detail: drops the full stop the sentence brings");
        StringBuilder unstopped = new StringBuilder();
        for (Map.Entry<String, String> e : en.entrySet()) {
            String k = e.getKey(), v = e.getValue();
            if (k.endsWith(".hint") && !v.endsWith(".") && !v.endsWith("?") && !v.endsWith("...")) unstopped.append(k).append(' ');
        }
        check(unstopped.length() == 0, "every hint ends as a sentence: " + unstopped);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
