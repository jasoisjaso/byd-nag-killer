package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;

/**
 * Live on the dash (#53, test). The car's dash shows display 1 ("HDMI Screen", 1920x720): BYD's
 * own dash map is a full-screen Presentation window there. A window of ours added on top of it
 * shows on the dash in place of the map (found 17 Dec 2026, parked). Only the middle band shows:
 * full width, y about 150 to 600; BYD's own speed sits over the top middle, and its range, time
 * and warnings stay on top around it. So this draws no speed of its own: a power arc under BYD's
 * speed (regen orange to the left, drive to the right in the mode colour), the drive mode and
 * regen level, range at your driving and battery on the left, this drive on the right.
 *
 * Sends nothing to the dash or the car: it only adds and removes a window. Owned by NagService
 * (main thread), so it stays up when the Live page is closed.
 */
final class LiveDash {
    static final int DISPLAY = 1;
    private static final int TYPE_PRESENTATION = 2037, TYPE_OVERLAY = 2038;

    private final Context app;
    private WindowManager wm;
    private Face face;
    String how = "";

    LiveDash(Context app) {
        this.app = app.getApplicationContext();
    }

    boolean showing() {
        return face != null;
    }

    /** Puts the window up on the dash display. Main thread. False if there's no way in. */
    boolean show() {
        if (face != null) return true;
        Display d = app.getSystemService(DisplayManager.class).getDisplay(DISPLAY);
        if (d == null) {
            Log.w(DmsClient.TAG, "dash: no display " + DISPLAY);
            return false;
        }
        // 1: a window context for a presentation window (no permission needed); 2: the same
        // without one; 3: an app overlay ("draw over other apps").
        for (int way = 1; way <= 3; way++) {
            try {
                Context c;
                int type;
                if (way == 1) {
                    c = app.createDisplayContext(d).createWindowContext(TYPE_PRESENTATION, null);
                    type = TYPE_PRESENTATION;
                } else if (way == 2) {
                    c = app.createDisplayContext(d);
                    type = TYPE_PRESENTATION;
                } else {
                    if (!android.provider.Settings.canDrawOverlays(app)) continue;
                    c = app.createDisplayContext(d);
                    type = TYPE_OVERLAY;
                }
                WindowManager w = c.getSystemService(WindowManager.class);
                Face f = new Face(c);
                w.addView(f, params(type));
                wm = w;
                face = f;
                how = (way == 1 ? "window context " : way == 2 ? "display context " : "overlay ") + type;
                Log.w(DmsClient.TAG, "dash: up on display " + DISPLAY + " via " + how);
                return true;
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "dash: way " + way + " failed: " + t);
            }
        }
        return false;
    }

    private static WindowManager.LayoutParams params(int type) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1920, 720, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        lp.x = 0;
        lp.y = 0;
        lp.setTitle("NagKillerDash");
        return lp;
    }

    /** Takes it down; BYD's map is underneath. Main thread. */
    void hide() {
        if (face == null) return;
        try {
            wm.removeViewImmediate(face);
            Log.w(DmsClient.TAG, "dash: down");
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "dash: remove failed: " + t);
        }
        face = null;
        wm = null;
    }

    void update(Data d) {
        if (face != null) face.set(d);
    }

    /** What the dash shows, read by the service. NaN / -1 / MIN_VALUE = the car didn't give it. */
    static final class Data {
        boolean ok;
        float power = Float.NaN, peakOut, peakIn;
        int mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE, soc = -1, real = -1, back = -1;
        float per100 = Float.NaN;
        double outKwh, inKwh;
    }

    /** The picture. Drawn in the dash display's own pixels (1920x720), scaled if it differs. */
    static final class Face extends View {
        private static final float CX = 960, CY = 170, R = 360, HALF = 75, STEP = 2.5f, GAP = 0.7f;
        private static final int BLOCKS = 30;
        private static final int DIM = 0xFF24262B, DIM_NEG = 0xFF2E241C, RED = 0xFFFF3B30, BLACK = 0xFF000000;
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF(CX - R, CY - R, CX + R, CY + R);
        private final RectF outer = new RectF(CX - R - 22, CY - R - 22, CX + R + 22, CY + R + 22);
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private Data d = new Data();
        private float shown;                 // eased power
        private int lastMode = Integer.MIN_VALUE, lastRegen = Integer.MIN_VALUE;
        private long sweepAt = -1;
        private int sweepColor;

        Face(Context c) {
            super(c);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(26);
            arc.setStrokeCap(Paint.Cap.BUTT);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(46);
            glow.setStrokeCap(Paint.Cap.BUTT);
            setBackgroundColor(BLACK);
        }

        void set(Data n) {
            if (n.mode != Integer.MIN_VALUE && lastMode != Integer.MIN_VALUE && n.mode != lastMode) {
                sweepAt = SystemClock.uptimeMillis();
                sweepColor = Live.modeColor(n.mode);
            } else if (n.regen != Integer.MIN_VALUE && lastRegen != Integer.MIN_VALUE && n.regen != lastRegen) {
                sweepAt = SystemClock.uptimeMillis();
                sweepColor = MainActivity.ACCENT;
            }
            if (n.mode != Integer.MIN_VALUE) lastMode = n.mode;
            if (n.regen != Integer.MIN_VALUE) lastRegen = n.regen;
            d = n;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = getWidth() / 1920f;
            c.save();
            c.scale(s, s);
            Data v = d;
            int mc = Live.modeKey(v.mode) == null ? MainActivity.TEXT : Live.modeColor(v.mode);
            boolean anim = false;

            // ---- the arc: zero at the bottom, drive to the right, regen to the left
            float target = Float.isNaN(v.power) ? 0 : v.power;
            shown += (target - shown) * 0.35f;
            if (Math.abs(target - shown) > 0.3f) anim = true; else shown = target;
            float driveMax = Math.max(v.peakOut, shown) > 245 ? 400 : 250, regenMax = 100;
            int litR = shown > 0.5f ? Math.min(BLOCKS, Math.round(shown / driveMax * BLOCKS + 0.49f)) : 0;
            int litL = shown < -0.5f ? Math.min(BLOCKS, Math.round(-shown / regenMax * BLOCKS + 0.49f)) : 0;
            int redFrom = Math.round(BLOCKS * 0.85f);
            for (int k = 0; k < BLOCKS; k++) {
                // right: from 90 deg (bottom) towards 15 deg
                float start = 90 - (k + 1) * STEP + GAP / 2;
                boolean on = k < litR;
                arc.setColor(on ? (k >= redFrom ? RED : mc) : DIM);
                arc.setAlpha(on ? (k == litR - 1 ? 255 : 200) : 255);
                c.drawArc(oval, start, STEP - GAP, false, arc);
                if (on && k == litR - 1) {
                    glow.setColor(k >= redFrom ? RED : mc);
                    glow.setAlpha(60);
                    c.drawArc(oval, start, STEP - GAP, false, glow);
                }
                // left: from 90 deg towards 165 deg
                float ls = 90 + k * STEP + GAP / 2;
                boolean lon = k < litL;
                arc.setColor(lon ? MainActivity.ACCENT : DIM_NEG);
                arc.setAlpha(lon ? (k == litL - 1 ? 255 : 210) : 255);
                c.drawArc(oval, ls, STEP - GAP, false, arc);
                if (lon && k == litL - 1) {
                    glow.setColor(MainActivity.ACCENT);
                    glow.setAlpha(70);
                    c.drawArc(oval, ls, STEP - GAP, false, glow);
                }
            }
            // zero mark and this drive's peaks, just outside the arc
            fill.setColor(MainActivity.TEXT);
            c.drawRect(CX - 2, CY + R + 16, CX + 2, CY + R + 34, fill);
            arc.setStrokeWidth(6);
            if (v.peakOut > 1) {
                arc.setColor(MainActivity.TEXT);
                arc.setAlpha(150);
                float a = 90 - Math.min(1f, v.peakOut / driveMax) * BLOCKS * STEP;
                c.drawArc(outer, a - 0.6f, 1.2f, false, arc);
            }
            if (v.peakIn > 1) {
                arc.setColor(MainActivity.ACCENT);
                arc.setAlpha(200);
                float a = 90 + Math.min(1f, v.peakIn / regenMax) * BLOCKS * STEP;
                c.drawArc(outer, a - 0.6f, 1.2f, false, arc);
            }
            arc.setStrokeWidth(26);
            arc.setAlpha(255);

            // a mode or regen change: one bright sweep round the arc, left to right
            if (sweepAt >= 0) {
                float t = (SystemClock.uptimeMillis() - sweepAt) / 700f;
                if (t >= 1) {
                    sweepAt = -1;
                } else {
                    anim = true;
                    float pos = 165 - t * 150;       // 165 deg (left end) to 15 deg (right end)
                    glow.setColor(sweepColor);
                    glow.setAlpha(Math.round(200 * (1 - t)));
                    c.drawArc(oval, pos - 6, 12, false, glow);
                }
            }

            // ---- the middle: mode and regen, then the power figure
            String mk = Live.modeKey(v.mode), rk = Live.regenKey(v.regen);
            String mode = mk == null ? "" : Words.t(mk).toUpperCase();
            String regen = rk == null ? "" : (Words.t("live_regen") + " " + Words.t(rk)).toUpperCase();
            boolean high = v.regen == 3;
            small.setTypeface(medium);
            small.setTextSize(30);
            small.setLetterSpacing(0.14f);
            small.setTextAlign(Paint.Align.LEFT);
            String dot = mode.isEmpty() || regen.isEmpty() ? "" : "   ·   ";
            float wm = small.measureText(mode), wd = small.measureText(dot), wr = small.measureText(regen);
            float x = CX - (wm + wd + wr) / 2;
            float my = 300;
            if (sweepAt >= 0) {
                float t = (SystemClock.uptimeMillis() - sweepAt) / 700f;
                small.setAlpha(Math.round(255 * Math.min(1f, 0.3f + t)));
            }
            small.setColor(mc);
            c.drawText(mode, x, my, small);
            small.setColor(MainActivity.SUB);
            c.drawText(dot, x + wm, my, small);
            small.setColor(high ? MainActivity.ACCENT_TEXT : MainActivity.SUB);
            c.drawText(regen, x + wm + wd, my, small);
            small.setAlpha(255);

            boolean rg = !Float.isNaN(v.power) && v.power < -0.5f;
            String num = !v.ok || Float.isNaN(v.power) ? "–" : String.valueOf(Math.round(Math.abs(shown)));
            big.setTypeface(light);
            big.setTextSize(124);
            big.setTextAlign(Paint.Align.CENTER);
            big.setColor(rg ? MainActivity.ACCENT_TEXT : MainActivity.TEXT);
            c.drawText(num, CX, 440, big);
            float nw = big.measureText(num);
            small.setTextSize(32);
            small.setLetterSpacing(0);
            small.setColor(MainActivity.SUB);
            small.setTypeface(Typeface.DEFAULT);
            c.drawText("kW", CX + nw / 2 + 12, 440, small);
            label(c, Words.t(rg ? "live_regen" : "live_power"), CX, 486, Paint.Align.CENTER,
                    rg ? MainActivity.ACCENT_TEXT : MainActivity.SUB);

            // ---- left: range at your driving, battery
            float lx = 110;
            label(c, Words.t("live_your_range"), lx, 300, Paint.Align.LEFT, MainActivity.SUB);
            figure(c, v.real >= 0 ? "~" + v.real : "–", "km", lx, 392, 92, Paint.Align.LEFT, MainActivity.TEXT);
            // battery is on BYD's own dash already (bottom); recent use instead
            label(c, Words.t("live_recent"), lx, 458, Paint.Align.LEFT, MainActivity.SUB);
            figure(c, Live.consumptionOk(v.per100) ? String.format(java.util.Locale.US, "%.1f", v.per100) : "–",
                    "kWh/100", lx, 524, 58, Paint.Align.LEFT, MainActivity.TEXT);

            // ---- right: this drive
            float rx = 1810, lab = 1400;
            label(c, Words.t("live_tab_drive"), rx, 300, Paint.Align.RIGHT, MainActivity.SUB);
            boolean some = v.outKwh >= 0.005 || v.inKwh >= 0.005;
            row(c, Words.t("live_used"), some ? kwh(v.outKwh) : "–", "kWh", lab, rx, 380, mc);
            row(c, Words.t("live_recovered"), some ? kwh(v.inKwh) : "–", "kWh", lab, rx, 452, MainActivity.ACCENT_TEXT);
            row(c, Words.t("live_back"), v.back >= 0 ? String.valueOf(v.back) : "–", "%", lab, rx, 524, MainActivity.TEXT);

            c.restore();
            if (anim) postInvalidateOnAnimation();
        }

        private void label(Canvas c, String s, float x, float y, Paint.Align a, int color) {
            small.setTypeface(medium);
            small.setTextSize(22);
            small.setLetterSpacing(0.12f);
            small.setTextAlign(a);
            small.setColor(color);
            c.drawText(s.toUpperCase(), x, y, small);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.LEFT);
        }

        /** A number with its unit after it, starting at x (LEFT) or ending at x (RIGHT). */
        private void figure(Canvas c, String num, String unit, float x, float y, float size, Paint.Align a, int color) {
            big.setTypeface(light);
            big.setTextSize(size);
            big.setTextAlign(Paint.Align.LEFT);
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(Math.max(24, size * 0.34f));
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.LEFT);
            float nw = big.measureText(num), uw = small.measureText(unit), gap = 10;
            float start = a == Paint.Align.RIGHT ? x - nw - gap - uw : x;
            big.setColor("–".equals(num) ? MainActivity.SUB : color);
            c.drawText(num, start, y, big);
            small.setColor(MainActivity.SUB);
            c.drawText(unit, start + nw + gap, y, small);
        }

        private void row(Canvas c, String label, String num, String unit, float lx, float rx, float y, int color) {
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(26);
            small.setTextAlign(Paint.Align.LEFT);
            small.setColor(MainActivity.SUB);
            c.drawText(label, lx, y - 4, small);
            figure(c, num, unit, rx, y, 52, Paint.Align.RIGHT, color);
        }

        private static String kwh(double v) {
            return String.format(java.util.Locale.US, v < 10 ? "%.2f" : "%.1f", v);
        }
    }
}
