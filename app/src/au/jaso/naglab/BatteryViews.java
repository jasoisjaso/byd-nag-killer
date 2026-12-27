package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;


/** The Charging and Health pages' drawings. Plain Canvas, nothing to load, nothing running unless the
 *  car is charging and the tab is on screen. */
final class BatteryViews {
    private BatteryViews() {
    }

    private static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    /** DC in the Charging split: a lighter grey than the empty track, darker than AC's white. */
    static final int DC_GREY = 0xFF8E939B;
    /** The gaps between free energy's stripes. */
    static final int HATCH_BG = 0xFF3A3C41;

    /** Free energy (#94): thin white stripes on a dark ground, so it reads apart from paid
     *  energy without a colour of its own (green is energy going in now, DESIGN.md). */
    static Paint hatch(float density) {
        int s = Math.max(4, Math.round(5 * density));
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(HATCH_BG);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(MainActivity.TEXT);
        line.setStrokeWidth(Math.max(1f, 1.6f * density));
        // one diagonal per tile, plus the corners, so the tiles join into unbroken stripes
        c.drawLine(0, s, s, 0, line);
        c.drawLine(-1, 1, 1, -1, line);
        c.drawLine(s - 1, s + 1, s + 1, s - 1, line);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.REPEAT,
                android.graphics.Shader.TileMode.REPEAT));
        return p;
    }

    /** A small swatch for the split's key: AC white, DC grey, Free striped. */
    static View swatch(Context c, final int kind) {
        final float d = c.getResources().getDisplayMetrics().density;
        return new View(c) {
            private final Paint p = kind == ChargeSums.FREE ? hatch(d) : new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();

            {
                if (kind != ChargeSums.FREE) p.setColor(kind == ChargeSums.DC ? DC_GREY : MainActivity.TEXT);
                setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            }

            @Override
            protected void onDraw(Canvas cv) {
                r.set(0, 0, getWidth(), getHeight());
                cv.drawRoundRect(r, 3 * d, 3 * d, p);
            }
        };
    }

    /** A small sun beside "Free" on a charge row: a circle and eight rays, one thin stroke.
     *  size in px. */
    static android.graphics.drawable.Drawable sun(final int color, final int size) {
        return new android.graphics.drawable.Drawable() {
            private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                sp.setStyle(Paint.Style.STROKE);
                sp.setStrokeCap(Paint.Cap.ROUND);
                sp.setColor(color);
                setBounds(0, 0, size, size);
            }

            @Override
            public void draw(Canvas c) {
                float s = getBounds().width() / 24f;
                sp.setStrokeWidth(1.9f * s);
                c.save();
                c.translate(getBounds().left, getBounds().top);
                c.drawCircle(12 * s, 12 * s, 4 * s, sp);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float cx = (float) Math.cos(a), cy = (float) Math.sin(a);
                    c.drawLine((12 + 7 * cx) * s, (12 + 7 * cy) * s, (12 + 9.5f * cx) * s, (12 + 9.5f * cy) * s, sp);
                }
                c.restore();
            }

            @Override
            public void setAlpha(int alpha) {
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter cf) {
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        };
    }

    /** One bar in three parts, AC, DC and Free, each as long as its share of the kWh. */
    static final class Mix extends View {
        private final float d;
        private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG), striped;
        private final RectF r = new RectF();
        private final float[] kwh = new float[3];

        Mix(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            striped = hatch(d);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(float ac, float dc, float free) {
            kwh[0] = ac;
            kwh[1] = dc;
            kwh[2] = free;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float total = kwh[0] + kwh[1] + kwh[2];
            if (total <= 0) return;
            float gap = 3 * d, h = getHeight();
            int parts = 0;
            for (float k : kwh) if (k > 0) parts++;
            float room = getWidth() - gap * (parts - 1), x = 0;
            for (int i = 0; i < 3; i++) {
                if (kwh[i] <= 0) continue;
                float w = Math.max(h, room * kwh[i] / total);
                r.set(x, 0, Math.min(getWidth(), x + w), h);
                Paint p = solid;
                if (i == ChargeSums.FREE) p = striped;
                else solid.setColor(i == ChargeSums.DC ? DC_GREY : MainActivity.TEXT);
                c.drawRoundRect(r, h / 2f, h / 2f, p);
                x += w + gap;
            }
        }
    }

    /** A battery lying on its side: white for what's in it. While charging, what this charge added
     *  is green, a small gap marks where it started, and a band of light runs along the green part
     *  (about 15 frames a second, only while it is on screen). Nothing added yet, or the start
     *  isn't known: only the tip is green, so it never claims more than is known. */
    static final class Bar extends View {
        private float from, to;
        private boolean charging, low, quiet;

        /** A charge in the history list: what was there in grey, what the charge added in white.
         *  (Green is for energy going in right now.) */
        void setQuiet() {
            quiet = true;
        }

        /** Low battery: the fill is amber instead of white. */
        void setLow(boolean low) {
            if (low == this.low) return;
            this.low = low;
            invalidate();
        }
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float d;

        Bar(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
        }

        /** Battery % (0-100) before and after; from < 0 = unknown (draw it all as one colour). */
        void set(int fromPct, int toPct, boolean charging) {
            float f = fromPct < 0 ? -1 : Math.max(0, Math.min(100, fromPct)) / 100f;
            float t = Math.max(0, Math.min(100, toPct)) / 100f;
            if (f == from && t == to && charging == this.charging) return;
            boolean first = to == 0 && t > 0;
            from = f;
            to = t;
            this.charging = charging;
            if (first) replay();
            else invalidate();
        }

        private float grow = 1f;   // 0..1 while the fill runs up to its level
        private android.animation.ValueAnimator anim;

        /** Fill from empty up to the level: 0.7 s, fast then settling. */
        void replay() {
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(700);
            anim.setInterpolator(new android.view.animation.DecelerateInterpolator(2.2f));
            anim.addUpdateListener(v -> {
                grow = (Float) v.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float nub = 0;   // one clean rounded bar, no terminal
            float bw = w - nub, rad = h >= 28 * d ? 10 * d : h / 2f;   // the thin one is fully rounded
            p.setColor(MainActivity.RAISED);
            r.set(0, 0, bw, h);
            c.drawRoundRect(r, rad, rad, p);
            if (nub > 0) {
                p.setColor(0xFF555A63);   // RAISED alone disappears into the card
                r.set(bw + 2 * d, h * 0.3f, w, h * 0.7f);
                c.drawRoundRect(r, 3 * d, 3 * d, p);
            }
            float pad = h >= 28 * d ? 4 * d : 0;
            float iw = bw - 2 * pad, ih = h - 2 * pad, ir = Math.max(2 * d, rad - pad);
            float to = this.to * grow;
            float a = Math.min(from < 0 ? 0 : from, to);
            c.save();
            // one rounded shape for the whole fill, cut into its two colours
            r.set(pad, pad, pad + iw * to, pad + ih);
            if (r.width() < 2 * ir) r.right = r.left + Math.min(iw, 2 * ir) * (to > 0 ? 1 : 0);
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(r, ir, ir, android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            float edge = pad + iw * a;   // where the second colour starts
            if (charging && to > 0) {
                float end = pad + iw * to;
                edge = Math.max(pad, Math.min(from < 0 ? end : edge, end - 8 * d));
                p.setColor(MainActivity.TEXT);
                if (edge - 2 * d > pad) c.drawRect(pad, pad, edge - 2 * d, pad + ih, p);
            } else if (a > 0) {
                p.setColor(quiet ? 0xFF6B7078 : MainActivity.TEXT);
                c.drawRect(pad, pad, pad + iw * Math.min(a, to), pad + ih, p);
            }
            if (to > a || (charging && to > 0)) {
                p.setColor(charging ? MainActivity.GREEN : low ? MainActivity.WARN : MainActivity.TEXT);
                float x0 = edge, x1 = pad + iw * to;
                c.drawRect(x0, pad, x1, pad + ih, p);
                if (charging) {
                    // energy going in: a soft bright band travels along what this charge added,
                    // slower as the battery nears full
                    long period = to > 0.9f ? 3600 : 1800;
                    float ph = (SystemClock.uptimeMillis() % period) / (float) period;
                    float band = Math.max(18 * d, (x1 - x0) * 0.6f), cx = x0 - band + (x1 - x0 + 2 * band) * ph;
                    c.save();
                    c.clipRect(x0, pad, x1, pad + ih);
                    p.setShader(new android.graphics.LinearGradient(cx - band / 2f, 0, cx + band / 2f, 0,
                            new int[]{0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF}, null, android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(cx - band / 2f, pad, cx + band / 2f, pad + ih, p);
                    p.setShader(null);
                    c.restore();
                }
            }
            c.restore();
            if (charging && isShown()) postInvalidateDelayed(66);   // about 15 frames a second
        }
    }

    /** Battery health on a line from 60 to 100%: the warranty level marked, the part under it
     *  tinted, and a white knob where this battery is. Says whether the figure is good without
     *  a sentence. */
    static final class Scale extends View {
        private static final float LO = 60f, HI = 100f;
        private float pct = Float.NaN;
        private String shown;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float d, sd;

        Scale(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            sd = c.getResources().getDisplayMetrics().scaledDensity;
        }

        /** pct = where the knob goes; shown = the figure written over it. */
        void set(float pct, String shown) {
            if (pct == this.pct && shown.equals(this.shown)) return;
            this.pct = pct;
            this.shown = shown;
            setContentDescription(Words.f("batt_scale_spoken", shown, (int) Trips.WARRANTY_PCT));
            invalidate();
        }

        private float x(float v, float inset, float w) {
            return inset + (w - 2 * inset) * (Math.max(LO, Math.min(HI, v)) - LO) / (HI - LO);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (Float.isNaN(pct)) return;
            float w = getWidth(), knob = 12 * d, inset = knob, th = 9 * d;
            float y = 46 * d;   // room above for "Yours", below for the scale's labels
            p.setStyle(Paint.Style.FILL);
            p.setColor(MainActivity.RAISED);
            r.set(inset, y - th / 2f, w - inset, y + th / 2f);
            c.drawRoundRect(r, th / 2f, th / 2f, p);
            // under the warranty level
            float wx = x(Trips.WARRANTY_PCT, inset, w);
            c.save();
            c.clipRect(0, 0, wx, getHeight());
            p.setColor(MainActivity.ACCENT_DEEP);
            c.drawRoundRect(r, th / 2f, th / 2f, p);
            c.restore();
            p.setColor(MainActivity.SUB);
            c.drawRect(wx - d, y - 13 * d, wx + d, y + 13 * d, p);

            t.setTypeface(Typeface.DEFAULT);
            t.setColor(MainActivity.SUB);
            t.setTextSize(14 * sd);
            float base = y + 13 * d + 20 * sd;
            t.setTextAlign(Paint.Align.LEFT);
            c.drawText((int) LO + "%", inset, base, t);
            t.setTextAlign(Paint.Align.RIGHT);
            c.drawText((int) HI + "%", w - inset, base, t);
            t.setTextAlign(Paint.Align.CENTER);
            c.drawText(Words.f("batt_scale_warranty", (int) Trips.WARRANTY_PCT), wx, base, t);

            float kx = x(pct, inset, w);
            p.setColor(MainActivity.TEXT);
            c.drawCircle(kx, y, knob, p);
            t.setTypeface(medium());
            t.setColor(MainActivity.TEXT);
            t.setTextSize(16 * sd);
            String you = Words.f("batt_scale_yours", shown);
            float half = t.measureText(you) / 2f;
            t.setTextAlign(Paint.Align.CENTER);
            c.drawText(you, Math.max(half, Math.min(w - half, kx)), y - knob - 9 * d, t);
        }
    }

}
