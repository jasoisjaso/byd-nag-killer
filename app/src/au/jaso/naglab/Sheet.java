package au.jaso.naglab;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The app's own pop-up: a dark rounded panel with the same type and buttons as the rest
 * of the app, instead of the system's grey box with teal capitals. Title, a body that scrolls
 * if it has to, and the buttons, which stay above the keyboard.
 */
final class Sheet {
    private final MainActivity a;
    private final Dialog d;
    private final LinearLayout body, panel;
    private final Buttons buttons;
    private Runnable onDismiss;

    Sheet(MainActivity a, String title) {
        this.a = a;
        d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(MainActivity.round(0xFF232427, a.dp(18)));
        panel.setPadding(a.dp(36), a.dp(30), a.dp(36), a.dp(24));
        panel.setFocusableInTouchMode(true);   // so a number field doesn't grab focus on open

        TextView t = a.text(title, 28, MainActivity.TEXT, true);
        panel.addView(t);

        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.dp(24));
        sv.addView(body, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1f);
        sp.topMargin = a.dp(14);
        panel.addView(sv, sp);

        buttons = new Buttons(a);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = a.dp(22);
        panel.addView(buttons, bp);
    }

    /** A paragraph. */
    Sheet text(String s) {
        return text(s, MainActivity.TEXT, 20);
    }

    Sheet note(String s) {
        return text(s, MainActivity.SUB, 17);
    }

    private Sheet text(String s, int color, float sp) {
        TextView t = a.text(s, sp, color, false);
        t.setLineSpacing(a.dp(5), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = body.getChildCount() == 0 ? 0 : a.dp(14);
        body.addView(t, lp);
        return this;
    }

    /** Something to read off and type elsewhere (a web address): big, on its own line. */
    Sheet big(String s) {
        TextView t = a.text(s, 28, MainActivity.TEXT, true);
        t.setTextIsSelectable(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = a.dp(8);
        body.addView(t, lp);
        return this;
    }

    /** Numbered steps: the number stands clear on the left, the words line up on their own edge. */
    Sheet steps(String... items) {
        for (int i = 0; i < items.length; i++) {
            LinearLayout row = new LinearLayout(a);
            TextView n = a.text(String.valueOf(i + 1), 20, MainActivity.SUB, true);
            row.addView(n, new LinearLayout.LayoutParams(a.dp(40), -2));
            TextView t = a.text(items[i], 20, MainActivity.TEXT, false);
            t.setLineSpacing(a.dp(5), 1f);
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(14);
            body.addView(row, lp);
        }
        return this;
    }

    Sheet view(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = body.getChildCount() == 0 ? 0 : a.dp(8);
        body.addView(v, lp);
        return this;
    }

    LinearLayout body() {
        return body;
    }

    /** A button. primary = the white one (one per sheet). Closes the sheet, then runs. */
    Sheet button(String label, boolean primary, final Runnable r) {
        TextView b = a.text(label, 20, primary ? MainActivity.BG : MainActivity.TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(MainActivity.round(primary ? MainActivity.TEXT : MainActivity.RAISED, a.dp(10)));
        b.setClickable(true);
        b.setOnClickListener(v -> {
            d.dismiss();
            if (r != null) r.run();
        });
        buttons.add(b);
        return this;
    }

    /**
     * The buttons: one row against the right edge. When they don't all fit (About has four,
     * other languages have longer words, the screen can be upright) they first get a little
     * narrower, and if that isn't enough they take another row. Rows fill from the first
     * button, so the white one ends up last, bottom right.
     *
     * A plain row squeezed whatever came last: upright, About's Close was a sliver and the
     * Language box couldn't show its last language at all.
     */
    private static final class Buttons extends ViewGroup {
        private final MainActivity a;
        private final int gap, rowGap;
        /** One per row, set by onMeasure: {first child, one past the last, the row's width}. */
        private final List<int[]> rows = new ArrayList<>();

        Buttons(MainActivity a) {
            super(a);
            this.a = a;
            gap = a.dp(16);
            rowGap = a.dp(12);
        }

        /** The button's own padding is the narrower one; onMeasure adds the rest as width. */
        void add(TextView b) {
            b.setPadding(a.dp(SIDE_NARROW), 0, a.dp(SIDE_NARROW), 0);
            addView(b, new LayoutParams(-2, a.dp(68)));
        }

        /** In dp: the room at each side of a button's words and the least a button is wide.
         *  As usual, and narrower: used when that is what gets them all into one row. */
        private static final int SIDE = 30, LEAST = 150, SIDE_NARROW = 20, LEAST_NARROW = 120;

        /** Each button's width, as usual or narrower; returns how wide they are side by side. */
        private int widths(int[] out, boolean narrower) {
            int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), row = 0;
            int more = narrower ? 0 : 2 * (a.dp(SIDE) - a.dp(SIDE_NARROW));
            for (int i = 0; i < out.length; i++) {
                getChildAt(i).measure(any, any);   // its words plus the narrower padding
                out[i] = Math.max(a.dp(narrower ? LEAST_NARROW : LEAST), getChildAt(i).getMeasuredWidth() + more);
                row += (i > 0 ? gap : 0) + out[i];
            }
            return row;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int room = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                    ? Integer.MAX_VALUE : MeasureSpec.getSize(widthSpec);
            int n = getChildCount();
            int[] wide = new int[n];
            // Too wide for one row: narrower, if that gets them into one (German About, four
            // buttons). Otherwise the usual size, on as many rows as it takes.
            if (widths(wide, false) > room && widths(wide, true) > room) widths(wide, false);
            rows.clear();
            int first = 0, x = 0, rowHeight = 0, widest = 0, height = 0;
            for (int i = 0; i < n; i++) {
                View c = getChildAt(i);
                // No wider than the box: a label longer than that wraps inside its button.
                int w = Math.min(wide[i], room);
                c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(c.getLayoutParams().height, MeasureSpec.EXACTLY));
                if (i > first && x + gap + w > room) {   // doesn't fit beside the others: next row
                    rows.add(new int[]{first, i, x});
                    height += rowHeight + rowGap;
                    first = i;
                    x = 0;
                    rowHeight = 0;
                }
                x += (i > first ? gap : 0) + w;
                rowHeight = Math.max(rowHeight, c.getMeasuredHeight());
                widest = Math.max(widest, x);
            }
            if (n > 0) {
                rows.add(new int[]{first, n, x});
                height += rowHeight;
            }
            setMeasuredDimension(resolveSize(widest, widthSpec), resolveSize(height, heightSpec));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int y = 0;
            for (int[] row : rows) {
                int x = r - l - row[2], rowHeight = 0;
                for (int i = row[0]; i < row[1]; i++) {
                    View c = getChildAt(i);
                    c.layout(x, y, x + c.getMeasuredWidth(), y + c.getMeasuredHeight());
                    x += c.getMeasuredWidth() + gap;
                    rowHeight = Math.max(rowHeight, c.getMeasuredHeight());
                }
                y += rowHeight + rowGap;
            }
        }
    }

    /** A quiet line at the left of the buttons, always in sight while the middle scrolls. */
    Sheet hint(String s) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ViewGroup.LayoutParams was = buttons.getLayoutParams();
        panel.removeView(buttons);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, -2, 1f);
        hp.rightMargin = a.dp(18);
        row.addView(a.text(s, 15, MainActivity.SUB, false), hp);
        row.addView(buttons, new LinearLayout.LayoutParams(-2, -2));
        panel.addView(row, was);
        return this;
    }

    Sheet onDismiss(Runnable r) {
        onDismiss = r;
        return this;
    }

    /** Close it (runs the onDismiss hook). Safe to call twice. */
    void dismiss() {
        if (d.isShowing()) d.dismiss();
    }

    void show() {
        d.setContentView(panel);
        d.setOnDismissListener(x -> {
            if (onDismiss != null) onDismiss.run();
        });
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
            int width = Math.min(a.dp(820), dm.widthPixels - a.dp(48));
            // taller than the screen allows (the car's own bars take the top and bottom): cap it,
            // and the body scrolls inside while the buttons stay put
            int max = dm.heightPixels - a.dp(140);
            // The window keeps a margin of its own around the panel (16 dp a side on Android
            // 11), so the panel is measured at the width it really gets: at the window's width
            // it came out shorter than it is whenever a line wrapped once more. And the cap is
            // on the panel: a panel one line too tall used to lose the margin's height as well
            // (48 px less than a panel that just fitted).
            View frame = w.getDecorView();
            panel.measure(View.MeasureSpec.makeMeasureSpec(width - frame.getPaddingLeft() - frame.getPaddingRight(),
                    View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            w.setLayout(width, panel.getMeasuredHeight() > max
                    ? max + frame.getPaddingTop() + frame.getPaddingBottom() : WindowManager.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.72f);
            // the buttons stay above the keyboard, and the keyboard only comes up when a field is tapped
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        // settles in: a small rise and fade, like the tabs
        panel.setAlpha(0f);
        panel.setTranslationY(a.dp(18));
        d.show();
        panel.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
    }
}
