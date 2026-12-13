package au.jaso.naglab;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app's words, looked up by name. The text itself lives in res/values/strings.xml (English)
 * and res/values-xx/strings.xml (other languages), so a translator only ever edits those files.
 *
 * Plain Java on purpose: Trips, Seats and the rest build text too and are tested on a computer
 * without Android. On the car {@link #use} is handed the app's resources (in the language picked
 * in About, or the car's). Without that (the Mac tests) the English file is read straight off disk.
 *
 * A name that isn't in the file comes back as the name itself, so a slip shows up on screen and
 * WordsTest catches it before it gets that far.
 */
final class Words {
    private Words() {}

    /** Where the words come from: a name in, the text out, or null when it has none. */
    interface Source {
        String get(String name);
    }

    private static volatile Source source;
    private static volatile Locale locale = Locale.ENGLISH;

    static void use(Source s, Locale l) {
        source = s;
        locale = l == null ? Locale.ENGLISH : l;
    }

    /** The language the words are in (day and month names follow it). */
    static Locale locale() {
        return locale;
    }

    /** A line as it is in the file. A percent sign is always written %% there (one rule for
     *  translators), so {@link #t} turns it back into %, and {@link #f} lets format do it. */
    private static String raw(String name) {
        Source s = source;
        if (s == null) s = source = english();
        String v = s.get(name);
        return v == null ? name : Units.say(name, v);   // km -> mi when the car shows miles
    }

    static String t(String name) {
        return raw(name).replace("%%", "%");
    }

    /** A line with gaps (%1$s, %2$d ...) filled in. */
    static String f(String name, Object... args) {
        try {
            return String.format(locale, raw(name), args);
        } catch (RuntimeException e) {   // a translation with a broken gap: fall back to the name
            return name;
        }
    }

    /** A name (a nag, "Drive mode") as it goes inside a sentence: first letter made small, unless
     *  the language says no (lowercase_in_sentences = false, e.g. German, which capitalises nouns). */
    static String inSentence(String word) {
        if (word == null || word.isEmpty() || "false".equals(t("lowercase_in_sentences").trim())) return word;
        return word.substring(0, 1).toLowerCase(locale()) + word.substring(1);
    }

    // ---- Reading a strings.xml file (the Mac tests, and WordsTest checking every language) ----

    static final String ENGLISH_FILE = "res/values/strings.xml";

    private static Source english() {
        File f = new File(ENGLISH_FILE);
        final Map<String, String> m = f.isFile() ? read(f) : new HashMap<String, String>();
        return new Source() {
            @Override
            public String get(String name) {
                return m.get(name);
            }
        };
    }

    private static final Pattern STRING = Pattern.compile(
            "<string\\s+name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);

    /** name -> text, unescaped the way Android does it for the forms this app uses. */
    static Map<String, String> read(File f) {
        try {
            String xml = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            xml = xml.replaceAll("(?s)<!--.*?-->", "");
            Map<String, String> m = new HashMap<>();
            Matcher x = STRING.matcher(xml);
            while (x.find()) m.put(x.group(1), unescape(x.group(2)));
            return m;
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    static String unescape(String raw) {
        String s = raw.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
            } else {
                b.append(c);
            }
        }
        return b.toString().replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }
}
