package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/**
 * The mini window (#53, pama84-spec's ask): the key figures in one small card over whatever is
 * on the screen (maps, CarPlay, music). Read-only. Hold and drag to move it; a tap opens the
 * Live page. Owned by NagService (main thread), like LiveDash; it needs "display over other
 * apps", which the installer already gives the quick button.
 *
 * 19 Dec rebuild (owner: "should look like a Taycan / Audi / Mercedes, like our dash"):
 * one drawn card in the dash's own language instead of a column of text boxes. A thin power
 * meter like the dash's bar layout (regen left of zero, drive right, a lit tip) under one large
 * figure; battery as a small gauge; range and this drive's use in quiet type. Figures stay
 * white during regen, only the meter takes the regen colour (pama84-spec, 18 Dec: the colour
 * change was distracting). Smaller than before (328 x 118 dp, was about 430 x 110; "a lot of
 * empty space on the right", same day). Fixed size and drawn by hand, so a changing figure never
 * makes the window lay itself out again. The meter eases like the dash's needle.
 *
 * Driving: power, battery, range at your driving, this drive's kWh/100 km, drive mode.
 * Plugged in: charging power, battery (the meter becomes the battery filling), time to full,
 * range at your driving.
 */
final class LiveMini {
    static final String KEY_X = "live_mini_x", KEY_Y = "live_mini_y";
    /** How solid the card's background is, 20..100 (%). The figures stay fully solid. */
    static final String KEY_SOLID = "live_mini_solid";
    static final int SOLID_MIN = 20, SOLID_DEFAULT = 80;
    /** The card's size, dp. */
    static final int W_DP = 328, H_DP = 118;
    /** A second tap within this is the same tap (each one used to open Live again). */
    private static final long TAP_GAP_MS = 2_500;
    private long openedAt = -TAP_GAP_MS;
    private static final String NONE = "–";
    private static final long HOLD_MS = 400;

    private final Context c;
    private final WindowManager wm;
    /** The card (package: the screen check draws it). */
    Face card;
    private WindowManager.LayoutParams lp;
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
        boolean charging, ps, awd;
        float kw = Float.NaN, chargeKw = Float.NaN, per100 = Float.NaN;
        int soc = -1, real = -1, rest = -1, perHour = -1, mode = Integer.MIN_VALUE;
        /** Battery preheating (Preheat.NONE / WARMING / READY), the dash's sign (#53, pama84). */
        int preheat = Preheat.NONE;
        DashStyle style = DashStyle.DEFAULT;
    }

    /** Main thread. False when the window was refused (no overlay permission). */
    boolean show() {
        if (card != null) return true;
        if (!android.provider.Settings.canDrawOverlays(c)) {
            why = "no overlay permission";
            return false;
        }
        card = new Face(c);
        card.setOnTouchListener(new Drag());
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        android.content.SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        int w = dp(W_DP), h = dp(H_DP);
        lp = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,   // see HomeCards
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        // A place saved with the screen on its side isn't mostly off the edge when it comes up
        // with the screen upright.
        lp.x = Math.max(0, Math.min(p.getInt(KEY_X, Math.round(24 * dm.density)), dm.widthPixels - w));
        lp.y = DriverKeys.floatY(p.getInt(KEY_Y, (int) (dm.heightPixels * 0.62f)), h, QuickButton.floorY(c),
                QuickButton.topStrip(c));
        lp.setTitle("NagKillerMini");
        try {
            wm.addView(card, lp);
            card.setAlpha(0f);
            card.animate().alpha(1f).setDuration(220).start();   // in, not a pop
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
        card.set(d, sv);
    }

    /** The screen was turned while the card was up: pull it back inside the new edges (it sat
     *  wholly off the side after a turn to upright). The saved place is left as it is. */
    private void keepOnScreen() {
        int w = card.getWidth(), ht = card.getHeight();
        if (w == 0 || ht == 0) return;   // not laid out yet
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int x = Math.max(0, Math.min(lp.x, dm.widthPixels - w));
        int y = DriverKeys.floatY(lp.y, ht, QuickButton.floorY(c), QuickButton.topStrip(c));
        if (x == lp.x && y == lp.y) return;
        lp.x = x;
        lp.y = y;
        try {
            wm.updateViewLayout(card, lp);
        } catch (RuntimeException ignored) {
        }
    }

    private int dp(float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** The card, drawn in dp. */
    static final class Face extends View {
        private final float dn;
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private Data d = new Data();
        private int solid = SOLID_DEFAULT;
        private float shown;
        private long drawnAt = -1;
        /** Texts that didn't fit their place in the last frame, for the screen check. */
        final java.util.List<String> over = new java.util.ArrayList<>();
        private static final float EASE_MS = 160;

        Face(Context c) {
            super(c);
            dn = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
        }

        void set(Data n, int solidPct) {
            d = n;
            solid = solidPct;
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.round(W_DP * dn), Math.round(H_DP * dn));
        }

        private float p(float v) {
            return v * dn;
        }

        @Override
        protected void onDraw(Canvas c) {
            over.clear();
            Data v = d;
            DashStyle st = v.style == null ? DashStyle.DEFAULT : v.style;
            float W = getWidth(), pad = p(18), in0 = pad, in1 = W - pad;
            // the card: dark glass, a hairline edge
            r.set(p(0.5f), p(0.5f), W - p(0.5f), getHeight() - p(0.5f));
            fill.setColor(Live.miniBg(solid));
            c.drawRoundRect(r, p(22), p(22), fill);
            line.setStrokeWidth(Math.max(1, p(1)));
            line.setColor(solid < 50 ? 0x55FFFFFF : 0x2EFFFFFF);
            c.drawRoundRect(r, p(22), p(22), line);

            int mc = st.drive(false, Live.modeKey(v.mode) == null ? MainActivity.TEXT : Live.modeColor(v.mode));
            int rc = DashStyle.regenColour(st.regen, false, MainActivity.ACCENT);

            // eased, as on the dash
            float target = v.charging ? (Float.isNaN(v.chargeKw) ? 0 : v.chargeKw) : (Float.isNaN(v.kw) ? 0 : v.kw);
            long now = SystemClock.uptimeMillis();
            long dt = drawnAt < 0 ? 1000 : Math.max(16, Math.min(100, now - drawnAt));
            drawnAt = now;
            shown += (target - shown) * (1f - (float) Math.exp(-dt / EASE_MS));
            boolean anim = Math.abs(target - shown) > 0.3f;
            if (!anim) shown = target;

            // ---- top line: what the big figure is (small caps), battery gauge on the right
            boolean rg = !v.charging && !Float.isNaN(v.kw) && v.kw < -0.5f;
            String what = Words.t(v.charging ? "live_charging" : rg ? "live_regen" : "live_power").toUpperCase();
            float whatW = caps(c, what, in0, p(26), Paint.Align.LEFT, MainActivity.SUB);
            float bl = battery(c, v.soc, in1, p(14), v.charging ? MainActivity.ACCENT_TEXT : 0);
            if (v.preheat != Preheat.NONE) {
                // the dash's preheat sign, left of the battery: amber while warming, pale when done
                PreheatChip.sign(c, line, fill, bl - p(16), p(20.5f), p(11), v.preheat,
                        PreheatChip.breath(SystemClock.uptimeMillis()));
                line.setStyle(Paint.Style.STROKE);
                fill.setStyle(Paint.Style.FILL);
                line.setStrokeCap(Paint.Cap.ROUND);
                fit("preheat beside " + what, whatW + p(8), bl - p(28) - in0);
            }

            // ---- the big figure
            String num, unit;
            if (v.charging) {
                num = Float.isNaN(v.chargeKw) ? NONE : String.format(java.util.Locale.US, "%.1f", Math.abs(shown));
                unit = "kW";
            } else {
                num = Float.isNaN(v.kw) ? NONE : Live.powerFigure(shown, v.ps);
                unit = Live.powerUnit(v.ps, Words.t("live_ps_unit"));
            }
            big.setTypeface(light);
            big.setTextSize(p(40));
            big.setTextAlign(Paint.Align.LEFT);
            big.setColor(NONE.equals(num) ? MainActivity.SUB : MainActivity.TEXT);
            float base = p(70);
            c.drawText(num, in0 - p(2), base, big);
            float nw = big.measureText(num);
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(p(14));
            small.setTextAlign(Paint.Align.LEFT);
            small.setColor(MainActivity.SUB);
            c.drawText(unit, in0 + nw + p(5), base, small);
            fit("power " + num + " " + unit, nw + p(5) + small.measureText(unit), (in1 - in0) * 0.55f);

            // range at your driving, charging too (#53, pama84 19 Dec: not the km added an hour)
            String rv = v.real >= 0 ? "~" + v.real : NONE;
            String ru = "km";
            rightFigure(c, rv, ru, in1, base, (in1 - in0) * 0.42f);

            // ---- the meter
            float my = p(86);
            line.setStrokeWidth(p(3));
            line.setColor(0x33FFFFFF);
            c.drawLine(in0, my, in1, my, line);
            if (v.charging) {
                float at = v.soc >= 0 ? Math.min(1f, v.soc / 100f) : 0;
                if (at > 0) {
                    line.setStrokeWidth(p(5));
                    line.setColor(MainActivity.ACCENT_TEXT);
                    c.drawLine(in0, my, in0 + (in1 - in0) * at, my, line);
                    tip(c, in0 + (in1 - in0) * at, my, MainActivity.ACCENT_TEXT);
                }
            } else {
                float dMax = Live.driveDialMax(v.awd, shown, 0), rMax = Live.regenDialMax(v.ps);
                float x0 = in0 + (in1 - in0) * DashStyle.BAR_ZERO;
                float x = in0 + (in1 - in0) * DashStyle.barAt(shown, dMax, rMax);
                if (Math.abs(x - x0) > p(1)) {
                    int col = x > x0 ? mc : rc;
                    line.setStrokeWidth(p(5));
                    line.setColor(col);
                    c.drawLine(Math.min(x, x0), my, Math.max(x, x0), my, line);
                    tip(c, x, my, col);
                }
                line.setStrokeCap(Paint.Cap.BUTT);
                line.setStrokeWidth(p(1.5f));
                line.setColor(MainActivity.TEXT);
                c.drawLine(x0, my - p(5), x0, my + p(5), line);   // zero
                line.setStrokeCap(Paint.Cap.ROUND);
            }

            // ---- bottom line: this drive's use (or time to full), and the drive mode
            float by = p(106);
            if (v.charging) {
                String t = v.rest >= 0 ? (v.rest / 60) + ":" + String.format(java.util.Locale.US, "%02d", v.rest % 60) : NONE;
                pair(c, t, Words.t("live_to_full").toLowerCase(), in0, by, (in1 - in0) * 0.6f);
            } else {
                String u = Live.consumptionOk(v.per100) ? String.format(java.util.Locale.US, "%.1f", v.per100) : NONE;
                pair(c, u, "kWh/100", in0, by, (in1 - in0) * 0.6f);
                String mk = Live.modeKey(v.mode);
                if (mk != null) caps(c, Words.t(mk).toUpperCase(), in1, by, Paint.Align.RIGHT, mc);
            }
            if (anim) postInvalidateOnAnimation();
        }

        private void fit(String what, float need, float room) {
            if (need > room + 0.5f) over.add(what + " needs " + Math.round(need) + " px, has " + Math.round(room));
        }

        private float caps(Canvas c, String s, float x, float y, Paint.Align a, int color) {
            small.setTypeface(medium);
            small.setTextSize(p(11));
            small.setLetterSpacing(0.14f);
            small.setTextAlign(a);
            small.setColor(color);
            c.drawText(s, x, y, small);
            float w = small.measureText(s);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.LEFT);
            return w;
        }

        /** A figure with its unit, ending at x. */
        private void rightFigure(Canvas c, String num, String unit, float x, float y, float room) {
            big.setTypeface(light);
            big.setTextSize(p(22));
            big.setTextAlign(Paint.Align.LEFT);
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(p(13));
            small.setTextAlign(Paint.Align.LEFT);
            float uw = small.measureText(unit), nw = big.measureText(num);
            big.setColor(NONE.equals(num) ? MainActivity.SUB : MainActivity.TEXT);
            c.drawText(num, x - uw - p(4) - nw, y, big);
            small.setColor(MainActivity.SUB);
            c.drawText(unit, x - uw, y, small);
            fit("right " + num + " " + unit, nw + p(4) + uw, room);
        }

        /** A small figure and its unit, starting at x. */
        private void pair(Canvas c, String num, String unit, float x, float y, float room) {
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(p(15));
            small.setTextAlign(Paint.Align.LEFT);
            small.setColor(NONE.equals(num) ? MainActivity.SUB : MainActivity.TEXT);
            c.drawText(num, x, y, small);
            float nw = small.measureText(num);
            small.setTextSize(p(12));
            small.setColor(MainActivity.SUB);
            c.drawText(unit, x + nw + p(5), y, small);
            fit("bottom " + num + " " + unit, nw + p(5) + small.measureText(unit), room);
        }

        /** A battery as a small gauge with its % to the left, right edge at x. charge != 0: its
         *  colour. Returns where the % text starts. */
        private float battery(Canvas c, int soc, float x, float top, int charge) {
            float w = p(26), h = p(13), nub = p(2.5f);
            float bx = x - nub - w;
            r.set(bx, top, bx + w, top + h);
            line.setStrokeCap(Paint.Cap.BUTT);
            line.setStrokeWidth(Math.max(1, p(1.2f)));
            line.setColor(0x99FFFFFF);
            c.drawRoundRect(r, p(3), p(3), line);
            fill.setColor(0x99FFFFFF);
            c.drawRect(bx + w, top + h * 0.3f, bx + w + nub, top + h * 0.7f, fill);
            if (soc >= 0) {
                int col = charge != 0 ? charge : Live.socColor(soc, MainActivity.TEXT);
                fill.setColor(col);
                float gi = p(2);
                r.set(bx + gi, top + gi, bx + gi + (w - 2 * gi) * Math.min(1f, soc / 100f), top + h - gi);
                c.drawRoundRect(r, p(1.5f), p(1.5f), fill);
            }
            line.setStrokeCap(Paint.Cap.ROUND);
            String t = soc >= 0 ? soc + " %" : NONE;
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(p(15));
            small.setTextAlign(Paint.Align.RIGHT);
            small.setColor(soc >= 0 ? (charge != 0 ? MainActivity.TEXT : Live.socColor(soc, MainActivity.TEXT)) : MainActivity.SUB);
            c.drawText(t, bx - p(7), top + h - p(1), small);
            float left = bx - p(7) - small.measureText(t);
            small.setTextAlign(Paint.Align.LEFT);
            return left;
        }

        /** The lit end of the meter: a soft dot and a white bar across. */
        private void tip(Canvas c, float x, float y, int color) {
            fill.setColor((color & 0x00FFFFFF) | 0x55000000);
            c.drawCircle(x, y, p(7), fill);
            line.setStrokeCap(Paint.Cap.BUTT);
            line.setStrokeWidth(p(2));
            line.setColor(0xFFFFFFFF);
            c.drawLine(x, y - p(6), x, y + p(6), line);
            line.setStrokeCap(Paint.Cap.ROUND);
        }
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
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                NagService.touchedOutside();
                return false;
            }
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
