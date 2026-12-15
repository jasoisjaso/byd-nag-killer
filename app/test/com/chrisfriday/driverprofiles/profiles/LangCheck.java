package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Lists the keys each language file is missing (English is shown for them), and any key or placeholder that is wrong. Run by tools/check-lang.sh. */
public class LangCheck {
    public static void main(String[] args) throws Exception {
        Map<String, String> en = read(new File("lang/en.txt"));
        File[] files = args.length > 0 ? new File[args.length] : new File("lang").listFiles((d, n) -> n.endsWith(".txt") && !n.equals("en.txt"));
        if (args.length > 0) for (int i = 0; i < args.length; i++) files[i] = new File("lang/" + args[i] + ".txt");
        java.util.Arrays.sort(files);
        int bad = 0;
        for (File f : files) {
            Map<String, String> m = read(f);
            Set<String> missing = new TreeSet<>(en.keySet()), extra = new TreeSet<>(), ph = new TreeSet<>();
            for (Map.Entry<String, String> e : m.entrySet()) {
                missing.remove(e.getKey());
                if (!en.containsKey(e.getKey())) extra.add(e.getKey());
                else if (!LangTest.placeholders(en.get(e.getKey())).equals(LangTest.placeholders(e.getValue()))) ph.add(e.getKey());
            }
            System.out.println(f.getName() + ": " + (en.size() - missing.size()) + " of " + en.size() + " keys translated");
            for (String k : missing) System.out.println("  missing  " + k + "=" + en.get(k));
            for (String k : extra) System.out.println("  UNKNOWN  " + k + " (English has no such key)");
            for (String k : ph) System.out.println("  PLACEHOLDERS  " + k + " (English has " + LangTest.placeholders(en.get(k)) + ")");
            bad += extra.size() + ph.size();
        }
        if (files.length == 0) System.out.println("No language besides English yet.");
        System.exit(bad > 0 ? 1 : 0);
    }

    static Map<String, String> read(File f) throws Exception {
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) { return Lang.parse(r); }
    }
}
