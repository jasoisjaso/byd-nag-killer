package com.chrisfriday.driverprofiles;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Navigation;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Roster;

import java.io.IOException;
import java.util.List;

    /**
     * The new-driver screen: a name, and where to start (blank, or a copy of someone). It wears the colour the new driver will
     * get, shows their face as the name is typed, and makes the choice with faces and a line of explanation, not a bare list.
     */
final class NewDriverScreen {
    private final ScreenHost host;
    private final Activity a;

    NewDriverScreen(ScreenHost host) {
        this.host = host;
        this.a = host.activity();
    }

    /** Open it empty. */
    void show() {
        draftName = "";
        draftSource = -1;
        build();
    }

    /** What has been typed and chosen on the new-driver screen, kept so that turning the screen or splitting it doesn't lose it. */
    private String draftName = "";
    private int draftSource = -1;

    private void build() {
        Theme.refresh(a);
        host.leaveEdit();
        final List<Profile> ps;
        try { ps = host.store().list(); } catch (IOException e) { host.fail(e); return; }
        final int accent = Roster.nextColour(ps) | 0xFF000000;
        Theme.applyBase(accent);
        final LinearLayout page = host.outer();
        page.addView(Nav.header(a, Nav.Tab.DRIVERS, host.simulatedPanel(),
                Lang.t("nav.drivers"), host::showPicker), new LinearLayout.LayoutParams(-1, host.dp(Nav.HEADER_H)));

        // ---- left: who they are ----
        final int[] source = {draftSource < ps.size() ? draftSource : -1};   // -1 blank, otherwise an index into ps
        final String[] typed = {draftName};
        LinearLayout col = Panels.vertical(a);
        LinearLayout who = new LinearLayout(a);
        who.setGravity(Gravity.CENTER_VERTICAL);
        final FrameLayout faceHolder = new FrameLayout(a);
        who.addView(faceHolder, new LinearLayout.LayoutParams(host.dp(96), host.dp(96)));
        final TextView shownName = host.largeTitle(Lang.t("new.title"));
        shownName.setSingleLine(true);
        shownName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shownName.setTextColor(Colors.SUB);
        shownName.setPaddingRelative(host.dp(24), 0, 0, 0);
        who.addView(shownName, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(who);

        final EditText name = host.input(Lang.t("new.enter"), draftName);
        name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = host.dp(28);
        col.addView(name, nlp);
        TextView hint = host.text(Lang.t("new.hint"), 15, Colors.SUB, false);
        hint.setPadding(host.dp(8), host.dp(12), host.dp(8), 0);
        col.addView(hint);

        final TextView create = Controls.primary(a, "", null);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = host.dp(26);
        col.addView(create, clp);

        final Runnable refreshLeft = () -> {
            String n = typed[0].trim();
            Profile tmp = new Profile();
            tmp.name = n;
            faceHolder.removeAllViews();
            faceHolder.addView(n.isEmpty() ? host.iconDisc("guest", false) : new Ui.Avatar(a, accent, tmp.initials(), false), new FrameLayout.LayoutParams(-1, -1));
            shownName.setText(n.isEmpty() ? Lang.t("new.title") : n);
            shownName.setTextColor(n.isEmpty() ? Colors.SUB : Colors.TEXT);
            create.setText(n.isEmpty() ? Lang.t("new.create.empty") : Lang.t("new.create", n));
            create.setBackground(Ui.control(a, n.isEmpty() ? Colors.RAISED : Colors.ACCENT, -1, 0, 0));
            create.setTextColor(n.isEmpty() ? Colors.SUB : Theme.ON_ACCENT);
        };
        final Runnable doCreate = () -> {
            if (!Roster.nameOk(typed[0])) { host.toast(Lang.t("new.needname")); return; }
            try {
                Profile np = host.roster().create(typed[0], source[0] < 0 ? null : ps.get(source[0]), accent);
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(name.getWindowToken(), 0);
                final String npId = np.id;
                final int firstTab = Roster.firstTab(source[0] >= 0);
                new PhonePickerScreen(host, np, true, () -> {
                    try {
                        Profile fresh = host.store().get(npId);
                        host.showEdit(fresh == null ? np : fresh, firstTab);
                        host.toast(Lang.t("new.next"));
                    } catch (IOException e) { host.fail(e); }
                }).show();
            } catch (IOException e) { host.fail(e); }
        };
        create.setOnClickListener(v -> {
            if (Roster.nameOk(typed[0])) { doCreate.run(); return; }
            name.requestFocus();   // no name yet: take the driver to where it goes
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(name, 0);
        });
        name.setOnEditorActionListener((v, actionId, ev) -> {   // Done puts the keyboard away so the choices and the button are in view
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            v.clearFocus();
            return true;
        });
        name.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(android.text.Editable e) { typed[0] = draftName = e.toString(); refreshLeft.run(); }
        });
        refreshLeft.run();

        // ---- right: where to start ----
        LinearLayout body = Panels.vertical(a);
        body.addView(Panels.sectionFirst(a, Lang.t("from.title")));
        LinearLayout card = Panels.card(a);
        final ChoiceList list = new ChoiceList(a, accent, idx -> source[0] = draftSource = idx - 1);
        for (int i = 0; i <= ps.size(); i++) {
            Profile who2 = i == 0 ? null : ps.get(i - 1);
            int ticks = who2 == null ? 0 : Roster.settingCount(who2);
            list.add(who2 == null ? host.iconDisc("plus", true) : Ui.avatarFor(a, who2, false),
                    who2 == null ? Lang.t("from.blank") : Lang.t("from.copy", who2.name),
                    who2 == null ? Lang.t("from.blank.hint")
                            : ticks == 1 ? Lang.t("from.copy.one", who2.name) : Lang.t("from.copy.many", ticks, who2.name));
        }
        // Blank is chosen to begin with (or whatever was chosen before the screen was laid out again): drawn in its chosen state, not animated into it
        list.show(card, source[0] + 1);
        body.addView(card);
        TextView note = host.text(Lang.t("from.note"), 15, Colors.SUB, false);
        note.setPadding(host.dp(8), host.dp(14), host.dp(8), 0);
        body.addView(note);

        // ---- assemble ----
        if (host.compact()) {   // a narrow window: the name on top, the choices under it, in one scroller
            LinearLayout stack = Panels.vertical(a);
            stack.setClipChildren(false);
            stack.setClipToPadding(false);
            stack.addView(col);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = host.dp(28);
            stack.addView(body, bl);
            LinearLayout.LayoutParams sl = host.scrollLp(-1, 0, 1f);
            sl.topMargin = host.dp(12);
            page.addView(host.scroller(stack), sl);
        } else {
            LinearLayout cols = new LinearLayout(a);
            cols.setPadding(0, host.dp(24), 0, 0);
            cols.setClipChildren(false);
            cols.setClipToPadding(false);
            ScrollView sv = host.clippedScroll();
            sv.setVerticalScrollBarEnabled(false);
            sv.setClipToPadding(false);
            col.setPadding(host.dp(host.shadowPad()), host.dp(10), host.dp(host.shadowPad()), host.dp(40));
            sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
            cols.addView(sv, host.scrollLp(0, -1, 0.82f));
            cols.addView(new View(a), new LinearLayout.LayoutParams(host.dp(32), 1));
            cols.addView(host.scroller(body), host.scrollLp(0, -1, 1.18f));
            page.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        // no reload: car events must not rebuild a screen and wipe a half-typed name
        host.screen(page, Navigation.Screen.of(Navigation.NEW, Navigation.Depth.DEEPER, this::build, null, host::showPicker));
    }
}
