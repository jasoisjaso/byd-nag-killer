package com.chrisfriday.driverprofiles;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * A list of choices in a card, one chosen: a radio, a lead picture, a title and a line under it. The chosen row takes the accent tint and an accent
 * bar, and moving the choice animates the tint and the radio together. The caller says what each row looks like and what choosing one does; how the
 * list is drawn and how it moves is in here, once.
 */
final class ChoiceList {
    /** The row at this index was chosen (by a tap; not called for the first draw). */
    interface Chosen { void on(int index); }

    private static final class Row {
        final View lead; final String title, sub;
        Row(View lead, String title, String sub) { this.lead = lead; this.title = title; this.sub = sub; }
    }

    private final Context c;
    private final int accent;
    private final Chosen chosen;
    private final List<Row> rows = new ArrayList<>();
    private View[] groups, bars;
    private Ui.Radio[] radios;
    private float[] level;
    private int tintMax;

    ChoiceList(Context c, int accent, Chosen chosen) {
        this.c = c; this.accent = accent; this.chosen = chosen;
    }

    /** Add a row, in order. {@code lead} is shown 56 dp across. */
    ChoiceList add(View lead, String title, String sub) {
        rows.add(new Row(lead, title, sub));
        return this;
    }

    /** Lay the rows out in {@code card}, with the row at {@code start} already chosen: drawn that way, not animated into it. */
    void show(LinearLayout card, int start) {
        final int count = rows.size();
        groups = new View[count]; bars = new View[count]; radios = new Ui.Radio[count]; level = new float[count];
        tintMax = Ui.mix(Colors.CARD, accent, 0.09f);
        for (int i = 0; i < count; i++) {
            final int idx = i;
            Row r = rows.get(i);
            LinearLayout group = new LinearLayout(c);
            View bar = new View(c);
            bar.setBackgroundColor(Colors.CARD);
            group.addView(bar, new LinearLayout.LayoutParams(Kit.dp(c, 4), -1));
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Kit.dp(c, 16), Kit.dp(c, 14), Kit.dp(c, Panels.ROW_PAD_R), Kit.dp(c, 14));
            row.setBackground(Panels.pressed(Ui.mix(Colors.CARD, Colors.TEXT, 0.08f)));
            row.setClickable(true);
            Ui.Radio radio = new Ui.Radio(c);
            radios[i] = radio;
            row.addView(radio, new LinearLayout.LayoutParams(Kit.dp(c, 30), Kit.dp(c, 30)));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(Kit.dp(c, 56), Kit.dp(c, 56));
            ll.setMarginStart(Kit.dp(c, 18));
            row.addView(r.lead, ll);
            LinearLayout texts = Panels.vertical(c);
            texts.setPaddingRelative(Kit.dp(c, 18), 0, 0, 0);
            texts.addView(Kit.text(c, r.title, 21, Colors.TEXT, true));
            texts.addView(Kit.text(c, r.sub, 16, Colors.SUB, false));
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
            row.setOnClickListener(v -> choose(idx));
            group.addView(row, new LinearLayout.LayoutParams(0, -2, 1f));
            groups[i] = group;
            bars[i] = bar;
            if (i > 0) card.addView(Panels.divider(c));
            card.addView(group);
        }
        if (start < 0 || start >= count) return;
        level[start] = 1f;
        groups[start].setBackgroundColor(tintMax);
        bars[start].setBackgroundColor(accent);
        for (int j = 0; j < count; j++) radios[j].setOn(j == start, false);
    }

    private void choose(int idx) {
        chosen.on(idx);
        for (int j = 0; j < groups.length; j++) {
            final int jj = j;
            final float from = level[j], to = j == idx ? 1f : 0f;
            radios[j].setOn(j == idx, true);
            if (from == to) continue;
            ValueAnimator va = ValueAnimator.ofFloat(from, to);
            va.setDuration(320);
            va.setInterpolator(Ui.SMOOTH);
            va.addUpdateListener(an -> {
                float f = (Float) an.getAnimatedValue();
                level[jj] = f;
                groups[jj].setBackgroundColor(Ui.mix(Colors.CARD, tintMax, f));
                bars[jj].setBackgroundColor(Ui.mix(Colors.CARD, accent, f));
            });
            va.start();
        }
    }
}
