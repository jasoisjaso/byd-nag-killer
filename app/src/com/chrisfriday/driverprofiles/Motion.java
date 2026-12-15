package com.chrisfriday.driverprofiles;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.chrisfriday.driverprofiles.profiles.Elevation;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * The shared motions: a section folding open or shut, a line changing its words or colour, controls coming and going in a block that is drawn again.
 * The rule they all keep, written here once: **a view has one motion of a kind at a time**. A new one takes over from where the old one got to, and
 * the old one's ending never happens, so something turned round half way ends as the last call said. (Two height animations on one section used to
 * leave it hidden under a switch that said it was open.) Controls that animate only themselves (switches, selectors, tick boxes, sliders) do their own.
 *
 * THE INTERFACE: {@link #press} and {@link #stagger}; {@link #folded} and {@link #unfold}; {@link #reword} and {@link #recolour}; {@link #redrawn}; and for a caller building its own
 * motion, {@link #height}, {@link #run}, {@link #MOVE_MS} and {@link #MOVE}. Main thread.
 */
final class Motion {
    static final long MOVE_MS = 440;
    static final TimeInterpolator MOVE = new android.view.animation.PathInterpolator(0.22f, 0.6f, 0.2f, 1f);

    private Motion() {}

    /** The height animation each view is in, and the other running animation ({@link #run}) each view owns. Entries go when the animation ends. */
    private static final Map<View, Animator> heights = new WeakHashMap<>(), runs = new WeakHashMap<>();
    /** Controls on their way out of a block, still folding away: a block drawn again meanwhile doesn't take them for its own. */
    private static final Set<View> leaving = java.util.Collections.newSetFromMap(new WeakHashMap<>());

    // ---- principles worn lightly: a press that gives and springs back, items arriving one after another ----------------

    /**
     * THE press feedback, for every tappable in the app (buttons, cards, rows, discs): the view gives a little under the finger and sinks toward what it
     * stands on as its shadow collapses ({@link Elevation}), then springs back past rest and settles on release. It adds a touch listener and leaves the
     * click alone. Nothing else may animate a press: a button that moved differently from a card would break the one picture of how the screen is built.
     */
    /**
     * How far a pressed view's shadow collapses, by the rules in {@link Elevation}: the whole view looks pushed down toward the surface it stood on.
     * Zero for a view that casts no shadow. Add it as {@code translationZ} when the finger goes down; {@link #sinkY} goes with it.
     */
    static float sinkZ(View v) { float e = v.getElevation(), d = v.getResources().getDisplayMetrics().density; return (Elevation.pressed(e / d) - e / d) * d; }

    /** How far down the view moves as its shadow collapses ({@link Elevation#travel}). Zero without a shadow. */
    static float sinkY(View v) {
        float d = v.getResources().getDisplayMetrics().density;
        return d * Elevation.travel(v.getElevation() / d);
    }

    /** The view's height above what it stands on, in dp. */
    private static float heightDp(View v) { return v.getElevation() / v.getResources().getDisplayMetrics().density; }

    /**
     * A thing arriving from nowhere (a bubble, a floating card) rises to the height it was given as it appears, instead of popping its shadow in. Call it
     * where the view is faded or slid in; {@link #lower} is the same on the way out. Heights come from {@link Elevation}, so the view must already have one.
     */
    static void rise(View v, long ms) {
        float to = v.getElevation();
        v.setElevation(0f);
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, "elevation", 0f, to);
        a.setDuration(ms);
        a.setInterpolator(Ui.SMOOTH);
        a.start();
    }

    /** A thing leaving lowers to the floor as it goes ({@link #rise}). */
    static void lower(View v, long ms) {
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, "elevation", v.getElevation(), 0f);
        a.setDuration(ms);
        a.setInterpolator(Ui.SMOOTH);
        a.start();
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void press(View v) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    view.animate().cancel();
                    float down = Elevation.pressScale(heightDp(view));
                    view.animate().scaleX(down).scaleY(down).translationY(sinkY(view)).translationZ(sinkZ(view)).setStartDelay(0).setDuration(90).setInterpolator(new android.view.animation.DecelerateInterpolator());
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    float h = heightDp(view);
                    view.animate().scaleX(1f).scaleY(1f).translationY(0).translationZ(0).setStartDelay(0).setDuration(Elevation.settleMs(h)).setInterpolator(new android.view.animation.OvershootInterpolator(Elevation.overshoot(h)));
                    break;
                default: break;
            }
            return false;
        });
    }

    /** Items arriving one after another, each rising and fading in a beat after the one before (overlap, so the group reads as one gesture). */
    static void stagger(List<View> items, long firstDelayMs) {
        for (int i = 0; i < items.size(); i++) {
            View v = items.get(i);
            float rise = v.getResources().getDisplayMetrics().density * 16;
            v.animate().cancel();
            v.setAlpha(0f);
            v.setTranslationY(rise);
            v.animate().alpha(1f).translationY(0).setStartDelay(firstDelayMs + 55L * i).setDuration(MOVE_MS).setInterpolator(MOVE);
        }
    }

    /** A row that has just been added to a list: it unfolds from nothing as it fades up, and a beat later settles with a little slide in from the side. */
    static void arrive(final View v) {
        v.setAlpha(0f);
        v.post(() -> {
            View parent = (View) v.getParent();
            if (parent == null || parent.getWidth() == 0) { v.setAlpha(1f); return; }
            v.measure(View.MeasureSpec.makeMeasureSpec(parent.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            float slide = v.getResources().getDisplayMetrics().density * 28;
            v.setTranslationX(-slide);
            v.animate().alpha(1f).translationX(0).setStartDelay(MOVE_MS / 8).setDuration(MOVE_MS * 7 / 8).setInterpolator(MOVE);
            height(v, 0, v.getMeasuredHeight(), null);
        });
    }

    /** A row that is going: it slides off to the side as it fades, and the rows below close up behind it. {@code done} runs once it has gone. */
    static void vanish(final View v, Runnable done) {
        float slide = v.getResources().getDisplayMetrics().density * 40;
        v.animate().cancel();
        v.animate().alpha(0f).translationX(slide).setStartDelay(0).setDuration(MOVE_MS * 3 / 4).setInterpolator(new android.view.animation.AccelerateInterpolator(1.2f));
        height(v, v.getHeight(), 0, done);
    }

    // ---- one motion at a time ---------------------------------------------------------------------

    /** Move a view's height from one value to another; its content is clipped to the height meanwhile. Afterwards it wraps again, then {@code done}. */
    static void height(final View v, int from, final int to, final Runnable done) {
        final ViewGroup.LayoutParams lp = v.getLayoutParams();
        ValueAnimator a = ValueAnimator.ofInt(from, to);
        a.addUpdateListener(an -> { lp.height = (Integer) an.getAnimatedValue(); v.setLayoutParams(lp); });
        stop(heights, v);
        lp.height = from;
        v.setLayoutParams(lp);
        start(heights, v, a, MOVE_MS, () -> {
            if (to > 0) { lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; v.setLayoutParams(lp); }
            if (done != null) done.run();
        });
    }

    /** Run {@code step} with 0..1 along the house spring, then {@code done}, as {@code owner}'s motion: an earlier one of that view's stops. */
    static void run(View owner, long ms, final Consumer<Float> step, Runnable done) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.addUpdateListener(an -> step.accept((Float) an.getAnimatedValue()));
        stop(runs, owner);
        start(runs, owner, a, ms, done);
    }

    private static void stop(Map<View, Animator> running, View v) {
        Animator old = running.remove(v);
        if (old != null) old.cancel();
    }

    private static void start(final Map<View, Animator> running, final View v, ValueAnimator a, long ms, final Runnable done) {
        a.setDuration(ms);
        a.setInterpolator(MOVE);
        a.addListener(new AnimatorListenerAdapter() {
            private boolean superseded;
            @Override public void onAnimationCancel(Animator an) { superseded = true; }
            @Override public void onAnimationEnd(Animator an) {
                if (superseded) return;
                running.remove(v);
                if (done != null) done.run();
            }
        });
        running.put(v, a);
        a.start();
    }

    // ---- sections ---------------------------------------------------------------------------------

    /** A block under a row, drawn open or shut as a screen is built; {@link #unfold} moves it from there. */
    static void folded(View box, boolean open) {
        box.setTag(open ? "fold:open" : "fold:shut");
        box.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    /**
     * Opens or closes a block under a row the way an expanding row does: it grows as it fades up, or fades and folds away. Turned round while moving,
     * it carries on from where it is. Does nothing when it is already so.
     */
    static void unfold(final View box, boolean open) {
        if ((open ? "fold:open" : "fold:shut").equals(box.getTag())) return;
        box.setTag(open ? "fold:open" : "fold:shut");
        box.animate().cancel();
        final boolean showing = box.getVisibility() == View.VISIBLE;
        final int from = showing ? box.getHeight() : 0;
        if (open) {
            if (!showing) { box.setAlpha(0f); box.setVisibility(View.VISIBLE); }
            View parent = (View) box.getParent();
            int w = parent != null && parent.getWidth() > 0 ? parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight() : Kit.dp(box.getContext(), 600);
            box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            box.animate().alpha(1f).setStartDelay(MOVE_MS / 8).setDuration(MOVE_MS * 7 / 8).setInterpolator(MOVE);
            height(box, from, box.getMeasuredHeight(), null);
        } else {
            box.animate().alpha(0f).setStartDelay(0).setDuration(MOVE_MS * 3 / 4).setInterpolator(MOVE);
            height(box, from, 0, () -> { box.setVisibility(View.GONE); box.setAlpha(1f); });
        }
    }

    // ---- lines ------------------------------------------------------------------------------------

    /**
     * Changes the words of a line under a title without a jump: the old ones fade out, the line grows or shrinks to fit the new ones as they fade
     * up. A change that arrives while an earlier one is still under way takes over from it. Does nothing when the line already says so, or is about to.
     */
    static void reword(final TextView line, final String words) {
        Object heading = line.getTag();   // what a change under way is going to say
        if (words.equals(heading != null ? heading : line.getText().toString())) return;
        line.setTag(words);
        line.animate().cancel();
        line.animate().alpha(0f).setStartDelay(0).setDuration(MOVE_MS / 3).setInterpolator(MOVE).withEndAction(() -> {
            int from = line.getHeight(), width = line.getWidth();
            line.setText(words);
            line.setTag(null);
            if (width > 0) {
                line.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
                if (line.getMeasuredHeight() != from) height(line, from, line.getMeasuredHeight(), null);
            }
            line.animate().alpha(1f).setStartDelay(0).setDuration(MOVE_MS * 3 / 4).setInterpolator(MOVE).withEndAction(null);
        });
    }

    /** Changes a line's colour without a jump, from whatever it is showing now. */
    static void recolour(final TextView line, final int colour) {
        final int from = line.getCurrentTextColor();
        final android.animation.ArgbEvaluator between = new android.animation.ArgbEvaluator();
        run(line, MOVE_MS * 3 / 4, f -> line.setTextColor((Integer) between.evaluate(f, from, colour)), null);
    }

    // ---- a block drawn again ----------------------------------------------------------------------

    /**
     * {@code slot}'s block of controls was {@code before} and has been drawn again as {@code after} (either may be null): take it there. What both have
     * stays where it is (columns inside are compared the same way), what has gone folds away from where it stood, and what is new folds out.
     */
    static void redrawn(ViewGroup slot, View before, View after, int width) {
        if (before == null) {
            if (after != null) appear(after, width, null);
        } else if (after == null) {
            if (before.getParent() instanceof ViewGroup) ((ViewGroup) before.getParent()).removeView(before);   // still inside the old row that was drawn over
            before.setTag(null);   // it is on its way out, and no longer the slot's block
            slot.addView(before);
            leave(before);
        } else {
            if (heights.containsKey(before)) appear(after, width, before);   // the block was still folding out: carry on from there
            if (column(before) && column(after)) morph((LinearLayout) before, (LinearLayout) after, width);
        }
    }

    private static boolean column(View v) { return v instanceof LinearLayout && ((LinearLayout) v).getOrientation() == LinearLayout.VERTICAL; }

    private static void morph(LinearLayout before, LinearLayout after, int width) {
        int inner = width - after.getPaddingLeft() - after.getPaddingRight();
        List<View> was = new ArrayList<>(), going = new ArrayList<>(), now = new ArrayList<>();
        for (int i = 0; i < before.getChildCount(); i++) {
            View v = before.getChildAt(i);
            if (leaving.contains(v)) going.add(v);
            else if (v.getVisibility() == View.VISIBLE) was.add(v);
        }
        for (int i = 0; i < after.getChildCount(); i++) now.add(after.getChildAt(i));
        int next = 0;   // the first of the old controls not yet accounted for
        for (View v : now) {
            int found = -1;
            for (int k = next; k < was.size() && found < 0; k++) if (likeness(was.get(k)).equals(likeness(v))) found = k;
            if (found < 0) {
                View back = null;   // the same control, still folding away from an earlier change: it comes back from there
                for (View g : going) if (back == null && likeness(g).equals(likeness(v))) back = g;
                going.remove(back);
                appear(v, inner, back);
                continue;
            }
            for (; next < found; next++) moveOut(was.get(next), before, after, after.indexOfChild(v));
            View old = was.get(found);
            if (heights.containsKey(old)) appear(v, inner, old);   // the one it replaces was still folding out: carry on from there
            if (column(v) && column(old)) morph((LinearLayout) old, (LinearLayout) v, inner);
            next = found + 1;
        }
        for (; next < was.size(); next++) moveOut(was.get(next), before, after, after.getChildCount());
    }

    /** What makes a control of the old drawing the same one as in the new: its kind and the first words in it (its label). */
    private static String likeness(View v) {
        TextView t = firstText(v);
        return v.getClass().getName() + (column(v) ? "|column|" : "|") + (t == null ? "" : t.getText());
    }

    private static TextView firstText(View v) {
        if (v instanceof TextView) return (TextView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            TextView t = firstText(((ViewGroup) v).getChildAt(i));
            if (t != null) return t;
        }
        return null;
    }

    private static void moveOut(View v, LinearLayout from, LinearLayout to, int at) {
        from.removeView(v);
        to.addView(v, at);
        leave(v);
    }

    /** Fold a control away from where it is and take it out of the block. */
    private static void leave(final View v) {
        leaving.add(v);
        v.animate().cancel();
        v.animate().alpha(0f).setStartDelay(0).setDuration(MOVE_MS * 3 / 4).setInterpolator(MOVE);
        height(v, v.getHeight(), 0, () -> {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        });
    }

    /** Fold a control that has just been drawn out, fading up: from nothing, or from where {@code like}, the one it takes over from, has got to. */
    private static void appear(final View v, int width, View like) {
        if (v.getVisibility() != View.VISIBLE) return;
        final ViewGroup.LayoutParams lp = v.getLayoutParams();
        final int own = lp.height;   // a fixed height (a slider's) is kept; -2 wraps
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        v.setAlpha(like == null ? 0f : like.getAlpha());
        v.animate().alpha(1f).setStartDelay(MOVE_MS / 8).setDuration(MOVE_MS * 7 / 8).setInterpolator(MOVE);
        height(v, like == null ? 0 : like.getHeight(), own > 0 ? own : v.getMeasuredHeight(), () -> { lp.height = own; v.setLayoutParams(lp); });
    }
}
