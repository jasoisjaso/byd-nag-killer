package au.jaso.naglab;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * One page per driver (#67, test build for the owner's car). Everything that's a person's own is
 * set here: lights, temperature, HUD, seat, driving. It follows the driver by default, the way
 * BMW, Porsche, Polestar and Tesla profiles work; a change made with BYD's own buttons is kept
 * for whoever is driving too (NagService.readForDriver). "Shared by both" is the one way out:
 * shared things stay as they are when you switch driver.
 *
 * Layout: who at the top (tabs flip between the drivers without switching who's driving), a
 * list of things with their values on the left, the chosen thing's control on the right.
 * English only while it's a test build.
 */
public class DriverActivity extends Activity {
    private static final int BG = MainActivity.BG, CARD = MainActivity.CARD, RAISED = MainActivity.RAISED,
            LINE = MainActivity.LINE, TEXT = MainActivity.TEXT, SUB = MainActivity.SUB, DIM = MainActivity.DIM,
            WARN = MainActivity.WARN;
    private static final String LIGHTS = "lights", TEMP = "temp", HUD = "hud", SEAT = "seat", DRIVE = "drive",
            APPS = "apps", SHARED = "shared";
    private static final String[] FEEL_KEYS = {NagService.KEY_DRIVE_MODE, NagService.KEY_REGEN,
            NagService.KEY_STEER_FEEL, NagService.KEY_BRAKE_FEEL};
    private static final String[] FEEL_NAMES = {"Drive mode", "Regen", "Steering", "Brakes"};

    private int view, sel;
    private String selKey = LIGHTS;
    private boolean portrait;
    private NagService.CarNow now;
    /** Changed with the car's own buttons, noticed when the page opened: driver -> things. */
    private final java.util.Set<String> picked = new java.util.HashSet<>();
    private String seatNote;

    private LinearLayout tabs, list, pane;
    private TextView liveText;
    private View liveDot;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Lang.apply(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        view = Drivers.current(this);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        portrait = m.heightPixels > m.widthPixels;
        setContentView(build());
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NagService.readForDriver(this, got -> {
            if (isFinishing()) return;
            now = got;
            if (got != null) {
                if (got.lightsChanged) picked.add(LIGHTS);
                if (got.tempChanged) picked.add(TEMP);
                if (got.hudChanged) picked.add(HUD);
            }
            render();
        });
    }

    // ---- Values

    private boolean live() {
        return view == Drivers.current(this);
    }

    private boolean shared(String what) {
        if (LIGHTS.equals(what)) return !Drivers.ambientSync(this);
        if (TEMP.equals(what)) return !Drivers.tempSync(this);
        if (HUD.equals(what)) return !Drivers.hudSync(this);
        return false;
    }

    /** The car's own number for the light colour this driver has (1-127), or 0. */
    private int colour() {
        if ((live() || shared(LIGHTS)) && now != null && now.colour > 0) return now.colour;
        int c = Drivers.ambientColour(this, view);
        return c > 0 ? c : DriverKeys.ialForIndex(Drivers.colourIndex(this, view));
    }

    private int bright() {
        if ((live() || shared(LIGHTS)) && now != null && DriverKeys.ambientBrightOk(now.bright)) return now.bright;
        return Drivers.ambientBright(this, view);
    }

    private int temp() {
        if ((live() || shared(TEMP)) && now != null && DriverKeys.tempOk(now.temp)) return now.temp;
        return Drivers.temp(this, view);
    }

    private int[] hud() {
        if ((live() || shared(HUD)) && now != null && now.hud != null && DriverKeys.hudOk(now.hud[0], now.hud[1])) return now.hud;
        return Drivers.hud(this, view);
    }

    private static int known(int ial) {
        for (int i = 0; i < DriverKeys.IAL_COLOURS.length; i++) if (DriverKeys.IAL_COLOURS[i] == ial) return i;
        return -1;
    }

    private static String feelWord(String key, int i) {
        if (NagService.KEY_DRIVE_MODE.equals(key)) return DriverKeys.driveWord(i);
        if (NagService.KEY_REGEN.equals(key)) return DriverKeys.regenWord(i);
        if (NagService.KEY_STEER_FEEL.equals(key)) return DriverKeys.steerWord(i);
        return DriverKeys.brakeWord(i);
    }

    private String summary(String k) {
        if (shared(k)) return "Shared by both";
        switch (k) {
            case LIGHTS: {
                int c = colour(), b = bright(), i = known(c);
                return (i >= 0 ? DriverKeys.colourName(i) : "Car colour " + c) + (b > 0 ? "  ·  " + b + " of 6" : "");
            }
            case TEMP: {
                int t = temp();
                return t > 0 ? t + "°" : "Not kept yet";
            }
            case HUD: {
                int[] h = hud();
                return h == null ? "Not kept yet" : "Height " + signed(h[0] - 11) + "  ·  brightness " + h[1];
            }
            case SEAT:
                return Drivers.seatSaved(this, view) ? "Saved" : "Not saved yet";
            case DRIVE: {
                int m = Drivers.drivePick(this, view, NagService.KEY_DRIVE_MODE), r = Drivers.drivePick(this, view, NagService.KEY_REGEN);
                if (m == DriverKeys.LEAVE && r == DriverKeys.LEAVE) return "Left to the car";
                return (m == DriverKeys.LEAVE ? "Car's mode" : feelWord(NagService.KEY_DRIVE_MODE, m))
                        + "  ·  " + (r == DriverKeys.LEAVE ? "car's regen" : feelWord(NagService.KEY_REGEN, r).toLowerCase() + " regen");
            }
            case APPS:
                return "Nags, start-up apps, seat heat";
            default: {
                int n = 0;
                for (String s : new String[]{LIGHTS, TEMP, HUD}) if (shared(s)) n++;
                return n == 0 ? "Nothing shared" : n + " shared";
            }
        }
    }

    private static String signed(int v) {
        return v > 0 ? "+" + v : String.valueOf(v);
    }

    // ---- Building

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), 0, dp(24), 0);
        Icon back = new Icon(this, Icon.BACK, TEXT);
        back.setContentDescription("Back");
        back.setBackground(ripple(14));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(56), dp(56)));
        tabs = new LinearLayout(this);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = dp(12);
        top.addView(tabs, tp);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        liveDot = new View(this);
        top.addView(liveDot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        liveText = text("", 17, SUB);
        liveText.setPadding(dp(10), 0, 0, 0);
        liveText.setSingleLine(true);
        top.addView(liveText);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(80)));

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        list = new LinearLayout(this);
        list.setOrientation(portrait ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (portrait) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            list.setPadding(dp(16), dp(4), dp(16), dp(12));
            hs.addView(list);
            main.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        } else {
            ScrollView ls = new ScrollView(this);
            ls.setVerticalScrollBarEnabled(false);
            list.setPadding(dp(20), dp(4), dp(14), dp(20));
            ls.addView(list);
            main.addView(ls, new LinearLayout.LayoutParams(dp(420), -1));
        }
        ScrollView ps = new ScrollView(this);
        ps.setBackground(MainActivity.round(CARD, dp(22)));
        ps.setClipToOutline(true);
        pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setPadding(dp(36), dp(30), dp(36), dp(30));
        ps.addView(pane, new ViewGroup.LayoutParams(-1, -2));
        LinearLayout.LayoutParams pp = portrait ? new LinearLayout.LayoutParams(-1, 0, 1f) : new LinearLayout.LayoutParams(0, -1, 1f);
        pp.setMargins(portrait ? dp(16) : dp(6), dp(4), dp(portrait ? 16 : 20), dp(portrait ? 16 : 20));
        main.addView(ps, pp);
        root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private void render() {
        final int cur = Drivers.current(this);
        final int me = Drivers.colour(this, view);
        // who
        tabs.removeAllViews();
        for (int n = 1; n <= Drivers.count(this); n++) {
            final int nn = n;
            LinearLayout t = new LinearLayout(this);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(6), 0, dp(18), 0);
            boolean on = n == view;
            t.setBackground(on ? MainActivity.round(CARD, dp(28)) : ripple(28));
            TextView av = text(Drivers.initials(this, n), 16, 0xFFFFFFFF);
            av.setGravity(Gravity.CENTER);
            av.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Drivers.colour(this, n));
            av.setBackground(g);
            av.setAlpha(on ? 1f : 0.55f);
            t.addView(av, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView name = text(Drivers.name(this, n), 22, on ? TEXT : SUB);
            if (on) name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            name.setPadding(dp(12), 0, 0, 0);
            t.addView(name);
            t.setClickable(true);
            t.setContentDescription(Drivers.name(this, n) + (on ? ", shown" : ""));
            t.setOnClickListener(v -> {
                view = nn;
                seatNote = null;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(56));
            if (n > 1) lp.leftMargin = dp(4);
            tabs.addView(t, lp);
        }
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(live() ? me : DIM);
        liveDot.setBackground(dot);
        liveText.setTextColor(live() ? TEXT : SUB);
        liveText.setText(live() ? Drivers.name(this, view) + " is driving" : "Comes back when " + Drivers.name(this, view) + " drives");

        // list
        list.removeAllViews();
        String[][] items = {{LIGHTS, "Lights"}, {TEMP, "Temperature"}, {HUD, "Head-up display"}, {SEAT, "Seat"},
                {DRIVE, "Driving"}, {APPS, "Nags and start-up"}};
        for (String[] it : items) list.addView(item(it[0], it[1], false), itemLp());
        if (!portrait) {
            View sep = new View(this);
            sep.setBackgroundColor(LINE);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
            sl.setMargins(dp(16), dp(6), dp(16), dp(6));
            list.addView(sep, sl);
        }
        list.addView(item(SHARED, "Shared by both", true), itemLp());

        // pane
        pane.removeAllViews();
        switch (selKey) {
            case LIGHTS: lightsPane(); break;
            case TEMP: tempPane(); break;
            case HUD: hudPane(); break;
            case SEAT: seatPane(); break;
            case DRIVE: drivePane(); break;
            case APPS: appsPane(); break;
            default: sharedPane();
        }
    }

    private LinearLayout.LayoutParams itemLp() {
        LinearLayout.LayoutParams lp = portrait ? new LinearLayout.LayoutParams(-2, dp(64)) : new LinearLayout.LayoutParams(-1, -2);
        if (portrait) lp.rightMargin = dp(6);
        else lp.topMargin = dp(2);
        return lp;
    }

    private View item(final String key, String name, boolean quiet) {
        boolean on = key.equals(selKey);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(64));
        r.setPadding(dp(portrait ? 8 : 16), dp(8), dp(16), dp(8));
        r.setBackground(on ? MainActivity.round(CARD, dp(16)) : ripple(16));
        android.widget.FrameLayout ic = new android.widget.FrameLayout(this);
        ic.setBackground(MainActivity.round(on ? RAISED : CARD, dp(13)));
        Icon i = new Icon(this, iconFor(key), on ? TEXT : SUB);
        ic.addView(i, new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (picked.contains(key) && live()) {
            View badge = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(WARN);
            badge.setBackground(g);
            android.widget.FrameLayout.LayoutParams bl = new android.widget.FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP | Gravity.END);
            ic.addView(badge, bl);
        }
        r.addView(ic, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(16), 0, 0, 0);
        TextView n = text(name, 19, quiet && !on ? SUB : TEXT);
        if (!quiet) n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.addView(n);
        if (!portrait) {
            TextView v = text(summary(key), 16, SUB);
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(v);
        }
        r.addView(words, portrait ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1f));
        r.setClickable(true);
        r.setContentDescription(name + ", " + summary(key));
        r.setOnClickListener(x -> {
            selKey = key;
            render();
        });
        return r;
    }

    private static int iconFor(String k) {
        switch (k) {
            case LIGHTS: return Icon.LIGHTS;
            case TEMP: return Icon.TEMP;
            case HUD: return Icon.HUD;
            case SEAT: return Icon.SEAT;
            case DRIVE: return Icon.DRIVE;
            case APPS: return Icon.APPS;
            default: return Icon.SHARED;
        }
    }

    // ---- Panes

    private void title(String t) {
        TextView h = text(t, 30, TEXT);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pane.addView(h);
    }

    private void say(String s, boolean warn) {
        TextView t = text(s, 17, warn ? WARN : SUB);
        t.setPadding(0, dp(6), 0, 0);
        pane.addView(t);
    }

    /** What a change does, under the title. */
    private void when(String key) {
        String name = Drivers.name(this, view);
        if (picked.contains(key) && live()) {
            say("Changed with the car's own buttons. Kept as " + name + "'s.", true);
        } else if (shared(key)) {
            say("Shared by both: changes go to the car and stay when you switch driver.", false);
        } else {
            say(live() ? "Changes in the car as you tap." : "Set it now: it's there next time " + name + " drives.", false);
        }
    }

    private void label(String s, int top) {
        TextView t = text(s, 17, SUB);
        t.setPadding(0, dp(top), 0, dp(12));
        pane.addView(t);
    }

    private void lightsPane() {
        title("Lights");
        when(LIGHTS);
        final int col = colour(), br = bright();
        final int ki = known(col);
        Glow glow = new Glow(this, ki >= 0 ? DriverKeys.COLOURS[ki] : 0xFFB8BCC4, br > 0 ? br : 3);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, dp(72));
        gl.topMargin = dp(22);
        pane.addView(glow, gl);
        label("Colour", 28);
        LinearLayout sw = new LinearLayout(this);
        for (int i = 0; i < DriverKeys.IAL_COLOURS.length; i++) {
            final int raw = DriverKeys.IAL_COLOURS[i];
            sw.addView(swatch(DriverKeys.COLOURS[i], raw == col, DriverKeys.colourName(i), () -> {
                NagService.driverLights(this, view, raw, 0);
                if (now != null && (live() || shared(LIGHTS))) now.colour = raw;
                picked.remove(LIGHTS);
                render();
            }), swLp(i));
        }
        if (ki < 0) {
            // a colour picked in BYD's own menu that the app can't name yet: shown as is
            sw.addView(swatch(0xFF8A8F98, true, "Colour set in the car, number " + col, null), swLp(1));
        }
        pane.addView(sw);
        if (ki < 0) say("Picked in the car's own menu. The app knows 4 of the car's colours so far.", false);
        label("Brightness", 28);
        String[] lv = {"1", "2", "3", "4", "5", "6"};
        pane.addView(seg(lv, br - 1, i -> {
            NagService.driverLights(this, view, 0, i + 1);
            if (now != null && (live() || shared(LIGHTS))) now.bright = i + 1;
            picked.remove(LIGHTS);
            render();
        }));
    }

    private LinearLayout.LayoutParams swLp(int i) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
        if (i > 0) lp.leftMargin = dp(16);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        return lp;
    }

    private View swatch(int color, boolean chosen, String name, final Runnable tap) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (chosen) g.setStroke(dp(4), TEXT);
        v.setBackground(g);
        v.setContentDescription(name + (chosen ? ", chosen" : ""));
        if (tap != null) {
            v.setClickable(true);
            v.setOnClickListener(x -> tap.run());
        }
        return v;
    }

    private void tempPane() {
        title("Temperature");
        when(TEMP);
        final int t = temp();
        pane.addView(stepper(t > 0 ? t + "°" : "–", 96, t > 0 && t <= DriverKeys.TEMP_MIN, t >= DriverKeys.TEMP_MAX, d -> {
            int base = t > 0 ? t : 22;
            int v = Math.max(DriverKeys.TEMP_MIN, Math.min(DriverKeys.TEMP_MAX, t > 0 ? base + d : base));
            NagService.driverTemp(this, view, v);
            if (now != null && (live() || shared(TEMP))) now.temp = v;
            picked.remove(TEMP);
            render();
        }, "Cooler", "Warmer"), topLp(26));
        TextView h = text("Driver's side. It goes in while the A/C is on; it never switches the A/C on.", 15.5f, SUB);
        h.setPadding(0, dp(18), 0, 0);
        pane.addView(h);
    }

    private void hudPane() {
        title("Head-up display");
        when(HUD);
        final int[] h = hud();
        LinearLayout pair = new LinearLayout(this);
        pair.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int k = 0; k < 2; k++) {
            final int which = k;
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView l = text(k == 0 ? "Height" : "Brightness", 17, SUB);
            l.setPadding(0, 0, 0, dp(10));
            col.addView(l);
            int max = k == 0 ? DriverKeys.HUD_HEIGHT_MAX : DriverKeys.HUD_BRIGHT_MAX;
            String shown = h == null ? "–" : k == 0 ? signed(h[0] - 11) : String.valueOf(h[1]);
            col.addView(stepper(shown, 64, h != null && h[k] <= 1, h != null && h[k] >= max, d -> {
                int[] v = h == null ? new int[]{11, 6} : h.clone();
                v[which] = Math.max(1, Math.min(which == 0 ? DriverKeys.HUD_HEIGHT_MAX : DriverKeys.HUD_BRIGHT_MAX, v[which] + (h == null ? 0 : d)));
                NagService.driverHud(this, view, v[0], v[1]);
                if (now != null && (live() || shared(HUD))) now.hud = v;
                picked.remove(HUD);
                render();
            }, k == 0 ? "Lower" : "Dimmer", k == 0 ? "Higher" : "Brighter"));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            if (k == 1) {
                if (portrait) cl.topMargin = dp(24);
                else cl.leftMargin = dp(44);
            }
            pair.addView(col, cl);
        }
        pane.addView(pair, topLp(28));
        TextView n = text("The same numbers as BYD's own HUD settings. It moves while the car is standing still.", 15.5f, SUB);
        n.setPadding(0, dp(18), 0, 0);
        pane.addView(n);
    }

    private void seatPane() {
        title("Seat");
        final String name = Drivers.name(this, view);
        boolean saved = Drivers.seatSaved(this, view);
        say(seatNote != null ? seatNote
                : saved ? "Moves to " + name + "'s position when you switch to " + name + "."
                : "Not saved yet. Set the seat " + (live() ? "your" : "their") + " way, then save it.", false);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Icon seat = new Icon(this, Icon.SEAT, Drivers.colour(this, view));
        seat.stroke = 1.3f;
        row.addView(seat, new LinearLayout.LayoutParams(dp(110), dp(110)));
        if (live()) {
            TextView btn = button(saved ? "Save where it is now" : "Save seat", !saved);
            final int n = view;
            btn.setOnClickListener(v -> NagService.saveSeat(n, result -> {
                seatNote = result == NagService.MOVE_SENT ? "Saved as " + name + "'s position."
                        : result == NagService.MOVE_NOT_PARKED ? "Put the car in Park first, then save."
                        : "The car didn't answer. Try again in a moment.";
                render();
            }));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, dp(60));
            bl.leftMargin = dp(26);
            row.addView(btn, bl);
        } else {
            TextView t = text(name + " saves it from the driver's seat, next time they drive.", 15.5f, SUB);
            t.setPadding(dp(26), 0, 0, 0);
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        pane.addView(row, topLp(28));
    }

    private void drivePane() {
        title("Driving");
        say("Set at every start in Park, and when you switch to " + Drivers.name(this, view)
                + ". If you're moving, it waits for the next Park.", false);
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        for (int k = 0; k < FEEL_KEYS.length; k++) {
            final String key = FEEL_KEYS[k];
            int count = DriverKeys.pickCount(key), pick = Drivers.drivePick(this, view, key);
            String[] words = new String[count - 1];
            for (int i = 1; i < count; i++) words[i - 1] = feelWord(key, i);
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, dp(10), 0, dp(10));
            TextView l = text(FEEL_NAMES[k], 20, TEXT);
            r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
            r.addView(seg(words, pick - 1, i -> {
                if (Drivers.setDrivePick(this, view, key, i + 1)) NagService.drivePicksSaved();
                render();
            }));
            block.addView(r);
            if (k < FEEL_KEYS.length - 1) {
                View line = new View(this);
                line.setBackgroundColor(LINE);
                block.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
            }
        }
        pane.addView(block, topLp(18));
        boolean any = false;
        for (String k : FEEL_KEYS) if (Drivers.drivePick(this, view, k) == DriverKeys.LEAVE) any = true;
        if (any) {
            TextView h = text("Nothing chosen on a row: the car keeps whatever it's in.", 15.5f, SUB);
            h.setPadding(0, dp(12), 0, 0);
            pane.addView(h);
        }
    }

    private void appsPane() {
        title("Nags and start-up");
        final String name = Drivers.name(this, view);
        say(live() ? "Also " + name + "'s. Each is set on its own page." : "Also " + name + "'s. Switch to " + name + " to change these.", false);
        String[][] rows = {{"Nags", "Kept off, and the quick button"}, {"Start-up", "Apps, seat heat, sunshade"}};
        final int[] tabsTo = {MainActivity.TAB_NAGS, MainActivity.TAB_START};
        for (int i = 0; i < rows.length; i++) {
            final int tab = tabsTo[i];
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(18), dp(14), dp(14), dp(14));
            r.setBackground(MainActivity.round(BG, dp(14)));
            LinearLayout w = new LinearLayout(this);
            w.setOrientation(LinearLayout.VERTICAL);
            TextView t = text(rows[i][0], 18, TEXT);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            w.addView(t);
            w.addView(text(rows[i][1], 15, SUB));
            r.addView(w, new LinearLayout.LayoutParams(0, -2, 1f));
            if (live()) {
                r.addView(new Icon(this, Icon.CHEV, DIM), new LinearLayout.LayoutParams(dp(28), dp(28)));
                r.setClickable(true);
                r.setOnClickListener(v -> {
                    startActivity(new Intent(this, MainActivity.class).putExtra("tab", tab)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    finish();
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(i == 0 ? 24 : 10);
            pane.addView(r, lp);
        }
    }

    private void sharedPane() {
        title("Shared by both");
        String a = Drivers.name(this, 1), b = Drivers.count(this) == 2 ? Drivers.name(this, 2) : "the other driver";
        say("Normally " + a + " and " + b + " each have their own: switch driver and the car changes to theirs.", false);
        say("Turn one on here to share it instead. Then switching driver leaves it exactly as it is, whoever set it last.", false);
        String[][] rows = {{LIGHTS, "Lights"}, {TEMP, "Temperature"}, {HUD, "Head-up display"}};
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < rows.length; i++) {
            final String key = rows[i][0];
            final boolean on = shared(key);
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(dp(72));
            LinearLayout w = new LinearLayout(this);
            w.setOrientation(LinearLayout.VERTICAL);
            w.addView(text(rows[i][1], 19, TEXT));
            w.addView(text(on ? "Shared: stays as it is when you switch" : "Each has their own", 15, on ? MainActivity.ACCENT_TEXT : SUB));
            r.addView(w, new LinearLayout.LayoutParams(0, -2, 1f));
            final Toggle tg = new Toggle(this);
            tg.setLabel(rows[i][1] + " shared by both");
            tg.setOn(on, false);
            tg.setOnChange(v -> {
                NagService.setShared(this, key, v);
                render();
            });
            r.addView(tg, new LinearLayout.LayoutParams(dp(MainActivity.SWITCH_W), dp(MainActivity.SWITCH_H)));
            r.setClickable(true);
            r.setOnClickListener(v -> tg.flip());
            block.addView(r);
            if (i < rows.length - 1) {
                View line = new View(this);
                line.setBackgroundColor(LINE);
                block.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
            }
        }
        pane.addView(block, topLp(18));
    }

    // ---- Controls

    interface Pick {
        void picked(int i);
    }

    /** A row of choices; chosen = -1 for none. */
    private View seg(String[] opts, int chosen, final Pick p) {
        LinearLayout s = new LinearLayout(this);
        s.setBackground(MainActivity.round(BG, dp(14)));
        s.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < opts.length; i++) {
            final int ii = i;
            TextView b = text(opts[i], 19, i == chosen ? TEXT : SUB);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setMinWidth(dp(68));
            b.setPadding(dp(18), 0, dp(18), 0);
            if (i == chosen) {
                b.setBackground(MainActivity.round(RAISED, dp(11)));
                b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            } else {
                b.setBackground(ripple(11));
            }
            b.setContentDescription(opts[i] + (i == chosen ? ", chosen" : ""));
            b.setClickable(true);
            b.setOnClickListener(v -> p.picked(ii));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(56));
            if (i > 0) lp.leftMargin = dp(2);
            s.addView(b, lp);
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.addView(s, new LinearLayout.LayoutParams(-2, -2));
        return wrap;
    }

    private View stepper(String value, float sp, boolean minDone, boolean maxDone, final Pick step, String less, String more) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int size = dp(sp > 80 ? 76 : 64);
        r.addView(round(Icon.MINUS, less, !minDone, () -> step.picked(-1)), new LinearLayout.LayoutParams(size, size));
        TextView v = text(value, sp, TEXT);
        v.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        v.setGravity(Gravity.CENTER);
        v.setFontFeatureSettings("tnum");
        v.setIncludeFontPadding(false);
        r.addView(v, new LinearLayout.LayoutParams(dp(sp > 80 ? 200 : 110), -2));
        r.addView(round(Icon.PLUS, more, !maxDone, () -> step.picked(1)), new LinearLayout.LayoutParams(size, size));
        return r;
    }

    private View round(int kind, String name, boolean enabled, final Runnable tap) {
        Icon i = new Icon(this, kind, TEXT);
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

    private TextView button(String s, boolean primary) {
        TextView b = text(s, 19, primary ? 0xFF1A0D04 : TEXT);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(26), 0, dp(26), 0);
        b.setBackground(MainActivity.round(primary ? MainActivity.ACCENT : RAISED, dp(14)));
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams topLp(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        return lp;
    }

    private android.graphics.drawable.Drawable ripple(int radius) {
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(RAISED), null,
                MainActivity.round(0xFFFFFFFF, dp(radius)));
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---- Drawn pieces (no icon font on the car)

    /** The cabin light strip, in the chosen colour and brightness. */
    static final class Glow extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color, bright;

        Glow(Context c, int color, int bright) {
            super(c);
            this.color = color;
            this.bright = bright;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            setContentDescription("Light colour preview");
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF0D0E10);
            c.drawRoundRect(new RectF(0, 0, w, h), 16 * d, 16 * d, p);
            p.setColor(color);
            p.setAlpha(Math.round(255 * (0.3f + bright * 0.115f)));
            p.setMaskFilter(new android.graphics.BlurMaskFilter((3 + bright * 3) * d, android.graphics.BlurMaskFilter.Blur.NORMAL));
            c.drawRoundRect(new RectF(w * 0.08f, h / 2 - 3 * d, w * 0.92f, h / 2 + 3 * d), 3 * d, 3 * d, p);
            p.setMaskFilter(null);
            p.setAlpha(255);
            c.drawRoundRect(new RectF(w * 0.08f, h / 2 - 2 * d, w * 0.92f, h / 2 + 2 * d), 2 * d, 2 * d, p);
        }
    }

    /** Line icons drawn on a 24-unit grid, one stroke weight. */
    static final class Icon extends View {
        static final int BACK = 0, LIGHTS = 1, TEMP = 2, HUD = 3, SEAT = 4, DRIVE = 5, APPS = 6, SHARED = 7,
                MINUS = 8, PLUS = 9, CHEV = 10;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float stroke = 1.9f;

        Icon(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float side = Math.min(getWidth(), getHeight());
            float box = kind == SEAT ? side : Math.min(side, 26 * getResources().getDisplayMetrics().density);
            float u = box / 24f;
            c.save();
            c.translate((getWidth() - box) / 2f, (getHeight() - box) / 2f);
            c.scale(u, u);
            p.setStrokeWidth(stroke);
            Path q = new Path();
            switch (kind) {
                case BACK: q.moveTo(15, 5); q.lineTo(8, 12); q.lineTo(15, 19); break;
                case CHEV: q.moveTo(9, 5); q.lineTo(16, 12); q.lineTo(9, 19); break;
                case MINUS: q.moveTo(7, 12); q.lineTo(17, 12); break;
                case PLUS: q.moveTo(7, 12); q.lineTo(17, 12); q.moveTo(12, 7); q.lineTo(12, 17); break;
                case LIGHTS:
                    q.moveTo(3, 15); q.cubicTo(6, 12, 9, 12, 12, 15); q.cubicTo(15, 18, 18, 18, 21, 15);
                    q.moveTo(3, 9.5f); q.cubicTo(6, 6.5f, 9, 6.5f, 12, 9.5f); q.cubicTo(15, 12.5f, 18, 12.5f, 21, 9.5f);
                    break;
                case TEMP:
                    q.addRoundRect(new RectF(10, 3, 14, 15), 2, 2, Path.Direction.CW);
                    c.drawPath(q, p);
                    q = new Path();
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
                case APPS:
                    q.addRoundRect(new RectF(4, 4, 11, 11), 1.6f, 1.6f, Path.Direction.CW);
                    q.addRoundRect(new RectF(13, 4, 20, 11), 1.6f, 1.6f, Path.Direction.CW);
                    q.addRoundRect(new RectF(4, 13, 11, 20), 1.6f, 1.6f, Path.Direction.CW);
                    q.addRoundRect(new RectF(13, 13, 20, 20), 1.6f, 1.6f, Path.Direction.CW);
                    break;
                default: // SHARED: two people
                    q.addCircle(8, 9, 3, Path.Direction.CW);
                    q.addCircle(16, 9, 3, Path.Direction.CW);
                    q.moveTo(3, 19); q.cubicTo(3.6f, 16, 5.6f, 14.5f, 8, 14.5f); q.cubicTo(10.4f, 14.5f, 12.4f, 16, 13, 19);
                    q.moveTo(11, 19); q.cubicTo(11.6f, 16, 13.6f, 14.5f, 16, 14.5f); q.cubicTo(18.4f, 14.5f, 20.4f, 16, 21, 19);
            }
            c.drawPath(q, p);
            c.restore();
        }
    }
}
