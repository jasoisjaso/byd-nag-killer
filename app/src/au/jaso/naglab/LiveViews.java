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
     * Power, centre zero. Regen (energy going in) fills orange to the left, drive fills white to
     * the right. The left third is for regen, the right two thirds for drive, the way the
     * figures actually spread. NaN = no reading: track only.
     */
    static final class PowerBar extends View {
        static final float REGEN_MAX = 100f, DRIVE_MAX = 250f;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float kw = Float.NaN, shown = 0f;

        PowerBar(Context c) {
            super(c);
            track.setColor(MainActivity.CARD);
        }

        /** Drive positive, regen negative. */
        void set(float v) {
            kw = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), rad = h / 2f;
            float zero = w / 3f;
            r.set(0, 0, w, h);
            cv.drawRoundRect(r, rad, rad, track);
            if (!Float.isNaN(kw)) {
                // ease toward the reading so the bar moves like a needle, not in jumps
                shown += (kw - shown) * 0.35f;
                if (Math.abs(kw - shown) > 0.2f) postInvalidateOnAnimation();
                else shown = kw;
                if (shown < 0) {
                    float x = zero * Math.min(1f, -shown / REGEN_MAX);
                    fill.setColor(MainActivity.ACCENT);
                    r.set(zero - x, 0, zero, h);
                } else {
                    float x = (w - zero) * Math.min(1f, shown / DRIVE_MAX);
                    fill.setColor(MainActivity.TEXT);
                    r.set(zero, 0, zero + x, h);
                }
                if (r.width() > 0.5f) cv.drawRoundRect(r, rad, rad, fill);
            }
            fill.setColor(MainActivity.SUB);
            float t = dp(getContext(), 2);
            cv.drawRect(zero - t / 2, -t, zero + t / 2, h + t, fill);   // the zero mark
        }
    }

    /**
     * The main instrument: one round dial. A ring of fine ticks that light up with power, zero a
     * third of the way round; drive lights white clockwise, regen lights orange back the other
     * way. Speed sits in the middle, the power figure in the gap at the bottom. Plugged in, the
     * ring is the battery filling orange and the middle is the charging kW.
     */
    static final class Gauge extends View {
        static final int TICKS = 73;               // 270 degrees, a tick every 3.75
        static final float START = 135f, SWEEP = 270f;
        static final int ZERO = 24;                // regen 0..24, drive 24..72
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), big = new Paint(Paint.ANTI_ALIAS_FLAG),
                small = new Paint(Paint.ANTI_ALIAS_FLAG), mid = new Paint(Paint.ANTI_ALIAS_FLAG),
                disc = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean charge;
        private String centre = "–", unit = "", foot = "", footLabel = "";
        /** Drive: power kW (drive +, regen -). Charge: battery percent. NaN = nothing lit. */
        private float target = Float.NaN, shown = 0f;

        Gauge(Context c) {
            super(c);
            float fs = c.getResources().getConfiguration().fontScale;
            tick.setStrokeCap(Paint.Cap.ROUND);
            big.setColor(MainActivity.TEXT);
            big.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
            big.setTextAlign(Paint.Align.CENTER);
            big.setLetterSpacing(-0.02f);
            small.setColor(MainActivity.SUB);
            small.setTextAlign(Paint.Align.CENTER);
            small.setTextSize(dp(c, 18) * fs);
            mid.setColor(MainActivity.TEXT);
            mid.setTextAlign(Paint.Align.CENTER);
            mid.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            mid.setTextSize(dp(c, 24) * fs);
            disc.setColor(0xFF17181B);
            glow.setStyle(Paint.Style.FILL);
        }

        void setDrive(String speed, String unitText, float kw, String kwText, String label) {
            charge = false;
            centre = speed;
            unit = unitText;
            foot = kwText;
            footLabel = label;
            target = kw;
            invalidate();
        }

        void setCharge(String kwText, String unitText, int soc, String footText, String label) {
            charge = true;
            centre = kwText;
            unit = unitText;
            foot = footText;
            footLabel = label;
            target = soc < 0 ? Float.NaN : soc;
            invalidate();
        }

        /** How many ticks are lit, from where, and in which colour. */
        private int[] lit(float v) {
            if (Float.isNaN(v)) return new int[]{0, -1, 0};
            if (charge) return new int[]{0, Math.round((TICKS - 1) * Math.max(0, Math.min(100, v)) / 100f), 1};
            if (v >= 0) {
                int n = Math.round((TICKS - 1 - ZERO) * Math.min(1f, v / PowerBar.DRIVE_MAX));
                return new int[]{ZERO, ZERO + n, 0};
            }
            int n = Math.round(ZERO * Math.min(1f, -v / PowerBar.REGEN_MAX));
            return new int[]{ZERO - n, ZERO, 1};
        }

        @Override
        protected void onDraw(Canvas cv) {
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f + dp(c, 6);
            float rad = Math.min(w, h) / 2f - dp(c, 6);
            if (!Float.isNaN(target)) {   // ease like a needle, not in jumps
                shown += (target - shown) * 0.25f;
                if (Math.abs(target - shown) > 0.3f) postInvalidateOnAnimation();
                else shown = target;
            }
            int[] on = lit(Float.isNaN(target) ? Float.NaN : shown);
            int hot = on[2] == 1 ? MainActivity.ACCENT : MainActivity.TEXT;

            // the face: a slightly lifted disc, tone not border
            cv.drawCircle(cx, cy, rad * 0.80f, disc);

            float outer = rad, len = rad * 0.075f, lenMajor = rad * 0.13f;
            for (int i = 0; i < TICKS; i++) {
                double a = Math.toRadians(START + SWEEP * i / (TICKS - 1));
                boolean major = (i - ZERO) % 8 == 0;
                boolean isOn = i >= on[0] && i <= on[1] && on[1] >= 0 && !(i == on[0] && on[0] == on[1] && !charge);
                float l = major || i == ZERO && !charge ? lenMajor : len;
                tick.setStrokeWidth(dp(c, major ? 3f : 2f));
                tick.setColor(isOn ? hot : (major ? 0xFF4A4C52 : MainActivity.RAISED));
                float co = (float) Math.cos(a), si = (float) Math.sin(a);
                cv.drawLine(cx + co * (outer - l), cy + si * (outer - l), cx + co * outer, cy + si * outer, tick);
            }
            // the tip of the lit run gets a soft light, so the eye finds it at a glance
            if (on[1] >= 0 && on[1] != on[0]) {
                int tipI = on[2] == 1 && !charge ? on[0] : on[1];
                double a = Math.toRadians(START + SWEEP * tipI / (TICKS - 1));
                float tx = cx + (float) Math.cos(a) * (outer - lenMajor / 2), ty = cy + (float) Math.sin(a) * (outer - lenMajor / 2);
                glow.setShader(new android.graphics.RadialGradient(tx, ty, rad * 0.16f,
                        (hot & 0x00FFFFFF) | 0x55000000, hot & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(tx, ty, rad * 0.16f, glow);
                glow.setShader(null);
            }

            // centre figure
            big.setTextSize(rad * 0.62f);
            Paint.FontMetrics fm = big.getFontMetrics();
            float base = cy - (fm.ascent + fm.descent) / 2f - rad * 0.06f;
            cv.drawText(centre, cx, base, big);
            small.setTextSize(Math.max(dp(c, 16), rad * 0.085f));
            cv.drawText(unit, cx, base + rad * 0.17f, small);

            // the gap at the bottom: power (driving) or battery (charging)
            float fy = cy + rad * 0.78f;
            mid.setTextSize(Math.max(dp(c, 20), rad * 0.11f));
            cv.drawText(foot, cx, fy, mid);
            small.setTextSize(Math.max(dp(c, 14), rad * 0.07f));
            cv.drawText(footLabel, cx, fy + rad * 0.12f, small);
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
