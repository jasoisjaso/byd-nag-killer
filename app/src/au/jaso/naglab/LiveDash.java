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
    private static final int TYPE_PRESENTATION = 2037, TYPE_OVERLAY = 2038, TYPE_ACCESS = 2032;

    private final Context app;
    private final DisplayManager displays;
    private WindowManager wm;
    private volatile Face face;
    /** The kind of window that is up ("overlay 2038"), for the tester line. */
    volatile String how = "";
    /** What the last try to put the window up ran into, null when nothing has. */
    volatile String why;
    private boolean overlay;
    /** The accessibility service the window was asked of (null: none), and whether it took it.
     *  When that service goes, Android drops the window without a word. */
    private NagAccess askedOf;
    private boolean top;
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

    /** Up, and above a phone's map too. Main thread. */
    boolean top() {
        return face != null && top;
    }

    /** Was the window that is up asked of this service (null: of none)? Main thread. */
    boolean askedOf(NagAccess s) {
        return askedOf == s;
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

    /** Puts the window up on the dash display, under a phone's map. Main thread. */
    boolean show() {
        return show(null, false);
    }

    /** Puts the window up on the dash display. Main thread. False if there's no way in.
     *  access = put it above a phone's map with this service (null: no); topOnly = a phone's map
     *  has the dash, so any other kind of window would only sit unseen underneath it. */
    boolean show(NagAccess access, boolean topOnly) {
        if (face != null) return true;
        Display d = displays.getDisplay(DISPLAY);
        if (d == null) {
            Log.w(DmsClient.TAG, "dash: no display " + DISPLAY);
            why = "no dash display";
            return false;
        }
        Throwable last = null;
        int[] rest = topOnly ? new int[0] : Live.dashWays(android.provider.Settings.canDrawOverlays(app));
        int[] ways = rest;
        if (access != null) {
            ways = new int[rest.length + 1];
            ways[0] = Live.DASH_TOP;
            System.arraycopy(rest, 0, ways, 1, rest.length);
        }
        for (int way : ways) {
            try {
                Context c;
                int type;
                if (way == Live.DASH_WINDOW) {          // a window context for a presentation window
                    c = app.createDisplayContext(d).createWindowContext(TYPE_PRESENTATION, null);
                    type = TYPE_PRESENTATION;
                } else if (way == Live.DASH_DISPLAY) {  // the same without one
                    c = app.createDisplayContext(d);
                    type = TYPE_PRESENTATION;
                } else if (way == Live.DASH_TOP) {      // the service's own context carries the right to it
                    c = access.createDisplayContext(d);
                    type = TYPE_ACCESS;
                } else {                                // an app overlay ("display over other apps")
                    c = app.createDisplayContext(d);
                    type = TYPE_OVERLAY;
                }
                WindowManager w = c.getSystemService(WindowManager.class);
                boolean dayNow = carDay();
                Face f = new Face(c);
                f.look(dayNow);
                f.startLeft(rangeLeft);   // #90: a picture put back up between 15 and 20% keeps its side
                w.addView(f, params(type));
                wm = w;
                how = (way == Live.DASH_WINDOW ? "window context " : way == Live.DASH_DISPLAY ? "display context "
                        : way == Live.DASH_TOP ? "over phone maps " : "overlay ") + type;
                top = way == Live.DASH_TOP;
                overlay = top || way == Live.DASH_OVERLAY;
                askedOf = access;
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
        askedOf = null;
        top = false;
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
        rangeLeft = f.rangeLeft();
    }

    /** #90: where the range was last (left = low battery), for the next picture put up. */
    private boolean rangeLeft;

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
        /** The car's own lifetime average (kWh/100 km), and whether the dash compares this drive
         *  with it instead of recent use (#53, syonius: Live.KEY_DASH_LONG). */
        float life100 = Float.NaN;
        boolean longTerm;
        /** The app's own motor-only count for this drive (Live.drive). */
        double km;
        double outKwh, inKwh;
        /** The car's trip counter for this drive (NagService.tripNow, a copy): the figure the
         *  dash leads with when it's usable (#89, Live.driveUse). Null = motor only. */
        Trips.Trip trip;
        /** The owner's layout, colours and side panels (DashStyle). */
        DashStyle style = DashStyle.DEFAULT;
        /** Battery preheating (Preheat.NONE / WARMING / READY): shown in the hub (#69). */
        int preheat = Preheat.NONE;
        /** Now Playing media card in the right wing (#114). */
        boolean showMedia;
        String mediaTitle = "";
        String mediaArtist = "";
        boolean mediaPlaying;
        float mediaProgress = -1f;
        /** The song's length (-1 = not given): the running time under the title. */
        long mediaLengthMs = -1;
        android.graphics.Bitmap mediaArt;
        /** Side camera (#101): the side to show (SideCamPlan), the camera input that belongs to
         *  it, and whether its picture is turned round like a mirror. */
        int camSide = SideCamPlan.NONE, camInput = -1;
        boolean camFlip;
    }

    /** A new side camera picture. Any thread. */
    void frame() {
        Face f = face;
        if (f != null) f.postInvalidateOnAnimation();
    }

    /**
     * The picture (19 Dec rework, owner's Gemini mock-up): one round instrument in the middle,
     * built like a European performance cluster. A machined bezel, a dark face (carbon in
     * Sport), a band of segments that grows deeper as power climbs (the SQ5's "F1" meter):
     * zero at the top, power clockwise in the mode's colour, regen anticlockwise in orange. A
     * hub with the power figure and the BYD name, the drive mode as a badge in the gap at the
     * bottom. This drive on the left, range on the right, as before.
     *
     * Fits the part of the dash that shows (y 180..600, BYD's speed over x 840..1080 above 180,
     * owner's ruler probe 17 Dec). Everything that doesn't move is drawn once into a bitmap;
     * a frame draws that, up to 40 segments, a needle and the figures.
     */
    static final class Face extends View {
        private static final float GX = 960, GY = 390;
        private static final float R_BEZ = 204, R_FACE = 199, R_BAND = 190, R_HUB = 100, R_FIG = 128;
        /** Zero at the top; each side sweeps this far (the gap at the bottom holds the badge). */
        private static final float ZERO = 270, SWEEP = 140;
        /** The regen word's ring: just outside the bezel (outer edge 210), inside the left bracket
         *  (240), so no figure can reach it. Between the hub and the figures there's no room: the
         *  regen figures lie sideways there, and "−100" reached in over the word (owner, 21 Dec).
         *  Baseline radius; the letters stand about 10 further out. REGEN_ARC: the most of the
         *  ring the word may take, within the bracket's 142..218. */
        private static final float R_WORD = 215, REGEN_ARC = 32, WORD_MID = 200;
        /** Texts that didn't fit their place, for the screen check. */
        final java.util.Set<String> over = new java.util.LinkedHashSet<>();
        /** The whole instrument drawn this much bigger round its centre (owner in the car, 19 Dec:
         *  "too small"). The ring then runs just under BYD's speed at the top and the very bottom
         *  edge; the band, figures, hub and badge all stay inside y 180..600. */
        static final float GS = 1.12f;
        /** BYD shows its own drive-mode card over the middle of the dash for about this long, so
         *  the light round the band waits until it's gone. */
        private static final long SWEEP_DELAY_MS = 2600;
        private static final int SEGS = 40;
        private static final float PITCH = SWEEP / SEGS, GAPDEG = 0.9f;
        private static final int REGEN = -1;
        private static final int GHOST = 0xFF202226, GHOST_SPORT = 0xFF2A1B1A, REGEN_COL = 0xFFFF8A2A;

        private final Paint seg = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF[] segOval = new RectF[SEGS];
        private final float[] segW = new float[SEGS];
        private final RectF glowOval = new RectF(GX - 172, GY - 172, GX + 172, GY + 172);
        private final RectF bandOval = new RectF(GX - 178, GY - 178, GX + 178, GY + 178);
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
        private Live.DashLook look = Live.DashLook.NIGHT;
        private Data d = new Data();
        private float shown;                 // eased power
        private long drawnAt = -1;           // uptimeMillis of the last frame, for the easing
        /** Frames drawn while moving, and how many came late (over SLOW_MS after the one before):
         *  how smoothly the head unit draws it, for the car report. */
        static volatile int frames, slow;
        static volatile long worstMs;
        private static final long SLOW_MS = 34;
        /** The needle between the car's readings (about one a second, car reports 19-20 Dec). */
        private final Glide glide = new Glide();
        private android.graphics.Bitmap still;
        private String stillKey;
        private final java.util.HashMap<Integer, android.graphics.RadialGradient> glows = new java.util.HashMap<>();
        private final android.graphics.Matrix at = new android.graphics.Matrix();
        private int lastMode = Integer.MIN_VALUE;
        private long sweepAt = -1;

        Face(Context c) {
            super(c);
            seg.setStyle(Paint.Style.STROKE);
            seg.setStrokeCap(Paint.Cap.BUTT);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeCap(Paint.Cap.BUTT);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.BUTT);
            // each segment a little deeper than the one before: the lit shape grows longer and fatter
            for (int i = 0; i < SEGS; i++) {
                float t = (i + 0.5f) / SEGS;
                segW[i] = 8 + 24 * (float) Math.pow(t, 1.5);
                float r = R_BAND - segW[i] / 2;
                segOval[i] = new RectF(GX - r, GY - r, GX + r, GY + r);
            }
        }

        /** Day or night colours. The face stays dark either way, like a real instrument. */
        void look(boolean day) {
            Live.DashLook n = Live.dashLook(day);
            if (n == look) return;
            look = n;
            invalidate();
        }

        void set(Data n) {
            if (n.mode != Integer.MIN_VALUE && lastMode != Integer.MIN_VALUE && n.mode != lastMode) {
                sweepAt = SystemClock.uptimeMillis() + SWEEP_DELAY_MS;   // a light runs round the band once, after BYD's card
            }
            if (n.mode != Integer.MIN_VALUE) lastMode = n.mode;
            boolean side = RangeSide.left(rangeLeft, n.soc, Trips.CAR.hybrid);   // #90: the Sealion 7 only, not a plug-in hybrid
            if (side != rangeLeft) {
                Log.w(DmsClient.TAG, "dash: range to the " + (side ? "left" : "right") + " (battery " + n.soc + "%, #90)");
            }
            rangeLeft = side;
            d = n;
            invalidate();
        }

        /** #90: range and this drive have swapped columns (low battery: BYD's warning covers
         *  the right). Kept between pictures by LiveDash (startLeft). */
        boolean rangeLeft() {
            return rangeLeft;
        }

        void startLeft(boolean left) {
            rangeLeft = left;
        }

        private boolean rangeLeft;
        /** How far the columns move when they swap: they sit mirror-wise, RX0 - LX0 apart. */
        private static final float SWAP = 1260;

        /** A drive's peak (kW, > 0) as a mark on the band, unless the needle is on it. */
        private void peakMark(Canvas c, float peak, boolean rg, float driveMax, float regenMax, float frac, boolean regenNow) {
            if (!(peak > 3)) return;
            float hf = Math.min(1f, peak / (rg ? regenMax : driveMax));
            if (Math.abs(hf - frac) <= 0.012f && rg == regenNow) return;
            float a = ZERO + (rg ? -1 : 1) * hf * SWEEP;
            line.setStrokeWidth(3);
            line.setColor(alpha(rg ? REGEN_COL : 0xFFFFFFFF, 200));
            c.drawLine(px(a, R_BAND - 34), py(a, R_BAND - 34), px(a, R_BAND + 3), py(a, R_BAND + 3), line);
        }

        private static boolean sport(int mode) {
            return Live.modeKey(mode) != null && Live.family(mode) == 2;
        }

        /** The mode's colour on the dark face (the same in day and night: the face is dark). */
        private static int accent(int mode) {
            if (Live.modeKey(mode) == null) return 0xFFDCE3EA;
            switch (Live.family(mode)) {
                case 1: return 0xFF4FD6A0;
                case 2: return 0xFFFF3B2F;
                case 3: return 0xFF8FD3FF;
                case Live.TERRAIN: return 0xFFE8B45A;
                default: return 0xFFDCE3EA;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            Live.DashLook k = look;
            c.drawColor(k.bg);
            float s = getWidth() / 1920f;
            c.save();
            c.scale(s, s);
            Data v = d;
            boolean anim = false;

            float target = Float.isNaN(v.power) ? 0 : v.power;
            long nowMs = SystemClock.uptimeMillis();
            if (drawnAt >= 0 && Math.abs(target - shown) > 0.3f) {
                frames++;
                long gap = nowMs - drawnAt;
                if (gap > SLOW_MS && gap < 1000) {
                    slow++;
                    if (gap > worstMs) worstMs = gap;
                }
            }
            drawnAt = nowMs;
            // the car moves its number about once a second: glide over that gap (Glide), so the
            // needle never jumps and then sits still
            glide.target(target, nowMs);
            shown = glide.value(nowMs);
            anim = glide.moving(nowMs);
            float driveMax = Live.driveDialMax(v.awd, shown, v.peakOut), regenMax = Live.regenDialMax(v.ps);
            float f = v.ps ? (float) Live.PS_PER_KW : 1f;   // kW -> the unit shown
            int acc = accent(v.mode);
            boolean sp = sport(v.mode);

            String key = System.identityHashCode(k) + ":" + driveMax + "/" + regenMax + "/" + v.ps + "/"
                    + (Live.modeKey(v.mode) == null ? "x" : Live.modeKey(v.mode)) + "/" + Words.locale()
                    + "/" + (v.preheat != Preheat.NONE) + "/" + v.longTerm + "/" + rangeLeft + "/" + v.showMedia;
            if (still == null || !key.equals(stillKey)) {
                if (still == null) still = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888);
                still.eraseColor(0);
                drawStill(new Canvas(still), k, v.mode, driveMax, regenMax, f, v.preheat != Preheat.NONE, v.longTerm, v.showMedia);
                stillKey = key;
            }
            c.drawBitmap(still, 0, 0, null);

            c.save();
            c.scale(GS, GS, GX, GY);
            // ---- the band: lit segments up to the reading
            boolean regen = shown < 0;
            float frac = Math.min(1f, Math.abs(shown) / (regen ? regenMax : driveMax));
            int col = regen ? REGEN_COL : acc;
            float dir = regen ? -1 : 1;
            if (frac > 0.003f) {
                if (!k.day) {   // light under the segments (no blur: two wide faint strokes)
                    glow.setColor(alpha(col, sp ? 22 : 14));
                    glow.setStrokeWidth(44);
                    c.drawArc(glowOval, regen ? ZERO - frac * SWEEP : ZERO, frac * SWEEP, false, glow);
                    glow.setColor(alpha(col, sp ? 44 : 30));
                    glow.setStrokeWidth(26);
                    c.drawArc(glowOval, regen ? ZERO - frac * SWEEP : ZERO, frac * SWEEP, false, glow);
                }
                float n = frac * SEGS;
                for (int i = 0; i < SEGS && i < n; i++) {
                    float t = (i + 0.5f) / SEGS, part = Math.min(1f, n - i);
                    seg.setStrokeWidth(segW[i]);
                    seg.setColor(alpha(segColour(col, t, sp && !regen), Math.round(255 * part)));
                    float a0 = regen ? ZERO - PITCH * (i + 1) + GAPDEG / 2 : ZERO + PITCH * i + GAPDEG / 2;
                    c.drawArc(segOval[i], a0, PITCH - GAPDEG, false, seg);
                }
                // the needle: a lit edge across the band at the reading
                float a = ZERO + dir * frac * SWEEP;
                glowAt(c, px(a, 176), py(a, 176), col);
                line.setStrokeCap(Paint.Cap.ROUND);
                line.setStrokeWidth(4);
                line.setColor(0xFFFFFFFF);
                c.drawLine(px(a, 150), py(a, 150), px(a, R_BAND + 4), py(a, R_BAND + 4), line);
                line.setStrokeCap(Paint.Cap.BUTT);
            }

            // ---- this drive's highest power and strongest regen: thin marks that stay for the
            // whole drive (#53, pama84: the old mark faded after 2 s). Live.drive starts a new
            // drive after 10 minutes parked, which clears them.
            peakMark(c, v.peakOut, false, driveMax, regenMax, frac, regen);
            peakMark(c, v.peakIn, true, driveMax, regenMax, frac, regen);

            // ---- a new drive mode: a light runs once round the band in its colour
            if (sweepAt >= 0 && nowMs < sweepAt) {
                postInvalidateDelayed(sweepAt - nowMs);
            } else if (sweepAt >= 0) {
                float t = (nowMs - sweepAt) / 900f;
                if (t >= 1) {
                    sweepAt = -1;
                } else {
                    anim = true;
                    float e = 1 - (1 - t) * (1 - t);
                    float a = ZERO - SWEEP + e * SWEEP * 2;
                    glow.setColor(alpha(acc, Math.round(150 * (1 - t))));
                    glow.setStrokeWidth(30);
                    c.drawArc(bandOval, a - 6, 12, false, glow);
                }
            }

            // ---- the hub: the power figure
            String num = !v.ok || Float.isNaN(v.power) ? "–"
                    : Math.abs(shown * f) < 2.5f ? "0" : (regen ? "−" : "") + Math.round(Math.abs(shown * f));
            big.setTypeface(medium);
            big.setTextAlign(Paint.Align.CENTER);
            big.setTextSize(84);
            float w = big.measureText(num);
            if (w > 176) big.setTextSize(84 * 176 / w);
            big.setColor(regen ? REGEN_COL : 0xFFF4F5F7);
            c.drawText(num, GX, GY + 28, big);
            if (v.preheat != Preheat.NONE) drawPreheat(c, v.preheat, nowMs);
            c.restore();

            // ---- the side figures, and over them the side camera while he indicates
            drawSides(c, k, v, acc);
            drawCamera(c, v, SideCam.last, SystemClock.elapsedRealtime());

            c.restore();
            if (anim) postInvalidateOnAnimation();
        }

        /** Battery preheating (#69), in the hub where the BYD name is: the sign and its word,
         *  and while warming the fine ring inside the bezel breathes amber. In the instrument's
         *  own scale (GS). */
        private void drawPreheat(Canvas c, int state, long nowMs) {
            boolean warm = state == Preheat.WARMING;
            float b = PreheatChip.breath(nowMs);
            if (warm) {
                line.setStrokeWidth(3);
                line.setColor(alpha(PreheatChip.AMBER, Math.round(70 + 150 * b)));
                c.drawCircle(GX, GY, R_BEZ - 8, line);
            }
            PreheatChip.sign(c, line, fill, GX, GY - 72, 22, state, b);
            line.setStyle(Paint.Style.STROKE);
            String w = Words.t(Preheat.word(state)).toUpperCase(Words.locale());
            small.setTypeface(bold);
            small.setTextSize(17);
            small.setLetterSpacing(0.06f);
            small.setTextAlign(Paint.Align.CENTER);
            float tw = small.measureText(w);
            if (tw > 172) small.setTextSize(17 * 172 / tw);   // the hub is about 180 wide at this height
            small.setColor(warm ? PreheatChip.AMBER : PreheatChip.READY_COL);
            c.drawText(w, GX, GY - 42, small);
            small.setLetterSpacing(0);
        }

        /** A segment's colour along the band: deeper at the start, full at the end; in Sport the
         *  last stretch runs white-hot. */
        private static int segColour(int col, float t, boolean hot) {
            int base = mix(0xFF000000, col, 0.55f + 0.45f * (float) Math.pow(t, 0.7));
            if (hot && t > 0.85f) base = mix(col, 0xFFFFF1EA, (t - 0.85f) / 0.15f * 0.85f);
            return base;
        }

        private static int mix(int a, int b, float t) {
            t = Math.max(0, Math.min(1, t));
            int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
            int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
            int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
            return 0xFF000000 | (r << 16) | (g << 8) | bl;
        }

        /** This drive on the left, range on the right: label, a rule, the main figure, the rest. */
        private void drawSides(Canvas c, Live.DashLook k, Data v, int acc) {
            // what this drive is compared with: recent use, or the car's lifetime average (#53)
            float ref = v.longTerm ? v.life100 : v.per100;
            boolean recentOk = Live.consumptionOk(ref);
            // the car's trip counter, as the Trips tab; the motor-only figure beside the unit (#89)
            Live.DriveUse use = Live.driveUse(v.trip, v.km, v.outKwh, v.inKwh);
            float mine = use.per100;
            String unit = "kWh/100 km";
            if (use.motor100 >= 0) unit += "  \u00B7  " + Words.f("live_dash_motor", one(use.motor100));
            small.setTypeface(regular);
            small.setTextSize(24);
            float uw = small.measureText(unit);
            if (uw > LX1 - LX0) over.add("unit line " + unit + " needs " + Math.round(uw));
            int regenText = k.day ? 0xFFC8580A : REGEN_COL;
            int better = k.day ? 0xFF0B7552 : 0xFF4FD6A0, worse = k.day ? 0xFFB5470C : 0xFFE8B45A;
            // #90: under 15% this drive goes right and range left (moved across, not redrawn)
            c.save();
            if (rangeLeft) c.translate(SWAP, 0);
            unitC(c, unit, LX, 368, k.sub);
            // left: the drive's figure, big
            figureC(c, mine >= 0 ? one(mine) : "–", LX, 334, 104, k.text);
            // compared with recent: a signed difference, and a marker on the scale beside it
            if (mine < 0 || !recentOk) {
                // shrunk to end before the comparison scale (#53: German ran over it)
                rowText(c, mine < 0 ? Words.t("live_dash_after1") : "–", LX0, 458, k.sub, SCALE0 - 14 - LX0);
            } else {
                Live.Compare cmp = Live.compare(mine, ref);   // the Live page's row shows the same (#118)
                float diff = cmp.diff;
                boolean same = cmp.same();
                String dv = same ? "±0.0" : (diff < 0 ? "−" : "+") + one(Math.abs(diff));
                small.setTypeface(medium);
                small.setTextSize(30);
                small.setLetterSpacing(0);
                small.setTextAlign(Paint.Align.LEFT);
                small.setColor(same ? k.text : diff < 0 ? better : worse);
                c.drawText(dv, LX0, 460, small);
                float dw = small.measureText(dv);
                small.setTypeface(regular);
                small.setTextSize(22);
                small.setColor(k.sub);
                c.drawText(" kWh/100 km", LX0 + dw, 460, small);
                float rw = dw + small.measureText(" kWh/100 km");
                if (rw > SCALE0 - 8 - LX0) over.add("comparison " + dv + " needs " + Math.round(rw));
                float mx = SCALE0 + (SCALE1 - SCALE0) * cmp.place();
                line.setStrokeCap(Paint.Cap.ROUND);
                line.setStrokeWidth(4);
                line.setColor(k.day ? 0xFF15181C : 0xFFFFFFFF);
                c.drawLine(mx, SCALE_Y - 11, mx, SCALE_Y + 11, line);
                line.setStrokeCap(Paint.Cap.BUTT);
            }
            rowValue(c, kmText(use.km) + " km", LX1, 508, k.text);
            if (v.back >= 0) {
                rowValue(c, v.back + " %", LX1 - 30, 560, k.text);
                bolt(c, LX1 - 9, 551, 22, regenText);
            } else {
                rowValue(c, "–", LX1, 560, k.sub);
            }
            c.restore();
            // right: range big, recent use under it — OR compact split + Now Playing media (#114)
            c.save();
            if (rangeLeft) c.translate(-SWAP, 0);
            if (v.showMedia) {
                figureC(c, v.real >= 0 ? "~" + v.real : "–", NX, 324, 72, k.text);
                figureC(c, recentOk ? one(ref) : "–", NX, 502, 52, k.text);
                drawDashMedia(c, k, v, acc);
            } else {
                figureC(c, v.real >= 0 ? "~" + v.real : "–", RX, 334, 104, k.text);
                figureC(c, recentOk ? one(ref) : "–", RX, 540, 64, k.text);
            }
            c.restore();
        }

        /** Now Playing in the right wing (#114), the owner's layout B (31 Dec): a round cover in a
         *  thin ring that fills from the top as the song plays, with a lit tip (the owner's pick of
         *  the song dial, option B: a ring, not a second gauge), the title on up to two lines under
         *  it, then the artist and the running time. No length from the source = the ring stays
         *  unlit and there's no time. */
        private void drawDashMedia(Canvas c, Live.DashLook k, Data v, int acc) {
            int col = k.day ? k.mode(v.mode) : acc;
            RectF artR = new RectF(MX - ART_R, ART_CY - ART_R, MX + ART_R, ART_CY + ART_R);
            // the ring's track, and small marks at three quarters (the top one is where it starts)
            line.setStrokeCap(Paint.Cap.BUTT);
            line.setStrokeWidth(5);
            line.setColor(k.day ? 0xFFC0C5CC : 0xFF2B2F36);
            c.drawCircle(MX, ART_CY, RING_R, line);
            line.setStrokeWidth(2);
            line.setColor(k.day ? 0xFF9EA3A9 : 0xFF5A5F66);
            for (float a : new float[]{0, 90, 180}) {
                float ca = (float) Math.cos(Math.toRadians(a)), sa = (float) Math.sin(Math.toRadians(a));
                c.drawLine(MX + (RING_R + 7) * ca, ART_CY + (RING_R + 7) * sa,
                        MX + (RING_R + 13) * ca, ART_CY + (RING_R + 13) * sa, line);
            }
            if (v.mediaProgress >= 0) {
                float p = Math.max(0.01f, Math.min(1f, v.mediaProgress));
                RectF ring = new RectF(MX - RING_R, ART_CY - RING_R, MX + RING_R, ART_CY + RING_R);
                int lit = v.mediaPlaying ? col : alpha(col, 150);
                if (!k.day) {   // light under the ring, as under the gauge's band (no blur)
                    glow.setColor(alpha(col, 30));
                    glow.setStrokeWidth(16);
                    c.drawArc(ring, -90, 360 * p, false, glow);
                }
                line.setStrokeCap(Paint.Cap.ROUND);
                line.setStrokeWidth(5);
                line.setColor(lit);
                c.drawArc(ring, -90, 360 * p, false, line);
                line.setStrokeCap(Paint.Cap.BUTT);
                double ta = Math.toRadians(-90 + 360 * p);
                float hx = MX + RING_R * (float) Math.cos(ta), hy = ART_CY + RING_R * (float) Math.sin(ta);
                if (!k.day) glowAt(c, hx, hy, col);
                fill.setShader(null);
                fill.setColor(k.day ? lit : (v.mediaPlaying ? 0xFFFFFFFF : 0x99FFFFFF));
                c.drawCircle(hx, hy, 6, fill);
            }
            boolean art = v.mediaArt != null && !v.mediaArt.isRecycled();
            if (art) {
                c.save();
                android.graphics.Path clip = new android.graphics.Path();
                clip.addCircle(MX, ART_CY, ART_R, android.graphics.Path.Direction.CW);
                c.clipPath(clip);
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                c.drawBitmap(v.mediaArt, null, artR, bp);
                c.restore();
            } else {
                fill.setColor(k.day ? 0xFFC8CCD2 : 0xFF1A1D22);
                c.drawCircle(MX, ART_CY, ART_R, fill);
                small.setTypeface(medium);
                small.setTextSize(64);
                small.setTextAlign(Paint.Align.CENTER);
                small.setColor(k.sub);
                c.drawText("\u266A", MX, ART_CY + 22, small);
            }

            String title = (v.mediaTitle != null && !v.mediaTitle.trim().isEmpty())
                    ? v.mediaTitle.trim() : Words.t("live_dash_nothing_playing");
            String artist = (v.mediaArtist != null && !v.mediaArtist.trim().isEmpty())
                    ? v.mediaArtist.trim() : "";
            float room = MX1 - MX0;
            small.setTypeface(medium);
            small.setTextSize(28);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(k.text);
            String[] rows = twoLines(small, title, room);
            float y = TITLE_Y;
            for (String r : rows) {
                c.drawText(r, MX, y, small);
                y += 31;
            }
            if (!artist.isEmpty()) {
                small.setTypeface(regular);
                small.setTextSize(22);
                small.setColor(k.sub);
                c.drawText(ellipsize(small, artist, room), MX, y, small);
                y += 27;
            }
            String time = SongTime.line(v.mediaProgress, v.mediaLengthMs);
            if (!time.isEmpty()) {
                small.setTypeface(regular);
                small.setTextSize(20);
                small.setColor(k.sub);
                c.drawText(time, MX, y, small);
            }
            small.setTextAlign(Paint.Align.LEFT);
        }

        /** A title on one line, or two broken at a space, the second cut with "…" if still too long. */
        private static String[] twoLines(Paint p, String s, float w) {
            if (p.measureText(s) <= w) return new String[]{s};
            int cut = -1;
            for (int i = s.indexOf(' '); i > 0; i = s.indexOf(' ', i + 1)) {
                if (p.measureText(s.substring(0, i)) <= w) cut = i; else break;
            }
            if (cut < 0) {
                int n = Math.max(1, p.breakText(s, true, w, null));
                return new String[]{s.substring(0, n), ellipsize(p, s.substring(n).trim(), w)};
            }
            return new String[]{s.substring(0, cut), ellipsize(p, s.substring(cut + 1).trim(), w)};
        }

        /** The crystal background (owner's pick, 31 Dec; explore/dash-right-skins, round 5
         *  "Soft"): a low mesh of glass facets lit faintly in the drive mode's colour, strongest by
         *  the instrument and fading out to the sides and into BYD's own top and bottom, with a
         *  soft light spilling sideways from behind the bezel. Only in the band that shows on the
         *  car (y 180..600). Drawn once into the still picture: nothing moves, no running cost. */
        private void crystal(Canvas c, Live.DashLook k, int col, boolean sp) {
            float kk = k.day ? 0.6f : 1f, y0 = 180, h = 420, w = 1920;
            int layer = c.saveLayer(0, y0, w, y0 + h, null);
            // the light behind the instrument, spilling sideways
            float rx = sp ? 876 : 786, ry = 141;
            android.graphics.RadialGradient halo = new android.graphics.RadialGradient(0, 0, 1,
                    new int[]{alpha(col, Math.round((sp ? 41 : 26) * kk)), alpha(col, Math.round((sp ? 18 : 11) * kk)), 0},
                    new float[]{0f, 0.5f, 1f}, android.graphics.Shader.TileMode.CLAMP);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(rx, ry);
            m.postTranslate(GX, GY);
            halo.setLocalMatrix(m);
            fill.setColor(0xFFFFFFFF);   // a paint's alpha also fades its shader
            fill.setShader(halo);
            c.drawRect(GX - rx, GY - ry, GX + rx, GY + ry, fill);
            fill.setShader(null);
            // the facets: a jittered grid cut into triangles, each its own faint shade
            final int cols = 24, rows = 6;
            float[] fx = new float[(cols + 1) * (rows + 1)], fy = new float[fx.length];
            long[] seed = {sp ? 5 : 19};
            for (int j = 0; j <= rows; j++) {
                for (int i = 0; i <= cols; i++) {
                    float jx = i > 0 && i < cols ? (float) (rnd(seed) - 0.5) * 45 : 0;
                    float jy = j > 0 && j < rows ? (float) (rnd(seed) - 0.5) * 39 : 0;
                    fx[j * (cols + 1) + i] = i * w / cols + jx;
                    fy[j * (cols + 1) + i] = y0 + j * h / rows + jy;
                }
            }
            Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(0.9f);
            edge.setColor(alpha(col, Math.round(0.05f * kk * 255)));
            android.graphics.Path t = new android.graphics.Path();
            for (int j = 0; j < rows; j++) {
                for (int i = 0; i < cols; i++) {
                    int a = j * (cols + 1) + i, b = a + 1, d = a + cols + 1, e = d + 1;
                    for (int[] tri : new int[][]{{a, b, e}, {a, e, d}}) {
                        float o = ((float) rnd(seed) * (sp ? 0.34f : 0.24f) * 0.30f + 0.01f) * kk;
                        t.reset();
                        t.moveTo(fx[tri[0]], fy[tri[0]]);
                        t.lineTo(fx[tri[1]], fy[tri[1]]);
                        t.lineTo(fx[tri[2]], fy[tri[2]]);
                        t.close();
                        fill.setColor(alpha(col, Math.round(o * 255)));
                        c.drawPath(t, fill);
                        c.drawPath(t, edge);
                    }
                }
            }
            // fade: strongest by the instrument, gone towards the edges and BYD's top and bottom
            Paint cut = new Paint();
            cut.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
            cut.setShader(new android.graphics.RadialGradient(GX, GY, 630,
                    new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0x4DFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.35f, 0.7f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, y0, w, y0 + h, cut);
            cut.setShader(new android.graphics.LinearGradient(0, y0, 0, y0 + h,
                    new int[]{0x00FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.07f, 0.93f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, y0, w, y0 + h, cut);
            c.restoreToCount(layer);
            fill.setColor(0xFFFFFFFF);   // the face and hub after this use the same paint with a shader
        }

        /** Park-Miller, as the prototype: the same facets on every car and at every start. */
        private static double rnd(long[] s) {
            s[0] = (s[0] * 16807) % 2147483647;
            return s[0] / 2147483647.0;
        }

        private static String ellipsize(Paint p, String s, float maxW) {
            if (s == null || p.measureText(s) <= maxW) return s == null ? "" : s;
            int n = p.breakText(s, true, Math.max(10f, maxW - p.measureText("…")), null);
            return n <= 0 ? "…" : s.substring(0, n).trim() + "…";
        }

        private void figureC(Canvas c, String s, float x, float y, float size, int color) {
            big.setTypeface(medium);
            big.setTextSize(size);
            big.setTextAlign(Paint.Align.CENTER);
            big.setColor("–".equals(s) ? look.sub : color);
            c.drawText(s, x, y, big);
        }

        /** A line of text at most room wide: smaller type when it's long (down to 16). */
        private void rowText(Canvas c, String s, float x, float y, int color, float room) {
            small.setTypeface(regular);
            small.setTextSize(24);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.LEFT);
            float w = small.measureText(s);
            if (w > room) small.setTextSize(Math.max(16, 24 * room / w));
            if (small.measureText(s) > room + 0.5f) over.add("\"" + s + "\" needs " + Math.round(small.measureText(s)) + ", has " + Math.round(room));
            small.setColor(color);
            c.drawText(s, x, y, small);
        }

        private void rowValue(Canvas c, String s, float x, float y, int color) {
            small.setTypeface(medium);
            small.setTextSize(28);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.RIGHT);
            small.setColor(color);
            c.drawText(s, x, y, small);
            small.setTextAlign(Paint.Align.LEFT);
        }

        private static String kmText(double km) {
            return km < 10 ? String.format(java.util.Locale.US, "%.1f", km) : String.valueOf(Math.round(km));
        }

        /** Everything that doesn't move, once per look, scale, mode and language. */
        private void drawStill(Canvas c, Live.DashLook k, int mode, float driveMax, float regenMax, float f, boolean preheat,
                boolean longTerm, boolean showMedia) {
            int acc = accent(mode);
            boolean sp = sport(mode);
            // a soft stage light behind the instrument (night only: by day it would be a smudge)
            if (!k.day) {
                fill.setShader(new android.graphics.RadialGradient(GX, GY, 640,
                        new int[]{sp ? 0xFF1C1012 : 0xFF141619, 0x00000000}, null, android.graphics.Shader.TileMode.CLAMP));
                c.drawCircle(GX, GY, 640, fill);
                fill.setShader(null);
            }
            // the mode's own colour, as the band uses it (darker by day, for the grey)
            int lit = k.day ? k.mode(mode) : acc;
            crystal(c, k, lit, sp);
            c.save();
            c.scale(GS, GS, GX, GY);
            // brackets either side of the instrument, with fine ticks
            line.setStrokeWidth(2);
            int brk = k.day ? 0xFFA9AEB4 : 0xFF2C2F34;
            for (float mid : new float[]{180, 0}) {
                line.setColor(brk);
                RectF o = new RectF(GX - 240, GY - 240, GX + 240, GY + 240);
                c.drawArc(o, mid - 38, 76, false, line);
                for (float a = mid - 36; a <= mid + 36.1f; a += 6) {
                    boolean m = Math.abs(a - mid) < 0.1f;
                    line.setColor(m ? alpha(acc, 200) : brk);
                    line.setStrokeWidth(m ? 3 : 2);
                    c.drawLine(px(a, 244), py(a, 244), px(a, m ? 262 : 252), py(a, m ? 262 : 252), line);
                }
                line.setStrokeWidth(2);
            }

            // the face: carbon in Sport, smoked glass otherwise
            if (sp) {
                fill.setShader(new android.graphics.BitmapShader(carbon(), android.graphics.Shader.TileMode.REPEAT,
                        android.graphics.Shader.TileMode.REPEAT));
            } else {
                fill.setShader(new android.graphics.RadialGradient(GX, GY - 60, R_FACE * 1.2f,
                        new int[]{0xFF1E2024, 0xFF0B0C0E}, null, android.graphics.Shader.TileMode.CLAMP));
            }
            c.drawCircle(GX, GY, R_FACE, fill);
            fill.setShader(new android.graphics.RadialGradient(GX, GY, R_FACE, new int[]{0x00000000, 0x00000000, 0xC0000000},
                    new float[]{0f, 0.62f, 1f}, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(GX, GY, R_FACE, fill);
            fill.setShader(null);

            // the machined bezel: a ring of brushed metal, a dark edge either side, and a fine
            // line of the mode's colour inside it
            line.setStrokeWidth(10);
            line.setShader(new android.graphics.SweepGradient(GX, GY,
                    new int[]{0xFF4E5257, 0xFFC9CDD2, 0xFF3E4146, 0xFF8D9196, 0xFF35383C, 0xFFB7BBC0, 0xFF4E5257}, null));
            c.drawCircle(GX, GY, R_BEZ, line);
            line.setShader(null);
            line.setStrokeWidth(2);
            line.setColor(0xFF000000);
            c.drawCircle(GX, GY, R_BEZ - 6, line);
            line.setColor(alpha(0xFF000000, 160));
            c.drawCircle(GX, GY, R_BEZ + 6, line);
            line.setStrokeWidth(sp ? 3 : 2);
            line.setColor(alpha(acc, sp ? 200 : 90));
            c.drawCircle(GX, GY, R_BEZ - 8, line);

            // the band's unlit segments
            for (int i = 0; i < SEGS; i++) {
                seg.setStrokeWidth(segW[i]);
                seg.setColor(sp ? GHOST_SPORT : GHOST);
                c.drawArc(segOval[i], ZERO + PITCH * i + GAPDEG / 2, PITCH - GAPDEG, false, seg);
                seg.setColor(GHOST);
                c.drawArc(segOval[i], ZERO - PITCH * (i + 1) + GAPDEG / 2, PITCH - GAPDEG, false, seg);
            }

            // graduations and figures, in the unit shown
            small.setTypeface(regular);
            small.setTextSize(19);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.CENTER);
            float uMax = driveMax * f, rMax = regenMax * f;
            int step = uMax > 300 ? 100 : 50;
            for (int u = 0; u <= (int) uMax; u += 25) {
                boolean major = u % step == 0;
                float a = ZERO + u / uMax * SWEEP;
                boolean red = u >= uMax * 0.85f;
                line.setStrokeWidth(major ? 2.5f : 1.5f);
                line.setColor(red ? alpha(0xFFFF3B2F, 220) : major ? 0xFF9BA0A8 : 0xFF5A5F66);
                c.drawLine(px(a, major ? 143 : 148), py(a, major ? 143 : 148), px(a, 156), py(a, 156), line);
                if (major) {
                    small.setColor(red ? 0xFFFF6A5E : 0xFF9BA0A8);
                    c.drawText(String.valueOf(u), px(a, R_FIG), py(a, R_FIG) + 7, small);
                }
            }
            for (int u = 25; u <= Math.round(rMax); u += 25) {
                boolean major = u % 50 == 0;
                float a = ZERO - Math.min(1f, u / rMax) * SWEEP;
                line.setStrokeWidth(major ? 2.5f : 1.5f);
                line.setColor(major ? alpha(REGEN_COL, 200) : alpha(REGEN_COL, 110));
                c.drawLine(px(a, major ? 143 : 148), py(a, major ? 143 : 148), px(a, 156), py(a, 156), line);
                if (major) {
                    small.setColor(alpha(REGEN_COL, 210));
                    c.drawText("−" + u, px(a, R_FIG), py(a, R_FIG) + 7, small);
                }
            }
            // the regen side's name along its own ring between the hub and the figures (#53: on
            // the figures' ring it ran into -100 in PS, and into the figures in German)
            String rword = Words.t("live_regen").toUpperCase();
            small.setTypeface(medium);
            small.setTextSize(13);
            small.setLetterSpacing(0.2f);
            float rtw = small.measureText(rword), maxArc = (float) Math.toRadians(REGEN_ARC) * R_WORD;
            if (rtw > maxArc) {
                small.setTextSize(Math.max(10, 13 * maxArc / rtw));
                rtw = small.measureText(rword);
            }
            if (rtw > maxArc + 0.5f) over.add("regen word " + rword + " needs " + Math.round(rtw) + ", has " + Math.round(maxArc));
            // letters (about 0.75 of the type size tall) stay clear of the bezel and the bracket
            if (R_WORD < R_BEZ + 9 || R_WORD + small.getTextSize() * 0.75f > 238) over.add("regen word ring " + R_WORD);
            float span = (float) Math.toDegrees(rtw / R_WORD), mid = WORD_MID;
            if (mid - span / 2 < 142 || mid + span / 2 > 218) over.add("regen word outside the bracket");
            android.graphics.Path p = new android.graphics.Path();
            p.addArc(new RectF(GX - R_WORD, GY - R_WORD, GX + R_WORD, GY + R_WORD), mid - span / 2, span + 1);
            small.setColor(alpha(REGEN_COL, 170));
            c.drawTextOnPath(rword, p, 0, 0, small);
            small.setLetterSpacing(0);
            // zero
            line.setStrokeWidth(3);
            line.setColor(0xFFFFFFFF);
            c.drawLine(GX, GY - 140, GX, GY - 158, line);

            // the hub: a darker disc in a thin polished ring, the BYD name, the unit
            fill.setShader(new android.graphics.RadialGradient(GX, GY - 30, R_HUB * 1.3f,
                    new int[]{0xFF22252A, 0xFF0A0B0D}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(GX, GY, R_HUB, fill);
            fill.setShader(null);
            line.setStrokeWidth(3);
            line.setShader(new android.graphics.SweepGradient(GX, GY,
                    new int[]{0xFF3A3D42, 0xFFAEB2B7, 0xFF3A3D42, 0xFF8D9196, 0xFF3A3D42}, null));
            c.drawCircle(GX, GY, R_HUB, line);
            line.setShader(null);
            small.setTypeface(bold);
            small.setTextSize(17);
            small.setLetterSpacing(0.55f);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(0xFF8E939A);
            if (!preheat) c.drawText("BYD", GX + 4, GY - 50, small);   // the preheat sign takes its place
            small.setTypeface(regular);
            small.setTextSize(20);
            small.setLetterSpacing(0.1f);
            small.setColor(0xFF8E939A);
            c.drawText(Live.powerUnit(d.ps, Words.t("live_ps_unit")), GX, GY + 60, small);
            small.setLetterSpacing(0);

            // the drive mode as a badge in the gap at the bottom; Sport's is lit and leans forward
            String mk = Live.modeKey(mode);
            if (mk != null) {
                String name = Words.t(mk).toUpperCase();
                small.setTypeface(sp ? bold : medium);
                small.setTextSize(24);
                small.setLetterSpacing(0.18f);
                small.setTextSkewX(sp ? -0.22f : 0);
                float tw = small.measureText(name), bw = Math.max(132, tw + 44), by = GY + 152;
                RectF b = new RectF(GX - bw / 2, by - 20, GX + bw / 2, by + 20);
                if (sp) {
                    fill.setColor(alpha(acc, 40));
                    c.drawRoundRect(new RectF(b.left - 8, b.top - 6, b.right + 8, b.bottom + 6), 14, 14, fill);
                }
                fill.setColor(sp ? 0xFF1A0907 : 0xFF0E0F11);
                c.drawRoundRect(b, 9, 9, fill);
                line.setStrokeWidth(sp ? 2.5f : 1.5f);
                line.setColor(sp ? acc : alpha(acc, 150));
                c.drawRoundRect(b, 9, 9, line);
                small.setColor(acc);
                c.drawText(name, GX, by + 9, small);
                small.setTextSkewX(0);
                small.setLetterSpacing(0);
            }

            c.restore();

            // the side columns' fixed parts: headers with a rule, units, row lines and labels
            int text = k.text, sub = k.sub, rule = k.day ? 0xFFB4B9BF : 0xFF2A2C31;
            wing(c, k, false, acc, lit);
            wing(c, k, true, acc, lit);
            // left: this drive (right under 15%, #90: the frames stay, the columns swap)
            c.save();
            if (rangeLeft) c.translate(SWAP, 0);
            header(c, Words.t("live_tab_drive"), LX, 224, LX0, LX1, acc, text);
            // its unit line is drawn with the figures (drawSides): it carries the motor figure (#89)
            hair(c, LX0, LX1, 394, rule);
            rowLabel(c, Words.t(longTerm ? "live_dash_vs_long" : "live_dash_vs"), LX0, 424, sub);
            hair(c, LX0, LX1, 474, rule);
            rowLabel(c, Words.t("live_look_distance"), LX0, 508, sub);
            hair(c, LX0, LX1, 526, rule);
            rowLabel(c, Words.t("live_back"), LX0, 560, sub);
            // the comparison scale's track: better (green) .. same .. worse (amber, red)
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeWidth(6);
            line.setShader(new android.graphics.LinearGradient(SCALE0, 0, SCALE1, 0,
                    new int[]{0xFF2FAF7A, 0xFF4FD6A0, 0xFF6B7078, 0xFFE8B45A, 0xFFFF5A3C}, null,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawLine(SCALE0, SCALE_Y, SCALE1, SCALE_Y, line);
            line.setShader(null);
            line.setStrokeCap(Paint.Cap.BUTT);
            c.restore();
            // right: range, then recent use (or compact split + Now Playing media #114)
            c.save();
            if (rangeLeft) c.translate(-SWAP, 0);
            if (showMedia) {
                // the owner's layout B (31 Dec): range over recent use on the left, the song on the right
                halfHeader(c, Words.t("live_your_range"), NX, 224, NX0, NX1, acc, text);
                unitC(c, "km", NX, 356, sub);
                halfHeader(c, Words.t(longTerm ? "live_long" : "live_recent"), NX, 414, NX0, NX1, rule, text);
                unitC(c, "kWh/100 km", NX, 532, sub);
                line.setStrokeWidth(1.5f);
                line.setShader(new android.graphics.LinearGradient(0, 214, 0, 560,
                        new int[]{alpha(rule, 0), rule, rule, alpha(rule, 0)}, new float[]{0f, 0.15f, 0.85f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
                c.drawLine(MDIV, 214, MDIV, 560, line);
                line.setShader(null);
            } else {
                header(c, Words.t("live_your_range"), RX, 224, RX0, RX1, acc, text);
                unitC(c, "km", RX, 368, sub);
                header(c, Words.t(longTerm ? "live_long" : "live_recent"), RX, 446, RX0, RX1, rule, text);
                unitC(c, "kWh/100 km", RX, 572, sub);
            }
            c.restore();
        }

        /** The side columns: centre and edges. */
        private static final float LX = 330, LX0 = 110, LX1 = 550, RX = 1590, RX0 = 1370, RX1 = 1810;
        private static final float SCALE0 = 420, SCALE1 = 550, SCALE_Y = 446;
        /** Layout B with Now Playing: the figures' column (NX0..NX1), the line between, the song's
         *  column (MX0..MX1) and its cover (ART square from ART_T). */
        private static final float NX0 = 1362, NX1 = 1548, NX = 1455, MDIV = 1568, MX0 = 1590, MX1 = 1812, MX = 1701,
                ART_R = 98, RING_R = 108, ART_CY = 308, TITLE_Y = 454;

        private final Paint camPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        /** The side camera in place of that side's figures (#101). Only a picture of the right
         *  camera that is fresh: anything else and the figures are back, never a frozen view. */
        void drawCamera(Canvas c, Data v, SideCam.Frame f, long now) {
            if (v.camSide == SideCamPlan.NONE || f == null || f.input != v.camInput || !SideCamPlan.fresh(f.at, now)) return;
            boolean right = v.camSide == SideCamPlan.RIGHT;
            android.graphics.Path p = wingPath(right);
            RectF r = new RectF(right ? 1920 - 646 : 70, 192, right ? 1920 - 70 : 646, 594);
            // fill the panel without stretching: the sides are cut a little
            float s = Math.max(r.width() / f.bitmap.getWidth(), r.height() / f.bitmap.getHeight());
            float w = f.bitmap.getWidth() * s / 2, h = f.bitmap.getHeight() * s / 2;
            RectF to = new RectF(r.centerX() - w, r.centerY() - h, r.centerX() + w, r.centerY() + h);
            c.save();
            c.clipPath(p);
            if (v.camFlip) c.scale(-1, 1, r.centerX(), r.centerY());
            c.drawBitmap(f.bitmap, null, to, camPaint);
            c.restore();
            line.setStrokeWidth(3);
            line.setColor(0xFF8D9196);
            c.drawPath(p, line);
            postInvalidateDelayed(SideCamPlan.FRESH_MS + 20);   // gone by itself if no other picture comes
        }

        /** The panel's shape on one side. */
        private static android.graphics.Path wingPath(boolean right) {
            float m = right ? -1 : 1, o = right ? 1920 : 0;
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(o + m * 70, 192);
            p.lineTo(o + m * 568, 192);
            p.lineTo(o + m * 646, 262);
            p.lineTo(o + m * 646, 524);
            p.lineTo(o + m * 568, 594);
            p.lineTo(o + m * 70, 594);
            p.close();
            return p;
        }

        /** The frame round one side: a line in from the edge above and below that turns in towards
         *  the instrument, a short arm across to it at its middle, and a faint glass panel inside. */
        private void wing(Canvas c, Live.DashLook k, boolean right, int acc, int lit) {
            float m = right ? -1 : 1, o = right ? 1920 : 0;
            float xEdge = o + m * 70, xTurn = o + m * 568, xIn = o + m * 646;
            float yTop = 192, yBot = 594, yTopIn = 262, yBotIn = 524;
            android.graphics.Path p = wingPath(right);
            // a dark (by day light) glass panel, so the crystal shows round the figures, never under them
            fill.setColor(alpha(k.bg, 0xD6));
            c.drawPath(p, fill);
            fill.setColor(0xFFFFFFFF);
            // the side facing the instrument lit faintly in the mode's colour
            android.graphics.Path in = new android.graphics.Path();
            in.moveTo(xTurn, yTop);
            in.lineTo(xIn, yTopIn);
            in.lineTo(xIn, yBotIn);
            in.lineTo(xTurn, yBot);
            float kk = k.day ? 0.6f : 1f;
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setStrokeWidth(12);
            line.setColor(alpha(lit, Math.round(26 * kk)));
            c.drawPath(in, line);
            line.setStrokeWidth(5);
            line.setColor(alpha(lit, Math.round(46 * kk)));
            c.drawPath(in, line);
            line.setStrokeJoin(Paint.Join.MITER);
            if (!k.day) {
                fill.setShader(new android.graphics.LinearGradient(xEdge, 0, xIn, 0,
                        new int[]{0x00FFFFFF, 0x0CFFFFFF, 0x05FFFFFF}, new float[]{0f, 0.45f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
                c.drawPath(p, fill);
                fill.setShader(null);
            }
            int edge = k.day ? 0xFF9EA3A9 : 0xFF3A3D43;
            line.setStrokeWidth(2);
            line.setShader(new android.graphics.LinearGradient(xEdge, 0, xTurn, 0,
                    new int[]{alpha(edge, 0), edge}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawLine(xEdge, yTop, xTurn, yTop, line);
            c.drawLine(xEdge, yBot, xTurn, yBot, line);
            line.setShader(null);
            line.setColor(edge);
            c.drawLine(xTurn, yTop, xIn, yTopIn, line);
            c.drawLine(xTurn, yBot, xIn, yBotIn, line);
            // the arm across to the instrument's bracket, with a lit end
            float xArm0 = right ? RX0 - 20 : LX1 + 20, xArm1 = GX - m * 240 * GS;
            line.setShader(new android.graphics.LinearGradient(xArm0, 0, xArm1, 0,
                    new int[]{alpha(edge, 0), edge}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawLine(xArm0, GY, xArm1, GY, line);
            line.setShader(null);
            fill.setColor(alpha(acc, 200));
            c.drawCircle(xArm1, GY, 3.5f, fill);
        }

        /** A small lightning bolt, centred on (x, y), h tall. */
        private void bolt(Canvas c, float x, float y, float h, int color) {
            float u = h / 10;
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(x + 1.5f * u, y - 5 * u);
            p.lineTo(x - 2.5f * u, y + 0.8f * u);
            p.lineTo(x - 0.2f * u, y + 0.8f * u);
            p.lineTo(x - 1.5f * u, y + 5 * u);
            p.lineTo(x + 2.5f * u, y - 0.8f * u);
            p.lineTo(x + 0.2f * u, y - 0.8f * u);
            p.close();
            fill.setColor(color);
            c.drawPath(p, fill);
        }

        /** Carbon weave: a 2x2 twill, very low contrast. */
        private static android.graphics.Bitmap carbon() {
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFF0F1012);
            Paint p = new Paint();
            for (int y = 0; y < 4; y++) {
                for (int x = 0; x < 4; x++) {
                    boolean a = ((x + y) & 3) < 2;
                    p.setColor(a ? 0xFF1A1B1E : 0xFF121315);
                    c.drawRect(x * 4, y * 4, x * 4 + 4, y * 4 + 4, p);
                    p.setColor(a ? 0xFF202125 : 0xFF141517);
                    c.drawRect(x * 4, y * 4, x * 4 + 4, y * 4 + 1, p);
                }
            }
            return b;
        }

        private void header(Canvas c, String s, float x, float y, float x0, float x1, int ruleColour, int color) {
            small.setTypeface(medium);
            small.setTextSize(22);
            small.setLetterSpacing(0.12f);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(color);
            c.drawText(s.toUpperCase(), x, y, small);
            small.setLetterSpacing(0);
            line.setStrokeWidth(2);
            line.setShader(new android.graphics.LinearGradient(x0, 0, x1, 0,
                    new int[]{alpha(ruleColour, 0), alpha(ruleColour, 230), alpha(ruleColour, 0)}, null,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawLine(x0, y + 18, x1, y + 18, line);
            line.setShader(null);
        }

        /** header() in half a column: smaller, or over two lines, so two of them never meet. */
        private void halfHeader(Canvas c, String s, float x, float y, float x0, float x1, int ruleColour, int color) {
            header(c, "", x, y, x0, x1, ruleColour, color);
            String up = s.toUpperCase();
            float room = x1 - x0;
            small.setTypeface(medium);
            small.setLetterSpacing(0.06f);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(color);
            small.setTextSize(20);
            String[] rows = {up};
            if (small.measureText(up) > room && up.indexOf(' ') > 0) {
                int cut = -1;   // the space nearest the middle
                for (int i = up.indexOf(' '); i >= 0; i = up.indexOf(' ', i + 1)) {
                    if (cut < 0 || Math.abs(i - up.length() / 2) < Math.abs(cut - up.length() / 2)) cut = i;
                }
                rows = new String[]{up.substring(0, cut), up.substring(cut + 1)};
            }
            float size = rows.length == 1 ? 20 : 17;   // two lines stay between the panel's edge and the rule
            small.setTextSize(size);
            for (String r : rows) while (size > 15 && small.measureText(r) > room) small.setTextSize(--size);
            for (int i = 0; i < rows.length; i++) {
                if (small.measureText(rows[i]) > room + 0.5f) over.add("\"" + rows[i] + "\" needs " + Math.round(small.measureText(rows[i])) + ", has " + Math.round(room));
                c.drawText(rows[i], x, rows.length == 1 ? y : y - 15 + 18 * i, small);
            }
            small.setLetterSpacing(0);
        }

        private void unitC(Canvas c, String s, float x, float y, int color) {
            small.setTypeface(regular);
            small.setTextSize(24);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.CENTER);
            small.setColor(color);
            c.drawText(s, x, y, small);
        }

        private void rowLabel(Canvas c, String s, float x, float y, int color) {
            small.setTypeface(regular);
            small.setTextSize(24);
            small.setLetterSpacing(0);
            small.setTextAlign(Paint.Align.LEFT);
            small.setColor(color);
            c.drawText(s, x, y, small);
        }

        private void hair(Canvas c, float x0, float x1, float y, int color) {
            line.setStrokeWidth(1.5f);
            line.setColor(color);
            c.drawLine(x0, y, x1, y, line);
        }

        private static int alpha(int color, int a) {
            return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
        }

        private static float px(float deg, float r) {
            return GX + r * (float) Math.cos(Math.toRadians(deg));
        }

        private static float py(float deg, float r) {
            return GY + r * (float) Math.sin(Math.toRadians(deg));
        }

        /** A soft glow from a gradient made once per colour (no blur filter per frame). */
        private void glowAt(Canvas c, float x, float y, int color) {
            int gc = alpha(color, look.day ? 90 : 150);
            android.graphics.RadialGradient g = glows.get(gc);
            if (g == null) {
                g = new android.graphics.RadialGradient(0, 0, 40, new int[]{gc, alpha(gc, (gc >>> 24) / 3), 0},
                        new float[]{0f, 0.45f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                glows.put(gc, g);
            }
            at.setTranslate(x, y);
            g.setLocalMatrix(at);
            fill.setColor(0xFFFFFFFF);
            fill.setShader(g);
            c.drawCircle(x, y, 40, fill);
            fill.setShader(null);
        }

        private static String one(float v) {
            return String.format(java.util.Locale.US, "%.1f", v);
        }
    }
}
