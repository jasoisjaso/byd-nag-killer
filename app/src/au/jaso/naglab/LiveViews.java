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
        private int driveColor = MainActivity.TEXT;
        private float speedTarget = Float.NaN, speedShown = 0f, speedMax = 200f;
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ringBox = new RectF();
        {
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeCap(Paint.Cap.ROUND);
        }
        private boolean regenHigh;
        private String flash;
        private int flashColor;
        private long flashAt;
        static final long FLASH_MS = 1_800, SWEEP_MS = 900;

        /** The drive mode's colour for the lit drive run; High regen makes the regen side stronger. */
        void setTheme(int color, boolean high) {
            if (color == driveColor && high == regenHigh) return;
            driveColor = color;
            regenHigh = high;
            invalidate();
        }

        /** A mode or regen change: the ring sweeps once in the new colour and the name shows. */
        void flash(String text, int color) {
            flash = text;
            flashColor = color;
            flashAt = android.os.SystemClock.uptimeMillis();
            invalidate();
        }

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
        void setDrive(String speed, float speedKmh, String unitText, float kw, float peakOutKw, float peakInKw,
                      String kwText, String label) {
            charge = false;
            speedTarget = speedKmh;
            if (!Float.isNaN(speedKmh) && speedKmh > speedMax - 5) speedMax = 240f;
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

        /** Where a speed sits on the outer scale, in degrees. */
        float speedAngle(float v) {
            return START + SWEEP * Math.max(0, Math.min(1f, v / speedMax));
        }

        /**
         * Driving: the outer ring is the speedo (0 to 200 km/h, a tick every 5, figures every 20),
         * lit in the drive mode's colour up to the speed. Inside it a thin power ring: zero a
         * quarter of the way round, regen orange back toward the start, drive out in the mode's
         * colour, this drive's peaks marked. Plugged in: the outer ring is the battery.
         */
        @Override
        protected void onDraw(Canvas cv) {
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f + dp(c, 10);
            float rad = Math.min(w, h) / 2f - dp(c, 14);
            boolean anim = false;
            if (!Float.isNaN(target)) {   // ease like a needle, not in jumps
                shown += (target - shown) * 0.22f;
                if (Math.abs(target - shown) > 0.3f) anim = true;
                else shown = target;
            }
            if (!Float.isNaN(speedTarget)) {
                speedShown += (speedTarget - speedShown) * 0.22f;
                if (Math.abs(speedTarget - speedShown) > 0.2f) anim = true;
                else speedShown = speedTarget;
            }
            long ft = flash == null ? -1 : android.os.SystemClock.uptimeMillis() - flashAt;
            if (ft > FLASH_MS) {
                flash = null;
                ft = -1;
            }
            if (anim || ft >= 0) postInvalidateOnAnimation();
            float sweepP = ft >= 0 && ft < SWEEP_MS ? (float) ft / SWEEP_MS : -1f;

            // ---- outer scale: speed (driving) or battery (charging), as blocks that stack up
            // like a race car's lights: each one lights as the needle passes it, the newest
            // brightest, the run behind it settling a little.
            float outerV = charge ? (Float.isNaN(target) ? 0 : shown) : (Float.isNaN(speedTarget) ? 0 : speedShown);
            float outerMax = charge ? 100f : speedMax;
            int lit = charge ? MainActivity.ACCENT : driveColor;
            int segs = charge ? 40 : Math.round(outerMax / 5f);          // a block per 5 km/h
            float segSweep = SWEEP / segs, gapDeg = Math.min(1.4f, segSweep * 0.28f);
            float sw = rad * 0.075f, sr = rad - sw / 2f;
            ringBox.set(cx - sr, cy - sr, cx + sr, cy + sr);
            ring.setStrokeCap(Paint.Cap.BUTT);
            ring.setStrokeWidth(sw);
            float fracNow = Math.max(0, Math.min(1f, outerV / outerMax));
            for (int k = 0; k < segs; k++) {
                float f0 = k / (float) segs, f1 = (k + 1) / (float) segs;
                boolean on = outerV > 0.5f && f0 < fracNow;
                int col;
                if (on) {
                    float age = (fracNow - f1) * segs;            // blocks behind the newest
                    float dim = Math.max(0.55f, 1f - Math.max(0, age) * 0.06f);
                    col = scale(lit, dim);
                } else {
                    col = DIM;
                }
                if (sweepP >= 0 && f0 <= sweepP && f0 >= sweepP - 0.16f) col = flashColor;
                ring.setColor(col);
                cv.drawArc(ringBox, START + k * segSweep + gapDeg / 2, segSweep - gapDeg, false, ring);
            }
            // figures inside the blocks every 20 km/h (every 25 % plugged in)
            label.setTextSize(Math.max(dp(c, 13), rad * 0.058f));
            Paint.FontMetrics lf = label.getFontMetrics();
            int every = charge ? 25 : 20;
            for (int v = 0; v <= outerMax + 0.1f; v += every) {
                double r = Math.toRadians(START + SWEEP * v / outerMax);
                float lr = rad - sw - rad * 0.075f;
                label.setColor(v <= outerV && outerV > 0.5f ? MainActivity.TEXT : MainActivity.SUB);
                cv.drawText(String.valueOf(v), cx + (float) Math.cos(r) * lr,
                        cy + (float) Math.sin(r) * lr - (lf.ascent + lf.descent) / 2f, label);
            }
            // the leading edge glows
            if (outerV > 0.5f) {
                double r = Math.toRadians(START + SWEEP * fracNow);
                float tx = cx + (float) Math.cos(r) * sr, ty = cy + (float) Math.sin(r) * sr, gr = rad * 0.15f;
                glow.setShader(new android.graphics.RadialGradient(tx, ty, gr,
                        (lit & 0x00FFFFFF) | 0x77000000, lit & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(tx, ty, gr, glow);
                glow.setShader(null);
            }

            // ---- inner power ring (driving only), also in blocks: regen orange back from zero,
            // drive out in the mode's colour, the last blocks red when you're near full power.
            if (!charge) {
                float pr = rad * 0.70f, pw = rad * 0.05f;
                ringBox.set(cx - pr, cy - pr, cx + pr, cy + pr);
                ring.setStrokeWidth(pw);
                int pSegs = 48;
                float ps = SWEEP / pSegs, pg = Math.min(1.6f, ps * 0.3f);
                float za = angle(0), pa = Float.isNaN(target) ? za : angle(shown);
                for (int k = 0; k < pSegs; k++) {
                    float a0 = START + k * ps, a1 = a0 + ps, am = (a0 + a1) / 2f;
                    boolean regenSide = am < za;
                    boolean on = !Float.isNaN(target) && Math.abs(shown) >= 0.5f
                            && (shown >= 0 ? am > za && a0 < pa : am < za && a1 > pa);
                    int col;
                    if (on) {
                        if (regenSide) col = MainActivity.ACCENT;
                        else col = (am - START) / SWEEP > 0.88f ? 0xFFFF3B30 : driveColor;
                    } else {
                        col = regenSide ? (regenHigh ? 0xFF4A3220 : 0xFF2E241C) : 0xFF1E2024;
                    }
                    ring.setColor(col);
                    cv.drawArc(ringBox, a0 + pg / 2, ps - pg, false, ring);
                }
                // zero, and this drive's peaks
                tick.setStrokeWidth(dp(c, 2.5f));
                tick.setColor(MainActivity.TEXT);
                radial(cv, cx, cy, pr - pw, pr + pw, za);
                tick.setColor(MainActivity.SUB);
                if (peakOut > 1f) radial(cv, cx, cy, pr + pw * 0.8f, pr + pw * 1.9f, angle(peakOut));
                tick.setColor(REGEN_DIM);
                if (peakIn > 1f) radial(cv, cx, cy, pr + pw * 0.8f, pr + pw * 1.9f, angle(-peakIn));
            }

            // ---- a change: the new mode's name over the middle, fading in and out
            float al = 0f;
            if (ft >= 0) {
                al = ft < 200 ? ft / 200f : ft > FLASH_MS - 500 ? (FLASH_MS - ft) / 500f : 1f;
                mid.setColor(flashColor);
                mid.setAlpha(Math.round(255 * al));
                mid.setTextSize(rad * 0.15f);
                mid.setLetterSpacing(0.15f);
                cv.drawText(flash.toUpperCase(java.util.Locale.ROOT), cx, cy + rad * 0.05f, mid);
                mid.setLetterSpacing(0f);
                mid.setAlpha(255);
            }
            big.setAlpha(Math.round(255 * (1f - al)));
            small.setAlpha(Math.round(255 * (1f - al)));

            // ---- the middle: speed (or charging kW), and the power figure in the gap
            big.setTextSize(rad * 0.42f);
            Paint.FontMetrics fm = big.getFontMetrics();
            float base = cy - (fm.ascent + fm.descent) / 2f - rad * 0.06f;
            cv.drawText(centre, cx, base, big);
            small.setTextSize(Math.max(dp(c, 15), rad * 0.07f));
            cv.drawText(unit, cx, base + rad * 0.15f, small);
            float fy = cy + rad * 0.78f;
            mid.setTextSize(Math.max(dp(c, 20), rad * 0.11f));
            mid.setColor(footRegen ? MainActivity.ACCENT : charge ? MainActivity.TEXT : driveColor);
            cv.drawText(foot, cx, fy, mid);
            small.setTextSize(Math.max(dp(c, 13), rad * 0.06f));
            cv.drawText(footLabel, cx, fy + rad * 0.12f, small);
            small.setAlpha(255);
            big.setAlpha(255);
        }

        private static int scale(int c, float k) {
            int r = Math.round(((c >> 16) & 0xFF) * k), g = Math.round(((c >> 8) & 0xFF) * k), b = Math.round((c & 0xFF) * k);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }

        private void radial(Canvas cv, float cx, float cy, float r0, float r1, float a) {
            double r = Math.toRadians(a);
            float co = (float) Math.cos(r), si = (float) Math.sin(r);
            cv.drawLine(cx + co * r0, cy + si * r0, cx + co * r1, cy + si * r1, tick);
        }

    }

    /**
     * The car from above, the way a premium cluster draws it: a smooth body with a glass roof,
     * the driven axle lit by what the motor is doing (drive colour out, orange back), and each
     * tyre's pressure beside its wheel with its temperature under it when the car gave one.
     */
    static final class TyreCar extends View {
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), glass = new Paint(Paint.ANTI_ALIAS_FLAG),
                wheel = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG),
                sub = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
                edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final android.graphics.Path path = new android.graphics.Path();
        private final String[] p = {"–", "–", "–", "–"}, t = {null, null, null, null};
        private float kw = Float.NaN;
        private boolean awd;
        private int driveColor = MainActivity.TEXT;

        TyreCar(Context c) {
            super(c);
            float fs = c.getResources().getConfiguration().fontScale;
            glass.setColor(0xFF0E0F11);
            wheel.setColor(0xFF2A2C31);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(dp(c, 1.2f));
            edge.setColor(0xFF3A3D44);
            num.setColor(MainActivity.TEXT);
            num.setTextSize(dp(c, 26) * fs);
            num.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            sub.setColor(MainActivity.SUB);
            sub.setTextSize(dp(c, 14) * fs);
        }

        /** Lf Rf Lb Rb pressures as shown text; temperatures as text or null (not known). */
        void set(String[] pressure, String[] temp) {
            boolean same = true;
            for (int i = 0; i < 4; i++) {
                same &= pressure[i].equals(p[i]) && java.util.Objects.equals(temp[i], t[i]);
                p[i] = pressure[i];
                t[i] = temp[i];
            }
            if (!same) invalidate();
        }

        void setDrive(float kwNow, boolean allWheel, int color) {
            boolean moved = Float.isNaN(kw) != Float.isNaN(kwNow) || Math.abs(kwNow - kw) >= 1f;
            if (!moved && awd == allWheel && color == driveColor) return;
            kw = kwNow;
            awd = allWheel;
            driveColor = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float ch = Math.min(h - dp(c, 8), w * 0.62f), cw = ch * 0.44f;
            float cx = w / 2f, top = (h - ch) / 2f, l = cx - cw / 2, rt = cx + cw / 2;
            float wl = cw * 0.15f, wh = ch * 0.155f;
            float[] wy = {top + ch * 0.15f, top + ch * 0.69f};

            // the motors: a soft light on the driven axle(s)
            if (!Float.isNaN(kw) && Math.abs(kw) >= 2f) {
                int col = kw < 0 ? MainActivity.ACCENT : driveColor;
                float k = Math.min(1f, Math.abs(kw) / 150f);
                int a = Math.round(40 + 120 * k);
                for (int axle = awd ? 0 : 1; axle < 2; axle++) {
                    float gy = wy[axle] + wh / 2f, gr = cw * (0.75f + 0.35f * k);
                    glow.setShader(new android.graphics.RadialGradient(cx, gy, gr,
                            (col & 0x00FFFFFF) | (a << 24), col & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawCircle(cx, gy, gr, glow);
                }
                glow.setShader(null);
            }

            // wheels, tucked under the body
            for (int axle = 0; axle < 2; axle++) {
                boolean driven = axle == 1 || awd;
                boolean lit = driven && !Float.isNaN(kw) && Math.abs(kw) >= 2f;
                wheel.setColor(lit ? (kw < 0 ? 0xFF7A4A24 : 0xFF55585F) : 0xFF2A2C31);
                float y = wy[axle];
                r.set(l - wl * 0.45f, y, l + wl * 0.55f, y + wh);
                cv.drawRoundRect(r, wl * 0.35f, wl * 0.35f, wheel);
                r.set(rt - wl * 0.55f, y, rt + wl * 0.45f, y + wh);
                cv.drawRoundRect(r, wl * 0.35f, wl * 0.35f, wheel);
            }

            // body: a rounded nose, the waist pulled in a little between the arches, a fuller tail
            path.reset();
            float nose = top, tail = top + ch;
            path.moveTo(cx, nose);
            path.cubicTo(rt - cw * 0.08f, nose, rt, nose + ch * 0.05f, rt, nose + ch * 0.14f);
            path.cubicTo(rt + cw * 0.015f, top + ch * 0.35f, rt - cw * 0.02f, top + ch * 0.55f, rt, top + ch * 0.68f);
            path.cubicTo(rt, tail - ch * 0.08f, rt - cw * 0.06f, tail, cx, tail);
            path.cubicTo(l + cw * 0.06f, tail, l, tail - ch * 0.08f, l, top + ch * 0.68f);
            path.cubicTo(l + cw * 0.02f, top + ch * 0.55f, l - cw * 0.015f, top + ch * 0.35f, l, nose + ch * 0.14f);
            path.cubicTo(l, nose + ch * 0.05f, l + cw * 0.08f, nose, cx, nose);
            path.close();
            body.setShader(new android.graphics.LinearGradient(l, 0, rt, 0,
                    new int[]{0xFF25272B, 0xFF33363C, 0xFF25272B}, null, android.graphics.Shader.TileMode.CLAMP));
            cv.drawPath(path, body);
            cv.drawPath(path, edge);
            // mirrors
            r.set(l - cw * 0.10f, top + ch * 0.27f, l + cw * 0.02f, top + ch * 0.31f);
            cv.drawRoundRect(r, cw * 0.03f, cw * 0.03f, wheel);
            r.set(rt - cw * 0.02f, top + ch * 0.27f, rt + cw * 0.10f, top + ch * 0.31f);
            cv.drawRoundRect(r, cw * 0.03f, cw * 0.03f, wheel);
            // windscreen into a glass roof, and the rear window
            float in = cw * 0.13f;
            path.reset();
            path.moveTo(l + in * 1.3f, top + ch * 0.30f);
            path.quadTo(cx, top + ch * 0.24f, rt - in * 1.3f, top + ch * 0.30f);
            path.lineTo(rt - in, top + ch * 0.70f);
            path.quadTo(cx, top + ch * 0.73f, l + in, top + ch * 0.70f);
            path.close();
            cv.drawPath(path, glass);
            r.set(l + in * 1.2f, top + ch * 0.79f, rt - in * 1.2f, top + ch * 0.86f);
            cv.drawRoundRect(r, in * 0.6f, in * 0.6f, glass);

            // pressures beside the wheels, temperatures under them
            float gap = dp(c, 22);
            Paint.FontMetrics fm = num.getFontMetrics();
            for (int i = 0; i < 4; i++) {
                boolean left = i % 2 == 0;
                float x = left ? l - wl * 0.45f - gap : rt + wl * 0.45f + gap;
                float y = wy[i / 2] + wh / 2f - (fm.ascent + fm.descent) / 2f - (t[i] != null ? dp(c, 9) : 0);
                num.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
                sub.setTextAlign(num.getTextAlign());
                cv.drawText(p[i], x, y, num);
                if (t[i] != null) cv.drawText(t[i], x, y + dp(c, 22), sub);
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
