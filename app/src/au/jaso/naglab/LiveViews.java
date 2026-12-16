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
