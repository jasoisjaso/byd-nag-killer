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
 *  - the driver button: a dark glass circle with the current driver's initials. Tap = the
 *    Who's driving box. Hold, then drag = move it (position saved). Off, on the car's home
 *    screen only (the start), or always: DriverStart.buttonShown.
 *  - the Who's driving box: top centre, the two drivers as big tiles, a close button and a bar
 *    that runs out. Tap the other driver = switch. Close, a tap outside, the time running out
 *    or a tap on who's driving = nothing changes. Two taps from the button, so brushing the
 *    button while driving can't change who's driving. What a tile says is DriverStart's.
 *  - the chip: at the top of the screen. The driver notice at each start ("Driving: Jaso",
 *    orange and longer when they keep a safety system off), and what a switch did.
 * Drivers are told apart by their initials. They have no colour of their own: the only colour
 * picker in the app is the cabin light's (owner, 25 Dec).
 */
final class DriverOverlay {
    static final String KEY_X = "driver_x", KEY_Y = "driver_y";
    private static final int SIZE_DP = 56;
    private static final long HOLD_MS = 400;
    static final long AFTER_BOX_MS = 4_000, NOTICE_MS = 5_000, NOTICE_SAFETY_MS = 10_000, SWITCHED_MS = 4_500, SEAT_HINT_MS = 30_000;
    /** The box's width, and how far under the car's status bar it sits. */
    private static final int BOX_DP = 780, BOX_TOP_DP = 20;

    interface Pick {
        void pick(int driver);
    }

    private final Context c;
    private final Pick onPick;
    private final WindowManager wm;
    private TextView button;
    private WindowManager.LayoutParams lp;
    private View card, chip;
    private final Runnable hideChip = this::removeChip;
    /** The bar up now is the bike rack warning (no driver in it). */
    private boolean chipRack;
    /** The app in front and the car's home screen app, as the service last saw them (null =
     *  can't tell). Only looked at for Home only. */
    private String front, home;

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
        int mode = Drivers.buttonMode(c);
        boolean can = QuickButton.allowed(c), open = NagService.uiOpen;
        boolean want = DriverStart.buttonShown(mode, can, open, front, home);
        if (want && button == null) {
            show();
        } else if (!want && button != null) {
            // The button goes. A box that is up stays, unless nothing may float any more
            if (DriverStart.boxGoesWithButton(can)) removeCard();
            removeButton();
        } else if (button != null) {
            paint();
        }
        if (!Drivers.two(c)) {
            removeCard();
            if (!chipRack) removeChip();   // the bike rack warning has no driver in it
        }
    }

    /** What the service saw in front (Foreground). Main thread. */
    void front(String front, String home) {
        if (java.util.Objects.equals(front, this.front) && java.util.Objects.equals(home, this.home)) return;
        this.front = front;
        this.home = home;
        sync();
    }

    private void paint() {
        if (button == null) return;
        int n = Drivers.current(c);
        button.setText(Drivers.initials(c, n));
        button.setTextSize(Drivers.initials(c, n).length() > 1 ? 20 : 24);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xEB1E1F22);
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
            lp.y = DriverKeys.floatY(prefs().getInt(KEY_Y, 0), size, QuickButton.floorY(c), QuickButton.topStrip(c));
            return;
        }
        int[] q = QuickButton.spot(c);
        int[] at = DriverKeys.besideQuick(q[0], q[1], dp(QuickButton.SIZE_DP), size, dp(12),
                dm.widthPixels, QuickButton.floorY(c), QuickButton.topStrip(c));
        lp.x = at[0];
        lp.y = at[1];
    }

    /** The button and a box that is up with it: the service is going. */
    void hide() {
        removeCard();
        removeButton();
    }

    private void removeButton() {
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
        if (card != null) closeBox();
        else showCard();
    }

    /** The driver closes the box from the button (it can sit over a box that came up while
     *  the button had stepped aside): the same as the box's own close button, so a box at a
     *  start still leaves its "Driving: name" bar. */
    private void closeBox() {
        Runnable close = boxClose;
        if (close != null) close.run();
        else removeCard();
    }

    // ---- The Who's driving box

    /** From the driver button or the bar's Change: the box, nothing after it closes. */
    void showCard() {
        int secs = Drivers.boxSecs(c);
        showBox(secs > 0 ? secs : DriverStart.NEW_BOX_SECS, false);
    }

    /** Main thread. secs = how long it waits before closing by itself. atStart = it stands in
     *  for the driver notice, so closing it leaves the short "Driving: name" bar behind. */
    void showBox(final int secs, final boolean atStart) {
        if (!Drivers.two(c) || !QuickButton.allowed(c)) return;
        removeCard();
        removeChip();
        final int cur = Drivers.current(c);
        final String who = Drivers.name(c, cur);
        final FrameLayout scrim = new FrameLayout(c);
        scrim.setBackgroundColor(0x610A0A0B);
        final Runnable close = () -> {
            removeCard();
            if (atStart) noticeChip(false);
        };
        scrim.setOnClickListener(v -> close.run());

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(MainActivity.CARD);
        bg.setCornerRadius(dp(24));
        panel.setBackground(bg);
        panel.setClipToOutline(true);
        panel.setElevation(dp(16));
        panel.setClickable(true);   // a tap on the box itself isn't a tap outside it

        LinearLayout in = new LinearLayout(c);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setPadding(dp(24), dp(20), dp(24), 0);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(c, Words.t("drv_box_title"), 36, MainActivity.TEXT, false);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setIncludeFontPadding(false);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        DriverScreen.Icon x = new DriverScreen.Icon(c, DriverScreen.Icon.X, MainActivity.TEXT);
        GradientDrawable xb = new GradientDrawable();
        xb.setShape(GradientDrawable.OVAL);
        xb.setColor(MainActivity.RAISED);
        x.setBackground(xb);
        x.setClickable(true);
        x.setContentDescription(Words.f("drv_box_close_spoken", who));
        x.setOnClickListener(v -> close.run());
        head.addView(x, new LinearLayout.LayoutParams(dp(64), dp(64)));
        in.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tiles = new LinearLayout(c);
        for (int n = 1; n <= 2; n++) {
            final int nn = n;
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (n == 2) tp.leftMargin = dp(16);
            tiles.addView(boxTile(n, n == cur, () -> {
                if (DriverStart.tap(nn, cur) == DriverStart.SWITCH) {
                    removeCard();
                    onPick.pick(nn);   // the service says what the switch did on the bar
                } else {
                    close.run();
                }
            }), tp);
        }
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(16);
        in.addView(tiles, tl);

        final TextView foot = text(c, "", 18, MainActivity.SUB, false);
        foot.setSingleLine(true);
        foot.setFontFeatureSettings("tnum");
        foot.setPadding(dp(2), dp(16), dp(2), dp(16));
        in.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(in, new LinearLayout.LayoutParams(-1, -2));

        // the time left: a bar along the bottom edge that runs out
        FrameLayout track = new FrameLayout(c);
        track.setBackgroundColor(0xFF2A2B2F);
        final View bar = new View(c);
        bar.setBackgroundColor(MainActivity.TEXT);
        track.addView(bar, new FrameLayout.LayoutParams(-1, -1));
        panel.addView(track, new LinearLayout.LayoutParams(-1, dp(6)));

        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(Math.min(dp(BOX_DP), dm.widthPixels - dp(32)), -2,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        pl.topMargin = QuickButton.topStrip(c) + dp(BOX_TOP_DP);
        scrim.addView(panel, pl);
        card = scrim;
        boxClose = close;

        WindowManager.LayoutParams clp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        clp.gravity = Gravity.TOP | Gravity.START;
        try {
            wm.addView(scrim, clp);
        } catch (RuntimeException e) {
            Log.w(NagService.TAG, "driver box: cannot show: " + e);
            card = null;
            boxClose = null;
            if (atStart) noticeChip(true);   // the driver is still told who's driving
            return;
        }
        Log.w(NagService.TAG, "driver box shown (" + (atStart ? "car start" : "driver button") + ", " + secs + " s)");
        panel.setAlpha(0f);
        panel.setTranslationY(-dp(10));
        panel.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator(2f));
        // The bar and the seconds both go by the clock, ten looks a second while the box is up
        // (no animation of its own, so the screen checks can stop the clock where they like).
        bar.setPivotX(0f);
        final long shownAt = android.os.SystemClock.elapsedRealtime();
        boxTick = new Runnable() {
            private int said = -1;

            @Override
            public void run() {
                if (card != scrim) return;
                long now = android.os.SystemClock.elapsedRealtime();
                int left = DriverStart.secsLeft(shownAt, now, secs);
                if (left <= 0) {
                    close.run();
                    return;
                }
                bar.setScaleX(DriverStart.barLeft(shownAt, now, secs));
                if (left != said) {
                    said = left;
                    SpannableStringBuilder line = new SpannableStringBuilder();
                    addAround(line, DriverStart.stays(who, left), who, MainActivity.SUB, MainActivity.TEXT);
                    foot.setText(line);
                }
                scrim.postDelayed(this, 100);
            }
        };
        boxTick.run();
    }

    private Runnable boxTick;
    /** What the box's close button does, while a box is up. */
    private Runnable boxClose;

    /** The box as it's showing (its dimmed surround, the box inside it), or null. For the screen checks. */
    View boxView() {
        return card;
    }

    /** The bar as it's showing, or null. For the screen checks. */
    View chipView() {
        return chip;
    }

    boolean buttonShowing() {
        return button != null;
    }

    /** The driver button as it's showing, or null. For the screen checks. */
    View buttonView() {
        return button;
    }

    boolean chipShowing() {
        return chip != null;
    }

    /** One driver in the box: who, whether they're driving, and what switching to them brings. */
    private View boxTile(final int n, boolean current, final Runnable tap) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(MainActivity.RAISED);
        bg.setCornerRadius(dp(18));
        if (current) bg.setStroke(dp(3), MainActivity.TEXT);
        t.setBackground(bg);
        t.setPadding(dp(22), dp(20), dp(22), dp(20));
        StringBuilder said = new StringBuilder(current ? Words.f("drv_tile_spoken_now", Drivers.name(c, n)) : Drivers.name(c, n));

        LinearLayout who = new LinearLayout(c);
        who.setGravity(Gravity.CENTER_VERTICAL);
        who.addView(avatar(c, n, 24, current), new LinearLayout.LayoutParams(dp(60), dp(60)));
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(16), 0, 0, 0);
        TextView name = text(c, Drivers.name(c, n), 28, MainActivity.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        words.addView(name);
        TextView state = text(c, DriverStart.state(current), 16, current ? MainActivity.TEXT : MainActivity.SUB, false);
        state.setPadding(0, dp(4), 0, 0);
        words.addView(state);
        who.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        t.addView(who, new LinearLayout.LayoutParams(-1, -2));
        if (!current) said.append(", ").append(DriverStart.state(false));

        // what switching to them brings: only what was really kept for them
        Flow what = new Flow(c, dp(18), dp(8));
        String seat = DriverStart.seat(Trips.CAR.seatMemory, Drivers.seatSaved(c, n), n);
        if (seat != null) what.addView(part(new DriverScreen.Icon(c, DriverScreen.Icon.SEAT, MainActivity.SUB), dp(20), seat));
        int raw = Drivers.ambientColour(c, n);
        String light = DriverStart.light(Drivers.ambientSync(c), raw);
        if (light != null) {
            View dot = new View(c);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(CabinLight.argb(raw));
            dot.setBackground(d);
            what.addView(part(dot, dp(16), light));
        }
        String temp = DriverStart.temp(Drivers.tempSync(c), Drivers.temp(c, n));
        if (temp != null) what.addView(part(new DriverScreen.Icon(c, DriverScreen.Icon.TEMP, MainActivity.SUB), dp(20), temp));
        if (what.getChildCount() > 0) {
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2);
            wl.topMargin = dp(14);
            t.addView(what, wl);
            for (String w : new String[]{seat, light, temp}) if (w != null) said.append(", ").append(w);
        }

        String safety = DriverStart.safety(current, Drivers.safetyOff(c, n));
        if (!safety.isEmpty()) {
            // a warning sign beside the orange words, so it doesn't rest on colour alone
            LinearLayout warn = new LinearLayout(c);
            warn.addView(new DriverScreen.Icon(c, DriverScreen.Icon.WARN, MainActivity.ACCENT_TEXT), new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView w = text(c, safety, 17, MainActivity.ACCENT_TEXT, false);
            w.setPadding(dp(10), 0, 0, 0);
            warn.addView(w, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
            sl.topMargin = dp(14);
            t.addView(warn, sl);
            said.append(", ").append(safety);
        }
        t.setClickable(true);
        t.setContentDescription(said);
        t.setOnClickListener(v -> tap.run());
        return t;
    }

    /** A small picture and a few words, side by side. */
    private View part(View icon, int size, String words) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(icon, new LinearLayout.LayoutParams(size, size));
        TextView t = text(c, words, 17, MainActivity.SUB, false);
        t.setSingleLine(true);
        t.setPadding(dp(8), 0, 0, 0);
        r.addView(t);
        return r;
    }

    /** Children left to right, on to a new row when the next one doesn't fit. */
    static final class Flow extends android.view.ViewGroup {
        private final int gapX, gapY;

        Flow(Context c, int gapX, int gapY) {
            super(c);
            this.gapX = gapX;
            this.gapY = gapY;
        }

        /** Places the children in a width of max; returns the height used. lay = also lay them out. */
        private int place(int max, boolean lay) {
            int x = 0, y = 0, row = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += row + gapY;
                    row = 0;
                }
                if (lay) v.layout(x, y, x + w, y + h);
                x += w + gapX;
                row = Math.max(row, h);
            }
            return y + row;
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            boolean free = MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED;
            int max = free ? Integer.MAX_VALUE : MeasureSpec.getSize(wSpec);
            int widest = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                v.measure(free ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED) : MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                widest = Math.max(widest, v.getMeasuredWidth());
            }
            setMeasuredDimension(free ? widest : max, resolveSize(place(max, false), hSpec));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            place(r - l, true);
        }
    }

    private void removeCard() {
        if (card == null) return;
        if (boxTick != null) card.removeCallbacks(boxTick);
        boxTick = null;
        boxClose = null;
        try {
            wm.removeView(card);
        } catch (RuntimeException ignored) {
        }
        card = null;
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

    /** A round badge with the driver's initials. */
    static TextView avatar(Context c, int n, float sp) {
        return avatar(c, n, sp, false);
    }

    /** lit = white with dark letters: who's driving, in the box. */
    static TextView avatar(Context c, int n, float sp, boolean lit) {
        String ini = Drivers.initials(c, n);
        TextView t = text(c, ini, ini.length() > 1 ? sp * 0.72f : sp, lit ? MainActivity.BG : 0xFFFFFFFF, false);
        t.setTypeface(Typeface.create(lit ? "sans-serif-medium" : "sans-serif-light", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(lit ? MainActivity.TEXT : Drivers.colour(c, n));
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
        int secs = Drivers.boxSecs(c);
        switch (DriverKeys.atStart(secs > 0, QuickButton.allowed(c), !off.isEmpty())) {
            case DriverKeys.START_NOTIFICATION:
                // No overlay permission: nothing can float, but the driver must still be told.
                safetyNotification(Words.f("drv_driving", Drivers.name(c, n)), DriverKeys.safetyLine(off, Words.t("drv_safety_kept_off")));
                return;
            case DriverKeys.START_NOTHING:
                return;
            case DriverKeys.START_BOX:
                showBox(secs, true);   // #38: one tap on a tile switches; #66: how long it waits
                return;
            default:
                noticeChip(true);
        }
    }

    /** "Driving: Jaso" on the bar, with every safety system they keep off named (orange and
     *  longer then: docs/adr/0002). change = the bar opens the box. After the box has closed
     *  it's the bar without Change. */
    private void noticeChip(boolean change) {
        int n = Drivers.current(c);
        List<String> off = Drivers.safetyOff(c, n);
        SpannableStringBuilder s = new SpannableStringBuilder();
        addAround(s, Words.f("drv_driving", Drivers.name(c, n)), Drivers.name(c, n), MainActivity.SUB, MainActivity.TEXT);
        if (!off.isEmpty()) add(s, "  \u00B7  " + DriverKeys.safetyLine(off, Words.t("drv_safety_kept_off")), MainActivity.ACCENT_TEXT, false);
        showChip(n, s, change ? Words.t("drv_change") : null, change ? this::showCard : null, !off.isEmpty(),
                !off.isEmpty() ? NOTICE_SAFETY_MS : change ? NOTICE_MS : AFTER_BOX_MS);
    }

    /** The bar or the Who's driving box is up: a warning waits its turn. */
    boolean busy() {
        return chip != null || card != null;
    }

    static final long RACK_MS = 20_000;

    /** #49: the bike rack mode kept on across starts, said at every start in orange, with a tap
     *  that switches it off. Without the overlay permission, a notification. */
    void rackNotice(String words, String action, Runnable off) {
        if (!QuickButton.allowed(c)) {
            safetyNotification(Words.t("rack_title"), words);
            return;
        }
        SpannableStringBuilder s = new SpannableStringBuilder();
        add(s, words, MainActivity.ACCENT_TEXT, false);
        showChip(-1, s, action, off, true, RACK_MS);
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
        if (!QuickButton.allowed(c) || (n >= 0 && !Drivers.two(c))) return;   // n < 0: no driver (the bike rack warning)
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
        if (n >= 0) row.addView(avatar(c, n, 21), new LinearLayout.LayoutParams(dp(44), dp(44)));
        else row.setPadding(dp(26), 0, dp(26), 0);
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
        chipRack = n < 0;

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
                            if (card != null) closeBox();
                            v.setAlpha(0.6f);
                        } else {
                            swiped = true;
                        }
                    }
                    if (dragging) {
                        lp.x = startX + Math.round(e.getRawX() - downX);
                        lp.y = DriverKeys.floatY(startY + Math.round(e.getRawY() - downY), v.getHeight(),
                                QuickButton.floorY(c), QuickButton.topStrip(c));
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
