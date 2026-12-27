package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * The energy strip under a trip's map: the car's power along the drive, by distance. Above the
 * line is power going out (light), below it energy coming back from slowing (green). A finger
 * on it moves a handle; the map shows where that was and the page reads the moment out
 * (TripsScreen). Drawn like WeekBars, from the route's own points (Routes.Point.kw).
 */
final class TripStrip extends View {
    interface OnPick {
        void picked(int index);
    }

    private final float density;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path up = new Path(), down = new Path();
    private List<Routes.Point> route;
    private double[] along = new double[0];
    private float[] kw = new float[0];
    private int pick = -1;
    private OnPick onPick;
    private String endLabel = "";

    TripStrip(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        words.setTextSize(12 * c.getResources().getDisplayMetrics().scaledDensity);
        words.setColor(MainActivity.SUB);
        setContentDescription(Words.t("trip_strip_spoken"));
    }

    void set(List<Routes.Point> route, String endLabel, OnPick onPick) {
        this.route = route;
        this.endLabel = endLabel;
        this.onPick = onPick;
        along = Routes.along(route);
        kw = Routes.smoothed(route);
        pick = Routes.hardest(route);
        invalidate();
        if (onPick != null && pick >= 0) onPick.picked(pick);
    }

    /** The highest power the strip is drawn to: a round number over the drive's own top. */
    private float top() {
        float m = 20;
        for (float k : kw) if (!Float.isNaN(k)) m = Math.max(m, Math.abs(k));
        return (float) (Math.ceil(m / 20.0) * 20);
    }

    private float gx() {
        return 14 * density;
    }

    private float gw() {
        return getWidth() - 28 * density;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (route == null || route.size() < 2 || along.length == 0) return;
        double len = Math.max(1, along[along.length - 1]);
        float gx = gx(), gw = gw(), base = getHeight() - 22 * density, room = base - 8 * density;
        float k = room / top(), kDown = Math.min(14 * density / (top() * 0.5f), k);
        up.rewind();
        down.rewind();
        up.moveTo(gx, base);
        down.moveTo(gx, base);
        for (int i = 0; i < route.size(); i++) {
            float x = (float) (gx + along[i] / len * gw), v = Float.isNaN(kw[i]) ? 0 : kw[i];
            up.lineTo(x, base - Math.max(0, v) * k);
            down.lineTo(x, base - Math.min(0, v) * kDown);
        }
        up.lineTo(gx + gw, base);
        down.lineTo(gx + gw, base);
        up.close();
        down.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x8CF4F5F7);
        c.drawPath(up, p);
        p.setColor(MainActivity.GREEN);
        c.drawPath(down, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1 * density);
        p.setColor(MainActivity.DIM);
        c.drawLine(gx, base, gx + gw, base, p);
        if (pick >= 0 && pick < route.size()) {
            float x = (float) (gx + along[pick] / len * gw), v = Float.isNaN(kw[pick]) ? 0 : kw[pick];
            p.setColor(MainActivity.TEXT);
            p.setStrokeWidth(2 * density);
            c.drawLine(x, 4 * density, x, base + 6 * density, p);
            p.setStyle(Paint.Style.FILL);
            float y = v >= 0 ? base - v * k : base - v * kDown;
            p.setColor(MainActivity.CARD);
            c.drawCircle(x, y, 7 * density, p);
            p.setColor(MainActivity.TEXT);
            c.drawCircle(x, y, 5 * density, p);
        }
        float ty = getHeight() - 6 * density;
        words.setTextAlign(Paint.Align.LEFT);
        c.drawText("0", gx, ty, words);
        words.setTextAlign(Paint.Align.RIGHT);
        c.drawText(endLabel, gx + gw, ty, words);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (route == null || along.length == 0) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            int i = Routes.at(along, (e.getX() - gx()) / Math.max(1, gw()));
            if (i != pick) {
                pick = i;
                invalidate();
                if (onPick != null) onPick.picked(i);
            }
        }
        return true;
    }
}
