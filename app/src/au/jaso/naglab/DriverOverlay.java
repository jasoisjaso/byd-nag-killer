package au.jaso.naglab;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * What floats over the car's screen for driver profiles, hosted by NagService like the quick
 * button (same "display over other apps" app-op, no timers while idle):
 *  - the driver button: a dark glass circle with the current driver's initial and a ring in
 *    their colour. Tap = the switch card. Hold, then drag = move it (position saved).
 *  - the switch card: the two drivers as big tiles. Tap one = switch. Two taps from the button,
 *    so brushing the button while driving can't change who's driving.
 *  - the chip: at the top of the screen. The driver notice at each start ("Driving: Jaso",
 *    orange and longer when they keep a safety system off), and what a switch did.
 */
final class DriverOverlay {
    private static final String KEY_X = "driver_x", KEY_Y = "driver_y";
    private static final int SIZE_DP = 56;
    private static final long HOLD_MS = 400;
    static final long NOTICE_MS = 5_000, NOTICE_SAFETY_MS = 10_000, SWITCHED_MS = 4_500, SEAT_HINT_MS = 30_000;
    private static final long CARD_MS = 12_000;

    interface Pick {
        void pick(int driver);
    }

    private final Context c;
    private final Pick onPick;
    private final WindowManager wm;
    private TextView button;
    private WindowManager.LayoutParams lp;
    private View card, chip;
    private final Runnable hideCard = this::removeCard, hideChip = this::removeChip;

    DriverOverlay(Context c, Pick onPick) {
        this.c = c;
        this.onPick = onPick;
        this.wm = c.getSystemService(WindowManager.class);
    }

    private int dp(float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    // ---- The button

    /** Show, hide or repaint to match the drivers. Hidden while the app screen is open (the
     *  menu has the driver at the top). Main thread. */
    void sync() {
        boolean want = Drivers.buttonWanted(c) && QuickButton.allowed(c) && !NagService.uiOpen;
        if (want && button == null) show();
        else if (!want && button != null) hide();
        else if (button != null) paint();
        if (!Drivers.two(c)) {
            removeCard();
            removeChip();
        }
    }

    private void paint() {
        if (button == null) return;
        int n = Drivers.current(c);
        button.setText(Drivers.initials(c, n));
        button.setTextSize(Drivers.initials(c, n).length() > 1 ? 20 : 24);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xDB1E1F22);
        g.setStroke(dp(3), Drivers.colour(c, n));
        button.setBackground(g);
        button.setContentDescription(Words.f("drv_button_spoken", Drivers.name(c, n)));
    }

    private void show() {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int size = dp(SIZE_DP);
        button = new TextView(c);
        button.setGravity(Gravity.CENTER);
        button.setTextColor(MainActivity.TEXT);
        button.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        button.setElevation(dp(6));
        paint();
        lp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        place();
        button.setOnTouchListener(new Drag());
        prefs().registerOnSharedPreferenceChangeListener(follow);
        try {
            wm.addView(button, lp);
            Log.w(NagService.TAG, "driver button shown");
        } catch (RuntimeException e) {
            Log.w(NagService.TAG, "driver button: cannot add overlay: " + e);
            button = null;
        }
    }

    /** Until the driver drags it, the driver button sits with the quick button wherever that is. */
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener follow = (p, key) -> {
        if (button != null && lp != null && !p.contains(KEY_X)
                && (QuickButton.POS_X.equals(key) || QuickButton.POS_Y.equals(key))) {
            place();
            try {
                DriverOverlay.this.wm.updateViewLayout(button, lp);
            } catch (RuntimeException ignored) {
            }
        }
    };

    /** The saved spot if the driver button was dragged, else next to the quick button. */
    private void place() {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int size = dp(SIZE_DP);
        if (prefs().contains(KEY_X)) {
            lp.x = Math.max(0, Math.min(prefs().getInt(KEY_X, 0), dm.widthPixels - size));
            lp.y = DriverKeys.floatY(prefs().getInt(KEY_Y, 0), size, dm.heightPixels, QuickButton.topStrip(c));
            return;
        }
        int[] q = QuickButton.spot(c);
        int[] at = DriverKeys.besideQuick(q[0], q[1], dp(QuickButton.SIZE_DP), size, dp(12),
                dm.widthPixels, dm.heightPixels, QuickButton.topStrip(c));
        lp.x = at[0];
        lp.y = at[1];
    }

    void hide() {
        removeCard();
        prefs().unregisterOnSharedPreferenceChangeListener(follow);
        if (button == null) return;
        try {
            wm.removeView(button);
        } catch (RuntimeException ignored) {
        }
        button = null;
    }

    private android.content.SharedPreferences prefs() {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
    }

    private void tapped() {
        if (button == null) return;
        final View v = button;
        v.animate().cancel();
        v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).withEndAction(
                () -> v.animate().scaleX(1f).scaleY(1f).setDuration(140));
        if (card != null) removeCard();
        else showCard();
    }

    // ---- The switch card

    /** Main thread. Beside the driver button, or top middle when the button is off. */
    void showCard() {
        showCard(CARD_MS);
    }

    /** ms = how long it waits for a tap before closing by itself. */
    void showCard(long ms) {
        if (!Drivers.two(c) || !QuickButton.allowed(c)) return;
        removeCard();
        removeChip();
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF51E1F22);
        bg.setCornerRadius(dp(20));
        panel.setBackground(bg);
        panel.setElevation(dp(10));
        TextView eb = new TextView(c);
        eb.setText(Words.t("drv_card_title"));
        eb.setTextSize(14);
        eb.setLetterSpacing(0.14f);
        eb.setTextColor(MainActivity.SUB);
        eb.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        eb.setPadding(dp(3), 0, 0, dp(13));
        panel.addView(eb);
        LinearLayout tiles = tiles(c, n -> {
            removeCard();
            if (n != Drivers.current(c)) onPick.pick(n);
        }, null);
        tiles.setMinimumHeight(dp(180));
        panel.addView(tiles, new LinearLayout.LayoutParams(dp(470), -2));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(470), dp(56));
        sp.topMargin = dp(14);
        panel.addView(saveSeatButton(), sp);
        card = panel;

        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int w = panel.getMeasuredWidth(), h = panel.getMeasuredHeight();
        WindowManager.LayoutParams clp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        clp.gravity = Gravity.TOP | Gravity.START;
        if (button != null && lp != null) {
            int size = dp(SIZE_DP);
            boolean right = lp.x + size / 2 > dm.widthPixels / 2;
            clp.x = right ? lp.x - w - dp(14) : lp.x + size + dp(14);
            clp.y = lp.y + size / 2 - h / 2;
        } else {
            clp.x = (dm.widthPixels - w) / 2;
            clp.y = dp(76);
        }
        clp.x = Math.max(dp(8), Math.min(clp.x, dm.widthPixels - w - dp(8)));
        clp.y = Math.max(dp(64), Math.min(clp.y, dm.heightPixels - h - dp(64)));
        panel.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                removeCard();
                return true;
            }
            return false;
        });
        try {
            wm.addView(panel, clp);
        } catch (RuntimeException e) {
            Log.w(NagService.TAG, "driver card: cannot show: " + e);
            card = null;
            return;
        }
        panel.setAlpha(0f);
        panel.setScaleX(0.96f);
        panel.setScaleY(0.96f);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(new DecelerateInterpolator(2f));
        panel.postDelayed(hideCard, ms);
    }

    /** "Save seat for Jaso": stores where the driver's seat is now as the current driver's
     *  Position. The one place a driver needs to know about to set up their seat. */
    private View saveSeatButton() {
        final int n = Drivers.current(c);
        LinearLayout b = new LinearLayout(c);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(MainActivity.RAISED);
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        final TextView t = text(c, Words.f("drv_save_seat_for", Drivers.name(c, n)), 19, MainActivity.TEXT, true);
        t.setSingleLine(true);
        b.addView(t);
        b.setClickable(true);
        b.setContentDescription(Words.f("drv_save_seat_spoken", DriverKeys.seatOf(Drivers.name(c, n))));
        b.setOnClickListener(v -> {
            removeCard();
            saveSeat(n);
        });
        return b;
    }

    /** Save the seat for driver n and say how it went on the chip. Main thread. */
    void saveSeat(final int n) {
        NagService.saveSeat(n, result -> {
            SpannableStringBuilder s = new SpannableStringBuilder();
            boolean ok = result == NagService.MOVE_SENT;
            add(s, ok ? Words.f("drv_seat_saved", DriverKeys.seatOf(Drivers.name(c, n)))
                    : result == NagService.MOVE_NOT_PARKED ? Words.t("drv_seat_not_parked")
                    : Words.t("no_answer"), ok ? MainActivity.TEXT : MainActivity.ACCENT_TEXT, ok);
            showChip(n, s, null, null, !ok, SWITCHED_MS);
        });
    }

    private void removeCard() {
        if (card == null) return;
        card.removeCallbacks(hideCard);
        try {
            wm.removeView(card);
        } catch (RuntimeException ignored) {
        }
        card = null;
    }

    /**
     * The two drivers as tiles (also used by the app's own box). add != null and one driver:
     * the second tile is "Add driver".
     */
    static LinearLayout tiles(Context c, Pick pick, Runnable add) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(c);
        int count = Drivers.count(c), cur = Drivers.current(c);
        for (int n = 1; n <= 2; n++) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (n == 2) tp.leftMargin = Math.round(14 * d);
            if (n > count) {
                if (add != null) row.addView(addTile(c, add), tp);
                else row.addView(new View(c), tp);
                continue;
            }
            row.addView(tile(c, n, n == cur, pick), tp);
        }
        return row;
    }

    private static View tile(Context c, final int n, boolean current, final Pick pick) {
        float d = c.getResources().getDisplayMetrics().density;
        FrameLayout f = new FrameLayout(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(MainActivity.RAISED);
        bg.setCornerRadius(16 * d);
        if (current) bg.setStroke(Math.round(2.5f * d), MainActivity.TEXT);
        f.setBackground(bg);

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        // Whoever shows the tiles gives them a least height and lets them grow: the safety line
        // names every system that's off, and that can run to three lines in a narrow tile.
        col.setPadding(0, Math.round(3 * d), 0, Math.round(3 * d));
        int av = Math.round(72 * d);
        col.addView(avatar(c, n, 34), new LinearLayout.LayoutParams(av, av));
        TextView name = text(c, Drivers.name(c, n), 22, MainActivity.TEXT, true);
        name.setSingleLine(true);
        name.setPadding(0, Math.round(12 * d), 0, 0);
        name.setGravity(Gravity.CENTER);
        col.addView(name, new LinearLayout.LayoutParams(-1, -2));
        col.addView(centred(text(c, Words.f("drv_position", n), 15, MainActivity.SUB, false)), new LinearLayout.LayoutParams(-1, -2));
        String safety = DriverKeys.safetyLine(Drivers.safetyOff(c, n), Words.t("drv_safety_off"));
        if (!safety.isEmpty()) {
            TextView s = text(c, safety, 14, MainActivity.ACCENT_TEXT, false);
            s.setGravity(Gravity.CENTER);
            s.setPadding(Math.round(10 * d), Math.round(3 * d), Math.round(10 * d), 0);
            col.addView(s);
        }
        f.addView(col, new FrameLayout.LayoutParams(-1, -1));
        if (current) {
            TextView tick = text(c, "\u2713", 17, MainActivity.BG, true);
            tick.setGravity(Gravity.CENTER);
            GradientDrawable t = new GradientDrawable();
            t.setShape(GradientDrawable.OVAL);
            t.setColor(MainActivity.TEXT);
            tick.setBackground(t);
            int ts = Math.round(28 * d);
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ts, ts, Gravity.TOP | Gravity.END);
            tl.topMargin = tl.rightMargin = Math.round(11 * d);
            f.addView(tick, tl);
        }
        f.setClickable(true);
        String who = current ? Words.f("drv_tile_spoken_now", Drivers.name(c, n)) : Drivers.name(c, n);
        f.setContentDescription(safety.isEmpty() ? who : Words.f("drv_tile_spoken_safety", who, safety));
        f.setOnClickListener(v -> {
            v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70).withEndAction(
                    () -> v.animate().scaleX(1f).scaleY(1f).setDuration(110));
            pick.pick(n);
        });
        return f;
    }

    private static View addTile(Context c, Runnable add) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(16 * d);
        bg.setStroke(Math.round(2 * d), MainActivity.RAISED);
        col.setBackground(bg);
        TextView plus = text(c, "+", 40, MainActivity.TEXT, false);
        plus.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        plus.setGravity(Gravity.CENTER);
        plus.setIncludeFontPadding(false);
        GradientDrawable p = new GradientDrawable();
        p.setShape(GradientDrawable.OVAL);
        p.setColor(MainActivity.RAISED);
        plus.setBackground(p);
        int av = Math.round(72 * d);
        col.addView(plus, new LinearLayout.LayoutParams(av, av));
        TextView name = text(c, Words.t("drv_add_driver"), 22, MainActivity.TEXT, true);
        name.setPadding(0, Math.round(12 * d), 0, 0);
        name.setGravity(Gravity.CENTER);
        col.addView(name, new LinearLayout.LayoutParams(-1, -2));
        col.addView(centred(text(c, Words.f("drv_position", 2), 15, MainActivity.SUB, false)), new LinearLayout.LayoutParams(-1, -2));
        col.setClickable(true);
        col.setContentDescription(Words.t("drv_add_driver_spoken"));
        col.setOnClickListener(v -> add.run());
        return col;
    }

    /** A round badge in the driver's colour with their initial. */
    static TextView avatar(Context c, int n, float sp) {
        String ini = Drivers.initials(c, n);
        TextView t = text(c, ini, ini.length() > 1 ? sp * 0.72f : sp, 0xFFFFFFFF, false);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Drivers.colour(c, n));
        t.setBackground(g);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return t;
    }

    private static TextView centred(TextView t) {
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static TextView text(Context c, String s, float sp, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    // ---- The chip

    /** The driver notice at a car start. Main thread. */
    void notice() {
        int n = Drivers.current(c);
        List<String> off = Drivers.safetyOff(c, n);
        SpannableStringBuilder s = new SpannableStringBuilder();
        addAround(s, Words.f("drv_driving", Drivers.name(c, n)), Drivers.name(c, n), MainActivity.SUB, MainActivity.TEXT);
        if (!off.isEmpty()) add(s, "  \u00B7  " + DriverKeys.safetyLine(off, Words.t("drv_safety_kept_off")), MainActivity.ACCENT_TEXT, false);
        switch (DriverKeys.atStart(Drivers.startBox(c), QuickButton.allowed(c), !off.isEmpty())) {
            case DriverKeys.START_NOTIFICATION:
                // No overlay permission: nothing can float, but the driver must still be told.
                safetyNotification(Words.f("drv_driving", Drivers.name(c, n)), DriverKeys.safetyLine(off, Words.t("drv_safety_kept_off")));
                return;
            case DriverKeys.START_NOTHING:
                return;
            case DriverKeys.START_BOX:
                showCard(Drivers.startBoxSecs(c) * 1000L);   // issue #38: one tap on a tile switches; #66: how long it waits
                return;
            default:
                break;
        }
        showChip(n, s, Words.t("drv_change"), this::showCard, !off.isEmpty(), off.isEmpty() ? NOTICE_MS : NOTICE_SAFETY_MS);
    }

    private static final String SAFETY_CHANNEL = "driver";

    /** The driver notice as a notification, for a car without the overlay permission. */
    private void safetyNotification(String title, String text) {
        try {
            android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
            nm.createNotificationChannel(new android.app.NotificationChannel(SAFETY_CHANNEL, Words.t("drv_notice_channel"),
                    android.app.NotificationManager.IMPORTANCE_HIGH));
            android.content.Intent open = new android.content.Intent(c, MainActivity.class);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, 2, open,
                    android.app.PendingIntent.FLAG_IMMUTABLE);
            nm.notify(3, new android.app.Notification.Builder(c, SAFETY_CHANNEL)
                    .setContentTitle(title).setContentText(text).setSmallIcon(R.mipmap.ic_launcher)
                    .setContentIntent(pi).setAutoCancel(true).setTimeoutAfter(NOTICE_SAFETY_MS * 3).build());
        } catch (RuntimeException e) {
            android.util.Log.w(NagService.TAG, "driver notice: notification failed: " + e);
        }
    }

    /** After a switch. parked = the seat is moving now, else it waits for Park. */
    void switched(int n, boolean seatNow, boolean seatLater) {
        List<String> off = Drivers.safetyOff(c, n);
        SpannableStringBuilder s = new SpannableStringBuilder();
        add(s, Drivers.name(c, n), MainActivity.TEXT, true);
        if (!Drivers.seatSaved(c, n)) {
            // No seat saved for them yet: say how, and keep the Save button up long enough to use.
            add(s, "  \u00B7  " + Words.t("drv_seat_hint"), MainActivity.SUB, false);
            if (!off.isEmpty()) add(s, "  \u00B7  " + DriverKeys.safetyLine(off, Words.t("drv_safety_off")), MainActivity.ACCENT_TEXT, false);
            showChip(n, s, Words.t("drv_save_seat"), () -> saveSeat(n), !off.isEmpty(), SEAT_HINT_MS);
            return;
        }
        String seat = seatNow ? Words.t("drv_seat_moving") : seatLater ? Words.t("drv_seat_moves_in_park") : "";
        if (!seat.isEmpty()) add(s, "  \u00B7  " + seat, MainActivity.SUB, false);
        if (!off.isEmpty()) add(s, "  \u00B7  " + DriverKeys.safetyLine(off, Words.t("drv_safety_off")), MainActivity.ACCENT_TEXT, false);
        showChip(n, s, null, null, !off.isEmpty(), off.isEmpty() ? SWITCHED_MS : NOTICE_SAFETY_MS);
    }

    private static void add(SpannableStringBuilder s, String part, int color, boolean medium) {
        int a = s.length();
        s.append(part);
        s.setSpan(new ForegroundColorSpan(color), a, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (medium) s.setSpan(new TypefaceSpan("sans-serif-medium"), a, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** A whole sentence with the name in it: the name in its own colour and weight, the rest
     *  around it in another, wherever the language puts the name. */
    private static void addAround(SpannableStringBuilder s, String line, String name, int color, int nameColor) {
        int at = line.indexOf(name);
        if (at < 0) {
            add(s, line, color, false);
            return;
        }
        if (at > 0) add(s, line.substring(0, at), color, false);
        add(s, name, nameColor, true);
        if (at + name.length() < line.length()) add(s, line.substring(at + name.length()), color, false);
    }

    private void showChip(int n, CharSequence words, final String action, final Runnable onAction, boolean warn, long ms) {
        if (!QuickButton.allowed(c) || !Drivers.two(c)) return;
        removeChip();
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), 0, dp(26), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF01E1F22);
        bg.setCornerRadius(dp(32));
        if (warn) bg.setStroke(dp(2), MainActivity.ACCENT);
        row.setBackground(bg);
        row.setElevation(dp(10));
        row.addView(avatar(c, n, 21), new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView t = text(c, "", 20, MainActivity.TEXT, false);
        t.setText(words);
        // Every safety system off is named (up to four), so allow a second line, never cut it.
        t.setMaxLines(2);
        t.setMaxWidth(dp(860));
        t.setPadding(dp(14), dp(8), 0, dp(8));
        row.addView(t);
        if (action != null) {
            View bar = new View(c);
            bar.setBackgroundColor(0xFF3A3B40);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(1), dp(30));
            bl.leftMargin = dp(18);
            row.addView(bar, bl);
            TextView ch = text(c, action, 20, MainActivity.TEXT, true);
            ch.setPadding(dp(18), 0, 0, 0);
            row.addView(ch);
        }
        // the timer: a thin line along the bottom that runs out
        FrameLayout wrap = new FrameLayout(c);
        row.setMinimumHeight(dp(64));
        wrap.addView(row, new FrameLayout.LayoutParams(-2, -2));
        View timer = new View(c);
        timer.setBackgroundColor(warn ? MainActivity.ACCENT : 0xFF8A8D93);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM);
        tl.leftMargin = tl.rightMargin = dp(28);
        tl.bottomMargin = dp(6);
        wrap.addView(timer, tl);
        wrap.setClickable(true);
        wrap.setContentDescription(action != null ? Words.f("drv_chip_spoken_action", words.toString(), action) : words);
        wrap.setOnClickListener(v -> {
            removeChip();
            if (onAction != null) onAction.run();
        });
        chip = wrap;

        WindowManager.LayoutParams clp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        clp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        clp.y = dp(76);   // under the car's own status bar
        try {
            wm.addView(wrap, clp);
        } catch (RuntimeException e) {
            Log.w(NagService.TAG, "driver chip: cannot show: " + e);
            chip = null;
            return;
        }
        wrap.setAlpha(0f);
        wrap.setTranslationY(-dp(12));
        wrap.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(new DecelerateInterpolator(2f));
        timer.setPivotX(0f);
        ObjectAnimator run = ObjectAnimator.ofFloat(timer, "scaleX", 1f, 0f);
        run.setDuration(ms);
        run.setInterpolator(new LinearInterpolator());
        run.start();
        wrap.postDelayed(hideChip, ms);
    }

    private void removeChip() {
        if (chip == null) return;
        chip.removeCallbacks(hideChip);
        final View v = chip;
        chip = null;
        v.animate().alpha(0f).setDuration(160).withEndAction(() -> {
            try {
                wm.removeView(v);
            } catch (RuntimeException ignored) {
            }
        });
    }

    /** Tap = the card. Hold, then drag = move (saved). Same rules as the quick button. */
    private final class Drag implements View.OnTouchListener {
        private final int slop = Math.max(ViewConfiguration.get(c).getScaledTouchSlop(), dp(12));
        private float downX, downY;
        private int startX, startY;
        private boolean held, dragging, swiped;
        private final Runnable arm = () -> held = true;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = lp.x;
                    startY = lp.y;
                    held = dragging = swiped = false;
                    v.postDelayed(arm, HOLD_MS);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    boolean moved = Math.abs(e.getRawX() - downX) > slop || Math.abs(e.getRawY() - downY) > slop;
                    if (!dragging && moved) {
                        v.removeCallbacks(arm);
                        if (held && !swiped) {
                            dragging = true;
                            removeCard();
                            v.setAlpha(0.6f);
                        } else {
                            swiped = true;
                        }
                    }
                    if (dragging) {
                        lp.x = startX + Math.round(e.getRawX() - downX);
                        lp.y = DriverKeys.floatY(startY + Math.round(e.getRawY() - downY), v.getHeight(),
                                c.getResources().getDisplayMetrics().heightPixels, QuickButton.topStrip(c));
                        try {
                            wm.updateViewLayout(v, lp);
                        } catch (RuntimeException ignored) {
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    v.removeCallbacks(arm);
                    if (dragging) {
                        dragging = false;
                        v.setAlpha(1f);
                        prefs().edit().putInt(KEY_X, lp.x).putInt(KEY_Y, lp.y).apply();
                    } else if (!swiped) {
                        tapped();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.removeCallbacks(arm);
                    dragging = false;
                    v.setAlpha(1f);
                    return true;
                default:
                    return false;
            }
        }
    }
}
