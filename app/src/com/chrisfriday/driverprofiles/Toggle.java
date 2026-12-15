package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Big, finger-friendly on/off control drawn by hand: the same "On | Off" pill as every other two-way choice (a groove with a raised thumb under the
 *  chosen word), because the words say the state where a switch's colour and knob position have to be guessed. */
final class Toggle extends View {
    /** The size every caller gives it: two words and a thumb. */
    static final int WIDTH_DP = 122, HEIGHT_DP = 56;

    interface OnChange {
        void changed(boolean on);
    }

    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String onWord = Lang.t("common.on"), offWord = Lang.t("common.off");
    private final RectF r = new RectF();
    private boolean on;
    private float pos;          // 0 = off, 1 = on (animated)
    private OnChange listener;
    private String label = Lang.t("common.switch");
    private android.animation.ValueAnimator anim;
    private float grip;        // 0 = at rest, 1 = held down: the knob stretches under the finger
    private android.animation.ValueAnimator gripAnim;
    private float lit = 1f;     // 0 = greyed (disabled), 1 = full colour (animated)
    private android.animation.ValueAnimator fade;

    Toggle(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        thumb.setColor(Colors.THUMB);
        thumb.setShadowLayer(d * 4.8f, 0, d * 1.8f, Colors.SHADOW);   // the same raised thumb as the other selectors
        words.setTypeface(Fonts.semibold(c));
        words.setTextSize(17 * c.getResources().getDisplayMetrics().scaledDensity);
        words.setTextAlign(Paint.Align.CENTER);
        setBackground(new Ui.Recessed(c, Colors.RECESSED2, -1));
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // shadow layers need software drawing; the view is tiny
        setClickable(true);
        describe();
    }

    void setOnChange(OnChange l) {
        listener = l;
    }

    /** What TalkBack reads, e.g. "Lane assist" (", on" / ", off" is added). */
    void setLabel(String l) {
        label = l;
        describe();
    }

    private void describe() {
        setContentDescription(label + ", " + (on ? "on" : "off"));
    }

    void setOn(boolean v, boolean animate) {
        if (v == on && (pos == (v ? 1f : 0f))) return;
        on = v;
        describe();
        if (!animate) {
            if (anim != null) anim.cancel();
            pos = v ? 1f : 0f;
            invalidate();
            return;
        }
        if (anim != null) anim.cancel();   // rapid taps: one animator owns pos
        final float from = pos, to = v ? 1f : 0f;
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(from, to);
        anim = a;
        a.setDuration(240);
        a.setInterpolator(new android.view.animation.OvershootInterpolator(1.7f));   // the knob overshoots a touch, then settles
        a.addUpdateListener(an -> {
            pos = (float) an.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    /** Greys the switch or brings its colour back: faded when it is on the screen, at once while the screen is being built. */
    @Override public void setEnabled(boolean enabled) {
        boolean was = isEnabled();
        super.setEnabled(enabled);
        float to = enabled ? 1f : 0f;
        if (enabled == was) return;   // asked again while fading: let it finish
        if (fade != null) fade.cancel();
        if (!isLaidOut()) {
            lit = to;
            invalidate();
            return;
        }
        fade = android.animation.ValueAnimator.ofFloat(lit, to);
        fade.setDuration(320);
        fade.addUpdateListener(an -> {
            lit = (float) an.getAnimatedValue();
            invalidate();
        });
        fade.start();
    }

    /** A tap on the switch or anywhere on its row. */
    void flip() {
        if (!isEnabled()) return;
        setOn(!on, true);
        if (listener != null) listener.changed(on);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) holdTo(1f, 90, new android.view.animation.DecelerateInterpolator());
        else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) holdTo(0f, 260, new android.view.animation.OvershootInterpolator(2f));
        // Only a release over the switch counts (sliding off it cancels, like a stock button).
        if (e.getActionMasked() == MotionEvent.ACTION_UP
                && e.getX() >= 0 && e.getX() <= getWidth() && e.getY() >= 0 && e.getY() <= getHeight()) {
            flip();
            performClick();
        }
        return true;
    }

    private void holdTo(float to, long ms, android.animation.TimeInterpolator ip) {
        if (gripAnim != null) gripAnim.cancel();
        gripAnim = android.animation.ValueAnimator.ofFloat(grip, to);
        gripAnim.setDuration(ms);
        gripAnim.setInterpolator(ip);
        gripAnim.addUpdateListener(an -> { grip = (float) an.getAnimatedValue(); invalidate(); });
        gripAnim.start();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
        float inset = 4 * d, half = (w - 2 * inset) / 2f;
        // On is the left word, as in every selector: pos 1 puts the thumb there, and it overshoots a touch on the way
        float left = inset + half * (1f - pos);
        // held down, the thumb stretches toward the word it will move to, then springs back
        float stretch = half * 0.2f * grip;
        float lead = on ? -1f : 1f;
        float l = left - (lead < 0 ? stretch : 0), rt = left + half + (lead > 0 ? stretch : 0);
        l = Math.max(inset * 0.5f, l);
        rt = Math.min(w - inset * 0.5f, rt);
        r.set(l, inset, rt, h - inset);
        thumb.setAlpha(Math.round(110 + 145 * lit));
        cv.drawRoundRect(r, (h - 2 * inset) / 2f, (h - 2 * inset) / 2f, thumb);
        words.setColor(Colors.TEXT);
        words.setAlpha(Math.round(110 + 145 * lit));
        float base = h / 2f - (words.descent() + words.ascent()) / 2f;
        cv.drawText(onWord, inset + half / 2f, base, words);
        cv.drawText(offWord, inset + half * 1.5f, base, words);
    }
}
