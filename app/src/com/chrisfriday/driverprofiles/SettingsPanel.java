package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.Capture;
import com.chrisfriday.driverprofiles.profiles.MoveNow;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.HudAutoBrightness;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.SettingRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * The Car settings list for one profile: every setting as a row with a tick box and a one-line summary, and under a
 * ticked row the editor for its values (a control per field from the setting's schema, ambient lighting laid out like
 * the car's own screen, or a read-only readout for seat and mirrors), plus the floating-button row.
 *
 * It owns the rules the screen used to scatter: what a newly ticked setting starts with, the confirmation before a
 * safety system is added, and when a change can just refresh the summary in place and when the screen must be
 * rebuilt. The screen asks for {@link #build} and hands over a small {@link Host}; it needs to know nothing else.
 */
final class SettingsPanel {
    /** What the panel needs from the screen it sits on. */
    interface Host {
        CarBackend car();
        /** Save what the driver just did: applied to the saved copy of the profile being edited, and the result taken on into the one this panel drew. */
        void change(java.util.function.Consumer<Profile> what);
        /** Redraw the screen (a tick, or a change that adds or removes controls). The screen keeps its scroll position. */
        void rebuild();
        void toast(String message);
        /** Ask before going ahead; {@code onYes} runs only on a yes. */
        void confirm(String title, String message, String yes, Runnable onYes);
        /** Let the person pick one of several options. */
        void choose(String title, String[] options, IntConsumer picked);
    }

    /** One curve and one length for everything that moves when a setting is ticked, folded or reshaped, so it reads as a single motion. */

    private final Context c;
    private final Host host;
    /** Each ticked setting's one-line summary, so a value change can update it without rebuilding the screen. */
    /** Each ticked setting's way of redrawing just its own block, so adding or removing controls inside it can animate. */
    private final Map<Profile.Entry, Runnable> reflowers = new java.util.IdentityHashMap<>();
    /** The HUD's Automatic brightness switch moves Minimum and Maximum in and out and greys Brightness without redrawing the block. */
    private final Map<Profile.Entry, Runnable> autoRefresh = new java.util.IdentityHashMap<>();
    private final Map<Profile.Entry, Runnable> summaryRefresh = new java.util.IdentityHashMap<>();
    /** The key each drawn entry is saved under. */
    private final Map<Profile.Entry, String> keys = new java.util.IdentityHashMap<>();

    SettingsPanel(Context c, Host host) {
        this.c = c;
        this.host = host;
    }

    LinearLayout build(final Profile p) {
        summaryRefresh.clear();
        reflowers.clear();
        autoRefresh.clear();
        keys.clear();
        LinearLayout col = Panels.vertical(c);
        List<Setting> supported = host.car().supported();
        countRefresh.clear();
        for (Setting.Group g : Setting.Group.values()) {
            List<Setting> in = new ArrayList<>();
            for (Setting s : supported) if (s.group == g) in.add(s);
            if (in.isEmpty()) continue;
            String note = g == Setting.Group.SAFETY ? Lang.t("panel.safety.note") : null;
            col.addView(group(p, g.label(), note, in));
        }
        return col;
    }

    /** Groups that are unfolded; kept across redraws so a tick never snaps a group shut. */
    private final java.util.Set<String> open = new java.util.HashSet<>();
    private final List<Runnable> countRefresh = new ArrayList<>();

    /** One group: a header that folds its rows away, with how many are ticked, so the whole list reads at a glance. */
    private View group(final Profile p, final String title, String note, List<Setting> ss) {
        final LinearLayout wrap = Panels.vertical(c);
        final LinearLayout card = Panels.card(c);
        final boolean[] isOpen = {open.contains(title)};
        final TextView count = Kit.text(c, "", 16, Colors.SUB, false);
        final TextView chev = Kit.text(c, "\u203A", 34, Colors.SUB, false);
        chev.setRotation(isOpen[0] ? 90f : 0f);
        Runnable upd = () -> {
            int n = 0;
            for (Setting x : ss) if (p.entry(x.key).ticked) n++;
            count.setText(n == 0 ? Lang.t("panel.ticked.none") : n == ss.size() ? Lang.t("panel.ticked.all", n) : Lang.t("panel.ticked.some", n, ss.size()));
            count.setTextColor(n == 0 ? Colors.SUB : Colors.ACCENT);
        };
        countRefresh.add(upd);
        upd.run();
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Kit.dp(c, 24), Kit.dp(c, 8), Kit.dp(c, 20), Kit.dp(c, 8));
        head.setMinimumHeight(Kit.dp(c, 76));
        head.addView(Kit.text(c, title, 22, Colors.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(count);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(Kit.dp(c, 36), -2);
        cp.setMarginStart(Kit.dp(c, 12));
        chev.setGravity(Gravity.CENTER);
        head.addView(chev, cp);
        head.setBackground(Panels.pressed(Ui.mix(Colors.CARD, Colors.TEXT, 0.08f)));
        card.addView(head);

        final LinearLayout body = Panels.vertical(c);
        body.addView(Panels.divider(c));
        if (note != null) {
            TextView w = Kit.text(c, note, 15, Colors.WARN, false);
            w.setPadding(Kit.dp(c, 24), Kit.dp(c, 12), Kit.dp(c, 20), Kit.dp(c, 12));
            body.addView(w);
            body.addView(Panels.divider(c));
        }
        for (int i = 0; i < ss.size(); i++) {
            if (i > 0) body.addView(rowBorder());
            addSettingRow(body, p, ss.get(i).key, ss.get(i).label(), ss.get(i));
        }
        body.setVisibility(isOpen[0] ? View.VISIBLE : View.GONE);
        card.addView(body);
        head.setOnClickListener(v -> {
            isOpen[0] = !isOpen[0];
            if (isOpen[0]) open.add(title); else open.remove(title);
            chev.animate().rotation(isOpen[0] ? 90f : 0f).setDuration(Motion.MOVE_MS).setInterpolator(Motion.MOVE);
            final int from = body.getVisibility() == View.VISIBLE ? body.getHeight() : 0;   // tapped again while moving: from where it is
            if (isOpen[0]) {
                body.setVisibility(View.VISIBLE);
                body.measure(View.MeasureSpec.makeMeasureSpec(card.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
                Motion.height(body, from, body.getMeasuredHeight(), null);
            } else {
                Motion.height(body, from, 0, () -> body.setVisibility(View.GONE));
            }
        });
        wrap.addView(card);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, -2);
        wp.bottomMargin = Kit.dp(c, 14);
        wrap.setLayoutParams(wp);
        return wrap;
    }

    /** True when this car can report at least one of the positions (the button is hidden otherwise, like any setting the car does not have). */
    boolean canSavePositions() { return Capture.canSavePositions(host.car()); }

    /** Saves where the driver's seat and mirrors are now into the profile; every other setting keeps what the profile says (a single setting is saved from its own row). */
    void savePositions() {
        final Profile read = new Profile();   // the car is asked first: nothing waits on it while the store is held
        if (Capture.positions(host.car(), read) > 0) {
            host.change(p -> { for (Setting s : Capture.POSITIONS) if (read.ticked(s.key)) p.entry(s.key).takeOn(read.entry(s.key)); });
            host.toast(Lang.t("panel.saved.positions"));
            host.rebuild();
        } else host.toast(Lang.t("panel.saved.positions.none"));
    }

    private void addSettingRow(LinearLayout card, final Profile p, final String key, final String label, final Setting s) {
        LinearLayout slot = Panels.vertical(c);   // one setting's row, and its controls when ticked; redrawn in place so a tick can animate
        fillRow(slot, p, key, label, s, false);
        card.addView(slot);
    }

    private void fillRow(final LinearLayout slot, final Profile p, final String key, final String label, final Setting s, final boolean enter) {
        final float shown = barShown(slot);   // how far a tick or untick still under way had got
        slot.removeAllViews();
        final Profile.Entry e = p.entry(key);
        keys.put(e, key);
        final Ui.Check check = new Ui.Check(c);
        check.setTag("check");
        check.setOn(enter ? !e.ticked : e.ticked);   // on a tick or untick it starts from the old state and springs to the new one
        if (enter) check.post(() -> check.setOn(e.ticked, true));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(Kit.dp(c, 44), Kit.dp(c, 44));
        FrameLayout box = new FrameLayout(c);
        box.addView(check, new FrameLayout.LayoutParams(Kit.dp(c, 44), Kit.dp(c, 44)));
        // one line per setting: tick, name, then either what it will do (grey) or, once ticked, its single control right there
        final TextView sub = Kit.text(c, Describe.summary(host.car(), s, e), 16, Colors.SUB, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setGravity(Gravity.END);
        View inline = e.ticked ? inlineControl(s, e) : null;
        boolean onInline = false;
        if (e.ticked && inline == null) {   // a setting with more controls below still keeps its On / Off in the row
            inline = onSwitch(s, e);
            onInline = inline != null;
        }
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Kit.dp(c, 16), Kit.dp(c, 4), Kit.dp(c, Panels.ROW_PAD_R), Kit.dp(c, 4));
        row.setMinimumHeight(Kit.dp(c, 76));   // tall enough for the in-row control, so ticking never changes the row height
        row.addView(box, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, inline != null || e.ticked ? 1f : 1.1f);
        np.setMarginStart(Kit.dp(c, 14));
        row.addView(Kit.text(c, label, 20, Colors.TEXT, true), np);
        if (inline != null) {
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-2, -2);
            ip.setMarginStart(Kit.dp(c, 12));
            inline.setTag("trail");
            row.addView(inline, ip);
        } else if (!e.ticked) {   // once ticked the controls below say it all: no summary to truncate
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -2, 0.9f);
            sp.setMarginStart(Kit.dp(c, 12));
            sub.setTag("trail");
            row.addView(sub, sp);
        }
        final View trail = row.findViewWithTag("trail");
        if (enter && trail != null) grow(trail);
        row.setBackground(Panels.pressed(Ui.mix(e.ticked ? tint() : Colors.CARD, Colors.TEXT, 0.08f)));
        row.setOnClickListener(v -> toggleTick(slot, p, key, s, label));
        row.setContentDescription(label + (e.ticked ? ", ticked" : ", not ticked"));
        summaryRefresh.put(e, () -> sub.setText(Describe.summary(host.car(), s, e)));
        reflowers.put(e, () -> reflowRow(slot, p, key, label, s));
        if (e.ticked) {
            // a ticked setting is one tinted block: an accent bar down the left, the row, then any controls indented under its name
            LinearLayout group = new LinearLayout(c);
            View bar = new View(c);
            bar.setBackgroundColor(Colors.ACCENT);
            bar.setTag("bar");
            group.setTag("group");
            final LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(Kit.dp(c, 4), -1);
            group.addView(bar, barLp);
            LinearLayout stack = Panels.vertical(c);
            stack.addView(row);
            if (inline == null || onInline) {
                View editor = configEditor(key, s, e, onInline);
                editor.setBackground(null);
                editor.setPadding(Kit.dp(c, 74), Kit.dp(c, 2), Kit.dp(c, Panels.ROW_PAD_R), Kit.dp(c, 14));
                editor.setTag("editor");
                stack.addView(editor);
            }
            group.addView(stack, new LinearLayout.LayoutParams(0, -2, 1f));
            group.setBackgroundColor(tint());
            slot.addView(group);
            if (enter) {   // the tint washes in and the accent bar grows out of the left edge
                final int bw = barLp.width;
                barLp.width = Math.round(bw * shown);
                group.setBackgroundColor(Ui.mix(Colors.CARD, tint(), shown));
                Motion.run(slot, Motion.MOVE_MS, f -> {
                    float t = shown + (1f - shown) * f;
                    group.setBackgroundColor(Ui.mix(Colors.CARD, tint(), t));
                    barLp.width = Math.round(bw * t);
                    bar.setLayoutParams(barLp);
                }, null);
            }
        } else slot.addView(row);
    }

    /** How much of its accent bar a row is showing: 0 when unticked, 1 once ticked, between while it changes. */
    private float barShown(LinearLayout slot) {
        View bar = slot.findViewWithTag("bar");
        return bar == null ? 0f : Math.max(0f, Math.min(1f, bar.getLayoutParams().width / (float) Kit.dp(c, 4)));
    }

    /** The surface of a ticked setting: the card colour with a breath of the driver's accent. */
    private static int tint() { return Ui.mix(Colors.CARD, Colors.ACCENT, 0.075f); }

    private View rowBorder() { return Panels.divider(c); }

    /** The setting's own On / Off control, for the row, or null when it has none or needs the full editor first. */
    private View onSwitch(Setting s, Profile.Entry e) {
        return controlOf(s, SettingRow.onField(s), e);
    }

    /** A setting whose only control is one choice (Off / Alert / Assist, On / Off, a short list) needs no editor panel: it sits in the row. */
    private View inlineControl(Setting s, Profile.Entry e) {
        return controlOf(s, SettingRow.inlineField(s), e);
    }

    /** The control half of a field drawn as label and control, taken out of its label so it can sit in the row. */
    private View controlOf(Setting s, Setting.Field f, Profile.Entry e) {
        if (f == null) return null;
        LinearLayout field = (LinearLayout) fieldView(s, f, e);
        View control = field.getChildAt(1);
        field.removeView(control);
        return control;
    }

    private void toggleTick(final LinearLayout slot, final Profile p, final String key, final Setting s, final String label) {
        final Profile.Entry e = p.entry(key);
        final SettingRow.Tick plan = SettingRow.tickPlan(s, e);
        if (plan == SettingRow.Tick.UNTICK) {
            host.change(x -> x.entry(key).ticked = false);
            for (Runnable r : countRefresh) r.run();
            final View editor = slot.findViewWithTag("editor");
            final int editorH = editor == null ? 0 : editor.getHeight();
            final View oldTrail = detachTrail(slot);
            final int ox = oldTrail == null ? 0 : oldTrail.getLeft(), oy = oldTrail == null ? 0 : oldTrail.getTop();
            final float shown = barShown(slot);
            fillRow(slot, p, key, label, s, true);   // the plain row is there at once: box springs off, summary slides in
            // ...while the old tint, bar and controls fold away beneath it, all as one motion
            final View row = slot.getChildAt(0);
            slot.removeView(row);
            final LinearLayout group = new LinearLayout(c);
            final View bar = new View(c);
            bar.setBackgroundColor(Colors.ACCENT);
            bar.setTag("bar");
            final int full = Kit.dp(c, 4);
            final LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(Math.round(full * shown), -1);
            group.addView(bar, barLp);
            LinearLayout stack = Panels.vertical(c);
            stack.addView(row);
            if (editor != null) {
                ((android.view.ViewGroup) editor.getParent()).removeView(editor);
                stack.addView(editor);
            }
            group.addView(stack, new LinearLayout.LayoutParams(0, -2, 1f));
            group.setBackgroundColor(Ui.mix(Colors.CARD, tint(), shown));
            slot.addView(group);
            if (oldTrail != null) retire(group, oldTrail, full + ox, oy);
            if (editor != null) {
                editor.animate().alpha(0f).setStartDelay(0).setDuration(Motion.MOVE_MS * 6 / 10).setInterpolator(Motion.MOVE);   // its contents fade out as it folds
                Motion.height(editor, editorH, 0, null);
            }
            Motion.run(slot, Motion.MOVE_MS, f -> {   // ticked again meanwhile, this stops and never draws over the new row
                float t = shown * (1f - f);
                group.setBackgroundColor(Ui.mix(Colors.CARD, tint(), t));
                barLp.width = Math.round(full * t);
                bar.setLayoutParams(barLp);
            }, () -> fillRow(slot, p, key, label, s, false));
            return;
        }
        final Runnable doTick = () -> {
            final Profile.Entry read = e.config.isEmpty() ? new Profile.Entry() : null;   // the car is asked before the store is held
            if (read != null && Capture.initial(host.car(), s, read) == Capture.Result.UNREADABLE) host.toast(Lang.t("panel.read.fail", label));
            host.change(x -> Capture.tick(x.entry(key), read));
            if (!slot.isAttachedToWindow()) { host.rebuild(); return; }   // the screen was redrawn under the confirmation: draw it again, with the tick
            for (Runnable r : countRefresh) r.run();
            final View oldTrail = detachTrail(slot);
            final int ox = oldTrail == null ? 0 : oldTrail.getLeft(), oy = oldTrail == null ? 0 : oldTrail.getTop();
            final View folding = slot.findViewWithTag("editor");   // controls an untick is still folding away: these unfold from where they are
            final int from = folding == null ? 0 : folding.getHeight();
            final float faded = folding == null ? 0f : folding.getAlpha();
            fillRow(slot, p, key, label, s, true);
            if (oldTrail != null) retire(slot, oldTrail, ox, oy);
            final View editor = slot.findViewWithTag("editor");
            if (editor == null) return;
            int w = slot.getWidth() > 0 ? slot.getWidth() : Kit.dp(c, 600);
            editor.measure(View.MeasureSpec.makeMeasureSpec(w - Kit.dp(c, 5), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            editor.setAlpha(faded);
            editor.animate().alpha(1f).setStartDelay(Motion.MOVE_MS / 8).setDuration(Motion.MOVE_MS * 7 / 8).setInterpolator(Motion.MOVE);   // its contents fade up as it opens
            Motion.height(editor, from, editor.getMeasuredHeight(), null);   // unfolds from the row
        };
        if (plan == SettingRow.Tick.CONFIRM_THEN_TICK) {
            host.confirm(Lang.t("panel.safety.title", label), Lang.t("panel.safety.body", label), Lang.t("panel.safety.add"), doTick);
        } else doTick.run();
    }

    /** Take the right-hand element (a control or a summary) out of its row so it can be shown leaving; null if there is none. */
    private View detachTrail(LinearLayout slot) {
        View t = slot.findViewWithTag("trail");
        if (t == null) return null;
        final int l = t.getLeft(), top = t.getTop(), w = t.getWidth(), h = t.getHeight();
        ((android.view.ViewGroup) t.getParent()).removeView(t);
        t.layout(l, top, l + w, top + h);   // keeps its place and size, now owned by nobody
        return t;
    }

    /** The element leaving: it shrinks into its own right-hand end, over the new row, and is gone. */
    private void retire(final android.view.ViewGroup host, final View old, int x, int y) {
        int w = old.getWidth(), h = old.getHeight();
        old.setTranslationX(0);
        old.layout(x, y, x + w, y + h);
        old.setPivotX(w);
        old.setPivotY(h / 2f);
        host.getOverlay().add(old);
        old.setElevation(0f);   // nothing left behind to cast a speck of shadow while it shrinks
        old.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(Motion.MOVE_MS * 50 / 100).setInterpolator(new android.view.animation.PathInterpolator(0.45f, 0f, 0.9f, 0.6f))   // ends decisively, so no speck lingers
                .withEndAction(() -> host.getOverlay().remove(old));
    }

    /** The element arriving: it grows out of its own right-hand end, so it never comes from an edge that isn't there. */
    private void grow(final View v) {
        v.setScaleX(0f);
        v.setScaleY(0f);
        v.setAlpha(0f);   // it fades up as it grows
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View vv, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                vv.removeOnLayoutChangeListener(this);
                vv.setPivotX(vv.getWidth());
                vv.setPivotY(vv.getHeight() / 2f);
                vv.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(Motion.MOVE_MS * 45 / 100).setDuration(Motion.MOVE_MS).setInterpolator(Motion.MOVE);   // starts as the old one finishes: they never overlap
            }
        });
    }

    /** A control inside a block changed what the block contains: redraw it and grow or shrink to the new height. */
    private void reflow(Profile.Entry e) {
        Runnable r = reflowers.get(e);
        if (r != null) r.run(); else host.rebuild();
    }

    private void reflowRow(LinearLayout slot, Profile p, String key, String label, Setting s) {
        View old = slot.findViewWithTag("editor");
        java.util.List<Ui.Segmented> selectors = Ui.Segmented.in(slot);
        fillRow(slot, p, key, label, s, false);
        Ui.Segmented.carryOver(selectors, slot);
        int w = (slot.getWidth() > 0 ? slot.getWidth() : Kit.dp(c, 600)) - Kit.dp(c, 5);
        Motion.redrawn(slot, old, slot.findViewWithTag("editor"), w);
    }

    private View configEditor(final String key, final Setting s, final Profile.Entry e, final boolean onInRow) {
        LinearLayout w = Panels.well(c);

        if (s.lastUsedCapable) {
            LinearLayout seg = Ui.segmented(c, new String[]{Lang.t("panel.lastused"), Lang.t("panel.fixed")}, e.lastUsed ? 0 : 1, i -> {
                host.change(x -> x.entry(key).lastUsed = i == 0);
                reflow(e);
            });
            w.addView(Panels.field(c, Lang.t("panel.apply"), seg));
            if (e.lastUsed) return w;
        }

        boolean readOnly = s.readOnlySaved;
        if (readOnly) {
            final java.util.Set<String> has = host.car().capability(s).fields();
            final Setting.Field rf = s.field("recall");
            final boolean recalls = rf != null && (has == null || has.contains("recall"));
            if (recalls) {   // the car's own seat memory instead of positions saved here
                final String[] opts = rf.choices;
                int sel = 0;
                for (int i = 0; i < opts.length; i++) if (opts[i].equals(String.valueOf(e.config.get("recall")))) sel = i;
                w.addView(Panels.field(c, Lang.t("panel.goto"), Ui.segmented(c, new String[]{Lang.t("panel.goto.saved"), Lang.t("panel.goto.1"), Lang.t("panel.goto.2")}, sel, i -> {
                    saveValue(e, "recall", i == 0 ? null : opts[i]);
                    reflow(e);
                })));
            }
            TextView t = Kit.text(c, Setting.recallSlot(e.config) > 0
                    ? Lang.t("panel.recall", Setting.recallSlot(e.config))
                    : Describe.readout(e), 16, Colors.SUB, false);
            t.setLineSpacing(Kit.dp(c, 4), 1f);
            w.addView(t);
        } else if (s == Setting.AMBIENT) {
            w.addView(ambientEditor(e, onInRow));
        } else {
            View pending = null;   // a label + control field waiting for a partner: two such fields share a row
            final java.util.Set<String> has = host.car().capability(s).fields();   // null = the car has every part of this setting
            LinearLayout limits = null;   // the HUD's Minimum and Maximum: one box that unfolds under the Automatic brightness switch
            LinearLayout brightness = null;   // the HUD's own Brightness: greyed while Automatic brightness is on
            for (Setting.Field fld : SettingRow.editorFields(s, has, onInRow)) {   // from the setting's own schema, not from whichever keys the profile happens to hold
                if (SettingRow.hidden(s, e, fld.key) && (!SettingRow.indented(s, fld.key) || Boolean.FALSE.equals(e.config.get("on")))) continue;
                View f = fieldView(s, fld, e);
                if (SettingRow.indented(s, fld.key)) {
                    if (pending != null) { w.addView(pending); pending = null; }
                    if (limits == null) { limits = Panels.vertical(c); w.addView(limits); }
                    limits.addView(indented(f));
                    continue;
                }
                if (s == Setting.HUD && fld.key.equals("brightness")) f = brightness = greyable(f);
                if (!SettingRow.pairable(fld)) {
                    if (pending != null) { w.addView(pending); pending = null; }
                    w.addView(f);
                } else if (pending == null) {
                    pending = f;
                } else {
                    LinearLayout pair = new LinearLayout(c);
                    pair.addView(pending, new LinearLayout.LayoutParams(0, -2, 1f));
                    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, -2, 1f);
                    rp.setMarginStart(Kit.dp(c, 32));
                    pair.addView(f, rp);
                    w.addView(pair);
                    pending = null;
                }
            }
            if (pending != null) w.addView(pending);
            if (limits != null && brightness != null) {
                final LinearLayout lim = limits, bri = brightness;
                Motion.folded(limits, !SettingRow.hidden(s, e, HudAutoBrightness.MIN));
                showGreyed(bri, SettingRow.disabledNote(s, e, "brightness") != null, false);
                autoRefresh.put(e, () -> {
                    showGreyed(bri, SettingRow.disabledNote(Setting.HUD, e, "brightness") != null, true);
                    Motion.unfold(lim, !SettingRow.hidden(Setting.HUD, e, HudAutoBrightness.MIN));
                });
            }
        }
        if (SettingRow.offersSaveCurrent(s)) {
            LinearLayout b = new LinearLayout(c);
            b.addView(Controls.small(c, ButtonSpec.Role.SECONDARY, Lang.t("panel.savecurrent"), v -> {
                final Profile.Entry read = new Profile.Entry();
                if (Capture.save(host.car(), s, read) == Capture.Result.READ) {
                    host.change(x -> x.entry(key).takeOn(read));
                    reflow(e);
                    host.toast(Lang.t("panel.saved.one", s.label().toLowerCase(Locale.ROOT)));
                } else host.toast(Lang.t("panel.read.fail", s.label().toLowerCase(Locale.ROOT)));
            }));
            if (SettingRow.offersMoveNow(s)) {
                LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
                mp.setMarginStart(Kit.dp(c, 12));
                b.addView(Controls.small(c, ButtonSpec.Role.SECONDARY, Lang.t(s.movement ? "panel.movenow" : "panel.movenow.free"), v -> host.toast(MoveNow.run(host.car(), s, e))), mp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = Kit.dp(c, 10);
            w.addView(b, lp);
        }
        return w;
    }

    /** A choice field's options as the driver reads them. */
    private static String[] worded(String[] values) {
        String[] words = new String[values.length];
        for (int i = 0; i < values.length; i++) words[i] = Lang.value(values[i]);
        return words;
    }

    /** One control for one field of a setting, chosen by what the schema says the field is. */
    private View fieldView(final Setting s, final Setting.Field f, final Profile.Entry e) {
        final String k = f.key;
        final Object v = e.config.containsKey(k) ? e.config.get(k) : f.def;
        switch (f.kind) {
            case SWITCH: {
                boolean on = Boolean.TRUE.equals(v);
                if (k.equals("on")) return choiceField("", e, k, "On", "Off", s.fields.length > 1, on);   // a switch with more under it folds the rest away   // no label: the setting's own row above already names it
                return boolField(Describe.words(host.car(), s, k), null, e, k, on);
            }
            case RANGE: {
                final int lo = f.min, hi = f.max;
                final int now = v instanceof Number ? ((Number) v).intValue() : lo;
                LinearLayout box = Panels.vertical(c);
                LinearLayout top = new LinearLayout(c);
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(Kit.text(c, Describe.words(host.car(), s, k), 17, Colors.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
                final TextView val = Kit.text(c, f.show(now), 19, Colors.ACCENT_TEXT, true);
                top.addView(val);
                box.addView(top);
                SeekBar sb = new SeekBar(c);
                Ui.styleSeek(c, sb);
                sb.setMax(hi - lo);
                sb.setProgress(now - lo);
                sb.setOnSeekBarChangeListener(slider(e, k, lo, val, f::show));
                box.addView(sb, new LinearLayout.LayoutParams(-1, Kit.dp(c, 48)));
                if (f.lowEnd != null) {   // a position with no scale on the car's own screen: the ends are words, not numbers
                    LinearLayout ends = new LinearLayout(c);
                    ends.addView(Kit.text(c, f.lowEnd, 15, Colors.SUB, false), new LinearLayout.LayoutParams(0, -2, 1f));
                    ends.addView(Kit.text(c, f.highEnd, 15, Colors.SUB, false));
                    box.addView(ends);
                }
                box.setPadding(0, Kit.dp(c, 6), 0, Kit.dp(c, 4));
                return box;
            }
            case CHOICE: {
                final String[] choices = f.choices;
                int sel = 0;
                int total = 0;
                for (int i = 0; i < choices.length; i++) { if (choices[i].equals(String.valueOf(v))) sel = i; total += choices[i].length(); }
                if (choices.length <= 4 && total <= 26) {
                    return Panels.field(c, Describe.words(host.car(), s, k), Ui.segmented(c, worded(choices), sel, i -> {
                        if (SettingRow.switchesOff(e, s.key, k, choices[i])) { saveValue(e, k, choices[i]); reflow(e); }   // the other control moves to Off
                        else changed(e, k, choices[i]);
                    }));
                }
                return Panels.field(c, Describe.words(host.car(), s, k), Controls.small(c, ButtonSpec.Role.SECONDARY, Lang.value(String.valueOf(v)) + "  ▾", x ->
                        host.choose(Describe.words(host.car(), s, k), worded(choices), w -> { saveValue(e, k, choices[w]); reflow(e); })));
            }
            default:
                return null;
        }
    }

    /** A yes/no value shown as two named choices, like the Off / Alert / Assist control, so the options are always visible. */
    private View choiceField(String label, final Profile.Entry e, final String k, String yes, String no) {
        return choiceField(label, e, k, yes, no, false);
    }

    /** {@code rebuild}: the choice adds or removes other controls (like a style), so the screen must be redrawn. */
    private View choiceField(String label, final Profile.Entry e, final String k, String yes, String no, final boolean rebuild) {
        return choiceField(label, e, k, yes, no, rebuild, Boolean.TRUE.equals(e.config.get(k)));
    }

    /** {@code current}: what to show. A value the profile has never stored shows the setting's default and writes nothing until changed. */
    private View choiceField(String label, final Profile.Entry e, final String k, String yes, String no, final boolean rebuild, boolean current) {
        return Panels.field(c, label, Ui.segmented(c, new String[]{yes, no}, current ? 0 : 1, i -> {
            if (rebuild) { saveValue(e, k, i == 0); reflow(e); } else changed(e, k, i == 0);
        }));
    }

    private View boolField(String label, String sub, final Profile.Entry e, final String k) {
        return boolField(label, sub, e, k, Boolean.TRUE.equals(e.config.get(k)));
    }

    private View boolField(String label, String sub, final Profile.Entry e, final String k, boolean current) {
        LinearLayout f = new LinearLayout(c);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setMinimumHeight(Kit.dp(c, 56));
        LinearLayout t = Panels.vertical(c);
        t.addView(Kit.text(c, label, 17, Colors.TEXT, false));
        if (sub != null) t.addView(Kit.text(c, sub, 14, Colors.SUB, false));
        f.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        final Toggle tg = Panels.toggle(c, label, current, on -> {
            if (!k.equals(HudAutoBrightness.ON)) { changed(e, k, on); return; }
            saveValue(e, k, on);
            if (autoRefresh.containsKey(e)) autoRefresh.get(e).run(); else reflow(e);   // it moves Minimum and Maximum in and out and greys Brightness
        });
        f.addView(tg, new LinearLayout.LayoutParams(Kit.dp(c, Toggle.WIDTH_DP), Kit.dp(c, Toggle.HEIGHT_DP)));
        f.setClickable(true);
        f.setOnClickListener(v -> tg.flip());
        return f;
    }

    /**
     * As the car's own ambient screen: lit area, brightness, the colour strip, then Dynamic Colors and Rhythm Ambient with a
     * style each. Rows the connected car doesn't have (no area choice, no brightness steps, no dynamic modes) are left out.
     */
    private View ambientEditor(final Profile.Entry e, boolean onInRow) {
        final LinearLayout col = Panels.vertical(c);
        final com.chrisfriday.driverprofiles.profiles.AmbientPalette.Fit fit = host.car().ambientFit();
        SettingRow.ambientDefaults(e);
        if (fit.areas) {
            final String[] areas = Setting.AMBIENT.field("area").choices;   // whole, front, rear: BYD's "Whole / Front / Rear"
            int sel = Math.max(0, java.util.Arrays.asList(areas).indexOf(String.valueOf(e.config.get("area"))));
            col.addView(Panels.field(c, Lang.field("area"), Ui.segmented(c, new String[]{Lang.value(areas[0]), Lang.value(areas[1]), Lang.value(areas[2])}, sel, i -> changed(e, "area", areas[i]))));
        }
        if (fit.brightness) {
            final Setting.Field bf = Setting.AMBIENT.field("brightness");
            final int brightness = SettingRow.clampedBrightness(e);
            LinearLayout top = new LinearLayout(c);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.setPadding(0, Kit.dp(c, 10), 0, 0);
            top.addView(Kit.text(c, Lang.t("panel.brightness"), 17, Colors.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            final TextView val = Kit.text(c, String.valueOf(brightness), 19, Colors.ACCENT_TEXT, true);
            top.addView(val);
            col.addView(top);
            SeekBar sb = new SeekBar(c);
            Ui.styleSeek(c, sb);
            sb.setMax(bf.max);
            sb.setProgress(brightness);
            sb.setOnSeekBarChangeListener(slider(e, "brightness", 0, val, String::valueOf));
            col.addView(sb, new LinearLayout.LayoutParams(-1, Kit.dp(c, 48)));
        }

        // the colour is a place on THIS car's palette: a profile made on a bigger palette is clamped onto it
        final int[] palette = com.chrisfriday.driverprofiles.profiles.AmbientPalette.colours(fit.tier);
        final int colour = SettingRow.clampedColour(e, palette.length);
        TextView colourLabel = Kit.text(c, Lang.t("panel.colour"), 17, Colors.TEXT, false);
        colourLabel.setPadding(0, Kit.dp(c, 8), 0, 0);
        col.addView(colourLabel);
        final int[] at = {colour};   // where the finger is on the palette, saved when it lifts
        col.addView(new Ui.Spectrum(c, palette, colour, idx -> at[0] = idx, () -> changed(e, "colour", at[0])), new LinearLayout.LayoutParams(-1, Kit.dp(c, 56)));

        if (fit.dynamic) col.addView(modeRow(e, Lang.t("panel.dynamic"), "dynamicMulticolour", "dynamicStyle"));
        if (fit.rhythm) col.addView(modeRow(e, Lang.t("panel.rhythm"), "rhythm", "rhythmStyle"));
        return col;
    }

    /** One of the car's lighting modes: On / Off, and when on the style it uses. */
    private View modeRow(final Profile.Entry e, String label, String onKey, final String styleKey) {
        LinearLayout box = Panels.vertical(c);
        box.setPadding(0, Kit.dp(c, 8), 0, 0);
        box.addView(choiceField(label, e, onKey, Lang.t("common.on"), Lang.t("common.off"), true));
        if (Boolean.TRUE.equals(e.config.get(onKey))) {
            final String[] styles = Setting.AMBIENT.field(styleKey).choices;
            box.addView(Panels.field(c, Lang.t("panel.style"), Controls.small(c, ButtonSpec.Role.SECONDARY, Lang.value(String.valueOf(e.config.get(styleKey))) + "  ▾", x ->
                    host.choose(Lang.t("panel.style.title", label), worded(styles), w -> { saveValue(e, styleKey, styles[w]); reflow(e); }))));
        }
        return box;
    }

    /** A field set in from the left, with a thin accent line beside it, so it reads as belonging to the control above. */
    private View indented(View field) {
        LinearLayout row = new LinearLayout(c);
        View line = new View(c);
        line.setBackgroundColor(Ui.mix(Colors.CARD, Colors.ACCENT, 0.35f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Kit.dp(c, 3), -1);
        lp.setMarginStart(Kit.dp(c, 6));
        lp.topMargin = Kit.dp(c, 6);
        lp.bottomMargin = Kit.dp(c, 6);
        row.addView(line, lp);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, -2, 1f);
        fp.setMarginStart(Kit.dp(c, 22));
        row.addView(field, fp);
        return row;
    }

    /** A field that can be greyed out in place: the field, with the reason under it that shows only while it is greyed. */
    private LinearLayout greyable(View field) {
        LinearLayout box = Panels.vertical(c);
        box.addView(field);
        TextView why = Kit.text(c, Lang.t("panel.hud.autoowns"), 14, Colors.SUB, false);
        why.setTag("why");
        box.addView(why);
        return box;
    }

    /** Greys the field in a {@link #greyable} box and shows why, or puts it back; {@code animate} fades the change instead of switching at once. */
    private void showGreyed(LinearLayout box, boolean greyed, boolean animate) {
        View field = box.getChildAt(0), why = box.findViewWithTag("why");
        setEnabledDeep(field, !greyed);
        float to = greyed ? 0.4f : 1f;
        if (animate) field.animate().alpha(to).setDuration(Motion.MOVE_MS * 3 / 4).setInterpolator(Motion.MOVE); else field.setAlpha(to);
        why.setVisibility(greyed ? View.VISIBLE : View.GONE);
        box.setPadding(0, 0, 0, greyed ? Kit.dp(c, 6) : 0);
    }

    private static void setEnabledDeep(View v, boolean enabled) {
        v.setEnabled(enabled);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) setEnabledDeep(g.getChildAt(i), enabled);
        }
    }

    /** Save the one value the driver just set in this entry (null takes it out); the rest of the profile stays as saved. */
    private void saveValue(Profile.Entry e, String field, Object value) {
        final String key = keys.get(e);
        host.change(p -> SettingRow.put(p.entry(key), key, field, value));
    }

    /** A value changed that doesn't alter the layout: save it and refresh just the summary under the setting's name. */
    private void changed(Profile.Entry e, String field, Object value) {
        saveValue(e, field, value);
        Runnable r = summaryRefresh.get(e);
        if (r != null) r.run();
    }

    /** A slider from {@code from} upwards: the number follows it, and it is saved when the finger lifts, or at once when moved without one. */
    private SeekBar.OnSeekBarChangeListener slider(final Profile.Entry e, final String field, final int from, final TextView number, final java.util.function.IntFunction<String> words) {
        return new SeekBar.OnSeekBarChangeListener() {
            private boolean held;
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                if (!user) return;
                number.setText(words.apply(progress + from));
                if (!held) changed(e, field, progress + from);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { held = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) { held = false; changed(e, field, bar.getProgress() + from); }
        };
    }
}
