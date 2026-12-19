package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * The Live page's battery preheat button (#69, PreheatControl), in the top bar beside the
 * settings button. The battery sign is the dash's (PreheatChip.sign), so the page and the dash
 * say it the same way: grey when the car says it isn't needed, white when it's offered, amber
 * and breathing while it warms, a white tick when it's ready. Gone when the car can't do it.
 */
final class PreheatButton extends View {
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int look = PreheatControl.HIDDEN;
    private boolean armed, busy;

    PreheatButton(Context c) {
        super(c);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setClickable(true);
        setVisibility(GONE);
    }

    /** What the car says now (PreheatControl.look), whether it's waiting for the second tap,
     *  and whether a command is on its way. */
    void set(int look, boolean armed, boolean busy) {
        if (look == this.look && armed == this.armed && busy == this.busy) return;
        this.look = look;
        this.armed = armed;
        this.busy = busy;
        setVisibility(look == PreheatControl.HIDDEN ? GONE : VISIBLE);
        setContentDescription(Words.t(word()));
        requestLayout();   // the words, and so the width, change with the state
        invalidate();
    }

    int look() {
        return look;
    }

    private String word() {
        switch (look) {
            case PreheatControl.WARMING: return "preheat_stop_hint";
            case PreheatControl.READY: return "preheat_ready";
            default: return armed ? "preheat_confirm" : "preheat_btn";
        }
    }

    /** The words on the button (shorter than the description while warming). */
    private String label() {
        if (look == PreheatControl.WARMING) return Words.t("preheat_warming");
        return Words.t(word());
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        float d = getResources().getDisplayMetrics().density;
        text.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
        float w = 16 * d + 38 * d + 10 * d + text.measureText(label()) + 18 * d;
        setMeasuredDimension(resolveSize(Math.round(w), wSpec), resolveSize(Math.round(48 * d), hSpec));
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density, h = getHeight(), w = getWidth();
        boolean warm = look == PreheatControl.WARMING, dim = look == PreheatControl.NOT_NEEDED;
        float b = PreheatChip.breath(SystemClock.uptimeMillis());
        int col = warm ? PreheatChip.AMBER : dim ? 0xFF6B7078 : armed ? PreheatChip.AMBER : PreheatChip.READY_COL;
        RectF r = new RectF(d, d, w - d, h - d);
        fill.setShader(null);
        fill.setColor(armed ? 0xFF2A1F12 : MainActivity.RAISED);
        c.drawRoundRect(r, dp(10), dp(10), fill);
        if (warm || armed) {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(1.5f * d);
            stroke.setColor(PreheatChip.alpha(PreheatChip.AMBER, armed ? 200 : Math.round(80 + 120 * b)));
            c.drawRoundRect(r, dp(10), dp(10), stroke);
        }
        int signState = look == PreheatControl.READY ? Preheat.READY : Preheat.WARMING;
        int save = c.save();
        if (!warm && look != PreheatControl.READY) {
            // offered / not needed: the plain battery in the button's colour, no heat lines lit
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2 * d);
            stroke.setColor(col);
            float sh = 18 * d, sw = sh * 1.75f, cx = 16 * d + 19 * d, cy = h / 2;
            RectF body = new RectF(cx - sw / 2, cy - sh / 2, cx + sw / 2 - sh * 0.18f, cy + sh / 2);
            c.drawRoundRect(body, sh * 0.18f, sh * 0.18f, stroke);
            fill.setColor(col);
            c.drawRoundRect(new RectF(body.right + 1.2f * d, cy - sh * 0.2f, body.right + 1.2f * d + sh * 0.14f, cy + sh * 0.2f),
                    sh * 0.05f, sh * 0.05f, fill);
            if (!dim) {   // a hint of heat: one line, the sign it becomes
                android.graphics.Path p = new android.graphics.Path();
                float x = body.centerX(), top = body.top + sh * 0.22f, bot = body.bottom - sh * 0.22f, amp = sh * 0.08f;
                p.moveTo(x, bot);
                p.cubicTo(x + amp * 2, bot - (bot - top) * 0.33f, x - amp * 2, bot - (bot - top) * 0.66f, x, top);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                c.drawPath(p, stroke);
                stroke.setStrokeCap(Paint.Cap.BUTT);
            }
        } else {
            PreheatChip.sign(c, stroke, fill, 16 * d + 19 * d, h / 2, 18 * d, signState, b);
        }
        c.restoreToCount(save);
        text.setTextSize(16 * getResources().getDisplayMetrics().scaledDensity);
        text.setColor(dim ? 0xFF8E939A : warm || armed ? 0xFFF4F5F7 : PreheatChip.READY_COL);
        text.setAlpha(busy ? 140 : 255);
        Paint.FontMetrics fm = text.getFontMetrics();
        String s = label();
        float x0 = 16 * d + 38 * d + 10 * d, room = w - x0 - 14 * d;
        if (text.measureText(s) > room) text.setTextSize(text.getTextSize() * room / text.measureText(s));
        c.drawText(s, x0, h / 2 - (fm.ascent + fm.descent) / 2, text);
        if (warm || busy) postInvalidateDelayed(50);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
