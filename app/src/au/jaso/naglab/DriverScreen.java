package au.jaso.naglab;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The driver page (#67): one screen per driver, everything that's a person's own on it with
 * its control right in the tile (cabin light, temperature, HUD, seat), and Driving and Phone one tap
 * away in the app's usual boxes. Parked use, big targets, fits without scrolling both ways up.
 *
 * The tabs flip between the two drivers' pages without switching who's driving. The driver at
 * the wheel's page shows what the car reads now; the other's shows what the app kept for them.
 * What every tile shows, and what a tap writes, is decided in DriverPage (tested without
 * Android); the car calls and their read-backs are in NagService.
 *
 * A full-screen window inside MainActivity, so the app's Sheets open over it.
 */
final class DriverScreen {
    private static final int BG = MainActivity.BG, CARD = MainActivity.CARD, RAISED = MainActivity.RAISED,
            LINE = MainActivity.LINE, TEXT = MainActivity.TEXT, SUB = MainActivity.SUB;

    private final MainActivity a;
    private final Dialog d;
    private final boolean upright;
    private final FrameLayout root;
    private int view;
    private NagService.CarNow now;
    private boolean read;
    /** The last change and what the car said about it, shown in the header. */
    private String status;
    private int statusColour = SUB;
    /** Taps the car hasn't answered yet, per control (DriverPage.Pending). New per page shown. */
    private DriverPage.Pending pColour = new DriverPage.Pending(), pBright = new DriverPage.Pending(),
            pTemp = new DriverPage.Pending(), pHud = new DriverPage.Pending(), pHudPower = new DriverPage.Pending();

    private void freshPending() {
        pColour = new DriverPage.Pending();
        pBright = new DriverPage.Pending();
        pTemp = new DriverPage.Pending();
        pHud = new DriverPage.Pending();
        pHudPower = new DriverPage.Pending();
    }

    DriverScreen(MainActivity a) {
        this.a = a;
        android.util.DisplayMetrics m = a.getResources().getDisplayMetrics();
        upright = m.heightPixels > m.widthPixels;
        view = Drivers.current(a);
        openedAs = who();
        d = new Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        root = new FrameLayout(a);
        root.setBackgroundColor(BG);
        d.setContentView(root);
        d.setOnDismissListener(x -> {
            if (!closing && !openedAs.equals(who())) a.ui.postDelayed(a::recreate, 150);
        });
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(BG));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
            // back from a Driving or Phone box: show what was saved there
            w.getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(has -> {
                if (has && d.isShowing()) render();
            });
        }
    }

    /** Open on the driver at the wheel's page and read the car. */
    void open() {
        render();
        d.show();
        NagService.readForDriver(a, got -> {
            if (!d.isShowing()) return;
            now = got;
            read = true;
            render();
        });
    }

    /** Driver n's page with these car readings (null = no car connection). The screen test. */
    void show(int n, NagService.CarNow carNow) {
        view = n;
        now = carNow;
        read = true;
        status = null;
        freshPending();
        render();
    }

    private boolean live() {
        return view == Drivers.current(a);
    }

    /** Just switched on this page: the car still reads the last driver's values until the
     *  switch has gone in, so the kept ones show until the car is read again. */
    private boolean switching;

    private boolean fromCar() {
        return live() && !switching;
    }

    /** Who's driving, names, colours and count when the page opened: the app behind is
     *  rebuilt on close if any of it changed, so its menu shows the right driver. */
    private final String openedAs;

    private String who() {
        StringBuilder b = new StringBuilder().append(Drivers.count(a)).append('/').append(Drivers.current(a));
        for (int n = 1; n <= Drivers.count(a); n++) b.append('/').append(Drivers.name(a, n)).append(Drivers.colourIndex(a, n));
        return b.toString();
    }

    /** Close without rebuilding the app (Remove driver rebuilds it itself). */
    void close() {
        closing = true;
        d.dismiss();
    }

    private boolean closing;

    /** One tap: this page's driver becomes the driver (seat in Park, the rest at once). */
    private void switchHere() {
        final int n = view;
        NagService.switchDriver(a, n, "driver page");
        switching = true;
        status = Words.f("dp_switched", name());
        statusColour = SUB;
        freshPending();
        render();
        // read the car again once the switch has gone in (seat and drive mode wait for Park)
        root.postDelayed(() -> NagService.readForDriver(a, got -> {
            if (!d.isShowing() || view != n) return;
            switching = false;
            if (got != null) now = got;
            render();
        }), 2500);
    }

    private String name() {
        return Drivers.name(a, view);
    }

    // ---- What each tile shows (DriverPage decides)

    private DriverPage.Shown lightsColour() {
        boolean car = fromCar() || !Drivers.ambientSync(a);
        return pColour.over(DriverPage.colour(car, now == null ? 0 : now.colour, Drivers.ambientColour(a, view)));
    }

    private DriverPage.Shown lightsBright() {
        boolean car = fromCar() || !Drivers.ambientSync(a);
        return pBright.over(DriverPage.bright(car, now == null ? 0 : now.bright, Drivers.ambientBright(a, view)));
    }

    private DriverPage.Shown temp() {
        boolean car = fromCar() || !Drivers.tempSync(a);
        return pTemp.over(DriverPage.temp(car, now == null ? 0 : now.temp, Drivers.temp(a, view)));
    }

    private DriverPage.Shown hud() {
        boolean car = fromCar() || !Drivers.hudSync(a);
        return pHud.over(DriverPage.hud(car, now == null ? null : now.hud, Drivers.hud(a, view)));
    }

    private DriverPage.Shown hudPower() {
        boolean car = fromCar() || !Drivers.hudSync(a);
        return pHudPower.over(DriverPage.hudPower(car, now == null ? 0 : now.hudPower, Drivers.hudPower(a, view)));
    }

    /** "No reading" / "Not kept yet" / null when there's a value. */
    private static String missing(DriverPage.Shown s) {
        return s.state == DriverPage.NO_READING ? Words.t("dp_no_reading")
                : s.state == DriverPage.NOT_KEPT ? Words.t("dp_not_kept") : null;
    }

    // ---- A change and its answer

    /** A tap: show it now, send it, and hear back. */
    private void tapped(DriverPage.Pending p, int x, int y) {
        p.sent(x, y);
        render();
    }

    /** The car's answer to a change (or kept / waiting / no car): the header says what
     *  DriverPage.line makes of it, which is nothing when the car took it. Not private so the
     *  screen test can hand in an answer: there is no car there to take a change. */
    void answered(String what, int result, DriverPage.Pending p) {
        status = DriverPage.line(what, result, name());
        statusColour = result == DriverPage.DIDNT_TAKE || result == DriverPage.EFFECTS_ON ? MainActivity.ACCENT_TEXT
                : result == DriverPage.NOT_READ || result == DriverPage.WAIT_NO_READING || result == DriverPage.NO_CAR
                ? MainActivity.WARN : SUB;
        // Keep showing the pending value until readForDriver() finishes so the old reading
        // doesn't briefly flash while the async read-back is in flight.
        if (p.isLast()) {
            NagService.readForDriver(a, got -> {
                p.answered();
                if (!d.isShowing()) return;
                if (got != null) now = got;
                render();
            });
            render();
            return;
        }
        p.answered();
        render();
    }

    // ---- Building

    private void render() {
        root.removeAllViews();
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(header(), new LinearLayout.LayoutParams(-1, a.dp(upright ? 96 : 88)));
        if (upright) {
            LinearLayout under = new LinearLayout(a);
            under.setOrientation(LinearLayout.VERTICAL);
            under.setPadding(a.dp(20), 0, a.dp(20), a.dp(12));
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tabs());
            row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            View sw = switchButton();
            if (sw != null) row.addView(sw, new LinearLayout.LayoutParams(-2, a.dp(56)));
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(a.dp(56), a.dp(56));
            gl.leftMargin = a.dp(8);
            row.addView(gear(), gl);
            under.addView(row, new LinearLayout.LayoutParams(-1, -2));
            TextView st = statusLine();
            if (st.getText().length() > 0) {
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
                sl.topMargin = a.dp(10);
                under.addView(st, sl);
            }
            page.addView(under, new LinearLayout.LayoutParams(-1, -2));
        }
        page.addView(grid(), new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
    }

    private View header() {
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(a.dp(12), 0, a.dp(20), 0);
        Icon back = new Icon(a, Icon.BACK, TEXT);
        back.setContentDescription(Words.t("dp_back"));
        back.setBackground(a.ripple());
        back.setClickable(true);
        back.setOnClickListener(v -> d.dismiss());
        h.addView(back, new LinearLayout.LayoutParams(a.dp(56), a.dp(56)));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(a.dp(52), a.dp(52));
        al.leftMargin = a.dp(8);
        h.addView(DriverOverlay.avatar(a, view, 24), al);
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(a.dp(16), 0, a.dp(12), 0);
        TextView eb = a.eyebrow((live() ? Words.t("dp_driving_now") : Words.f("dp_next_time", name()))
                .toUpperCase(Words.locale()));
        eb.setSingleLine(true);
        words.addView(eb);
        TextView head = a.text(DriverKeys.settingsOf(name()), 36, TEXT, false);
        head.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        head.setSingleLine(true);
        head.setIncludeFontPadding(false);
        words.addView(head);
        h.addView(words, new LinearLayout.LayoutParams(-2, -2));
        if (!upright) {
            TextView st = statusLine();
            st.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            st.setPadding(a.dp(12), 0, a.dp(20), 0);
            h.addView(st, new LinearLayout.LayoutParams(0, -2, 1f));
            View sw = switchButton();
            if (sw != null) {
                LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, a.dp(56));
                wl.rightMargin = a.dp(12);
                h.addView(sw, wl);
            }
            h.addView(tabs());
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(a.dp(56), a.dp(56));
            gl.leftMargin = a.dp(8);
            h.addView(gear(), gl);
        }
        return h;
    }

    private TextView statusLine() {
        String safety = DriverKeys.safetyLine(Drivers.safetyOff(a, view), Words.t("drv_safety_off"));
        boolean warn = status == null && !safety.isEmpty();
        TextView t = a.text(status != null ? status : safety, 15, warn ? MainActivity.ACCENT_TEXT : statusColour, false);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** "Switch to Jess" on Jess's page while someone else drives: the one main button. */
    private View switchButton() {
        if (live()) return null;
        final String label = Words.f("dp_switch_to", name());
        TextView b = a.text(label, 18, BG, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(a.dp(22), 0, a.dp(22), 0);
        b.setBackground(a.buttonBg(TEXT, 0xFFD6D8DC, TEXT, a.dp(14), 0));
        b.setContentDescription(label);
        b.setClickable(true);
        b.setOnClickListener(v -> switchHere());
        return b;
    }

    /** The gear: Driver set-up (names, colours, driver button, box at start, shared or own). */
    private View gear() {
        Icon g = new Icon(a, Icon.GEAR, SUB);
        g.setContentDescription(Words.t("dp_setup"));
        g.setBackground(a.ripple());
        g.setClickable(true);
        g.setOnClickListener(v -> a.driverSetupSheet(this::render));
        return g;
    }

    private View tabs() {
        LinearLayout tabs = new LinearLayout(a);
        for (int n = 1; n <= Drivers.count(a); n++) {
            final int nn = n;
            boolean on = n == view;
            LinearLayout t = new LinearLayout(a);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(a.dp(6), 0, a.dp(20), 0);
            t.setBackground(on ? MainActivity.round(CARD, a.dp(30)) : a.ripple());
            TextView av = DriverOverlay.avatar(a, n, 18);
            av.setAlpha(on ? 1f : 0.6f);
            t.addView(av, new LinearLayout.LayoutParams(a.dp(44), a.dp(44)));
            TextView nm = a.text(Drivers.name(a, n), 20, on ? TEXT : SUB, on);
            nm.setSingleLine(true);
            nm.setPadding(a.dp(12), 0, 0, 0);
            t.addView(nm);
            t.setClickable(true);
            t.setContentDescription(Drivers.name(a, n));
            t.setSelected(on);
            t.setOnClickListener(v -> {
                view = nn;
                status = null;
                freshPending();
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, a.dp(60));
            if (n > 1) lp.leftMargin = a.dp(6);
            tabs.addView(t, lp);
        }
        return tabs;
    }

    private View grid() {
        String[] tiles = DriverPage.tiles(Trips.CAR);
        java.util.List<String> have = java.util.Arrays.asList(tiles);
        String[][] rows;
        if (upright) {
            rows = have.contains(DriverPage.SEAT)
                    ? new String[][]{{DriverPage.LIGHTS}, {DriverPage.TEMP, DriverPage.HUD}, {DriverPage.SEAT, DriverPage.PHONE}, {DriverPage.DRIVE}}
                    : new String[][]{{DriverPage.LIGHTS}, {DriverPage.TEMP, DriverPage.HUD}, {DriverPage.PHONE}, {DriverPage.DRIVE}};
        } else {
            rows = have.contains(DriverPage.SEAT)
                    ? new String[][]{{DriverPage.LIGHTS, DriverPage.TEMP, DriverPage.HUD}, {DriverPage.SEAT, DriverPage.DRIVE, DriverPage.PHONE}}
                    : new String[][]{{DriverPage.LIGHTS, DriverPage.TEMP, DriverPage.HUD}, {DriverPage.DRIVE, DriverPage.PHONE}};
        }
        LinearLayout g = new LinearLayout(a);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setPadding(a.dp(20), 0, a.dp(20), a.dp(20));
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(a);
            for (int i = 0; i < rows[r].length; i++) {
                String k = rows[r][i];
                // landscape: the first column a little wider (the lights' colours need it)
                float wt = !upright && i == 0 ? 1.15f : 1f;
                if (!upright && rows[r].length == 2 && i == 0) wt = 2.15f;   // no seat: Driving takes its room
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, wt);
                if (i > 0) lp.leftMargin = a.dp(12);
                row.addView(tile(k), lp);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (r > 0) rp.topMargin = a.dp(12);
            g.addView(row, rp);
        }
        return g;
    }

    private View tile(String k) {
        switch (k) {
            case DriverPage.LIGHTS: return lightsTile();
            case DriverPage.TEMP: return tempTile();
            case DriverPage.HUD: return hudTile();
            case DriverPage.SEAT: return seatTile();
            case DriverPage.DRIVE: return driveTile();
            default: return phoneTile();
        }
    }

    /** A tile: its name with a line icon, and on the right a small word (shared, set in Park). */
    private LinearLayout box(int icon, String title, String corner) {
        return box(icon, title, corner, SUB);
    }

    private LinearLayout box(int icon, String title, String corner, int cornerColour) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(MainActivity.round(CARD, a.dp(22)));
        t.setPadding(a.dp(20), a.dp(16), a.dp(20), a.dp(16));
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(new Icon(a, icon, SUB), new LinearLayout.LayoutParams(a.dp(26), a.dp(26)));
        TextView n = a.text(title, 20, TEXT, true);
        n.setSingleLine(true);
        n.setPadding(a.dp(12), 0, 0, 0);
        h.addView(n, new LinearLayout.LayoutParams(-2, -2));
        if (corner != null) {
            TextView c = a.text(corner, 15, cornerColour, false);
            c.setSingleLine(true);
            c.setGravity(Gravity.END);
            c.setPadding(a.dp(10), 0, 0, 0);
            h.addView(c, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        t.addView(h, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    /** The middle of a tile: takes the room left, its content centred up and down. */
    private LinearLayout fill(LinearLayout t) {
        LinearLayout f = new LinearLayout(a);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setGravity(Gravity.CENTER_VERTICAL);
        t.addView(f, new LinearLayout.LayoutParams(-1, 0, 1f));
        return f;
    }

    private String sharedWord(boolean follows) {
        return follows ? null : Words.t("dp_shared");
    }

    /** The cabin light: eight colours to tap (the four matched on a car, then green, yellow,
     *  orange and red as BYD draws them), More colours for the car's whole range, and brightness.
     *  The only colour picker in the app. */
    private View lightsTile() {
        final DriverPage.Shown col = lightsColour(), br = lightsBright();
        final String what = Words.t("dp_lights");
        // top right: shared by both, and why no swatch is lit (no reading, not kept, or a
        // colour that isn't one of the eight)
        String shared = sharedWord(Drivers.ambientSync(a));
        String other = missing(col);
        if (other == null && CabinLight.preset(col.a) < 0) other = CabinLight.name(col.a);
        String corner = shared == null ? other : other == null ? shared : shared + " \u00B7 " + other;
        LinearLayout t = box(Icon.LIGHTS, what, corner, col.state == DriverPage.NO_READING ? MainActivity.WARN : SUB);
        LinearLayout f = fill(t);
        int chosen = col.known() ? CabinLight.preset(col.a) : -1;
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(a);
            for (int i = r * 5; i < Math.min(CabinLight.PRESETS.length, r * 5 + 5); i++) {
                final int raw = CabinLight.PRESETS[i];
                View s = swatch(CabinLight.argb(raw), i == chosen);
                s.setContentDescription(CabinLight.name(raw));
                s.setSelected(i == chosen);
                s.setOnClickListener(v -> sendColour(raw));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(48), 1f);
                if (i % 5 > 0) lp.leftMargin = a.dp(8);
                row.addView(s, lp);
            }
            if (r == 1) {
                LinearLayout more = new LinearLayout(a);
                more.setGravity(Gravity.CENTER);
                more.setBackground(a.buttonBg(RAISED, 0xFF3A3B40, RAISED, a.dp(14), 0));
                TextView mt = a.text(Words.t("dp_more_colours"), 17, TEXT, true);
                mt.setSingleLine(true);
                more.addView(mt);
                more.addView(new Icon(a, Icon.CHEV, SUB), new LinearLayout.LayoutParams(a.dp(20), a.dp(20)));
                more.setClickable(true);
                more.setContentDescription(Words.t("dp_more_colours"));
                more.setOnClickListener(v -> coloursSheet());
                LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0, a.dp(48), 2f);
                ml.leftMargin = a.dp(8);
                row.addView(more, ml);
            }
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            if (r > 0) rl.topMargin = a.dp(8);
            f.addView(row, rl);
        }
        String[] steps = CabinLight.STEPS.clone();
        steps[0] = offStep();
        View seg = seg(steps, br.known() ? CabinLight.stepOf(br.a) : -1, i -> {
            final DriverPage.Pending p = pBright;
            final int raw = CabinLight.rawOf(i);
            tapped(p, raw, 0);
            NagService.driverLights(a, view, 0, raw, r -> answered(what, r, p));
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.topMargin = a.dp(8);
        f.addView(seg, sl);
        return t;
    }

    /** A colour for this page's driver: shown at once, sent (or kept for the other driver),
     *  and the answer said in the header. */
    private void sendColour(int raw) {
        final DriverPage.Pending p = pColour;
        final String what = Words.t("dp_lights");
        tapped(p, raw, 0);
        NagService.driverLights(a, view, raw, 0, r -> answered(what, r, p));
    }

    /** More colours: the car's 127 along a strip, with one-step buttons. While the colour the
     *  cabin has now is known (so it can be put back), each one tried shows in the cabin
     *  straight away, to pick by eye; the strip's own colours are the ones BYD's light page
     *  draws (CabinLight). Closing without Keep puts the cabin back as it was, and
     *  so does the app's next start if the box never got to close (CabinLight.Try). */
    private void coloursSheet() {
        final DriverPage.Shown col = lightsColour();
        final boolean toCar = DriverPage.route(Drivers.two(a) && Drivers.ambientSync(a), view, Drivers.current(a)) == DriverPage.CAR;
        final int before = DriverPage.cabinHas(pColour, toCar, now == null ? 0 : now.colour);
        final boolean tries = before > 0;
        final int[] pick = {col.known() ? col.a : tries ? before : CabinLight.PRESETS[0]};
        final boolean[] kept = {false};
        final Sheet sh = new Sheet(a, Words.t("dp_colour_title"));
        sh.note(Words.t(tries ? "dp_colour_note" : "dp_colour_note_blind"));
        final Strip strip = new Strip(a);
        final View sw = new View(a);
        final TextView nm = a.text("", 24, TEXT, false), of = a.text("", 15, SUB, false);
        nm.setSingleLine(true);
        final Runnable show = () -> {
            strip.set(pick[0]);
            sw.setBackground(MainActivity.round(CabinLight.argb(pick[0]), a.dp(20)));
            nm.setText(CabinLight.name(pick[0]));
            of.setText(Words.f("dp_colour_of", pick[0]));
            strip.setContentDescription(CabinLight.name(pick[0]));
        };
        final Pick to = raw -> {
            if (raw == pick[0]) return;
            pick[0] = raw;
            show.run();
            if (tries) NagService.previewLight(a, raw, before);
        };
        strip.onPick = to;
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(-1, a.dp(88));
        stl.topMargin = a.dp(6);
        sh.body().addView(strip, stl);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(sw, new LinearLayout.LayoutParams(a.dp(84), a.dp(84)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(a.dp(18), 0, a.dp(12), 0);
        words.addView(nm);
        of.setPadding(0, a.dp(4), 0, 0);
        words.addView(of);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(round(Icon.MINUS, Words.t("dp_step_back"), true, () -> to.picked(CabinLight.step(pick[0], -1))),
                new LinearLayout.LayoutParams(a.dp(64), a.dp(64)));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(a.dp(64), a.dp(64));
        pl.leftMargin = a.dp(12);
        row.addView(round(Icon.PLUS, Words.t("dp_step_on"), true, () -> to.picked(CabinLight.step(pick[0], 1))), pl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = a.dp(18);
        sh.body().addView(row, rl);
        show.run();
        // Tried in the cabin but not kept there (closed, or kept for the other driver): put it
        // back. Posted, so Keep's own tap has been counted whichever of the two runs first.
        sh.onDismiss(() -> a.ui.post(() -> {
            if (tries && !(kept[0] && toCar)) NagService.lightBack(a);
        }));
        sh.button(Words.t("dp_back"), false, null);
        sh.button(Words.f("dp_keep_for", name()), true, () -> {
            kept[0] = true;
            // kept for the cabin: the colour on show is theirs before it is sent, so nothing
            // can put the old one back after it
            if (tries && toCar) NagService.lightKept(a);
            sendColour(pick[0]);
        }).show();
    }

    /** The car's 127 cabin light colours side by side, and a thumb on the one picked. A finger
     *  anywhere on it picks the colour under it. */
    static final class Strip extends View {
        Pick onPick;
        private int raw = CabinLight.MIN;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private final RectF bar = new RectF();

        Strip(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            setClickable(true);
        }

        void set(int raw) {
            this.raw = raw;
            invalidate();
        }

        int picked() {
            return raw;
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            bar.set(14 * d, 8 * d, w - 14 * d, h - 8 * d);
            int[] cols = new int[CabinLight.MAX];
            for (int n = CabinLight.MIN; n <= CabinLight.MAX; n++) cols[n - 1] = CabinLight.argb(n);
            p.setShader(new android.graphics.LinearGradient(bar.left, 0, bar.right, 0, cols, null, android.graphics.Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            if (bar.width() <= 0) return;
            p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(bar, 18 * d, 18 * d, p);
            float x = bar.left + CabinLight.where(raw) * bar.width();
            RectF thumb = new RectF(x - 14 * d, 2 * d, x + 14 * d, getHeight() - 2 * d);
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setColor(CabinLight.argb(raw));
            c.drawRoundRect(thumb, 14 * d, 14 * d, t);
            t.setStyle(Paint.Style.STROKE);
            t.setStrokeWidth(4 * d);
            t.setColor(TEXT);
            c.drawRoundRect(thumb, 14 * d, 14 * d, t);
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            int action = e.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN || action == android.view.MotionEvent.ACTION_MOVE) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);   // the box's body scrolls
                if (bar.width() <= 0) return true;
                int at = CabinLight.at((e.getX() - bar.left) / bar.width());
                if (at != raw) {
                    raw = at;
                    invalidate();
                    if (onPick != null) onPick.picked(at);
                }
            } else if (action == android.view.MotionEvent.ACTION_UP) {
                performClick();
            }
            return true;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    private View tempTile() {
        LinearLayout t = box(Icon.TEMP, Words.t("dp_temp"), sharedWord(Drivers.tempSync(a)));
        LinearLayout f = fill(t);
        final DriverPage.Shown s = temp();
        final String what = Words.t("dp_temp");
        boolean can = s.state != DriverPage.NO_READING;
        View st = stepper(s.known() ? s.a + "°" : "–", 56, a.dp(upright ? 60 : 64),
                can && !(s.known() && s.a <= DriverKeys.TEMP_MIN), can && !(s.known() && s.a >= DriverKeys.TEMP_MAX),
                Words.t("dp_cooler"), Words.t("dp_warmer"), dir -> {
                    int v = DriverPage.tempStep(s, dir);
                    if (v <= 0) return;
                    final DriverPage.Pending p = pTemp;
                    tapped(p, v, 0);
                    NagService.driverTemp(a, view, v, r -> answered(what, r, p));
                });
        f.addView(st, new LinearLayout.LayoutParams(-1, -2));
        String miss = missing(s);
        TextView n = a.text(miss != null ? miss : Words.t("dp_temp_note"), 15,
                s.state == DriverPage.NO_READING ? MainActivity.WARN : SUB, false);
        n.setMaxLines(2);
        t.addView(n);
        return t;
    }

    private View hudTile() {
        LinearLayout t = box(Icon.HUD, Words.t("dp_hud"), sharedWord(Drivers.hudSync(a)));
        LinearLayout f = fill(t);
        final DriverPage.Shown sp = hudPower();
        final DriverPage.Shown s = hud();
        final String what = Words.t("dp_hud");
        // On / Off switch for the HUD (#100)
        boolean canPower = sp.state != DriverPage.NO_READING;
        LinearLayout pwrRow = new LinearLayout(a);
        pwrRow.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 2; i++) {
            final boolean wantOn = i == 0;
            boolean picked = sp.known() && (wantOn ? sp.a == DriverKeys.HUD_POWER_ON : sp.a == DriverKeys.HUD_POWER_OFF);
            TextView btn = a.text(Words.t(wantOn ? "on" : "off"), 16,
                    picked ? MainActivity.ACCENT : canPower ? TEXT : MainActivity.DIM, picked);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(8));
            btn.setBackground(a.round(picked ? MainActivity.ACCENT_DEEP : RAISED, a.dp(10)));
            btn.setClickable(canPower);
            btn.setEnabled(canPower);
            if (canPower) {
                btn.setOnClickListener(v -> {
                    int w = DriverPage.hudPowerPick(sp, wantOn);
                    if (w == 0) return;
                    final DriverPage.Pending p = pHudPower;
                    tapped(p, w, 0);
                    NagService.driverHudPower(a, view, w, r -> answered(what, r, p));
                });
            }
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i == 1) bl.leftMargin = a.dp(8);
            pwrRow.addView(btn, bl);
        }
        LinearLayout.LayoutParams prl = new LinearLayout.LayoutParams(-1, -2);
        prl.bottomMargin = a.dp(10);
        f.addView(pwrRow, prl);

        boolean can = s.state != DriverPage.NO_READING;
        for (int k = 0; k < 2; k++) {
            final int which = k;
            int max = k == 0 ? DriverKeys.HUD_HEIGHT_MAX : DriverKeys.HUD_BRIGHT_MAX;
            int v = k == 0 ? s.a : s.b;
            String shown = !s.known() ? "–" : k == 0 ? DriverPage.hudHeight(v) : String.valueOf(v);
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView l = a.text(Words.t(k == 0 ? "dp_height" : "dp_brightness"), 17, SUB, false);
            l.setSingleLine(true);
            row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(stepper(shown, 24, a.dp(52), can && !(s.known() && v <= 1), can && !(s.known() && v >= max),
                    Words.t(k == 0 ? "dp_lower" : "dp_dimmer"), Words.t(k == 0 ? "dp_higher" : "dp_brighter"), dir -> {
                        int[] w = DriverPage.hudStep(s, which, dir);
                        if (w == null) return;
                        final DriverPage.Pending p = pHud;
                        tapped(p, w[0], w[1]);
                        NagService.driverHud(a, view, w[0], w[1], r -> answered(what, r, p));
                    }));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            if (k == 1) rl.topMargin = a.dp(10);
            f.addView(row, rl);
        }
        String miss = missing(s);
        if (miss != null) {
            TextView n = a.text(miss, 15, s.state == DriverPage.NO_READING ? MainActivity.WARN : SUB, false);
            n.setSingleLine(true);
            t.addView(n);
        }
        return t;
    }

    private View seatTile() {
        LinearLayout t = box(Icon.SEAT, Words.t("dp_seat"), null);
        LinearLayout f = fill(t);
        boolean saved = Drivers.seatSaved(a, view);
        TextView s = a.text(saved ? Words.f("dp_seat_saved", view) : Words.t("dp_seat_not_saved"), 18, TEXT, false);
        s.setSingleLine(true);
        f.addView(s);
        TextView n = a.text(live() ? Words.f("dp_seat_note", name()) : Words.f("dp_seat_other", name()), 15, SUB, false);
        n.setMaxLines(2);
        n.setPadding(0, a.dp(4), 0, 0);
        f.addView(n);
        if (live()) {
            final int slot = view;
            final String what = Words.t("dp_seat");
            TextView b = a.btn(Words.t("main_save_seat"), () -> NagService.saveSeat(slot, res -> {
                // Saving has no read-back: the car's seat memory can't be read. Say only what's known.
                status = what + ": " + (res == NagService.MOVE_SENT ? Words.f("dp_seat_sent", slot)
                        : res == NagService.MOVE_NOT_PARKED ? Words.t("main_park_first") : Words.t("no_answer"));
                statusColour = res == NagService.MOVE_SENT ? SUB : MainActivity.WARN;
                render();
            }));
            t.addView(b, new LinearLayout.LayoutParams(-2, a.dp(56)));
        }
        return t;
    }

    private View driveTile() {
        LinearLayout t = box(Icon.DRIVE, Words.t("dp_drive"), Words.t("dp_set_in_park"));
        // the whole tile opens the Driving box: a chevron says so
        ((LinearLayout) t.getChildAt(0)).addView(new Icon(a, Icon.CHEV, SUB), new LinearLayout.LayoutParams(a.dp(24), a.dp(24)));
        LinearLayout f = fill(t);
        String[] keys = DriverPage.feelKeys(Trips.CAR);
        for (int i = 0; i < keys.length; i++) {
            int pick = Drivers.drivePick(a, view, keys[i]);
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(a.dp(34));
            TextView l = a.text(feelLabel(keys[i]), 17, SUB, false);
            l.setSingleLine(true);
            row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView v = a.text(pick == DriverKeys.LEAVE ? Words.t("dp_car_own") : feelWord(keys[i], pick), 17,
                    pick == DriverKeys.LEAVE ? SUB : TEXT, pick != DriverKeys.LEAVE);
            v.setSingleLine(true);
            v.setPadding(a.dp(10), 0, 0, 0);
            row.addView(v);
            if (i > 0) {
                View line = new View(a);
                line.setBackgroundColor(LINE);
                f.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, a.dp(1))));
            }
            f.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        t.setClickable(true);
        t.setContentDescription(Words.t("dp_drive") + ", " + Words.t("dp_change"));
        t.setOnClickListener(v -> a.drivingFeelSheet());
        return t;
    }

    private View phoneTile() {
        LinearLayout t = box(Icon.PHONE, Words.t("main_phone"), null);
        LinearLayout f = fill(t);
        String nm = Drivers.phoneMac(a, view) == null ? Words.t("main_phone_none")
                : Drivers.phoneName(a, view).isEmpty() ? Words.t("main_phone_unnamed") : Drivers.phoneName(a, view);
        TextView p = a.text(nm, 22, TEXT, false);
        p.setSingleLine(true);
        p.setEllipsize(TextUtils.TruncateAt.END);
        f.addView(p);
        TextView n = a.text(Drivers.phoneSync(a) ? Words.f("dp_phone_note", name()) : Words.t("dp_phone_off"), 15, SUB, false);
        n.setMaxLines(2);
        n.setPadding(0, a.dp(4), 0, 0);
        f.addView(n);
        TextView b = a.btn(Words.t("dp_change"), a::phoneSheet);
        t.addView(b, new LinearLayout.LayoutParams(-2, a.dp(56)));
        return t;
    }

    private static String feelLabel(String key) {
        if (DriverKeys.KEY_DRIVE_MODE.equals(key)) return Words.t("main_drive_mode");
        if (DriverKeys.KEY_REGEN.equals(key)) return Words.t("main_regen");
        if (DriverKeys.KEY_STEER_FEEL.equals(key)) return Words.t("main_steer_feel");
        return Words.t("main_brake_feel");
    }

    private static String feelWord(String key, int i) {
        if (DriverKeys.KEY_DRIVE_MODE.equals(key)) return DriverKeys.driveWord(i);
        if (DriverKeys.KEY_REGEN.equals(key)) return DriverKeys.regenWord(i);
        if (DriverKeys.KEY_STEER_FEEL.equals(key)) return DriverKeys.steerWord(i);
        return DriverKeys.brakeWord(i);
    }

    // ---- Controls

    interface Pick {
        void picked(int i);
    }

    private View swatch(int colour, boolean chosen) {
        View v = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(a.dp(14));
        g.setColor(colour);
        if (chosen) g.setStroke(a.dp(4), TEXT);
        v.setBackground(g);
        v.setClickable(true);
        return v;
    }

    /** A row of choices, the chosen one white (DESIGN.md); chosen -1 = none (no reading). */
    private static final int SEG_W = 52;

    /** The lowest brightness is the light off. The word where it fits the button, else 0. */
    private String offStep() {
        String w = Words.t("off");
        return a.text(w, 18, BG, true).getPaint().measureText(w) <= a.dp(SEG_W - 6) ? w : CabinLight.STEPS[0];
    }

    private View seg(String[] opts, int chosen, final Pick p) {
        LinearLayout s = new LinearLayout(a);
        s.setBackground(MainActivity.round(BG, a.dp(14)));
        s.setPadding(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
        for (int i = 0; i < opts.length; i++) {
            final int ii = i;
            boolean on = i == chosen;
            TextView b = a.text(opts[i], 18, on ? BG : SUB, on);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setBackground(on ? MainActivity.round(TEXT, a.dp(11)) : a.ripple());
            b.setContentDescription(Words.t("dp_brightness") + " " + (i == 0 ? Words.t("off") : opts[i]));
            b.setSelected(on);
            b.setClickable(true);
            b.setOnClickListener(v -> p.picked(ii));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(a.dp(SEG_W), a.dp(48));
            if (i > 0) lp.leftMargin = a.dp(2);
            s.addView(b, lp);
        }
        return s;
    }

    /** - value +, the value in the middle. A side that can't go further is dimmed and off. */
    private View stepper(String value, float sp, int size, boolean less, boolean more, String lessName, String moreName,
            final Pick step) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(round(Icon.MINUS, lessName, less, () -> step.picked(-1)), new LinearLayout.LayoutParams(size, size));
        TextView v = a.text(value, sp, TEXT, false);
        v.setTypeface(Typeface.create(sp >= 36 ? "sans-serif-light" : "sans-serif", Typeface.NORMAL));
        v.setGravity(Gravity.CENTER);
        v.setFontFeatureSettings("tnum");
        v.setIncludeFontPadding(false);
        v.setSingleLine(true);
        r.addView(v, sp >= 36 ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(a.dp(56), -2));
        r.addView(round(Icon.PLUS, moreName, more, () -> step.picked(1)), new LinearLayout.LayoutParams(size, size));
        return r;
    }

    private View round(int kind, String name, boolean enabled, final Runnable tap) {
        Icon i = new Icon(a, kind, TEXT);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(RAISED);
        i.setBackground(g);
        i.setContentDescription(name);
        i.setAlpha(enabled ? 1f : 0.35f);
        i.setEnabled(enabled);
        i.setClickable(enabled);
        if (enabled) i.setOnClickListener(v -> tap.run());
        return i;
    }

    // ---- Line icons on a 24-unit grid, one stroke weight (no icon font on the car)

    static final class Icon extends View {
        static final int BACK = 0, LIGHTS = 1, TEMP = 2, HUD = 3, SEAT = 4, DRIVE = 5, PHONE = 6, MINUS = 7, PLUS = 8, CHEV = 9, GEAR = 10,
                X = 11, WARN = 12;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context c, int kind, int colour) {
            super(c);
            this.kind = kind;
            p.setColor(colour);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float box = Math.min(Math.min(getWidth(), getHeight()), 26 * getResources().getDisplayMetrics().density);
            float u = box / 24f;
            c.save();
            c.translate((getWidth() - box) / 2f, (getHeight() - box) / 2f);
            c.scale(u, u);
            p.setStrokeWidth(1.9f);
            Path q = new Path();
            switch (kind) {
                case BACK: q.moveTo(15, 5); q.lineTo(8, 12); q.lineTo(15, 19); break;
                case CHEV: q.moveTo(9, 5); q.lineTo(16, 12); q.lineTo(9, 19); break;
                case GEAR:   // set-up: two sliders (a toothed wheel at this size reads as a sun)
                    q.moveTo(4, 7); q.lineTo(13, 7); q.moveTo(17, 7); q.lineTo(20, 7);
                    q.moveTo(4, 17); q.lineTo(7, 17); q.moveTo(11, 17); q.lineTo(20, 17);
                    q.addCircle(15, 7, 2, Path.Direction.CW);
                    q.addCircle(9, 17, 2, Path.Direction.CW);
                    break;
                case X: q.moveTo(6, 6); q.lineTo(18, 18); q.moveTo(18, 6); q.lineTo(6, 18); break;
                case WARN:
                    q.moveTo(12, 3); q.lineTo(22, 21); q.lineTo(2, 21); q.close();
                    q.moveTo(12, 10); q.lineTo(12, 14.5f); q.moveTo(12, 17.6f); q.lineTo(12, 17.7f);
                    break;
                case MINUS: q.moveTo(7, 12); q.lineTo(17, 12); break;
                case PLUS: q.moveTo(7, 12); q.lineTo(17, 12); q.moveTo(12, 7); q.lineTo(12, 17); break;
                case LIGHTS:
                    q.moveTo(3, 15); q.cubicTo(6, 12, 9, 12, 12, 15); q.cubicTo(15, 18, 18, 18, 21, 15);
                    q.moveTo(3, 9.5f); q.cubicTo(6, 6.5f, 9, 6.5f, 12, 9.5f); q.cubicTo(15, 12.5f, 18, 12.5f, 21, 9.5f);
                    break;
                case TEMP:
                    q.addRoundRect(new RectF(10, 3, 14, 15), 2, 2, Path.Direction.CW);
                    q.addCircle(12, 17.5f, 3.5f, Path.Direction.CW);
                    break;
                case HUD:
                    q.addRoundRect(new RectF(3, 5, 21, 15), 2, 2, Path.Direction.CW);
                    q.moveTo(8, 19); q.lineTo(16, 19); q.moveTo(12, 15); q.lineTo(12, 19);
                    break;
                case SEAT:
                    q.moveTo(8, 3); q.cubicTo(9.7f, 3, 10.6f, 4, 10.9f, 5.6f); q.lineTo(12.6f, 14); q.lineTo(18, 14);
                    q.quadTo(20, 14, 20, 16); q.lineTo(20, 18); q.lineTo(9.5f, 18); q.quadTo(7.9f, 18, 7.5f, 16.4f);
                    q.lineTo(5.6f, 6.4f); q.cubicTo(5.3f, 4.6f, 6.4f, 3, 8, 3); q.close();
                    break;
                case DRIVE:
                    q.addCircle(12, 12, 9, Path.Direction.CW);
                    q.addCircle(12, 12, 2.2f, Path.Direction.CW);
                    q.moveTo(12, 3); q.lineTo(12, 9.8f); q.moveTo(4, 15.5f); q.lineTo(10, 13); q.moveTo(20, 15.5f); q.lineTo(14, 13);
                    break;
                default: // PHONE
                    q.addRoundRect(new RectF(7, 3, 17, 21), 2.2f, 2.2f, Path.Direction.CW);
                    q.moveTo(11, 18); q.lineTo(13, 18);
            }
            c.drawPath(q, p);
            c.restore();
        }
    }
}
