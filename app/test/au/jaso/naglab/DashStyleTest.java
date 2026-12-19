package au.jaso.naglab;

public class DashStyleTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean near(float a, float b) {
        return Math.abs(a - b) < 1e-4f;
    }

    public static void main(String[] a) {
        DashStyle d = DashStyle.DEFAULT;
        check(d.layout == DashStyle.ARC && d.colour == DashStyle.BY_MODE && d.regen == DashStyle.R_ORANGE
                && d.left == DashStyle.T_DRIVE && d.right == DashStyle.T_RANGE, "default is the look as it has been");

        DashStyle bad = DashStyle.of(7, -1, 99, DashStyle.TILES, -5);
        check(bad.key().equals(d.key()), "out of range (newer version, bad backup) falls back to the default");
        DashStyle s = DashStyle.of(DashStyle.BAR, DashStyle.RED, DashStyle.R_GREEN, DashStyle.T_BATTERY, DashStyle.T_NONE);
        check(s.layout == DashStyle.BAR && s.colour == DashStyle.RED && s.regen == DashStyle.R_GREEN
                && s.left == DashStyle.T_BATTERY && s.right == DashStyle.T_NONE, "a full choice is kept");
        check(!s.key().equals(d.key()), "a different look has a different cache key");

        check(DashStyle.next(0, 2) == 1 && DashStyle.next(1, 2) == 0 && DashStyle.next(5, 6) == 0
                && DashStyle.next(-3, 6) == 0, "a tap moves to the next choice, round again after the last");

        check(d.drive(false, 0xFF123456) == 0xFF123456, "by drive mode: the mode's colour");
        check(s.drive(false, 0xFF123456) == 0xFFFF4D3D && s.drive(true, 0xFF123456) == 0xFFCF2217,
                "a fixed colour whatever the mode, darker by day");
        check(DashStyle.regenColour(DashStyle.R_ORANGE, false, 0xFFAA5500) == 0xFFAA5500
                && DashStyle.regenColour(DashStyle.R_GREEN, false, 0) == 0xFF5ED6A9, "regen: the look's orange, or green");

        // every fixed day colour at least 4:1 against BYD's day grey
        int grey = 0xFFDFE1E3;
        for (int c = 1; c < DashStyle.COLOURS; c++)
            check(contrast(DashStyle.fixed(c, true), grey) >= 4, "day colour " + c + " readable on the day grey ("
                    + String.format("%.1f", contrast(DashStyle.fixed(c, true), grey)) + ":1)");
        for (int c = 1; c < DashStyle.COLOURS; c++)
            check(contrast(DashStyle.fixed(c, false), 0xFF000000) >= 4.5, "night colour " + c + " readable on black");

        check(near(DashStyle.barAt(0, 300, 150), DashStyle.BAR_ZERO) && near(DashStyle.barAt(Float.NaN, 300, 150), DashStyle.BAR_ZERO),
                "zero, or no reading, sits at the zero mark");
        check(near(DashStyle.barAt(300, 300, 150), 1) && near(DashStyle.barAt(900, 300, 150), 1), "full power fills, never past the end");
        check(near(DashStyle.barAt(-150, 300, 150), 0) && near(DashStyle.barAt(-400, 300, 150), 0), "full regen to the left end");
        check(near(DashStyle.barAt(150, 300, 150), DashStyle.BAR_ZERO + (1 - DashStyle.BAR_ZERO) / 2)
                && near(DashStyle.barAt(-75, 300, 150), DashStyle.BAR_ZERO / 2), "in between is in proportion");

        for (int t = 0; t < DashStyle.TILES; t++)
            check(DashStyle.tileWord(t).startsWith("live_"), "side panel " + t + " has a word");
        check(!DashStyle.colourWord(DashStyle.BY_MODE).equals(DashStyle.colourWord(DashStyle.RED))
                && !DashStyle.layoutWord(DashStyle.ARC).equals(DashStyle.layoutWord(DashStyle.BAR)), "choices have their own words");

        System.out.println(fails == 0 ? "DashStyleTest OK" : "DashStyleTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    static double lum(int c) {
        double[] v = {(c >> 16 & 255) / 255.0, (c >> 8 & 255) / 255.0, (c & 255) / 255.0};
        for (int i = 0; i < 3; i++) v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(int a, int b) {
        double x = lum(a), y = lum(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }
}
