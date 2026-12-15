package com.chrisfriday.driverprofiles;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.AppSettings;
import com.chrisfriday.driverprofiles.profiles.CardSwitch;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Navigation;

/**
 * The Settings screen: language, the home screen card, and the System card (the helper, notification access, the car report, the car probe,
 * the check panel and About). One instance for the life of the window, so a redraw keeps its place; the report and the probe themselves stay with the window.
 */
final class SettingsScreen {
    private final ScreenHost host;
    private final Activity a;

    SettingsScreen(ScreenHost host) {
        this.host = host;
        this.a = host.activity();
        helperWatch = () -> { if (host.onSettings()) show(); };
    }

    /** Let go of what this screen listens to; the window is closing. */
    void release() {
        HelperSetup.status.unwatch(helperWatch);
    }

    /** The scroller of the page on show, to keep its place when the page is drawn again. */
    private ScrollView scroll;
    /** This screen's ear for the helper's line: Settings, drawn again, shows how work begun before a rebuild went. */
    private final Runnable helperWatch;

    // ---- global driver detection settings (spec 8.1) --------------------------------------------------

    void show() {
        final int keepY = host.onSettings() ? host.scrolledTo(scroll) : 0;   // drawn again (a choice, a car event, a resume): stay put; arriving: the top
        Theme.refresh(a);
        host.leaveEdit();
        LinearLayout page = host.outer();
        page.addView(Nav.header(a, Nav.Tab.SETTINGS, host.simulatedPanel(),
                Lang.t("nav.drivers"), host::showPicker), new LinearLayout.LayoutParams(-1, host.dp(Nav.HEADER_H)));

        LinearLayout cols = new LinearLayout(a);
        cols.setPadding(0, host.dp(24), 0, 0);
        cols.setClipChildren(false);
        cols.setClipToPadding(false);
        LinearLayout left = Panels.vertical(a);
        left.addView(host.largeTitle(Lang.t("settings.title")));
        TextView sub = host.text(Lang.t("settings.intro"), 19, Colors.SUB, false);
        sub.setPadding(0, host.dp(12), 0, 0);
        left.addView(sub);

        LinearLayout body = Panels.vertical(a);
        body.addView(Panels.sectionFirst(a, Lang.t("settings.language.title")));
        LinearLayout c6 = Panels.card(a);
        final java.util.List<String> codes = LangLoader.available(a);
        final String curCode = LangLoader.chosen(a);
        c6.addView(Panels.row(a, Lang.t("settings.language.row"), Lang.t("settings.language.hint"),
                Controls.small(a, ButtonSpec.Role.SECONDARY, (curCode.isEmpty() ? Lang.t("settings.language.system") : LangLoader.nameOf(a, curCode)) + "  \u25BE", v -> {
                    String[] names = new String[codes.size() + 1];
                    names[0] = Lang.t("settings.language.system");
                    for (int i = 0; i < codes.size(); i++) names[i + 1] = LangLoader.nameOf(a, codes.get(i));
                    host.show(host.dialog().setTitle(Lang.t("settings.language.row")).setItems(names, (dlg, w) -> {
                        LangLoader.choose(a, w == 0 ? "" : codes.get(w - 1));
                        show();
                    }));
                }), null));
        body.addView(c6);
        body.addView(Panels.section(a, Lang.t("sys.title")));
        body.addView(systemCard());
        if (host.compact()) {   // a narrow window: the explanation on top, the settings under it, in one scroller
            LinearLayout stack = Panels.vertical(a);
            stack.setClipChildren(false);
            stack.setClipToPadding(false);
            stack.addView(left);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = host.dp(16);
            stack.addView(body, bl);
            LinearLayout.LayoutParams sl = host.scrollLp(-1, 0, 1f);
            sl.topMargin = host.dp(12);
            scroll = host.scroller(stack);
            page.addView(scroll, sl);
        } else {
            cols.addView(left, new LinearLayout.LayoutParams(0, -2, 0.85f));
            cols.addView(new View(a), new LinearLayout.LayoutParams(host.dp(40), 1));
            scroll = host.scroller(body);
            cols.addView(scroll, host.scrollLp(0, -1, 1.15f));
            page.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        host.screen(page, Navigation.Screen.of(Navigation.SETTINGS, Navigation.Depth.DEEPER, this::show, this::show, host::showPicker));
        host.keepScroll(scroll, keepY);
    }

    // ---- Settings > System: the helper, notification access, the car report and About ---------------------------

    private String version() {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; }
        catch (Exception e) { return ""; }
    }

    private boolean listenerGranted() {
        try {
            android.app.NotificationManager nm = a.getSystemService(android.app.NotificationManager.class);
            return nm != null && nm.isNotificationListenerAccessGranted(new android.content.ComponentName(a, ReviveListener.class));
        } catch (Throwable t) {
            return false;
        }
    }

    private View systemCard() {
        LinearLayout card = Panels.card(a);
        boolean alive = HelperPing.isAlive(a), busy = HelperSetup.isBusy();
        String said = HelperSetup.words();
        HelperSetup.status.watch(helperWatch);
        TextView start = alive || busy ? null : Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("sys.start"), v -> startHelper());
        card.addView(Panels.row(a, Lang.t("sys.helper"),
                alive ? Lang.t("sys.helper.running")
                        : busy ? (said != null ? said : Lang.t("sys.helper.starting"))
                        : said != null ? said : Lang.t("sys.helper.off"),
                start, null));
        card.addView(Panels.divider(a));
        boolean granted = listenerGranted();
        card.addView(Panels.row(a, Lang.t("sys.notif"), granted ? Lang.t("sys.notif.on")
                : Lang.t("sys.notif.off"), null, null));
        card.addView(Panels.divider(a));
        card.addView(Panels.row(a, Lang.t("sys.report"), Lang.t("sys.report.hint"),
                Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("sys.report.make"), v -> host.runReport()), null));
        card.addView(Panels.divider(a));
        card.addView(Panels.row(a, Lang.t("sys.probe"), Lang.t("sys.probe.hint"),
                Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("sys.probe.start"), v -> host.runProbe()), null));
        card.addView(Panels.divider(a));
        int outdated = Cars.validation(a).staleCount();
        card.addView(Panels.row(a, Lang.t("sys.check"), outdated == 0 ? Lang.t("sys.check.hint") : Lang.t("sys.check.updated", outdated),
                Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("sys.check.start"), v -> CheckPanel.show(a)), null));
        card.addView(Panels.divider(a));
        if (VehicleDefs.unknownCar(a)) {   // a model the app has no definition for: the owner may use the reference car's settings, after a warning
            final Toggle ref = Panels.toggle(a, Lang.t("sys.ref"), Cars.settings(a).useReferenceSettings(), on -> { });
            ref.setOnChange(on -> {
                if (!on) { Cars.settings(a).setUseReferenceSettings(false); show(); return; }
                host.show(host.dialog().setTitle(Lang.t("sys.ref.warn.title")).setMessage(Lang.t("sys.ref.warn"))
                        .setPositiveButton(Lang.t("sys.ref.yes"), (dlg, w) -> { Cars.settings(a).setUseReferenceSettings(true); show(); })
                        .setNegativeButton(Lang.t("common.cancel"), (dlg, w) -> ref.setOn(false, true))
                        .setOnCancelListener(dlg -> ref.setOn(false, true)));
            });
            card.addView(Panels.row(a, Lang.t("sys.ref"), Lang.t("sys.ref.hint"), ref, null));
            card.addView(Panels.divider(a));
        }
        card.addView(Panels.row(a, Lang.t("app.name"), Lang.t("sys.version", version()), Controls.small(a, ButtonSpec.Role.SECONDARY, Lang.t("sys.about"), v -> about()), null));
        return card;
    }

    void startHelper() {
        HelperSetup.start(a, true, null);
        if (host.onSettings()) show();   // only redraw if that's where the person is
    }

    private void about() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(host.dp(24), host.dp(8), host.dp(24), host.dp(8));
        String[][] sections = {
                {null, Lang.t("about.intro")},
                {Lang.t("about.status.head"), Lang.t("about.status")},
                {Lang.t("about.source.head"), Lang.t("about.source")},
                {Lang.t("about.credits.head"), Lang.t("about.credits")},
                {Lang.t("about.safety.head"), Lang.t("about.safety")}};
        for (String[] sec : sections) {
            if (sec[0] != null) {
                TextView h = Kit.text(a, sec[0].toUpperCase(java.util.Locale.ROOT), 13, Colors.SUB, true);
                h.setLetterSpacing(0.08f);
                h.setPadding(0, host.dp(14), 0, host.dp(4));
                col.addView(h);
            }
            TextView t = Kit.text(a, sec[1], 16, Colors.TEXT, false);
            t.setLineSpacing(0, 1.1f);
            col.addView(t);
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(col);
        host.show(host.dialog().setTitle(Lang.t("about.title", version())).setView(sv).setPositiveButton(Lang.t("common.close"), null));
    }
}
