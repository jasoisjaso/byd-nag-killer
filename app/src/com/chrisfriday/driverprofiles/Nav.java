package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Navigation shared by every screen. The car has no Android back key we can rely on, so nothing depends
 * on it: the same header sits on every top-level screen, sub-screens have an explicit Back button, and
 * every way of moving around is a visible button (never bare text).
 */
final class Nav {
    enum Tab { DRIVERS, SETTINGS }

    static final int HEADER_H = 76;

    private Nav() {}

    /** Brand on the left (Back instead on sub-screens), then a Settings button; the current one is picked out. */
    static View header(final Activity a, Tab selected, Runnable debugButton) {
        return header(a, selected, debugButton, null, null);
    }

    /**
     * Same header, plus a Back button in the leftmost slot when the screen is below a top-level one. Back is
     * always in that slot, always the same size, so it is never hunted for.
     */
    static View header(final Activity a, Tab selected, Runnable debugButton, String backLabel, final Runnable onBack) {
        return header(a, selected, debugButton, backLabel, onBack, null);
    }

    /** As above, with {@code middle} (a screen's own tab buttons, say) filling the space between Back and the nav. */
    static View header(final Activity a, Tab selected, Runnable debugButton, String backLabel, final Runnable onBack, View middle) {
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        if (onBack != null) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
            bp.setMarginEnd(Kit.dp(a, 20));
            h.addView(Controls.back(a, backLabel, v -> onBack.run()), bp);
            if (middle != null) h.addView(middle, new LinearLayout.LayoutParams(0, -2, 1f));
            else h.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));   // sub-screens: no brand, just Back and the nav
        } else {
            ImageView icon = new ImageView(a);
            icon.setImageResource(R.drawable.hero);
            h.addView(icon, new LinearLayout.LayoutParams(Kit.dp(a, 56), Kit.dp(a, 56)));
            TextView brand = Kit.text(a, "Driver Profiles", 26, Colors.TEXT, true);
            brand.setPaddingRelative(Kit.dp(a, 16), 0, 0, 0);
            h.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        if (debugButton != null) {   // debug builds only: small and amber, left of Settings, so it never competes with the real navigation
            final Runnable dbg = debugButton;
            TextView f = Controls.debug(a, "Fake car", v -> dbg.run());
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, -2);
            fp.setMarginEnd(Kit.dp(a, 20));
            h.addView(f, fp);
        }
        add(a, h, Lang.t("nav.settings"), selected == Tab.SETTINGS, Tab.SETTINGS, false);   // Drivers is home: Back leads there from every other screen
        return h;
    }

    private static void add(final Activity a, LinearLayout h, String label, boolean on, final Tab tab, boolean gap) {
        TextView b = Controls.nav(a, label, on, v -> go(a, tab));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        if (gap) lp.setMarginStart(Kit.dp(a, 12));
        h.addView(b, lp);
    }

    /** Open a top-level screen. Both live in ProfilesActivity, whose header is the only caller. */
    static void go(Activity from, Tab tab) {
        if (from instanceof ProfilesActivity) ((ProfilesActivity) from).showTab(tab);
    }
}
