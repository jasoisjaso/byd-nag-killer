package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * One round instrument for the Live page (#53), drawn like a premium cluster's: a 270 degree
 * ring of blocks that stack up from a zero point as the value climbs, the newest block brightest,
 * a soft light on the leading edge, figures inside the ring. Below zero (regen) the blocks fill
 * back the other way in orange; near the top they turn red. The middle holds the main figure,
 * the top a short status (gear strip, or mode and regen), the bottom one or two lines.
 * Everything is set from outside; the dial only draws and eases.
 */
final class LiveDial extends View {
    static final float START = 135f, SWEEP = 270f;
    private static final int DIM = 0xFF24262B, DIM_NEG = 0xFF2E241C, DIM_NEG_STRONG = 0xFF4A3220, RED = 0xFFFF3B30;

    private final Paint seg = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG),
            big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG),
            mid = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
            pill = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    // scale
    private float min = 0, max = 200, zero = 0, step = 5, labelEvery = 20, redFrom = Float.NaN;
    private boolean negStrong, labelAbs = true;
    private int color = MainActivity.TEXT;
    // value
    private float target = Float.NaN, shown = 0, peakHi = Float.NaN, peakLo = Float.NaN;
    // words
    private String centre = "–", unit = "", centreLabel = "", bottom1 = "", bottom2 = "";
    private int centreLabelColor = MainActivity.SUB, bottom1Color = MainActivity.TEXT;
    private String top1 = "", top2 = "";
    private int top1Color = MainActivity.TEXT, top2Color = MainActivity.SUB;
    private boolean top2Pill;
    private String[] gears;
    private int gearOn = -1;
    // a change: one sweep round and a name over the middle
    private String flash;
    private int flashColor;
    private long flashAt;
    static final long FLASH_MS = 1_800, SWEEP_MS = 900;

    LiveDial(Context c) {
        super(c);
        seg.setStyle(Paint.Style.STROKE);
        seg.setStrokeCap(Paint.Cap.BUTT);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        big.setColor(MainActivity.TEXT);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        big.setLetterSpacing(-0.02f);
        small.setTextAlign(Paint.Align.CENTER);
        small.setColor(MainActivity.SUB);
        mid.setTextAlign(Paint.Align.CENTER);
        mid.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mark.setStrokeCap(Paint.Cap.ROUND);
        glow.setStyle(Paint.Style.FILL);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /** The scale: min..max, filling from zero, a block every step, a figure every labelEvery,
     *  red from redFrom (NaN = none). */
    void scale(float min, float max, float zero, float step, float labelEvery, float redFrom) {
        if (min == this.min && max == this.max && zero == this.zero && step == this.step
                && labelEvery == this.labelEvery && (redFrom == this.redFrom || Float.isNaN(redFrom) && Float.isNaN(this.redFrom))) return;
        this.min = min;
        this.max = max;
        this.zero = zero;
        this.step = step;
        this.labelEvery = labelEvery;
        this.redFrom = redFrom;
        invalidate();
    }

    void look(int color, boolean negStrong) {
        this.color = color;
        this.negStrong = negStrong;
        invalidate();
    }

    void value(float v, float peakHi, float peakLo) {
        target = v;
        this.peakHi = peakHi;
        this.peakLo = peakLo;
        invalidate();
    }

    void centre(String num, String unit, String label, int labelColor) {
        centre = num;
        this.unit = unit;
        centreLabel = label;
        centreLabelColor = labelColor;
        invalidate();
    }

    void bottom(String line1, int color1, String line2) {
        bottom1 = line1;
        bottom1Color = color1;
        bottom2 = line2;
        invalidate();
    }

    /** Top: a word (e.g. the drive mode) and under it a second (e.g. regen level), optionally in a pill. */
    void top(String t1, int c1, String t2, int c2, boolean pill2) {
        gears = null;
        top1 = t1;
        top1Color = c1;
        top2 = t2;
        top2Color = c2;
        top2Pill = pill2;
        invalidate();
    }

    /** Top: a gear strip with one lit. */
    void gears(String[] g, int on) {
        gears = g;
        gearOn = on;
        invalidate();
    }

    void flash(String text, int color) {
        flash = text;
        flashColor = color;
        flashAt = SystemClock.uptimeMillis();
        invalidate();
    }

    private float angle(float v) {
        return START + SWEEP * (Math.max(min, Math.min(max, v)) - min) / (max - min);
    }

    private static int scaleColor(int c, float k) {
        int r = Math.round(((c >> 16) & 0xFF) * k), g = Math.round(((c >> 8) & 0xFF) * k), b = Math.round((c & 0xFF) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f + dp(8);
        float rad = Math.min(w, h) / 2f - dp(10);
        boolean anim = false;
        if (!Float.isNaN(target)) {
            shown += (target - shown) * 0.22f;
            if (Math.abs(target - shown) > (max - min) / 1000f) anim = true;
            else shown = target;
        }
        long ft = flash == null ? -1 : SystemClock.uptimeMillis() - flashAt;
        if (ft > FLASH_MS) {
            flash = null;
            ft = -1;
        }
        if (anim || ft >= 0) postInvalidateOnAnimation();
        float sweepP = ft >= 0 && ft < SWEEP_MS ? (float) ft / SWEEP_MS : -1f;

        // ---- the blocks
        int segs = Math.max(8, Math.round((max - min) / step));
        float segSweep = SWEEP / segs, gap = Math.min(1.5f, segSweep * 0.28f);
        float sw = rad * 0.085f, sr = rad - sw / 2f;
        box.set(cx - sr, cy - sr, cx + sr, cy + sr);
        seg.setStrokeWidth(sw);
        boolean has = !Float.isNaN(target) && Math.abs(shown - zero) >= step * 0.1f;
        float za = angle(zero), va = has ? angle(shown) : za;
        float lo = Math.min(za, va), hi = Math.max(za, va);
        boolean neg = has && shown < zero;
        for (int k = 0; k < segs; k++) {
            float a0 = START + k * segSweep, a1 = a0 + segSweep, am = (a0 + a1) / 2f;
            float v = min + (max - min) * (am - START) / SWEEP;
            boolean negSide = v < zero;
            boolean on = has && am > lo && am < hi + segSweep * 0.5f && (neg ? a1 > va : a0 < va);
            int col;
            if (on) {
                int base = negSide ? MainActivity.ACCENT : !Float.isNaN(redFrom) && v >= redFrom ? RED : color;
                float behind = Math.abs(va - am) / segSweep;       // blocks between this one and the newest
                col = scaleColor(base, Math.max(0.55f, 1f - behind * 0.05f));
            } else {
                col = negSide ? (negStrong ? DIM_NEG_STRONG : DIM_NEG) : DIM;
            }
            if (sweepP >= 0) {
                float f = (am - START) / SWEEP;
                if (f <= sweepP && f >= sweepP - 0.16f) col = flashColor;
            }
            seg.setColor(col);
            cv.drawArc(box, a0 + gap / 2, segSweep - gap, false, seg);
        }
        // figures inside the ring
        label.setTextSize(Math.max(dp(12), rad * 0.062f));
        Paint.FontMetrics lf = label.getFontMetrics();
        float lr = rad - sw - rad * 0.085f;
        for (float v = (float) (Math.ceil(min / labelEvery) * labelEvery); v <= max + 0.01f; v += labelEvery) {
            double r = Math.toRadians(angle(v));
            boolean lit = has && angle(v) >= lo - 0.5f && angle(v) <= hi + 0.5f;
            label.setColor(lit ? MainActivity.TEXT : v < zero ? 0xFF6B4A2E : MainActivity.SUB);
            String t = String.valueOf(Math.round(labelAbs ? Math.abs(v) : v));
            cv.drawText(t, cx + (float) Math.cos(r) * lr, cy + (float) Math.sin(r) * lr - (lf.ascent + lf.descent) / 2f, label);
        }
        // zero mark when the scale goes below it, and the held peaks just outside
        mark.setStrokeWidth(dp(3));
        if (min < zero) {
            mark.setColor(MainActivity.TEXT);
            radial(cv, cx, cy, rad - sw - dp(2), rad + dp(3), za);
        }
        mark.setColor(MainActivity.SUB);
        if (!Float.isNaN(peakHi) && peakHi > zero + step) radial(cv, cx, cy, rad + dp(4), rad + dp(12), angle(peakHi));
        mark.setColor(0xFF8A5A30);
        if (!Float.isNaN(peakLo) && peakLo < zero - step) radial(cv, cx, cy, rad + dp(4), rad + dp(12), angle(peakLo));
        // the leading edge glows
        if (has) {
            int gc = neg ? MainActivity.ACCENT : color;
            double r = Math.toRadians(va);
            float tx = cx + (float) Math.cos(r) * sr, ty = cy + (float) Math.sin(r) * sr, gr = rad * 0.16f;
            glow.setShader(new android.graphics.RadialGradient(tx, ty, gr,
                    (gc & 0x00FFFFFF) | 0x77000000, gc & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
            cv.drawCircle(tx, ty, gr, glow);
            glow.setShader(null);
        }

        // ---- a change: the new name over the middle
        float al = 0f;
        if (ft >= 0) {
            al = ft < 200 ? ft / 200f : ft > FLASH_MS - 500 ? (FLASH_MS - ft) / 500f : 1f;
            mid.setColor(flashColor);
            mid.setAlpha(Math.round(255 * al));
            mid.setTextSize(rad * 0.14f);
            mid.setLetterSpacing(0.15f);
            cv.drawText(flash.toUpperCase(java.util.Locale.ROOT), cx, cy + rad * 0.05f, mid);
            mid.setLetterSpacing(0f);
        }
        int fade = Math.round(255 * (1f - al));

        // ---- top
        float ty = cy - rad * 0.42f;
        if (gears != null) {
            mid.setTextSize(Math.max(dp(16), rad * 0.085f));
            float gw = rad * 0.15f, x0 = cx - gw * (gears.length - 1) / 2f;
            for (int i = 0; i < gears.length; i++) {
                boolean on = i == gearOn;
                if (on) {
                    pill.setColor(MainActivity.TEXT);
                    pill.setAlpha(fade);
                    box.set(x0 + i * gw - gw * 0.36f, ty - rad * 0.085f, x0 + i * gw + gw * 0.36f, ty + rad * 0.04f);
                    cv.drawRoundRect(box, dp(8), dp(8), pill);
                }
                mid.setColor(on ? MainActivity.BG : MainActivity.SUB);
                mid.setAlpha(fade);
                cv.drawText(gears[i], x0 + i * gw, ty, mid);
            }
        } else {
            mid.setTextSize(Math.max(dp(16), rad * 0.08f));
            mid.setLetterSpacing(0.14f);
            mid.setColor(top1Color);
            mid.setAlpha(fade);
            cv.drawText(top1.toUpperCase(java.util.Locale.ROOT), cx, ty - rad * 0.04f, mid);
            mid.setLetterSpacing(0f);
            if (!top2.isEmpty()) {
                small.setTextSize(Math.max(dp(13), rad * 0.06f));
                small.setColor(top2Color);
                small.setAlpha(fade);
                float y2 = ty + rad * 0.08f;
                if (top2Pill) {
                    float tw = small.measureText(top2) / 2f + rad * 0.05f;
                    pill.setStyle(Paint.Style.STROKE);
                    pill.setStrokeWidth(dp(1.5f));
                    pill.setColor(top2Color);
                    pill.setAlpha(fade);
                    box.set(cx - tw, y2 - rad * 0.075f, cx + tw, y2 + rad * 0.035f);
                    cv.drawRoundRect(box, rad * 0.06f, rad * 0.06f, pill);
                    pill.setStyle(Paint.Style.FILL);
                }
                cv.drawText(top2, cx, y2, small);
            }
        }

        // ---- middle
        big.setTextSize(rad * 0.40f);
        big.setAlpha(fade);
        Paint.FontMetrics fm = big.getFontMetrics();
        float base = cy - (fm.ascent + fm.descent) / 2f + rad * 0.02f;
        cv.drawText(centre, cx, base, big);
        small.setTextSize(Math.max(dp(14), rad * 0.068f));
        small.setColor(centreLabelColor);
        small.setAlpha(fade);
        cv.drawText(unit.isEmpty() ? centreLabel : centreLabel.isEmpty() ? unit : unit + "  ·  " + centreLabel,
                cx, base + rad * 0.15f, small);

        // ---- bottom, in the ring's open gap
        float by = cy + rad * 0.66f;
        mid.setTextSize(Math.max(dp(18), rad * 0.095f));
        mid.setColor(bottom1Color);
        mid.setAlpha(255);
        cv.drawText(bottom1, cx, by, mid);
        small.setTextSize(Math.max(dp(13), rad * 0.058f));
        small.setColor(MainActivity.SUB);
        small.setAlpha(255);
        cv.drawText(bottom2, cx, by + rad * 0.12f, small);
        big.setAlpha(255);
    }

    private void radial(Canvas cv, float cx, float cy, float r0, float r1, float a) {
        double r = Math.toRadians(a);
        float co = (float) Math.cos(r), si = (float) Math.sin(r);
        cv.drawLine(cx + co * r0, cy + si * r0, cx + co * r1, cy + si * r1, mark);
    }
}
