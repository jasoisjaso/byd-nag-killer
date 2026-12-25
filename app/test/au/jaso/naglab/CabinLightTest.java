package au.jaso.naglab;

/**
 * The cabin light's 127 colours: which the app names, what it draws for each, and where each
 * sits on the More colours strip.
 */
public final class CabinLightTest {
    private static int pass, failed;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static float hueOf(int argb) {
        float r = ((argb >> 16) & 255) / 255f, g = ((argb >> 8) & 255) / 255f, b = (argb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        if (d == 0) return 0;
        float h = max == r ? ((g - b) / d) % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
        h *= 60;
        return h < 0 ? h + 360 : h;
    }

    public static void main(String[] a) {
        // Names: only the four colours matched by eye on a car have one (12 blue, 36 teal,
        // 5 purple, 108 pink). Every other number is said as its number, never as a colour word.
        check(CabinLight.name(12).equals("Blue") && CabinLight.name(36).equals("Teal")
                && CabinLight.name(5).equals("Purple") && CabinLight.name(108).equals("Pink"), "the four car-checked colours have their names");
        check(CabinLight.name(52).equals("Car colour 52") && CabinLight.name(98).equals("Car colour 98")
                && CabinLight.name(61).equals("Car colour 61"), "a colour nobody has checked on a car is its number (" + CabinLight.name(52) + ")");
        check(CabinLight.checked(12) && CabinLight.checked(108) && !CabinLight.checked(52) && !CabinLight.checked(0), "checked: only those four");

        // The eight swatches: the four checked first, then four more round the wheel
        check(java.util.Arrays.toString(CabinLight.PRESETS).equals("[12, 36, 5, 108, 52, 75, 86, 98]"), "eight swatches, the checked four first");
        check(CabinLight.preset(36) == 1 && CabinLight.preset(98) == 7 && CabinLight.preset(61) == -1 && CabinLight.preset(0) == -1,
                "which swatch a car colour is, or none");

        // What's drawn: the checked four keep their place on the colour wheel, opaque
        check(Math.abs(hueOf(CabinLight.argb(12)) - 222) < 3 && Math.abs(hueOf(CabinLight.argb(36)) - 178) < 3
                && Math.abs(hueOf(CabinLight.argb(5)) - 268) < 3 && Math.abs(hueOf(CabinLight.argb(108)) - 332) < 3,
                "drawn hues of the checked four: blue 222, teal 178, purple 268, pink 332 (" + hueOf(CabinLight.argb(12)) + " "
                        + hueOf(CabinLight.argb(36)) + " " + hueOf(CabinLight.argb(5)) + " " + hueOf(CabinLight.argb(108)) + ")");
        check((CabinLight.argb(12) >>> 24) == 255 && (CabinLight.argb(127) >>> 24) == 255, "opaque");
        // between teal (36) and pink (108) the wheel runs through green, yellow, orange, red
        float g = hueOf(CabinLight.argb(52)), y = hueOf(CabinLight.argb(75)), o = hueOf(CabinLight.argb(86)), r = hueOf(CabinLight.argb(98));
        check(g > 100 && g < 160 && y > 45 && y < 85 && o > 15 && o < 50 && (r < 15 || r > 345),
                "the four worked-out swatches fall on green, yellow, orange and red (" + g + " " + y + " " + o + " " + r + ")");
        // a number the car doesn't have is never drawn as a colour
        check(CabinLight.argb(0) == CabinLight.NONE && CabinLight.argb(128) == CabinLight.NONE && CabinLight.argb(-5) == CabinLight.NONE,
                "0, 128 or a negative: no colour to draw");

        // The strip: 1 at the left edge, 127 at the right, and back again
        check(CabinLight.at(0f) == 1 && CabinLight.at(1f) == 127 && CabinLight.at(0.5f) == 64, "strip: ends and middle");
        check(CabinLight.at(-0.3f) == 1 && CabinLight.at(1.4f) == 127, "strip: a finger off either end stays on the last colour");
        check(CabinLight.at(Float.NaN) == 1, "strip: no position is the first colour, not a crash");
        check(CabinLight.where(1) == 0f && CabinLight.where(127) == 1f && Math.abs(CabinLight.where(64) - 0.5f) < 0.001f, "strip: where a colour sits");
        for (int n = 1; n <= 127; n++) {
            if (CabinLight.at(CabinLight.where(n)) != n) {
                check(false, "strip: colour " + n + " comes back as " + CabinLight.at(CabinLight.where(n)));
                break;
            }
        }
        // - and +: one at a time, stopping at the ends
        check(CabinLight.step(36, 1) == 37 && CabinLight.step(36, -1) == 35, "one step on, one step back");
        check(CabinLight.step(127, 1) == 127 && CabinLight.step(1, -1) == 1, "the ends don't wrap");
        check(CabinLight.step(0, 1) == 1 && CabinLight.step(0, -1) == 1, "a step from no colour starts at the first");

        System.out.println("CabinLightTest: " + pass + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
