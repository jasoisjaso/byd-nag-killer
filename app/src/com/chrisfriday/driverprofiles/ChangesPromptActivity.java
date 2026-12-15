package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.chrisfriday.driverprofiles.profiles.ChangeDetector;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Setting;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Set;

/**
 * "You changed N settings. Save them to [name]'s profile?" Shown once the car is in Park, listing every
 * setting that differs from the profile with a tick box each, so the driver keeps only what they want
 * (spec 7.2). Safety systems start unticked.
 */
public class ChangesPromptActivity extends Activity {
    private TextView save;
    private Boolean greyed;   // how Save is drawn now; null before the first time
    private static final int SAVE_FADE_MS = 240;
    private int shownGround;   // the colour behind Save as drawn now
    private android.animation.ValueAnimator saveFade;

    /** The question while this screen exists (main thread). */
    private static ChangesPromptActivity open;
    /** The question on screen. */
    private ChangeDetector.Prompt asking;

    /** Put the waiting question ({@link ChangeDetector#waiting}) in front of the driver. */
    static void ask(Context c) {
        c.startActivity(new Intent(c, ChangesPromptActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** There is nothing left to ask (main thread). */
    static void close() {
        if (open != null) open.finish();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        open = this;
        if (!show(Cars.changeDetector.waiting())) { finish(); return; }
        Kit.riseIn(sheet);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (leaving) return;   // on its way out: finish() asks again once it has gone
        ChangeDetector.Prompt next = Cars.changeDetector.waiting();
        if (next != null && next.sameQuestion(asking)) asking = next;
        else if (!show(next)) finish();
    }

    @Override public void onBackPressed() { dismiss(); }

    @Override protected void onDestroy() {
        if (open == this) open = null;
        super.onDestroy();   // not an answer: the screen drawn again (light or dark changed) asks the same
    }

    /** "Not now": answered, and gone. */
    private void dismiss() {
        Cars.changeDetector.answered(asking);
        finish();
    }

    /** Draw {@code pr}. @return false when there is nothing to draw (no question, or its driver is gone) */
    private boolean show(final ChangeDetector.Prompt pr) {
        if (pr == null) return false;
        Profile found = null;
        try { found = Cars.store(this).get(pr.profileId); } catch (IOException ignored) { }
        if (found == null || pr.changes.isEmpty()) {
            Cars.changeDetector.answered(pr);
            return false;
        }
        final Profile p = found;
        asking = pr;
        greyed = null;
        Theme.refresh(this);
        Theme.applyBase(p.color | 0xFF000000);   // drawn in the colour of the driver it is asking about
        Window w = getWindow();
        w.setGravity(Gravity.CENTER);
        w.setLayout(sheetWidth(), WindowManager.LayoutParams.WRAP_CONTENT);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0.55f);
        setFinishOnTouchOutside(false);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.overlay(this, 28));
        card.setPadding(Kit.dp(this, 36), Kit.dp(this, 32), Kit.dp(this, 36), Kit.dp(this, 28));
        int n = pr.changes.size();
        card.addView(Kit.text(this, n == 1 ? Lang.t("changes.title.one") : Lang.t("changes.title.many", n), 28, Colors.TEXT, true));
        TextView q = Kit.text(this, Lang.t("changes.choose", p.name), 20, Colors.SUB, false);
        q.setPadding(0, Kit.dp(this, 10), 0, Kit.dp(this, 18));
        card.addView(q);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (ChangeDetector.Change c : pr.changes) list.addView(row(c));
        ScrollView sv = new ScrollView(this) {   // grows with the list, then scrolls
            @Override protected void onMeasure(int wSpec, int hSpec) {
                // 380 dp at most, and less when the window is short (split screen, or the car turned upright and split)
                int maxDp = Math.min(380, Math.max(140, getResources().getConfiguration().screenHeightDp - 300));
                super.onMeasure(wSpec, View.MeasureSpec.makeMeasureSpec(Kit.dp(getContext(), maxDp), View.MeasureSpec.AT_MOST));
            }
        };
        sv.addView(list);
        card.addView(sv);

        // like a Mac sheet: the rarely used choice on the left, the two real choices on the right with the main one last
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Kit.dp(this, 26), 0, Kit.dp(this, 4));   // room below for the pills' shadows
        TextView never = Controls.small(this, ButtonSpec.Role.SECONDARY, Lang.t("changes.never"), v -> {
            try { Cars.changeDetector.disable(p, Cars.store(this)); } catch (IOException ignored) { }
            Toast.makeText(this, Lang.t("changes.never.done", p.name), Toast.LENGTH_LONG).show();
            finish();
        });
        row.addView(never);
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        row.addView(Controls.secondary(this, Lang.t("changes.notnow"), v -> dismiss()));
        save = Controls.primary(this, "", v -> {
            if (asking.ticked.isEmpty()) return;
            try {
                Cars.changeDetector.accept(p, asking, asking.ticked, Cars.store(this));
                Toast.makeText(this, Lang.t("changes.saved", p.name), Toast.LENGTH_SHORT).show();
            } catch (IOException e) {
                Toast.makeText(this, Lang.t("changes.savefail", Lang.detail(e.getMessage())), Toast.LENGTH_SHORT).show();
            }
            finish();
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.setMarginStart(Kit.dp(this, 14));
        row.addView(save, sp);
        card.addView(row);
        refreshSave();
        Ui.direction(getWindow().getDecorView());
        setContentView(card, new android.view.ViewGroup.LayoutParams(sheetWidth(), android.view.ViewGroup.LayoutParams.WRAP_CONTENT));   // a fixed width: the spacer in the button row would otherwise stretch the window across the screen
        Ui.spillShadows(card);
        sheet = card;
        return true;
    }

    private View sheet;
    private boolean leaving;

    /** 820 dp on the full screen; in half of it, or with the car turned upright, as wide as the window allows. */
    private int sheetWidth() {
        return Kit.dp(this, Math.min(820, getResources().getConfiguration().screenWidthDp - 32));
    }

    /** The window changed shape (rotation, split screen): the prompt stays, resized to fit. */
    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        getWindow().setLayout(sheetWidth(), WindowManager.LayoutParams.WRAP_CONTENT);
        if (sheet != null) {
            sheet.getLayoutParams().width = sheetWidth();
            sheet.requestLayout();
        }
    }

    /** Closing sinks the sheet away first instead of cutting it off. */
    @Override public void finish() {
        if (sheet == null || leaving) { super.finish(); return; }
        leaving = true;
        Kit.settleOut(sheet, () -> {
            ChangesPromptActivity.super.finish();
            if (Cars.changeDetector.waiting() != null) ask(getApplicationContext());   // asked again while this one was leaving
        });
    }

    private View row(final ChangeDetector.Change c) {
        final Ui.Check box = new Ui.Check(this);
        box.setOn(asking.ticked.contains(c.setting));
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Kit.dp(this, 10), 0, Kit.dp(this, 10));
        r.setClickable(true);
        r.setContentDescription(c.setting.label());
        r.addView(box, new LinearLayout.LayoutParams(Kit.dp(this, 36), Kit.dp(this, 36)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPaddingRelative(Kit.dp(this, 20), 0, 0, 0);
        text.addView(Kit.text(this, c.setting.label(), 22, Colors.TEXT, true));
        text.addView(Kit.text(this, Describe.change(Cars.car(this), c.setting, c.saved, c.current), 18, Colors.SUB, false));
        if (c.setting.isSafety()) text.addView(Kit.text(this, Lang.t("changes.safety"), 16, Colors.WARN, false));
        r.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        Motion.press(r);
        r.setOnClickListener(v -> {
            if (!asking.ticked.remove(c.setting)) asking.ticked.add(c.setting);
            box.setOn(asking.ticked.contains(c.setting), true);
            refreshSave();
        });
        return r;
    }

    private void refreshSave() {
        int n = asking.ticked.size();
        save.setText(n == 0 ? Lang.t("changes.save.none") : n == 1 ? Lang.t("changes.save.one") : Lang.t("changes.save.many", n));
        boolean nothing = n == 0;   // greyed out until something is chosen
        if (greyed != null && greyed == nothing) return;
        final int ground = nothing ? Colors.RAISED : Colors.ACCENT, ink = nothing ? Colors.SUB : Theme.ON_ACCENT;
        if (greyed == null) {
            save.setBackground(Ui.control(this, ground, -1, 0, 0));
            save.setTextColor(ink);
        } else {   // fades from how it looks now, also part way through an earlier fade
            if (saveFade != null) saveFade.cancel();
            final int fromGround = shownGround, fromInk = save.getCurrentTextColor();
            saveFade = android.animation.ValueAnimator.ofFloat(0f, 1f);
            saveFade.setDuration(SAVE_FADE_MS);
            saveFade.addUpdateListener(a -> {
                float f = (Float) a.getAnimatedValue();
                shownGround = Ui.mix(fromGround, ground, f);
                save.setBackground(Ui.control(this, shownGround, -1, 0, 0));
                save.setTextColor(Ui.mix(fromInk, ink, f));
            });
            saveFade.start();
        }
        if (greyed == null) shownGround = ground;
        greyed = nothing;
    }
}
