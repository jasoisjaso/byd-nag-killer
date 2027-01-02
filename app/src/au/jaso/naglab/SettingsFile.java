package au.jaso.naglab;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The settings backup: everything the owner set up (drivers, seats, prices, languages, which nags
 * stay off) plus the trip history and battery test, as one plain-text file. The remover asks the
 * app for it and keeps it on the computer, so after a service visit that wipes the car the
 * installer can put it all back. Pure Java so it can be tested off the car (SettingsBackup does
 * the Android part).
 *
 * One line per thing, tab-separated, backslash escapes for tab, newline, CR and backslash:
 *   nag-killer-settings 1
 *   app     0.10.17-exp5
 *   made    1766000000000
 *   pref    naglab  b  keep_wifi_on  true          (b i l f s = boolean int long float string)
 *   pref    naglab  S  some_set  one  two          (S = string set, any number of values)
 *   file    trips.tsv  base64...
 *   end                                            (missing = the copy was cut short)
 */
final class SettingsFile {
    static final String HEAD = "nag-killer-settings 1";
    /** The copy the app keeps in its external files folder (and the remover's file name). */
    static final String NAME = "settings-backup.txt";
    /** Files in the app's private folder worth keeping. Not the trip in progress, logs, or the
     *  app's own adb key (a new install makes a new one; a key is not something to copy around). */
    static final String[] FILES = {"trips.tsv", "battery-test.tsv", "parked.tsv"};

    /** Settings that describe this moment on this car, not a choice: never saved or put back.
     *  The anonymous car ID, the BYD software last seen and the helper hand-off state are this
     *  car's and this install's: on another car they would give two cars one ID, log a software
     *  change that never happened and leave the old helper script running. (So a reinstall
     *  followed by a restore gives the car a new ID.) */
    static boolean skipKey(String k) {
        return k.startsWith("helper_ping_") || k.equals("helper_last_error")
                || k.equals("boot_receiver_fixed") || k.equals("update_seen_at") || k.equals("settings_restored_at")
                || k.startsWith("live_dash_nav_") || k.startsWith("cabin_try_") || k.startsWith("driver_phone_away_")
                || k.equals("car_anon_id") || k.equals("byd_software_last") || k.equals("byd_software_change")
                || k.equals("helper_handed_vc") || k.equals("helper_try_vc") || k.equals("helper_tries")
                || k.startsWith("backup_online_")   // the code of the last online copy: this car's, and not inside its own copy
                || k.equals("rack_on") || k.equals("rack_seen") || k.startsWith("rack_owed_");   // this drive's rack switch and what it owes this car
    }

    /** naglab (the main settings) and naglab_driver_N (one per driver). */
    static boolean prefsName(String n) {
        return n.matches("naglab[a-z0-9_]*");
    }

    static boolean fileName(String n) {
        for (String f : FILES) if (f.equals(n)) return true;
        return false;
    }

    static final class Data {
        String app = "";
        long made;
        final Map<String, Map<String, Object>> prefs = new TreeMap<>();
        final Map<String, byte[]> files = new TreeMap<>();

        int settings() {
            int n = 0;
            for (Map<String, Object> m : prefs.values()) n += m.size();
            return n;
        }
    }

    static String write(Data d) {
        StringBuilder b = new StringBuilder(HEAD).append('\n');
        b.append("app\t").append(esc(d.app)).append('\n');
        b.append("made\t").append(d.made).append('\n');
        for (Map.Entry<String, Map<String, Object>> p : d.prefs.entrySet()) {
            if (!prefsName(p.getKey())) continue;
            for (Map.Entry<String, Object> e : new TreeMap<>(p.getValue()).entrySet()) {
                if (skipKey(e.getKey())) continue;
                String t = type(e.getValue());
                if (t == null) continue;
                b.append("pref\t").append(p.getKey()).append('\t').append(t).append('\t').append(esc(e.getKey()));
                if (t.equals("S")) {
                    for (Object s : new TreeSet<>((Set<?>) e.getValue())) b.append('\t').append(esc(String.valueOf(s)));
                } else {
                    b.append('\t').append(esc(String.valueOf(e.getValue())));
                }
                b.append('\n');
            }
        }
        for (Map.Entry<String, byte[]> f : d.files.entrySet()) {
            if (!fileName(f.getKey())) continue;
            b.append("file\t").append(f.getKey()).append('\t')
                    .append(Base64.getEncoder().encodeToString(f.getValue())).append('\n');
        }
        return b.append("end\n").toString();
    }

    /** Throws IllegalArgumentException for anything that isn't a whole backup. */
    static Data read(String text) {
        if (text == null) throw new IllegalArgumentException("empty");
        if (text.startsWith("\ufeff")) text = text.substring(1);
        String[] lines = text.split("\r?\n", -1);
        if (lines.length == 0 || !lines[0].equals(HEAD)) throw new IllegalArgumentException("not a Nag Killer settings file");
        Data d = new Data();
        boolean end = false;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) continue;
            if (line.equals("end")) { end = true; break; }
            String[] f = line.split("\t", -1);
            try {
                switch (f[0]) {
                    case "app": d.app = unesc(f[1]); break;
                    case "made": d.made = Long.parseLong(f[1]); break;
                    case "pref": {
                        String file = f[1], t = f[2], key = unesc(f[3]);
                        if (!prefsName(file) || skipKey(key)) break;
                        Object v = value(t, f);
                        if (v == null) break;
                        Map<String, Object> m = d.prefs.get(file);
                        if (m == null) d.prefs.put(file, m = new TreeMap<>());
                        m.put(key, v);
                        break;
                    }
                    case "file":
                        if (fileName(f[1])) d.files.put(f[1], Base64.getDecoder().decode(f[2]));
                        break;
                    default: break;   // something a newer app added: leave it
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("line " + (i + 1) + " is damaged");
            }
        }
        if (!end) throw new IllegalArgumentException("the file was cut short");
        return d;
    }

    static Data read(byte[] bytes) {
        return read(new String(bytes, StandardCharsets.UTF_8));
    }

    private static String type(Object v) {
        if (v instanceof Boolean) return "b";
        if (v instanceof Integer) return "i";
        if (v instanceof Long) return "l";
        if (v instanceof Float) return "f";
        if (v instanceof String) return "s";
        if (v instanceof Set) return "S";
        return null;
    }

    private static Object value(String t, String[] f) {
        switch (t) {
            case "b":
                if (!f[4].equals("true") && !f[4].equals("false")) throw new IllegalArgumentException();
                return Boolean.valueOf(f[4]);
            case "i": return Integer.valueOf(f[4]);
            case "l": return Long.valueOf(f[4]);
            case "f": return Float.valueOf(f[4]);
            case "s": return unesc(f[4]);
            case "S": {
                Set<String> s = new LinkedHashSet<>();
                for (int i = 4; i < f.length; i++) s.add(unesc(f[i]));
                return s;
            }
            default: return null;   // a newer type: skip
        }
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': b.append("\\\\"); break;
                case '\t': b.append("\\t"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }

    static String unesc(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') { b.append(c); continue; }
            if (++i >= s.length()) throw new IllegalArgumentException("bad escape");
            char n = s.charAt(i);
            switch (n) {
                case '\\': b.append('\\'); break;
                case 't': b.append('\t'); break;
                case 'n': b.append('\n'); break;
                case 'r': b.append('\r'); break;
                default: throw new IllegalArgumentException("bad escape");
            }
        }
        return b.toString();
    }

    /** Keys now on the car that the backup doesn't have, to be removed when it goes back on
     *  (so a restore gives exactly the saved setup), leaving the skipped ones alone. */
    static List<String> toRemove(Set<String> now, Map<String, Object> saved) {
        List<String> out = new ArrayList<>();
        for (String k : now) if (!skipKey(k) && !saved.containsKey(k)) out.add(k);
        return out;
    }

    private SettingsFile() {}
}
