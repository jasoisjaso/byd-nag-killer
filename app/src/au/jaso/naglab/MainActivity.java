package au.jaso.naglab;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The app's screen on the car display (1920x1080 px at 240 dpi; 1280x604 dp once the car's own
 * bars are taken off). Landscape: a menu down the left (brand, the car, battery and range, the
 * five pages), the page on the right. Upright: brand and battery on top, icons along the bottom.
 * Pages: Nags (headline, the quick button's row, one row per nag: what the car says now and the
 * Keep off switch), Start-up (seats and open at start), Trips, Charging, Health.
 * Colour: white = on or chosen; orange = needs attention (a nag you keep off is back on);
 * amber = can't read; grey = as the car has it. See DESIGN.md (private).
 * adb: am start -n au.jaso.naglab/.MainActivity --ez enable true|false, --ei tab 0..4
 */
public class MainActivity extends Activity {
    // Palette: graphite + the icon's orange (#e2620e). Contrast against CARD in brackets.
    static final int BG = 0xFF121315, CARD = 0xFF1E1F22, LINE = 0xFF2A2B2F, RAISED = 0xFF2E2F33;
    static final int TEXT = 0xFFF4F5F7;       // body text (15.6:1)
    static final int SUB = 0xFF9BA0A8;        // secondary text (6.5:1)
    static final int DIM = 0xFF6B7078;        // UI only, never text: off track, outlines (3.4:1)
    static final int ACCENT = 0xFFE2620E;     // icon orange: fills (4.9:1), dark text on it 5.4:1
    static final int ACCENT_TEXT = 0xFFF2894A; // orange text on dark (6.9:1); also the pressed fill
    static final int ACCENT_DEEP = 0xFF3A2414; // tint behind orange text (5.9:1 with ACCENT_TEXT)
    static final int GREEN = 0xFF05D77C;      // healthy, or energy going into the battery now (9.6:1)
    static final int WARN = 0xFFF2B65A;       // needs attention (9.4:1), always with a word or "!"

    /** "Connecting" / "..." give up after this and say so (unsupported car, service missing). */
    private static final long CONNECT_TIMEOUT_MS = 20_000;
    private static final long FADE_MS = 150;
    private static final String REPO = "github.com/jasoisjaso/byd-nag-killer";
    static final String TIP_CARD_URL = "donate.stripe.com/cNi6oG77G9S62m02sq4AU01";
    static final String TIP_PAYPAL_URL = "paypal.me/jaso1990";

    final Handler ui = new Handler(Looper.getMainLooper());
    private TextView headline, subline, killBtn;
    /** "Can't reach the car" is showing: the line under it opens a car report. */
    private boolean unreachable;
    private String headlineWant, sublineWant;
    private final Map<String, Toggle> toggles = new HashMap<>();
    private final Map<String, TextView> states = new HashMap<>(), subs = new HashMap<>();
    /** The nags kept off that the car has switched back on (what "Switch off now" acts on). */
    private final List<String> backOn = new ArrayList<>();
    private TextView quickSub, helperLine, tipLine;
    /** Shout me a coffee, taken off the menu by the owner ("Already shouted? Hide this", #64).
     *  On trust: nothing is checked and nothing is sent. About keeps a quiet thank-you row. */
    static final String KEY_TIP_HIDDEN = "tip_hidden";

    static boolean tipHidden(android.content.Context c) {
        return c.getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getBoolean(KEY_TIP_HIDDEN, false);
    }
    private TextView menuPct, menuRange, menuReal;
    private BatteryViews.Bar menuBar;
    private String helperMsg;
    private boolean autoTried;
    /** Wall time of the last "Switch off now" tap; "Switching off..." until a newer report lands. */
    private long killSentWall;
    private static final long KILL_TIMEOUT_MS = 10_000;
    /** When the screen last started waiting for the car (0 = not waiting). */
    private long connectingSince;
    private long resumedWall;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render();
            ui.postDelayed(this, working() ? 250 : 1000);
        }
    };

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** Pressed state for a filled button, plus a dimmer look when disabled. */
    StateListDrawable buttonBg(int normal, int pressed, int disabled, float radius, int stroke) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable d = round(disabled, radius);
        GradientDrawable p = round(pressed, radius);
        GradientDrawable n = round(normal, radius);
        if (stroke != 0) {
            p.setStroke(dp(2), stroke);
            n.setStroke(dp(2), stroke);
        }
        s.addState(new int[]{-android.R.attr.state_enabled}, d);
        s.addState(new int[]{android.R.attr.state_pressed}, p);
        s.addState(new int[]{}, n);
        return s;
    }

    RippleDrawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null,
                new ColorDrawable(0xFFFFFFFF));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        NagService.installCrashHook(this);
        Lang.apply(this);   // the words, in the car's language or the one picked in About
        NagService.loadDmsMode(this);
        NagService.loadLaneMode(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        // The car's screen turns. Upright it is about 720 dp wide: the menu becomes a row of
        // icons along the bottom and pages stack; the activity is rebuilt on every turn, so this
        // is decided here once.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        portrait = dm.heightPixels > dm.widthPixels;

        nagsView = buildNags();
        startup = new StartupScreen(this);
        startView = startup.view();
        trips = new TripsScreen(this);
        battery = new BatteryScreen(this);
        FrameLayout content = new FrameLayout(this);
        content.addView(nagsView, new FrameLayout.LayoutParams(-1, -1));
        content.addView(startView, new FrameLayout.LayoutParams(-1, -1));
        content.addView(trips.view(), new FrameLayout.LayoutParams(-1, -1));
        content.addView(battery.view(), new FrameLayout.LayoutParams(-1, -1));
        content.addView(battery.healthView(), new FrameLayout.LayoutParams(-1, -1));

        LinearLayout outer = new LinearLayout(this);
        outer.setBackgroundColor(BG);
        if (portrait) {
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.addView(buildTopBar(), new LinearLayout.LayoutParams(-1, dp(68)));
            content.setPadding(dp(24), dp(8), dp(24), dp(8));
            outer.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
            outer.addView(buildBottomBar(), new LinearLayout.LayoutParams(-1, dp(80)));
        } else {
            outer.setOrientation(LinearLayout.HORIZONTAL);
            // The menu sits on the driver's side (owner, 25 Dec: on a right-hand drive car the
            // left was too far to reach): right on right-hand drive, left on left-hand drive,
            // decided the way the Live page places its settings button (LiveActivity.sideLeft,
            // whose "Driver sits on the left" switch wins).
            menuRight = !LiveActivity.sideLeft(this);
            View menu = buildMenu();
            if (menuRight) {
                content.setPadding(dp(43), dp(24), dp(37), dp(8));
                outer.addView(content, new LinearLayout.LayoutParams(0, -1, 1f));
                outer.addView(menu, new LinearLayout.LayoutParams(dp(MENU_W), -1));
            } else {
                content.setPadding(dp(37), dp(24), dp(43), dp(8));
                outer.addView(menu, new LinearLayout.LayoutParams(dp(MENU_W), -1));
                outer.addView(content, new LinearLayout.LayoutParams(0, -1, 1f));
            }
        }
        setContentView(outer);
        showTab(getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getInt(KEY_TAB, TAB_NAGS));
        boolean fromNotif = getIntent() != null && getIntent().getBooleanExtra(Updater.EXTRA_UPDATE_PROMPT, false);
        handle(getIntent());
        if (!fromNotif) checkUpdateOnStart();
    }

    // ---- The menu: Nags, Start-up, Trips, Charging, Health. Down the left with the car and the
    // battery over it; upright, a row of icons along the bottom. The numbers are what
    // "am start --ei tab N" and the saved tab use, so Start-up (added later) is 4.
    static final String KEY_TAB = "tab";
    static final int TAB_NAGS = 0, TAB_TRIPS = 1, TAB_BATTERY = 2, TAB_HEALTH = 3, TAB_START = 4;
    private static final int[] MENU = {TAB_NAGS, TAB_START, TAB_TRIPS, TAB_BATTERY, TAB_HEALTH};
    /** The menu's names, looked up when drawn (the words follow the language picked). */
    private static String menuName(int i) {
        return new String[]{Words.t("main_tab_nags"), Words.t("main_tab_startup"), Words.t("main_tab_trips"),
                Words.t("main_tab_charging"), Words.t("main_tab_health")}[i];
    }
    private static final int[] MENU_GLYPHS = {Glyph.NAGS, Glyph.START, Glyph.TRIPS, Glyph.CHARGING, Glyph.HEALTH};
    private static final int MENU_W = 252;
    private BatteryScreen battery;
    private TripsScreen trips;
    private StartupScreen startup;
    private View nagsView, startView;
    private final LinearLayout[] entries = new LinearLayout[MENU.length];
    private final Glyph[] glyphs = new Glyph[MENU.length];
    private final TextView[] entryNames = new TextView[MENU.length];
    private int tab = TAB_NAGS;
    /** The screen is upright (taller than wide). */
    boolean portrait;
    /** Landscape: the menu is on the right (right-hand drive). */
    boolean menuRight;

    /** Two columns side by side, or, upright, one over the other in a page that scrolls. */
    View twoPane(View left, float lw, View right, float rw) {
        LinearLayout row = new LinearLayout(this);
        if (!portrait) {
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(left, new LinearLayout.LayoutParams(0, -1, lw));
            row.addView(new View(this), new LinearLayout.LayoutParams(dp(28), 1));
            row.addView(right, new LinearLayout.LayoutParams(0, -1, rw));
            return row;
        }
        row.setOrientation(LinearLayout.VERTICAL);
        row.addView(left, new LinearLayout.LayoutParams(-1, -2));
        row.addView(new View(this), new LinearLayout.LayoutParams(1, dp(16)));
        row.addView(right, new LinearLayout.LayoutParams(-1, -2));
        return page(row);
    }

    /** A page that scrolls only if it has to (upright, or a large system font). */
    ScrollView page(View inside) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(dp(32));
        sv.setFillViewport(true);
        // don't jump down to whichever row can take focus: start at the top
        sv.setDescendantFocusability(android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        sv.setFocusableInTouchMode(true);
        sv.addView(inside, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    /** The small spaced-out label over a page's headline. */
    TextView eyebrow(String s) {
        TextView t = text(s, 14, SUB, true);
        t.setLetterSpacing(0.1f);
        return t;
    }

    /** A plain button: a rounded rectangle in the control tone. */
    TextView btn(String label, final Runnable r) {
        TextView t = text(label, 17, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), 0, dp(24), 0);
        t.setBackground(buttonBg(RAISED, LINE, RAISED, dp(8), 0));
        t.setClickable(true);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    /** Top of the menu. Two drivers: who's driving (tap = switch). One: the brand, and a small
     *  person button that leads to adding a driver. */
    private LinearLayout brand() {
        if (Drivers.two(this)) return whoPill();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(brandOnly(), new LinearLayout.LayoutParams(0, -1, 1f));
        row.addView(liveButton(), liveParams());
        row.addView(personButton(), new LinearLayout.LayoutParams(dp(36), dp(36)));
        return row;
    }

    /** The way in to the Live page (#53): a small dial beside the brand, so the menu keeps its
     *  height (a line of its own pushed About off the bottom). */
    private View liveButton() {
        View d = new LiveViews.Dial(this);
        d.setContentDescription(Words.t("live_title"));
        d.setClickable(true);
        d.setOnClickListener(v -> startActivity(new Intent(this, LiveActivity.class)));
        return d;
    }

    private LinearLayout.LayoutParams liveParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(36), dp(36));
        p.rightMargin = dp(8);
        return p;
    }

    /** A small round person mark: the way in to driver profiles with one driver. */
    private View personButton() {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(round(CARD, dp(18)));
        View head = new View(this);
        head.setBackground(round(SUB, dp(4)));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER_HORIZONTAL);
        hp.topMargin = dp(9);
        f.addView(head, hp);
        View body = new View(this);
        GradientDrawable b = new GradientDrawable();
        b.setColor(SUB);
        b.setCornerRadii(new float[]{dp(7), dp(7), dp(7), dp(7), 0, 0, 0, 0});
        body.setBackground(b);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(14), dp(7), Gravity.CENTER_HORIZONTAL);
        bp.topMargin = dp(19);
        f.addView(body, bp);
        f.setContentDescription(Words.t("main_person_spoken"));
        f.setClickable(true);
        f.setOnClickListener(v -> driverSheet());
        return f;
    }

    /** Who's driving: their badge and name, and a chevron. Tap = the switch box. */
    private LinearLayout whoPill() {
        int n = Drivers.current(this);
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(4), 0, dp(14), 0);
        pill.setBackground(buttonBg(CARD, RAISED, CARD, dp(20), 0));
        pill.addView(DriverOverlay.avatar(this, n, 15), new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView name = text(Drivers.name(this, n), 19, TEXT, true);
        name.setSingleLine(true);
        name.setPadding(dp(10), 0, 0, 0);
        pill.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView chev = text("\u2304", 18, SUB, false);
        chev.setPadding(dp(8), 0, 0, dp(6));
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        pill.addView(chev);
        pill.setClickable(true);
        pill.setContentDescription(Words.f("main_who_spoken", Drivers.name(this, n)));
        pill.setOnClickListener(v -> driverSheet());
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(pill, new LinearLayout.LayoutParams(0, dp(40), 1f));
        LinearLayout.LayoutParams lp = liveParams();
        lp.leftMargin = dp(8);
        lp.rightMargin = 0;
        wrap.addView(liveButton(), lp);
        return wrap;
    }

    /** The page label, and with two drivers whose settings these are: "NAGS · JASO'S SETTINGS". */
    View ownerEyebrow(String label) {
        if (!Drivers.two(this)) return eyebrow(label);
        int n = Drivers.current(this);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(eyebrow(label));
        TextView sep = eyebrow("  \u00B7  ");
        row.addView(sep);
        row.addView(eyebrow(Words.f("main_owner_settings", Drivers.name(this, n).toUpperCase(java.util.Locale.ROOT))));
        return row;
    }

    /** The way in to driver profiles. Two drivers: straight to the driver page (owner, 25 Dec:
     *  the Who's driving box in front of it was an extra step). One driver: their tile and Add
     *  driver. */
    void driverSheet() {
        if (Drivers.two(this)) {
            driverPage();
            return;
        }
        final Sheet sh = new Sheet(this, Words.t("main_profiles_title"));
        sh.note(Words.t("main_profiles_note"));
        final Sheet[] self = {sh};
        LinearLayout t = DriverOverlay.tiles(this, n -> self[0].dismiss(), () -> {
            self[0].dismiss();
            addDriverSheet();
        });
        t.setMinimumHeight(dp(168));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = dp(6);
        sh.body().addView(t, tp);
        sh.button(Words.t("btn_done"), true, null).show();
    }

    /** Driver set-up, from the gear on the driver page: both names, whether the cabin light /
     *  HUD / temperature are each driver's own, the Who's driving box at start, the driver
     *  button, and Remove. One box instead of Who's driving + Edit drivers + Follow the
     *  driver, which doubled up the driver page (owner, 25 Dec). Kept until Save. */
    void driverSetupSheet() {
        driverSetupSheet(null);
    }

    void driverSetupSheet(final Runnable saved) {
        if (!Drivers.two(this)) return;
        final Sheet sh = new Sheet(this, Words.t("dp_setup"));
        LinearLayout cols = new LinearLayout(this);
        LinearLayout a = new LinearLayout(this), b = new LinearLayout(this);
        a.setOrientation(LinearLayout.VERTICAL);
        b.setOrientation(LinearLayout.VERTICAL);
        final android.widget.EditText one = nameField(a, Words.t("main_position_1"), Drivers.name(this, 1));
        final android.widget.EditText two = nameField(b, Words.t("main_position_2"), Drivers.name(this, 2));
        cols.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
        bl.leftMargin = dp(28);
        cols.addView(b, bl);
        sh.body().addView(cols, new LinearLayout.LayoutParams(-1, -2));
        final boolean[] lights = {Drivers.ambientSync(this)}, hud = {Drivers.hudSync(this)}, temp = {Drivers.tempSync(this)};
        final int[] box = {Drivers.boxSecs(this)}, button = {Drivers.buttonMode(this)};
        // #38: the Who's driving box at each start, and (#66) how long it waits: one choice
        String[] secs = new String[DriverStart.BOX_SECS.length];
        for (int i = 0; i < secs.length; i++) {
            secs[i] = DriverStart.BOX_SECS[i] == 0 ? Words.t("off") : Words.f("main_secs", DriverStart.BOX_SECS[i]);
        }
        int at = 0;
        for (int i = 0; i < secs.length; i++) if (DriverStart.BOX_SECS[i] == box[0]) at = i;
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = dp(16);
        sh.body().addView(choiceRow(Words.t("main_start_box"), Words.t("main_start_box_sub"), secs, at,
                i -> box[0] = DriverStart.BOX_SECS[i]), sp);
        // the driver button: off, on the car's home screen only (like the mini window), or always
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(10);
        sh.body().addView(choiceRow(Words.t("main_driver_button"), Words.t("main_driver_button_sub"),
                new String[]{Words.t("off"), Words.t("main_button_home"), Words.t("main_button_always")}, button[0],
                i -> button[0] = i), bp);
        // Each driver's own cabin light / HUD / temperature: one row of three, lit = their own
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, -2);
        op.topMargin = dp(20);
        LinearLayout ownHead = new LinearLayout(this);
        ownHead.setOrientation(LinearLayout.VERTICAL);
        ownHead.addView(text(Words.t("dp_own"), 19, TEXT, true));
        ownHead.addView(text(Words.t("dp_own_sub"), 15, SUB, false));
        sh.body().addView(ownHead, op);
        LinearLayout own = new LinearLayout(this);
        final boolean[][] flags = {lights, hud, temp};
        final String[] names = {Words.t("dp_lights"), Words.t("dp_hud"), Words.t("dp_temp")};
        for (int i = 0; i < flags.length; i++) {
            final boolean[] f = flags[i];
            final TextView c = text(names[i], 18, TEXT, true);
            c.setGravity(Gravity.CENTER);
            c.setSingleLine(true);
            c.setPadding(dp(6), 0, dp(6), 0);   // "Affichage tête haute" upright needs the room
            c.setClickable(true);
            paintPick(c, f[0]);
            c.setOnClickListener(v -> {
                f[0] = !f[0];
                paintPick(c, f[0]);
            });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, dp(56), 1f);
            if (i > 0) cl.leftMargin = dp(10);
            own.addView(c, cl);
        }
        LinearLayout.LayoutParams owl = new LinearLayout.LayoutParams(-1, -2);
        owl.topMargin = dp(10);
        sh.body().addView(own, owl);
        final String second = Drivers.name(this, 2);
        sh.button(Words.f("main_remove_driver", second), false, () -> new Sheet(this, Words.f("main_remove_driver_title", second))
                .text(Words.f("main_remove_driver_body", second))
                .button(Words.t("btn_cancel"), false, null)
                .button(Words.t("main_remove"), true, () -> {
                    if (driverScreen != null) driverScreen.close();
                    NagService.removeSecondDriver(this);
                    ui.postDelayed(this::recreate, 150);
                }).show());
        sh.button(Words.t("btn_save"), true, () -> {
            Drivers.rename(this, 1, one.getText().toString());
            Drivers.rename(this, 2, two.getText().toString());
            if (button[0] != Drivers.buttonMode(this)) Drivers.setButtonMode(this, button[0]);
            if (box[0] != Drivers.boxSecs(this)) Drivers.setBoxSecs(this, box[0]);
            if (hud[0] != Drivers.hudSync(this)) NagService.hudFollow(this, hud[0]);
            if (temp[0] != Drivers.tempSync(this)) NagService.tempFollow(this, temp[0]);
            if (lights[0] != Drivers.ambientSync(this)) NagService.ambientFollow(this, lights[0]);
            if (saved != null) saved.run();
            else ui.postDelayed(this::recreate, 150);
        }).show();
    }

    interface Chosen {
        void chosen(int i);
    }

    /** A setting that is one of a few things: its name and a line about it, and the choices
     *  as a row with the chosen one white (beside the words sideways, under them upright). */
    private LinearLayout choiceRow(String name, String sub, String[] choices, int chosen, final Chosen picked) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(name, 19, TEXT, true));
        words.addView(text(sub, 15, SUB, false));
        row.addView(words, portrait ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout seg = new LinearLayout(this);
        final TextView[] b = new TextView[choices.length];
        for (int i = 0; i < choices.length; i++) {
            final int ii = i;
            b[i] = text(choices[i], 18, TEXT, true);
            b[i].setGravity(Gravity.CENTER);
            b[i].setSingleLine(true);
            // upright the choices share the row's width, so the words get all but a sliver of it
            // ("Nur Startbildschirm" was 5 px short with the sideways padding)
            b[i].setPadding(dp(portrait ? 6 : 14), 0, dp(portrait ? 6 : 14), 0);
            b[i].setMinWidth(dp(64));
            b[i].setClickable(true);
            paintPick(b[i], i == chosen);
            b[i].setOnClickListener(v -> {
                for (int k = 0; k < b.length; k++) paintPick(b[k], k == ii);
                picked.chosen(ii);
            });
            LinearLayout.LayoutParams lp = portrait ? new LinearLayout.LayoutParams(0, dp(52), 1f) : new LinearLayout.LayoutParams(-2, dp(52));
            if (i > 0) lp.leftMargin = dp(8);
            seg.addView(b[i], lp);
        }
        LinearLayout.LayoutParams sl = portrait ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(-2, -2);
        if (portrait) sl.topMargin = dp(8);
        else sl.leftMargin = dp(16);
        row.addView(seg, sl);
        return row;
    }

    /** A label and a name field under it. */
    private android.widget.EditText nameField(LinearLayout into, String label, String name) {
        into.addView(eyebrow(label));
        final android.widget.EditText f = new android.widget.EditText(this);
        f.setText(name);
        f.setSingleLine(true);
        f.setTextSize(22);
        f.setTextColor(TEXT);
        f.setHint(Words.t("main_name_hint"));
        f.setHintTextColor(SUB);
        f.setPadding(dp(16), 0, dp(16), 0);
        f.setBackground(round(RAISED, dp(10)));
        f.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        f.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16)});
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, dp(56));
        fl.topMargin = dp(8);
        into.addView(f, fl);
        return f;
    }

    private void addDriverSheet() {
        final Sheet sh = new Sheet(this, Words.t("main_add_driver_title"));
        sh.note(Words.t("main_add_driver_note"));
        LinearLayout cols = new LinearLayout(this);
        LinearLayout a = new LinearLayout(this), b = new LinearLayout(this);
        a.setOrientation(LinearLayout.VERTICAL);
        b.setOrientation(LinearLayout.VERTICAL);
        final android.widget.EditText you = nameField(a, Words.t("main_you"), Drivers.named(this, 1) ? Drivers.name(this, 1) : "");
        final android.widget.EditText them = nameField(b, Words.t("main_new_driver"), "");
        cols.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
        bl.leftMargin = dp(28);
        cols.addView(b, bl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = dp(14);
        sh.body().addView(cols, cl);
        sh.note(Words.t("main_add_driver_seat_note"));
        sh.button(Words.t("btn_cancel"), false, null);
        sh.button(Words.t("main_add_driver"), true, () -> {
            Drivers.add(this, you.getText().toString(), them.getText().toString());
            ui.postDelayed(this::recreate, 150);
        }).show();
    }

    /** The driver page (#67), over the app. Kept so a screen test can reach it. */
    private DriverScreen driverScreen;

    DriverScreen driverPage() {
        driverScreen = new DriverScreen(this);
        driverScreen.open();
        return driverScreen;
    }

    /** "Drive mode" or "Regen" under a driver in Edit drivers (issue #29). Kept until Save. */
    private static String[] driveWords() {
        String[] w = new String[DriverKeys.DRIVE_WORDS.length];
        for (int i = 0; i < w.length; i++) w[i] = DriverKeys.driveWord(i);
        return w;
    }

    private static String[] regenWords() {
        String[] w = new String[DriverKeys.REGEN_WORDS.length];
        for (int i = 0; i < w.length; i++) w[i] = DriverKeys.regenWord(i);
        return w;
    }

    private static String[] steerWords() {
        String[] w = new String[DriverKeys.STEER_WORDS.length];
        for (int i = 0; i < w.length; i++) w[i] = DriverKeys.steerWord(i);
        return w;
    }

    private static String[] brakeWords() {
        String[] w = new String[DriverKeys.BRAKE_WORDS.length];
        for (int i = 0; i < w.length; i++) w[i] = DriverKeys.brakeWord(i);
        return w;
    }

    /** The keys in the Driving feel table, top to bottom. */
    private static final String[] FEEL_ALL = {NagService.KEY_DRIVE_MODE, NagService.KEY_REGEN,
            NagService.KEY_STEER_FEEL, NagService.KEY_BRAKE_FEEL};

    /** FEEL_ALL less drive mode on a car whose modes are numbered differently (CarModel.driveModes). */
    private static String[] feelKeys() {
        return Trips.CAR.setsDriveMode ? FEEL_ALL : java.util.Arrays.copyOfRange(FEEL_ALL, 1, FEEL_ALL.length);
    }

    private static String[] feelWords(String key) {
        if (NagService.KEY_DRIVE_MODE.equals(key)) return driveWords();
        if (NagService.KEY_REGEN.equals(key)) return regenWords();
        if (NagService.KEY_STEER_FEEL.equals(key)) return steerWords();
        return brakeWords();
    }

    private static String feelLabel(String key) {
        if (NagService.KEY_DRIVE_MODE.equals(key)) return Words.t("main_drive_mode");
        if (NagService.KEY_REGEN.equals(key)) return Words.t("main_regen");
        if (NagService.KEY_STEER_FEEL.equals(key)) return Words.t("main_steer_feel");
        return Words.t("main_brake_feel");
    }

    /**
     * Drive mode, regen, steering feel and brake feel for both drivers in one table: a row per
     * setting, a column per driver, everything visible without scrolling. Kept until Save; then
     * the car is told once, in Park (NagService.applyDriveInPark), if the driver at the wheel's
     * own changed.
     */
    /** #50: the car's Bluetooth follows the driver. One switch, and each driver's phone picked
     *  from the phones the car knows. Kept until Save. */
    void phoneSheet() {
        final Sheet sh = new Sheet(this, Words.t("main_phone"));
        sh.note(Words.t("main_phone_note"));
        final boolean[] on = {Drivers.phoneSync(this)};
        final String[][] pick = new String[3][];   // [n] = {mac, name}, null = none
        for (int n = 1; n <= 2; n++) {
            String mac = Drivers.phoneMac(this, n);
            pick[n] = mac == null ? null : new String[]{mac, Drivers.phoneName(this, n)};
        }
        sh.body().addView(aboutSwitch(Words.t("main_phone_switch"), Words.t("main_phone_switch_sub"), on[0],
                v -> on[0] = v), new LinearLayout.LayoutParams(-1, -2));
        for (int n = 1; n <= 2; n++) {
            final int driverNum = n;
            final TextView val = text(phoneWord(pick[n]), 15, SUB, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            sh.body().addView(linkRow(Drivers.name(this, n), val, () -> pickPhone(driverNum, pick, val)), lp);
        }
        sh.button(Words.t("btn_cancel"), false, null);
        sh.button(Words.t("btn_save"), true, () -> {
            for (int n = 1; n <= 2; n++) {
                String was = Drivers.phoneMac(this, n), now = pick[n] == null ? null : pick[n][0];
                if (was == null ? now == null : was.equals(now)) continue;
                Drivers.setPhone(this, n, now, pick[n] == null ? null : pick[n][1]);
                if (on[0] && Drivers.phoneSync(this)) NagService.phonePicked(this, n);
            }
            if (on[0] != Drivers.phoneSync(this)) NagService.phoneFollow(this, on[0]);
        }).show();
    }

    private static String phoneWord(String[] p) {
        if (p == null) return Words.t("main_phone_none");
        return p[1] == null || p[1].isEmpty() ? Words.t("main_phone_unnamed") : p[1];
    }

    /** Asks the car which phones it knows (a few seconds), then offers them. */
    private void pickPhone(final int n, final String[][] pick, final TextView val) {
        android.widget.Toast.makeText(this, Words.t("main_phone_asking"), android.widget.Toast.LENGTH_SHORT).show();
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            PhoneClient pc = new PhoneClient(app);
            final List<PhonePlan.Phone> phones;
            try {
                phones = pc.phones();
            } finally {
                pc.disconnect();
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                Sheet p = new Sheet(this, Words.f("main_phone_pick_title", Drivers.name(this, n)));
                if (phones == null || phones.isEmpty()) {
                    p.note(Words.t(phones == null ? "main_phone_no_answer" : "main_phone_no_phones"));
                }
                final List<String[]> opts = new ArrayList<>();
                opts.add(null);
                if (phones != null) for (PhonePlan.Phone ph : phones) opts.add(new String[]{ph.mac, ph.name});
                // the saved phone stays on the list even if the car doesn't list it now
                if (pick[n] != null) {
                    boolean listed = false;
                    for (String[] o : opts) if (o != null && PhonePlan.sameMac(o[0], pick[n][0])) listed = true;
                    if (!listed) opts.add(pick[n]);
                }
                for (final String[] o : opts) {
                    boolean chosen = o == null ? pick[n] == null : pick[n] != null && PhonePlan.sameMac(o[0], pick[n][0]);
                    TextView t = text(phoneWord(o), 17, TEXT, true);
                    t.setSingleLine(true);
                    t.setGravity(Gravity.CENTER_VERTICAL);
                    t.setPadding(dp(14), 0, dp(14), 0);
                    t.setClickable(true);
                    paintPick(t, chosen);
                    t.setOnClickListener(v -> {
                        pick[n] = o;
                        val.setText(phoneWord(o));
                        p.dismiss();
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(50));
                    lp.topMargin = dp(6);
                    p.body().addView(t, lp);
                }
                p.button(Words.t("btn_cancel"), false, null).show();
            });
        }, "phone-list").start();
    }

    void drivingFeelSheet() {
        final Sheet sh = new Sheet(this, Words.t("main_driving_feel"));
        sh.note(Words.t("main_drive_pick_note"));
        final String[] keys = feelKeys();
        final int[][] picks = new int[keys.length][2];
        for (int k = 0; k < keys.length; k++) {
            for (int n = 1; n <= 2; n++) picks[k][n - 1] = Drivers.drivePick(this, n, keys[k]);
        }
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 0.9f));
        for (int n = 1; n <= 2; n++) {
            TextView name = text(Drivers.name(this, n), 17, TEXT, true);
            name.setSingleLine(true);
            name.setPadding(dp(12), 0, 0, 0);
            head.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(4);
        sh.body().addView(head, hp);
        for (int k = 0; k < keys.length; k++) {
            final String key = keys[k], label = feelLabel(key);
            final String[] words = feelWords(key);
            final int[] row = picks[k];
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(dp(48));
            TextView l = text(label, 17, TEXT, true);
            l.setMaxLines(2);   // "Wspomaganie kierownicy" needs two lines upright
            r.addView(l, new LinearLayout.LayoutParams(0, -2, 0.9f));
            for (int n = 1; n <= 2; n++) {
                final int idx = n - 1, driverNum = n;
                final TextView val = text(words[row[idx]], 16, row[idx] == DriverKeys.LEAVE ? SUB : TEXT, false);
                val.setSingleLine(true);
                LinearLayout cell = new LinearLayout(this);
                cell.setGravity(Gravity.CENTER_VERTICAL);
                cell.setPadding(dp(12), 0, dp(8), 0);
                cell.setMinimumHeight(dp(46));
                cell.addView(val, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView chev = text("\u203A", 22, SUB, false);
                chev.setPadding(dp(8), 0, 0, dp(3));
                chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.addView(chev);
                cell.setBackground(ripple());
                cell.setClickable(true);
                cell.setContentDescription(Drivers.name(this, n) + ", " + label);
                cell.setOnClickListener(v -> {
                    Sheet p = new Sheet(this, Words.f("main_drive_pick_title", Drivers.name(this, driverNum),
                            Words.inSentence(label)));
                    extrasRowIn(p.body(), label, label + " ", words, row[idx], i -> {
                        row[idx] = i;
                        val.setText(words[i]);
                        val.setTextColor(i == DriverKeys.LEAVE ? SUB : TEXT);
                    });
                    p.button(Words.t("btn_done"), true, null).show();
                });
                r.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            sh.body().addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
        sh.button(Words.t("btn_cancel"), false, null);
        sh.button(Words.t("btn_save"), true, () -> {
            boolean mine = false;
            for (int k = 0; k < keys.length; k++) {
                for (int n = 1; n <= 2; n++) mine |= Drivers.setDrivePick(this, n, keys[k], picks[k][n - 1]);
            }
            if (mine) NagService.drivePicksSaved();
        }).show();
    }

    private LinearLayout brandOnly() {
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.hero);
        brand.addView(icon, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView name = text("Nag Killer", 19, TEXT, true);
        name.setPadding(dp(10), 0, 0, 0);
        brand.addView(name);
        brand.setContentDescription(Words.f("main_brand_spoken", version()));
        brand.setClickable(true);
        brand.setOnClickListener(v -> about());
        return brand;
    }

    private LinearLayout entry(final int i, boolean stacked) {
        LinearLayout e = new LinearLayout(this);
        e.setGravity(stacked ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        e.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!stacked) e.setPadding(dp(15), 0, dp(8), 0);
        glyphs[i] = new Glyph(this, MENU_GLYPHS[i]);
        e.addView(glyphs[i], new LinearLayout.LayoutParams(dp(24), dp(24)));
        entryNames[i] = text(menuName(i), stacked ? 14 : 20, SUB, false);
        entryNames[i].setSingleLine(true);
        if (stacked) {
            entryNames[i].setPadding(0, dp(5), 0, 0);
            entryNames[i].setGravity(Gravity.CENTER);
        }
        else entryNames[i].setPadding(dp(13), 0, 0, 0);
        e.addView(entryNames[i]);
        e.setClickable(true);
        e.setOnClickListener(v -> showTab(MENU[i]));
        entries[i] = e;
        return e;
    }

    /** Landscape: brand, the car, the battery, the five pages, and About at the bottom. */
    private View buildMenu() {
        LinearLayout m = new LinearLayout(this);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setPadding(dp(menuRight ? 14 : 18), dp(18), dp(menuRight ? 18 : 14), 0);
        m.addView(brand(), new LinearLayout.LayoutParams(-1, dp(40)));

        // The picture is a Sealion 7: on any other model (the Shark 6, discussion #57) there's
        // no car picture at all rather than the wrong car, and the battery moves up.
        if (Trips.CAR == CarModel.SEALION_7) {
            ImageView car = new ImageView(this);
            paintCar(car, savedPaint());
            car.setAdjustViewBounds(true);
            car.setContentDescription(Words.t("paint_title"));
            car.setClickable(true);
            menuCar = car;
            car.setOnClickListener(v -> paintSheet());
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(192), -2);
            cp.topMargin = dp(6);
            cp.gravity = Gravity.CENTER_HORIZONTAL;
            m.addView(car, cp);
        }

        // The battery now: the one thing worth seeing from every page. Tap = the Charging page.
        LinearLayout bat = new LinearLayout(this);
        bat.setOrientation(LinearLayout.VERTICAL);
        bat.setPadding(dp(4), dp(2), dp(4), 0);
        LinearLayout nums = new LinearLayout(this);
        nums.setGravity(Gravity.BOTTOM);
        menuPct = text("–", 31, TEXT, false);
        menuPct.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        menuPct.setIncludeFontPadding(false);
        menuPct.setSingleLine(true);
        nums.addView(menuPct);
        menuRange = text("", 16, SUB, false);
        menuRange.setSingleLine(true);
        menuRange.setPadding(dp(9), 0, 0, dp(3));
        nums.addView(menuRange);
        bat.addView(nums);
        // The same battery at your own recent driving (#51): its own line, the row above has no
        // room for both at 500+ km. Hidden until there is enough driving to work it out.
        menuReal = text("", 15, SUB, false);
        menuReal.setSingleLine(true);
        menuReal.setVisibility(View.GONE);
        bat.addView(menuReal);
        menuBar = new BatteryViews.Bar(this);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(7));
        bp.topMargin = dp(7);
        bat.addView(menuBar, bp);
        bat.setClickable(true);
        bat.setOnClickListener(v -> showTab(TAB_BATTERY));
        m.addView(bat, new LinearLayout.LayoutParams(-1, -2));

        menuRows.clear();
        for (int i = 0; i < MENU.length; i++) {
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, dp(MENU_ROW));
            if (i == 0) ep.topMargin = dp(14);
            View e = entry(i, false);
            m.addView(e, ep);
            menuRows.add(e);
        }
        m.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));

        // #73: the warning, the coffee line and About used to sit at the end of the same column,
        // so with the three-line "Debugging is off" showing on a 604 dp screen About went off
        // the bottom and couldn't be reached (the column didn't scroll). Now they are a footer
        // that is always there, and the part above scrolls if it ever runs out of room.
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setPadding(dp(menuRight ? 14 : 18), 0, dp(menuRight ? 18 : 14), dp(10));
        helperLine = helperLine();
        foot.addView(helperLine, new LinearLayout.LayoutParams(-1, -2));
        tipLine = text(Words.t("tip_button"), 15, SUB, false);
        tipLine.setGravity(Gravity.CENTER_VERTICAL);
        tipLine.setPadding(dp(15), 0, 0, 0);
        tipLine.setClickable(true);
        tipLine.setOnClickListener(v -> tip());
        tipLine.setVisibility(tipHidden(this) ? View.GONE : View.VISIBLE);
        foot.addView(tipLine, new LinearLayout.LayoutParams(-1, dp(40)));
        TextView ab = text(Words.f("main_version_about", version()), 15, SUB, false);
        ab.setGravity(Gravity.CENTER_VERTICAL);
        ab.setPadding(dp(15), 0, 0, 0);
        ab.setClickable(true);
        ab.setOnClickListener(v -> about());
        foot.addView(ab, new LinearLayout.LayoutParams(-1, dp(40)));
        menuAbout = ab;

        ScrollView top = new ScrollView(this);
        top.setFillViewport(true);   // the spacer still pushes the footer down when there's room
        top.setVerticalScrollBarEnabled(false);
        top.setOverScrollMode(View.OVER_SCROLL_NEVER);
        top.addView(m, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(top, new LinearLayout.LayoutParams(-1, 0, 1f));
        col.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    /** The menu's About line (package: the screen check finds it). */
    TextView menuAbout;

    /** Upright: brand on the left, the battery on the right. */
    private View buildTopBar() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(24), dp(8), dp(24), 0);
        h.addView(brand(), new LinearLayout.LayoutParams(0, -1, 1f));
        menuPct = text("–", 26, TEXT, false);
        menuPct.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        menuPct.setSingleLine(true);
        h.addView(menuPct);
        menuRange = text("", 16, SUB, false);
        menuRange.setSingleLine(true);
        menuRange.setPadding(dp(9), 0, 0, 0);
        h.addView(menuRange);
        menuReal = text("", 16, SUB, false);
        menuReal.setSingleLine(true);
        menuReal.setPadding(dp(12), 0, 0, 0);
        menuReal.setVisibility(View.GONE);
        h.addView(menuReal);
        return h;
    }

    private View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(12), dp(4), dp(12), dp(8));
        for (int i = 0; i < MENU.length; i++) {
            bar.addView(entry(i, true), new LinearLayout.LayoutParams(0, -1, 1f));
        }
        return bar;
    }

    private View tabView(int t) {
        return t == TAB_TRIPS ? trips.view() : t == TAB_BATTERY ? battery.view()
                : t == TAB_HEALTH ? battery.healthView() : t == TAB_START ? startView : nagsView;
    }

    /** Trips, Charging and Health show live car figures: the service reads faster for them. */
    private boolean liveTab() {
        return tab == TAB_TRIPS || tab == TAB_BATTERY || tab == TAB_HEALTH;
    }

    private void showTab(int which) {
        int before = tab;
        tab = which == TAB_TRIPS || which == TAB_BATTERY || which == TAB_HEALTH || which == TAB_START
                ? which : TAB_NAGS;
        getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putInt(KEY_TAB, tab).apply();
        for (int t : MENU) tabView(t).setVisibility(t == tab ? View.VISIBLE : View.GONE);
        if (before != tab) {   // the new page settles in: a short rise and fade, never a hard cut
            View in = tabView(tab);
            in.animate().cancel();
            in.setAlpha(0f);
            in.setTranslationY(dp(14));
            in.animate().alpha(1f).translationY(0f).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
            battery.entered(tab);
            trips.entered(tab == TAB_TRIPS);
        }
        for (int i = 0; i < MENU.length; i++) {
            boolean on = MENU[i] == tab;
            entryNames[i].setTextColor(on ? TEXT : SUB);
            entryNames[i].setTypeface(Typeface.create(on ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            glyphs[i].setColor(on ? TEXT : SUB);
            entries[i].setBackground(on ? round(CARD, dp(9)) : null);
            entries[i].setSelected(on);
            entries[i].setContentDescription(on ? Words.f("main_tab_selected", menuName(i)) : menuName(i));
        }
        boolean was = NagService.tripsVisible;
        NagService.tripsVisible = liveTab() && resumed;
        if (was != NagService.tripsVisible) NagService.sync(this);
        if (tab == TAB_TRIPS) trips.back();
        render();
    }

    private boolean resumed;

    private String version() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    // ---- Nags page: the headline, then two blocks of nags, each switch right beside its name.

    static final int SWITCH_W = 69, SWITCH_H = 37;
    /** Screen order: the everyday nags, then the safety systems under their own label. */
    private static final String[] EVERYDAY = Nag.rows(false), SAFETY = Nag.rows(true);

    private static String nagSub(String nag) {
        String base = Nag.get(nag).sub();
        // everything off is what anyone expects; only the other choice needs saying
        return NagService.NAG_DMS.equals(nag) && NagService.dmsMode == DmsMode.DISTRACTION
                ? Words.f("main_dms_sub", base, Words.t("main_dms_distraction")) : base;
    }

    /** #55: switch off all of driver monitoring, or only its distraction alerts. */
    private void dmsModeSheet() {
        int now = NagService.dmsMode;
        new Sheet(this, NagService.label(NagService.NAG_DMS))
                .text(Words.t("main_dms_body"))
                .button(Words.t("main_dms_all_btn"), now == DmsMode.ALL, () -> {
                    NagService.setDmsMode(this, DmsMode.ALL);
                    subs.get(NagService.NAG_DMS).setText(nagSub(NagService.NAG_DMS));
                    render();
                })
                .button(Words.t("main_dms_distraction_btn"), now == DmsMode.DISTRACTION, () -> {
                    NagService.setDmsMode(this, DmsMode.DISTRACTION);
                    subs.get(NagService.NAG_DMS).setText(nagSub(NagService.NAG_DMS));
                    render();
                })
                .show();
    }

    /** The lane row's second line: the car's mode, then what Keep off does (#83). */
    static String laneSub() {
        int ln = NagService.lane;
        String mode = ln == 1 ? Words.t("main_lane_warning") : ln == 2 ? Words.t("main_lane_prevent")
                : ln == 3 ? Words.t("main_lane_both") : null;
        String base = Nag.get(Nag.LANE).sub();
        // Steering only: say so (the car's mode then reads Warning anyway).
        if (NagService.laneMode == LaneMode.WARNING) return Words.f("main_dms_sub", base, Words.t("main_lane_keep_steering"));
        return mode != null ? Words.f("main_sub_mode", base, mode) : base;
    }

    /** #83: switch lane assist off completely, or only its steering (Assist Mode Warning). */
    private void laneModeSheet() {
        int now = NagService.laneMode;
        Runnable done = () -> {
            subs.get(NagService.NAG_LANE).setText(laneSub());
            render();
        };
        Sheet sh = new Sheet(this, NagService.label(NagService.NAG_LANE))
                .text(Words.t("main_lane_body"))
                .button(Words.t("main_lane_all_btn"), now == LaneMode.OFF, () -> {
                    NagService.setLaneMode(this, LaneMode.OFF);
                    done.run();
                })
                .button(Words.t("main_lane_steering_btn"), now == LaneMode.WARNING, () -> {
                    NagService.setLaneMode(this, LaneMode.WARNING);
                    done.run();
                });
        int a = NagService.alarm;
        if (a >= 0 && a <= 2) {   // only cars that show the Alert Mode row answer this
            sh.button(Words.t("main_lane_alert_btn"), false, this::laneAlertSheet);
        }
        sh.show();
    }

    /** #83: the Alert Mode under lane assist. The car keeps it after a restart; the app only
     *  puts it back when it changes. */
    private void laneAlertSheet() {
        int want = NagService.laneAlert;
        Sheet sh = new Sheet(this, Words.t("main_lane_alert_title")).text(Words.t("main_lane_alert_body"));
        int[] vals = {LaneMode.ALERT_LEAVE, LaneMode.ALERT_AUDIO, LaneMode.ALERT_VIBRATION, LaneMode.ALERT_BOTH};
        String[] names = {"main_lane_alert_leave", "main_lane_alert_audio", "main_lane_alert_vibration", "main_lane_alert_both"};
        for (int i = 0; i < vals.length; i++) {
            final int v = vals[i];
            sh.button(Words.t(names[i]), want == v, () -> NagService.setLaneAlert(this, v));
        }
        sh.show();
    }

    /** Layout 1 (owner, 28 Dec): the everyday nags in one block, the safety systems in the other
     *  with the quick button under them; upright, one under the other. All seven always on the
     *  page (the owner's rule: nothing folded away). */
    private View buildNags() {
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        if (Drivers.two(this)) words.addView(ownerEyebrow(Words.t("main_nags_eyebrow")));   // whose settings these are
        // The one headline: thin and large, like the figures on the other pages.
        headline = text("", 45, TEXT, false);
        headline.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        headline.setIncludeFontPadding(tallMarks());
        headline.setSingleLine(true);
        words.addView(headline);
        subline = text("", 17, SUB, false);
        subline.setPadding(0, dp(4), 0, 0);
        subline.setMaxLines(2);
        words.addView(subline);

        // Only on screen while a nag you keep off is back on: the one orange thing on the page.
        killBtn = new Button(this);   // Button: TalkBack says "button", disabled state is read out
        killBtn.setAllCaps(false);
        killBtn.setTextSize(18);
        killBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        killBtn.setTextColor(BG);
        killBtn.setGravity(Gravity.CENTER);
        killBtn.setStateListAnimator(null);
        killBtn.setPadding(dp(22), 0, dp(22), 0);
        killBtn.setBackground(buttonBg(ACCENT, ACCENT_TEXT, RAISED, dp(8), 0));
        killBtn.setVisibility(View.GONE);
        killBtn.setOnClickListener(v -> {
            for (String n : backOn) NagService.setKilled(this, n, true);
            killSentWall = System.currentTimeMillis();
            ui.removeCallbacks(refresh);
            ui.post(refresh);   // faster refresh until the report lands
        });

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(dp(80));   // the same with two lines under the headline: nothing jumps
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, dp(64));
        kp.leftMargin = dp(16);
        head.addView(killBtn, kp);

        LinearLayout everyday = nagBlock(EVERYDAY), safety = nagBlock(SAFETY);
        LinearLayout quick = quickAndTow();
        LinearLayout pg = new LinearLayout(this);
        pg.setOrientation(LinearLayout.VERTICAL);
        if (portrait) {
            LinearLayout rows = new LinearLayout(this);
            rows.setOrientation(LinearLayout.VERTICAL);
            rows.addView(blockLabel(Words.t("nags_everyday")));
            rows.addView(everyday);
            rows.addView(blockLabel(Words.t("nags_safety")));
            rows.addView(safety);
            LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(-1, -2);
            qp.topMargin = dp(12);
            rows.addView(quick, qp);
            helperLine = helperLine();
            rows.addView(helperLine, new LinearLayout.LayoutParams(-1, -2));
            pg.addView(head);
            pg.addView(page(rows), new LinearLayout.LayoutParams(-1, 0, 1f));
            return pg;
        }
        LinearLayout left = new LinearLayout(this), right = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        right.setOrientation(LinearLayout.VERTICAL);
        left.addView(blockLabel(Words.t("nags_everyday")));
        left.addView(everyday, new LinearLayout.LayoutParams(-1, 0, 1f));
        right.addView(blockLabel(Words.t("nags_safety")));
        right.addView(safety, new LinearLayout.LayoutParams(-1, 0, 3f));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(-1, 0, 1f);
        qp.topMargin = dp(12);
        right.addView(quick, qp);
        LinearLayout cols = new LinearLayout(this);
        cols.setBaselineAligned(false);
        cols.addView(left, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, -1, 1f);
        rp.leftMargin = dp(14);
        cols.addView(right, rp);
        pg.addView(head);
        pg.addView(page(cols), new LinearLayout.LayoutParams(-1, 0, 1f));
        return pg;
    }

    private TextView blockLabel(String s) {
        TextView t = text(s, 15, SUB, true);
        t.setPadding(dp(18), dp(10), dp(18), dp(8));
        return t;
    }

    private TextView rackValue;

    /** Tow mode (#49): its own box beside the Quick button, the same look, so it's seen. */
    private LinearLayout towRow() {
        LinearLayout tow = new LinearLayout(this);
        tow.setGravity(Gravity.CENTER_VERTICAL);
        tow.setBackground(buttonBg(CARD, RAISED, CARD, dp(16), 0));
        tow.setPadding(dp(18), dp(8), dp(18), dp(8));
        tow.setMinimumHeight(dp(76));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(Words.t("rack_title"), 20, TEXT, true);
        name.setSingleLine(true);
        tt.addView(name);
        rackValue = text("", 15, SUB, false);
        rackValue.setPadding(0, dp(1), 0, 0);
        rackValue.setSingleLine(true);
        rackValue.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tt.addView(rackValue);
        tow.addView(tt, new LinearLayout.LayoutParams(0, -2, 1f));
        tow.addView(new DriverScreen.Icon(this, DriverScreen.Icon.CHEV, SUB), new LinearLayout.LayoutParams(dp(20), dp(20)));
        tow.setClickable(true);
        tow.setContentDescription(Words.t("rack_title"));
        tow.setOnClickListener(v -> rackSheet());
        return tow;
    }

    /** The Quick button and Tow mode boxes side by side. */
    private LinearLayout quickAndTow() {
        LinearLayout pair = new LinearLayout(this);
        pair.setBaselineAligned(false);
        pair.addView(quickRow(), new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1f);
        tp.leftMargin = dp(12);
        pair.addView(towRow(), tp);
        return pair;
    }

    /** Bike rack or trailer, this drive only (#49, idea and car findings by Mickey, @m1ckyb):
     *  the switch, then its two parts, each kept for the next time. */
    private void rackSheet() {
        Sheet sh = new Sheet(this, Words.t("rack_title"));
        sh.note(Words.t("rack_note"));
        LinearLayout box = sh.body();
        final LinearLayout parts = new LinearLayout(this);
        parts.setOrientation(LinearLayout.VERTICAL);
        rackSwitchRow(box, Words.t("rack_switch"), null, NagService.rackOn(this), on -> {
            NagService.setRack(this, on);
            render();
        });
        rackSwitchRow(parts, Words.t("rack_once"), Words.t("rack_once_sub"),
                NagService.rackPart(this, RackMode.KEY_ONCE), on -> NagService.setRackPart(this, RackMode.KEY_ONCE, on));
        rackSwitchRow(parts, Words.t("rack_quiet"), Words.t("rack_quiet_sub"),
                NagService.rackPart(this, RackMode.KEY_QUIET), on -> NagService.setRackPart(this, RackMode.KEY_QUIET, on));
        rackSwitchRow(parts, Words.t("rack_rct"), null,
                NagService.rackPart(this, RackMode.KEY_RCT), on -> NagService.setRackPart(this, RackMode.KEY_RCT, on));
        rackSwitchRow(parts, Words.t("rack_home"), null,
                NagService.towCard(this), on -> NagService.setTowCard(this, on));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = dp(2);
        box.addView(parts, pp);
        sh.button(Words.t("btn_done"), true, this::render).show();
    }

    private void rackSwitchRow(LinearLayout box, String name, String sub, boolean on, Toggle.OnChange change) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(name, 19, TEXT, true);
        n.setMaxLines(2);
        txt.addView(n);
        if (sub != null) {
            TextView s = text(sub, 15, SUB, false);
            s.setMaxLines(2);
            txt.addView(s);
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.rightMargin = dp(12);
        row.addView(txt, tp);
        final Toggle t = new Toggle(this);
        t.setLabel(name);
        t.setOn(on, false);
        t.setOnChange(change);
        row.addView(t, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
        row.setOnClickListener(v -> t.flip());
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Nags in one rounded block, a hairline between them, sharing its height. */
    private LinearLayout nagBlock(String[] nags) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, dp(16)));
        c.setClipToOutline(true);
        for (int i = 0; i < nags.length; i++) {
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(LINE);
                c.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
            }
            c.addView(nagRow(nags[i]), portrait ? new LinearLayout.LayoutParams(-1, dp(84)) : new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        return c;
    }

    /** The quick button: what it is and what it switches off live in its own box. */
    private LinearLayout quickRow() {
        LinearLayout quick = new LinearLayout(this);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        quick.setBackground(buttonBg(CARD, RAISED, CARD, dp(16), 0));
        quick.setPadding(dp(18), dp(8), dp(18), dp(8));
        quick.setMinimumHeight(dp(76));
        LinearLayout qt = new LinearLayout(this);
        qt.setOrientation(LinearLayout.VERTICAL);
        qt.addView(text(Words.t("main_quick_button"), 20, TEXT, true));
        quickSub = text("", 15, SUB, false);
        quickSub.setPadding(0, dp(1), 0, 0);
        qt.addView(quickSub);
        quick.addView(qt, new LinearLayout.LayoutParams(0, -2, 1f));
        quick.addView(new DriverScreen.Icon(this, DriverScreen.Icon.CHEV, SUB), new LinearLayout.LayoutParams(dp(20), dp(20)));
        quick.setClickable(true);
        quick.setContentDescription(Words.t("main_quick_spoken"));
        quick.setOnClickListener(v -> quickDialog());
        return quick;
    }

    /** Words in a script whose marks stack above the letters (Thai: a vowel with a tone mark on
     *  top), which lose their tops when a line is drawn without the font's own room above. */
    static boolean tallMarks() {
        return "th".equals(Words.t("lang_code"));
    }

    /** One nag: its name and what it does, then what the car says now and the Keep off switch
     *  side by side. The whole row flips the switch; the two with a choice of what to switch
     *  off have the sliders beside it. */
    private View nagRow(final String nag) {
        final Toggle t = new Toggle(this);
        t.setLabel(Words.f("main_keep_off_spoken", NagService.label(nag)));
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(76));
        r.setPadding(dp(18), dp(4), dp(18), dp(4));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView tt = text(NagService.label(nag), 20, TEXT, true);
        tt.setMaxLines(2);
        txt.addView(tt);
        TextView s = text(nagSub(nag), 15, SUB, false);
        s.setMaxLines(3);
        s.setPadding(0, dp(1), 0, 0);
        txt.addView(s);
        r.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        // #55 driver monitoring: all of it or distraction only. #83 lane assist: completely or
        // steering only, plus the Alert Mode.
        Runnable options = NagService.NAG_DMS.equals(nag) ? this::dmsModeSheet : NagService.NAG_LANE.equals(nag) ? this::laneModeSheet : null;
        if (options != null) {
            View o = new DriverScreen.Icon(this, DriverScreen.Icon.GEAR, SUB);
            o.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, round(0xFFFFFFFF, dp(10))));
            o.setClickable(true);
            o.setContentDescription(Words.f("nags_options_spoken", NagService.label(nag)));
            o.setOnClickListener(v -> options.run());
            r.addView(o, new LinearLayout.LayoutParams(dp(48), dp(56)));
        }
        TextView st = text("", 16, SUB, false);
        st.setSingleLine(true);
        st.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.leftMargin = dp(6);
        sp.rightMargin = dp(12);
        r.addView(st, sp);
        r.addView(t, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
        r.setBackground(ripple());
        r.setOnClickListener(v -> t.flip());
        // TalkBack: the switch carries the name and state; the row is a touch target only.
        r.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        toggles.put(nag, t);
        states.put(nag, st);
        subs.put(nag, s);
        if (NagService.isSafety(nag)) {
            t.setOnChange(on -> {
                if (on) {
                    t.setOn(false, false);   // only after the owner says yes
                    confirmSafety(nag, t);
                } else {
                    NagService.setKilled(this, nag, false);
                    render();
                }
            });
        } else {
            t.setOnChange(on -> {
                NagService.setKilled(this, nag, on);
                render();
            });
        }
        return r;
    }

    /** The quick button's own box: show it or not, and the button set (what one tap switches
     *  off, chosen separately from Keep off). A round button that floats over CarPlay and the map;
     *  it never switches anything on. */
    private void quickDialog() {
        Sheet sh = new Sheet(this, Words.t("main_quick_button"));
        final boolean allowed = QuickButton.allowed(this);
        if (allowed) sh.note(Words.t("main_quick_note"));
        LinearLayout box = sh.body();
        if (!allowed) {
            sh.text(Words.t("main_quick_permission"));
        } else {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(48));
            row.addView(text(Words.t("main_quick_show"), 20, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
            final Toggle show = new Toggle(this);
            show.setLabel(Words.t("main_quick_show"));
            show.setOn(QuickButton.wanted(this), false);
            show.setOnChange(on -> {
                getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit()
                        .putBoolean(QuickButton.KEY_SHOW, on).apply();
                NagService.sync(this);
                render();
            });
            row.addView(show, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
            row.setOnClickListener(v -> show.flip());
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(8);
            box.addView(row, rp);
        }
        LinearLayout line = null;
        // Upright the box is narrower: three across cut the longer names off (Polish, German).
        final int cols = portrait ? 2 : 3;
        for (int i = 0; i < NagService.NAGS.length; i++) {
            final String nag = NagService.NAGS[i];
            if (i % cols == 0) {
                line = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(i == 0 ? 14 : 8);
                box.addView(line, lp);
            }
            final TextView chip = text(NagService.label(nag), 16, TEXT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setClickable(true);
            paintPick(chip, NagService.inButton(this, nag));
            chip.setOnClickListener(v -> {
                boolean in = !NagService.inButton(this, nag);
                Runnable set = () -> {
                    NagService.setInButton(this, nag, in);
                    paintPick(chip, in);
                    render();
                };
                // A safety system on a one-tap button is switched off with no question asked,
                // so ask here, the same way Keep off does.
                if (in && NagService.isSafety(nag)) {
                    String what = Words.inSentence(NagService.label(nag));
                    new Sheet(this, Words.f("main_quick_add_title", what))
                            .text(Words.f("main_quick_add_body", what))
                            .button(Words.t("btn_cancel"), true, null)
                            .button(Words.t("main_add_it"), false, set).show();
                    return;
                }
                set.run();
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            if (i % cols > 0) cp.leftMargin = dp(8);
            line.addView(chip, cp);
        }
        for (int i = NagService.NAGS.length % cols; i > 0 && i < cols; i++) {   // last line: same widths
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            cp.leftMargin = dp(8);
            line.addView(new View(this), cp);
        }
        if (allowed) sh.button(Words.t("main_switch_off_now"), false, () -> NagService.killNow(this));
        else sh.button(Words.t("main_set_up"), false, this::startHelper);
        sh.button(Words.t("btn_done"), true, this::render).show();
    }

    /** Chosen = white with dark words, not chosen = the control tone. */
    static void paintPick(TextView v, boolean on) {
        v.setTextColor(on ? BG : TEXT);
        v.setBackground(round(on ? TEXT : RAISED, v.getResources().getDisplayMetrics().density * 8));
        v.setSelected(on);
        v.setContentDescription(Words.f(on ? "main_picked_spoken" : "main_not_picked_spoken", v.getText()));
    }

    /** Only says something when the background helper isn't running, or the car hasn't allowed the
     *  app's debugging key (D65): one quiet line, tap to start or to be asked. */
    private TextView helperLine() {
        TextView t = text("", 14, SUB, false);
        t.setMaxLines(3);
        t.setPadding(dp(portrait ? 0 : 15), dp(6), dp(4), dp(6));
        t.setClickable(true);
        t.setOnClickListener(v -> startHelper());
        t.setVisibility(View.GONE);
        return t;
    }

    // ---- Pieces the Start-up page (StartupScreen) shares with the other pages.

    /** A row that opens a box: its name, what's set now, and a chevron. */
    LinearLayout linkRow(String title, TextView value, final Runnable r) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(50));
        TextView t = text(title, 17, TEXT, true);
        t.setSingleLine(true);
        row.addView(t, new LinearLayout.LayoutParams(-2, -2));
        value.setGravity(Gravity.END);
        value.setSingleLine(true);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(0, -2, 1f);
        vp.leftMargin = dp(12);
        row.addView(value, vp);
        TextView chev = text("\u203A", 22, SUB, false);
        chev.setPadding(dp(12), 0, 0, dp(3));
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chev);
        row.setBackground(ripple());
        row.setClickable(true);
        row.setOnClickListener(v -> r.run());
        return row;
    }

    interface Picked {
        void at(int i);
    }

    /** A small label and a row of choices, one of them picked. */
    void extrasRowIn(LinearLayout box, String label, final String says, final String[] words, int picked,
                     final Picked onPick) {
        // The name beside the choices, not above: three rows fit the box without scrolling.
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = text(label, 17, TEXT, true);
        who.setSingleLine(true);
        row.addView(who, new LinearLayout.LayoutParams(dp(132), -2));
        final TextView[] opts = new TextView[words.length];
        final Picked paint = at -> {
            for (int i = 0; i < opts.length; i++) {
                opts[i].setContentDescription(null);
                paintPick(opts[i], i == at);
                opts[i].setContentDescription(i == at ? Words.f("main_picked_spoken", says + words[i]) : says + words[i]);
            }
        };
        for (int i = 0; i < words.length; i++) {
            final int idx = i;
            TextView o = text(words[i], 16, TEXT, true);
            o.setGravity(Gravity.CENTER);
            o.setSingleLine(true);
            o.setClickable(true);
            opts[i] = o;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(o, lp);
            o.setOnClickListener(v -> {
                onPick.at(idx);
                paint.at(idx);
                render();
            });
        }
        paint.at(picked);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(10);
        box.addView(row, rp);
    }

    /** "Selma's seat": the driver whose Position this is. */
    String seatName(int n) {
        return Words.f("main_seat_name", Drivers.name(this, n));
    }

    private int savedPaint() {
        return CarPaint.sane(getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getInt(CarPaint.KEY, 0));
    }

    /** The menu's car picture in a paint (0 = the photo). Only this app's picture. */
    private void paintCar(ImageView v, int paint) {
        if (paint == 0) {
            v.setImageResource(R.drawable.car);
            return;
        }
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inScaled = false;
        android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeResource(getResources(), R.drawable.car, o);
        if (src == null) {
            v.setImageResource(R.drawable.car);
            return;
        }
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        CarPaint.recolour(px, paint);
        v.setImageBitmap(android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888));
    }

    /** Tap the car in the menu: pick its colour. A dot is a preview until Save. */
    private ImageView menuCar;   // the menu's car picture (landscape only)

    private void paintSheet() {
        final Sheet sh = new Sheet(this, Words.t("paint_title"));
        sh.text(Words.t("paint_body"));
        final int[] chosen = {savedPaint()};
        final ImageView preview = new ImageView(this);
        preview.setAdjustViewBounds(true);
        paintCar(preview, chosen[0]);
        // Landscape: the picture beside the colours, or the second row of colours sits below the fold.
        final LinearLayout pair = new LinearLayout(this);
        pair.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        pair.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(300), -2);
        pl.gravity = Gravity.CENTER;
        pl.topMargin = dp(6);
        pair.addView(preview, pl);
        final LinearLayout pick = new LinearLayout(this);
        pick.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(-2, -2);
        kl.gravity = Gravity.CENTER;
        if (!portrait) kl.leftMargin = dp(40);
        pair.addView(pick, kl);
        sh.body().addView(pair, new LinearLayout.LayoutParams(-1, -2));
        final TextView name = text("", 18, SUB, false);
        name.setGravity(Gravity.CENTER);
        pick.addView(name, new LinearLayout.LayoutParams(-1, -2));
        final LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            dots.removeAllViews();
            LinearLayout row = null;
            for (int i = 0; i < CarPaint.PAINTS.length; i++) {
                if (i % 5 == 0) {
                    row = new LinearLayout(this);
                    LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
                    rl.gravity = Gravity.CENTER_HORIZONTAL;
                    if (i > 0) rl.topMargin = dp(12);
                    dots.addView(row, rl);
                }
                final int p = CarPaint.PAINTS[i];
                final String nm = Words.t(CarPaint.NAMES[i]);
                View d = new View(this);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(p == 0 ? 0xFF8A8D91 : p);
                if (p == chosen[0]) g.setStroke(dp(3), TEXT);
                else g.setStroke(dp(1), 0x55FFFFFF);
                d.setBackground(g);
                d.setContentDescription(nm);
                d.setClickable(true);
                d.setOnClickListener(v -> {
                    chosen[0] = p;
                    paintCar(preview, p);
                    draw[0].run();
                });
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(48), dp(48));
                if (i % 5 > 0) dl.leftMargin = dp(16);
                row.addView(d, dl);
                if (p == chosen[0]) name.setText(nm);
            }
        };
        draw[0].run();
        LinearLayout.LayoutParams dsl = new LinearLayout.LayoutParams(-2, -2);
        dsl.topMargin = dp(10);
        pick.addView(dots, dsl);
        sh.button(Words.t("btn_cancel"), false, null);
        sh.button(Words.t("btn_save"), true, () -> {
            getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putInt(CarPaint.KEY, chosen[0]).apply();
            if (menuCar != null) paintCar(menuCar, chosen[0]);
        }).show();
    }

    /** What the version can do for you, as six tiles, with nothing to read first but the one line
     *  that matters. The licence and credits are a tap away. Tap the name (or the version). */
    private void about() {
        Sheet sh = new Sheet(this, Words.f("main_about_title", version())).note(Words.t("about_line"));
        List<View> tiles = new ArrayList<>();
        tiles.add(tile(sh, Words.t("main_check_update"),
                Words.t("main_auto_check") + ": " + Words.t(Updater.autoCheck(this) ? "on" : "off"), this::checkUpdate));
        tiles.add(switchTile(Words.t("main_prereleases"), Words.t("main_prereleases_sub"),
                Updater.prereleases(this), on -> Updater.setPrereleases(this, on)));
        tiles.add(tile(sh, Words.t("main_car_report"), Words.t("about_report_sub"), this::runReport));
        // the one thing the app sends by itself: its switch stays here (docs/adr/0001)
        tiles.add(switchTile(Words.t("main_share_results"), Words.t("main_share_results_sub"),
                ShareClient.on(this), on -> {
                    ShareClient.setOn(this, on);
                    NagService.testVersion++;   // the Health page redraws
                }));
        tiles.add(tile(sh, Words.t("backup_title"), Words.t("about_backup_sub"), backup::open));
        tiles.add(tile(sh, Words.t("lang_button"), Words.t("lang_name") + "  ·  " + Units.word(), this::languages));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = dp(14);
        sh.body().addView(grid(tiles, wide() ? 2 : 1), gp);
        if (D50fTest.here()) sh.button("Sealion 5 test", false, this::d50fSheet);
        sh.button(Words.t(tipHidden(this) ? "tip_thanks" : "tip_button"), false, this::tip)
                .button(Words.t("about_licence"), false, this::licence)
                .button(Words.t("btn_close"), true, null).show();
    }

    private void licence() {
        new Sheet(this, Words.t("about_licence"))
                .text("Free and open source (GPL 3.0)\n" + REPO)
                .note(CREDITS)
                .note("Logs: adb logcat -s NagLab:W")
                .button(Words.t("btn_close"), true, null).show();
    }

    /** About > Back up to your phone. */
    private final BackupBox backup = new BackupBox(this);

    /** The car's usual way round (landscape). */
    private boolean wide() {
        return getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
    }

    /** Tiles in one rounded block, a hairline between them (About, Language). */
    private View grid(List<View> tiles, int cols) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackground(round(CARD, dp(14)));
        list.setClipToOutline(true);   // row press ripple stays inside the rounded corners
        for (int i = 0; i < tiles.size(); i += cols) {
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(LINE);
                list.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
            }
            LinearLayout band = new LinearLayout(this);
            for (int k = 0; k < cols; k++) {
                if (k > 0) {
                    View line = new View(this);
                    line.setBackgroundColor(LINE);
                    band.addView(line, new LinearLayout.LayoutParams(dp(1), -1));
                }
                View cell = i + k < tiles.size() ? tiles.get(i + k) : new View(this);
                band.addView(cell, new LinearLayout.LayoutParams(0, -1, 1f));
            }
            list.addView(band, new LinearLayout.LayoutParams(-1, -2));
        }
        return list;
    }

    /** A tile's name and the line under it, with room at its end for what the tile does. */
    private LinearLayout tileWords(String name, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(66));
        row.setPadding(dp(20), dp(8), dp(16), dp(8));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(name, 19, TEXT, true));
        words.addView(text(sub, 15, SUB, false));
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1f);
        wp.rightMargin = dp(10);
        row.addView(words, wp);
        return row;
    }

    /** A tile that opens something: closes this box first, as its buttons do. */
    private View tile(Sheet sh, String name, String sub, Runnable open) {
        LinearLayout row = tileWords(name, sub);
        row.addView(new DriverScreen.Icon(this, DriverScreen.Icon.CHEV, SUB), new LinearLayout.LayoutParams(dp(20), dp(20)));
        row.setContentDescription(name + ", " + sub);
        row.setBackground(ripple());
        row.setClickable(true);
        row.setOnClickListener(v -> {
            sh.dismiss();
            open.run();
        });
        return row;
    }

    /** A tile that is a switch. */
    private View switchTile(String name, String sub, boolean on, Toggle.OnChange changed) {
        LinearLayout row = tileWords(name, sub);
        final Toggle t = new Toggle(this);
        t.setLabel(name);
        t.setOn(on, false);
        t.setOnChange(changed);
        row.addView(t, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
        row.setBackground(ripple());
        row.setOnClickListener(x -> t.flip());
        return row;
    }

    /** About > Car report > Anonymous ID: the ID every car report carries (CarId), what it is, and a
     *  new one on a tap. Cancel is the white button: a new ID counts as another car. */
    private void carIdSheet() {
        new Sheet(this, Words.t("car_id_title"))
                .text(Words.t("car_id_body"))
                .text(NagService.carId(this))
                .button(Words.t("car_id_new"), false, () -> NagService.resetCarId(this))
                .button(Words.t("btn_cancel"), true, null).show();
    }

    /** Shout me a coffee: nobody pays on the car's screen, so two QR codes for the phone, side by
     *  side. Stripe first (card, Apple Pay, Google Pay, no account), PayPal for those who'd rather.
     *  Each has its link written under it. 140 dp codes so it all fits the landscape screen
     *  without scrolling (ScreensTest.tipSheet). Nothing is sent from the car. */
    private void tip() {
        Sheet sh = new Sheet(this, Words.t("tip_button")).text(Words.t("tip_body"));
        LinearLayout pair = new LinearLayout(this);
        pair.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        // two equal halves, so both fit the upright screen as well as the landscape one
        pair.addView(tipCode(R.drawable.tip_qr_card, Words.t("tip_card"), TIP_CARD_URL, Words.t("tip_scan")),
                new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1f);
        second.leftMargin = dp(24);
        pair.addView(tipCode(R.drawable.tip_qr_paypal, Words.t("tip_paypal"), TIP_PAYPAL_URL), second);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2);
        pl.topMargin = dp(8);
        sh.body().addView(pair, pl);
        boolean hidden = tipHidden(this);
        sh.button(Words.t(hidden ? "tip_unhide" : "tip_hide"), false, () -> setTipHidden(!hidden))
                .button(Words.t("btn_close"), true, null).show();
    }

    /** Hide or bring back the menu's Shout me a coffee line, at once. */
    void setTipHidden(boolean hide) {
        getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putBoolean(KEY_TIP_HIDDEN, hide).apply();
        if (tipLine != null) tipLine.setVisibility(hide ? View.GONE : View.VISIBLE);
        android.util.Log.w(DmsClient.TAG, "tip line " + (hide ? "hidden" : "shown"));
    }

    /** One tip QR code: what it's for above it, its link and any further lines under it. */
    private View tipCode(int drawable, String what, String url, String... more) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView name = text(what, 19, TEXT, true);
        name.setGravity(Gravity.CENTER);
        col.addView(name, new LinearLayout.LayoutParams(-1, -2));
        ImageView qr = new ImageView(this);
        qr.setImageResource(drawable);
        qr.setContentDescription(what + ": " + url);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(dp(140), dp(140));
        ql.topMargin = dp(6);
        col.addView(qr, ql);
        List<String> under = new ArrayList<>();
        under.add(url);
        under.addAll(Arrays.asList(more));
        for (String s : under) {
            TextView t = text(s, 15, SUB, false);   // DESIGN.md: row detail 15 sp secondary
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
            tp.topMargin = dp(4);
            col.addView(t, tp);
        }
        return col;
    }

    /** Language: a list, one row per language. Each is written in its own language, so someone
     *  who can't read the current one still finds theirs; under it, its name in the language on
     *  screen now. A tick on the one in use. No flags: a language isn't a country (French is
     *  Belgium's and Canada's too, Malay is spoken across borders). First row: the car's own
     *  language. Then km or miles, then how to report a wrong word. */
    private void languages() {
        final String now = Lang.picked(this);
        final Sheet sh = new Sheet(this, Words.t("lang_title"));
        final boolean[] picked = {false};   // a language pick redraws the screen itself
        final Locale screen = Locale.forLanguageTag(Words.t("lang_code"));

        // Landscape (the car's usual way round) has room for three columns, and needs them:
        // eight rows in one column, or four in two, pushed the miles switch below the fold.
        final int cols = wide() ? 3 : 1;
        List<View> rows = new ArrayList<>();
        Locale car = Resources.getSystem().getConfiguration().getLocales().get(0);
        rows.add(languageRow(Words.t("lang_car"), ownName(car, car), now.isEmpty(), () -> {
            picked[0] = true;
            sh.dismiss();
            pickLanguage("");
        }));
        for (String code : Lang.offered(this)) {
            final String c = code;
            String own = Lang.name(this, code);
            String here = ownName(Locale.forLanguageTag(code), screen);
            rows.add(languageRow(own, here.equalsIgnoreCase(own) ? null : here, code.equals(now), () -> {
                picked[0] = true;
                sh.dismiss();
                pickLanguage(c);
            }));
        }
        sh.view(grid(rows, cols));

        // km or miles (issue #36): the car's numbers are already in its own unit, so this only
        // changes the word. Takes effect at once; the screen redraws when the box closes.
        final boolean was = Units.miles();
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = dp(18);
        sh.body().addView(aboutSwitch(Words.t("units_miles"), Words.t("units_miles_sub"), was, on -> {
            getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putBoolean(Units.KEY, on).apply();
            Units.use(on);
        }), mp);
        sh.note(Words.f("lang_wrong_word", REPO.replaceFirst("^https?://", "")));
        sh.onDismiss(() -> {
            if (!picked[0] && Units.miles() != was) recreate();
        });
        sh.button(Words.t("btn_close"), false, null);
        sh.show();
    }

    /** A language's name as written in another ("French" in English, "ฝรั่งเศส" in Thai),
     *  first letter up. */
    private static String ownName(Locale lang, Locale in) {
        String n = lang.getDisplayLanguage(in);
        if (n == null || n.isEmpty()) return lang.getLanguage();
        return n.substring(0, 1).toUpperCase(in) + n.substring(1);
    }

    /** One row of the language list: big name, smaller line under it, a tick when in use. */
    private View languageRow(String name, String sub, boolean on, Runnable pick) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(72));
        row.setPadding(dp(20), dp(10), dp(16), dp(10));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(name, 22, TEXT, true));
        if (sub != null && !sub.isEmpty()) words.addView(text(sub, 16, SUB, false));
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1f);
        wp.rightMargin = dp(8);
        row.addView(words, wp);
        TextView tick = text(on ? "\u2713" : "", 26, ACCENT_TEXT, true);
        tick.setGravity(Gravity.CENTER);
        row.addView(tick, new LinearLayout.LayoutParams(dp(32), -2));
        String said = sub == null || sub.isEmpty() ? name : name + ", " + sub;
        row.setContentDescription(Words.f(on ? "main_picked_spoken" : "main_not_picked_spoken", said));
        row.setSelected(on);
        row.setBackground(ripple());
        row.setClickable(true);
        row.setOnClickListener(v -> pick.run());
        return row;
    }

    private void pickLanguage(String code) {
        Lang.pick(this, code);   // same process as the service, so its words change too
        recreate();
    }

    /** A switch in a box: its name, a line under it, the switch on the right. */
    private View aboutSwitch(String title, String sub, boolean on, Toggle.OnChange changed) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(title, 19, TEXT, true));
        words.addView(text(sub, 15, SUB, false));
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1f);
        wp.rightMargin = dp(12);
        row.addView(words, wp);
        final Toggle t = new Toggle(this);
        t.setLabel(title);
        t.setOn(on, false);
        t.setOnChange(changed);
        row.addView(t, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
        row.setOnClickListener(x -> t.flip());
        return row;
    }

    /** Silent update check on startup: notifies and offers to install if a newer version is out. */
    private void checkUpdateOnStart() {
        final String have = version();
        Updater.checkOnStart(this, (tag, url, name, err) -> ui.post(() -> {
            if (isFinishing() || isDestroyed() || tag == null || url == null) return;
            if (tag.equals(Updater.dismissedTag)) return;
            showUpdatePrompt(tag, url, name, have);
        }));
    }

    private void showUpdatePrompt(final String tag, final String url, String name, String have) {
        Updater.clearNotification(this);
        boolean[] mine = new boolean[1];
        List<ReleaseNotes.Line> notes = ReleaseNotes.since(Updater.lastFeed, have, tag, Words.t("lang_code"), mine);
        Sheet sh = new Sheet(this, Words.f("update_out", name)).note(Words.f("update_have", have) + inEnglish(notes, mine[0]));
        addNotes(sh, notes);
        addAutoCheckSwitch(sh);
        sh.hint(Words.t("update_hint"));
        sh.button(Words.t("btn_not_now"), false, () -> Updater.dismissedTag = tag)
                .button(Words.t("main_install"), true, () -> runUpdate(url)).show();
    }

    /** The notes are written in English, some also in German (#103): when any of what's shown is
     *  English, that's said up front to anyone using another language. */
    private static String inEnglish(List<ReleaseNotes.Line> notes, boolean translated) {
        return notes.isEmpty() || translated || "en".equals(Words.t("lang_code")) ? "" : "  ·  " + Words.t("update_english");
    }

    /** A release's notes in a box, which scrolls if they're long. */
    private void addNotes(Sheet sh, List<ReleaseNotes.Line> notes) {
        for (ReleaseNotes.Line l : notes) {
            boolean head = l.kind == ReleaseNotes.VERSION || l.kind == ReleaseNotes.HEADING;
            TextView t = text("", l.kind == ReleaseNotes.VERSION ? 24 : head ? 19 : 17, head ? TEXT : 0xFFC9CCD1, head);
            android.text.SpannableString s = new android.text.SpannableString(l.text);
            if (l.kind == ReleaseNotes.BULLET) s.setSpan(new android.text.style.BulletSpan(dp(12), SUB), 0, s.length(), 0);
            t.setText(s);
            t.setLineSpacing(dp(4), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(l.kind == ReleaseNotes.VERSION ? 24 : head ? 18 : 6);
            sh.body().addView(t, lp);
        }
    }

    /** What the version on the car changed (from Check for update, when there's nothing newer). */
    private void whatsNew(List<ReleaseNotes.Line> notes, boolean translated) {
        Sheet sh = new Sheet(this, Words.t("update_new")).note("Nag Killer " + version() + inEnglish(notes, translated));
        addNotes(sh, notes);
        sh.button(Words.t("btn_close"), true, null).show();
    }

    /** The once-per-start check (PR #16, @m1ckyb), off unless switched on. It lives in the boxes
     *  Check for update opens; its tile in About says whether it is on. */
    private void addAutoCheckSwitch(Sheet sh) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        // Side by side: updates need debugging on, so "Keep debugging on"
        // (AdbKeep) lives here too.
        LinearLayout pair = new LinearLayout(this);
        pair.setGravity(Gravity.TOP);
        pair.addView(aboutSwitch(Words.t("main_auto_check"),
                Words.t("main_auto_check_sub"),
                Updater.autoCheck(this), on -> Updater.setAutoCheck(this, on)), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1f);
        second.leftMargin = dp(28);
        pair.addView(aboutSwitch(Words.t("main_adb_keep"),
                Words.t(NagService.adbPermitted(this) ? "main_adb_keep_sub" : "main_adb_keep_sub_nogrant"),
                NagService.adbKeepOn(this), on -> NagService.setAdbKeepOn(this, on)), second);
        sh.body().addView(pair, lp);
    }

    /** On a tap. (The app also goes online for a shared battery test, ShareClient, and for the
     *  once-per-start check if the owner switched it on, Updater.checkOnStart.) */
    private void checkUpdate() {
        android.widget.Toast.makeText(this, Words.t("main_checking_update"), android.widget.Toast.LENGTH_SHORT).show();
        final String have = version();
        Updater.check(this, have, (tag, url, name, err) -> ui.post(() -> {
            if (isFinishing() || isDestroyed()) return;   // the screen was turned or left meanwhile
            if (err != null) {
                updateError(err);
            } else if (tag == null) {
                upToDate();
            } else {
                showUpdatePrompt(tag, url, name, have);
            }
        }));
    }

    /** The check got no answer (the car is offline, GitHub isn't answering). The two switches
     *  are here as well: this is the only place Keep debugging on can be switched off, and
     *  that mustn't wait for a check that gets through. */
    private void updateError(String err) {
        Sheet sh = new Sheet(this, Words.t("main_update")).text(err);
        addAutoCheckSwitch(sh);
        sh.button(Words.t("btn_close"), true, null).show();
    }

    /** That box as it looks with the car offline, for ScreensTest. */
    private void updateErrorPreview() {
        updateError(Words.t("svc_offline"));
    }

    /** "You have the newest", with the two switches (ScreensTest draws it). */
    private void upToDate() {
        Sheet up = new Sheet(this, Words.t("main_up_to_date")).text(Words.f("main_newest_version", version()));
        addAutoCheckSwitch(up);
        boolean[] mine = new boolean[1];
        List<ReleaseNotes.Line> notes = ReleaseNotes.of(Updater.lastFeed, version(), Words.t("lang_code"), mine);
        if (!notes.isEmpty()) up.button(Words.t("update_new"), false, () -> whatsNew(notes, mine[0]));
        up.button(Words.t("btn_close"), true, null).show();
    }

    /** The update box as it looks with a newer version out, for ScreensTest. */
    private void updatePromptPreview() {
        showUpdatePrompt("v9.9.9", "https://github.com/", "Nag Killer 9.9.9", version());
    }

    private void runUpdate(String url) {
        final TextView line = text(Words.t("main_starting"), 20, TEXT, false);
        line.setLineSpacing(dp(5), 1f);
        new Sheet(this, Words.t("main_updating")).view(line).button(Words.t("btn_close"), false, null).show();
        Updater.install(getApplicationContext(), url, new HelperSetup.Progress() {
            @Override
            public void step(final String t) {
                ui.post(() -> line.setText(t));
            }

            @Override
            public void done(boolean ok, String t) {
                step(t);
            }
        });
    }

    // ------------------------------------------------------------ Sealion 5 / D50F test (#63)
    // Test build only, English only: one tester (kosmos5457) on one car. See D50fTest.

    private void d50fSheet() {
        String busy = D50fTest.busy ? (D50fTest.watchUntil > System.currentTimeMillis()
                ? "\n\nThe switch test is running until " + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date(D50fTest.watchUntil)) + "." : "\n\nSomething is still running, give it a moment.") : "";
        new Sheet(this, "Sealion 5 test")
                .text("For testing on the Sealion 5 only, with the car parked in P. Do them in this order:")
                .steps("Read now: the app reads your switches two ways. Nothing is changed.",
                        "Switch test: the app watches for 4 minutes while you flip switches in the car's own settings. Nothing is changed by the app.",
                        "Try off once: one switch off, once, then the app reads it back. Child presence and lane keeping only work after the switch test. If the switch test is still running, Try off ends it first.",
                        "Then About > Car report > Send it, and post the code.")
                .note("Everything goes into the car report." + busy)
                .button("Read now", false, this::d50fRead)
                .button("Switch test", false, this::d50fWatchAsk)
                .button("DMS off once", false, () -> d50fTryAsk(D50fPlan.DMS_SET))
                .button("Lane mode", false, this::d50fLane)
                .button("Child presence off once", false, () -> d50fTryAsk(new D50fPlan.Sw[]{D50fPlan.CPD}))
                .button("Lane keeping off once", false, () -> d50fTryAsk(new D50fPlan.Sw[]{D50fPlan.ELKA}))
                .button((D50fKeep.on(this) ? "Keep off at every start: ON" : "Keep off at every start: off"), false, this::d50fKeepAsk)
                .button("Put warnings back", false, this::d50fBack)
                .button(Words.t("btn_close"), true, null).show();
    }

    /** D63: lane assist. Try once finds out what a write does on this car; the choice is what
     *  Keep off at every start then keeps. */
    private void d50fLane() {
        java.util.Map<Integer, Integer> proven = D50fKeep.laneProofs(this);
        boolean off = proven.containsKey(D50fKeepPlan.LANE_OFF), warn = proven.containsKey(D50fKeepPlan.LANE_WARNING);
        new Sheet(this, "Lane mode")
                .text("Try once, parked in P: the app asks for Off or Warning one time and reads back what the car did. "
                        + "First set lane assist to Both in the car's settings. Warning is proven on a Sealion 5, Off is not yet. Put warnings back sets it to Both again.")
                .text("Then pick what to keep at every start. Proven on this car: Off " + (off ? "yes" : "not yet")
                        + ", Warning only " + (warn ? "yes" : "not yet") + ". Picked: " + D50fKeep.choiceName(D50fKeep.lane(this)) + ".")
                .button("Try Off once", false, () -> d50fLaneAsk(D50fKeepPlan.LANE_OFF))
                .button("Try Warning once", false, () -> d50fLaneAsk(D50fKeepPlan.LANE_WARNING))
                .button("Keep: Off", false, () -> d50fLanePick(D50fKeepPlan.LANE_OFF))
                .button("Keep: Warning only", false, () -> d50fLanePick(D50fKeepPlan.LANE_WARNING))
                .button("Keep: none", false, () -> d50fLanePick(D50fKeepPlan.LANE_LEAVE))
                .button("Back", true, this::d50fSheet).show();
    }

    private void d50fLanePick(int target) {
        D50fKeep.setLane(getApplicationContext(), target);
        d50fLane();
    }

    private void d50fLaneAsk(final int target) {
        String what = target == D50fKeepPlan.LANE_OFF ? "Off" : "Warning";
        new Sheet(this, "Try once")
                .text("The app asks the car for lane assist " + what + " one time, then reads it back after 3 seconds.")
                .note("This is a safety feature, and the car may end up in a different mode than asked. Only try this parked, "
                        + "and check the car's settings afterwards.")
                .button(Words.t("btn_cancel"), false, null)
                .button("I'm parked, try it", true, () -> d50fLaneTry(target)).show();
    }

    private void d50fLaneTry(int target) {
        android.widget.Toast.makeText(this, D50fTest.watchThread != null ? "Ending the switch test, then trying, about 20 seconds..."
                : "Trying, about 5 seconds...", android.widget.Toast.LENGTH_LONG).show();
        boolean started = D50fTest.tryLane(getApplicationContext(), target, new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String result) {
                ui.post(() -> d50fText("Result", result + "\n\nNow check the car's own settings, then make the car report."));
            }
        });
        if (!started) android.widget.Toast.makeText(this, "Something is still running, try again in a moment",
                android.widget.Toast.LENGTH_LONG).show();
    }

    /** D63: keep the switches Try off once proved off, off at every start. */
    private void d50fKeepAsk() {
        final android.content.Context c = getApplicationContext();
        if (D50fKeep.on(c)) {
            D50fKeep.set(c, false);
            d50fText("Keep off at every start", "Off. The app won't change anything at the next start.");
            return;
        }
        java.util.Map<String, D50fKeepPlan.Proof> p = D50fKeep.proofs(c);
        final int lane = D50fKeep.lane(c);
        boolean laneProven = D50fKeep.laneProofs(c).containsKey(lane);
        if (p.isEmpty() && !laneProven) {
            d50fText("Keep off at every start", "Nothing to keep off yet. Use the Try off once buttons first, parked: only switches that read back off on this car are kept off.");
            return;
        }
        StringBuilder names = new StringBuilder();
        for (D50fPlan.Sw s : D50fPlan.ALL) if (p.containsKey(s.key)) names.append("\n- ").append(s.label);
        if (laneProven) names.append("\n- Lane assist: ").append(D50fKeep.choiceName(lane));
        new Sheet(this, "Keep off at every start")
                .text("At every start the app sets these again, the way Try once did on this car:" + names)
                .note("Only while parked, and each one is read back. Put warnings back turns this off. Everything goes into the car report.")
                .button("Turn it on", true, () -> {
                    D50fKeep.set(c, true);
                    NagService.sync(c);
                    d50fText("Keep off at every start", "On. Turn the car off and on again, wait a minute in P, then check the car's settings and send a car report.");
                })
                .button("Back", false, this::d50fSheet).show();
    }

    private void d50fText(String title, String body) {
        if (isFinishing() || isDestroyed()) return;
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(13);
        t.setTextColor(TEXT);
        t.setTextIsSelectable(true);
        t.setText(body);
        new Sheet(this, title).view(t).button("Back", false, this::d50fSheet)
                .button(Words.t("btn_close"), true, null).show();
    }

    private void d50fRead() {
        android.widget.Toast.makeText(this, "Reading, about 10 seconds...", android.widget.Toast.LENGTH_SHORT).show();
        final android.content.Context c = getApplicationContext();
        new Thread(() -> {
            String r;
            try {
                r = D50fTest.readNow(c, true);
            } catch (Throwable t) {
                r = "read failed: " + t;
            }
            D50fTest.log(c, "read now:\n" + r);
            final String body = r;
            ui.post(() -> d50fText("What the app reads", body));
        }, "d50f-read").start();
    }

    private void d50fWatchAsk() {
        new Sheet(this, "Switch test")
                .text("Tap Start, then go to the car's settings and do this, waiting about 10 seconds after each tap:")
                .steps("Cabin Perception: Fatigue Driving Warning off, wait, back on.",
                        "Distraction Driving Warning off, wait, back on.",
                        "Voice Broadcast Reminder on, wait, back off.",
                        "Driver Monitoring System off, wait. Note what the other three did. Then back on (and the others, if they went off).",
                        "Child Presence Detection: Off, wait, Delay, wait, On.",
                        "ADAS > Safety Assist: Emergency Lane Keeping Assist off, wait, back on.")
                .note("It takes about 3 minutes; the app watches for 4. Then come back and make the car report. If you do anything in a different order, just write down what you did and roughly when.")
                .button(Words.t("btn_cancel"), false, null)
                .button("Start", true, () -> {
                    boolean ok = D50fTest.startWatch(getApplicationContext());
                    android.widget.Toast.makeText(this, ok ? "Switch test running for 4 minutes: go to the car's settings now"
                            : "Something is still running, try again in a moment", android.widget.Toast.LENGTH_LONG).show();
                }).show();
    }

    private void d50fTryAsk(final D50fPlan.Sw[] set) {
        boolean safety = set.length == 1 && (set[0] == D50fPlan.CPD || set[0] == D50fPlan.ELKA);
        String what = set.length > 1 ? "Driver monitoring (fatigue, distraction, then the main switch)" : set[0].label;
        new Sheet(this, "Try off once")
                .text(what + " gets switched off once, then the app reads it back for 6 seconds.")
                .note((safety ? "This is a safety feature. Only try this parked, and switch it back on in the car's settings if you want it. "
                        : "") + "It only does this parked, in P. The car may switch it back on at the next start; that's expected.")
                .button(Words.t("btn_cancel"), false, null)
                .button("I'm parked, try it", true, () -> d50fTry(set)).show();
    }

    private void d50fTry(D50fPlan.Sw[] set) {
        final android.content.Context c = getApplicationContext();
        android.widget.Toast.makeText(this, D50fTest.watchThread != null ? "Ending the switch test, then trying, about 20 seconds..."
                : "Trying, about 10 seconds...", android.widget.Toast.LENGTH_LONG).show();
        boolean started = D50fTest.tryOff(c, set, true, new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String result) {
                ui.post(() -> d50fText("Result", result + "\n\nNow check the car's own settings, then make the car report."));
            }
        });
        if (!started) android.widget.Toast.makeText(this, "Something is still running, try again in a moment",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private void d50fBack() {
        boolean started = D50fTest.putBack(getApplicationContext(), new D50fTest.Progress() {
            @Override
            public void step(String s) {
            }

            @Override
            public void done(String result) {
                ui.post(() -> d50fText("Put back", result));
            }
        });
        if (!started) android.widget.Toast.makeText(this, "Something is still running, try again in a moment",
                android.widget.Toast.LENGTH_LONG).show();
    }

    /** Credit lines the licences of bundled pictures ask for (empty when none is bundled). */
    static final String CREDITS = "Car picture: adapted from a photo by M 93, Wikimedia Commons, CC BY-SA 3.0 DE.";

    private boolean reportBusy;

    /** Builds the car report off the main thread, then shows it (people photograph it or
     *  adb pull the file and paste it into a GitHub issue). */
    private void runReport() {
        if (reportBusy) return;
        reportBusy = true;
        android.widget.Toast.makeText(this, Words.t("main_making_report"), android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String[] r = CarReport.make(getApplicationContext());
            ui.post(() -> {
                reportBusy = false;
                if (isFinishing() || isDestroyed()) return;
                TextView t = new TextView(this);
                t.setTypeface(Typeface.MONOSPACE);
                t.setTextSize(13);
                t.setTextColor(TEXT);
                t.setTextIsSelectable(true);
                t.setPadding(dp(24), dp(16), dp(24), dp(16));
                t.setText(r[0] + "\n" + Words.f("main_report_saved", r[1], "adb pull " + r[1]));
                t.setPadding(0, 0, 0, 0);
                final String full = r.length > 2 ? r[2] : r[0];
                Sheet sh = new Sheet(this, Words.t("main_car_report"));
                sh.body().addView(dailySwitch(), new LinearLayout.LayoutParams(-1, -2));
                // the anonymous car ID the report carries, and a new one
                sh.view(t).button(Words.t("main_car_id_reset"), false, this::carIdSheet)
                        .button(Words.t("btn_close"), false, null)
                        .button(Words.t("main_report_send"), true, () -> confirmSendReport(full)).show();
            });
        }, "naglab-report").start();
    }

    /** Daily car report (DailyReport): the switch, above the report. Off unless the owner turns
     *  it on; then one report a day for a week, and it turns itself off. */
    View dailySwitch() {
        Object[] st = ShareClient.dailyState(this);
        long until = (Long) st[0];
        String last = (String) st[1];
        boolean on = DailyReport.on(until, System.currentTimeMillis());
        String when = on ? Trips.dateShown(until, java.util.Calendar.getInstance()) : null;
        String sub = !on ? Words.t("daily_sub_off")
                : last == null ? Words.f("daily_sub_on", when) : Words.f("daily_sub_last", when, last);
        return aboutSwitch(Words.t("daily_switch"), sub, on, v -> ShareClient.setDaily(this, v));
    }

    /** The daily switch on its own, without making a report first
     *  (adb shell am start -n au.jaso.naglab/.MainActivity --ez daily true). */
    void dailyBox() {
        Sheet sh = new Sheet(this, Words.t("daily_title"));
        sh.body().addView(dailySwitch(), new LinearLayout.LayoutParams(-1, -2));
        sh.note(Words.t("daily_ask_note")).button(Words.t("btn_close"), true, null).show();
    }

    /** Asked once, on a test build, when the app is opened parked: would they send a report a
     *  day for a week? Nothing is sent unless they say yes. */
    void askDaily() {
        android.content.SharedPreferences p = getSharedPreferences(NagService.PREFS, MODE_PRIVATE);
        p.edit().putBoolean(DailyReport.KEY_ASKED, true).apply();
        new Sheet(this, Words.t("daily_ask_title")).text(Words.t("daily_ask_body"))
                .note(Words.t("daily_ask_note"))
                .button(Words.t("daily_ask_no"), false, () -> android.util.Log.w(DmsClient.TAG, "daily report: owner said no"))
                .button(Words.t("daily_ask_yes"), true, () -> ShareClient.setDaily(this, true)).show();
    }

    private void maybeAskDaily() {
        android.content.SharedPreferences p = getSharedPreferences(NagService.PREFS, MODE_PRIVATE);
        if (!DailyReport.ask(version(), p.getBoolean(DailyReport.KEY_ASKED, false))) return;
        ui.postDelayed(() -> {
            if (!resumed || isFinishing() || isDestroyed()) return;
            Trips.Reading r = NagService.live;
            if (r != null && r.moving()) return;   // not while driving: asked another time
            askDaily();
        }, 2500);
    }

    /** Send the report the owner has just been shown, on their say-so: it is never sent by itself. */
    private void confirmSendReport(final String full) {
        new Sheet(this, Words.t("main_report_send_title")).text(Words.t("main_report_send_body"))
                .button(Words.t("btn_cancel"), false, null)
                .button(Words.t("main_report_send_go"), true, () -> sendReport(full)).show();
    }

    private void sendReport(final String full) {
        if (reportBusy) return;
        reportBusy = true;
        android.widget.Toast.makeText(this, Words.t("main_report_sending"), android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final String code = ShareClient.sendReport(getApplicationContext(), full);
            ui.post(() -> {
                reportBusy = false;
                if (isFinishing() || isDestroyed()) return;
                Sheet sh;
                if (code == null) {
                    sh = new Sheet(this, Words.t("main_report_send_title")).text(Words.t("main_report_send_offline"));
                } else if (code.isEmpty()) {
                    sh = new Sheet(this, Words.t("main_report_send_title")).text(Words.t("main_report_send_refused"));
                } else {
                    sh = new Sheet(this, Words.t("main_report_sent_title")).text(Words.t("main_report_sent_body"))
                            .big(code).note(Words.t("main_report_sent_note"));
                }
                sh.button(Words.t("btn_close"), true, null).show();
            });
        }, "naglab-report-send").start();
    }

    LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, dp(24)));
        c.setClipToOutline(true);   // row press ripple stays inside the rounded corners
        return c;
    }

    /** Safety systems: ask once before keeping one off. */
    private void confirmSafety(final String nag, final Toggle t) {
        Nag n = Nag.get(nag);
        new Sheet(this, n.confirmTitle()).text(n.confirm()).button(Words.t("btn_cancel"), true, null)
                .button(Words.t("main_keep_it_off"), false, () -> {
                    t.setOn(true, true);
                    NagService.setKilled(this, nag, true);
                    render();
                }).show();
    }


    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        if (i != null && i.hasExtra("tab")) {   // for screenshots: am start ... --ei tab 2
            showTab(i.getIntExtra("tab", TAB_NAGS));
            i.removeExtra("tab");   // a rebuilt activity (screen turned) keeps the tab it was on
        }
        if (i != null && i.getBooleanExtra("live", false)) {   // the mini window's tap (LiveMini.open)
            i.removeExtra("live");
            startActivity(new Intent(this, LiveActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        }
        if (i != null && i.getBooleanExtra("report", false)) {
            i.removeExtra("report");
            runReport();   // adb shell am start -n au.jaso.naglab/.MainActivity --ez report true
        }
        if (i != null && i.hasExtra("preheat")) {   // adb shell am start ... --ei preheat 1 (or 2): the dash sign for 60 s
            NagService.previewPreheat(i.getIntExtra("preheat", 0));
            i.removeExtra("preheat");
        }
        // parked: --ei sidecam 1 (left) or 2 (right) shows that camera on the dash for 20 s.
        // Nothing here may set anything: any app on the car can send this page an extra.
        if (i != null && i.hasExtra("sidecam")) {
            NagService.previewSideCam(i.getIntExtra("sidecam", 0));
            i.removeExtra("sidecam");
        }
        if (i != null && i.getBooleanExtra("daily", false)) {   // only shows the box: the owner taps
            i.removeExtra("daily");
            dailyBox();
        }
        if (i != null && i.getBooleanExtra(Updater.EXTRA_UPDATE_PROMPT, false)) {
            i.removeExtra(Updater.EXTRA_UPDATE_PROMPT);
            if (Updater.pendingTag != null && Updater.pendingUrl != null) {
                showUpdatePrompt(Updater.pendingTag, Updater.pendingUrl, Updater.pendingName, version());
            } else if (Updater.autoCheck(this)) {
                // The notification outlived the app (the car was off in between). Only with the
                // at-start check switched on: this screen can be opened by any app on the car,
                // and the app doesn't go online on another app's say-so.
                checkUpdate();
            }
        }
        if (i != null && i.hasExtra("enable")) {
            NagService.setEnabled(this, i.getBooleanExtra("enable", false));
            i.removeExtra("enable");   // a recreated activity must not re-apply a stale extra
        } else {
            NagService.sync(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        NagService.uiOpen = true;
        resumed = true;
        NagService.tripsVisible = liveTab();
        resumedWall = System.currentTimeMillis();
        connectingSince = 0;
        NagService.sync(this);   // live car states while the screen is open
        ui.post(refresh);
        maybeAskDaily();
        // Opening the app after a screen reboot: try to bring the helper back by itself.
        if (!autoTried && NagService.shouldRun(this) && !HelperPing.isAlive(this)) {
            autoTried = true;
            ui.postDelayed(() -> {
                if (!HelperPing.isAlive(MainActivity.this)) startHelper();
            }, 4000);   // a running watchdog pings within ~2 s of restarting us
        }
        // A helper that runs hides its line, so a key the car never allowed needs its own look
        // (D65). A moment later: coming back from the car's own Allow box also lands here.
        ui.postDelayed(() -> {
            if (resumed && HelperPing.isAlive(MainActivity.this)) HelperSetup.checkKey(this, () -> ui.post(this::render));
        }, 1500);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refresh);
        NagService.uiOpen = false;
        resumed = false;
        NagService.tripsVisible = false;
        if (battery != null) battery.closeReport();
        backup.close();   // and the backup's
        if (trips != null) trips.closeTax();   // same for the FBT year's Tax time box   // the report is only served while its box is up
        NagService.sync(this);   // stops the service again if nothing else needs it
        SettingsBackup.saveSoon(this);   // a fresh copy for the remover (service visits)
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        // A box left open when the screen is rebuilt (turned upright, say) never gets its
        // dismiss call, so its 5-second "what Auto does now" refresh would run on for good,
        // holding this dead screen. Nothing queued for it is worth keeping.
        ui.removeCallbacksAndMessages(null);
        // ...and a More colours box that went with it would leave its colour on trial in the
        // cabin: the cabin gets the colour it had (nothing is sent when none was on trial)
        NagService.lightBack(this);
        super.onDestroy();
    }

    private void startHelper() {
        boolean started = HelperSetup.start(this, true, new HelperSetup.Progress() {
            @Override
            public void step(final String text) {
                ui.post(() -> {
                    helperMsg = text;
                    render();
                });
            }

            @Override
            public void done(boolean ok, String text) {
                step(text);
            }
        });
        if (!started) helperMsg = Words.t("main_helper_already");
        render();
    }

    /** True from a big-button tap until the service reports back (or gives up). */
    private boolean working() {
        long now = System.currentTimeMillis();
        return killSentWall > 0 && NagService.lastSummaryWall < killSentWall
                && now - killSentWall < KILL_TIMEOUT_MS;
    }

    /** The screen has been open long enough that "no reading" means no reading, not "still
     *  connecting". */
    private boolean settled() {
        return System.currentTimeMillis() - resumedWall > CONNECT_TIMEOUT_MS;
    }

    /** What the car says for one nag, as a word. Grey when things are as the owner chose; orange
     *  "Back on" only for a nag that is kept off and on anyway. st: 1 on, 0 off, -1 no reading. */
    private void setState(String nag, int st, boolean kept) {
        TextView s = states.get(nag);
        boolean back = kept && st == 1;
        s.setText(st < 0 ? (settled() ? Words.t("main_no_reading") : "...") : back ? Words.t("main_back_on")
                : st == 0 ? Words.t(kept ? "nags_kept_off" : "off") : Words.t("on"));
        s.setTextColor(back ? ACCENT_TEXT : kept && st == 0 ? TEXT : SUB);
        s.setTypeface(Typeface.create(back ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    }

    /** The battery and range beside the menu, and the helper's line. On every page. */
    private void renderShell() {
        renderFoot();
        // the key line and the coffee line both stay up: the rows above give them the room
        boolean both = helperLine.getVisibility() == View.VISIBLE && tipLine != null && tipLine.getVisibility() == View.VISIBLE;
        for (View e : menuRows) {
            int want = dp(both ? MENU_ROW_TIGHT : MENU_ROW);
            if (e.getLayoutParams().height == want) continue;
            e.getLayoutParams().height = want;
            e.requestLayout();
        }
    }

    /** The side menu's rows, dp; tighter while the key line and the coffee line are both up. */
    private static final int MENU_ROW = 54, MENU_ROW_TIGHT = 40;
    private final List<View> menuRows = new ArrayList<>();

    private void renderFoot() {
        Trips.Reading r = NagService.live;
        int soc = r == null ? -1 : r.soc;
        menuPct.setText(soc < 0 ? "–" : soc + "%");
        // The car's own figure on the % row; the from-your-driving figure (#51) on its own line.
        menuRange.setText(r != null && r.range >= 0 ? r.range + " " + Words.t("unit_km") : "");
        // A plug-in hybrid (Shark 6, #57) has no real-range figure; its line is the fuel side.
        String fuel = r == null ? null : r.fuelLine();
        int realKm = r == null || fuel != null ? -1 : NagService.realRangeKm(this);
        String second = fuel != null ? fuel : realKm >= 0 ? Words.f("batt_range_real", realKm) : "";
        menuReal.setText(second);
        menuReal.setVisibility(second.isEmpty() ? View.GONE : View.VISIBLE);
        if (menuBar != null) {
            boolean charging = BatteryScreen.chargingNow(r) && battery != null;
            menuBar.setLow(!charging && soc >= 0 && soc <= BatteryScreen.LOW_PCT);
            menuBar.set(charging ? battery.chargeFrom(soc) : -1, Math.max(0, soc), charging);
        }
        // Since 0.6 the notification-listener grant brings the app back on its own; the shell
        // helper is the fast path. So a dead helper is only amber when that grant is missing too:
        // a working install must not look broken after every overnight head-unit reboot.
        boolean alive = HelperPing.isAlive(this);
        if (alive && HelperSetup.keyRefused) {
            helperLine.setText(HelperSetup.isBusy() ? (helperMsg != null ? helperMsg : "...")
                    : Words.t(HelperSetup.portClosed ? "svc_helper_debug_off" : "main_helper_key"));
            helperLine.setTextColor(WARN);
            helperLine.setVisibility(View.VISIBLE);
            if (tipLine != null) tipLine.setVisibility(tipHidden(this) ? View.GONE : View.VISIBLE);
            return;
        }
        if (alive) {
            helperLine.setVisibility(View.GONE);
            if (tipLine != null) tipLine.setVisibility(tipHidden(this) ? View.GONE : View.VISIBLE);
            return;
        }
        boolean listener = listenerGranted();
        String msg = HelperSetup.isBusy() ? Words.f("main_helper_starting", helperMsg != null ? helperMsg : "...")
                : helperMsg != null ? helperMsg
                : listener ? Words.t("main_helper_off")
                : Words.t("main_helper_not_running");
        helperLine.setText(msg);
        helperLine.setTextColor(listener ? SUB : WARN);
        helperLine.setVisibility(View.VISIBLE);
        if (tipLine != null) tipLine.setVisibility(View.GONE);   // the warning matters more (#73)
    }

    /** Headline and subline change with a short crossfade, so a state change is visible
     *  rather than a snap. Repeated renders with the same text do nothing. */
    private void fadeTo(final TextView v, final String want, final int color, boolean isHeadline) {
        String cur = isHeadline ? headlineWant : sublineWant;
        if (isHeadline) headlineWant = want;
        else sublineWant = want;
        if (want.equals(cur)) {
            v.setTextColor(color);
            return;
        }
        if (cur == null) {   // first paint
            v.setText(want);
            v.setTextColor(color);
            return;
        }
        v.animate().cancel();
        v.animate().alpha(0f).setDuration(FADE_MS / 2).withEndAction(() -> {
            v.setText(want);
            v.setTextColor(color);
            v.animate().alpha(1f).setDuration(FADE_MS / 2);
        });
    }

    void render() {
        renderShell();
        if ((tab == TAB_BATTERY || tab == TAB_HEALTH) && battery != null) {
            battery.render();
            return;
        }
        if (tab == TAB_TRIPS && trips != null) {
            trips.render();
            return;   // the Nags views aren't on screen; skip their work
        }
        if (tab == TAB_START) {
            startup.render();
            return;
        }
        boolean connected = NagService.connected;
        boolean working = working();
        long now = System.currentTimeMillis();

        // Rows first: what the car says, and the Keep off switch.
        boolean adasKnown = NagService.lane != Integer.MIN_VALUE;
        List<String> kept = new ArrayList<>(), fixing = new ArrayList<>(), unknown = new ArrayList<>();
        backOn.clear();
        for (String n : NagService.NAGS) {
            boolean k = NagService.killed(this, n);
            int st = NagService.NAG_DMS.equals(n) && (!connected || NagService.dms < 0) ? -1 : NagService.state(n);
            toggles.get(n).setOn(k, false);
            setState(n, st, k);
            if (k && st == 1) {
                fixing.add(NagService.label(n));
                backOn.add(n);
            } else if (k && st < 0) {
                unknown.add(NagService.label(n));
            } else if (k) {
                kept.add(NagService.label(n));
            }
        }
        String cpdSub = Nag.get(Nag.CPD).sub();
        subs.get(NagService.NAG_LANE).setText(laneSub());
        subs.get(NagService.NAG_CPD).setText(NagService.cpd == 1 ? Words.f("main_sub_mode", cpdSub,
                NagService.cpdRaw == AdasClient.CPD_DELAY ? Words.t("main_cpd_delay") : Words.t("main_cpd_standard")) : cpdSub);

        // The headline, measured against what the owner asked for, not against "everything".
        int keptCount = kept.size() + fixing.size() + unknown.size();
        // one of the two services still binding: wait rather than flash "Can't read"
        boolean binding = !connected || !adasKnown;
        boolean waiting = !NagService.running || (!connected && !adasKnown)
                || (binding && fixing.isEmpty() && !unknown.isEmpty());
        if (waiting) {
            if (connectingSince == 0) connectingSince = now;
        } else {
            connectingSince = 0;
        }
        boolean timedOut = waiting && now - connectingSince > CONNECT_TIMEOUT_MS;
        boolean showKill = false;
        unreachable = false;
        if (waiting && !timedOut) {
            fadeTo(headline, Words.t("main_connecting"), TEXT, true);
            fadeTo(subline, Words.t("main_talking"), SUB, false);
        } else if (!connected && !adasKnown) {
            // 20 s and neither BYD service answered: say so instead of spinning forever
            fadeTo(headline, Words.t("main_cant_reach"), WARN, true);
            // Not a dead end: owners of other models land here first, and a car report is what
            // tells us whether their car can be supported.
            fadeTo(subline, Words.t("main_cant_reach_sub"), SUB, false);
            unreachable = true;
        } else if (!fixing.isEmpty()) {
            boolean one = fixing.size() == 1;
            fadeTo(headline, Words.f("main_n_back_on", fixing.size()), ACCENT_TEXT, true);
            // which ones: the orange "Back on" in their rows. One line, so the rows don't move.
            fadeTo(subline, one ? Words.t("main_back_on_sub_one") : Words.t("main_back_on_sub_many"), SUB, false);
            showKill = true;
        } else if (keptCount == 0) {
            fadeTo(headline, Words.t("main_nothing_kept"), TEXT, true);
            fadeTo(subline, Words.t("main_nothing_kept_sub"), SUB, false);
        } else if (!unknown.isEmpty()) {
            // kept off but the car gives no reading (not fitted, or no answer): say so, don't guess
            fadeTo(headline, Words.t("main_cant_read"), WARN, true);
            fadeTo(subline, Words.f("main_cant_read_sub", TextUtils.join(", ", unknown)), SUB, false);
        } else {
            int fixes = NagService.fixCount;
            fadeTo(headline, Words.t("main_all_set"), TEXT, true);
            // the app's clock: "2:05 pm", or "14:05" in a language that doesn't use am and pm
            String last = fixes > 0 ? Trips.clock(NagService.lastFixWall, java.util.Calendar.getInstance()) : "";
            fadeTo(subline, Words.f("main_kept_off_n", keptCount)
                    + (fixes > 0 ? " " + (fixes == 1 ? Words.f("main_fixed_once", last)
                    : Words.f("main_fixed_n", fixes, last)) : ""), SUB, false);
        }
        killBtn.setVisibility(showKill ? View.VISIBLE : View.GONE);
        killBtn.setText(working ? Words.t("main_switching_off") : Words.t("main_switch_off_now"));
        if (unreachable && !subline.hasOnClickListeners()) subline.setOnClickListener(v -> {
            if (unreachable) runReport();
        });

        if (rackValue != null) {
            boolean rack = NagService.rackOn(this);
            rackValue.setText(rack ? Words.t("rack_on_drive") : Words.t("rack_card_sub"));
            rackValue.setTextColor(rack ? ACCENT_TEXT : SUB);   // a safety system off for this drive: orange
        }

        // Quick button row
        int inSet = NagService.buttonSet(this).size();
        if (!QuickButton.wanted(this)) {
            // Never switched on: nothing needs the owner, so no amber (orange/amber = attention).
            quickSub.setText(Words.t("off"));
            quickSub.setTextColor(SUB);
        } else if (!QuickButton.allowed(this)) {
            quickSub.setText(Words.t("main_quick_needs_setup"));
            quickSub.setTextColor(WARN);
        } else {
            quickSub.setText(!QuickButton.wanted(this) ? Words.t("off")
                    : inSet == 0 ? Words.t("main_quick_nothing_picked")
                    : inSet == 1 ? Words.t("main_quick_one_nag") : Words.f("main_quick_n_nags", inSet));
            quickSub.setTextColor(SUB);
        }
    }

    /** The revive hook (NagListener) is granted: the system restarts the app after BYD's
     *  force-stop and after a head-unit reboot, with or without the shell helper. */
    private boolean listenerGranted() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            return nm != null && nm.isNotificationListenerAccessGranted(
                    new ComponentName(this, NagListener.class));
        } catch (Throwable t) {
            return false;
        }
    }
}
