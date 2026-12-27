package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** The five menu icons and the Trips card's Reset, drawn as thin lines on a 24 x 24 grid. Plain
 *  Canvas: no picture files, and the colour follows the menu entry (white when it is the open
 *  tab, grey otherwise). */
final class Glyph extends View {
    static final int NAGS = 0, START = 1, TRIPS = 2, CHARGING = 3, HEALTH = 4, RESET = 5, EXPAND = 6;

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

    /** A small snowflake for the Christmas coffee line (TipSeason): six arms with a V on each,
     *  drawn in the line's own grey so it stays quiet. size in px. */
    static android.graphics.drawable.Drawable snow(final int color, final int size) {
        return new android.graphics.drawable.Drawable() {
            private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path sq = new Path();

            {
                sp.setStyle(Paint.Style.STROKE);
                sp.setStrokeCap(Paint.Cap.ROUND);
                sp.setColor(color);
                for (int i = 0; i < 6; i++) {
                    double a = Math.PI / 3 * i;
                    float cx = (float) Math.cos(a), cy = (float) Math.sin(a);
                    sq.moveTo(12, 12);
                    sq.lineTo(12 + 9 * cx, 12 + 9 * cy);
                    // the V, two-thirds out
                    float bx = 12 + 6 * cx, by = 12 + 6 * cy;
                    for (int side = -1; side <= 1; side += 2) {
                        double b = a + side * Math.PI / 4;
                        sq.moveTo(bx, by);
                        sq.lineTo(bx + 2.6f * (float) Math.cos(b), by + 2.6f * (float) Math.sin(b));
                    }
                }
                setBounds(0, 0, size, size);
            }

            @Override
            public void draw(Canvas c) {
                float s = getBounds().width() / 24f;
                c.save();
                c.translate(getBounds().left, getBounds().top);
                c.scale(s, s);
                sp.setStrokeWidth(1.6f);
                c.drawPath(sq, sp);
                c.restore();
            }

            @Override
            public int getIntrinsicWidth() {
                return size;
            }

            @Override
            public int getIntrinsicHeight() {
                return size;
            }

            @Override
            public void setAlpha(int alpha) {
                sp.setAlpha(alpha);
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter cf) {
                sp.setColorFilter(cf);
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        };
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
            case RESET:   // an arrow going back round a 0 (#81): "back to zero" in any language.
                // A bare circular arrow also reads as "refresh", and the card already keeps up
                // by itself, so the 0 says what it does. Counter-clockwise = back.
                r.set(4, 4, 20, 20);
                path.addArc(r, -100, 290);   // the ring, open between 9:30 and just left of 12
                // the head sits at the 12 o'clock end, pointing left (the way the arrow goes)
                path.moveTo(13.6f, 5.9f);
                path.lineTo(10.6f, 4.1f);
                path.lineTo(12.9f, 1.4f);
                r.set(9.7f, 8.4f, 14.3f, 15.6f);
                path.addOval(r, Path.Direction.CW);
                break;
            case EXPAND:   // four corners: open bigger (Full map, #96)
                path.moveTo(4, 9); path.lineTo(4, 4); path.lineTo(9, 4);
                path.moveTo(15, 4); path.lineTo(20, 4); path.lineTo(20, 9);
                path.moveTo(4, 15); path.lineTo(4, 20); path.lineTo(9, 20);
                path.moveTo(15, 20); path.lineTo(20, 20); path.lineTo(20, 15);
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
