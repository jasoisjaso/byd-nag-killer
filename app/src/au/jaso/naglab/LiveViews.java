package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** The Live page's drawn parts (#53). Colours and rules from DESIGN.md: tone, not borders;
 *  orange only for energy going in; white for what's selected. */
final class LiveViews {
    private LiveViews() {
    }

    private static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /**
     * The power meter, drawn the way a cluster engineer would: one 270 degree scale in real kW.
     * Regen takes the first quarter (orange, energy going in), drive the rest (white). Fine ticks
     * every 5 kW, a longer one with its figure every 50. The lit run grows from zero to the
     * reading; thin marks just outside the ring hold this drive's peaks. Speed in the middle,
     * power in the gap at the bottom. Plugged in: the scale is the battery, 0 to 100 %.
     */
    static final class Gauge extends View {
        static final float START = 135f, SWEEP = 270f, REGEN_SWEEP = 67.5f;
        static final float REGEN_MAX = 100f;
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), big = new Paint(Paint.ANTI_ALIAS_FLAG),
                small = new Paint(Paint.ANTI_ALIAS_FLAG), mid = new Paint(Paint.ANTI_ALIAS_FLAG),
                label = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
                peak = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final int DIM = 0xFF3A3C42, DIM_MAJOR = 0xFF5A5D64, REGEN_DIM = 0xFF6B4A2E;
        private boolean charge;
        private String centre = "–", unit = "", foot = "", footLabel = "";
        private boolean footRegen;
        private float target = Float.NaN, shown = 0f, peakOut = 0f, peakIn = 0f, driveMax = 250f;

        Gauge(Context c) {
            super(c);
            tick.setStrokeCap(Paint.Cap.ROUND);
            big.setColor(MainActivity.TEXT);
            big.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
            big.setTextAlign(Paint.Align.CENTER);
            big.setLetterSpacing(-0.02f);
            small.setColor(MainActivity.SUB);
            small.setTextAlign(Paint.Align.CENTER);
            mid.setTextAlign(Paint.Align.CENTER);
            mid.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setTextAlign(Paint.Align.CENTER);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            peak.setStrokeCap(Paint.Cap.ROUND);
            glow.setStyle(Paint.Style.FILL);
        }

        /** kw: drive positive, regen negative. Peaks in kW, both positive. */
        void setDrive(String speed, String unitText, float kw, float peakOutKw, float peakInKw,
                      String kwText, String label) {
            charge = false;
            centre = speed;
            unit = unitText;
            foot = kwText;
            footLabel = label;
            footRegen = !Float.isNaN(kw) && kw < -0.5f;
            target = kw;
            peakOut = peakOutKw;
            peakIn = peakInKw;
            driveMax = Math.max(peakOutKw, Float.isNaN(kw) ? 0 : kw) > 245f ? 400f : 250f;
            invalidate();
        }

        void setCharge(String kwText, String unitText, int soc, String footText, String label) {
            charge = true;
            centre = kwText;
            unit = unitText;
            foot = footText;
            footLabel = label;
            footRegen = true;
            target = soc < 0 ? Float.NaN : soc;
            invalidate();
        }

        /** Where a value sits on the scale, in degrees. */
        float angle(float v) {
            if (charge) return START + SWEEP * Math.max(0, Math.min(100, v)) / 100f;
            if (v < 0) return START + REGEN_SWEEP * (1f - Math.min(1f, -v / REGEN_MAX));
            return START + REGEN_SWEEP + (SWEEP - REGEN_SWEEP) * Math.min(1f, v / driveMax);
        }

        @Override
        protected void onDraw(Canvas cv) {
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f + dp(c, 10);
            float rad = Math.min(w, h) / 2f - dp(c, 14);
            if (!Float.isNaN(target)) {   // ease like a needle, not in jumps
                shown += (target - shown) * 0.22f;
                if (Math.abs(target - shown) > 0.3f) postInvalidateOnAnimation();
                else shown = target;
            }
            boolean any = !Float.isNaN(target);
            float zeroA = charge ? START : angle(0);
            float nowA = any ? angle(shown) : zeroA;
            float lo = Math.min(zeroA, nowA), hi = Math.max(zeroA, nowA);
            int hot = charge || (any && shown < 0) ? MainActivity.ACCENT : MainActivity.TEXT;

            float len = rad * 0.055f, lenMajor = rad * 0.11f;
            label.setTextSize(Math.max(dp(c, 13), rad * 0.062f));
            Paint.FontMetrics lf = label.getFontMetrics();
            // the scale: one tick per step, every tenth one long and numbered
            float step = charge ? 2.5f : 5f;
            int majorEvery = charge ? 10 : 10;
            float from = charge ? 0 : -REGEN_MAX, to = charge ? 100 : driveMax;
            int n = Math.round((to - from) / step);
            for (int k = 0; k <= n; k++) {
                float v = from + k * step;
                boolean major = Math.round((v - (charge ? 0 : 0)) / step) % majorEvery == 0;
                float a = angle(v);
                boolean regen = !charge && v < 0;
                boolean lit = any && a >= lo - 0.01f && a <= hi + 0.01f && hi - lo > 0.3f;
                float l = major ? lenMajor : len;
                tick.setStrokeWidth(dp(c, major ? 2.6f : 1.6f));
                tick.setColor(lit ? hot : regen ? (major ? REGEN_DIM : 0xFF3D3128) : (major ? DIM_MAJOR : DIM));
                double r = Math.toRadians(a);
                float co = (float) Math.cos(r), si = (float) Math.sin(r);
                cv.drawLine(cx + co * (rad - l), cy + si * (rad - l), cx + co * rad, cy + si * rad, tick);
                if (major) {
                    float lr = rad - lenMajor - rad * 0.09f;
                    label.setColor(regen ? REGEN_DIM : charge ? DIM_MAJOR : MainActivity.SUB);
                    if (lit) label.setColor(regen || charge ? MainActivity.ACCENT : MainActivity.TEXT);
                    String t = String.valueOf(Math.round(Math.abs(v)));
                    cv.drawText(t, cx + co * lr, cy + si * lr - (lf.ascent + lf.descent) / 2f, label);
                }
            }
            // zero: the line between taking and giving back
            if (!charge) {
                double r = Math.toRadians(zeroA);
                float co = (float) Math.cos(r), si = (float) Math.sin(r);
                tick.setStrokeWidth(dp(c, 3.2f));
                tick.setColor(MainActivity.TEXT);
                cv.drawLine(cx + co * (rad - lenMajor * 1.25f), cy + si * (rad - lenMajor * 1.25f),
                        cx + co * (rad + dp(c, 4)), cy + si * (rad + dp(c, 4)), tick);
            }
            // this drive's peaks: a short mark just outside the ring
            if (!charge) {
                peak.setStrokeWidth(dp(c, 3f));
                if (peakOut > 1f) mark(cv, cx, cy, rad, angle(peakOut), MainActivity.SUB);
                if (peakIn > 1f) mark(cv, cx, cy, rad, angle(-peakIn), REGEN_DIM | 0xFF000000);
            }
            // a soft light at the tip of the lit run, so the eye finds it at a glance
            if (any && hi - lo > 0.5f) {
                double r = Math.toRadians(nowA);
                float tx = cx + (float) Math.cos(r) * (rad - lenMajor / 2), ty = cy + (float) Math.sin(r) * (rad - lenMajor / 2);
                float gr = rad * 0.14f;
                glow.setShader(new android.graphics.RadialGradient(tx, ty, gr,
                        (hot & 0x00FFFFFF) | 0x66000000, hot & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(tx, ty, gr, glow);
                glow.setShader(null);
            }

            // centre figure
            big.setTextSize(rad * 0.50f);
            Paint.FontMetrics fm = big.getFontMetrics();
            float base = cy - (fm.ascent + fm.descent) / 2f - rad * 0.08f;
            cv.drawText(centre, cx, base, big);
            small.setTextSize(Math.max(dp(c, 15), rad * 0.075f));
            cv.drawText(unit, cx, base + rad * 0.16f, small);

            // the gap at the bottom
            float fy = cy + rad * 0.74f;
            mid.setTextSize(Math.max(dp(c, 20), rad * 0.115f));
            mid.setColor(footRegen ? MainActivity.ACCENT : MainActivity.TEXT);
            cv.drawText(foot, cx, fy, mid);
            small.setTextSize(Math.max(dp(c, 13), rad * 0.062f));
            cv.drawText(footLabel, cx, fy + rad * 0.12f, small);
        }

        private void mark(Canvas cv, float cx, float cy, float rad, float a, int color) {
            double r = Math.toRadians(a);
            float co = (float) Math.cos(r), si = (float) Math.sin(r);
            float g = dp(getContext(), 6), l = dp(getContext(), 10);
            peak.setColor(color);
            cv.drawLine(cx + co * (rad + g), cy + si * (rad + g), cx + co * (rad + g + l), cy + si * (rad + g + l), peak);
        }
    }

    /** The car from above with each tyre's pressure beside its wheel. */
    static final class TyreCar extends View {
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), glass = new Paint(Paint.ANTI_ALIAS_FLAG),
                wheel = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final String[] p = {"–", "–", "–", "–"};

        TyreCar(Context c) {
            super(c);
            body.setColor(MainActivity.CARD);
            glass.setColor(MainActivity.RAISED);
            wheel.setColor(MainActivity.SUB);
            num.setColor(MainActivity.TEXT);
            num.setTextSize(dp(c, 24) * c.getResources().getConfiguration().fontScale);
            num.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        }

        /** Lf Rf Lb Rb as shown text. */
        void set(String lf, String rf, String lb, String rb) {
            if (lf.equals(p[0]) && rf.equals(p[1]) && lb.equals(p[2]) && rb.equals(p[3])) return;
            p[0] = lf;
            p[1] = rf;
            p[2] = lb;
            p[3] = rb;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float cw = Math.min(w * 0.34f, h * 0.46f), ch = Math.min(h, cw * 2.15f);
            float cx = w / 2f, top = (h - ch) / 2f;
            float wl = cw * 0.16f, wh = ch * 0.17f;
            // wheels first, tucked under the body edge
            float[] wy = {top + ch * 0.13f, top + ch * 0.70f};
            for (float y : wy) {
                r.set(cx - cw / 2 - wl * 0.35f, y, cx - cw / 2 + wl * 0.65f, y + wh);
                cv.drawRoundRect(r, wl / 3, wl / 3, wheel);
                r.set(cx + cw / 2 - wl * 0.65f, y, cx + cw / 2 + wl * 0.35f, y + wh);
                cv.drawRoundRect(r, wl / 3, wl / 3, wheel);
            }
            r.set(cx - cw / 2, top, cx + cw / 2, top + ch);
            cv.drawRoundRect(r, cw * 0.42f, cw * 0.30f, body);
            // windscreen, roof glass, rear window
            float in = cw * 0.14f;
            r.set(cx - cw / 2 + in, top + ch * 0.25f, cx + cw / 2 - in, top + ch * 0.38f);
            cv.drawRoundRect(r, in, in, glass);
            r.set(cx - cw / 2 + in * 1.2f, top + ch * 0.42f, cx + cw / 2 - in * 1.2f, top + ch * 0.70f);
            cv.drawRoundRect(r, in * 0.6f, in * 0.6f, glass);
            r.set(cx - cw / 2 + in, top + ch * 0.74f, cx + cw / 2 - in, top + ch * 0.82f);
            cv.drawRoundRect(r, in, in, glass);

            float gap = dp(c, 18);
            Paint.FontMetrics fm = num.getFontMetrics();
            float mid = (fm.ascent + fm.descent) / 2f;
            for (int i = 0; i < 4; i++) {
                boolean left = i % 2 == 0;
                float y = wy[i / 2] + wh / 2f - mid;
                num.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
                cv.drawText(p[i], left ? cx - cw / 2 - wl * 0.35f - gap : cx + cw / 2 + wl * 0.35f + gap, y, num);
            }
        }
    }

    /** A small dial: the way in to the Live page from the menu. */
    static final class Dial extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Dial(Context c) {
            super(c);
            bg.setColor(MainActivity.CARD);
            line.setColor(MainActivity.SUB);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeWidth(dp(c, 1.6f));
        }

        @Override
        protected void onDraw(Canvas cv) {
            // the big dial in small: a ring of ticks, the first part lit
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            cv.drawCircle(w / 2, h / 2, s / 2, bg);
            float ro = s * 0.36f, ri = s * 0.27f, cy = h / 2 + s * 0.03f;
            int n = 13;
            for (int i = 0; i < n; i++) {
                double a = Math.toRadians(135 + 270.0 * i / (n - 1));
                line.setColor(i <= 5 ? MainActivity.TEXT : 0xFF4A4C52);
                float co = (float) Math.cos(a), si = (float) Math.sin(a);
                cv.drawLine(w / 2 + co * ri, cy + si * ri, w / 2 + co * ro, cy + si * ro, line);
            }
        }
    }
}
