package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Palette;

/** Mac-side test of the app's fixed colours in both themes: text stays readable, UI-only colours stay visible. Run by test/run.sh. */
public class ThemeColorsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        for (boolean dark : new boolean[]{true, false}) {
            Colors.apply(dark);
            String m = dark ? "dark: " : "light: ";
            check(Palette.contrast(Colors.TEXT, Colors.CARD) >= 7f && Palette.contrast(Colors.TEXT, Colors.BG) >= 7f, m + "body text is 7:1 or better on cards and page");
            check(Palette.contrast(Colors.SUB, Colors.CARD) >= 4.5f && Palette.contrast(Colors.SUB, Colors.BG) >= 4.5f, m + "secondary text is 4.5:1 or better");
            check(Palette.contrast(Colors.DANGER, Colors.CARD) >= 4.5f && Palette.contrast(Colors.DANGER, Colors.RAISED) >= 4.5f, m + "danger text is readable on card and raised");
            check(Palette.contrast(Colors.WARN, Colors.CARD) >= 4.5f && Palette.contrast(Colors.WARN, Colors.BG) >= 4.5f, m + "warning text is readable");
            check(Palette.contrast(Colors.DIM, Colors.CARD) >= 3f, m + "UI-only dim colour stays visible (3:1)");
            int[] drivers = java.util.Arrays.copyOf(com.chrisfriday.driverprofiles.profiles.Roster.SWATCHES, com.chrisfriday.driverprofiles.profiles.Roster.SWATCHES.length + 1);
            drivers[drivers.length - 1] = Palette.BASE_INDIGO;
            float onCard = 21f, tickOnFill = 21f;
            for (int base : drivers) {
                int fill = Palette.from(base | 0xFF000000, dark).fill;
                onCard = Math.min(onCard, Palette.contrast(fill, Colors.CARD));
                tickOnFill = Math.min(tickOnFill, Palette.contrast(Palette.WHITE, fill));
            }
            check(onCard >= 3f, m + "a tick in any driver's colour stays visible on a card (lowest " + onCard + ")");
            check(tickOnFill >= 4.5f, m + "the white tick is visible on every driver's colour (lowest " + tickOnFill + ")");
            check(Palette.contrast(Colors.CARD, Colors.BG) > 1.05f || !dark, m + "cards separate from the page");
        }
        Colors.apply(true);
        check(Colors.BG == 0xFF0F1013 && Colors.CARD == 0xFF1A1C21 && Colors.TEXT == 0xFFF4F5F7, "dark values are the original graphite set");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
