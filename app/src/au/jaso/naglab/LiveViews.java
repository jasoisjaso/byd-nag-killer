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
            line.setStrokeWidth(dp(c, 2));
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            cv.drawCircle(w / 2, h / 2, s / 2, bg);
            float rr = s * 0.27f, cy = h / 2 + s * 0.06f;
            r.set(w / 2 - rr, cy - rr, w / 2 + rr, cy + rr);
            cv.drawArc(r, 150, 240, false, line);
            double a = Math.toRadians(-50);
            cv.drawLine(w / 2, cy, (float) (w / 2 + Math.cos(a) * rr * 0.8), (float) (cy + Math.sin(a) * rr * 0.8), line);
        }
    }
}
