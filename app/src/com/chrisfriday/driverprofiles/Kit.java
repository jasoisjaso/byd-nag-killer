package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.Setting;

import java.util.List;

/** Small view helpers shared by the pop-up screens, in the same style as ProfilesActivity. */
final class Kit {
    private Kit() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Fonts.semibold(c) : Fonts.regular(c));
        return t;
    }

    /** The app's own look for a stock dialog: a raised surface and big pill buttons (the main one in the driver's colour). */
    /** A sheet rising into place as its window opens: it fades up while sliding up and growing a touch. */
    static void riseIn(View v) {
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 28));
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setDuration(440).setInterpolator(Ui.SMOOTH);
    }

    /** ...and sinking away as it closes; {@code then} runs when it has gone. */
    static void settleOut(View v, Runnable then) {
        v.animate().alpha(0f).translationY(dp(v.getContext(), 18)).scaleX(0.97f).scaleY(0.97f).setDuration(260)
                .setInterpolator(Ui.SMOOTH).withEndAction(then);
    }

    /** The dialogs given the app's look, each with the screen that raised it; every dialog the app raises comes through {@link #styleDialog}. Main thread. */
    private static final java.util.Map<android.app.Dialog, Context> RAISED_DIALOGS = new java.util.WeakHashMap<>();

    /** True while a dialog this screen raised is still up. */
    static boolean dialogOpen(Context screen) {
        for (java.util.Map.Entry<android.app.Dialog, Context> d : RAISED_DIALOGS.entrySet()) if (d.getValue() == screen && d.getKey().isShowing()) return true;
        return false;
    }

    static void styleDialog(Context c, android.app.AlertDialog d) {
        RAISED_DIALOGS.put(d, c);
        d.getWindow().setBackgroundDrawable(Ui.overlay(c, 24));
        for (int w : new int[]{android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE, android.app.AlertDialog.BUTTON_NEUTRAL}) {
            android.widget.Button bt = d.getButton(w);
            if (bt == null) continue;
            boolean main = w == android.app.AlertDialog.BUTTON_POSITIVE;
            bt.setAllCaps(false);
            Motion.press(bt);
            bt.setTextSize(18);
            bt.setTypeface(Fonts.semibold(c));
            bt.setTextColor(main ? Theme.ON_ACCENT : Colors.TEXT);
            bt.setBackground(main ? Ui.control(c, Colors.ACCENT, -1, 0, 0) : Ui.control(c, Colors.RAISED, -1, 0, 0));
            bt.setMinHeight(dp(c, 56));
            bt.setMinimumHeight(dp(c, 56));
            bt.setMinWidth(dp(c, 120));
            bt.setMinimumWidth(dp(c, 120));
            bt.setPadding(dp(c, 26), 0, dp(c, 26), 0);
            android.view.ViewGroup.MarginLayoutParams mp = bt.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams
                    ? (android.view.ViewGroup.MarginLayoutParams) bt.getLayoutParams() : null;
            if (mp != null) { mp.setMarginStart(dp(c, 8)); mp.height = dp(c, 56); bt.setLayoutParams(mp); }
        }
        // the stock button bar is shorter than a pill: give it room, and let the pills' shadows spill out
        android.widget.Button any = d.getButton(android.app.AlertDialog.BUTTON_POSITIVE) != null ? d.getButton(android.app.AlertDialog.BUTTON_POSITIVE) : d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
        for (View v = any; v != null && v.getParent() instanceof android.view.ViewGroup; v = (View) v.getParent()) {
            android.view.ViewGroup g = (android.view.ViewGroup) v.getParent();
            g.setClipChildren(false);
            g.setClipToPadding(false);
            if (g.getId() == android.R.id.content || g.getParent() == null) break;
            if (v == any) g.setMinimumHeight(dp(c, 84));
        }
    }

}
