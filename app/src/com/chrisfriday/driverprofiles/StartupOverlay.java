package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Elevation;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.PickerDismissal;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Profile;

import java.io.IOException;
import java.util.List;

/**
 * The floating start-up picker: a small card over whatever is on screen (TYPE_APPLICATION_OVERLAY) that lists the profiles and stays until one is chosen or it is closed. No countdown and nothing loads on
 * its own, because on a car that can't tell who is driving, guessing is worse than asking.
 * Outside the card, touches go to the app underneath. It still goes away if the car leaves Park, is
 * switched off or enters a special mode, so it can't sit over the reverse camera or a drive.
 * Main thread only. Needs the "display over other apps" app-op (install.sh grants it).
 */
final class StartupOverlay {
    private static final int SHADOW_ROOM_DP = 28;
    private static StartupOverlay current;

    private final Context c;
    private final WindowManager wm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final CarBackend car;
    private final CarBackend.CarListener listener;
    private FrameLayout view;
    private boolean closing;

    /** Whether an overlay can be drawn at all (the app-op). Without it nothing is shown at switch-on: the driver picks in the app. */
    static boolean available(Context c) { return Cars.canOverlay(c); }

    /** Show the picker, or refresh it if it is already up. {@code preselect} (the last driver) only gets a highlight and a tag. */
    static void show(Context app, String preselect) {
        if (current != null) current.remove("replaced", false);
        StartupOverlay o = new StartupOverlay(app.getApplicationContext());
        current = o;
        if (!o.add(preselect)) { current = null; return; }
    }

    /** Safe from any thread. */
    static void dismiss(String why) {
        new Handler(Looper.getMainLooper()).post(() -> { if (current != null) current.remove(why, true); });
    }

    private static boolean hidden;

    /** Hide the card while the main app is on screen, show it again afterwards (main thread). */
    static void setHidden(boolean hide) {
        hidden = hide;
        if (current != null && current.view != null) current.view.setVisibility(hide ? View.GONE : View.VISIBLE);
    }

    private StartupOverlay(Context c) {
        this.c = c;
        this.wm = c.getSystemService(WindowManager.class);
        this.car = Cars.car(c);
        listener = new PickerDismissal(why -> h.post(() -> remove(why, true)));
    }

    private boolean add(String preselect) {
        Theme.refresh(c);
        List<Profile> ps;
        try { ps = Cars.store(c).list(); } catch (IOException e) { return false; }
        DisplayMetrics dm = c.getResources().getDisplayMetrics();

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(c, 28));
        panel.setPadding(dp(28), dp(22), dp(28), dp(26));
        Ui.elevate(panel, Elevation.OVERLAY);

        TextView head = Kit.text(c, Lang.t("startup.title"), 30, Colors.TEXT, false);
        head.setTypeface(Fonts.heavy(c));
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(head, new LinearLayout.LayoutParams(-2, -2, 1f));
        LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(dp(56), dp(56));
        xp.setMarginStart(dp(20));
        top.addView(closeButton(), xp);
        panel.addView(top, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = Kit.text(c, Lang.t("picker.tap"), 18, Colors.SUB, false);
        sub.setPadding(0, dp(4), 0, dp(16));
        panel.addView(sub);

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        String tagText = Lang.t("picker.tag.last");
        for (Profile p : ps) row.addView(tile(avatar(p, p.id.equals(preselect)), p.name, p.id.equals(preselect) ? tagText : null, v -> choose(p)));
        row.addView(tile(guestDisc(), Lang.t("picker.guest"), null, v -> guest()));
        final LinearLayout tiles = row;
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        // the tiles are cards and stand at the card height like every card; the scroller would cut their shadows, so it has room round them, taken back with negative margins
        final int sx = dp(10), sTop = dp(6), sBottom = dp(22);
        hs.setClipToPadding(false);
        hs.setClipChildren(false);
        hs.setPadding(sx, sTop, sx, sBottom);
        hs.addView(row);
        LinearLayout.LayoutParams hsp = new LinearLayout.LayoutParams(-2, -2);
        hsp.setMargins(-sx, -sTop, -sx, -sBottom);
        panel.addView(hs, hsp);
        view = new FrameLayout(c);
        // Room around the card for its shadow: a window cut tight to the card chops the shadow off in a hard line. The ring is transparent;
        final int m = dp(SHADOW_ROOM_DP);
        view.setPadding(m, m, m, m);
        view.setClipChildren(false);
        view.setClipToPadding(false);
        view.addView(panel);
        view.setContentDescription(Lang.t("startup.describe"));

        // Wide enough for the tiles, never more than the screen less a margin; centred, in the upper half.
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = (int) (dm.heightPixels * 0.14f) - m;   // the card itself stays where it was
        view.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels - dp(64) + 2 * m, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.UNSPECIFIED);
        int w = Math.min(view.getMeasuredWidth(), dm.widthPixels - dp(64) + 2 * m);
        lp.width = w;
        try {
            Ui.spillShadows(view);
            Ui.direction(view);
            wm.addView(view, lp);
        } catch (RuntimeException e) {
            Log.w(Cars.TAG, "start-up overlay: cannot add: " + e);
            view = null;
            return false;
        }
        if (hidden) view.setVisibility(View.GONE);
        view.setAlpha(0f);
        view.animate().alpha(1f).setDuration(260).setInterpolator(Ui.SMOOTH);
        Motion.rise(panel, 260);   // the card rises to its height as it appears
        java.util.List<View> arriving = new java.util.ArrayList<>();
        for (int i = 0; i < tiles.getChildCount(); i++) arriving.add(tiles.getChildAt(i));
        Motion.stagger(arriving, 60);
        car.addCarListener(listener);
        DriverState.startupPickerOpen();
        return true;
    }

    /** The cross in the corner: the card goes away and nothing is loaded or changed. */
    private View closeButton() {
        TextView x = Kit.text(c, "\u2715", 24, Colors.SUB, false);
        x.setGravity(Gravity.CENTER);
        x.setBackground(Ui.control(c, Colors.RAISED, -1, 0, 0));
        Ui.elevate(x, Elevation.CONTROL);
        x.setClickable(true);
        Motion.press(x);
        x.setContentDescription(Lang.t("common.close"));
        x.setOnClickListener(v -> { if (!closing) remove("closed", true); });
        return x;
    }

    private void choose(Profile p) {
        if (closing) return;
        try { Cars.loadProfile(c, p.id, true); }   // a deliberate tap may move the seat (spec 8.2); no "Loaded / Undo" bubble, to keep the screen clear
        catch (IOException e) { Log.w(Cars.TAG, "start-up overlay: load: " + e); }
        remove("chosen", true);
    }

    private void guest() {
        if (closing) return;
        Cars.loadNobody(c);
        remove("guest", true);
    }

    private void remove(String why, boolean fade) {
        if (closing) return;
        closing = true;
        car.removeCarListener(listener);
        if (current == this) current = null;
        DriverState.startupPickerDismissed(why);
        final View v = view;
        view = null;
        if (v == null) return;
        Runnable gone = () -> { try { wm.removeView(v); } catch (RuntimeException ignored) { } };
        if (fade) {
            if (v instanceof android.view.ViewGroup && ((android.view.ViewGroup) v).getChildCount() > 0) Motion.lower(((android.view.ViewGroup) v).getChildAt(0), 200);
            v.animate().alpha(0f).setDuration(200).setInterpolator(Ui.SMOOTH).withEndAction(gone);
        }
        else gone.run();
    }

    // ---- pieces ---------------------------------------------------------------------------------------

    private View avatar(Profile p, boolean sel) { return Ui.avatarFor(c, p, sel); }

    private View guestDisc() {
        FrameLayout disc = new FrameLayout(c);
        disc.setBackground(Ui.control(c, Colors.RAISED, -1, 0, 0));
        Ui.elevate(disc, Elevation.CONTROL);   // a solid object, like the avatars beside it
        disc.addView(new Ui.KeyIcon(c, "guest"), new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        return disc;
    }

    /** One tappable profile: portrait, name, and a tag (null for none) on the pre-selected one. */
    private View tile(View face, String name, String tagText, View.OnClickListener click) {
        boolean sel = tagText != null;
        LinearLayout t = new LinearLayout(c);
        if (sel) Ui.elevate(t, Elevation.FEATURED, Colors.ACCENT); else Ui.elevate(t, Elevation.CARD);   // an offered tile stands higher, as in the full-screen picker
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(14), dp(14), dp(14), dp(12));
        t.setBackground(sel ? Ui.activeCard(c, 22) : Ui.card(c, 22));
        t.setClickable(true);
        t.setContentDescription(name.equals(Lang.t("picker.guest")) ? Lang.t("picker.guest.describe") : Lang.t("chip.load", name));
        t.setOnClickListener(click);
        Motion.press(t);
        t.addView(face, new LinearLayout.LayoutParams(dp(104), dp(104)));
        TextView n = Kit.text(c, name, 22, Colors.TEXT, true);
        n.setGravity(Gravity.CENTER);
        n.setSingleLine(true);
        n.setPadding(0, dp(10), 0, dp(2));
        t.addView(n, new LinearLayout.LayoutParams(dp(104), -2));
        TextView tag = Kit.text(c, sel ? tagText : " ", 15, Colors.ACCENT_TEXT, true);
        tag.setGravity(Gravity.CENTER);
        if (sel) tag.setBackground(Ui.round(Colors.ACCENT_DEEP, dp(14)));
        t.addView(tag, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(dp(14));
        t.setLayoutParams(lp);
        return t;
    }

    private int dp(float v) { return Kit.dp(c, v); }
}
