package com.chrisfriday.driverprofiles.profiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Keeps the depth hierarchy one picture across the whole app. It reads the app's own sources, so a screen added later cannot quietly stand at a height
 * or react to a press in its own way. Run from app/ by test/run.sh.
 *
 * Rules checked: (1) every height comes from {@link Elevation}, never a number written at the call; (2) only Motion.java reacts to a press, apart from the
 * check panel's drag handle, which is not a control.
 */
public class DepthRulesTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static final Pattern LITERAL_HEIGHT = Pattern.compile(
            "(?:\\belevate\\(\\s*[^,()]+,\\s*|\\bsetElevation\\(\\s*(?:dp\\()?\\s*|\\bsetTranslationZ\\(\\s*(?:dp\\()?\\s*)(\\d[\\d.]*f?)");
    /** An animator on "elevation" whose end heights are written as numbers. */
    static final Pattern LITERAL_ANIMATED_HEIGHT = Pattern.compile("\"elevation\"\\s*,\\s*(?:dp\\()?\\s*\\d[\\d.]*f?\\s*[,)]");
    static final String[] MAY_HANDLE_TOUCH = {"Motion.java", "CheckPanel.java"};

    public static void main(String[] args) throws IOException {
        List<File> sources;
        try (Stream<java.nio.file.Path> s = Files.walk(new File("src/com/chrisfriday/driverprofiles").toPath())) {
            sources = s.filter(p -> p.toString().endsWith(".java")).map(java.nio.file.Path::toFile).collect(Collectors.toList());
        }
        check(sources.size() > 50, "the app's sources were found (" + sources.size() + ")");

        List<String> literals = new ArrayList<>(), touch = new ArrayList<>();
        for (File f : sources) {
            if (f.getName().equals("Elevation.java")) continue;
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = LITERAL_HEIGHT.matcher(text);
            while (m.find()) {
                if (Float.parseFloat(m.group(1).replace("f", "")) == 0f) continue;   // 0 clears a shadow: not a height
                literals.add(f.getName() + ": " + m.group().replace('\n', ' '));
            }
            Matcher an = LITERAL_ANIMATED_HEIGHT.matcher(text);
            while (an.find()) {
                if (an.group().replaceAll("[^0-9.]", "").matches("0+\\.?0*")) continue;   // an animation to or from 0 is the floor
                literals.add(f.getName() + ": animated " + an.group().replace('\n', ' '));
            }
            if (text.contains("setOnTouchListener")) {
                boolean allowed = false;
                for (String ok : MAY_HANDLE_TOUCH) allowed |= f.getName().equals(ok);
                if (!allowed) touch.add(f.getName());
            }
        }
        check(literals.isEmpty(), "no height is written as a number at the call; use a level from Elevation" + (literals.isEmpty() ? "" : ": " + literals));
        check(touch.isEmpty(), "only Motion reacts to a press (use Motion.press)" + (touch.isEmpty() ? "" : ": " + touch));

        // the checks above have to be able to fail
        check(LITERAL_HEIGHT.matcher("Ui.elevate(box, 16f);").find(), "the scan sees Ui.elevate(view, 16f)");
        check(LITERAL_HEIGHT.matcher("v.setElevation(dp(30));").find(), "the scan sees setElevation(dp(30))");
        check(LITERAL_HEIGHT.matcher("x.setTranslationZ(dp(16));").find(), "the scan sees setTranslationZ(dp(16))");
        check(LITERAL_ANIMATED_HEIGHT.matcher("ObjectAnimator.ofFloat(card, \"elevation\", 6f, 2f)").find(), "the scan sees an animation of the height between numbers");
        check(!LITERAL_ANIMATED_HEIGHT.matcher("ObjectAnimator.ofFloat(card, \"elevation\", dp(CARD_ELEVATION), dp(ACTIVE_ELEVATION))").find(), "...and lets named levels through");
        check(!LITERAL_HEIGHT.matcher("Ui.elevate(box, Elevation.OVERLAY);").find() && !LITERAL_HEIGHT.matcher("v.setElevation(dp(Elevation.CARD));").find(), "the scan lets a named level through");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
