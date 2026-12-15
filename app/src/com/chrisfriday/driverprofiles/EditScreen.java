package com.chrisfriday.driverprofiles;

import android.animation.LayoutTransition;
import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.Elevation;
import com.chrisfriday.driverprofiles.profiles.HomeText;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Navigation;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.ProfileStore;
import com.chrisfriday.driverprofiles.profiles.Roster;

import java.io.IOException;
import java.util.List;

/**
 * A driver's edit screen: who they are and the Load button on one side; on the other, three tabs: the car's settings
 * ({@link SettingsPanel}), the phone, and the profile's own preferences. One instance for the life of the window, so a
 * redraw keeps its tab, its place and the thumb's slide.
 */
final class EditScreen {
    private final ScreenHost host;
    private final Activity a;
    private Profile editing;
    private int editTab;
    /** The scroller of the page on show, to keep its place when the page is drawn again. */
    private ScrollView scroll;

    /** The car settings list; it needs only these few things from this screen. */
    private final SettingsPanel settingsPanel;

    EditScreen(ScreenHost host) {
        this.host = host;
        this.a = host.activity();
        this.settingsPanel = new SettingsPanel(a, new SettingsPanel.Host() {
            @Override public CarBackend car() { return host.car(); }
            @Override public void change(java.util.function.Consumer<Profile> what) { EditScreen.this.change(what); }
            @Override public void rebuild() { render(); }
            @Override public void toast(String message) { host.toast(message); }
            @Override public void confirm(String title, String message, String yes, Runnable onYes) {
                host.show(host.dialog().setTitle(title).setMessage(message)
                        .setPositiveButton(yes, (d, w) -> onYes.run())
                        .setNegativeButton(Lang.t("common.cancel"), null));
            }
            @Override public void choose(String title, String[] options, java.util.function.IntConsumer picked) {
                host.show(host.dialog().setTitle(title).setItems(options, (d, w) -> picked.accept(w)));
            }
        });
    }

    /** The window is leaving the edit screen for another: forget which driver and where its page was. */
    void leave() { editing = null; scroll = null; shownEditId = null; }

    private View pad(View v) {
        FrameLayout f = new FrameLayout(a);
        f.setPadding(host.dp(24), host.dp(8), host.dp(24), host.dp(8));
        f.addView(v, new FrameLayout.LayoutParams(-1, -2));
        return f;
    }

    void show(Profile p, int tab) {
        editing = p;
        editTab = tab;
        scroll = null;
        render();
    }

    /** Take in what the store has of the driver being edited, and draw the editor again. */
    private void reload() {
        try {
            // taken on into the same object, not swapped for it: a dialog open over a screen still holds it, and its keys and settings
            Profile fresh = host.store().get(editing.id);
            if (fresh != null) { editing.takeOn(fresh); render(); }
        } catch (IOException e) { host.fail(e); }
    }

    private String shownEditId;
    private int shownEditTab;

    private void render() {
        final Profile p = editing;
        final boolean stacked = host.compact();
        Theme.applyBase(p.color | 0xFF000000);   // a screen wears the colour of the driver being edited
        final int keepY = host.scrolledTo(scroll);
        LinearLayout page = host.outer();

        // the three sections sit in the header row, beside Back: the list below gets the height they used to take
        // the three sections are one grouped control, so they read as views of a driver and not as more navigation
        final boolean slideThumb = p.id.equals(shownEditId) && shownEditTab != editTab;   // the screen is redrawn on a choice: start the thumb where it was and slide it
        final int tabNow = editTab;
        final LinearLayout tabs = Ui.segmented(a, new String[]{Lang.t("edit.tab.settings"), Lang.t("edit.tab.keys"), stacked ? Lang.t("edit.tab.prefs") : Lang.t("edit.tab.prefs.long")}, slideThumb ? shownEditTab : editTab, i -> { editTab = i; scroll = null; render(); });
        if (slideThumb) tabs.post(() -> ((Ui.Segmented) tabs).select(tabNow));
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            t.setTextSize(stacked ? 19 : 21);
            t.setMinHeight(host.dp(stacked ? 56 : 62));
            t.setPadding(host.dp(stacked ? 12 : 26), 0, host.dp(stacked ? 12 : 26), 0);
            if (stacked) t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));   // a narrow window: the three share the row
        }
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(-1, host.dp(Nav.HEADER_H));
        final LinearLayout body = editTab == 0 ? settingsPanel.build(p) : editTab == 1 ? phoneTab(p) : prefsTab(p);
        LayoutTransition lt = new LayoutTransition();
        lt.setDuration(160);
        body.setLayoutTransition(lt);
        final View slide;   // what slides when a tab is chosen: the panel, not the driver beside or above it
        if (stacked) {
            // Back and Settings on one row, the tabs under it across the full width; then the driver and the panel in one scroller
            page.addView(Nav.header(a, Nav.Tab.DRIVERS, host.simulatedPanel(),
                    Lang.t("nav.drivers"), host::showPicker), navLp);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
            tp.topMargin = host.dp(4);
            page.addView(tabs, tp);
            LinearLayout stack = Panels.vertical(a);
            stack.setClipChildren(false);
            stack.setClipToPadding(false);
            stack.addView(identityColumn(p, true));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = host.dp(24);
            stack.addView(body, bl);
            scroll = host.scroller(stack);
            page.addView(scroll, host.scrollLp(-1, 0, 1f));
            slide = body;
        } else {
            LinearLayout tabHolder = new LinearLayout(a);
            tabHolder.setGravity(Gravity.CENTER_VERTICAL);
            tabHolder.addView(tabs, new LinearLayout.LayoutParams(-2, -2));
            page.addView(Nav.header(a, Nav.Tab.DRIVERS, host.simulatedPanel(),
                    Lang.t("nav.drivers"), host::showPicker, tabHolder), navLp);

            LinearLayout cols = new LinearLayout(a);
            cols.setPadding(0, host.dp(12), 0, 0);
            cols.setClipChildren(false);
            cols.setClipToPadding(false);
            cols.addView(identity(p), host.scrollLp(0, -1, 0.56f));
            cols.addView(new View(a), new LinearLayout.LayoutParams(host.dp(32), 1));

            LinearLayout right = Panels.vertical(a);
            right.setClipChildren(false);
            right.setClipToPadding(false);
            scroll = host.scroller(body);
            right.addView(scroll, host.scrollLp(-1, 0, 1f));
            cols.addView(right, new LinearLayout.LayoutParams(0, -1, 1.44f));
            page.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1f));
            slide = scroll;
        }
        host.screen(page, Navigation.Screen.of(Navigation.edit(p.id), Navigation.Depth.DEEPER, this::render, this::reload, host::showPicker));
        if (p.id.equals(shownEditId) && shownEditTab != editTab) {   // a tab was chosen: its panel slides in from that side
            slide.setTranslationX((editTab > shownEditTab ? 1 : -1) * host.dp(84));
            slide.setAlpha(0f);
            slide.animate().translationX(0).alpha(1f).setDuration(440).setInterpolator(Ui.SMOOTH);
        }
        shownEditId = p.id;
        shownEditTab = editTab;
        // a re-render after a tick or a toggle must not throw the list back to the top
        host.keepScroll(scroll, keepY);
    }

    /** Left column: who a is, the big Load button, and the notes that matter right now. */
    private View identity(final Profile p) {
        LinearLayout col = identityColumn(p, false);
        ScrollView sv = host.clippedScroll();
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        col.setPadding(host.dp(host.shadowPad()), host.dp(10), host.dp(host.shadowPad()), host.dp(40));
        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    /** Who a is, Load, and the notes. {@code stacked} puts Load and Save side by side: a sits above the panel, not beside it. */
    private LinearLayout identityColumn(final Profile p, boolean stacked) {
        LinearLayout col = Panels.vertical(a);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        boolean active = p.id.equals(Cars.activeId(a));
        LinearLayout who = new LinearLayout(a);
        who.setGravity(Gravity.CENTER_VERTICAL);
        Ui.Avatar big = Ui.avatarFor(a, p, active);
        if (host.takeJustLoaded(p.id)) big.playRing();
        // the photo is a button: tap it to move and zoom it (a driver with no photo gets the upload instead)
        big.setClickable(true);
        big.setContentDescription(Lang.t(p.photo != null ? "photo.edit.cd" : "photo.edit.cd.none"));
        big.setOnClickListener(v -> {
            if (p.photo != null) PhotoEditor.show(a, p, () -> { change(x -> x.takePhotoOf(p)); render(); });
            else PhotoUpload.start(a, p, host::reload);   // the upload saved a fresh copy: take it on, or the next save drops the photo
        });
        who.addView(big, new LinearLayout.LayoutParams(host.dp(96), host.dp(96)));
        LinearLayout nm = Panels.vertical(a);
        nm.setPaddingRelative(host.dp(24), 0, 0, 0);
        TextView name = host.largeTitle(p.name);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.addView(name);
        if (active) {
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
            cp.topMargin = host.dp(4);
            nm.addView(host.chip(Lang.t("card.loaded")), cp);
        } else nm.addView(host.text(host.summary(p), 19, Colors.SUB, false));
        who.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(who);

        TextView load = Controls.primary(a, Lang.t("edit.load"), v -> host.load(p));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = host.dp(28);
        LinearLayout buttons = null;
        if (stacked && editTab == 0) {   // the two buttons share a row
            buttons = new LinearLayout(a);
            buttons.setClipChildren(false);
            buttons.addView(load, new LinearLayout.LayoutParams(0, -2, 1f));
            col.addView(buttons, lp);
        } else col.addView(load, lp);

        if (editTab == 0 && settingsPanel.canSavePositions()) {
            TextView all = Controls.secondary(a, Lang.t("edit.savecar"), v -> settingsPanel.savePositions());
            if (buttons != null) {
                LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, -2, 1f);
                ap.setMarginStart(host.dp(14));
                buttons.addView(all, ap);
            } else {
                LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
                ap.topMargin = host.dp(14);
                col.addView(all, ap);
            }
            TextView hint = host.text(Lang.t("edit.savecar.hint"), 15, Colors.SUB, false);
            hint.setPadding(host.dp(8), host.dp(10), host.dp(8), 0);
            col.addView(hint);
        }
        for (String n : HomeText.editNotices(host.car().state(), host.loader().notAppliedNotice(p.id))) col.addView(note(n));
        return col;
    }

    private View note(String s) {
        TextView t = host.text(s, 16, Colors.WARN, false);
        t.setPadding(host.dp(20), host.dp(14), host.dp(20), host.dp(14));
        t.setBackground(Ui.card(a, 16));
        Ui.elevate(t, Elevation.SUNK);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = host.dp(16);
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * Save one thing the driver changed. {@code what} is applied to the saved copy of the Profile being edited ({@link ProfileStore#change}), and the
     * result is taken on into the object a screen, and any dialog over it, holds. So it sets only what was touched.
     */
    private void change(java.util.function.Consumer<Profile> what) {
        try {
            Profile saved = host.store().change(editing.id, what);
            if (saved != null) editing.takeOn(saved);
        } catch (IOException e) { host.fail(e); }
    }

    /** Re-render once a toggle has finished sliding. */
    /** Each ticked setting's one-line summary, so a value change can update it without rebuilding the screen. */

    // ---- 5.3 car settings tab ----------------------------------------------------------------------

    // ---- 5.4 the phone tab: the profile's phone ---------------------------------

    private LinearLayout phoneTab(final Profile p) {
        LinearLayout col = Panels.vertical(a);
        col.addView(yourPhone(p, true));
        return col;
    }

    // ---- 9.12 your phone ----------------------------------------------------------------------------

    /** Which phone is a driver's, so the car can be asked to connect it (spec 9.12: that does not move CarPlay). */
    private LinearLayout yourPhone(final Profile p, boolean first) {
        LinearLayout col = Panels.vertical(a);
        col.addView(first ? Panels.sectionFirst(a, Lang.t("phone.title")) : Panels.section(a, Lang.t("phone.title")));
        LinearLayout card = Panels.card(a);
        boolean set = p.phoneMac != null;
        View trailing = set
                ? Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("common.change"), v -> new PhonePickerScreen(host, p, false, () -> show(p, 1)).show())
                : Controls.small(a, ButtonSpec.Role.PRIMARY, Lang.t("phone.choose"), v -> new PhonePickerScreen(host, p, false, () -> show(p, 1)).show());
        card.addView(Panels.row(a, set ? (p.phoneName.isEmpty() ? Lang.t("phone.chosen") : p.phoneName) : Lang.t("phone.notchosen"),
                set ? Lang.t("phone.chosen.hint", p.name) : Lang.t("phone.notchosen.hint", p.name), trailing, null));
        if (set) {
            card.addView(Panels.divider(a));
            final LinearLayout drop = Panels.vertical(a);
            drop.addView(Panels.divider(a));
            drop.addView(prefToggle(Lang.t("phone.drop"), Lang.t("phone.drop.hint"),
                    p.phoneDropOthers, on -> change(x -> x.phoneDropOthers = on)));
            Motion.folded(drop, p.phoneConnect);
            card.addView(prefToggle(Lang.t("phone.connect"), Lang.t("phone.connect.hint"),
                    p.phoneConnect, on -> { change(x -> x.phoneConnect = on); Motion.unfold(drop, on); }));
            card.addView(drop);
            card.addView(Panels.divider(a));
            if (CheckPanel.carPlayProven(a)) card.addView(prefToggle(Lang.t("phone.carplay"), Lang.t("phone.carplay.hint", p.name),
                    p.phoneCarPlay, on -> change(x -> x.phoneCarPlay = on)));
            else card.addView(Panels.row(a, Lang.t("phone.carplay"), Lang.t("phone.carplay.locked"), null, null));
            card.addView(Panels.divider(a));
            card.addView(Panels.row(a, Lang.t("phone.remove"), null,
                    Controls.small(a, ButtonSpec.Role.DANGER, Lang.t("common.remove"), v -> {
                        change(x -> { x.phoneMac = null; x.phoneName = ""; }); render();
                    }), null));
        }
        col.addView(card);
        return col;
    }

    // ---- 5.5 preferences tab ---------------------------------------------------------------------

    private LinearLayout prefsTab(final Profile p) {
        LinearLayout col = Panels.vertical(a);
        col.addView(Panels.sectionFirst(a, Lang.t("prefs.profile")));
        LinearLayout card = Panels.card(a);

        TextView changeName = Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("common.change"), v -> {
            final EditText et = host.input(Lang.t("common.name"), p.name);
            host.show(host.dialog().setTitle(Lang.t("common.name")).setView(pad(et)).setPositiveButton(Lang.t("common.save"), (d, w) -> {
                String n = et.getText().toString().trim();
                if (Roster.nameOk(n)) { change(x -> x.name = n); render(); }
            }).setNegativeButton(Lang.t("common.cancel"), null));
        });
        changeName.setMinWidth(host.dp(190));
        card.addView(Panels.row(a, Lang.t("common.name"), p.name, changeName, null));
        card.addView(Panels.divider(a));
        LinearLayout photoBtns = new LinearLayout(a);
        TextView upload = Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("prefs.photo.upload"), v -> PhotoUpload.start(a, p, host::reload));
        upload.setMinWidth(host.dp(190));
        photoBtns.addView(upload);
        if (p.photo != null) {
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
            rp.setMarginStart(host.dp(10));
            photoBtns.addView(Controls.small(a, ButtonSpec.Role.DANGER, Lang.t("common.remove"), v -> {
                Photos.delete(a, p);
                change(x -> x.photo = null);
                render();
            }), rp);
        }
        card.addView(Panels.row(a, Lang.t("prefs.photo"), p.photo == null ? Lang.t("prefs.photo.none") : Lang.t("prefs.photo.set"), photoBtns, null));
        card.addView(Panels.divider(a));
        card.addView(Panels.row(a, Lang.t("prefs.accent"), Lang.t("prefs.accent.hint"), null, null));
        LinearLayout colors = Panels.vertical(a);   // on the card itself, so the swatches read as part of the Accent colour row
        colors.setPadding(host.dp(Panels.ROW_PAD_L), host.dp(2), host.dp(Panels.ROW_PAD_R), host.dp(22));
        final int perRow = Roster.SWATCHES.length / 2;
        final int chosen = Roster.nearestSwatch(p.color | 0xFF000000);
        for (int r = 0; r < 2; r++) {
            LinearLayout dots = new LinearLayout(a);
            dots.setGravity(Gravity.CENTER_VERTICAL);
            for (int k = 0; k < perRow; k++) {
                final int c = Roster.SWATCHES[r * perRow + k];
                final boolean on = r * perRow + k == chosen;
                View dot = new Ui.Avatar(a, c, "", on);
                dot.setContentDescription(Lang.t(on ? "prefs.colour.selected" : "prefs.colour", r * perRow + k + 1));
                dot.setClickable(true);
                Motion.press(dot);
                dot.setOnClickListener(v -> { change(x -> x.color = c); host.crossfade(this::render); });
                if (k > 0) dots.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));   // spreads the swatches evenly across the row
                dots.addView(dot, new LinearLayout.LayoutParams(host.dp(52), host.dp(52)));
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            if (r > 0) rl.topMargin = host.dp(14);
            colors.addView(dots, rl);
        }
        card.addView(colors);
        col.addView(card);

        col.addView(Panels.section(a, Lang.t("prefs.recognised")));
        LinearLayout c2 = Panels.card(a);
        c2.addView(prefToggle(Lang.t("prefs.offersave"), Lang.t("prefs.offersave.hint"), p.offerSaveChanges, on -> change(x -> x.offerSaveChanges = on)));
        col.addView(c2);

        col.addView(Panels.section(a, Lang.t("prefs.order")));
        LinearLayout c3 = Panels.card(a);
        try {
            List<Profile> all = host.store().list();
            final int idx = indexOf(all, p.id);
            LinearLayout mv = new LinearLayout(a);
            TextView earlier = Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("prefs.earlier"), v -> reorder(p, -1));
            TextView later = Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("prefs.later"), v -> reorder(p, 1));
            earlier.setEnabled(idx > 0);
            if (idx <= 0) Ui.disabled(earlier);
            later.setEnabled(idx < all.size() - 1);
            if (idx >= all.size() - 1) Ui.disabled(later);
            mv.addView(earlier);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(host.dp(10));
            mv.addView(later, lp);
            c3.addView(Panels.row(a, Lang.t("prefs.position"), Lang.t("prefs.position.of", idx + 1, all.size()), mv, null));
        } catch (IOException e) { host.fail(e); }
        c3.addView(Panels.divider(a));
        c3.addView(Panels.row(a, Lang.t("prefs.delete"), host.store().count() <= 1 ? Lang.t("prefs.delete.last") : Lang.t("prefs.delete.hint"),
                Controls.small(a, ButtonSpec.Role.DANGER, Lang.t("common.delete"), v -> confirmDelete(p)), null));
        col.addView(c3);
        return col;
    }

    private View prefToggle(String title, String sub, boolean on, final Toggle.OnChange cb) {
        final Toggle t = Panels.toggle(a, title, on, cb);
        LinearLayout r = Panels.row(a, title, sub, t, v -> t.flip());
        r.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return r;
    }

    private void confirmDelete(final Profile p) {
        if (!host.roster().canDelete()) { host.toast(Lang.t("prefs.delete.cant")); return; }
        host.show(host.dialog().setTitle(Lang.t("prefs.delete.title", p.name))
                .setMessage(Lang.t("prefs.delete.message"))
                .setNegativeButton(Lang.t("common.cancel"), null)
                .setPositiveButton(Lang.t("common.delete"), (d, w) -> doDelete(p)));
    }

    private void doDelete(Profile p) {
        try {
            int at = indexOf(host.store().list(), p.id);
            host.roster().delete(p);
            host.deleted(p, at);
        } catch (IOException e) { host.fail(e); }
    }

    private static int indexOf(List<Profile> l, String id) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i;
        return 0;
    }

    private void reorder(Profile p, int delta) {
        try {
            if (host.roster().reorder(p, delta)) render();
        } catch (IOException e) { host.fail(e); }
    }
}
