package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The mini window (#53, pama84-spec's ask): the key figures in one small card over whatever is
 * on the screen (maps, CarPlay, music). Driving: power, this drive's kWh/100 km, the range at
 * your driving and the battery. Plugged in: charging power, battery, time to full and range
 * added an hour. Read-only. Hold and drag to move it; a tap opens the Live page. Owned by
 * NagService (main thread), like LiveDash; it needs "display over other apps", which the
 * installer already gives the quick button.
 */
final class LiveMini {
    static final String KEY_X = "live_mini_x", KEY_Y = "live_mini_y";
    /** How solid the card's background is, 20..100 (%). The figures stay fully solid. */
    static final String KEY_SOLID = "live_mini_solid";
    static final int SOLID_MIN = 20, SOLID_DEFAULT = 80;
    /** A second tap within this is the same tap (each one used to open Live again). */
    private static final long TAP_GAP_MS = 2_500;
    private long openedAt = -TAP_GAP_MS;
    private GradientDrawable bg;
    private int solid = -1;
    private static final String NONE = "–";
    private static final long HOLD_MS = 400;

    private final Context c;
    private final WindowManager wm;
    LinearLayout card;   // package: the screen check measures it
    private WindowManager.LayoutParams lp;
    TextView head, headUnit, headLabel;
    final TextView[] num = new TextView[3], label = new TextView[3];
    /** Why the last show() failed, null when it worked. */
    volatile String why;

    /** Main thread. */
    LiveMini(Context c) {
        this.c = c.getApplicationContext();
        wm = this.c.getSystemService(WindowManager.class);
    }

    boolean showing() {
        return card != null;
    }

    /** What the card shows. NaN / -1 = the car didn't give it. */
    static final class Data {
        boolean charging, ps;
        float kw = Float.NaN, chargeKw = Float.NaN, per100 = Float.NaN;
        int soc = -1, real = -1, rest = -1, perHour = -1;
    }

    /** Main thread. False when the window was refused (no overlay permission). */
    boolean show() {
        if (card != null) return true;
        if (!android.provider.Settings.canDrawOverlays(c)) {
            why = "no overlay permission";
            return false;
        }
        build();
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        android.content.SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        lp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        // The card's real size (about 430 x 110 dp), so a place saved with the screen on its side
        // isn't mostly off the edge when it comes up with the screen upright.
        card.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        lp.x = Math.max(0, Math.min(p.getInt(KEY_X, Math.round(24 * dm.density)), dm.widthPixels - card.getMeasuredWidth()));
        lp.y = DriverKeys.floatY(p.getInt(KEY_Y, (int) (dm.heightPixels * 0.62f)), card.getMeasuredHeight(), dm.heightPixels,
                QuickButton.topStrip(c));
        lp.setTitle("NagKillerMini");
        try {
            wm.addView(card, lp);
            why = null;
            return true;
        } catch (RuntimeException e) {
            why = "window refused (" + e.getClass().getSimpleName() + ")";
            card = null;
            return false;
        }
    }

    /** Main thread. */
    void hide() {
        if (card == null) return;
        try {
            wm.removeViewImmediate(card);
        } catch (RuntimeException ignored) {
        }
        card = null;
    }

    /** Main thread. */
    void update(Data d) {
        if (card == null) return;
        keepOnScreen();
        int sv = Math.max(SOLID_MIN, Math.min(100, c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_SOLID, SOLID_DEFAULT)));
        if (sv != solid) {
            solid = sv;
            bg.setColor(Live.miniBg(sv));
            bg.setStroke(dp(1), sv < 50 ? 0x55FFFFFF : 0x33FFFFFF);
        }
        String psWord = Words.t("live_ps_unit");
        if (d.charging) {
            head.setText(Float.isNaN(d.chargeKw) ? NONE : String.format(java.util.Locale.US, "%.1f", d.chargeKw));
            head.setTextColor(MainActivity.ACCENT_TEXT);
            headUnit.setText("kW");
            headLabel.setText(Words.t("live_charging"));
            set(0, d.soc >= 0 ? d.soc + " %" : NONE, Words.t("live_battery"));
            set(1, d.rest >= 0 ? (d.rest / 60) + ":" + String.format(java.util.Locale.US, "%02d", d.rest % 60) : NONE,
                    Words.t("live_to_full"));
            set(2, d.perHour >= 0 ? "+" + d.perHour + " km" : NONE, Words.t("live_per_hour"));
        } else {
            boolean rg = !Float.isNaN(d.kw) && d.kw < -0.5f;
            head.setText(Float.isNaN(d.kw) ? NONE : String.valueOf(Math.round(Math.abs(Live.power(d.kw, d.ps)))));
            head.setTextColor(rg ? MainActivity.ACCENT_TEXT : MainActivity.TEXT);
            headUnit.setText(Live.powerUnit(d.ps, psWord));
            headLabel.setText(Words.t(rg ? "live_regen" : "live_power"));
            set(0, Live.consumptionOk(d.per100) ? String.format(java.util.Locale.US, "%.1f", d.per100) : NONE,
                    "kWh/100 · " + Words.t("live_tab_drive"));
            set(1, d.real >= 0 ? "~" + d.real + " km" : NONE, Words.t("live_your_range"));
            set(2, d.soc >= 0 ? d.soc + " %" : NONE, Words.t("live_battery"));
        }
    }

    /** The screen was turned while the card was up: pull it back inside the new edges (it sat
     *  wholly off the side after a turn to upright). The saved place is left as it is. */
    private void keepOnScreen() {
        int w = card.getWidth(), ht = card.getHeight();
        if (w == 0 || ht == 0) return;   // not laid out yet
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int x = Math.max(0, Math.min(lp.x, dm.widthPixels - w));
        int y = DriverKeys.floatY(lp.y, ht, dm.heightPixels, QuickButton.topStrip(c));
        if (x == lp.x && y == lp.y) return;
        lp.x = x;
        lp.y = y;
        try {
            wm.updateViewLayout(card, lp);
        } catch (RuntimeException ignored) {
        }
    }

    private void set(int i, String n, String l) {
        num[i].setText(n);
        num[i].setTextColor(NONE.equals(n) ? MainActivity.SUB : MainActivity.TEXT);
        label[i].setText(l);
    }

    private void build() {
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(12), dp(18), dp(14));
        bg = new GradientDrawable();
        solid = -1;
        bg.setColor(Live.miniBg(SOLID_DEFAULT));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), 0x33FFFFFF);
        card.setBackground(bg);

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.BOTTOM);
        head = text(NONE, 40, MainActivity.TEXT);
        head.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        head.setIncludeFontPadding(false);
        top.addView(head);
        headUnit = text("kW", 15, MainActivity.SUB);
        headUnit.setPadding(dp(6), 0, dp(14), dp(4));
        top.addView(headUnit);
        headLabel = text("", 14, MainActivity.SUB);
        headLabel.setPadding(0, 0, 0, dp(5));
        top.addView(headLabel);
        card.addView(top);

        LinearLayout row = new LinearLayout(c);
        row.setPadding(0, dp(8), 0, 0);
        for (int i = 0; i < 3; i++) {
            LinearLayout cell = new LinearLayout(c);
            cell.setOrientation(LinearLayout.VERTICAL);
            num[i] = text(NONE, 22, MainActivity.TEXT);
            num[i].setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            num[i].setSingleLine(true);
            cell.addView(num[i]);
            num[i].setEllipsize(null);
            label[i] = text("", 12, MainActivity.SUB);
            label[i].setSingleLine(true);
            label[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(label[i]);
            // Fixed widths: the card keeps its size as the figures change, and "100 %" or
            // "~485 km" always fit (a card sized to its first figures cut the % off, #53).
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(i == 0 ? 128 : 112), -2);
            if (i < 2) cl.rightMargin = dp(22);   // clear air between the figures (#53)
            row.addView(cell, cl);
        }
        card.addView(row);
        card.setOnTouchListener(new Drag());
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /**
     * Opens Live. Android holds back an app starting a screen from the background for 5 s after
     * the driver last pressed Home ("app switch" protection), which is why the first version
     * took so long to open (#53). The car's shell isn't held back, so the app asks it through
     * the debugging connection it already uses for Open at start: the main screen with
     * "live", which opens the Live page on top of itself. Without debugging, the same is asked
     * the normal way (and may wait those 5 s). One tap = one Live page.
     */
    private void open() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - openedAt < TAP_GAP_MS) return;
        openedAt = now;
        new Thread(() -> {
            AdbLocal a = null;
            try {
                a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 1500,
                        false, 0, () -> { });
                String out = a.shell("am start --user 0 --display 0 -n au.jaso.naglab/.MainActivity --ez live true 2>&1");
                if (out != null && !out.contains("Error")) return;
            } catch (Throwable t) {
                android.util.Log.w(DmsClient.TAG, "mini window: open through debugging failed: " + t);
            } finally {
                if (a != null) {
                    try {
                        a.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            try {
                c.startActivity(new Intent(c, MainActivity.class).putExtra("live", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
            }
        }, "naglab-mini-open").start();
    }

    /** Same feel as the quick button: tap opens Live, hold then move drags, a quick swipe that
     *  starts on the card does nothing. */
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
                            v.setAlpha(0.7f);
                        } else {
                            swiped = true;
                        }
                    }
                    if (dragging) {
                        DisplayMetrics dm = c.getResources().getDisplayMetrics();
                        lp.x = Math.max(0, Math.min(startX + Math.round(e.getRawX() - downX), dm.widthPixels - v.getWidth()));
                        lp.y = DriverKeys.floatY(startY + Math.round(e.getRawY() - downY), v.getHeight(),
                                dm.heightPixels, QuickButton.topStrip(c));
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
                        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                                .putInt(KEY_X, lp.x).putInt(KEY_Y, lp.y).apply();
                    } else if (!swiped) {
                        open();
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
