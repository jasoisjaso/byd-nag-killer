package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Elevation;
/**
 * What every button looks like, as plain numbers: how tall, how big the text, how raised. Callers name a role and a
 * size and never pass a number, so two buttons that mean the same thing can't end up different. Pure Java, so the
 * consistency rules are tested on the Mac (ButtonSpecTest); Controls turns a spec into a view.
 */
final class ButtonSpec {
    /** What the button is for. */
    enum Role {
        /** The one main action of a screen or panel. Filled with the driver's colour, and glows. */
        PRIMARY,
        /** Any other action. Outlined. */
        SECONDARY,
        /** An action that removes or switches something off. Outlined in red. */
        DANGER,
        /** A developer-only control (the fake car). Outlined in amber, so it is never mistaken for a feature or for Remove. */
        DEBUG,
        /** A header or tab button that can be the current one. */
        NAV,
        /** Back to the previous screen, with a chevron. */
        BACK
    }

    /** REGULAR for main controls; SMALL for actions inside a list row or panel. Nav and back are always regular. */
    enum Size { REGULAR, SMALL }

    static final int REGULAR_DP = 64, SMALL_DP = 48;
    static final float REGULAR_SP = 20f, SMALL_SP = 17f;
    static final int NAV_MIN_WIDTH_DP = 120;

    final Role role;
    final Size size;

    private ButtonSpec(Role role, Size size) {
        this.role = role;
        this.size = size;
    }

    static ButtonSpec of(Role role, Size size) {
        if ((role == Role.NAV || role == Role.BACK) && size != Size.REGULAR) {
            throw new IllegalArgumentException(role + " buttons are always regular size");
        }
        return new ButtonSpec(role, size);
    }

    int heightDp() { return size == Size.REGULAR ? REGULAR_DP : SMALL_DP; }

    float textSp() { return size == Size.REGULAR ? REGULAR_SP : SMALL_SP; }

    /** Sideways padding, in proportion to the height so a small pill stays a pill. */
    int sidePaddingDp() { return Math.round(heightDp() * 0.45f); }

    int minWidthDp() { return role == Role.NAV ? NAV_MIN_WIDTH_DP : 0; }

    /** Only the main action glows in the driver's colour. */
    boolean glows() { return role == Role.PRIMARY; }

    /** Only the debug role is amber (amber elsewhere means a warning, never an action). */
    boolean amber() { return role == Role.DEBUG; }

    /** Only the danger role is red. */
    boolean red() { return role == Role.DANGER; }

    /** How far the button is raised off its surface. The main action sits highest; the current nav button sits in. */
    float elevationDp(boolean selected) {
        if (role == Role.PRIMARY) return Elevation.MAIN_ACTION;
        if (role == Role.NAV && selected) return Elevation.SUNK;
        return Elevation.CONTROL;
    }
}
