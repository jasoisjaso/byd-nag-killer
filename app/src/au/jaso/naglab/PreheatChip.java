package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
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
 * Battery preheating on the dash (#69), for when Live on the dash isn't up: a small glass pill
 * low in the middle of the dash, over BYD's map, only while the car warms its battery
 * (Preheat.WARMING) and for two minutes once it's done (READY). Not there otherwise.
 *
 * Warming: a battery with heat rising off it, in amber, breathing slowly, and "Battery
 * warming". Ready: the battery with a tick, in white, "Battery ready". With Live on the dash up
 * the same signs are in the instrument instead (LiveDash.Face), and this stays down.
 *
 * Window kinds as LiveDash (Live.dashWays). Sends nothing to the car. Main thread.
 */
final class PreheatChip {
    static final int W = 520, H = 96;
    /** Low in the middle of the part of the dash that shows (y 180..600). */
    static final int X = (1920 - W) / 2, Y = 500;
    static final int AMBER = 0xFFFFA63D, READY_COL = 0xFFEAF0F5;
    private static final int TYPE_PRESENTATION = 2037, TYPE_OVERLAY = 2038;

    private final Context app;
    private WindowManager wm;
    private Pill pill;
    volatile String why;

    PreheatChip(Context app) {
        this.app = app.getApplicationContext();
    }

    boolean showing() {
        return pill != null;
    }

    /** Up with this state (Preheat.WARMING / READY), or down for NONE. */
    void set(int shown) {
        if (shown == Preheat.NONE) {
            hide();
            return;
        }
        if (pill == null && !show()) return;
        pill.state(shown);
    }

    private boolean show() {
        DisplayManager dm = app.getSystemService(DisplayManager.class);
        Display d = dm == null ? null : dm.getDisplay(LiveDash.DISPLAY);
        if (d == null) {
            why = "no dash display";
            return false;
        }
        Throwable last = null;
        for (int way : Live.dashWays(android.provider.Settings.canDrawOverlays(app))) {
            try {
                Context c = way == Live.DASH_WINDOW
                        ? app.createDisplayContext(d).createWindowContext(TYPE_PRESENTATION, null)
                        : app.createDisplayContext(d);
                int type = way == Live.DASH_OVERLAY ? TYPE_OVERLAY : TYPE_PRESENTATION;
                WindowManager w = c.getSystemService(WindowManager.class);
                Pill p = new Pill(c);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(W, H, type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                lp.x = X;
                lp.y = Y;
                lp.setTitle("NagKillerPreheat");
                w.addView(p, lp);
                wm = w;
                pill = p;
                why = null;
                Log.w(DmsClient.TAG, "preheat: on the dash (way " + way + ")");
                return true;
            } catch (Throwable t) {
                last = t;
            }
        }
        why = "window refused" + (last == null ? "" : " (" + last.getClass().getSimpleName() + ")");
        Log.w(DmsClient.TAG, "preheat: " + why);
        return false;
    }

    void hide() {
        if (pill == null) return;
        try {
            wm.removeViewImmediate(pill);
            Log.w(DmsClient.TAG, "preheat: off the dash");
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "preheat: remove failed: " + t);
        }
        pill = null;
        wm = null;
    }

    /** 0..1..0 over 2.4 s: the slow breath of the warming sign. */
    static float breath(long uptimeMs) {
        return 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * (uptimeMs % 2400) / 2400.0);
    }

    /**
     * The sign: a battery on its side, h tall, centred on (cx, cy). Warming: three heat lines
     * rise inside it, brighter as the breath comes in. Ready: a tick inside it. Shared with
     * the instrument (LiveDash.Face) so the dash says it the same way either way.
     */
    static void sign(Canvas c, Paint stroke, Paint fill, float cx, float cy, float h, int shown, float breath) {
        boolean warm = shown == Preheat.WARMING;
        int col = warm ? AMBER : READY_COL;
        float w = h * 1.75f, r = h * 0.18f, sw = Math.max(2f, h * 0.09f);
        RectF body = new RectF(cx - w / 2, cy - h / 2, cx + w / 2 - h * 0.18f, cy + h / 2);
        if (warm) {   // a warm light round it as it breathes
            fill.setColor(alpha(col, Math.round(20 + 40 * breath)));
            c.drawRoundRect(new RectF(body.left - h * 0.3f, body.top - h * 0.3f, body.right + h * 0.45f, body.bottom + h * 0.3f),
                    h * 0.4f, h * 0.4f, fill);
        }
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(sw);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setColor(col);
        c.drawRoundRect(body, r, r, stroke);
        fill.setColor(col);
        c.drawRoundRect(new RectF(body.right + sw * 0.6f, cy - h * 0.2f, body.right + sw * 0.6f + h * 0.14f, cy + h * 0.2f),
                h * 0.05f, h * 0.05f, fill);
        if (warm) {
            float left = body.left + body.width() * 0.25f, step = body.width() * 0.25f;
            stroke.setStrokeWidth(sw * 0.85f);
            for (int i = 0; i < 3; i++) {
                // each line its own moment in the breath, so the heat seems to rise across it
                float b = breath(SystemClock.uptimeMillis() + i * 300L);
                stroke.setColor(alpha(col, Math.round(150 + 105 * b)));
                Path p = new Path();
                float x = left + i * step, top = body.top + h * 0.2f, bot = body.bottom - h * 0.2f, amp = h * 0.08f;
                p.moveTo(x, bot);
                p.cubicTo(x + amp * 2, bot - (bot - top) * 0.33f, x - amp * 2, bot - (bot - top) * 0.66f, x, top);
                c.drawPath(p, stroke);
            }
        } else {
            stroke.setStrokeWidth(sw * 1.1f);
            Path t = new Path();
            float bx = body.centerX(), by = body.centerY(), s = h * 0.24f;
            t.moveTo(bx - s * 1.1f, by + s * 0.05f);
            t.lineTo(bx - s * 0.25f, by + s * 0.85f);
            t.lineTo(bx + s * 1.2f, by - s * 0.8f);
            c.drawPath(t, stroke);
        }
        stroke.setStrokeCap(Paint.Cap.BUTT);
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    /** The pill itself. */
    static final class Pill extends View {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int shown = Preheat.NONE;

        Pill(Context c) {
            super(c);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        void state(int s) {
            if (s == shown) return;
            shown = s;
            invalidate();
        }

        int state() {
            return shown;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (shown == Preheat.NONE) return;
            boolean warm = shown == Preheat.WARMING;
            float s = getWidth() / (float) W;
            c.save();
            c.scale(s, s);
            // smoked glass with a fine edge, like the instrument's face
            RectF r = new RectF(2, 2, W - 2, H - 2);
            fill.setShader(new android.graphics.LinearGradient(0, 0, 0, H, 0xF21C1E22, 0xF20A0B0D,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(r, H / 2f, H / 2f, fill);
            fill.setShader(null);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2);
            stroke.setColor(warm ? alpha(AMBER, Math.round(90 + 90 * breath(SystemClock.uptimeMillis()))) : 0x66EAF0F5);
            c.drawRoundRect(r, H / 2f, H / 2f, stroke);

            sign(c, stroke, fill, 82, H / 2f, 34, shown, breath(SystemClock.uptimeMillis()));

            String word = Words.t(Preheat.word(shown));
            text.setTextSize(34);
            text.setTextAlign(Paint.Align.LEFT);
            float room = W - 140 - 40, tw = text.measureText(word);
            if (tw > room) text.setTextSize(34 * room / tw);
            text.setColor(warm ? 0xFFF4F5F7 : READY_COL);
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(word, 140, H / 2f - (fm.ascent + fm.descent) / 2, text);
            c.restore();
            if (warm) postInvalidateDelayed(50);   // the breath: 20 frames a second, a small window
        }
    }
}
