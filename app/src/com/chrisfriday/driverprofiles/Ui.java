package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Elevation;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.SurfaceShade;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ClipDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import java.util.List;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Hand-drawn controls for the profile screens, in the same language as Toggle and the Alerts screen:
 * graphite surfaces, brand-orange for "on", 21/15 sp row text, big touch targets.
 */
final class Ui {
    private Ui() {}

    static float dp(Context c, float v) { return v * c.getResources().getDisplayMetrics().density; }

    static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    // ---- depth ----------------------------------------------------------------------------------

    /**
     * The page behind everything: the car's flat graphite, with soft pools of the loaded driver's colour (one behind
     * the headline, a fainter one in the far corner) and a few very faint rings spreading out from the bottom right,
     * like ripples or a dashboard dial. The very top stays exactly #0F1013 so it blends into the car's status bar,
     * the bottom darkens towards the car's own bar, and when the driver changes the colour glides across instead of
     * snapping.
     */
    static final class Backdrop extends android.graphics.drawable.Drawable {
        private final Paint base = new Paint(), glow = new Paint(), glow2 = new Paint(), fade = new Paint(),
                ringWhite = new Paint(Paint.ANTI_ALIAS_FLAG), ringTint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int builtFor = 0, builtW = -1, builtH = -1;
        private int from = Colors.ACCENT, target = Colors.ACCENT;   // the colour is travelling from `from` to `target`
        private float travel = 1f;
        private android.animation.ValueAnimator glide;

        private static int lastShown;   // pages come and go, so each new backdrop starts from the colour the last one ended on

        Backdrop() {
            base.setColor(Colors.BG);
            if (lastShown != 0) { from = lastShown; target = lastShown; }
        }

        private int shown() { return travel >= 1f ? target : mix(from, target, travel); }

        private static int a(int colour, int alpha) {
            return android.graphics.Color.argb(alpha, android.graphics.Color.red(colour), android.graphics.Color.green(colour), android.graphics.Color.blue(colour));
        }

        private void buildFor(int accent, int w, int h) {
            if (w == 0 || h == 0) return;
            builtFor = accent; builtW = w; builtH = h;
            glow.setShader(new android.graphics.RadialGradient(w * 0.12f, h * 0.30f, w * 0.50f,
                    new int[]{a(accent, 0x22), a(accent, 0x0A), 0x00000000}, new float[]{0f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP));
            glow2.setShader(new android.graphics.RadialGradient(w * 0.95f, h * 1.02f, w * 0.42f,
                    new int[]{a(accent, 0x1A), a(accent, 0x06), 0x00000000}, new float[]{0f, 0.6f, 1f}, android.graphics.Shader.TileMode.CLAMP));
            int fadeRgb = Colors.DARK ? 0x08090A : (Colors.BG & 0xFFFFFF);   // fade the page into its own colour at the bottom
            fade.setShader(new android.graphics.LinearGradient(0, h * 0.70f, 0, h, fadeRgb, 0xD0000000 | fadeRgb,
                    android.graphics.Shader.TileMode.CLAMP));
            // rings are strongest low on the page and gone by the headline, so text is never fought
            ringWhite.setStyle(Paint.Style.STROKE);
            ringTint.setStyle(Paint.Style.STROKE);
            float px = android.content.res.Resources.getSystem().getDisplayMetrics().density;
            ringWhite.setStrokeWidth(Math.max(1f, 1.4f * px));
            ringTint.setStrokeWidth(Math.max(1.5f, 2f * px));
            ringWhite.setShader(new android.graphics.LinearGradient(0, h * 0.35f, 0, h, Colors.DARK ? 0x00FFFFFF : 0x00000000, Colors.DARK ? 0x0CFFFFFF : 0x0A000000, android.graphics.Shader.TileMode.CLAMP));
            ringTint.setShader(new android.graphics.LinearGradient(0, h * 0.35f, 0, h, a(accent, 0), a(accent, 0x22), android.graphics.Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas cv) {
            android.graphics.Rect r = getBounds();
            if (target != Colors.ACCENT) {   // the driver changed: glide to their colour
                from = shown();
                target = Colors.ACCENT;
                travel = 0f;
                if (glide != null) glide.cancel();
                glide = android.animation.ValueAnimator.ofFloat(0f, 1f);
                glide.setDuration(700);
                glide.setInterpolator(new android.view.animation.DecelerateInterpolator());
                glide.addUpdateListener(an -> { travel = (float) an.getAnimatedValue(); invalidateSelf(); });
                glide.start();
            }
            // Painted as if it covered the whole window, whatever part of it this view occupies: the window itself carries a Backdrop
            // behind the (transparent) status and navigation bars, and each page draws the same picture shifted to line up, so there
            // is no seam where the status bar ends and the page begins.
            android.graphics.Rect full = r;
            android.graphics.drawable.Drawable.Callback cb = getCallback();
            int save = -1;
            if (cb instanceof android.view.View) {
                android.view.View host = (android.view.View) cb, top = host.getRootView();
                if (top != null && top.getWidth() > 0 && top.getHeight() > 0) {
                    // The page's position AT REST: left/top/scroll of the view and its parents, never their translation. getLocationInWindow() includes the
                    // slide translation, and the display list is recorded once when a page starts to slide (translationX = the screen width), so the backdrop was
                    // recorded a whole screen off to the left and the sliding page had no background: the page underneath showed through it for the whole move.
                    int[] loc = new int[2];
                    for (android.view.View v = host; v != null && v != top; ) {
                        loc[0] += v.getLeft(); loc[1] += v.getTop();
                        Object par = v.getParent();
                        if (!(par instanceof android.view.View)) break;
                        v = (android.view.View) par;
                        if (v != top) { loc[0] -= v.getScrollX(); loc[1] -= v.getScrollY(); }
                    }
                    full = new android.graphics.Rect(0, 0, top.getWidth(), top.getHeight());
                    save = cv.save();
                    cv.translate(-loc[0], -loc[1]);
                }
            }
            r = full;
            int accent = shown();
            if (builtFor != accent || builtW != r.width() || builtH != r.height()) buildFor(accent, r.width(), r.height());
            cv.drawRect(r, base);
            cv.drawRect(r, glow);
            cv.drawRect(r, glow2);
            float w = r.width(), h = r.height(), px = android.content.res.Resources.getSystem().getDisplayMetrics().density;
            float cx = w * 1.04f, cy = h * 1.28f;   // the rings' centre sits off the bottom right corner
            for (int i = 0; i < 9; i++) {
                float rad = (210f + i * 120f) * px;
                cv.drawCircle(cx, cy, rad, i % 3 == 1 ? ringTint : ringWhite);
            }
            cv.drawRect(r, fade);
            if (save >= 0) cv.restoreToCount(save);
            lastShown = accent;
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
    }

    // ---- surfaces and elevation ---------------------------------------------------------------
    // Three layers above the backdrop, lighter as they rise (the usual rule for dark UIs), each lit from
    // above: a faint bright edge along the top, a slight lift in tone towards the top, and a shadow below.
    //   1 cards   2 controls on cards (buttons, tabs, selected options)   3 overlays (bubble, dialogs)


    // ---- continuous corners -------------------------------------------------------------------

    /**
     * A rounded rectangle with "continuous" corners, the shape iOS uses: the curve eases into the straight edge
     * instead of meeting it at a hard tangent, so corners look softer than a plain circular arc of the same radius.
     * Built from cubic curves (the same construction as Figma's corner smoothing).
     */
    static void squircle(Path p, float w, float h, float rad, float smoothing) {
        p.reset();
        float maxR = Math.min(w, h) / 2f;
        float r = Math.min(rad, maxR / (1f + smoothing));
        if (r <= 0.5f) { p.addRect(0, 0, w, h, Path.Direction.CW); return; }
        double pp = (1 + smoothing) * r;
        double arc = Math.toRadians(90 * (1 - smoothing));
        double len = Math.sin(arc / 2) * r * Math.sqrt(2);
        double alpha = (Math.PI / 2 - arc) / 2, beta = Math.toRadians(45 * smoothing);
        double c = r * Math.tan(alpha / 2) * Math.cos(beta), d = c * Math.tan(beta);
        double b = (pp - len - c - d) / 3, a = 2 * b;
        double k = 4.0 / 3 * Math.tan(arc / 4) * r;
        // one corner, relative to its vertex, going clockwise: start, then three cubics (x1,y1,x2,y2,x3,y3 each)
        double[] start = {-pp, 0};
        double ax = -pp + a + b + c, ay = d, bx = ax + len, by = ay + len;
        double[][] cub = {
                {-pp + a, 0, -pp + a + b, 0, ax, ay},
                {ax + k * Math.cos(beta), ay + k * Math.sin(beta), bx - k * Math.cos(beta + arc), by - k * Math.sin(beta + arc), bx, by},
                {bx + d, by + c, bx + d, by + b + c, bx + d, by + a + b + c}};
        float[][] vertex = {{w, 0}, {w, h}, {0, h}, {0, 0}};
        for (int q = 0; q < 4; q++) {
            float[] s0 = turn(start[0], start[1], q, vertex[q]);
            if (q == 0) p.moveTo(s0[0], s0[1]); else p.lineTo(s0[0], s0[1]);
            for (double[] cb : cub) {
                float[] c1 = turn(cb[0], cb[1], q, vertex[q]), c2 = turn(cb[2], cb[3], q, vertex[q]), e = turn(cb[4], cb[5], q, vertex[q]);
                p.cubicTo(c1[0], c1[1], c2[0], c2[1], e[0], e[1]);
            }
        }
        p.close();
    }

    /** Rotate a point q quarter-turns clockwise about the origin, then move it to the vertex. */
    private static float[] turn(double x, double y, int q, float[] v) {
        for (int i = 0; i < q; i++) { double t = x; x = -y; y = t; }
        return new float[]{(float) (v[0] + x), (float) (v[1] + y)};
    }

    static final float SMOOTH_CORNERS = 0.6f;

    /**
     * An opaque surface with continuous corners: no bevel, no highlight, no outline. Only an active card (the
     * driver who is loaded) carries a solid rim. Its fill is a soft vertical gradient, a little lighter at the top and darker at the
     * bottom ({@link SurfaceShade}), so it reads as slightly domed; the rest of the depth comes from the shadow the view casts
     * (see {@link #elevate}), which is the one place anything here is see-through. radius < 0 = capsule.
     */
    static final class Surface extends android.graphics.drawable.Drawable {
        private final int base;
        private final int[] shade;
        private final float radius, strokePx;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path(), rim = new Path();
        private boolean capsule;

        Surface(Context c, int base, SurfaceShade.Tone tone, float radiusDp, int strokeColor, float strokeDp) {
            this.base = base;
            this.shade = SurfaceShade.of(base, tone);
            this.radius = radiusDp < 0 ? -1 : dp(c, radiusDp);
            this.strokePx = strokeDp <= 0 ? 0 : dp(c, strokeDp);
            fill.setColor(base);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(strokePx);
            line.setColor(strokeColor | 0xFF000000);   // always solid
        }

        private float rad(float w, float h) { return radius < 0 ? Math.min(w, h) / 2f : Math.min(radius, Math.min(w, h) / 2f); }

        @Override protected void onBoundsChange(android.graphics.Rect b) {
            float w = b.width(), h = b.height(), r = rad(w, h);
            fill.setShader(new android.graphics.LinearGradient(0, 0, 0, h, shade[0], shade[1], android.graphics.Shader.TileMode.CLAMP));
            capsule = r >= Math.min(w, h) / 2f - 0.5f;
            if (capsule) {
                shape.reset();
                shape.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
            } else squircle(shape, w, h, r, SMOOTH_CORNERS);
            if (strokePx > 0) {
                float in = strokePx / 2f;
                if (capsule) { rim.reset(); rim.addRoundRect(new RectF(in, in, w - in, h - in), r - in, r - in, Path.Direction.CW); }
                else {
                    squircle(rim, w - strokePx, h - strokePx, Math.max(0, r - in), SMOOTH_CORNERS);
                    rim.offset(in, in);
                }
            }
        }

        @Override public void draw(Canvas cv) {
            cv.save();
            cv.translate(getBounds().left, getBounds().top);
            cv.drawPath(shape, fill);
            if (strokePx > 0) cv.drawPath(rim, line);
            cv.restore();
        }

        @Override public void getOutline(android.graphics.Outline o) {
            o.setRoundRect(getBounds(), rad(getBounds().width(), getBounds().height()));   // shadows and clipping follow the nearest round rect
            o.setAlpha(1f);   // opaque outline: the shadow is cast in full
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
    }

    /** Layer 1: a card. */
    static android.graphics.drawable.Drawable card(Context c, float radiusDp) {
        return new Surface(c, Colors.CARD, SurfaceShade.Tone.CARD, radiusDp, 0, 0);
    }

    static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(bb * t + ab * (1 - t));
    }

    /**
     * Layer 1, picked out: the card of the driver who is loaded (or detected). Tinted with the accent,
     * a coloured rim, and a faint glow, so it reads as the active one at a glance.
     */
    static android.graphics.drawable.Drawable activeCard(Context c, float radiusDp) {
        return new Surface(c, mix(Colors.CARD, Colors.ACCENT, 0.18f), SurfaceShade.Tone.CARD, radiusDp, Colors.ACCENT, 2f);
    }

    /** Layer 2: a control sitting on a card. stroke 0 = none. */
    static android.graphics.drawable.Drawable control(Context c, int fill, float radiusDp, int strokeColor, float strokeDp) {
        return new Surface(c, fill, SurfaceShade.Tone.CONTROL, radiusDp, 0, 0);   // a soft gradient, no outline, whatever the caller once asked for
    }

    /** Layer 3: something that floats over everything. */
    static android.graphics.drawable.Drawable overlay(Context c, float radiusDp) {
        return new Surface(c, Colors.OVERLAY, SurfaceShade.Tone.CARD, radiusDp, 0, 0);
    }

    /** Raise a view: elevation, and shadows tuned for the dark theme. glow = a colour to cast instead of black. */
    static void elevate(View v, float dpElevation, int glow) {
        v.setElevation(dp(v.getContext(), dpElevation));
        int black = Colors.SHADOW_STRENGTH << 24;   // the theme decides how strong every shadow is, so no screen has its own idea of it
        v.setOutlineAmbientShadowColor(black);
        v.setOutlineSpotShadowColor(glow == 0 ? black : glow);
    }

    static void elevate(View v, float dpElevation) { elevate(v, dpElevation, 0); }

    /**
     * Let shadows spill: a raised view's shadow is drawn by its parent and cut to the parent's box, so a card in a row that
     * is exactly as tall as the card loses its shadow along a hard square edge (plain to see on the light theme). This
     * switches child clipping off for every container under {@code root} except scrollers, which must keep what they
     * scroll inside their own box. Rounded cards still clip their content: that is their outline, not child clipping.
     */
    static void spillShadows(View root) {
        if (!(root instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup g = (android.view.ViewGroup) root;
        boolean scroller = g instanceof android.widget.ScrollView || g instanceof android.widget.HorizontalScrollView;
        if (!scroller) {
            if (g.getClipChildren()) g.setClipChildren(false);
            if (g.getClipToPadding()) g.setClipToPadding(false);
        }
        for (int i = 0; i < g.getChildCount(); i++) spillShadows(g.getChildAt(i));
    }

    /** Keep {@link #spillShadows} true for a whole window, including rows that are built later (a list re-flowing, a panel opening). */
    /** The layout direction follows the app's language (right to left for Arabic, Hebrew...), not the system's. Set on every window's root view. */
    static void direction(android.view.View root) {
        root.setLayoutDirection(com.chrisfriday.driverprofiles.profiles.Lang.rtl() ? android.view.View.LAYOUT_DIRECTION_RTL : android.view.View.LAYOUT_DIRECTION_LTR);
    }

    static void keepShadows(final View root) {
        spillShadows(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> spillShadows(root));
    }

    /** Something pushed into the surface: a darker well with an inner shadow along the top and a lit lower lip. */
    static final class Recessed extends android.graphics.drawable.Drawable {
        private final float radius;
        private final Paint fill = new Paint(), shade = new Paint(), lip = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path clip = new android.graphics.Path();
        private final RectF r = new RectF();
        private final float shadeH, lipPx;

        Recessed(Context c, int color, float radiusDp) {
            radius = radiusDp < 0 ? -1 : dp(c, radiusDp);
            fill.setColor(color);
            shadeH = dp(c, 9);
            lipPx = Math.max(1f, dp(c, 1f));
            lip.setStyle(Paint.Style.STROKE);
            lip.setStrokeWidth(lipPx);
        }

        @Override protected void onBoundsChange(android.graphics.Rect b) {
            shade.setShader(new android.graphics.LinearGradient(0, b.top, 0, b.top + shadeH, Colors.DARK ? 0x66000000 : 0x1F000000, 0x00000000, android.graphics.Shader.TileMode.CLAMP));
            lip.setShader(new android.graphics.LinearGradient(0, b.bottom - b.height() * 0.5f, 0, b.bottom, 0x00FFFFFF, 0x18FFFFFF, android.graphics.Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas cv) {
            android.graphics.Rect b = getBounds();
            float rr = radius < 0 ? b.height() / 2f : radius;
            r.set(b);
            clip.reset();
            clip.addRoundRect(r, rr, rr, android.graphics.Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            cv.drawRect(r, fill);
            cv.drawRect(b.left, b.top, b.right, b.top + shadeH, shade);
            cv.restore();
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    static android.graphics.drawable.Drawable recessed(Context c, float radiusDp) {
        return new Recessed(c, Colors.RECESSED, radiusDp);
    }

    // ---- smooth motion and disabled looks ---------------------------------------------------------

    /** A critically damped spring: quick off the mark, then a long, soft settle (how iOS moves pages). */
    static final android.view.animation.Interpolator SMOOTH = t -> {
        float x = 9f * t;
        return (1f - (1f + x) * (float) Math.exp(-x)) / (1f - 10f * (float) Math.exp(-9f));
    };

    /** Show a view (and everything in it) as unavailable by greying its text, never by making it see-through. */
    static void disabled(View v) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            t.setTextColor(mix(Colors.CARD, t.getCurrentTextColor() | 0xFF000000, 0.5f));
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) disabled(g.getChildAt(i));
        }
    }

    // ---- ticked / not ticked ------------------------------------------------------------------

    /** Rounded square: empty outline when off; the driver's accent with a white tick when on. */
    static final class Check extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
                tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private GrooveCache groove;

        /** The empty box's groove, made once for the height it is drawn at (a Recessed takes its corner radius in dp). */
        private static final class GrooveCache {
            final float height;
            final Recessed drawable;
            GrooveCache(Context c, float h, float radPx) { height = h; drawable = new Recessed(c, Colors.CHECKWELL, radPx / c.getResources().getDisplayMetrics().density); }
        }
        private final RectF r = new RectF();
        private final Path p = new Path();
        private boolean on;

        Check(Context c) {
            super(c);
            fill.setColor(Colors.ACCENT);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(c, 2f));
            stroke.setColor(Colors.DIM);
            tick.setStyle(Paint.Style.STROKE);
            tick.setStrokeWidth(dp(c, 3.5f));
            tick.setStrokeCap(Paint.Cap.ROUND);
            tick.setStrokeJoin(Paint.Join.ROUND);
            tick.setColor(Theme.ON_ACCENT);
        }

        private float t;                       // 0 empty box .. 1 ticked; the spring overshoots a touch
        private android.animation.ValueAnimator anim;
        private final android.graphics.PathMeasure measure = new android.graphics.PathMeasure();
        private final Path part = new Path();

        void setOn(boolean v) { on = v; t = v ? 1f : 0f; if (anim != null) anim.cancel(); invalidate(); }

        /** Change state with a little spring: the green fills out from the middle and the tick draws itself. */
        void setOn(boolean v, boolean animate) {
            if (!animate) { setOn(v); return; }
            if (anim != null) anim.cancel();
            on = v;
            anim = android.animation.ValueAnimator.ofFloat(t, v ? 1f : 0f);
            anim.setDuration(v ? 340 : 220);
            anim.setInterpolator(v ? new android.view.animation.OvershootInterpolator(1.6f) : SMOOTH);
            anim.addUpdateListener(a -> { t = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), rad = h * 0.28f;
            r.set(0, 0, w, h);
            if (t < 1f) {   // empty: the very groove the On | Off control sits in (no outline), so the two read as one family
                if (groove == null || groove.height != h) groove = new GrooveCache(getContext(), h, rad);
                groove.drawable.setBounds(0, 0, Math.round(w), Math.round(h));
                groove.drawable.draw(cv);
            }
            if (t <= 0.01f) return;
            cv.save();
            cv.scale(Math.max(t, 0f), Math.max(t, 0f), w / 2f, h / 2f);
            int[] lit = SurfaceShade.of(Colors.ACCENT, SurfaceShade.Tone.CONTROL);   // ticked: the accent fills the well as a lit bar, as a slider's fill does
            fill.setShader(new android.graphics.LinearGradient(0, r.top, 0, r.bottom, lit[0], lit[1], android.graphics.Shader.TileMode.CLAMP));
            cv.drawRoundRect(r, rad, rad, fill);
            cv.restore();
            p.reset();
            p.moveTo(w * 0.27f, h * 0.52f);
            p.lineTo(w * 0.44f, h * 0.68f);
            p.lineTo(w * 0.74f, h * 0.34f);
            measure.setPath(p, false);
            part.reset();
            float draw = Math.min(1f, Math.max(0f, (t - 0.3f) / 0.7f));
            if (draw > 0f) {
                measure.getSegment(0, measure.getLength() * draw, part, true);
                cv.drawPath(part, tick);
            }
        }
    }

    /** A round choice marker: an empty ring until chosen, then the accent colour fills out from the middle with a dot in it. */
    static final class Radio extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float t;
        private android.animation.ValueAnimator anim;

        Radio(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(dp(c, 2.5f));
            ring.setColor(Colors.DIM);
            dot.setColor(0xFFFFFFFF);
        }

        void setOn(boolean on, boolean animate) {
            if (anim != null) anim.cancel();
            if (!animate) { t = on ? 1f : 0f; invalidate(); return; }
            anim = android.animation.ValueAnimator.ofFloat(t, on ? 1f : 0f);
            anim.setDuration(on ? 320 : 200);
            anim.setInterpolator(on ? new android.view.animation.OvershootInterpolator(1.5f) : SMOOTH);
            anim.addUpdateListener(a -> { t = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }

        @Override protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - ring.getStrokeWidth() / 2f;
            if (t < 1f) cv.drawCircle(cx, cy, r, ring);
            if (t > 0.01f) {
                fill.setColor(Colors.ACCENT);
                cv.drawCircle(cx, cy, r * Math.max(t, 0f), fill);
                cv.drawCircle(cx, cy, r * 0.36f * Math.max(t, 0f), dot);
            }
        }
    }

    // ---- segmented choice ---------------------------------------------------------------------

    interface Picked { void on(int index); }

    /** Pill-shaped choice group: the chosen segment uses the car's orange tint (like the "Kept off" pill). */
    /** The track of a segmented control: its raised thumb slides to the chosen option instead of jumping. */
    static final class Segmented extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float shadow;
        private float x, w;
        private int sel;
        private boolean placed;
        private android.animation.ValueAnimator anim;
        private float fromX = -1, fromW;   // where the thumb of the control this one replaces stood, until the first layout

        /**
         * Call when a screen is drawn again over controls the driver is using: each selector in {@code after} that offers what one in {@code before}
         * offered takes over from where that thumb stood, and slides to its own choice instead of appearing there.
         */
        static void carryOver(List<Segmented> before, View after) {
            List<Segmented> fresh = in(after);
            for (Segmented s : fresh) for (java.util.Iterator<Segmented> it = before.iterator(); it.hasNext(); ) {
                Segmented old = it.next();
                if (!old.options().equals(s.options())) continue;
                if (old.placed) { s.fromX = old.x; s.fromW = old.w; }
                it.remove();   // the second selector with the same words takes over from the second
                break;
            }
        }

        /** The selectors in a view, in the order they are drawn. */
        static List<Segmented> in(View v) {
            List<Segmented> out = new java.util.ArrayList<>();
            if (v instanceof Segmented) out.add((Segmented) v);
            else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(in(((ViewGroup) v).getChildAt(i)));
            return out;
        }

        private String options() {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < getChildCount(); i++) s.append(((TextView) getChildAt(i)).getText()).append('\n');
            return s.toString();
        }

        Segmented(Context c, int selected) {
            super(c);
            sel = selected;
            shadow = dp(c, 3f);
            paint.setColor(Colors.THUMB);
            paint.setShadowLayer(shadow * 1.6f, 0, shadow * 0.6f, Colors.SHADOW);   // the shadow is the only transparency
        }

        void select(int idx) {
            sel = idx;
            if (!placed || getChildCount() == 0) return;
            View t = getChildAt(idx);
            final float fx = x, fw = w, tx = t.getLeft(), tw = t.getWidth();
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(340);
            anim.setInterpolator(new android.view.animation.OvershootInterpolator(0.9f));   // follow-through: the thumb slides a hair past its place and settles
            final float reach = Math.abs(tx - fx);
            final boolean left = tx < fx;
            anim.addUpdateListener(a -> {
                float f = (Float) a.getAnimatedValue();
                float travel = Math.max(0f, Math.min(1f, a.getAnimatedFraction()));
                float stretch = Math.min(reach * 0.22f, dp(getContext(), 22)) * (float) Math.sin(Math.PI * travel);   // stretches while it travels, the leading edge ahead
                float bx = fx + (tx - fx) * f, bw = fw + (tw - fw) * f;
                x = left ? bx - stretch : bx;
                w = bw + stretch;
                invalidate();
            });
            anim.start();
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (getChildCount() == 0) return;
            if (anim == null || !anim.isRunning()) {
                View v = getChildAt(sel);
                x = v.getLeft();
                w = v.getWidth();
            }
            placed = true;
            if (fromX >= 0) {
                View v = getChildAt(sel);
                boolean moved = fromX != v.getLeft() || fromW != v.getWidth();
                if (moved) { x = fromX; w = fromW; }
                fromX = -1;
                if (moved) select(sel);
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (placed && getChildCount() > 0) {
                View v = getChildAt(sel);
                float top = v.getTop(), bottom = v.getBottom();
                canvas.drawRoundRect(x, top, x + w, bottom, (bottom - top) / 2f, (bottom - top) / 2f, paint);
            }
            super.dispatchDraw(canvas);
        }
    }

    static LinearLayout segmented(Context c, String[] options, int selected, final Picked cb) {
        final Segmented row = new Segmented(c, selected);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) dp(c, 4), (int) dp(c, 4), (int) dp(c, 4), (int) dp(c, 4));
        row.setBackground(new Recessed(c, Colors.RECESSED2, -1));
        final TextView[] segs = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView t = new TextView(c);
            segs[i] = t;
            t.setText(options[i]);
            t.setTextSize(17);
            t.setTypeface(Fonts.semibold(c));
            t.setTextColor(Colors.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setPadding((int) dp(c, 18), 0, (int) dp(c, 18), 0);
            t.setMinHeight((int) dp(c, 48));
            t.setMinWidth((int) dp(c, 48));
            t.setClickable(true);
            t.setContentDescription(options[i] + (i == selected ? ", selected" : ""));
            t.setOnClickListener(v -> {
                row.select(idx);   // the thumb slides there straight away: callers needn't rebuild the screen
                for (int j = 0; j < segs.length; j++) segs[j].setContentDescription(options[j] + (j == idx ? ", selected" : ""));
                cb.on(idx);
            });
            row.addView(t, new LinearLayout.LayoutParams(-2, -2));
        }
        return row;
    }

    // ---- colour spectrum ----------------------------------------------------------------------

    /**
     * The colour strip from the car's ambient lighting screen: the car's own palette laid out left to right, with a round
     * thumb in the chosen colour. It chooses a palette INDEX (1-based), which is what the car takes; the colours drawn are
     * only how BYD's screen paints each index. Drag to choose; {@code onDone} fires when the finger lifts. While a finger is on it, the colour under
     * the finger is shown large in a bubble above, where the finger doesn't hide it.
     */
    static final class Spectrum extends View {
        private final int[] palette;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
                dot = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private final java.util.function.IntConsumer onChange;
        private final Runnable onDone;
        private int index;   // 1-based

        Spectrum(Context c, int[] palette, int index, java.util.function.IntConsumer onChange, Runnable onDone) {
            super(c);
            this.palette = palette;
            this.onChange = onChange;
            this.onDone = onDone;
            this.index = Math.max(1, Math.min(palette.length, index));
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(dp(c, 1));
            edge.setColor(0x40000000);
            setMinimumHeight((int) dp(c, 56));
            setContentDescription(Lang.t("colour.describe", this.index, palette.length));
        }

        private float t() { return palette.length <= 1 ? 0f : (index - 1) / (float) (palette.length - 1); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), r = dp(getContext(), SEEK_RADIUS_DP), pad = r;
            bar.set(0, h / 2f - r, w, h / 2f + r);   // the row's full width, like the other sliders; its ends are the thumb's circle at either end of its travel
            int[] stops = new int[palette.length];
            for (int i = 0; i < stops.length; i++) stops[i] = 0xFF000000 | palette[i];
            if (stops.length == 1) stops = new int[]{stops[0], stops[0]};
            track.setShader(new android.graphics.LinearGradient(pad, 0, w - pad, 0, stops, null, android.graphics.Shader.TileMode.CLAMP));
            cv.drawRoundRect(bar, r, r, track);
            float cx = pad + t() * (w - 2 * pad), cy = h / 2f;
            // a flat white ring the height of the bar, like the other sliders' thumbs, with a hairline so it shows against pale colours and the page
            ring.setColor(0xFFFFFFFF);
            cv.drawCircle(cx, cy, r, ring);
            cv.drawCircle(cx, cy, r - edge.getStrokeWidth() / 2f, edge);
            dot.setColor(0xFF000000 | palette[index - 1]);
            cv.drawCircle(cx, cy, r - dp(getContext(), 4), dot);
        }

        private float downX, downY;
        private boolean dragging;

        /** The palette index (1-based) at a place along the strip. */
        private int indexAt(float x) {
            float pad = dp(getContext(), SEEK_RADIUS_DP), span = Math.max(1f, getWidth() - 2 * pad);
            float t = Math.max(0f, Math.min(1f, (x - pad) / span));
            return 1 + Math.round(t * (palette.length - 1));
        }

        private ColourBubble bubble;
        private float touchX;
        /** A finger resting on the strip, not yet dragging or lifted: show what is under it. */
        private final Runnable resting = () -> preview(touchX);

        private void preview(float x) {
            View root = getRootView();
            if (bubble == null) {
                bubble = new ColourBubble(getContext(), root);
                root.getOverlay().add(bubble);   // on top of everything, so no row or scroller cuts it off
            }
            int[] at = new int[2], top = new int[2];
            getLocationInWindow(at);
            root.getLocationInWindow(top);
            float pad = dp(getContext(), SEEK_RADIUS_DP);
            float cx = at[0] - top[0] + Math.max(pad, Math.min(getWidth() - pad, x));
            bubble.show(cx, at[1] - top[1] + getHeight() / 2f, 0xFF000000 | palette[indexAt(x) - 1]);
        }

        private void endPreview() {
            removeCallbacks(resting);
            if (bubble != null) bubble.hide();
            bubble = null;
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(resting);
            if (bubble != null) bubble.remove();   // the screen was drawn again under the finger
            bubble = null;
            super.onDetachedFromWindow();
        }

        private void pick(float x) {
            index = indexAt(x);
            setContentDescription(Lang.t("colour.describe", index, palette.length));
            onChange.accept(index);
            invalidate();
        }

        /** A mostly-sideways drag chooses the colour and keeps the page from scrolling; a mostly-vertical one scrolls the page. */
        @Override public boolean onTouchEvent(MotionEvent ev) {
            float slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    dragging = false;
                    touchX = downX;
                    postDelayed(resting, android.view.ViewConfiguration.getTapTimeout());   // not at once: the finger may be starting a scroll
                    return true;
                case MotionEvent.ACTION_MOVE:
                    touchX = ev.getX();
                    if (!dragging) {
                        float dx = Math.abs(ev.getX() - downX), dy = Math.abs(ev.getY() - downY);
                        if (dx > slop && dx > dy) {
                            dragging = true;
                            removeCallbacks(resting);
                            getParent().requestDisallowInterceptTouchEvent(true);
                        } else return true;
                    }
                    pick(ev.getX());
                    preview(ev.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                    endPreview();
                    if (!dragging && Math.abs(ev.getX() - downX) <= slop && Math.abs(ev.getY() - downY) <= slop) {
                        pick(ev.getX());   // a tap
                        onDone.run();
                    } else if (dragging) onDone.run();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    endPreview();
                    if (dragging) onDone.run();
                    return true;
                default:
                    return super.onTouchEvent(ev);
            }
        }
    }

    /** The colour under a finger, large, in a white-ringed disc above it. Drawn on the window's overlay; it grows up from the finger and shrinks back. */
    private static final class ColourBubble extends android.graphics.drawable.Drawable {
        private static final float RADIUS_DP = 44, LIFT_DP = 96;   // its size, and how far its middle is above the strip's

        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), colour = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final View root;
        private final float r, lift, rim;
        private float cx, cy, grown;   // grown: 0 away .. 1 full size
        private android.animation.ValueAnimator anim;

        ColourBubble(Context c, View root) {
            this.root = root;
            r = dp(c, RADIUS_DP);
            lift = dp(c, LIFT_DP);
            rim = dp(c, 5);
            disc.setColor(0xFFFFFFFF);
            disc.setShadowLayer(dp(c, 14), 0, dp(c, 5), Colors.SHADOW);
            setBounds(0, 0, root.getWidth(), root.getHeight());
        }

        void show(float x, float stripY, int argb) {
            cx = Math.max(r, Math.min(root.getWidth() - r, x));
            cy = Math.max(r, stripY - lift);
            colour.setColor(argb);
            if (anim == null) grow(1f, 160);
            invalidateSelf();
        }

        void hide() {
            grow(0f, 140);
        }

        void remove() {
            if (anim != null) anim.cancel();
            root.getOverlay().remove(this);
        }

        private void grow(final float to, long ms) {
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(grown, to);
            anim.setDuration(ms);
            anim.setInterpolator(SMOOTH);
            anim.addUpdateListener(a -> { grown = (Float) a.getAnimatedValue(); invalidateSelf(); });
            if (to == 0f) anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { root.getOverlay().remove(ColourBubble.this); }
            });
            anim.start();
        }

        @Override public void draw(Canvas cv) {
            if (grown <= 0f) return;
            float s = 0.4f + 0.6f * grown;
            cv.save();
            cv.scale(s, s, cx, cy + r);
            disc.setAlpha(Math.round(255 * grown));
            colour.setAlpha(Math.round(255 * grown));
            cv.drawCircle(cx, cy, r, disc);
            cv.drawCircle(cx, cy, r - rim, colour);
            cv.restore();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // ---- slider -------------------------------------------------------------------------------

    private static final float SEEK_RADIUS_DP = 16;   // the thumb's, and so the ends' of the track and fill

    /**
     * A thick track with a fill and a round thumb of the same height: the stock slider is a hairline on the car. The ends of the track and of the
     * fill are the thumb's own circle, so at either end of its travel the thumb sits exactly in the end of the track.
     */
    static void styleSeek(Context c, SeekBar sb) {
        int r = Math.round(dp(c, SEEK_RADIUS_DP));
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{new SeekTrack(Colors.LINE, r, false), new SeekTrack(Colors.ACCENT, r, true)});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        sb.setProgressDrawable(ld);
        sb.setThumb(new SeekThumb(r, dp(c, 1.5f)));
        // the thumb's centre travels the padded width exactly, and the track reaches a radius past it at both ends, into the padding
        sb.setThumbOffset(r);
        sb.setSplitTrack(false);
        sb.setPadding(r, 0, r, 0);
    }

    /** The slider's thumb: a lit, slightly domed disc at control height, with a soft shadow under it (drawn as two faint discs: no software layer on a slider). */
    private static final class SeekThumb extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int r;
        private final float drop;

        SeekThumb(int r, float drop) { this.r = r; this.drop = drop; }

        @Override public void draw(Canvas cv) {
            float cx = getBounds().exactCenterX(), cy = getBounds().exactCenterY();
            int strength = Colors.SHADOW_STRENGTH;
            paint.setColor((strength * 40 / 255) << 24);
            cv.drawCircle(cx, cy + drop * 1.6f, r + drop * 1.2f, paint);
            paint.setColor((strength * 70 / 255) << 24);
            cv.drawCircle(cx, cy + drop, r + drop * 0.4f, paint);
            int[] shade = SurfaceShade.of(Colors.TEXT, SurfaceShade.Tone.CONTROL);
            paint.setColor(0xFF000000);   // the shadow's faint alpha must not carry over to the disc
            paint.setShader(new android.graphics.LinearGradient(0, cy - r, 0, cy + r, shade[0], shade[1], android.graphics.Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
        }

        @Override public int getIntrinsicWidth() { return 2 * r; }
        @Override public int getIntrinsicHeight() { return 2 * r; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /**
     * The slider's track, or its fill: a bar with round ends that reaches {@code r} beyond its bounds, which are where the thumb's centre travels.
     * The fill ends in the half circle under the thumb (its level says where that is).
     */
    private static final class SeekTrack extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private final int r;
        private final boolean fill;

        private final int colour;

        SeekTrack(int colour, int r, boolean fill) {
            this.r = r;
            this.fill = fill;
            this.colour = colour;
            paint.setColor(colour);
        }

        @Override public void draw(Canvas cv) {
            android.graphics.Rect b = getBounds();
            float end = fill ? b.width() * getLevel() / 10000f : b.width();
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;   // a right-to-left language fills from the right
            bar.set((rtl ? b.right - end : b.left) - r, b.exactCenterY() - r, (rtl ? b.right : b.left + end) + r, b.exactCenterY() + r);
            // the track is a groove (the lip shades it from above), the fill a lit bar sitting in it: the same two grammars as everywhere else
            int[] ends = fill ? SurfaceShade.of(colour, SurfaceShade.Tone.CONTROL) : SurfaceShade.groove(colour);
            paint.setShader(new android.graphics.LinearGradient(0, bar.top, 0, bar.bottom, ends[0], ends[1], android.graphics.Shader.TileMode.CLAMP));
            cv.drawRoundRect(bar, r, r, paint);
            paint.setShader(null);
            if (!fill) {   // the lip's shadow falls a little way into the groove
                int lip = (Colors.SHADOW_STRENGTH * 70 / 255) << 24;
                paint.setShader(new android.graphics.LinearGradient(0, bar.top, 0, bar.top + bar.height() * 0.5f, lip, 0, android.graphics.Shader.TileMode.CLAMP));
                cv.drawRoundRect(bar, r, r, paint);
                paint.setShader(null);
            }
        }

        @Override protected boolean onLevelChange(int level) { invalidateSelf(); return true; }
        @Override public boolean onLayoutDirectionChanged(int direction) { invalidateSelf(); return true; }
        @Override public int getIntrinsicHeight() { return 2 * r; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // ---- avatar -------------------------------------------------------------------------------

    /** Coloured disc with initials. {@code active} adds an orange ring set off from the disc by a gap. */
    static final class Avatar extends View {
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
                txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String initials;
        private final boolean active;
        private android.graphics.Bitmap photo;
        private android.graphics.BitmapShader shader;
        private float sweep = 1f;          // how much of the ring is drawn (0..1)
        private boolean countdown;         // ring is a countdown: a dim track with the remaining part on top
        private final RectF arc = new RectF();
        private float shadedFor = -1f;   // the radius the disc's gradient was made for
        private android.animation.ValueAnimator sweeper;

        Avatar(Context c, int color, String initials, boolean active) {
            super(c);
            this.initials = initials;
            this.active = active;
            disc.setColor(color | 0xFF000000);
            ring.setStyle(Paint.Style.STROKE);
            ring.setColor(Colors.ACCENT);
            ring.setStrokeWidth(dp(c, 4));
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    // The shadow follows what is drawn: the ring is a thin line with a clear gap inside it, so an active avatar casts its
                    // shadow from the disc inside the gap only (from the whole outer circle it showed through the gap as a grey polygon).
                    int in = active ? Math.round(dp(v.getContext(), 11)) : 0;
                    o.setOval(in, in, v.getWidth() - in, v.getHeight() - in);
                    o.setAlpha(1f);
                }
            });
            elevate(this, Elevation.CONTROL);
            txt.setColor(0xFFFFFFFF);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTypeface(Fonts.semibold(c));
        }

        /** The ring draws itself round the avatar (a driver was just loaded). */
        void playRing() {
            if (!active) return;
            sweep = 0f;
            sweeper = android.animation.ValueAnimator.ofFloat(0f, 1f);
            sweeper.setDuration(520);
            sweeper.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            sweeper.addUpdateListener(a -> { sweep = (float) a.getAnimatedValue(); invalidate(); });
            sweeper.start();
        }

        /** Use the ring as a countdown: 1 = full, 0 = gone. */
        void setCountdown(float remaining) {
            countdown = true;
            sweep = Math.max(0f, Math.min(1f, remaining));
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            if (sweeper != null) sweeper.cancel();
            super.onDetachedFromWindow();
        }

        void setPhoto(android.graphics.Bitmap b) {
            photo = b;
            shader = b == null ? null : new android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), cx = w / 2f, cy = getHeight() / 2f;
            float gap = active ? dp(getContext(), 7) : 0;
            float rad = w / 2f - (active ? ring.getStrokeWidth() / 2f : 0);
            if (active) {
                ring.setColor(Colors.ACCENT);
                if (countdown) {                       // dim track, the time left drawn over it
                    ring.setColor(Colors.ACCENT_DEEP);
                    cv.drawCircle(cx, cy, rad, ring);
                    ring.setColor(Colors.ACCENT);
                }
                if (sweep >= 1f && !countdown) cv.drawCircle(cx, cy, rad, ring);
                else if (sweep > 0f) {
                    arc.set(cx - rad, cy - rad, cx + rad, cy + rad);
                    ring.setStrokeCap(Paint.Cap.ROUND);
                    cv.drawArc(arc, -90f, 360f * sweep, false, ring);
                    ring.setStrokeCap(Paint.Cap.BUTT);
                }
            }
            float dr = rad - (active ? ring.getStrokeWidth() / 2f + gap : 0);
            if (photo != null) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                float scale = (2 * dr) / Math.min(photo.getWidth(), photo.getHeight());
                m.setScale(scale, scale);
                m.postTranslate(cx - photo.getWidth() * scale / 2f, cy - photo.getHeight() * scale / 2f);
                shader.setLocalMatrix(m);
                Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                pp.setShader(shader);
                cv.drawCircle(cx, cy, dr, pp);
                return;
            }
            if (dr != shadedFor) {
                int[] shade = SurfaceShade.of(disc.getColor(), SurfaceShade.Tone.CONTROL);
                disc.setShader(new android.graphics.LinearGradient(0, cy - dr, 0, cy + dr, shade[0], shade[1], android.graphics.Shader.TileMode.CLAMP));
                shadedFor = dr;
            }
            cv.drawCircle(cx, cy, dr, disc);
            txt.setTextSize(dr * 0.78f);
            cv.drawText(initials, cx, cy - (txt.descent() + txt.ascent()) / 2f, txt);
        }
    }

    /** The profile's avatar: its photo if it has one, otherwise coloured initials. */
    static Avatar avatarFor(Context c, com.chrisfriday.driverprofiles.profiles.Profile p, boolean active) {
        Avatar a = new Avatar(c, p.color, p.initials(), active);
        a.setPhoto(Photos.load(c, p));
        return a;
    }

    // ---- key type icons -----------------------------------------------------------------------

    /** Small line icons for key types: fob, NFC card, phone, watch, Bluetooth. */
    static final class KeyIcon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final String type;

        /** A lighter line than the default (2.4 dp), for a glyph that has to sit beside the launcher's own thin icons. */
        private float thinDp = -1;

        KeyIcon thin(float strokeDp) {
            thinDp = strokeDp;
            invalidate();
            return this;
        }

        KeyIcon(Context c, String type) {
            super(c);
            this.type = type;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(c, 2.4f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Colors.TEXT);
        }

        @Override protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight());
            float u = s / 24f;
            cv.save();
            cv.translate((getWidth() - s) / 2f, (getHeight() - s) / 2f);
            cv.scale(u, u);
            p.setStrokeWidth(thinDp > 0 ? dp(getContext(), thinDp) / u : 2.2f);   // drawn in a 24-unit box, so a dp width is divided by the scale
            path.reset();
            switch (type) {
                case "fob":   // rounded fob with a ring hole and a button
                    cv.drawRoundRect(new RectF(6, 3, 18, 21), 5, 5, p);
                    cv.drawCircle(12, 7.5f, 1.6f, p);
                    cv.drawCircle(12, 14, 2.2f, p);
                    break;
                case "nfc":   // card with signal arcs
                    cv.drawRoundRect(new RectF(3, 6, 21, 18), 2.5f, 2.5f, p);
                    cv.drawArc(new RectF(7, 9, 13, 15), -50, 100, false, p);
                    cv.drawArc(new RectF(9, 7, 17, 17), -50, 100, false, p);
                    break;
                case "watch":
                    cv.drawRoundRect(new RectF(6.5f, 7, 17.5f, 17), 3.5f, 3.5f, p);
                    path.moveTo(9, 7); path.lineTo(10, 3); path.lineTo(14, 3); path.lineTo(15, 7);
                    path.moveTo(9, 17); path.lineTo(10, 21); path.lineTo(14, 21); path.lineTo(15, 17);
                    cv.drawPath(path, p);
                    break;
                case "guest":  // head and shoulders
                    cv.drawCircle(12, 8.5f, 3.6f, p);
                    cv.drawArc(new RectF(4.5f, 13.5f, 19.5f, 28f), 200, 140, false, p);
                    break;
                case "plus":
                    cv.drawLine(12, 5, 12, 19, p);
                    cv.drawLine(5, 12, 19, 12, p);
                    break;
                case "bluetooth":
                    path.moveTo(7, 8); path.lineTo(17, 16); path.lineTo(12, 20.5f); path.lineTo(12, 3.5f);
                    path.lineTo(17, 8); path.lineTo(7, 16);
                    cv.drawPath(path, p);
                    break;
                default:      // phone
                    cv.drawRoundRect(new RectF(7, 3, 17, 21), 3, 3, p);
                    cv.drawLine(11, 18, 13, 18, p);
            }
            cv.restore();
        }
    }

    /** A tiny line chevron pointing left, for Back (right in a right-to-left layout). */
    static final class Chevron extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Chevron(Context c) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(c, 3));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(Colors.TEXT);
        }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) cv.scale(-1f, 1f, w / 2, h / 2);
            Path path = new Path();
            path.moveTo(w * 0.58f, h * 0.3f);
            path.lineTo(w * 0.40f, h * 0.5f);
            path.lineTo(w * 0.58f, h * 0.7f);
            cv.drawPath(path, p);
        }
    }
}
