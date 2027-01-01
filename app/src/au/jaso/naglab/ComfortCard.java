package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/**
 * The comfort buttons (#86): one small card on the home screen with seat heat and seat fans for
 * both front seats and, on a car that has it, the wheel heat. Same feel as the mini window: dark
 * glass, hold and move to place it. A tap on a button goes the car's way: off, highest, then down to off. The driver's
 * pair sits at the driver's end. Lit = white (the app's "on"), off = grey, no reading = a dash.
 * Owned by NagService (main thread). Seen and tapped only; the car is read by NagService.
 */
final class ComfortCard {
    static final String KEY_X = "comfort_x", KEY_Y = "comfort_y";
    /** One button and the card's edge, dp. */
    static final int BTN_DP = 72, GAP_DP = 6, PAD_DP = 10, H_DP = 104;
    private static final long HOLD_MS = 400;

    interface Tap {
        void on(int kind);
    }

    private final Context c;
    private final WindowManager wm;
    private final Tap tap;
    /** The card (package: the screen check draws it). */
    Face card;
    private WindowManager.LayoutParams lp;
    volatile String why;

    ComfortCard(Context c, Tap tap) {
        this.c = c.getApplicationContext();
        this.tap = tap;
        wm = this.c.getSystemService(WindowManager.class);
    }

    boolean showing() {
        return card != null;
    }

    static int widthDp(int buttons) {
        return 2 * PAD_DP + buttons * BTN_DP + Math.max(0, buttons - 1) * GAP_DP;
    }

    /** Main thread. False when the window was refused (no overlay permission). */
    boolean show(int[] order, int[] levels, boolean driverLeft) {
        if (card != null) return true;
        if (!android.provider.Settings.canDrawOverlays(c)) {
            why = "no overlay permission";
            return false;
        }
        card = new Face(c);
        card.set(order, levels, driverLeft);
        card.setOnTouchListener(new Drag());
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        android.content.SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        int w = dp(widthDp(order.length)), h = dp(H_DP);
        lp = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,   // see HomeCards
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        // first time: on the driver's side, a third of the way down (the mini window's default
        // is lower, so the two don't start on top of each other)
        int defX = driverLeft ? dp(24) : dm.widthPixels - w - dp(24);
        lp.x = Math.max(0, Math.min(p.getInt(KEY_X, defX), dm.widthPixels - w));
        lp.y = DriverKeys.floatY(p.getInt(KEY_Y, (int) (dm.heightPixels * 0.3f)), h, QuickButton.floorY(c),
                QuickButton.topStrip(c));
        lp.setTitle("NagKillerComfort");
        try {
            wm.addView(card, lp);
            card.setAlpha(0f);
            card.animate().alpha(1f).setDuration(220).start();
            why = null;
            return true;
        } catch (RuntimeException e) {
            why = "window refused (" + e.getClass().getSimpleName() + ")";
            card = null;
            return false;
        }
    }

    void hide() {
        if (card == null) return;
        try {
            wm.removeViewImmediate(card);
        } catch (RuntimeException ignored) {
        }
        card = null;
    }

    /** Main thread. A different set of buttons (a part found or lost) makes a new window. */
    void update(int[] order, int[] levels, boolean driverLeft) {
        if (card == null) return;
        if (card.order.length != order.length) {
            hide();
            show(order, levels, driverLeft);
            return;
        }
        card.set(order, levels, driverLeft);
    }

    private int dp(float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** The card, drawn in dp. */
    static final class Face extends View {
        private final float dn;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();
        int[] order = new int[0];
        private int[] levels = new int[Comfort.KINDS];
        private boolean driverLeft = true;
        private int pressed = -1;
        /** Texts that didn't fit, for the screen check. */
        final java.util.List<String> over = new java.util.ArrayList<>();

        Face(Context c) {
            super(c);
            dn = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        void set(int[] o, int[] l, boolean left) {
            order = o.clone();
            levels = l.clone();
            driverLeft = left;
            StringBuilder b = new StringBuilder();
            for (int k : order) b.append(b.length() == 0 ? "" : ", ").append(Comfort.spoken(k, levels[k]));
            setContentDescription(b.toString());
            invalidate();
        }

        void press(int i) {
            pressed = i;
            invalidate();
            postDelayed(() -> {
                pressed = -1;
                invalidate();
            }, 160);
        }

        private float p(float v) {
            return v * dn;
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.round(widthDp(order.length) * dn), Math.round(H_DP * dn));
        }

        /** Which button a tap at x is on, -1 = none. */
        int at(float x) {
            return Comfort.hit(x, getWidth(), order.length, p(PAD_DP), p(GAP_DP));
        }

        @Override
        protected void onDraw(Canvas c) {
            over.clear();
            float W = getWidth(), H = getHeight();
            int solid = Comfort.solid(getContext().getSharedPreferences(NagService.PREFS,
                    Context.MODE_PRIVATE).getInt(Comfort.KEY_SOLID, Comfort.SOLID_DEFAULT));
            boolean see = solid < Comfort.SOLID_OUTLINE;
            r.set(p(0.5f), p(0.5f), W - p(0.5f), H - p(0.5f));
            fill.setColor(Live.miniBg(solid));
            c.drawRoundRect(r, p(22), p(22), fill);
            line.setStrokeWidth(Math.max(1, p(1)));
            line.setColor(see ? 0x55FFFFFF : 0x2EFFFFFF);
            c.drawRoundRect(r, p(22), p(22), line);
            // see-through: a dark halo under every icon, bar and name, and off icons brighter than grey
            if (see) {
                line.setShadowLayer(p(2.5f), 0, 0, 0xE6000000);
                txt.setShadowLayer(p(2.5f), 0, 0, 0xE6000000);
            } else {
                line.clearShadowLayer();
                txt.clearShadowLayer();
            }
            int offCol = see ? 0xD9FFFFFF : MainActivity.SUB;

            float pad = p(PAD_DP), gap = p(GAP_DP), bw = p(BTN_DP);
            for (int i = 0; i < order.length; i++) {
                int k = order[i], lv = levels[k];
                float x0 = pad + i * (bw + gap), cx = x0 + bw / 2;
                if (i == pressed) {
                    fill.setColor(0x26FFFFFF);
                    r.set(x0, p(6), x0 + bw, H - p(28));
                    c.drawRoundRect(r, p(14), p(14), fill);
                }
                int col = lv > 0 ? (k == Comfort.TOW ? MainActivity.ACCENT_TEXT : MainActivity.TEXT) : offCol;
                if (lv < 0) col = (offCol & 0x00FFFFFF) | 0x88000000;
                icon(c, k, cx, p(34), p(1.15f), col);
                bars(c, k, lv, cx, p(62), offCol, see);
                if (k == Comfort.TOW) {   // its own name under it, orange while on
                    String s = Words.t("comfort_tow").toUpperCase();
                    txt.setTextSize(p(11));
                    txt.setLetterSpacing(0.08f);
                    txt.setTextAlign(Paint.Align.CENTER);
                    txt.setColor(lv > 0 ? MainActivity.ACCENT_TEXT : offCol);
                    c.drawText(s, cx, H - p(12), txt);
                    float need = txt.measureText(s);
                    if (need > bw + gap + 0.5f) over.add(s + " needs " + Math.round(need) + " px, has " + Math.round(bw + gap));
                    txt.setLetterSpacing(0);
                }
            }
            // the seat names under each pair, small caps
            for (int side = 0; side < 2; side++) {
                boolean driver = side == 0;
                int first = -1;
                for (int i = 0; i < order.length; i++) {
                    int k = order[i];
                    boolean isDriver = k == Comfort.D_HEAT || k == Comfort.D_FAN;
                    boolean isPass = k == Comfort.P_HEAT || k == Comfort.P_FAN;
                    if ((driver && isDriver) || (!driver && isPass)) {
                        first = i;
                        break;
                    }
                }
                if (first < 0) continue;
                float x0 = pad + first * (bw + gap), room = 2 * bw + gap;
                String s = Words.t(driver ? "comfort_driver" : "comfort_passenger").toUpperCase();
                txt.setTextSize(p(11));
                txt.setLetterSpacing(0.14f);
                txt.setTextAlign(Paint.Align.CENTER);
                txt.setColor(offCol);
                c.drawText(s, x0 + room / 2, H - p(12), txt);
                float need = txt.measureText(s);
                if (need > room + 0.5f) over.add(s + " needs " + Math.round(need) + " px, has " + Math.round(room));
                txt.setLetterSpacing(0);
            }
        }

        /** The level: one short bar per step, lit up to the level; no reading = a dash. */
        private void bars(Canvas c, int kind, int lv, float cx, float y, int offCol, boolean see) {
            int n = Comfort.top(kind);
            float bw = p(12), g = p(5), w = n * bw + (n - 1) * g, x = cx - w / 2;
            line.setStrokeWidth(p(3.5f));
            if (lv < 0) {
                line.setColor(offCol);
                c.drawLine(cx - p(6), y, cx + p(6), y, line);
                return;
            }
            for (int i = 0; i < n; i++) {
                line.setColor(i < lv ? (kind == Comfort.TOW ? MainActivity.ACCENT_TEXT : MainActivity.TEXT) : see ? 0x73FFFFFF : 0x33FFFFFF);
                c.drawLine(x + i * (bw + g), y, x + i * (bw + g) + bw, y, line);
            }
        }

        /** The icons on a 24 grid around (cx, cy), scaled by s dp per unit. */
        private void icon(Canvas c, int kind, float cx, float cy, float s, int color) {
            c.save();
            c.translate(cx - 12 * s, cy - 12 * s);
            c.scale(s, s);
            line.setColor(color);
            line.setStrokeWidth(1.9f);
            path.reset();
            switch (kind) {
                case Comfort.D_HEAT:
                case Comfort.P_HEAT:
                    // three rising waves over a seat base
                    for (int i = 0; i < 3; i++) {
                        float x = 7 + i * 5;
                        path.moveTo(x, 15);
                        path.cubicTo(x - 2.4f, 12.5f, x + 2.4f, 10, x, 7.5f);
                        path.cubicTo(x - 2.4f, 5, x + 2.4f, 3.5f, x, 2);
                    }
                    path.moveTo(4, 20);
                    path.lineTo(20, 20);
                    break;
                case Comfort.D_FAN:
                case Comfort.P_FAN:
                    // a fan: three blades round a hub
                    for (int i = 0; i < 3; i++) {
                        double a = Math.PI * 2 / 3 * i - Math.PI / 2;
                        float ex = 12 + 8.5f * (float) Math.cos(a), ey = 12 + 8.5f * (float) Math.sin(a);
                        double b = a + 0.9;
                        float qx = 12 + 9 * (float) Math.cos(b), qy = 12 + 9 * (float) Math.sin(b);
                        path.moveTo(12, 12);
                        path.quadTo(qx, qy, ex, ey);
                        double a2 = a - 0.35;
                        path.quadTo(12 + 4 * (float) Math.cos(a2), 12 + 4 * (float) Math.sin(a2), 12, 12);
                    }
                    path.addCircle(12, 12, 1.6f, Path.Direction.CW);
                    break;
                case Comfort.TOW:
                    // a tow ball on its bar, the trailer's drawbar coming in from the right
                    path.moveTo(2, 15);
                    path.lineTo(9, 15);
                    path.lineTo(9, 11);
                    path.addCircle(9, 8, 2.8f, Path.Direction.CW);
                    path.moveTo(11.5f, 7);
                    path.lineTo(22, 7);
                    path.moveTo(2, 19);
                    path.lineTo(14, 19);
                    break;
                default:
                    // a steering wheel with heat over it
                    path.addCircle(12, 14, 7.5f, Path.Direction.CW);
                    path.addCircle(12, 14, 2.2f, Path.Direction.CW);
                    path.moveTo(4.5f, 13);
                    path.lineTo(9.8f, 13.6f);
                    path.moveTo(19.5f, 13);
                    path.lineTo(14.2f, 13.6f);
                    path.moveTo(12, 16.2f);
                    path.lineTo(12, 21.5f);
                    for (int i = 0; i < 3; i++) {
                        float x = 8 + i * 4;
                        path.moveTo(x, 4.8f);
                        path.cubicTo(x - 1.4f, 3.6f, x + 1.4f, 2.4f, x, 0.8f);
                    }
                    break;
            }
            c.drawPath(path, line);
            c.restore();
        }
    }

    /** Hold then move drags it; a quick tap presses the button under the finger; a swipe that
     *  starts on it does nothing. */
    private final class Drag implements View.OnTouchListener {
        private final int slop = Math.max(ViewConfiguration.get(c).getScaledTouchSlop(), dp(12));
        private float downX, downY, downIn;
        private int startX, startY;
        private boolean held, dragging, swiped;
        private final Runnable arm = () -> held = true;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                NagService.touchedOutside();
                return false;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    downIn = e.getX();
                    startX = lp.x;
                    startY = lp.y;
                    held = dragging = swiped = false;
                    v.postDelayed(arm, HOLD_MS);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    boolean moved = Math.abs(e.getRawX() - downX) > slop || Math.abs(e.getRawY() - downY) > slop;
                    if (!dragging && moved) {
                        v.removeCallbacks(arm);
                        if (held && !swiped) {
                            dragging = true;
                            v.setAlpha(0.7f);
                        } else {
                            swiped = true;
                        }
                    }
                    if (dragging) {
                        DisplayMetrics dm = c.getResources().getDisplayMetrics();
                        lp.x = Math.max(0, Math.min(startX + Math.round(e.getRawX() - downX), dm.widthPixels - v.getWidth()));
                        lp.y = DriverKeys.floatY(startY + Math.round(e.getRawY() - downY), v.getHeight(),
                                QuickButton.floorY(c), QuickButton.topStrip(c));
                        try {
                            wm.updateViewLayout(v, lp);
                        } catch (RuntimeException ignored) {
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    v.removeCallbacks(arm);
                    if (dragging) {
                        dragging = false;
                        v.setAlpha(1f);
                        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                                .putInt(KEY_X, lp.x).putInt(KEY_Y, lp.y).apply();
                    } else if (!swiped && card != null) {
                        int i = card.at(downIn);
                        if (i >= 0) {
                            card.press(i);
                            tap.on(card.order[i]);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.removeCallbacks(arm);
                    dragging = false;
                    v.setAlpha(1f);
                    return true;
                default:
                    return false;
            }
        }
    }
}
