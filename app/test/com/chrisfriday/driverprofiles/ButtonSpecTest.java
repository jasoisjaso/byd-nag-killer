package com.chrisfriday.driverprofiles;

/** Mac-side tests for ButtonSpec: the rules that keep every button on every screen consistent. Run by test/run.sh. */
public class ButtonSpecTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        ButtonSpec.Role[] roles = ButtonSpec.Role.values();

        boolean regular = true, small = true;
        for (ButtonSpec.Role r : roles) {
            ButtonSpec s = ButtonSpec.of(r, ButtonSpec.Size.REGULAR);
            if (s.heightDp() != 64 || s.textSp() != 20f) regular = false;
        }
        for (ButtonSpec.Role r : new ButtonSpec.Role[]{ButtonSpec.Role.PRIMARY, ButtonSpec.Role.SECONDARY, ButtonSpec.Role.DANGER, ButtonSpec.Role.DEBUG}) {
            ButtonSpec s = ButtonSpec.of(r, ButtonSpec.Size.SMALL);
            if (s.heightDp() != 48 || s.textSp() != 17f) small = false;
        }
        check(regular, "regular: every role is 64 dp tall with 20 sp text, so header, tabs, Back, Load and prompts line up");
        check(small, "small: every role is 48 dp tall with 17 sp text");

        boolean refused = false;
        try { ButtonSpec.of(ButtonSpec.Role.NAV, ButtonSpec.Size.SMALL); } catch (IllegalArgumentException e) { refused = true; }
        try { ButtonSpec.of(ButtonSpec.Role.BACK, ButtonSpec.Size.SMALL); } catch (IllegalArgumentException e) { refused = refused && true; }
        check(refused, "nav and back can't be made small");

        int glowing = 0, amber = 0, red = 0;
        for (ButtonSpec.Role r : roles) {
            ButtonSpec s = ButtonSpec.of(r, ButtonSpec.Size.REGULAR);
            if (s.glows()) glowing++;
            if (s.amber()) amber++;
            if (s.red()) red++;
        }
        check(glowing == 1 && ButtonSpec.of(ButtonSpec.Role.PRIMARY, ButtonSpec.Size.REGULAR).glows(), "only the primary button glows");
        check(amber == 1 && ButtonSpec.of(ButtonSpec.Role.DEBUG, ButtonSpec.Size.SMALL).amber(), "only the debug button is amber");
        check(red == 1 && ButtonSpec.of(ButtonSpec.Role.DANGER, ButtonSpec.Size.SMALL).red(), "only the danger button is red, so Remove never looks like the debug control");

        ButtonSpec primary = ButtonSpec.of(ButtonSpec.Role.PRIMARY, ButtonSpec.Size.REGULAR);
        ButtonSpec secondary = ButtonSpec.of(ButtonSpec.Role.SECONDARY, ButtonSpec.Size.REGULAR);
        ButtonSpec nav = ButtonSpec.of(ButtonSpec.Role.NAV, ButtonSpec.Size.REGULAR);
        check(primary.elevationDp(false) > secondary.elevationDp(false), "the main action sits higher than the rest");
        check(nav.elevationDp(true) < nav.elevationDp(false), "the current nav button sits in, the others stand out");
        check(secondary.elevationDp(true) == secondary.elevationDp(false), "selected only matters for nav");

        check(nav.minWidthDp() == 120 && secondary.minWidthDp() == 0, "only nav buttons have a minimum width");
        check(ButtonSpec.of(ButtonSpec.Role.SECONDARY, ButtonSpec.Size.SMALL).sidePaddingDp() < secondary.sidePaddingDp(), "padding grows with the height");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
