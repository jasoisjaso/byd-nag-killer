package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Elevation;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * The building blocks every list screen is made of: a card, a row inside it, a recessed well under a row, a labelled
 * field, a section heading and a divider. One place, so the Keys tab, Profile preferences, Settings and the car
 * settings list all have the same anatomy and the same spacing.
 */
final class Panels {
    static final int ROW_PAD_L = 24, ROW_PAD_R = 20, ROW_MIN = 72;

    private Panels() {}

    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** A row's touch feedback: nothing at rest (the surface behind shows), a solid lighter colour while pressed. */
    static android.graphics.drawable.Drawable pressed(int pressedColor) {
        android.graphics.drawable.StateListDrawable d = new android.graphics.drawable.StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(pressedColor));
        d.addState(new int[]{}, new ColorDrawable(0));
        d.setEnterFadeDuration(40);   // the highlight comes at once and eases away, so a row that moves as it is tapped does not flash
        d.setExitFadeDuration(260);
        return d;
    }

    /** A raised card that rows sit in. */
    static LinearLayout card(Context c) {
        LinearLayout l = vertical(c);
        l.setBackground(Ui.card(c, 20));
        Ui.elevate(l, Elevation.CARD);
        l.setClipToOutline(true);
        return l;
    }

    /** The border between two rows in a card: full width and clearly lighter than the surfaces either side, the same on every list. */
    static View divider(Context c) {
        View d = new View(c);
        d.setBackgroundColor(Ui.mix(Colors.CARD, Colors.TEXT, 0.065f));
        d.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Kit.dp(c, 1))));
        return d;
    }

    /** Section heading above a card. */
    static TextView section(Context c, String s) {
        TextView t = Kit.text(c, s.toUpperCase(Locale.US), 15, Colors.SUB, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(Kit.dp(c, 4), Kit.dp(c, 20), 0, Kit.dp(c, 8));
        return t;
    }

    /** The first section on a screen sits closer to the top. */
    static TextView sectionFirst(Context c, String s) {
        TextView t = section(c, s);
        t.setPadding(Kit.dp(c, 4), 0, 0, Kit.dp(c, 8));
        return t;
    }

    /** One list row: title + subtitle on the left, any control on the right. */
    static LinearLayout row(Context c, String title, String sub, View trailing, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Kit.dp(c, ROW_PAD_L), Kit.dp(c, 8), Kit.dp(c, ROW_PAD_R), Kit.dp(c, 8));
        r.setMinimumHeight(Kit.dp(c, ROW_MIN));
        LinearLayout txt = vertical(c);
        txt.addView(Kit.text(c, title, 21, Colors.TEXT, true));
        if (sub != null) {
            TextView s = Kit.text(c, sub, 15, Colors.SUB, false);
            s.setPadding(0, Kit.dp(c, 2), 0, 0);
            txt.addView(s);
        }
        r.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        if (trailing != null) {
            LinearLayout.LayoutParams tp = trailing instanceof Toggle
                    ? new LinearLayout.LayoutParams(Kit.dp(c, Toggle.WIDTH_DP), Kit.dp(c, Toggle.HEIGHT_DP)) : new LinearLayout.LayoutParams(-2, -2);
            tp.setMarginStart(Kit.dp(c, 12));
            r.addView(trailing, tp);
        }
        if (l != null) {
            r.setBackground(pressed(Ui.mix(Colors.CARD, Colors.TEXT, 0.08f)));
            r.setOnClickListener(l);
        }
        return r;
    }

    /** The line under a {@link #row}'s title, for one made with a line, to change its words in place. */
    static TextView subtitle(LinearLayout row) { return (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1); }

    /** Inset panel under a row, one step darker than the card. */
    static LinearLayout well(Context c) {
        LinearLayout w = vertical(c);
        w.setBackground(Ui.recessed(c, 0));
        w.setPadding(Kit.dp(c, ROW_PAD_L), Kit.dp(c, 14), Kit.dp(c, ROW_PAD_R), Kit.dp(c, 16));
        return w;
    }

    /** A label on the left and a control on the right, for rows inside a well. */
    static LinearLayout field(Context c, String label, View control) {
        LinearLayout f = new LinearLayout(c);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 6));
        f.setMinimumHeight(Kit.dp(c, 56));
        f.addView(Kit.text(c, label, 17, Colors.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        f.addView(control, new LinearLayout.LayoutParams(-2, -2));
        return f;
    }

    static Toggle toggle(Context c, String label, boolean on, Toggle.OnChange cb) {
        Toggle t = new Toggle(c);
        t.setLabel(label);
        t.setOn(on, false);
        t.setOnChange(cb);
        return t;
    }
}
