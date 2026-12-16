package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** The five menu icons, drawn as thin lines on a 24 x 24 grid. Plain Canvas: no picture files,
 *  and the colour follows the menu entry (white when it is the open tab, grey otherwise). */
final class Glyph extends View {
    static final int NAGS = 0, START = 1, TRIPS = 2, CHARGING = 3, HEALTH = 4, PULSE = 5;

    private final int kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    Glyph(Context c, int kind) {
        super(c);
        this.kind = kind;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(MainActivity.SUB);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setColor(int color) {
        if (p.getColor() == color) return;
        p.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) / 24f;
        c.save();
        c.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f);
        c.scale(s, s);
        p.setStrokeWidth(1.9f);
        path.rewind();
        switch (kind) {
            case NAGS:   // an eye with a line through it
                path.moveTo(2, 12);
                path.quadTo(12, 1.5f, 22, 12);
                path.quadTo(12, 22.5f, 2, 12);
                path.addCircle(12, 12, 2.6f, Path.Direction.CW);
                path.moveTo(4.5f, 19.5f);
                path.lineTo(19.5f, 4.5f);
                break;
            case START:   // a power button
                path.moveTo(12, 3);
                path.lineTo(12, 11);
                r.set(4, 5, 20, 21);
                path.addArc(r, -52, 284);
                break;
            case TRIPS:   // a road between two places
                path.addCircle(6, 18, 2.4f, Path.Direction.CW);
                path.addCircle(18, 6, 2.4f, Path.Direction.CW);
                path.moveTo(8.4f, 18);
                path.lineTo(15, 18);
                path.cubicTo(19.6f, 18, 19.6f, 12, 15, 12);
                path.lineTo(9, 12);
                path.cubicTo(4.4f, 12, 4.4f, 6, 9, 6);
                path.lineTo(15.6f, 6);
                break;
            case CHARGING:   // a bolt
                path.moveTo(13, 2);
                path.lineTo(5, 13.5f);
                path.lineTo(11, 13.5f);
                path.lineTo(10, 22);
                path.lineTo(19, 10);
                path.lineTo(12.8f, 10);
                path.close();
                break;
            case PULSE:   // a pulse waveform (BYD Pulse tab)
                path.moveTo(2, 12);
                path.lineTo(6.5f, 12);
                path.lineTo(9.5f, 4.5f);
                path.lineTo(14.5f, 19.5f);
                path.lineTo(17.5f, 12);
                path.lineTo(22, 12);
                break;
            default:   // a battery with a pulse in it
                r.set(3, 7, 19, 17);
                path.addRoundRect(r, 2.5f, 2.5f, Path.Direction.CW);
                path.moveTo(21.5f, 10.5f);
                path.lineTo(21.5f, 13.5f);
                path.moveTo(6.5f, 12);
                path.lineTo(8.5f, 12);
                path.lineTo(10, 9.5f);
                path.lineTo(12, 14.5f);
                path.lineTo(13.5f, 12);
                path.lineTo(15.5f, 12);
        }
        c.drawPath(path, p);
        c.restore();
    }
}
