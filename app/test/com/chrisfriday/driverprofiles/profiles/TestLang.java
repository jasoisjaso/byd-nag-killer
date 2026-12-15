package com.chrisfriday.driverprofiles.profiles;

import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Map;

/** Loads lang/en.txt (run from app/) so tests see the same English as the app. */
public final class TestLang {
    private TestLang() {}

    public static void en() {
        try (InputStreamReader r = new InputStreamReader(new FileInputStream("lang/en.txt"), "UTF-8")) {
            Map<String, String> en = Lang.parse(r);
            Lang.use("en", en, en);
        } catch (Exception e) {
            throw new RuntimeException("lang/en.txt not read (run from app/): " + e);
        }
    }
}
