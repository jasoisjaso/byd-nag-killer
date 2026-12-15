package com.chrisfriday.driverprofiles.profiles;

import com.chrisfriday.driverprofiles.profiles.SurfaceShade.Tone;

/** The gradient ends of a surface. Run from app/ by test/run.sh. */
public class SurfaceShadeTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static int lum(int c) { return ((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255); }

    public static void main(String[] args) {
        int[] light = SurfaceShade.of(0xFFFFFFFF, Tone.CARD);
        check(light[0] == 0xFFFFFFFF, "a white card stays white at the top (nothing lighter to go to)");
        check(lum(light[1]) < lum(light[0]) && (light[1] >>> 24) == 255, "...and darkens below, still opaque");

        int[] dark = SurfaceShade.of(0xFF1A1C21, Tone.CARD);
        check(lum(dark[0]) > lum(0xFF1A1C21) && lum(dark[1]) < lum(0xFF1A1C21), "a dark card is lighter on top and darker below");

        for (int base : new int[]{0xFFFFFFFF, 0xFFE9EDF3, 0xFF1A1C21, 0xFF2F333A, 0xFF5465E8, 0xFF353A43}) {
            for (Tone t : Tone.values()) {
                int[] s = SurfaceShade.of(base, t);
                check(lum(s[0]) >= lum(s[1]), String.format("%08X %s: the top is never darker than the bottom", base, t));
            }
        }

        int[] btn = SurfaceShade.of(0xFFE9EDF3, Tone.CONTROL), card = SurfaceShade.of(0xFFE9EDF3, Tone.CARD);
        check(lum(btn[0]) - lum(btn[1]) > lum(card[0]) - lum(card[1]) - 30 && lum(btn[0]) > lum(card[0]), "a control on a light page is lifted at the top more than a card is");

        int[] accent = SurfaceShade.of(0xFF5465E8, Tone.CONTROL);
        int span = lum(accent[0]) - lum(accent[1]);
        check(span > lum(btn[0]) - lum(btn[1]), "a coloured fill has the strongest gradient");
        check(((accent[0] >> 16) & 255) > 0x54 && (accent[1] & 255) < 0xE8, "...and keeps its hue: red channel up at the top, blue down at the bottom");

        check(SurfaceShade.shift(0x80FFFFFF, 10) == 0x80FFFFFF && SurfaceShade.shift(0xFF000000, -10) == 0xFF000000, "shifting clamps at both ends and keeps alpha");

        for (int base : new int[]{0xFFFFFFFF, 0xFFE9EDF3, 0xFFDDE2EA, 0xFF1A1C21, 0xFF353A43, 0xFF6B7078}) {
            int[] g = SurfaceShade.groove(base), up = SurfaceShade.of(base, Tone.CONTROL);
            check(lum(g[0]) <= lum(g[1]), String.format("%08X groove: shaded at the top, lighter at the bottom (the opposite of a raised thing)", base));
            check(lum(up[0]) >= lum(up[1]), String.format("%08X ...while a control is lit at the top", base));
            check((g[0] >>> 24) == (base >>> 24) && (g[1] >>> 24) == (base >>> 24), String.format("%08X groove keeps alpha", base));
        }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
