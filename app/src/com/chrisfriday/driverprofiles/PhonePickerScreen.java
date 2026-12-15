package com.chrisfriday.driverprofiles;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Navigation;
import com.chrisfriday.driverprofiles.profiles.PhonePick;
import com.chrisfriday.driverprofiles.profiles.Phones;
import com.chrisfriday.driverprofiles.profiles.Profile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

    /**
     * 9.12 "Your phone" as its own screen, laid out like "Start from": who it's for and what it does on the left, the car's
     * phones as radio rows on the right. Used when adding a driver (fresh = true, after the name) and from the Phone tab.
     * Nothing is saved until the button is pressed; Back leaves things as they were.
     */
final class PhonePickerScreen {
    private final ScreenHost host;
    private final Activity a;
    private final Profile p;
    private final boolean fresh;
    private final Runnable done;
    /** The address chosen so far (null = no phone), kept so that turning the screen or splitting it does not lose it. */
    private final String[] chosen;

    /** @param done what to do when the screen is left, by Back or by the button */
    PhonePickerScreen(ScreenHost host, Profile p, boolean fresh, Runnable done) {
        this.host = host;
        this.a = host.activity();
        this.p = p;
        this.fresh = fresh;
        this.done = done;
        this.chosen = new String[]{p.phoneMac};
    }

    void show() { build(); }

    private void loadPhones(final String savedMac, final String savedName, final java.util.function.Consumer<Phones.Listing> done) {
        new Thread(() -> {
            final Phones.Listing listing = Phones.load(new PhoneSource(a), savedMac, savedName);
            host.post(() -> done.accept(listing));
        }, "driverprofiles-phones").start();
    }

    /** Draw the screen. Called again, with the choice kept, when the window changes shape. */
    void build() {
        final int accent = p.color | 0xFF000000;
        Theme.applyBase(accent);
        final LinearLayout page = host.outer();
        page.addView(Nav.header(a, Nav.Tab.DRIVERS, null, Lang.t("nav.back"), done), new LinearLayout.LayoutParams(-1, host.dp(Nav.HEADER_H)));

        final List<Phones.Choice> found = new ArrayList<>();
        final boolean[] loading = {true}, fromCar = {false};
        final Map<String, String> owners;
        try { owners = host.roster().phoneOwners(p); } catch (IOException e) { host.fail(e); return; }
        final java.util.function.Supplier<PhonePick.Screen> model = () -> PhonePick.view(p, fresh, found, fromCar[0], loading[0], chosen[0], owners);

        // ---- left: who it's for ----
        LinearLayout col = Panels.vertical(a);
        LinearLayout who = new LinearLayout(a);
        who.setGravity(Gravity.CENTER_VERTICAL);
        who.addView(Ui.avatarFor(a, p, false), new LinearLayout.LayoutParams(host.dp(96), host.dp(96)));
        TextView title = host.largeTitle(p.name + "'s phone");
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPaddingRelative(host.dp(24), 0, 0, 0);
        who.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(who);
        TextView why = host.text(Lang.t("phone.why", p.name), 15, Colors.SUB, false);
        why.setPadding(host.dp(8), host.dp(24), host.dp(8), 0);
        col.addView(why);
        final TextView go = Controls.primary(a, "", null);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = host.dp(26);
        col.addView(go, glp);
        final TextView again = Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("phone.again"), null);
        col.addView(again, new LinearLayout.LayoutParams(-2, -2));
        ((LinearLayout.LayoutParams) again.getLayoutParams()).topMargin = host.dp(12);

        // ---- right: the phones ----
        LinearLayout body = Panels.vertical(a);
        body.addView(Panels.sectionFirst(a, Lang.t("phone.known")));
        final LinearLayout card = Panels.card(a);
        body.addView(card);
        final TextView note = host.text("", 15, Colors.SUB, false);
        note.setPadding(host.dp(8), host.dp(14), host.dp(8), 0);
        body.addView(note);

        final Runnable[] rebuild = new Runnable[1];
        final Runnable relabel = () -> {
            go.setText(model.get().goLabel);
            go.setBackground(Ui.control(a, Colors.ACCENT, -1, 0, 0));
            go.setTextColor(Theme.ON_ACCENT);
        };
        rebuild[0] = () -> {
            card.removeAllViews();
            final PhonePick.Screen m = model.get();
            if (loading[0]) {
                card.addView(Panels.row(a, Lang.t("phone.asking"), Lang.t("phone.asking.hint"), null, null));
                note.setText(m.note);
                relabel.run();
                return;
            }
            final ChoiceList list = new ChoiceList(a, accent, idx -> {
                chosen[0] = m.rows.get(idx).mac;
                relabel.run();
            });
            for (PhonePick.Row r : m.rows) {
                View lead;
                if (r.mac == null) {
                    lead = host.iconDisc("bluetooth", true);
                } else {
                    FrameLayout disc = new FrameLayout(a);
                    GradientDrawable g = new GradientDrawable();
                    g.setShape(GradientDrawable.OVAL);
                    g.setColor(Colors.RAISED);
                    disc.setBackground(g);
                    disc.addView(new Ui.KeyIcon(a, "bluetooth"), new FrameLayout.LayoutParams(host.dp(30), host.dp(30), Gravity.CENTER));
                    lead = disc;
                }
                list.add(lead, r.title, r.sub);
            }
            list.show(card, m.start);
            note.setText(m.note);
            relabel.run();
        };
        final Runnable load = () -> {
            loading[0] = true;
            rebuild[0].run();
            loadPhones(chosen[0], p.phoneName, listing -> {
                found.clear();
                found.addAll(listing.choices);
                fromCar[0] = listing.fromCar;
                loading[0] = false;
                rebuild[0].run();
            });
        };
        again.setOnClickListener(v -> load.run());
        go.setOnClickListener(v -> {
            try {
                Phones.Choice picked = Phones.find(found, chosen[0]);
                host.roster().assignPhone(p, chosen[0], picked == null ? null : picked.name);
            } catch (IOException e) { host.fail(e); return; }
            done.run();
        });
        relabel.run();

        if (host.compact()) {
            LinearLayout stack = Panels.vertical(a);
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
        // no reload: a resume or a car event must not draw the screen underneath over a one, or lose the choice
        host.screen(page, Navigation.Screen.of(Navigation.PHONE, Navigation.Depth.DEEPER, this::build, null, done));
        load.run();
    }
}
