package au.jaso.naglab;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Which language the app talks in: the car's own (the default) or one picked in About. Hands
 * {@link Words} the app's resources in that language. Called at the start of the screen and the
 * service, and again after a pick.
 */
final class Lang {
    private Lang() {}

    /** Pref: "" = the car's language, else a code from {@link #CODES}. */
    static final String KEY = "language";

    /** The languages the app has, English first. A language can be held back to test builds
     *  by listing it in {@link #DRAFT} (none are: owner, 11 Dec 2026, languages ship as they are
     *  and owners fix wrong words through the Translation fix form). */
    static final String[] CODES = {"en", "pl", "de"};
    static final String[] DRAFT = {};

    static boolean draft(String code) {
        for (String d : DRAFT) if (d.equals(code)) return true;
        return false;
    }

    /** A test build (version with a "-", like 0.10.6-exp1) shows draft languages; a normal
     *  release doesn't, so an unchecked translation never reaches everyone. */
    static boolean testBuild(Context c) {
        try {
            String v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            return v != null && v.contains("-");
        } catch (Exception e) {
            return false;
        }
    }

    /** The languages to offer in About > Language. */
    static java.util.List<String> offered(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        boolean test = testBuild(c);
        for (String code : CODES) if (test || !draft(code)) out.add(code);
        return out;
    }

    static String picked(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static void pick(Context c, String code) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, code == null ? "" : code).apply();
        apply(c);
    }

    static void apply(Context c) {
        String code = picked(c);
        if (!testBuild(c)) {
            // A draft language is never used by a normal release: not picked, not via the car's language.
            if (draft(code)) code = "en";
            if (code.isEmpty() && draft(resources(c, "").getConfiguration().getLocales().get(0).getLanguage())) code = "en";
        }
        Resources r = resources(c, code);
        final Resources res = r;
        final String pkg = c.getPackageName();
        final Map<String, String> cache = new HashMap<>();
        Words.Source s = new Words.Source() {
            @Override
            public synchronized String get(String name) {
                if (cache.containsKey(name)) return cache.get(name);
                int id = res.getIdentifier(name, "string", pkg);
                if (id == 0) id = res.getIdentifier(name, "string", "au.jaso.naglab");
                String v = id == 0 ? null : res.getString(id);
                cache.put(name, v);
                return v;
            }
        };
        // The language the words actually come out in (a car set to Italian gets English words,
        // and its day names must be English too).
        String served = s.get("lang_code");
        Words.use(s, served == null ? Locale.ENGLISH : Locale.forLanguageTag(served));
        Units.use(c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getBoolean(Units.KEY, false));
    }

    /** The app's resources in a language ("" = as the car is set). */
    static Resources resources(Context c, String code) {
        Resources base = c.getApplicationContext() != null ? c.getApplicationContext().getResources() : c.getResources();
        if (code == null || code.isEmpty()) return base;
        Configuration conf = new Configuration(base.getConfiguration());
        conf.setLocale(Locale.forLanguageTag(code));
        return c.createConfigurationContext(conf).getResources();
    }

    /** A language's own name ("Polski"), with "(draft)" while it's waiting for its second check. */
    static String name(Context c, String code) {
        Resources r = resources(c, code);
        int id = r.getIdentifier("lang_name", "string", c.getPackageName());
        if (id == 0) id = r.getIdentifier("lang_name", "string", "au.jaso.naglab");
        String n = id == 0 ? code : r.getString(id);
        return draft(code) ? n + " (" + Words.t("lang_draft") + ")" : n;
    }
}
