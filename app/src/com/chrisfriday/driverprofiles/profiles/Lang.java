package com.chrisfriday.driverprofiles.profiles;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/**
 * The words the driver reads, looked up by key. Pure Java so the unit tests use it too.
 * <p>
 * A language is a text file, {@code lang/<code>.txt}, UTF-8, one {@code key=Text} per line. Blank lines and lines starting with {@code #} are
 * ignored; {@code \n} in a text is a line break and {@code \\} a backslash. {@code {0}}, {@code {1}} are filled in by {@link #t(String, Object...)}.
 * English ({@code en.txt}) is the complete list of keys and the fallback for any key another language does not have; a key that is in
 * no file at all shows as the key itself, so a missing text is easy to see and never crashes.
 * <p>
 * The app loads the file from its assets (see LangLoader); {@code app/tools/check-lang.sh} lists the keys a language is missing.
 */
public final class Lang {
    private Lang() {}

    private static volatile Map<String, String> english = new HashMap<>();
    private static volatile Map<String, String> chosen = new HashMap<>();
    private static volatile String code = "en";

    /** Set the English table and the chosen language's (the same table, or an empty one, for English). */
    public static void use(String languageCode, Map<String, String> en, Map<String, String> table) {
        english = en;
        chosen = table;
        code = languageCode;
    }

    /** Something to be shown as a sentence that may or may not have its full stop (a notice, an error's words): with one, and only one. */
    public static String sentence(String s) {
        return s == null || s.isEmpty() || s.endsWith(".") || s.endsWith("?") || s.endsWith("!") || s.endsWith("\u2026") ? s : s + ".";
    }

    /** Words to put at the end of a sentence that has its own full stop ("Couldn't save: {0}."): without theirs. */
    public static String detail(String s) { return s == null ? "" : s.replaceAll("\\.+$", ""); }

    /** The language in use ("en", "de", ...). */
    public static String code() { return code; }

    /** Right-to-left languages: the layout direction follows this. */
    public static boolean rtl() { return rtl(code); }

    public static boolean rtl(String c) { return c.equals("ar") || c.equals("he") || c.equals("fa") || c.equals("ur") || c.equals("zr")   /* zr = the pseudo right-to-left test language */; }

    /** The text for a key, in the chosen language, else in English, else the key. */
    public static String t(String key) {
        String s = chosen.get(key);
        if (s == null) s = english.get(key);
        return s == null ? key : s;
    }

    /** As {@link #t(String)}, with {0}, {1} replaced by the arguments. */
    public static String t(String key, Object... args) {
        String s = t(key);
        for (int i = 0; i < args.length; i++) s = s.replace("{" + i + "}", String.valueOf(args[i]));
        return s;
    }

    /** The name of a part of a setting ("fan", "driverTemp"): key {@code field.<name>}, else the name split into words. */
    public static String field(String camel) {
        String k = "field." + camel;
        if (chosen.containsKey(k) || english.containsKey(k)) return t(k);
        String s = camel.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** A stored choice as the driver reads it ("sport", "front passenger"): key {@code value.<choice>}, else the choice with a capital. */
    public static String value(String v) {
        String k = "value." + v;
        if (chosen.containsKey(k) || english.containsKey(k)) return t(k);
        return v.isEmpty() ? v : Character.toUpperCase(v.charAt(0)) + v.substring(1);
    }

    /** True when the key has a text in English (used by the checks). */
    public static boolean has(String key) { return english.containsKey(key); }

    /** Parse a language file. */
    public static Map<String, String> parse(Reader r) throws IOException {
        Map<String, String> m = new HashMap<>();
        BufferedReader br = new BufferedReader(r);
        String line;
        boolean first = true;
        while ((line = br.readLine()) != null) {
            if (first && line.startsWith("﻿")) line = line.substring(1);
            first = false;
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            m.put(line.substring(0, eq).trim(), unescape(line.substring(eq + 1)));
        }
        return m;
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n);
            } else {
                b.append(ch);
            }
        }
        return b.toString();
    }
}
