package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.Lang;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads the language files from the app's assets (lang/xx.txt) into {@link Lang}. The language is the one chosen in Settings,
 * or, when it says "System", the one the car or phone is set to; English fills any gap.
 */
final class LangLoader {
    private LangLoader() {}

    static final String KEY = "language";   // "" = follow the system

    static String chosen(Context c) {
        return c.getSharedPreferences(ProfileService.PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static void choose(Context c, String code) {
        SharedPreferences.Editor e = c.getSharedPreferences(ProfileService.PREFS, Context.MODE_PRIVATE).edit();
        if (code == null || code.isEmpty()) e.remove(KEY); else e.putString(KEY, code);
        e.apply();
        init(c);
    }

    /** The language codes the app has a file for, English first. */
    static List<String> available(Context c) {
        List<String> out = new ArrayList<>();
        try {
            String[] names = c.getAssets().list("lang");
            if (names != null) {
                Arrays.sort(names);
                for (String n : names) if (n.endsWith(".txt") && !n.equals("en.txt")) out.add(n.substring(0, n.length() - 4));
            }
        } catch (java.io.IOException ignored) { }
        out.add(0, "en");
        return out;
    }

    /** A language's own name for itself ("Deutsch"), from its file. */
    static String nameOf(Context c, String code) {
        Map<String, String> m = read(c, code);
        String n = m.get("lang.name");
        return n != null ? n : code;
    }

    /** (Re)load. Safe to call again after the choice changes. */
    static void init(Context c) {
        String want = chosen(c);
        if (want.isEmpty()) want = Locale.getDefault().getLanguage();
        if (!available(c).contains(want)) want = "en";
        Map<String, String> en = read(c, "en");
        Lang.use(want, en, want.equals("en") ? en : read(c, want));
    }

    private static Map<String, String> read(Context c, String code) {
        try (InputStream in = c.getAssets().open("lang/" + code + ".txt")) {
            return Lang.parse(new InputStreamReader(in, "UTF-8"));
        } catch (Exception e) {
            Log.w(Cars.TAG, "language file " + code + " not read: " + e);
            return new HashMap<>();
        }
    }
}
