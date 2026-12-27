package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Seven bars (km per day, today on the right) with one-letter day labels. Drawn directly:
 *  no chart library, nothing to load. On the Charging tab a bar can also carry free energy
 *  (#94), striped and stacked on top of what was paid for. */
final class WeekBars extends View {
    private float[] km = new float[7];
    /** Free energy per bar, on top of km; null = none (the Trips chart). */
    private float[] extra;
    private float grow = 1f;
    private android.animation.ValueAnimator anim;

    /** The bars rise from the baseline: 0.5 s, fast then settling. */
    void replay() {
        if (anim != null) anim.cancel();
        anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(500);
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator(2.2f));
        anim.addUpdateListener(v -> {
            grow = (Float) v.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private int hi = -1;   // the bar that is "now"; -1 = the last one
    private String[] labels = {"", "", "", "", "", "", ""};
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint striped;
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint();
    private final RectF r = new RectF();
    private final float density;

    WeekBars(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        label.setTextSize(16 * c.getResources().getDisplayMetrics().scaledDensity);
        label.setTextAlign(Paint.Align.CENTER);
        striped = BatteryViews.hatch(density);
    }

    void set(float[] km, String[] labels) {
        this.km = km;
        this.labels = labels;
        set(km, labels, Words.t("trips_chart_week_spoken"));
    }

    void set(float[] km, String[] labels, String what, int now) {
        hi = now;
        set(km, labels, what);
    }

    /** Paid and free kWh per bar (Charging, #94); the spoken name lists the two together. */
    void set(float[] paid, float[] free, String[] labels, String what, int now) {
        hi = now;
        extra = free;
        this.km = paid;
        this.labels = labels;
        StringBuilder d = new StringBuilder(what);
        for (int i = 0; i < paid.length; i++) d.append(' ').append(labels[i]).append(' ').append(Trips.km(paid[i] + free[i]));
        setContentDescription(d);
        invalidate();
    }

    /** Any number of bars; the last one is "now" (orange) unless set(.., now) said otherwise. */
    void set(float[] km, String[] labels, String what) {
        this.km = km;
        this.labels = labels;
        extra = null;
        StringBuilder d = new StringBuilder(what);
        for (int i = 0; i < km.length; i++) d.append(' ').append(labels[i]).append(' ').append(Trips.km(km[i]));
        setContentDescription(d);
        invalidate();
    }

    private float freeAt(int i) {
        return extra == null || i >= extra.length ? 0f : extra[i];
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float labelH = 28 * density;
        int n = km.length;
        float slot = w / n, gap = Math.min(14 * density, slot * 0.35f);
        float bw = Math.min(slot - gap, (n <= 7 ? 14 : 8) * density);
        float max = 0;
        for (int i = 0; i < n; i++) max = Math.max(max, km[i] + freeAt(i));
        float top = 4 * density, bottom = h - labelH;
        grid.setColor(0x1FFFFFFF);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(Math.max(1, density));
        grid.setPathEffect(new android.graphics.DashPathEffect(new float[]{2 * density, 6 * density}, 0));
        for (int g = 0; g < 3; g++) {
            float gy = top + (bottom - top) * g / 3f;
            c.drawLine(0, gy, w, gy, grid);
        }
        for (int i = 0; i < n; i++) {
            float cx = slot * i + slot / 2f;
            float free = freeAt(i), all = km[i] + free;
            float bh = max > 0 ? (bottom - top) * all / max : 0;
            if (all > 0) bh = Math.max(bh, 6 * density);
            if (labels[i].isEmpty() && all <= 0 && n > 12) {   // month view: a dot per empty day
                bar.setColor(MainActivity.LINE);
                c.drawCircle(cx, bottom - 2 * density, 2 * density, bar);
                continue;
            }   // a short drive still shows
            boolean today = i == (hi >= 0 ? hi : n - 1);
            // empty days: a faint stub so the week still reads as seven slots
            bar.setColor(all > 0 ? (today ? MainActivity.TEXT : 0xFF6B7078) : MainActivity.RAISED);
            float hh = all > 0 ? Math.max(4 * density, bh * grow) : 4 * density;
            if (free <= 0) {
                r.set(cx - bw / 2f, bottom - hh, cx + bw / 2f, bottom);
                c.drawRoundRect(r, bw / 2f, bw / 2f, bar);
            } else {
                // paid at the bottom, free striped on top, a hair apart so the two don't run together
                float fh = km[i] > 0 ? Math.max(bw, hh * free / all) : hh;
                float ph = hh - fh;
                if (ph > 0) {
                    r.set(cx - bw / 2f, bottom - ph, cx + bw / 2f, bottom);
                    c.drawRoundRect(r, bw / 2f, bw / 2f, bar);
                }
                float sep = ph > 0 ? 2 * density : 0;
                r.set(cx - bw / 2f, bottom - hh, cx + bw / 2f, bottom - ph - sep);
                if (r.height() > 0) c.drawRoundRect(r, bw / 2f, bw / 2f, striped);
            }
            label.setColor(today ? MainActivity.TEXT : MainActivity.SUB);
            c.drawText(labels[i], cx, h - 6 * density, label);
        }
    }
}
