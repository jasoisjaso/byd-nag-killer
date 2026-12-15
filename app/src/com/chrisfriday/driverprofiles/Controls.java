package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.ButtonSpec.Role;
import com.chrisfriday.driverprofiles.ButtonSpec.Size;

/**
 * Every button in the app. Callers say what a button is for (primary, secondary, danger, nav, back) and how big
 * (regular or small); how tall it is, how it is coloured and how it feels when pressed all live here, driven by
 * ButtonSpec. No screen builds its own button, so they can't drift apart. Give a button a width and let its height
 * wrap: the minimum height does the rest.
 */
final class Controls {
    private Controls() {}

    /** The main action of a screen or panel. */
    static TextView primary(Context c, String label, View.OnClickListener l) { return make(c, Role.PRIMARY, Size.REGULAR, label, l); }

    static TextView secondary(Context c, String label, View.OnClickListener l) { return make(c, Role.SECONDARY, Size.REGULAR, label, l); }

    static TextView danger(Context c, String label, View.OnClickListener l) { return make(c, Role.DANGER, Size.REGULAR, label, l); }

    /** A developer-only control, small and amber, kept at the far edge. */
    static TextView debug(Context c, String label, View.OnClickListener l) { return make(c, Role.DEBUG, Size.SMALL, label, l); }

    /** A button inside a list row or panel. */
    static TextView small(Context c, Role role, String label, View.OnClickListener l) { return make(c, role, Size.SMALL, label, l); }

    /** A small primary button in one driver's colour, whatever the screen it is on is wearing. */
    static TextView smallIn(Context c, int fill, String label, View.OnClickListener l) {
        TextView b = make(c, Role.PRIMARY, Size.SMALL, label, l);
        b.setBackground(Ui.control(c, fill, -1, 0, 0));
        Ui.elevate(b, ButtonSpec.of(Role.PRIMARY, Size.SMALL).elevationDp(false), fill);
        return b;
    }

    /** A header or tab button; the current one is picked out. */
    static TextView nav(Context c, String label, boolean selected, View.OnClickListener l) {
        ButtonSpec spec = ButtonSpec.of(Role.NAV, Size.REGULAR);
        TextView b = Kit.text(c, label, spec.textSp(), selected ? Colors.ACCENT_TEXT : Colors.TEXT, true);
        b.setBackground(Ui.control(c, selected ? Colors.ACCENT_DEEP : Colors.RAISED, -1, 0, 0));   // flat fill; the current one is tinted
        shape(c, b, spec, selected);
        b.setSelected(selected);
        b.setContentDescription(label + (selected ? ", current screen" : ""));
        b.setOnClickListener(l);
        return b;
    }

    /** "‹ Back" for a screen below a top-level one. */
    static View back(Context c, String label, View.OnClickListener l) {
        ButtonSpec spec = ButtonSpec.of(Role.BACK, Size.REGULAR);
        LinearLayout b = new LinearLayout(c);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(Kit.dp(c, 12), 0, Kit.dp(c, spec.sidePaddingDp()), 0);
        b.setMinimumHeight(Kit.dp(c, spec.heightDp()));
        b.setBackground(Ui.control(c, Colors.RAISED, -1, 0, 0));
        Ui.elevate(b, spec.elevationDp(false));
        b.addView(new Ui.Chevron(c), new LinearLayout.LayoutParams(Kit.dp(c, 36), Kit.dp(c, 36)));
        b.addView(Kit.text(c, label, spec.textSp(), Colors.TEXT, true));
        pressFeedback(c, b);
        b.setClickable(true);
        b.setContentDescription(label);
        b.setOnClickListener(l);
        return b;
    }

    static TextView make(Context c, Role role, Size size, String label, View.OnClickListener l) {
        ButtonSpec spec = ButtonSpec.of(role, size);
        TextView b = Kit.text(c, label, spec.textSp(), role == Role.PRIMARY ? Theme.ON_ACCENT : role == Role.DANGER ? Colors.DANGER : role == Role.DEBUG ? Colors.WARN : Colors.TEXT, true);
        if (role == Role.PRIMARY) b.setBackground(Ui.control(c, Colors.ACCENT, -1, 0, 0));
        else b.setBackground(Ui.control(c, spec.amber() ? Ui.mix(Colors.RAISED, Colors.WARN, 0.16f) : spec.red() ? Ui.mix(Colors.RAISED, Colors.DANGER, 0.16f) : Colors.RAISED, -1, 0, 0));   // flat, tinted for amber and red
        shape(c, b, spec, false);
        b.setContentDescription(label);
        b.setOnClickListener(l);
        return b;
    }

    /** Size, padding, elevation and pressed feedback, the same for every text button. */
    private static void shape(Context c, TextView b, ButtonSpec spec, boolean selected) {
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Kit.dp(c, spec.heightDp()));
        b.setMinWidth(Kit.dp(c, spec.minWidthDp()));
        b.setPadding(Kit.dp(c, spec.sidePaddingDp()), 0, Kit.dp(c, spec.sidePaddingDp()), 0);
        if (spec.glows()) Ui.elevate(b, spec.elevationDp(selected), Colors.ACCENT); else Ui.elevate(b, spec.elevationDp(selected));
        pressFeedback(c, b);
        b.setClickable(true);
    }

    /** Pushed back down while touched: the whole button sinks and its shadow collapses. */
    private static void pressFeedback(Context c, View v) { Motion.press(v); }
}
