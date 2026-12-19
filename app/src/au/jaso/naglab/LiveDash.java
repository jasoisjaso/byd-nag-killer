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
 * Day and night: the dash is light by day and dark at night, and the picture goes with it.
 * Night is the picture on black, as it has always been; day is the same picture on the grey of
 * BYD's own day map (Live.DashLook). Which of the two: Live.dashDay, from Android's own night
 * setting, looked at every time the figures are updated (four times a second).
 *
 * Sends nothing to the dash or the car: it only adds and removes a window. Owned by NagService
 * (main thread), so it stays up when the Live page is closed.
 */
final class LiveDash {
    static final int DISPLAY = 1;
    private static final int TYPE_PRESENTATION = 2037, TYPE_OVERLAY = 2038;

    private final Context app;
    private final DisplayManager displays;
    private WindowManager wm;
    private volatile Face face;
    /** The kind of window that is up ("overlay 2038"), for the tester line. */
    volatile String how = "";
    /** What the last try to put the window up ran into, null when nothing has. */
    volatile String why;
    private boolean overlay;
    /** The colours the picture that is up has: day, or night. */
    private boolean day;

    /** When the dash display itself goes away, Android drops every window on it and doesn't
     *  tell the app that owned one (its own Presentation class watches for this too). Without
     *  this the app would go on believing its picture is up, and never put it back. */
    private final DisplayManager.DisplayListener gone = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int id) {
        }

        @Override
        public void onDisplayChanged(int id) {
        }

        @Override
        public void onDisplayRemoved(int id) {
            if (id != DISPLAY || face == null) return;
            Log.w(DmsClient.TAG, "dash: the dash display went away, and the picture with it");
            hide();
        }
    };

    /** Main thread. */
    LiveDash(Context app) {
        this.app = app.getApplicationContext();
        displays = this.app.getSystemService(DisplayManager.class);
        displays.registerDisplayListener(gone, new android.os.Handler(android.os.Looper.getMainLooper()));
    }

    /** For good (the service is going). Main thread. */
    void close() {
        hide();
        displays.unregisterDisplayListener(gone);
    }

    boolean showing() {
        return face != null;
    }

    /** The kind of window that is up, null when none is. Any thread. */
    String up() {
        return face == null ? null : how;
    }

    /** Up as an app overlay: nothing of BYD's on the dash display can come over it. */
    boolean overlay() {
        return face != null && overlay;
    }

    /** Up, and in its day colours. Main thread. */
    boolean day() {
        return face != null && day;
    }

    /** What the car says right now. Android keeps an app's own configuration current whether
     *  or not it has a screen open, so this needs nothing registered. */
    private boolean carDay() {
        return Live.dashDay(app.getResources().getConfiguration().uiMode);
    }

    /** Puts the window up on the dash display. Main thread. False if there's no way in. */
    boolean show() {
        if (face != null) return true;
        Display d = displays.getDisplay(DISPLAY);
        if (d == null) {
            Log.w(DmsClient.TAG, "dash: no display " + DISPLAY);
            why = "no dash display";
            return false;
        }
        Throwable last = null;
        for (int way : Live.dashWays(android.provider.Settings.canDrawOverlays(app))) {
            try {
                Context c;
                int type;
                if (way == Live.DASH_WINDOW) {          // a window context for a presentation window
                    c = app.createDisplayContext(d).createWindowContext(TYPE_PRESENTATION, null);
                    type = TYPE_PRESENTATION;
                } else if (way == Live.DASH_DISPLAY) {  // the same without one
                    c = app.createDisplayContext(d);
                    type = TYPE_PRESENTATION;
                } else {                                // an app overlay ("display over other apps")
                    c = app.createDisplayContext(d);
                    type = TYPE_OVERLAY;
                }
                WindowManager w = c.getSystemService(WindowManager.class);
                boolean dayNow = carDay();
                Face f = new Face(c);
                f.look(dayNow);
                w.addView(f, params(type));
                wm = w;
                how = (way == Live.DASH_WINDOW ? "window context " : way == Live.DASH_DISPLAY ? "display context " : "overlay ") + type;
                overlay = way == Live.DASH_OVERLAY;
                day = dayNow;
                face = f;
                why = null;
                Log.w(DmsClient.TAG, "dash: up on display " + DISPLAY + " via " + how + (day ? ", day colours" : ", night colours"));
                return true;
            } catch (Throwable t) {
                last = t;
                Log.w(DmsClient.TAG, "dash: way " + way + " failed: " + t);
            }
        }
        why = "window refused" + (last == null ? "" : " (" + last.getClass().getSimpleName() + ")");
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

    /** New figures, and the car's day or night as of now. Main thread. */
    void update(Data d) {
        Face f = face;
        if (f == null) return;
        boolean now = carDay();
        if (now != day) {
            day = now;
            Log.w(DmsClient.TAG, "dash: " + (day ? "day" : "night") + " colours");
            f.look(day);
        }
        f.set(d);
    }

    /** What the dash shows, read by the service. NaN / -1 / MIN_VALUE = the car didn't give it. */
    static final class Data {
        boolean ok;
        /** All-wheel drive (Live.awd): the power arc then runs to 400 kW from the start. */
        boolean awd;
        float power = Float.NaN, peakOut, peakIn;
        /** Power figures in PS (Live.KEY_PS), as on the Live page. */
        boolean ps;
        int mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE, soc = -1, real = -1, back = -1;
        float per100 = Float.NaN;
        double km;
        double outKwh, inKwh;
        /** The owner's layout, colours and side panels (DashStyle). */
        DashStyle style = DashStyle.DEFAULT;
    }

    /** The picture. Drawn in the dash display's own pixels (1920x720), scaled if it differs. */
    static final class Face extends View {
        private static final float CX = 960, CY = 170, R = 360, HALF = 75, STEP = 2.5f, GAP = 0.7f;
        private static final int BLOCKS = 30;
        private static final int DIM = 0xFF24262B, DIM_NEG = 0xFF2E241C, DIM_NEG_HIGH = 0xFF4A3220;
        /** In sweepMode: the light that runs along the track is for a regen change, not a mode. */
        private static final int REGEN = -1;
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF(CX - R, CY - R, CX + R, CY + R);
        private final RectF outer = new RectF(CX - R - 22, CY - R - 22, CX + R + 22, CY + R + 22);
        private final RectF inner = new RectF(CX - R + 26, CY - R + 26, CX + R - 26, CY + R - 26);
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private Live.DashLook look = Live.DashLook.NIGHT;
        private Data d = new Data();
        private float shown;                 // eased power
        private long drawnAt = -1;           // uptimeMillis of the last frame, for the easing
        /** Frames drawn while moving, and how many came late (over SLOW_MS after the one before):
         *  how smoothly the head unit draws it, for the car report. */
        static volatile int frames, slow;
        static volatile long worstMs;
        private static final long SLOW_MS = 34;
        /** The needle follows the car's reading with this time constant: readings come every 250 ms,
         *  so it keeps moving between them instead of jumping there and waiting (it used to close
         *  35% of the gap every frame, about 100 ms, then sit still). */
        private static final float EASE_MS = 160;
        /** The parts that only change with the colours, the units or the scale, drawn once. */
        private android.graphics.Bitmap still;
        private String stillKey;
        private final java.util.HashMap<Integer, android.graphics.RadialGradient> glows = new java.util.HashMap<>();
        private final android.graphics.Matrix at = new android.graphics.Matrix();
        private int lastMode = Integer.MIN_VALUE, lastRegen = Integer.MIN_VALUE;
        private long sweepAt = -1;
        private int sweepMode;               // the drive mode it is for, or REGEN

        Face(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.BUTT);
            bar.setStyle(Paint.Style.STROKE);
            bar.setStrokeWidth(14);
            bar.setStrokeCap(Paint.Cap.BUTT);
            halo.setStyle(Paint.Style.STROKE);
            halo.setStrokeWidth(30);
            halo.setMaskFilter(new android.graphics.BlurMaskFilter(16, android.graphics.BlurMaskFilter.Blur.NORMAL));
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(26);
            arc.setStrokeCap(Paint.Cap.BUTT);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(46);
            glow.setStrokeCap(Paint.Cap.BUTT);
        }

        /** Day or night colours. The whole picture is drawn from them, ground included. */
        void look(boolean day) {
            Live.DashLook n = Live.dashLook(day);
            if (n == look) return;
            look = n;
            invalidate();
        }

        void set(Data n) {
            if (n.mode != Integer.MIN_VALUE && lastMode != Integer.MIN_VALUE && n.mode != lastMode) {
                sweepAt = SystemClock.uptimeMillis();
                sweepMode = n.mode;
            } else if (n.regen != Integer.MIN_VALUE && lastRegen != Integer.MIN_VALUE && n.regen != lastRegen) {
                sweepAt = SystemClock.uptimeMillis();
                sweepMode = REGEN;
            }
            if (n.mode != Integer.MIN_VALUE) lastMode = n.mode;
            if (n.regen != Integer.MIN_VALUE) lastRegen = n.regen;
            d = n;
            invalidate();
        }

        // ---- the bar layout (DashStyle.BAR): a straight power meter like the Taycan's, zero a
        // third of the way along, regen to the left, drive to the right, one large figure over it.
        private static final float BX0 = 580, BX1 = 1340, BY = 500;

        private static float barX(float at) {
            return BX0 + (BX1 - BX0) * at;
        }

        @Override
        protected void onDraw(Canvas c) {
            Live.DashLook k = look;
            c.drawColor(k.bg);
            float s = getWidth() / 1920f;
            c.save();
            c.scale(s, s);
            Data v = d;
            DashStyle st = v.style == null ? DashStyle.DEFAULT : v.style;
            int mc = st.drive(k.day, Live.modeKey(v.mode) == null ? k.text : k.mode(v.mode));
            int rc = DashStyle.regenColour(st.regen, k.day, k.accent);
            int rcText = st.regen == DashStyle.R_ORANGE ? k.accentText : rc;
            boolean anim = false;

            float target = Float.isNaN(v.power) ? 0 : v.power;
            long nowMs = SystemClock.uptimeMillis();
            long dt = drawnAt < 0 ? 16 : Math.max(16, Math.min(100, nowMs - drawnAt));
            if (drawnAt >= 0 && Math.abs(target - shown) > 0.3f) {
                frames++;
                long gap = nowMs - drawnAt;
                if (gap > SLOW_MS && gap < 1000) {
                    slow++;
                    if (gap > worstMs) worstMs = gap;
                }
            }
            drawnAt = nowMs;
            shown += (target - shown) * (1f - (float) Math.exp(-dt / EASE_MS));
            if (Math.abs(target - shown) > 0.3f) anim = true; else shown = target;
            float driveMax = Live.driveDialMax(v.awd, shown, v.peakOut), regenMax = Live.regenDialMax(v.ps);
            float f = v.ps ? (float) Live.PS_PER_KW : 1f;   // kW -> the unit shown
            float redAt = driveMax * 0.85f;

            // the track, graduations and figures: from the picture drawn once
            String key = System.identityHashCode(k) + ":" + driveMax + "/" + regenMax + "/" + v.ps + "/" + st.key();
            if (still == null || !key.equals(stillKey)) {
                if (still == null) still = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888);
                still.eraseColor(0);
                Canvas sc = new Canvas(still);
                if (st.layout == DashStyle.BAR) drawStillBar(sc, k, driveMax, regenMax, f, redAt, rc);
                else drawStill(sc, k, driveMax, regenMax, f, redAt, st, rc);
                stillKey = key;
            }
            c.drawBitmap(still, 0, 0, null);

            if (st.layout == DashStyle.BAR) anim |= drawBar(c, k, v, driveMax, regenMax, redAt, mc, rc);
            else anim |= drawArc(c, k, v, driveMax, regenMax, redAt, mc, rc);

            // ---- the drive mode, and the power figure
            String mk = Live.modeKey(v.mode);
            String mode = mk == null ? "" : Words.t(mk).toUpperCase();
            boolean barL = st.layout == DashStyle.BAR;
            small.setTypeface(medium);
            small.setTextSize(barL ? 36 : 46);
            small.setLetterSpacing(0.22f);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(mc);
            if (sweepAt >= 0) {
                float t = (SystemClock.uptimeMillis() - sweepAt) / 700f;
                small.setAlpha(Math.round(255 * Math.min(1f, 0.25f + t)));
            }
            c.drawText(mode, CX, barL ? 312 : 336, small);
            small.setAlpha(255);
            small.setLetterSpacing(0);

            boolean rg = !Float.isNaN(v.power) && v.power < -0.5f;
            String num = !v.ok || Float.isNaN(v.power) ? "–" : String.valueOf(Math.round(Math.abs(shown * f)));
            big.setTypeface(light);
            big.setTextSize(barL ? 124 : 76);
            big.setTextAlign(Paint.Align.CENTER);
            big.setColor(rg ? rcText : k.text);
            float ny = barL ? 448 : 438;
            c.drawText(num, CX, ny, big);
            float nw = big.measureText(num);
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(barL ? 30 : 26);
            small.setTextAlign(Paint.Align.LEFT);
            small.setColor(rg ? rcText : k.sub);
            c.drawText(Live.powerUnit(v.ps, Words.t("live_ps_unit")), CX + nw / 2 + 12, ny, small);

            // ---- the side panels, as picked
            tile(c, st.left, 110, Paint.Align.LEFT, v, k, mc, rcText, f);
            tile(c, st.right, 1810, Paint.Align.RIGHT, v, k, mc, rcText, f);

            c.restore();
            if (anim) postInvalidateOnAnimation();
        }

        /** The arc's moving parts. True while something is still moving. */
        private boolean drawArc(Canvas c, Live.DashLook k, Data v, float driveMax, float regenMax, float redAt, int mc, int rc) {
            boolean anim = false;
            float aOut = shown > 0 ? Math.min(1f, shown / driveMax) * HALF : 0;
            float aIn = shown < 0 ? Math.min(1f, -shown / regenMax) * HALF : 0;
            int driveCol = shown >= redAt ? k.red : mc;
            if (aOut > 0.2f) {
                bar.setShader(new android.graphics.SweepGradient(CX, CY,
                        new int[]{driveCol, alpha(driveCol, 40)}, new float[]{(90 - aOut) / 360f, 90 / 360f}));
                c.drawArc(oval, 90 - aOut, aOut, false, bar);
                bar.setShader(null);
                tip(c, 90 - aOut, driveCol);
            }
            if (aIn > 0.2f) {
                bar.setShader(new android.graphics.SweepGradient(CX, CY,
                        new int[]{alpha(rc, 40), rc}, new float[]{90 / 360f, (90 + aIn) / 360f}));
                c.drawArc(oval, 90, aIn, false, bar);
                bar.setShader(null);
                tip(c, 90 + aIn, rc);
            }
            // regen High: the regen side of the track carries a tint
            if (v.regen == 3) {
                line.setStrokeWidth(3);
                line.setColor(rc == k.accent ? k.regenHigh : alpha(rc, 110));
                c.drawArc(oval, 90, HALF, false, line);
            }
            // zero: a short notch across the track, in the colour of the figures
            radial(c, 90, R - 16, R + 16, 3, k.text, 255);
            // this drive's peaks: a small dot just outside the track
            if (v.peakOut > 1) dot(c, 90 - Math.min(1f, v.peakOut / driveMax) * HALF, R + 14, 5,
                    v.peakOut >= redAt ? k.red : k.text);
            if (v.peakIn > 1) dot(c, 90 + Math.min(1f, v.peakIn / regenMax) * HALF, R + 14, 5, rc);
            // a mode or regen change: a soft light runs along the track once, left to right
            if (sweepAt >= 0) {
                float t = (SystemClock.uptimeMillis() - sweepAt) / 900f;
                if (t >= 1) {
                    sweepAt = -1;
                } else {
                    anim = true;
                    int sweepColor = sweepColour(k, rc);
                    float e = 1 - (1 - t) * (1 - t);                // ease out
                    float pos = 90 + HALF - e * HALF * 2;
                    halo.setColor(sweepColor);
                    halo.setAlpha(Math.round(170 * (1 - t)));
                    c.drawArc(oval, pos - 5, 10, false, halo);
                    line.setStrokeWidth(5);
                    line.setColor(alpha(sweepColor, Math.round(255 * (1 - t))));
                    c.drawArc(oval, pos - 3, 6, false, line);
                }
            }
            return anim;
        }

        private int sweepColour(Live.DashLook k, int rc) {
            if (sweepMode == REGEN) return rc;
            DashStyle st = d.style == null ? DashStyle.DEFAULT : d.style;
            return st.drive(k.day, Live.modeKey(sweepMode) == null ? k.text : k.mode(sweepMode));
        }

        /** The bar's moving parts. True while something is still moving. */
        private boolean drawBar(Canvas c, Live.DashLook k, Data v, float driveMax, float regenMax, float redAt, int mc, int rc) {
            boolean anim = false;
            float x0 = barX(DashStyle.BAR_ZERO), x = barX(DashStyle.barAt(shown, driveMax, regenMax));
            int driveCol = shown >= redAt ? k.red : mc;
            bar.setStrokeWidth(12);
            if (x - x0 > 1) {
                bar.setColor(alpha(driveCol, 255));
                c.drawLine(x0, BY, x, BY, bar);
                barTip(c, x, driveCol);
            } else if (x0 - x > 1) {
                bar.setColor(rc);
                c.drawLine(x, BY, x0, BY, bar);
                barTip(c, x, rc);
            }
            bar.setStrokeWidth(14);
            if (v.regen == 3) {
                line.setStrokeWidth(4);
                line.setColor(rc == k.accent ? k.regenHigh : alpha(rc, 110));
                c.drawLine(BX0, BY, x0, BY, line);
            }
            if (v.peakOut > 1) {
                fill.setColor(v.peakOut >= redAt ? k.red : k.text);
                c.drawCircle(barX(DashStyle.barAt(v.peakOut, driveMax, regenMax)), BY - 22, 5, fill);
            }
            if (v.peakIn > 1) {
                fill.setColor(rc);
                c.drawCircle(barX(DashStyle.barAt(-v.peakIn, driveMax, regenMax)), BY - 22, 5, fill);
            }
            if (sweepAt >= 0) {
                float t = (SystemClock.uptimeMillis() - sweepAt) / 900f;
                if (t >= 1) {
                    sweepAt = -1;
                } else {
                    anim = true;
                    int col = sweepColour(k, rc);
                    float e = 1 - (1 - t) * (1 - t);
                    float px = BX0 + (BX1 - BX0) * e;
                    halo.setColor(col);
                    halo.setAlpha(Math.round(170 * (1 - t)));
                    c.drawLine(px - 30, BY, px + 30, BY, halo);
                    line.setStrokeWidth(6);
                    line.setColor(alpha(col, Math.round(255 * (1 - t))));
                    c.drawLine(px - 16, BY, px + 16, BY, line);
                }
            }
            return anim;
        }

        /** The lit marker at the end of the bar's fill. */
        private void barTip(Canvas c, float x, int color) {
            glowAt(c, x, BY, color);
            line.setStrokeWidth(4);
            line.setColor(look.marker);
            c.drawLine(x, BY - 16, x, BY + 16, line);
        }

        /** The bar's track, graduations and figures, drawn once. */
        private void drawStillBar(Canvas c, Live.DashLook k, float driveMax, float regenMax, float f, float redAt, int rc) {
            float x0 = barX(DashStyle.BAR_ZERO);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeWidth(4);
            line.setColor(k.track);
            c.drawLine(BX0, BY, BX1, BY, line);
            line.setColor(k.redZone);
            c.drawLine(barX(DashStyle.barAt(redAt, driveMax, regenMax)), BY, BX1, BY, line);
            line.setStrokeCap(Paint.Cap.BUTT);
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(19);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.CENTER);
            float uMax = driveMax * f, uRed = redAt * f, rMax = regenMax * f;
            for (int u = 25; u <= (int) uMax; u += 25) {
                boolean major = u % 50 == 0 && (uMax <= 300 || u % 100 == 0);
                float x = barX(DashStyle.barAt(u / f, driveMax, regenMax));
                int col = u >= uRed ? k.red : k.dim;
                line.setStrokeWidth(major ? 2.5f : 1.5f);
                line.setColor(col);
                c.drawLine(x, BY + 12, x, BY + (major ? 28 : 20), line);
                if (major) {
                    small.setColor(u >= uRed ? k.redFigure : k.sub);
                    c.drawText(String.valueOf(u), x, BY + 56, small);
                }
            }
            int rTick = rc == k.accent ? k.regenTick : alpha(rc, 150), rFig = rc == k.accent ? k.regenFigure : alpha(rc, 200);
            for (int u = 25; u <= Math.round(rMax); u += 25) {
                boolean major = u % 50 == 0;
                float x = barX(DashStyle.barAt(-u / f, driveMax, regenMax));
                line.setStrokeWidth(major ? 2.5f : 1.5f);
                line.setColor(rTick);
                c.drawLine(x, BY + 12, x, BY + (major ? 28 : 20), line);
                if (major) {
                    small.setColor(rFig);
                    c.drawText(String.valueOf(u), x, BY + 56, small);
                }
            }
            // zero
            line.setStrokeWidth(3);
            line.setColor(k.text);
            c.drawLine(x0, BY - 18, x0, BY + 18, line);
            small.setColor(k.sub);
            c.drawText("0", x0, BY + 56, small);
        }

        /** One side panel: a label, a headline figure, and a second line under it. */
        private void tile(Canvas c, int id, float x, Paint.Align a, Data v, Live.DashLook k, int mc, int rcText, float f) {
            if (id == DashStyle.T_NONE) return;
            boolean recentOk = Live.consumptionOk(v.per100);
            String unit = Live.powerUnit(v.ps, Words.t("live_ps_unit"));
            label(c, Words.t(DashStyle.tileWord(id)), x, 300, a, k.sub);
            switch (id) {
                case DashStyle.T_RANGE:
                    figure(c, v.real >= 0 ? "~" + v.real : "–", "km", x, 392, 92, a, k.text);
                    label(c, Words.t("live_recent"), x, 458, a, k.sub);
                    figure(c, recentOk ? one(v.per100) : "–", "kWh/100", x, 524, 58, a, k.text);
                    break;
                case DashStyle.T_BATTERY:
                    figure(c, v.soc >= 0 ? String.valueOf(v.soc) : "–", "%", x, 392, 92, a, mc);
                    label(c, Words.t("live_your_range"), x, 458, a, k.sub);
                    figure(c, v.real >= 0 ? "~" + v.real : "–", "km", x, 524, 58, a, k.text);
                    break;
                case DashStyle.T_TRIP:
                    figure(c, kmText(v.km), "km", x, 392, 92, a, k.text);
                    label(c, Words.t("live_back"), x, 458, a, k.sub);
                    figure(c, v.back >= 0 ? String.valueOf(v.back) : "–", "%", x, 524, 58, a, v.back >= 0 ? rcText : k.text);
                    break;
                case DashStyle.T_PEAK:
                    figure(c, v.peakOut > 1 ? String.valueOf(Math.round(v.peakOut * f)) : "–", unit, x, 392, 92, a, k.text);
                    label(c, Words.t("live_regen"), x, 458, a, k.sub);
                    figure(c, v.peakIn > 1 ? String.valueOf(Math.round(v.peakIn * f)) : "–", unit, x, 524, 58, a, rcText);
                    break;
                default: {   // T_DRIVE: this drive's kWh/100, against recent use, then distance and won back
                    float mine = Live.per100(v.km, v.outKwh, v.inKwh);
                    figure(c, mine >= 0 ? one(mine) : "–", "kWh/100", x, 392, 92, a, mc);
                    String vs;
                    int vsColor = k.sub;
                    if (mine < 0) {
                        vs = Words.t("live_dash_after1");
                    } else if (!recentOk) {
                        vs = "";
                    } else if (Math.abs(mine - v.per100) < 0.5f) {
                        vs = Words.t("live_dash_same");
                    } else if (mine < v.per100) {
                        vs = "▼ " + String.format(Words.t("live_dash_under"), one(v.per100 - mine));
                        vsColor = k.text;
                    } else {
                        vs = "▲ " + String.format(Words.t("live_dash_over"), one(mine - v.per100));
                    }
                    small.setTypeface(Typeface.DEFAULT);
                    small.setTextSize(26);
                    small.setLetterSpacing(0);
                    small.setTextAlign(a);
                    small.setColor(vsColor);
                    c.drawText(vs, x, 440, small);
                    small.setTextAlign(Paint.Align.LEFT);
                    // distance · won back, as one line
                    String km = kmText(v.km), back = v.back >= 0 ? v.back + " %" : "–";
                    String kmU = " km", backU = " " + Words.t("live_back").toLowerCase();
                    big.setTypeface(light);
                    big.setTextSize(58);
                    big.setTextAlign(Paint.Align.LEFT);
                    small.setTextSize(24);
                    float w = big.measureText(km) + small.measureText(kmU) + 36 + big.measureText(back) + small.measureText(backU);
                    float px = a == Paint.Align.RIGHT ? x - w : x;
                    big.setColor(k.text);
                    c.drawText(km, px, 524, big);
                    px += big.measureText(km);
                    small.setColor(k.sub);
                    c.drawText(kmU, px, 524, small);
                    px += small.measureText(kmU) + 36;
                    big.setColor(v.back >= 0 ? rcText : k.sub);
                    c.drawText(back, px, 524, big);
                    px += big.measureText(back);
                    c.drawText(backU, px, 524, small);
                }
            }
        }

        private static String kmText(double km) {
            return km < 10 ? String.format(java.util.Locale.US, "%.1f", km) : String.valueOf(Math.round(km));
        }

        /** Everything of the arc that doesn't move: drawn into a bitmap once per look, scale and style. */
        private void drawStill(Canvas c, Live.DashLook k, float driveMax, float regenMax, float f, float redAt,
                               DashStyle st, int rc) {
            // track: hairline, with a faint inner ring for depth
            line.setStrokeWidth(3);
            line.setColor(k.track);
            c.drawArc(oval, 90 - HALF, HALF * 2, false, line);
            line.setStrokeWidth(2);
            line.setColor(k.inner);
            c.drawArc(inner, 90 - HALF, HALF * 2, false, line);
            // red zone on the track, the last part of the drive side
            line.setStrokeWidth(3);
            line.setColor(k.redZone);
            c.drawArc(oval, 90 - HALF, HALF * (1 - redAt / driveMax), false, line);

            // graduations: every 25 kW, a longer one with its figure every 50
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(19);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.CENTER);
            // (in the unit shown: kW, or PS with its own round figures)
            float uMax = driveMax * f, uRed = redAt * f;
            for (int u = 0; u <= (int) uMax; u += 25) {
                boolean major = u % 50 == 0 && (uMax <= 300 || u % 100 == 0);
                float a = 90 - u / uMax * HALF;
                tick(c, a, major, u >= uRed ? k.red : k.dim);
                if (major) figureAt(c, a, String.valueOf(u), u >= uRed ? k.redFigure : k.sub);
            }
            int rTick = rc == k.accent ? k.regenTick : alpha(rc, 150), rFig = rc == k.accent ? k.regenFigure : alpha(rc, 200);
            float rMax = regenMax * f;
            for (int u = 25; u <= Math.round(rMax); u += 25) {
                boolean major = u % 50 == 0;
                float a = 90 + Math.min(1f, u / rMax) * HALF;
                tick(c, a, major, rTick);
                if (major) figureAt(c, a, String.valueOf(u), rFig);
            }
        }

        private static int alpha(int color, int a) {
            return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
        }

        private static float px(float deg, float r) {
            return CX + r * (float) Math.cos(Math.toRadians(deg));
        }

        private static float py(float deg, float r) {
            return CY + r * (float) Math.sin(Math.toRadians(deg));
        }

        /** A line across the dial at an angle, from radius r0 to r1. */
        private void radial(Canvas c, float deg, float r0, float r1, float w, int color, int a) {
            line.setStrokeWidth(w);
            line.setColor(alpha(color, a));
            c.drawLine(px(deg, r0), py(deg, r0), px(deg, r1), py(deg, r1), line);
        }

        private void tick(Canvas c, float deg, boolean major, int color) {
            radial(c, deg, R + 8, R + (major ? 24 : 16), major ? 2.5f : 1.5f, color, 255);
        }

        private void figureAt(Canvas c, float deg, String s, int color) {
            small.setColor(color);
            float r = R + 46;
            c.drawText(s, px(deg, r), py(deg, r) + 7, small);
        }

        private void dot(Canvas c, float deg, float r, float size, int color) {
            fill.setColor(color);
            c.drawCircle(px(deg, r), py(deg, r), size, fill);
        }

        /** The lit marker at the tip of the fill: a soft glow and a bar across the track (white
         *  on black, the colour of the figures by day). */
        private void tip(Canvas c, float deg, int color) {
            glowAt(c, px(deg, R), py(deg, R), color);
            radial(c, deg, R - 15, R + 15, 4, look.marker, 255);
        }

        /** A soft glow from a gradient made once per colour (a blur filter every frame was the
         *  costliest thing in the picture). */
        private void glowAt(Canvas c, float x, float y, int color) {
            int gc = alpha(color, look.glow);
            android.graphics.RadialGradient g = glows.get(gc);
            if (g == null) {
                g = new android.graphics.RadialGradient(0, 0, 36, new int[]{gc, alpha(gc, (gc >>> 24) / 2), 0},
                        new float[]{0f, 0.45f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                glows.put(gc, g);
            }
            at.setTranslate(x, y);
            g.setLocalMatrix(at);
            fill.setColor(0xFFFFFFFF);
            fill.setShader(g);
            c.drawCircle(x, y, 36, fill);
            fill.setShader(null);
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
            big.setColor("–".equals(num) ? look.sub : color);
            c.drawText(num, start, y, big);
            small.setColor(look.sub);
            c.drawText(unit, start + nw + gap, y, small);
        }

        private void row(Canvas c, String label, String num, String unit, float lx, float rx, float y, int color) {
            small.setTypeface(Typeface.DEFAULT);
            small.setTextSize(26);
            small.setTextAlign(Paint.Align.LEFT);
            small.setColor(look.sub);
            c.drawText(label, lx, y - 4, small);
            figure(c, num, unit, rx, y, 52, Paint.Align.RIGHT, color);
        }

        private static String one(float v) {
            return String.format(java.util.Locale.US, "%.1f", v);
        }

        private static String kwh(double v) {
            return String.format(java.util.Locale.US, v < 10 ? "%.2f" : "%.1f", v);
        }
    }
}
