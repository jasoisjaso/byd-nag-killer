package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Elevation;
import com.chrisfriday.driverprofiles.profiles.Lang;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.BubbleStage;
import com.chrisfriday.driverprofiles.profiles.LoadedBubble;
import com.chrisfriday.driverprofiles.profiles.Palette;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;

/** What the "Loaded [name]" bubble looks like and how it comes and goes: the one drawing, whichever of the three places holds it ({@link Bubbles}). */
final class LoadedBubbleView {
    /** Transparent margin round the pill: a window clips its own shadow. */
    static int shadowRoom(Context c) { return Kit.dp(c, 28); }

    /** The Undo button: larger than the app's other small buttons, being one to hit within seconds, in a car. */
    private static final int UNDO_DP = 56;

    /** What goes in the window, or on the app's screen. */
    final FrameLayout holder;
    private final View box;

    private LoadedBubbleView(FrameLayout holder, View box) {
        this.holder = holder;
        this.box = box;
    }

    static LoadedBubbleView build(Context c, BubbleStage.Bubble b) {
        final ProfileLoader.Result r = b.result;
        final int accent = Palette.from(r.colour | 0xFF000000).fill;   // the loaded driver's, not the screen's
        final int SHADOW_ROOM = shadowRoom(c);
        FrameLayout box = new FrameLayout(c);
        box.setBackground(Ui.overlay(c, -1));
        box.setClipToOutline(true);
        Ui.elevate(box, Elevation.OVERLAY);

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Kit.dp(c, 32), Kit.dp(c, 14), Kit.dp(c, 14), Kit.dp(c, 18));
        LinearLayout msg = new LinearLayout(c);
        msg.setOrientation(LinearLayout.VERTICAL);
        msg.addView(Kit.text(c, r.bubble(), 20, Colors.TEXT, true));
        for (String line : LoadedBubble.details(r)) msg.addView(detail(c, line));
        com.chrisfriday.driverprofiles.profiles.Profile who = Cars.active(c);
        if (who != null && who.name.equals(r.profileName)) {   // the face of whoever was just loaded
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(Kit.dp(c, 56), Kit.dp(c, 56));
            ap.setMarginEnd(Kit.dp(c, 18));
            row.addView(Ui.avatarFor(c, who, false), ap);
            row.setPadding(Kit.dp(c, 18), Kit.dp(c, 12), Kit.dp(c, 14), Kit.dp(c, 16));
        }
        row.addView(msg, new LinearLayout.LayoutParams(-2, -2));
        if (b.undo) {
            TextView undo = Controls.smallIn(c, accent, Lang.t("common.undo"), v -> Bubbles.undo(c, r));
            LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(-2, Kit.dp(c, UNDO_DP));
            up.setMarginStart(Kit.dp(c, 28));
            row.addView(undo, up);
        } else {   // no button at the end: the words need the room the button's margin gave
            row.setPaddingRelative(row.getPaddingStart(), row.getPaddingTop(), Kit.dp(c, 32), row.getPaddingBottom());
        }
        box.addView(row, new FrameLayout.LayoutParams(-2, -2));

        // thin bar along the bottom drains over the bubble's time; one that moved here carries on from where it was
        View drain = new View(c);
        drain.setBackgroundColor(accent);
        drain.setPivotX(0);
        box.addView(drain, new FrameLayout.LayoutParams(1, Kit.dp(c, 4), Gravity.BOTTOM));
        box.post(() -> {   // match-parent would widen the whole bubble: size the bar to the row once it is laid out
            FrameLayout.LayoutParams dl = (FrameLayout.LayoutParams) drain.getLayoutParams();
            if (dl.width != row.getWidth()) { dl.width = row.getWidth(); drain.setLayoutParams(dl); }
        });
        drain.setScaleX(b.of > 0 ? Math.min(1f, b.stays / (float) b.of) : 1f);
        drain.animate().scaleX(0f).setDuration(Math.max(0, b.stays))
                .setInterpolator(new android.view.animation.LinearInterpolator());
        // a transparent margin round the pill: a window clips its own shadow, so without it the shadow is cut to a rectangle
        FrameLayout holder = new FrameLayout(c);
        holder.setClipChildren(false);
        holder.setClipToPadding(false);
        holder.setPadding(SHADOW_ROOM, SHADOW_ROOM, SHADOW_ROOM, SHADOW_ROOM);
        holder.addView(box, new FrameLayout.LayoutParams(-2, -2));
        return new LoadedBubbleView(holder, box);
    }

    /** Slides up from the bottom edge, fading in. Call once it is in its place. */
    void slideIn() {
        box.setTranslationY(Kit.dp(box.getContext(), 90));
        box.setAlpha(0f);
        box.animate().translationY(0).alpha(1f).setDuration(480).setInterpolator(Ui.SMOOTH);
        Motion.rise(box, 480);
    }

    /** Slides down and fades; {@code gone} then takes it away. */
    void slideOut(Runnable gone) {
        Motion.lower(box, 360);
        box.animate().translationY(Kit.dp(box.getContext(), 28)).alpha(0f).setDuration(360).setInterpolator(Ui.SMOOTH)
                .withEndAction(() -> { if (box.getAlpha() < 0.01f) gone.run(); });
    }

    private static TextView detail(Context c, String s) {
        TextView t = Kit.text(c, s, 16, Colors.SUB, false);
        t.setPadding(0, Kit.dp(c, 2), 0, 0);
        return t;
    }
}
