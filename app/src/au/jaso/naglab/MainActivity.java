package au.jaso.naglab;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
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
    static final int WARN = 0xFFF2B65A;       // needs attention (9.4:1), always with a word or "!"

    /** "Connecting" / "..." give up after this and say so (unsupported car, service missing). */
    private static final long CONNECT_TIMEOUT_MS = 20_000;
    private static final long FADE_MS = 150;
    private static final String REPO = "github.com/jasoisjaso/byd-nag-killer";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView headline, subline, killBtn;
    /** "Can't reach the car" is showing: the line under it opens a car report. */
    private boolean unreachable;
    private String headlineWant, sublineWant;
    private final Map<String, Toggle> toggles = new HashMap<>();
    private final Map<String, TextView> states = new HashMap<>(), subs = new HashMap<>();
    /** The nags kept off that the car has switched back on (what "Switch off now" acts on). */
    private final List<String> backOn = new ArrayList<>();
    private TextView quickSub, helperLine;
    private TextView menuPct, menuRange;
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
    private StateListDrawable buttonBg(int normal, int pressed, int disabled, float radius, int stroke) {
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
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        // The car's screen turns. Upright it is about 720 dp wide: the menu becomes a row of
        // icons along the bottom and pages stack; the activity is rebuilt on every turn, so this
        // is decided here once.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        portrait = dm.heightPixels > dm.widthPixels;

        nagsView = buildNags();
        startView = buildStartup();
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
            outer.addView(buildMenu(), new LinearLayout.LayoutParams(dp(MENU_W), -1));
            content.setPadding(dp(37), dp(24), dp(43), dp(8));
            outer.addView(content, new LinearLayout.LayoutParams(0, -1, 1f));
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
    private static final String[] MENU_NAMES = {"Nags", "Start-up", "Trips", "Charging", "Health"};
    private static final int[] MENU_GLYPHS = {Glyph.NAGS, Glyph.START, Glyph.TRIPS, Glyph.CHARGING, Glyph.HEALTH};
    private static final int MENU_W = 252;
    private BatteryScreen battery;
    private TripsScreen trips;
    private View nagsView, startView;
    private final LinearLayout[] entries = new LinearLayout[MENU.length];
    private final Glyph[] glyphs = new Glyph[MENU.length];
    private final TextView[] entryNames = new TextView[MENU.length];
    private int tab = TAB_NAGS;
    /** The screen is upright (taller than wide). */
    boolean portrait;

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
    private ScrollView page(View inside) {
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
        row.addView(personButton(), new LinearLayout.LayoutParams(dp(36), dp(36)));
        return row;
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
        f.setContentDescription("Driver profiles: add a driver");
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
        pill.setContentDescription("Driving: " + Drivers.name(this, n) + ". Tap to change driver.");
        pill.setOnClickListener(v -> driverSheet());
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.addView(pill, new LinearLayout.LayoutParams(-1, dp(40)));
        return wrap;
    }

    /** The page label, and with two drivers whose settings these are: "NAGS · ● JASO'S SETTINGS". */
    private View ownerEyebrow(String label) {
        if (!Drivers.two(this)) return eyebrow(label);
        int n = Drivers.current(this);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(eyebrow(label));
        TextView sep = eyebrow("  \u00B7  ");
        row.addView(sep);
        View dot = new View(this);
        dot.setBackground(round(Drivers.colour(this, n), dp(4)));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(9), dp(9));
        dl.rightMargin = dp(7);
        row.addView(dot, dl);
        row.addView(eyebrow(DriverKeys.possessive(Drivers.name(this, n)).toUpperCase(java.util.Locale.ROOT) + " SETTINGS"));
        return row;
    }

    /** Who's driving: the two drivers (or the one, and Add driver), the driver button switch,
     *  and Edit drivers. */
    void driverSheet() {
        final boolean two = Drivers.two(this);
        final Sheet sh = new Sheet(this, two ? "Who's driving" : "Driver profiles");
        if (!two) {
            sh.note("Add a second driver and each of you keeps your own seat position, seat heat, "
                    + "nags kept off, quick button and start-up apps. Switch with one tap.");
        }
        final Sheet[] self = {sh};
        LinearLayout t = DriverOverlay.tiles(this, n -> {
            self[0].dismiss();
            if (n != Drivers.current(this)) {
                NagService.switchDriver(this, n, "app");
                ui.postDelayed(this::recreate, 150);
            }
        }, () -> {
            self[0].dismiss();
            addDriverSheet();
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(168));
        tp.topMargin = dp(two ? 0 : 6);
        sh.body().addView(t, tp);
        if (two) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(56));
            TextView tt = text("Driver button", 18, TEXT, true);
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(tt);
            words.addView(text("Floats over the map. Tap it to change driver.", 15, SUB, false));
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            final Toggle tg = new Toggle(this);
            tg.setLabel("Driver button");
            tg.setOn(Drivers.buttonWanted(this), false);
            tg.setOnChange(on -> Drivers.setButton(this, on));
            row.addView(tg, new LinearLayout.LayoutParams(dp(56), dp(30)));
            row.setClickable(true);
            row.setOnClickListener(v -> tg.flip());
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(14);
            sh.body().addView(row, rp);
            final int cur = Drivers.current(this);
            sh.button("Save seat", false, () -> NagService.saveSeat(cur, result -> new Sheet(this,
                    result == NagService.MOVE_SENT ? "Saved as " + seatName(cur) : "Seat not saved")
                    .text(result == NagService.MOVE_SENT
                            ? "Switching to " + Drivers.name(this, cur) + " moves the seat here."
                            : result == NagService.MOVE_NOT_PARKED ? "Put the car in Park first, then try again."
                            : "The car didn't answer. Try again.")
                    .button("OK", true, null).show()));
            sh.button("Edit drivers", false, this::editDriversSheet);
        }
        sh.button("Done", true, null).show();
    }

    /** One name field, 2 rows of 4 colour presets, plus an optional custom #RRGGBB hex box.
     *  Returns {nameField, chosenIndexHolder, customHexField}. */
    private Object[] nameAndColour(LinearLayout into, String label, String name, int colour, String customHex) {
        into.addView(eyebrow(label));
        final android.widget.EditText f = new android.widget.EditText(this);
        f.setText(name);
        f.setSingleLine(true);
        f.setTextSize(22);
        f.setTextColor(TEXT);
        f.setHint("Name");
        f.setHintTextColor(SUB);
        f.setPadding(dp(16), 0, dp(16), 0);
        f.setBackground(round(RAISED, dp(10)));
        f.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        f.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16)});
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, dp(56));
        fl.topMargin = dp(8);
        into.addView(f, fl);
        final int[] chosen = {colour};
        final android.widget.EditText hexBox = new android.widget.EditText(this);
        final View hexSwatch = new View(this);
        final LinearLayout dotsWrap = new LinearLayout(this);
        dotsWrap.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            String curHex = DriverKeys.cleanHex(hexBox.getText().toString());
            boolean hasCustom = !curHex.isEmpty();
            dotsWrap.removeAllViews();
            LinearLayout row = null;
            for (int i = 0; i < DriverKeys.COLOURS.length; i++) {
                if (i % 8 == 0) {
                    row = new LinearLayout(this);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
                    if (i > 0) rlp.topMargin = dp(8);
                    dotsWrap.addView(row, rlp);
                }
                final int ci = i;
                View d = new View(this);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(DriverKeys.COLOURS[i]);
                if (!hasCustom && i == chosen[0]) g.setStroke(dp(3), ci >= 14 ? ACCENT : TEXT);
                d.setBackground(g);
                d.setContentDescription(DriverKeys.COLOUR_NAMES[i] + (!hasCustom && i == chosen[0] ? ", chosen" : ""));
                d.setClickable(true);
                d.setOnClickListener(v -> {
                    chosen[0] = ci;
                    if (hexBox.getText().length() > 0) hexBox.setText("");
                    paint[0].run();
                    if (Drivers.ambientSync(this)) NagService.applyAmbientColor(this, ci);
                });
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(36), dp(36));
                if (i % 8 > 0) dl.leftMargin = dp(8);
                row.addView(d, dl);
            }
            GradientDrawable sg = new GradientDrawable();
            sg.setShape(GradientDrawable.OVAL);
            sg.setColor(hasCustom ? DriverKeys.parseHex(curHex)
                    : DriverKeys.COLOURS[chosen[0] >= 0 && chosen[0] < DriverKeys.COLOURS.length ? chosen[0] : 0]);
            if (hasCustom) sg.setStroke(dp(3), TEXT);
            hexSwatch.setBackground(sg);
        };
        hexBox.setText(DriverKeys.cleanHex(customHex));
        hexBox.setSingleLine(true);
        hexBox.setTextSize(16);
        hexBox.setTextColor(TEXT);
        hexBox.setHint("Custom #RRGGBB");
        hexBox.setHintTextColor(SUB);
        hexBox.setPadding(dp(12), 0, dp(12), 0);
        hexBox.setBackground(round(RAISED, dp(8)));
        hexBox.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        hexBox.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
        hexBox.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) { paint[0].run(); }
        });
        paint[0].run();
        LinearLayout.LayoutParams dpl = new LinearLayout.LayoutParams(-2, -2);
        dpl.topMargin = dp(12);
        into.addView(dotsWrap, dpl);
        return new Object[]{f, chosen, hexBox};
    }

    private void addDriverSheet() {
        final Sheet sh = new Sheet(this, "Add a driver");
        sh.note("Starts with the same settings as you, except safety systems: those stay on until "
                + "the new driver chooses to keep them off. Each of you changes your own after that.");
        LinearLayout cols = new LinearLayout(this);
        LinearLayout a = new LinearLayout(this), b = new LinearLayout(this);
        a.setOrientation(LinearLayout.VERTICAL);
        b.setOrientation(LinearLayout.VERTICAL);
        final Object[] you = nameAndColour(a, "YOU", Drivers.named(this, 1) ? Drivers.name(this, 1) : "",
                Drivers.colourIndex(this, 1), Drivers.customColourHex(this, 1));
        final Object[] them = nameAndColour(b, "NEW DRIVER", "", 3, "");
        cols.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
        bl.leftMargin = dp(28);
        cols.addView(b, bl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = dp(14);
        sh.body().addView(cols, cl);
        sh.note("Seat: when the new driver first takes over, set the seat their way and tap Save seat. "
                + "After that, switching driver moves the seat for you.");
        sh.button("Cancel", false, null);
        sh.button("Add driver", true, () -> {
            Drivers.add(this, ((android.widget.EditText) you[0]).getText().toString(), ((int[]) you[1])[0],
                    ((android.widget.EditText) them[0]).getText().toString(), ((int[]) them[1])[0]);
            Drivers.setCustomColour(this, 1, ((android.widget.EditText) you[2]).getText().toString());
            Drivers.setCustomColour(this, 2, ((android.widget.EditText) them[2]).getText().toString());
            ui.postDelayed(this::recreate, 150);
        }).show();
    }

    private void editDriversSheet() {
        final Sheet sh = new Sheet(this, "Edit drivers");
        LinearLayout cols = new LinearLayout(this);
        LinearLayout a = new LinearLayout(this), b = new LinearLayout(this);
        a.setOrientation(LinearLayout.VERTICAL);
        b.setOrientation(LinearLayout.VERTICAL);
        final Object[] one = nameAndColour(a, "POSITION 1", Drivers.name(this, 1), Drivers.colourIndex(this, 1),
                Drivers.customColourHex(this, 1));
        final Object[] two = nameAndColour(b, "POSITION 2", Drivers.name(this, 2), Drivers.colourIndex(this, 2),
                Drivers.customColourHex(this, 2));
        final String[] btAddr = {Drivers.btAddr(this, 1), Drivers.btAddr(this, 2)};
        final String[] btName = {Drivers.btName(this, 1), Drivers.btName(this, 2)};
        addDriverBtRow(a, 1, btAddr, btName);
        addDriverBtRow(b, 2, btAddr, btName);
        cols.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
        bl.leftMargin = dp(28);
        cols.addView(b, bl);
        sh.body().addView(cols, new LinearLayout.LayoutParams(-1, -2));
        sh.note("Auto-select phone: when only one paired phone connects via Bluetooth, that driver is selected automatically. If both phones are in the car, nothing changes.");
        LinearLayout ambRow = new LinearLayout(this);
        ambRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ambTxt = new LinearLayout(this);
        ambTxt.setOrientation(LinearLayout.VERTICAL);
        ambTxt.addView(text("Sync ambient lighting colour", 16, TEXT, true));
        ambTxt.addView(text("Match cabin ambient lights to the active driver's profile colour.", 13, SUB, false));
        ambRow.addView(ambTxt, new LinearLayout.LayoutParams(0, -2, 1f));
        final Toggle ambTog = new Toggle(this);
        ambTog.setLabel("Sync ambient lighting colour");
        ambTog.setOn(Drivers.ambientSync(this), false);
        ambRow.addView(ambTog, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
        ambRow.setClickable(true);
        ambRow.setOnClickListener(v -> ambTog.flip());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(10);
        sh.body().addView(ambRow, alp);
        TextView testColBtn = text("Test ambient colours (saves to Car Report)", 16, ACCENT_TEXT, true);
        testColBtn.setGravity(Gravity.CENTER);
        testColBtn.setBackground(round(ACCENT_DEEP, dp(10)));
        testColBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        testColBtn.setClickable(true);
        testColBtn.setOnClickListener(v -> ColourTester.show(this));
        LinearLayout.LayoutParams tclp = new LinearLayout.LayoutParams(-1, -2);
        tclp.topMargin = dp(10);
        sh.body().addView(testColBtn, tclp);
        final String second = Drivers.name(this, 2);
        sh.button("Remove " + second, false, () -> new Sheet(this, "Remove " + second + "?")
                .text(second + "'s settings are deleted. Their trips stay in the log.")
                .button("Cancel", false, null)
                .button("Remove", true, () -> {
                    NagService.removeSecondDriver(this);
                    ui.postDelayed(this::recreate, 150);
                }).show());
        sh.button("Save", true, () -> {
            Drivers.rename(this, 1, ((android.widget.EditText) one[0]).getText().toString(), ((int[]) one[1])[0]);
            Drivers.rename(this, 2, ((android.widget.EditText) two[0]).getText().toString(), ((int[]) two[1])[0]);
            Drivers.setCustomColour(this, 1, ((android.widget.EditText) one[2]).getText().toString());
            Drivers.setCustomColour(this, 2, ((android.widget.EditText) two[2]).getText().toString());
            Drivers.setBt(this, 1, btAddr[0], btName[0]);
            Drivers.setBt(this, 2, btAddr[1], btName[1]);
            Drivers.setAmbientSync(this, ambTog.isOn());
            if (ambTog.isOn()) {
                NagService.applyAmbientColor(this, Drivers.colourIndex(this, Drivers.current(this)));
            }
            ui.postDelayed(this::recreate, 150);
        }).show();
    }

    private void addDriverBtRow(LinearLayout col, final int driverNum, final String[] btAddr, final String[] btName) {
        final int idx = driverNum - 1;
        TextView lbl = eyebrow("AUTO-SELECT PHONE (BLUETOOTH)");
        lbl.setPadding(0, dp(16), 0, dp(6));
        col.addView(lbl);
        final TextView val = text(btName[idx] != null ? btName[idx] : "Off", 16,
                btName[idx] != null ? TEXT : SUB, btName[idx] != null);
        val.setSingleLine(true);
        val.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout row = linkRow("Phone", val, () -> pickDriverBtPhone(driverNum, btAddr, btName, val));
        col.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void pickDriverBtPhone(final int driverNum, final String[] btAddr, final String[] btName, final TextView val) {
        final int idx = driverNum - 1;
        final List<Object[]> paired = Drivers.pairedBtDevices();
        final Sheet sh = new Sheet(this, "Paired Bluetooth phone")
                .note(paired.isEmpty()
                        ? "No paired Bluetooth phones found. Pair your phone in the car's Bluetooth settings first."
                        : "Pick this driver's phone. Connected phones are listed first.");
        LinearLayout offRow = new LinearLayout(this);
        offRow.setGravity(Gravity.CENTER_VERTICAL);
        offRow.setPadding(dp(16), dp(14), dp(16), dp(14));
        boolean isOff = btAddr[idx] == null;
        offRow.setBackground(buttonBg(isOff ? TEXT : RAISED, LINE, RAISED, dp(12), 0));
        offRow.addView(text("Off (manual switch only)", 16, isOff ? BG : TEXT, isOff));
        offRow.setClickable(true);
        offRow.setOnClickListener(v -> {
            btAddr[idx] = null;
            btName[idx] = null;
            val.setText("Off");
            val.setTextColor(SUB);
            sh.dismiss();
        });
        sh.body().addView(offRow, new LinearLayout.LayoutParams(-1, -2));

        for (final Object[] dev : paired) {
            final String dName = (String) dev[0];
            final String dAddr = (String) dev[1];
            final boolean isConn = (Boolean) dev[2];
            boolean sel = dAddr.equalsIgnoreCase(btAddr[idx]);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            row.setBackground(buttonBg(sel ? TEXT : RAISED, LINE, RAISED, dp(12), 0));
            LinearLayout txtCol = new LinearLayout(this);
            txtCol.setOrientation(LinearLayout.VERTICAL);
            txtCol.addView(text(dName, 17, sel ? BG : TEXT, true));
            txtCol.addView(text(dAddr + (isConn ? "  ·  Connected" : ""), 13, sel ? BG : SUB, false));
            row.addView(txtCol, new LinearLayout.LayoutParams(0, -2, 1f));
            if (sel) row.addView(text("Selected", 14, BG, true));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                btAddr[idx] = dAddr;
                btName[idx] = dName;
                val.setText(dName);
                val.setTextColor(TEXT);
                sh.dismiss();
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(8);
            sh.body().addView(row, rlp);
        }
        sh.button("Cancel", false, null).show();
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
        brand.setContentDescription("Nag Killer " + version() + ", about and car report");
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
        entryNames[i] = text(MENU_NAMES[i], stacked ? 14 : 20, SUB, false);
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
        m.setPadding(dp(18), dp(18), dp(14), dp(10));
        m.addView(brand(), new LinearLayout.LayoutParams(-1, dp(40)));

        ImageView car = new ImageView(this);
        car.setImageResource(R.drawable.car);
        car.setAdjustViewBounds(true);
        car.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(192), -2);
        cp.topMargin = dp(6);
        cp.gravity = Gravity.CENTER_HORIZONTAL;
        m.addView(car, cp);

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
        menuBar = new BatteryViews.Bar(this);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(7));
        bp.topMargin = dp(7);
        bat.addView(menuBar, bp);
        bat.setClickable(true);
        bat.setOnClickListener(v -> showTab(TAB_BATTERY));
        m.addView(bat, new LinearLayout.LayoutParams(-1, -2));

        for (int i = 0; i < MENU.length; i++) {
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, dp(54));
            if (i == 0) ep.topMargin = dp(14);
            m.addView(entry(i, false), ep);
        }
        m.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        helperLine = helperLine();
        m.addView(helperLine, new LinearLayout.LayoutParams(-1, -2));
        TextView ab = text(version() + "  \u00B7  About", 15, SUB, false);
        ab.setGravity(Gravity.CENTER_VERTICAL);
        ab.setPadding(dp(15), 0, 0, 0);
        ab.setClickable(true);
        ab.setOnClickListener(v -> about());
        m.addView(ab, new LinearLayout.LayoutParams(-1, dp(40)));
        return m;
    }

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
            entries[i].setContentDescription(MENU_NAMES[i] + (on ? ", selected" : ""));
        }
        boolean was = NagService.tripsVisible;
        NagService.tripsVisible = liveTab() && resumed;
        if (was != NagService.tripsVisible) NagService.sync(this);
        if (tab == TAB_TRIPS) trips.invalidate();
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

    // ---- Nags page: the headline, the quick button's row, and one row per nag.

    private static final int STATE_W = 150, STATE_PAD = 27, SWITCH_W = 69, SWITCH_H = 37, ROW_H = 58;
    /** Screen order: the everyday nags, then the safety systems under their own label. */
    private static final String[] EVERYDAY = {NagService.NAG_DMS, NagService.NAG_LANE, NagService.NAG_CHIME,
            NagService.NAG_CPD};
    private static final String[] SAFETY = {NagService.NAG_ELKA, NagService.NAG_FCTB, NagService.NAG_AEB};

    private static String nagSub(String nag) {
        switch (nag) {
            case NagService.NAG_DMS: return "Camera alerts.";
            case NagService.NAG_LANE: return LANE_SUB;
            case NagService.NAG_CHIME: return "Limit tone and warning.";
            case NagService.NAG_ELKA: return "Steers back from the edge.";
            case NagService.NAG_FCTB: return "Brakes for crossing traffic.";
            case NagService.NAG_AEB: return "Brakes before a crash.";
            default: return CPD_SUB;
        }
    }

    private View buildNags() {
        LinearLayout pg = new LinearLayout(this);
        pg.setOrientation(LinearLayout.VERTICAL);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(ownerEyebrow("NAGS"));
        // The one headline: thin and large, like the figures on the other pages.
        headline = text("", 45, TEXT, false);
        headline.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        headline.setIncludeFontPadding(false);
        headline.setSingleLine(true);
        headline.setPadding(0, dp(4), 0, 0);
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

        // The quick button: what it is and what it switches off live in its own box.
        LinearLayout quick = new LinearLayout(this);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        quick.setBackground(buttonBg(CARD, RAISED, CARD, dp(11), 0));
        quick.setPadding(dp(19), 0, dp(14), 0);
        LinearLayout qt = new LinearLayout(this);
        qt.setOrientation(LinearLayout.VERTICAL);
        qt.addView(text("Quick button", 17, TEXT, true));
        quickSub = text("", 15, SUB, false);
        quickSub.setSingleLine(true);
        quickSub.setPadding(0, dp(1), 0, 0);
        qt.addView(quickSub);
        quick.addView(qt, portrait ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2));
        TextView chev = text("\u203A", 24, SUB, false);
        chev.setPadding(dp(16), 0, 0, dp(3));
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        quick.addView(chev);
        quick.setClickable(true);
        quick.setContentDescription("Quick button settings");
        quick.setOnClickListener(v -> quickDialog());

        LinearLayout head = new LinearLayout(this);
        if (portrait) {
            head.setOrientation(LinearLayout.VERTICAL);
            head.addView(words);
            LinearLayout acts = new LinearLayout(this);
            LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, dp(64));
            kp.rightMargin = dp(12);
            acts.addView(killBtn, kp);
            acts.addView(quick, new LinearLayout.LayoutParams(0, dp(64), 1f));
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
            ap.topMargin = dp(14);
            head.addView(acts, ap);
        } else {
            head.setGravity(Gravity.BOTTOM);
            head.setMinimumHeight(dp(92));
            LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1f);
            wp.rightMargin = dp(20);
            head.addView(words, wp);
            LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, dp(64));
            kp.rightMargin = dp(12);
            head.addView(killBtn, kp);
            head.addView(quick, new LinearLayout.LayoutParams(-2, dp(64)));
        }
        pg.addView(head);

        // Column labels over the word (what the car says) and the switch (what you asked for).
        LinearLayout hd = new LinearLayout(this);
        hd.setGravity(Gravity.BOTTOM);
        hd.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView c1 = columnLabel("CAR NOW");
        c1.setPadding(0, 0, dp(STATE_PAD - 15), 0);
        hd.addView(c1, new LinearLayout.LayoutParams(dp(STATE_W - 15), -2));
        hd.addView(columnLabel("KEEP OFF"), new LinearLayout.LayoutParams(dp(SWITCH_W + 15), -2));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, dp(30));
        hp.topMargin = dp(portrait ? 12 : 4);
        pg.addView(hd, hp);

        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (String n : EVERYDAY) rows.addView(nagRow(n));
        View line = new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.topMargin = dp(4);
        rows.addView(line, lp);
        TextView safety = columnLabel("SAFETY SYSTEMS  \u00B7  ASKS BEFORE KEEPING ONE OFF");
        safety.setGravity(Gravity.START | Gravity.BOTTOM);
        rows.addView(safety, new LinearLayout.LayoutParams(-1, dp(26)));
        for (String n : SAFETY) rows.addView(nagRow(n));
        if (portrait) {
            helperLine = helperLine();
            rows.addView(helperLine, new LinearLayout.LayoutParams(-1, -2));
        }
        pg.addView(page(rows), new LinearLayout.LayoutParams(-1, 0, 1f));
        return pg;
    }

    private TextView columnLabel(String s) {
        TextView t = text(s, 13, SUB, true);
        t.setLetterSpacing(0.1f);
        t.setSingleLine(true);
        t.setGravity(Gravity.END);
        return t;
    }

    /** One nag: its name and what it does, what the car says now, and the Keep off switch. The
     *  whole row flips the switch. */
    private View nagRow(final String nag) {
        final Toggle t = new Toggle(this);
        t.setLabel(NagService.label(nag) + ", Keep off");
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(ROW_H));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView tt = text(NagService.label(nag), 20, TEXT, true);
        tt.setIncludeFontPadding(false);
        tt.setSingleLine(true);
        txt.addView(tt);
        TextView s = text(nagSub(nag), 15, SUB, false);
        s.setIncludeFontPadding(false);
        s.setSingleLine(true);
        s.setPadding(0, dp(4), 0, 0);
        txt.addView(s);
        r.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView st = text("", 17, SUB, false);
        st.setSingleLine(true);
        st.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        st.setPadding(0, 0, dp(STATE_PAD), 0);
        r.addView(st, new LinearLayout.LayoutParams(dp(STATE_W), -2));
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
        Sheet sh = new Sheet(this, "Quick button");
        final boolean allowed = QuickButton.allowed(this);
        if (allowed) sh.note("One tap switches off the nags picked here. Hold and drag to move it.");
        LinearLayout box = sh.body();
        if (!allowed) {
            sh.text("It needs permission to show over other apps. Turn on debugging the way you did to "
                    + "install, then tap Set up.");
        } else {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(48));
            row.addView(text("Show the quick button", 20, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
            final Toggle show = new Toggle(this);
            show.setLabel("Show the quick button");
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
        TextView lab = eyebrow("ONE TAP SWITCHES OFF");
        lab.setPadding(0, dp(10), 0, 0);
        box.addView(lab);
        LinearLayout line = null;
        final int cols = 3;
        for (int i = 0; i < NagService.NAGS.length; i++) {
            final String nag = NagService.NAGS[i];
            if (i % cols == 0) {
                line = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.topMargin = dp(6);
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
                    String what = NagService.label(nag).toLowerCase(java.util.Locale.ROOT);
                    new Sheet(this, "Add " + what + " to the button?")
                            .text("One tap on the button will then switch " + what + " off, with no question "
                                    + "asked. It stays off until the next start or until you switch it back on.")
                            .button("Cancel", true, null)
                            .button("Add it", false, set).show();
                    return;
                }
                set.run();
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i % cols > 0) cp.leftMargin = dp(8);
            line.addView(chip, cp);
        }
        for (int i = NagService.NAGS.length % cols; i > 0 && i < cols; i++) {   // last line: same widths
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            cp.leftMargin = dp(8);
            line.addView(new View(this), cp);
        }
        if (allowed) sh.button("Switch off now", false, () -> NagService.killNow(this));
        else sh.button("Set up", false, this::startHelper);
        sh.button("Done", true, this::render).show();
    }

    /** Chosen = white with dark words, not chosen = the control tone. */
    static void paintPick(TextView v, boolean on) {
        v.setTextColor(on ? BG : TEXT);
        v.setBackground(round(on ? TEXT : RAISED, v.getResources().getDisplayMetrics().density * 8));
        v.setSelected(on);
        v.setContentDescription(v.getText() + (on ? ", picked" : ", not picked"));
    }

    /** Only says something when the background helper isn't running: one quiet line, tap to start. */
    private TextView helperLine() {
        TextView t = text("", 14, SUB, false);
        t.setMaxLines(3);
        t.setPadding(dp(portrait ? 0 : 15), dp(6), dp(4), dp(6));
        t.setClickable(true);
        t.setOnClickListener(v -> startHelper());
        t.setVisibility(View.GONE);
        return t;
    }

    // ---- Start-up page: what the app does once at each car start that isn't a nag.

    private TextView seatNow, autoValue, extrasTitle, extrasValue, sunshadeValue;
    private Toggle occToggle;
    private View extrasRow, sunshadeRow;
    private final TextView[][] seatSegs = new TextView[2][];
    private LinearLayout openCard;
    private String openShown;

    private View buildStartup() {
        LinearLayout pg = new LinearLayout(this);
        pg.setOrientation(LinearLayout.VERTICAL);
        pg.addView(ownerEyebrow("START-UP"));
        TextView h = text("Done for you at every start", 36, TEXT, false);
        h.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        h.setIncludeFontPadding(false);
        h.setPadding(0, dp(4), 0, dp(18));
        pg.addView(h);

        LinearLayout seats = card();
        seats.setPadding(dp(23), dp(20), dp(23), dp(12));
        seats.addView(text("Seats", 23, TEXT, true));
        seatNow = text("", 15, SUB, false);
        seatNow.setPadding(0, dp(4), 0, 0);
        seatNow.setMinLines(2);   // the Auto line runs to two: the rows under it don't jump
        seats.addView(seatNow);
        for (int w = 0; w < 2; w++) {
            final boolean driver = w == 0;
            TextView who = eyebrow(driver ? "DRIVER" : (Drivers.two(this) ? "PASSENGER  ·  ALL DRIVERS" : "PASSENGER"));
            who.setPadding(0, dp(12), 0, dp(6));
            if (driver) {
                seats.addView(who);
            } else {
                // Issue #17: passenger (and rear) seats only when someone's sitting there. On the
                // Passenger heading line so the card doesn't grow (it fills the screen already).
                LinearLayout head = new LinearLayout(this);
                head.setGravity(Gravity.BOTTOM);
                head.addView(who, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView occWord = text("Only when someone's in it", 15, SUB, false);
                occWord.setPadding(0, 0, dp(10), dp(6));
                head.addView(occWord, new LinearLayout.LayoutParams(-2, -2));
                occToggle = new Toggle(this);
                occToggle.setLabel("Passenger seat only when someone's in it");
                occToggle.setOn(NagService.seatOccupancyOnly(this), false);
                occToggle.setOnChange(on -> {
                    NagService.setSeatOccupancyOnly(this, on);
                    render();
                });
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(56), dp(30));
                tp.bottomMargin = dp(4);
                head.addView(occToggle, tp);
                head.setClickable(true);
                head.setOnClickListener(v -> occToggle.flip());
                seats.addView(head, new LinearLayout.LayoutParams(-1, -2));
            }
            LinearLayout row = new LinearLayout(this);
            final TextView[] opts = new TextView[Seats.WORDS.length];
            for (int i = 0; i < opts.length; i++) {
                final int pick = i;
                TextView o = text(Seats.WORDS[i], 15, TEXT, true);
                o.setGravity(Gravity.CENTER);
                o.setSingleLine(true);
                o.setClickable(true);
                opts[i] = o;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
                if (i > 0) lp.leftMargin = dp(5);
                row.addView(o, lp);
                o.setOnClickListener(v -> {
                    NagService.setSeatPick(this, driver, pick);
                    render();
                });
            }
            seatSegs[w] = opts;
            seats.addView(row);
        }
        autoValue = text("", 15, SUB, false);
        LinearLayout.LayoutParams ar = new LinearLayout.LayoutParams(-1, -2);
        ar.topMargin = dp(12);
        seats.addView(linkRow("Auto temperatures", autoValue, this::autoDialog), ar);
        // Rear seat heat and the heated steering wheel: only on a car that has them.
        extrasValue = text("", 15, SUB, false);
        LinearLayout er = linkRow("", extrasValue, this::extrasDialog);
        extrasTitle = (TextView) er.getChildAt(0);
        er.setVisibility(View.GONE);
        extrasRow = er;
        seats.addView(er);
        seats.addView(linkRow("Move the driver's seat", text(Drivers.two(this)
                ? seatName(1) + ", " + seatName(2) : "Position 1, Position 2", 15, SUB, false),
                this::memoryDialog));
        sunshadeValue = text("", 15, SUB, false);
        sunshadeRow = linkRow("Sunshade", sunshadeValue, this::sunshadeDialog);
        seats.addView(sunshadeRow);


        openCard = card();
        openCard.setPadding(dp(23), dp(20), dp(23), dp(16));

        LinearLayout cards = new LinearLayout(this);
        if (portrait) {
            cards.setOrientation(LinearLayout.VERTICAL);
            cards.addView(seats, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, -2);
            op.topMargin = dp(16);
            cards.addView(openCard, op);
        } else {
            cards.addView(seats, new LinearLayout.LayoutParams(0, -1, 1.2f));
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, -1, 0.8f);
            op.leftMargin = dp(19);
            cards.addView(openCard, op);
        }
        pg.addView(cards, new LinearLayout.LayoutParams(-1, -2));
        return page(pg);
    }

    /** A row that opens a box: its name, what's set now, and a chevron. */
    private LinearLayout linkRow(String title, TextView value, final Runnable r) {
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

    private void renderStartup() {
        int heat = NagService.seatHeatBelow(this), fan = NagService.seatFanAbove(this);
        boolean anyAuto = false;
        for (int w = 0; w < 2; w++) {
            int pick = NagService.seatPick(this, w == 0);
            anyAuto |= Seats.isAuto(pick);
            for (int i = 0; i < seatSegs[w].length; i++) {
                seatSegs[w][i].setContentDescription(null);
                paintPick(seatSegs[w][i], i == pick);
                seatSegs[w][i].setContentDescription((w == 0 ? "Driver seat " : "Passenger seat ")
                        + Seats.WORDS[i] + (i == pick ? ", picked" : ""));
            }
        }
        // What Auto does right now, in words: the temperatures alone don't say it (owner, 28 Nov:
        // Fan above 24 with 24°C outside looked broken).
        seatNow.setText(anyAuto ? Seats.autoNow(NagService.outsideTemp, heat, fan, NagService.seatAutoLevel(this))
                : NagService.seatOccupancyOnly(this) ? "Switched on at each start. The passenger's goes on and off with whoever's in it."
                : "Switched on at each start, then left alone for the drive.");
        autoValue.setText("Heat below " + heat + "°C, fan above " + fan + "°C");
        if (occToggle != null) occToggle.setOn(NagService.seatOccupancyOnly(this), false);
        boolean rear = NagService.hasRearHeat(this), wheel = NagService.hasWheelHeat(this);
        String et = Seats.extrasTitle(rear, wheel);
        extrasRow.setVisibility(et == null ? View.GONE : View.VISIBLE);
        if (et != null) {
            extrasTitle.setText(et);
            extrasValue.setText(Seats.extrasSummary(rear, wheel, NagService.rearSeatPick(this, true),
                    NagService.rearSeatPick(this, false), NagService.wheelPick(this)));
        }
        if (sunshadeRow != null) {
            sunshadeRow.setVisibility(NagService.sunshadeFitted(this) ? View.VISIBLE : View.GONE);
        }
        sunshadeValue.setText(Sunshade.summary(NagService.sunshadePick(this),
                NagService.sunshadeBelow(this), NagService.sunshadePercent(this)));

        String first = NagService.openPick(this, true), second = NagService.openPick(this, false);
        String media = NagService.openMediaPick(this);
        String last = getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getString(AutoOpen.KEY_LAST, null);
        String sig = first + "|" + second + "|" + media + "|" + last;
        if (!sig.equals(openShown)) {
            openShown = sig;
            fillOpenCard(first, second, last);
        }
    }

    /** Rear seat heat and the heated steering wheel (by @m1ckyb, #13): a row each for what the
     *  car has. A tap saves it and switches it now. */
    private void extrasDialog() {
        final boolean rear = NagService.hasRearHeat(this), wheel = NagService.hasWheelHeat(this);
        String title = Seats.extrasTitle(rear, wheel);
        if (title == null) return;
        Sheet sh = new Sheet(this, title);
        sh.note(!rear ? "Switched on at each start, then left alone for the drive."
                : NagService.seatOccupancyOnly(this)
                ? "Only when someone's in the seat (the switch next to Passenger): on when the car says someone "
                + "sat down, off when they get out. A child seat may or may not count."
                : "Switched on at each start, then left alone for the drive. The rear seats heat whether or "
                + "not anyone is sitting there, child seats included.");
        LinearLayout box = sh.body();
        if (rear) {
            for (final boolean left : new boolean[]{true, false}) {
                final int[] picks = Seats.REAR_PICKS;
                final String[] words = new String[picks.length];
                for (int i = 0; i < picks.length; i++) words[i] = Seats.WORDS[picks[i]];
                int saved = NagService.rearSeatPick(this, left), at = 0;
                for (int i = 0; i < picks.length; i++) if (picks[i] == saved) at = i;
                extrasRowIn(box, left ? "Rear left" : "Rear right", left ? "Rear left seat " : "Rear right seat ",
                        words, at, i -> NagService.setRearSeatPick(this, left, picks[i]));
            }
        }
        if (wheel) {
            extrasRowIn(box, "Wheel", "Steering wheel heat ", Seats.WHEEL_WORDS,
                    NagService.wheelPick(this), i -> NagService.setWheelPick(this, i));
        }
        TextView auto = text("Auto switches the heat on when it's colder outside than "
                + NagService.seatHeatBelow(this) + "°C (set under Auto temperatures).", 15, SUB, false);
        auto.setPadding(0, dp(12), 0, 0);
        box.addView(auto);
        sh.button("Done", true, null).show();
    }

    /** The sunshade opened at car start (issue #12): Off, Always, or When cool, with open % slider. */
    private void sunshadeDialog() {
        Sheet sh = new Sheet(this, "Sunshade");
        final int[] cfg = {NagService.sunshadePick(this), NagService.sunshadeBelow(this),
                NagService.sunshadePercent(this)};
        final TextView now = text("", 19, TEXT, false);
        now.setLineSpacing(dp(5), 1f);
        final TextView belowVal = text("", 19, TEXT, true);
        final TextView pctVal = text("", 19, TEXT, true);
        final LinearLayout trow = new LinearLayout(this);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        final LinearLayout prow = new LinearLayout(this);
        prow.setOrientation(LinearLayout.VERTICAL);
        final Runnable show = () -> {
            now.setText(Sunshade.nowLine(cfg[0], NagService.outsideTemp, cfg[1], cfg[2]));
            belowVal.setText(cfg[1] + "°C");
            pctVal.setText(cfg[2] >= 100 ? "All the way" : cfg[2] + "%");
            trow.setVisibility(cfg[0] == Sunshade.COOL ? View.VISIBLE : View.GONE);
            prow.setVisibility(cfg[0] == Sunshade.OFF ? View.GONE : View.VISIBLE);
        };
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                show.run();
                ui.postDelayed(this, 5_000);
            }
        };
        ui.postDelayed(tick, 5_000);
        sh.onDismiss(() -> ui.removeCallbacks(tick));
        sh.view(now);
        sh.note("Opens the electric sunshade once at each car start, then leaves it alone for the drive.");
        LinearLayout box = sh.body();
        extrasRowIn(box, "At start", "Sunshade ", Sunshade.WORDS, cfg[0], i -> {
            cfg[0] = i;
            NagService.setSunshadePick(this, i);
            show.run();
        });

        LinearLayout phead = new LinearLayout(this);
        phead.setGravity(Gravity.CENTER_VERTICAL);
        phead.addView(text("Open amount", 18, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
        phead.addView(pctVal, new LinearLayout.LayoutParams(-2, -2));
        prow.addView(phead, new LinearLayout.LayoutParams(-1, -2));
        android.widget.SeekBar bar = new android.widget.SeekBar(this);
        int steps = (Sunshade.MAX_PERCENT - Sunshade.MIN_PERCENT) / Sunshade.STEP_PERCENT;
        bar.setMax(steps);
        bar.setProgress((cfg[2] - Sunshade.MIN_PERCENT) / Sunshade.STEP_PERCENT);
        // White, like every other control that's set: orange is kept for "needs attention".
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(TEXT));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(TEXT));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar s, int progress, boolean fromUser) {
                cfg[2] = Sunshade.clampPercent(Sunshade.MIN_PERCENT + progress * Sunshade.STEP_PERCENT);
                show.run();
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar s) {
                NagService.setSunshadePercent(MainActivity.this, cfg[2]);
                render();
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(8);
        prow.addView(bar, bp);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = dp(18);
        box.addView(prow, pp);

        trow.addView(text("Open below", 18, TEXT, false), new LinearLayout.LayoutParams(-2, -2));
        addTempStepper(trow, belowVal, "Open below", () -> {
            cfg[1] = Sunshade.clampTemp(cfg[1] - 1);
            NagService.setSunshadeBelow(this, cfg[1]);
            show.run();
            render();
        }, () -> {
            cfg[1] = Sunshade.clampTemp(cfg[1] + 1);
            NagService.setSunshadeBelow(this, cfg[1]);
            show.run();
            render();
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = dp(18);
        box.addView(trow, tp);
        show.run();
        sh.button("Open now", false, () -> {
            NagService.setSunshadePercent(this, cfg[2]);
            NagService.openSunshadeNow(this);
        });
        sh.button("Done", true, this::render).show();
    }

    private interface Picked {
        void at(int i);
    }

    /** A small label and a row of choices, one of them picked. */
    private void extrasRowIn(LinearLayout box, String label, final String says, final String[] words, int picked,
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
                opts[i].setContentDescription(says + words[i] + (i == at ? ", picked" : ""));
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

    /** Auto: heat below one temperature, fan above another, and how strong. */
    private void autoDialog() {
        Sheet sh = new Sheet(this, "Auto seats");
        final int[] cfg = {NagService.seatHeatBelow(this), NagService.seatFanAbove(this),
                NagService.seatAutoLevel(this)};
        final TextView now = text("", 20, TEXT, false);
        now.setLineSpacing(dp(5), 1f);
        final TextView heatVal = text("", 19, TEXT, true);
        final TextView fanVal = text("", 19, TEXT, true);
        final Runnable show = () -> {
            now.setText(Seats.autoNow(NagService.outsideTemp, cfg[0], cfg[1], cfg[2]));
            heatVal.setText(cfg[0] + "°C");
            fanVal.setText(cfg[1] + "°C");
        };
        final Runnable save = () -> {
            NagService.setSeatAutoTemps(this, cfg[0], cfg[1], cfg[2]);
            show.run();
            render();
        };
        // The service reads the outside temperature every poll while the app is open: keep the
        // line current while the box is up.
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                show.run();
                ui.postDelayed(this, 5_000);
            }
        };
        ui.postDelayed(tick, 5_000);
        sh.onDismiss(() -> ui.removeCallbacks(tick));
        sh.view(now);
        sh.note("A seat set to Auto gets heat on a cold start and its fan on a hot one. In between it stays off.");
        LinearLayout box = sh.body();

        LinearLayout trow = new LinearLayout(this);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        trow.addView(text("Heat below", 18, TEXT, false), new LinearLayout.LayoutParams(-2, -2));
        addTempStepper(trow, heatVal, "Heat below", () -> {
            cfg[0] = Seats.clampTemp(cfg[0] - 1);
            save.run();
        }, () -> {
            cfg[0] = Seats.clampTemp(cfg[0] + 1);
            if (cfg[0] > cfg[1]) cfg[1] = cfg[0];
            save.run();
        });
        trow.addView(new View(this), new LinearLayout.LayoutParams(dp(28), 1));
        trow.addView(text("Fan above", 18, TEXT, false), new LinearLayout.LayoutParams(-2, -2));
        addTempStepper(trow, fanVal, "Fan above", () -> {
            cfg[1] = Seats.clampTemp(cfg[1] - 1);
            if (cfg[1] < cfg[0]) cfg[0] = cfg[1];
            save.run();
        }, () -> {
            cfg[1] = Seats.clampTemp(cfg[1] + 1);
            save.run();
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = dp(18);
        box.addView(trow, tp);

        LinearLayout lrow = new LinearLayout(this);
        lrow.setGravity(Gravity.CENTER_VERTICAL);
        lrow.addView(text("How strong", 18, TEXT, false), new LinearLayout.LayoutParams(dp(130), -2));
        final TextView[] lvl = new TextView[2];
        final String[] words = {"Low", "High"};
        for (int i = 0; i < 2; i++) {
            final int level = i + 1;
            TextView o = text(words[i], 17, TEXT, true);
            o.setGravity(Gravity.CENTER);
            o.setClickable(true);
            lvl[i] = o;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(110), dp(52));
            if (i > 0) lp.leftMargin = dp(8);
            lrow.addView(o, lp);
            o.setOnClickListener(v -> {
                cfg[2] = level;
                paintPick(lvl[0], level == 1);
                paintPick(lvl[1], level == 2);
                save.run();
            });
        }
        paintPick(lvl[0], cfg[2] == 1);
        paintPick(lvl[1], cfg[2] == 2);
        LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(-1, -2);
        lrp.topMargin = dp(14);
        box.addView(lrow, lrp);
        show.run();
        sh.button("Done", true, this::render).show();
    }

    /** "Selma's seat": the driver whose Position this is. */
    private String seatName(int n) {
        return DriverKeys.possessive(Drivers.name(this, n)) + " seat";
    }

    /** Seat memory: the positions saved with the car's own seat screen. Tap = go there,
     *  hold = save where the seat is now (it replaces a saved position, so that one asks). */
    private void memoryDialog() {
        Sheet sh = new Sheet(this, "Move the driver's seat");
        // With two drivers each Position belongs to a person (driver n = Position n), so the
        // buttons and the save say whose seat it is, the way a profile car would.
        final boolean two = Drivers.two(this);
        final int cur = two ? Drivers.current(this) : 0;
        final TextView said = text(two
                        ? "Tap to move the seat there. Hold to save where it is now as that person's seat. Park only."
                        : "Tap to move the seat there. Hold to save where it is now. Park only.",
                20, TEXT, false);
        said.setLineSpacing(dp(5), 1f);
        sh.view(said);
        LinearLayout mrow = new LinearLayout(this);
        for (int slot = 1; slot <= 2; slot++) {
            final int n = slot;
            final String whose = two ? seatName(n) : "Position " + n;
            TextView b = btn(two ? DriverKeys.possessive(Drivers.name(this, n)) + " seat" : "Position " + n,
                    () -> NagService.recallSeat(n, result -> said.setText(
                    result == NagService.MOVE_SENT ? "Moving to " + (two ? whose : "position " + n) + "."
                            : result == NagService.MOVE_NOT_PARKED ? "Put the car in Park first."
                            : "The car didn't answer. Try again.")));
            b.setTextSize(19);
            b.setSingleLine(true);
            b.setContentDescription("Move the driver's seat to " + whose + ". Hold to save.");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(64), 1f);
            if (slot > 1) lp.leftMargin = dp(12);
            mrow.addView(b, lp);
            b.setOnLongClickListener(v -> {
                String title, words;
                if (!two) {
                    title = "Save as Position " + n + "?";
                    words = "Saves where the driver's seat is now. It replaces what's saved in Position " + n + ".";
                } else if (n == cur) {
                    title = "Save as " + whose + "?";
                    words = "Saves where the driver's seat is now. Switching to "
                            + Drivers.name(this, n) + " moves the seat here.";
                } else {
                    title = "Save as " + whose + "?";
                    words = Drivers.name(this, cur) + " is driving now. This replaces "
                            + whose + " with where the seat is now.";
                }
                new Sheet(this, title)
                        .text(words)
                        .button("Cancel", false, null)
                        .button("Save", true, () -> NagService.saveSeat(n, result -> said.setText(
                                result == NagService.MOVE_SENT ? "Saved as " + (two ? whose : "position " + n) + "."
                                        : result == NagService.MOVE_NOT_PARKED ? "Put the car in Park first."
                                        : "The car didn't answer. Try again.")))
                        .show();
                return true;
            });
        }
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = dp(18);
        sh.body().addView(mrow, mp);
        sh.button("Done", true, null).show();
    }

    // ---- Open at start (issue #8 tester build)

    private String appName(String component) {
        if (component == null) return null;
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            return pm.getActivityInfo(android.content.ComponentName.unflattenFromString(component), 0)
                    .loadLabel(pm).toString();
        } catch (Exception e) {
            return AutoOpen.pkg(component);
        }
    }

    /** Open at start, on its card: one app, or two side by side, a few seconds after the car
     *  comes on. Each tile picks its app. */
    private void fillOpenCard(final String first, final String second, String last) {
        openCard.removeAllViews();
        openCard.addView(text("Open at start", 23, TEXT, true));
        TextView note = text("Opens about 10 seconds after you start the car. Left alone if CarPlay or "
                + "Android Auto is up.", 15, SUB, false);
        note.setPadding(0, dp(4), 0, 0);
        openCard.addView(note);

        LinearLayout tiles = new LinearLayout(this);
        for (final boolean isFirst : new boolean[]{true, false}) {
            final String comp = isFirst ? first : second;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(8), dp(8), dp(8), dp(8));
            tile.setBackground(buttonBg(BG, RAISED, BG, dp(9), 0));
            TextView side = eyebrow(second != null ? (isFirst ? "LEFT" : "RIGHT") : isFirst ? "OPENS" : "BESIDE IT");
            LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(-2, -2);
            mid.gravity = Gravity.CENTER_HORIZONTAL;
            tile.addView(side, mid);
            android.graphics.drawable.Drawable d = appIcon(comp);
            if (d != null) {
                ImageView icon = new ImageView(this);
                icon.setImageDrawable(d);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(48), dp(48));
                ip.topMargin = dp(8);
                tile.addView(icon, ip);
            }
            String name = appName(comp);
            TextView nm = text(name != null ? name : isFirst ? "Pick an app" : "None", 16,
                    name != null ? TEXT : SUB, name != null);
            nm.setGravity(Gravity.CENTER);
            nm.setMaxLines(2);
            nm.setPadding(0, dp(8), 0, 0);
            tile.addView(nm, new LinearLayout.LayoutParams(-1, -2));
            boolean can = isFirst || first != null;
            tile.setEnabled(can);
            tile.setAlpha(can ? 1f : 0.45f);
            tile.setClickable(can);
            tile.setContentDescription((isFirst ? "First app: " : "Second app: ") + (name != null ? name : "none")
                    + ". Tap to pick.");
            tile.setOnClickListener(v -> pickApp(isFirst, first, second));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, dp(132), 1f);
            if (!isFirst) tp.leftMargin = dp(10);
            tiles.addView(tile, tp);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(14);
        openCard.addView(tiles, tlp);

        final String media = NagService.openMediaPick(this);
        String mediaName = media != null ? appName(media) : null;
        TextView mediaVal = text(mediaName != null ? mediaName : "Off", 15, SUB, false);
        LinearLayout mediaRow = linkRow("Background app", mediaVal, () -> pickMediaApp(media));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = dp(10);
        openCard.addView(mediaRow, mlp);

        if (first != null || media != null) {
            LinearLayout acts = new LinearLayout(this);
            acts.addView(btn("Try it now", () -> NagService.runOpen(this, false, words -> {
                android.widget.Toast.makeText(getApplicationContext(), "Open at start: " + words,
                        android.widget.Toast.LENGTH_LONG).show();
                render();
            })), new LinearLayout.LayoutParams(0, dp(50), 1f));
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, dp(50), 1f);
            fp.leftMargin = dp(10);
            acts.addView(btn("Turn off", () -> {
                NagService.setOpenPick(this, null, null);
                NagService.setOpenMediaPick(this, null);
                render();
            }), fp);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
            ap.topMargin = dp(12);
            openCard.addView(acts, ap);
            String foot = (second != null ? "Side by side needs debugging left on." : "")
                    + (last != null ? (second != null ? "\n" : "") + "Last time: " + last : "");
            if (!foot.isEmpty()) {
                TextView f = text(foot, 15, SUB, false);
                f.setPadding(0, dp(10), 0, 0);
                f.setLineSpacing(dp(3), 1f);
                openCard.addView(f);
            }
        }

        // Issue #18: keep Wi-Fi on when wireless CarPlay / Android Auto turns it off (off by default).
        View wSep = new View(this);
        wSep.setBackgroundColor(LINE);
        LinearLayout.LayoutParams wsp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        wsp.topMargin = dp(14);
        wsp.bottomMargin = dp(10);
        openCard.addView(wSep, wsp);
        LinearLayout wRow = new LinearLayout(this);
        wRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout wTxt = new LinearLayout(this);
        wTxt.setOrientation(LinearLayout.VERTICAL);
        wTxt.addView(text("Keep Wi-Fi on", 17, TEXT, true));
        wTxt.addView(text("Back on when CarPlay or Android Auto turns it off.", 15, SUB, false));
        LinearLayout.LayoutParams wtp = new LinearLayout.LayoutParams(0, -2, 1f);
        wtp.rightMargin = dp(10);
        wRow.addView(wTxt, wtp);
        Toggle wTog = new Toggle(this);
        wTog.setLabel("Keep Wi-Fi on with CarPlay / Android Auto");
        wTog.setOn(NagService.keepWifiOn(this), false);
        wTog.setOnChange(on -> NagService.setKeepWifiOn(this, on));
        wRow.addView(wTog, new LinearLayout.LayoutParams(dp(SWITCH_W), dp(SWITCH_H)));
        wRow.setClickable(true);
        wRow.setOnClickListener(v -> wTog.flip());
        openCard.addView(wRow, new LinearLayout.LayoutParams(-1, -2));

        // Issue #29: per-driver preferred Regenerative Braking & Drive Mode
        View dSep = new View(this);
        dSep.setBackgroundColor(LINE);
        LinearLayout.LayoutParams dsp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        dsp.topMargin = dp(14);
        dsp.bottomMargin = dp(10);
        openCard.addView(dSep, dsp);

        int rCur = NagService.regenPick(this);
        final TextView rVal = text(NagService.REGEN_WORDS[rCur], 17, rCur == 0 ? SUB : TEXT, rCur != 0);
        openCard.addView(linkRow("Regen braking", rVal, () -> {
            int next = (NagService.regenPick(this) + 1) % NagService.REGEN_WORDS.length;
            NagService.setRegenPick(this, next);
            rVal.setText(NagService.REGEN_WORDS[next]);
            rVal.setTextColor(next == 0 ? SUB : TEXT);
        }), new LinearLayout.LayoutParams(-1, -2));

        int dmCur = NagService.driveModePick(this);
        final TextView dmVal = text(NagService.DRIVE_MODE_WORDS[dmCur], 17, dmCur == 0 ? SUB : TEXT, dmCur != 0);
        LinearLayout dmRow = linkRow("Drive mode", dmVal, () -> {
            int next = (NagService.driveModePick(this) + 1) % NagService.DRIVE_MODE_WORDS.length;
            NagService.setDriveModePick(this, next);
            dmVal.setText(NagService.DRIVE_MODE_WORDS[next]);
            dmVal.setTextColor(next == 0 ? SUB : TEXT);
        });
        LinearLayout.LayoutParams dmlp = new LinearLayout.LayoutParams(-1, -2);
        dmlp.topMargin = dp(6);
        openCard.addView(dmRow, dmlp);
    }

    private android.graphics.drawable.Drawable appIcon(String component) {
        if (component == null) return null;
        try {
            return getPackageManager().getActivityIcon(android.content.ComponentName.unflattenFromString(component));
        } catch (Exception e) {
            return null;
        }
    }

    /** The app says it can't be resized: Android won't put it side by side. */
    private static boolean noSplit(android.content.pm.ActivityInfo ai) {
        try {
            // BYD's own rule for its split screen app list (BydCarSystemUI DividerUtils
            // getSplitAppInfo): resize mode 0, 5 or 6 can't, nor can the 360 camera
            if ("com.byd.avm".equals(ai.packageName)) return true;
            int m = android.content.pm.ActivityInfo.class.getField("resizeMode").getInt(ai);
            return m == 0 || m == 5 || m == 6;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Phone projection: never something to open at start (it steps back for these anyway). */
    private static boolean projection(String pkg) {
        String p = pkg.toLowerCase(java.util.Locale.US);
        return p.contains("carplay") || p.contains("gearhead") || p.contains("androidauto") || p.contains("carlife");
    }

    /** True if the app is a music / audio / radio player (MediaBrowserService, CATEGORY_AUDIO,
     *  MEDIA_BUTTON receiver, or known media package/label). */
    private boolean isMusicPlayer(android.content.pm.PackageManager pm,
                                  android.content.pm.ResolveInfo r, String label, boolean hasBrowser) {
        if (hasBrowser) return true;
        android.content.pm.ApplicationInfo ai = r.activityInfo.applicationInfo;
        if (ai != null && ai.category == android.content.pm.ApplicationInfo.CATEGORY_AUDIO) return true;
        String pkg = r.activityInfo.packageName;
        Intent mb = new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg);
        if (!pm.queryBroadcastReceivers(mb, 0).isEmpty()) return true;
        String low = (pkg + " " + label).toLowerCase(java.util.Locale.US);
        return low.contains("music") || low.contains("spotify") || low.contains("radio")
                || low.contains("podcast") || low.contains("audible") || low.contains("soundcloud")
                || low.contains("deezer") || low.contains("tidal") || low.contains("pandora")
                || low.contains("iheart") || low.contains("tunein") || low.contains("plex")
                || low.contains("jellyfin") || low.contains("symfonium") || low.contains("musicolet")
                || low.contains("vlc") || low.contains("poweramp") || low.contains("neutron")
                || low.contains("aimp") || low.contains("foobar") || low.contains("audiobook")
                || low.contains("dab") || low.contains("mp3") || low.contains("media");
    }

    /** Independent background app picker (issue #22): resumes music silently via MediaBrowserService
     *  when supported (Spotify, YTM, etc.), or opens briefly and returns to Home. */
    private void pickMediaApp(final String current) {
        pickMediaApp(current, false);
    }

    private void pickMediaApp(final String current, final boolean showAll) {
        android.content.pm.PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<Object[]> apps = new ArrayList<>();   // {label, component, icon, silentSupported}
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
            String pkg = r.activityInfo.packageName;
            String comp = pkg + "/" + r.activityInfo.name;
            if (pkg.equals(getPackageName()) || projection(pkg) || !AutoOpen.validComponent(comp)) continue;
            String label = r.loadLabel(pm).toString();
            if (projection(label.replace(" ", ""))) continue;
            boolean silent = MediaWake.findBrowserService(this, pkg) != null;
            if (!showAll && !comp.equals(current) && !isMusicPlayer(pm, r, label, silent)) continue;
            apps.add(new Object[]{label, comp, r.loadIcon(pm), silent});
        }
        Collections.sort(apps, (a, b) -> {
            int sa = (Boolean) a[3] ? 0 : 1, sb = (Boolean) b[3] ? 0 : 1;
            return sa != sb ? sa - sb : ((String) a[0]).compareToIgnoreCase((String) b[0]);
        });
        apps.add(0, new Object[]{"Off", null, null, false});
        final Sheet sh = new Sheet(this, showAll ? "Background app (All apps)" : "Background music player")
                .note("Resumes music silently in the background if supported, or opens briefly and returns to Home.");
        final int cols = 5;
        LinearLayout gridRow = null;
        for (int i = 0; i < apps.size(); i++) {
            final Object[] app = apps.get(i);
            final String comp = (String) app[1];
            if (i % cols == 0) {
                gridRow = new LinearLayout(this);
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
                gp.topMargin = dp(i == 0 ? 4 : 10);
                sh.body().addView(gridRow, gp);
            }
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setPadding(dp(6), dp(12), dp(6), dp(10));
            boolean on = comp == null ? current == null : comp.equals(current);
            tile.setBackground(buttonBg(on ? TEXT : RAISED, LINE, RAISED, dp(12), 0));
            tile.setClickable(true);
            tile.setContentDescription((String) app[0]);
            android.widget.ImageView icon = new android.widget.ImageView(this);
            if (app[2] != null) icon.setImageDrawable((android.graphics.drawable.Drawable) app[2]);
            tile.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
            TextView label = text((String) app[0], 16, on ? BG : TEXT, on);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            tile.addView(label, lp);
            if ((Boolean) app[3]) {
                TextView ns = text("Silent play", 13, on ? BG : SUB, false);
                ns.setGravity(Gravity.CENTER);
                tile.addView(ns, new LinearLayout.LayoutParams(-1, -2));
            }
            tile.setOnClickListener(v -> {
                sh.dismiss();
                NagService.setOpenMediaPick(this, comp);
                render();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, dp(146), 1f);
            if (i % cols > 0) tp.leftMargin = dp(10);
            gridRow.addView(tile, tp);
        }
        for (int i = apps.size() % cols; i > 0 && i < cols; i++) {
            View pad = new View(this);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, dp(146), 1f);
            tp.leftMargin = dp(10);
            gridRow.addView(pad, tp);
        }
        sh.button(showAll ? "Music apps only" : "Show all apps", false, () -> pickMediaApp(current, !showAll));
        sh.button("Cancel", false, null).show();
    }

    /** The car's apps with a launcher icon, as a grid of icons with their names. */
    private void pickApp(final boolean isFirst, final String first, final String second) {
        android.content.pm.PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<Object[]> apps = new ArrayList<>();   // {label, component, icon}
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
            String pkg = r.activityInfo.packageName;
            String comp = pkg + "/" + r.activityInfo.name;
            if (pkg.equals(getPackageName()) || projection(pkg) || !AutoOpen.validComponent(comp)) continue;
            String label = r.loadLabel(pm).toString();
            if (projection(label.replace(" ", ""))) continue;
            if (!isFirst && comp.equals(first)) continue;
            apps.add(new Object[]{label, comp, r.loadIcon(pm), noSplit(r.activityInfo)});
        }
        Collections.sort(apps, (a, b) -> ((String) a[0]).compareToIgnoreCase((String) b[0]));
        apps.add(0, new Object[]{"None", null, null, false});
        final Sheet sh = new Sheet(this, isFirst ? "Pick the first app" : "Pick the second app");
        final int cols = 5;
        LinearLayout gridRow = null;
        for (int i = 0; i < apps.size(); i++) {
            final Object[] app = apps.get(i);
            final String comp = (String) app[1];
            if (i % cols == 0) {
                gridRow = new LinearLayout(this);
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
                gp.topMargin = dp(i == 0 ? 4 : 10);
                sh.body().addView(gridRow, gp);
            }
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setPadding(dp(6), dp(12), dp(6), dp(10));
            boolean on = comp == null ? (isFirst ? first == null : second == null)
                    : comp.equals(isFirst ? first : second);
            tile.setBackground(buttonBg(on ? TEXT : RAISED, LINE, RAISED, dp(12), 0));
            tile.setClickable(true);
            tile.setContentDescription((String) app[0]);
            android.widget.ImageView icon = new android.widget.ImageView(this);
            if (app[2] != null) icon.setImageDrawable((android.graphics.drawable.Drawable) app[2]);
            tile.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
            TextView label = text((String) app[0], 16, on ? BG : TEXT, on);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            tile.addView(label, lp);
            if ((Boolean) app[3]) {
                TextView ns = text("Full screen only", 13, on ? BG : SUB, false);
                ns.setGravity(Gravity.CENTER);
                tile.addView(ns, new LinearLayout.LayoutParams(-1, -2));
            }
            tile.setOnClickListener(v -> {
                sh.dismiss();
                if (isFirst) NagService.setOpenPick(this, comp, comp != null && comp.equals(second) ? null : second);
                else NagService.setOpenPick(this, first, comp);
                render();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, dp(146), 1f);
            if (i % cols > 0) tp.leftMargin = dp(10);
            gridRow.addView(tile, tp);
        }
        // keep the last row's tiles the same width as the rest
        for (int i = apps.size() % cols; i > 0 && i < cols; i++) {
            View pad = new View(this);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, dp(146), 1f);
            tp.leftMargin = dp(10);
            gridRow.addView(pad, tp);
        }
        sh.button("Cancel", false, null).show();
    }

    private void addTempStepper(LinearLayout row, TextView val, String label, Runnable onMinus, Runnable onPlus) {
        TextView minus = text("−", 22, TEXT, true);
        minus.setGravity(Gravity.CENTER);
        minus.setClickable(true);
        minus.setBackground(buttonBg(RAISED, LINE, RAISED, dp(8), 0));
        minus.setContentDescription("Decrease " + label);
        minus.setOnClickListener(v -> onMinus.run());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(52), dp(48));
        mp.leftMargin = dp(10);
        row.addView(minus, mp);

        val.setGravity(Gravity.CENTER);
        row.addView(val, new LinearLayout.LayoutParams(dp(64), -2));

        TextView plus = text("+", 22, TEXT, true);
        plus.setGravity(Gravity.CENTER);
        plus.setClickable(true);
        plus.setBackground(buttonBg(RAISED, LINE, RAISED, dp(8), 0));
        plus.setContentDescription("Increase " + label);
        plus.setOnClickListener(v -> onPlus.run());
        row.addView(plus, new LinearLayout.LayoutParams(dp(52), dp(48)));
    }

    /** Version, what it is, where it lives, and the sharing switch. Tap the name. */
    private void about() {
        String v = version();
        Sheet sh = new Sheet(this, "Nag Killer " + v)
                .text("Keeps the nags you pick switched off at every start of the BYD Sealion 7.")
                .text("Tested on a 2025 Australian Sealion 7. European owners have confirmed it on theirs. "
                        + "Other models haven't been tried.")
                .note("Driver monitoring, child detection, emergency braking, cross traffic brake and emergency "
                        + "lane keeping are safety features. You're still the driver.");
        // The app's two switches, side by side so both are on the screen without scrolling (one
        // under the other pushed the second below the fold on the car): the one thing the app
        // sends anywhere, and whether Check for update offers test versions (#15, @m1ckyb).
        LinearLayout pair = new LinearLayout(this);
        pair.setGravity(Gravity.TOP);
        pair.addView(aboutSwitch("Share battery test results",
                "Without your name or VIN, so owners can compare batteries. See Health.",
                ShareClient.on(this), on -> {
                    ShareClient.setOn(this, on);
                    NagService.testVersion++;   // the Health page redraws
                }), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1f);
        second.leftMargin = dp(28);
        pair.addView(aboutSwitch("Include pre-releases",
                "Check for update offers test versions too.",
                Updater.prereleases(this), on -> Updater.setPrereleases(this, on)), second);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(10);
        sh.body().addView(pair, rp);

        sh.note("Free and open source (MIT): " + REPO + "\nLogs: adb logcat -s NagLab:W" + CREDITS)
                .button("Backup / Restore", false, this::backupSheet)
                .button("Car report", false, this::runReport).button("Check for update", false, this::checkUpdate)
                .button("Close", true, null).show();
    }

    private void backupSheet() {
        final Sheet sh = new Sheet(this, "Local backup & restore");
        final TextView st = text(LocalBackup.statusLine(this), 15, SUB, false);
        st.setLineSpacing(dp(3), 1f);
        sh.view(st);
        sh.note("Saves all settings (both drivers), trips, and battery test state to a local JSON file you can copy off the car or restore after reinstalling.");
        sh.button("Restore", false, () -> {
            LocalBackup.Summary res = LocalBackup.restore(this);
            android.widget.Toast.makeText(this, res.message, android.widget.Toast.LENGTH_SHORT).show();
            if (res.ok) ui.postDelayed(this::recreate, 200);
        });
        sh.button("Back up now", true, () -> {
            LocalBackup.Summary res = LocalBackup.backup(this);
            android.widget.Toast.makeText(this, res.message, android.widget.Toast.LENGTH_SHORT).show();
            st.setText(LocalBackup.statusLine(this));
        });
        sh.button("Backup & Uninstall", false, () -> AppUninstaller.show(this));
        sh.button("Close", false, null).show();
    }

    /** One of About's switches: its name, a line under it, the switch on the right. */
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
        Sheet sh = new Sheet(this, "Update available")
                .text(name + " is out. You have " + have + ".")
                .note("Debugging has to be on in the car, the same way as when you installed. The app closes "
                        + "and comes back by itself. Your settings and trip log are kept.");
        addAutoCheckSwitch(sh);
        sh.button("Not now", false, () -> Updater.dismissedTag = tag)
                .button("Install", true, () -> runUpdate(url)).show();
    }

    /** The once-per-start check (PR #16, @m1ckyb), off unless switched on. It lives in the boxes
     *  Check for update opens: About has no room left above the fold on the car. */
    private void addAutoCheckSwitch(Sheet sh) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        sh.body().addView(aboutSwitch("Check at every start",
                "Once per drive, and a notification when there's a new version.",
                Updater.autoCheck(this), on -> Updater.setAutoCheck(this, on)), lp);
    }

    /** On a tap. (The app also goes online for a shared battery test, ShareClient, and for the
     *  once-per-start check if the owner switched it on, Updater.checkOnStart.) */
    private void checkUpdate() {
        android.widget.Toast.makeText(this, "Checking for an update...", android.widget.Toast.LENGTH_SHORT).show();
        final String have = version();
        Updater.check(this, have, (tag, url, name, err) -> ui.post(() -> {
            if (isFinishing() || isDestroyed()) return;   // the screen was turned or left meanwhile
            if (err != null) {
                new Sheet(this, "Update").text(err).button("Close", true, null).show();
            } else if (tag == null) {
                Sheet up = new Sheet(this, "You're up to date").text("Nag Killer " + have + " is the newest version.");
                addAutoCheckSwitch(up);
                up.button("Close", true, null).show();
            } else {
                showUpdatePrompt(tag, url, name, have);
            }
        }));
    }

    private void runUpdate(String url) {
        final TextView line = text("Starting...", 20, TEXT, false);
        line.setLineSpacing(dp(5), 1f);
        new Sheet(this, "Updating").view(line).button("Close", false, null).show();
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

    /** Credit lines the licences of bundled pictures ask for (empty when none is bundled). */
    static final String CREDITS = "\nCar picture: adapted from a photo by M 93, Wikimedia Commons, CC BY-SA 3.0 DE.";

    private boolean reportBusy;

    /** Builds the car report off the main thread, then shows it (people photograph it or
     *  adb pull the file and paste it into a GitHub issue). */
    private void runReport() {
        if (reportBusy) return;
        reportBusy = true;
        android.widget.Toast.makeText(this, "Making car report...", android.widget.Toast.LENGTH_SHORT).show();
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
                t.setText(r[0] + "\nFull report saved to:\n" + r[1]
                        + "\n\nGet it with:\nadb pull " + r[1]);
                t.setPadding(0, 0, 0, 0);
                new Sheet(this, "Car report").view(t).button("Close", true, null).show();
            });
        }, "naglab-report").start();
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
        String title, msg;
        switch (nag) {
            case NagService.NAG_FCTB:
                title = "Keep cross traffic brake off?";
                msg = "Cross traffic brake can brake the car for traffic crossing in front of you "
                        + "at low speed. With Keep off on, it stays off at every start.";
                break;
            case NagService.NAG_ELKA:
                title = "Keep emergency lane keeping off?";
                msg = "Emergency lane keeping steers you back if you drift toward another car or "
                        + "off the road. With Keep off on, it stays off at every start.";
                break;
            case NagService.NAG_AEB:
                title = "Keep emergency braking off?";
                msg = "Emergency braking brakes the car by itself when it sees a crash coming, "
                        + "including for people and cyclists. With Keep off on, it stays off at every "
                        + "start and the car will not brake for you.";
                break;
            default:
                title = "Keep child detection off?";
                msg = "Child detection warns you if a child is left in the car. "
                        + "With Keep off on, it stays off at every start.";
        }
        new Sheet(this, title).text(msg).button("Cancel", true, null)
                .button("Keep it off", false, () -> {
                    t.setOn(true, true);
                    NagService.setKilled(this, nag, true);
                    render();
                }).show();
    }

    private static final String LANE_SUB = "Nudges and buzz.";
    private static final String CPD_SUB = "Child left in car alarm.";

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
        if (i != null && i.getBooleanExtra("report", false)) {
            i.removeExtra("report");
            runReport();   // adb shell am start -n au.jaso.naglab/.MainActivity --ez report true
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
        // Opening the app after a screen reboot: try to bring the helper back by itself.
        if (!autoTried && NagService.shouldRun(this) && !HelperPing.isAlive(this)) {
            autoTried = true;
            ui.postDelayed(() -> {
                if (!HelperPing.isAlive(MainActivity.this)) startHelper();
            }, 4000);   // a running watchdog pings within ~2 s of restarting us
        }
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(refresh);
        NagService.uiOpen = false;
        resumed = false;
        NagService.tripsVisible = false;
        if (battery != null) battery.closeReport();   // the report is only served while its box is up
        NagService.sync(this);   // stops the service again if nothing else needs it
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        // A box left open when the screen is rebuilt (turned upright, say) never gets its
        // dismiss call, so its 5-second "what Auto does now" refresh would run on for good,
        // holding this dead screen. Nothing queued for it is worth keeping.
        ui.removeCallbacksAndMessages(null);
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
        if (!started) helperMsg = "Already starting, hang on...";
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
        s.setText(st < 0 ? (settled() ? "No reading" : "...") : back ? "Back on" : st == 0 ? "Off" : "On");
        s.setTextColor(back ? ACCENT_TEXT : SUB);
        s.setTypeface(Typeface.create(back ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    }

    /** The battery and range beside the menu, and the helper's line. On every page. */
    private void renderShell() {
        Trips.Reading r = NagService.live;
        int soc = r == null ? -1 : r.soc;
        menuPct.setText(soc < 0 ? "–" : soc + "%");
        // The car's own figure only: the menu column has no room for both at 500+ km (the
        // from-your-driving figure is on Trips and Charging).
        menuRange.setText(r != null && r.range >= 0 ? r.range + " km" : "");
        if (menuBar != null) {
            menuBar.setLow(soc >= 0 && soc <= BatteryScreen.LOW_PCT);
            menuBar.set(-1, Math.max(0, soc), false);
        }
        // Since 0.6 the notification-listener grant brings the app back on its own; the shell
        // helper is the fast path. So a dead helper is only amber when that grant is missing too:
        // a working install must not look broken after every overnight head-unit reboot.
        boolean alive = HelperPing.isAlive(this);
        if (alive) {
            helperLine.setVisibility(View.GONE);
            return;
        }
        boolean listener = listenerGranted();
        String msg = HelperSetup.isBusy() ? "Starting the background helper: " + (helperMsg != null ? helperMsg : "...")
                : helperMsg != null ? helperMsg
                : listener ? "Background helper off. The app still comes back by itself; tap to make it faster."
                : "Background helper not running. Turn on debugging, then tap here.";
        helperLine.setText(msg);
        helperLine.setTextColor(listener ? SUB : WARN);
        helperLine.setVisibility(View.VISIBLE);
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

    private void render() {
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
            renderStartup();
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
        int ln = NagService.lane;
        String mode = ln == 1 ? "Warning" : ln == 2 ? "Prevent" : ln == 3 ? "Both" : null;
        subs.get(NagService.NAG_LANE).setText(mode != null ? LANE_SUB + " Mode: " + mode + "." : LANE_SUB);
        subs.get(NagService.NAG_CPD).setText(NagService.cpd == 1 ? CPD_SUB + " Mode: "
                + (NagService.cpdRaw == AdasClient.CPD_DELAY ? "Delay" : "Standard") + "." : CPD_SUB);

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
            fadeTo(headline, "Connecting", TEXT, true);
            fadeTo(subline, "Talking to the car...", SUB, false);
        } else if (!connected && !adasKnown) {
            // 20 s and neither BYD service answered: say so instead of spinning forever
            fadeTo(headline, "Can't reach the car", WARN, true);
            // Not a dead end: owners of other models land here first, and a car report is what
            // tells us whether their car can be supported.
            fadeTo(subline, "This car may not be supported. Tap here for a car report to post on GitHub.", SUB, false);
            unreachable = true;
        } else if (!fixing.isEmpty()) {
            boolean one = fixing.size() == 1;
            fadeTo(headline, fixing.size() + " back on", ACCENT_TEXT, true);
            // which ones: the orange "Back on" in their rows. One line, so the rows don't move.
            fadeTo(subline, "The app keeps switching " + (one ? "it" : "them") + " off. Tap to do it now.", SUB, false);
            showKill = true;
        } else if (keptCount == 0) {
            fadeTo(headline, "Nothing kept off", TEXT, true);
            fadeTo(subline, "Turn on Keep off next to a nag and it's switched off at every start.", SUB, false);
        } else if (!unknown.isEmpty()) {
            // kept off but the car gives no reading (not fitted, or no answer): say so, don't guess
            fadeTo(headline, "Can't read", WARN, true);
            fadeTo(subline, "No reading from the car for " + TextUtils.join(", ", unknown) + ".", SUB, false);
        } else {
            int fixes = NagService.fixCount;
            fadeTo(headline, "All set", TEXT, true);
            fadeTo(subline, keptCount + " kept off at every start."
                    + (fixes > 0 ? " Switched off again " + fixes + (fixes == 1 ? " time" : " times")
                    + " since start, last at " + new SimpleDateFormat("h:mm a", Locale.US)
                    .format(new Date(NagService.lastFixWall)).toLowerCase(Locale.US) + "." : ""), SUB, false);
        }
        killBtn.setVisibility(showKill ? View.VISIBLE : View.GONE);
        killBtn.setText(working ? "Switching off..." : "Switch off now");
        if (unreachable && !subline.hasOnClickListeners()) subline.setOnClickListener(v -> {
            if (unreachable) runReport();
        });

        // Quick button row
        int inSet = NagService.buttonSet(this).size();
        if (!QuickButton.wanted(this)) {
            // Never switched on: nothing needs the owner, so no amber (orange/amber = attention).
            quickSub.setText("Off");
            quickSub.setTextColor(SUB);
        } else if (!QuickButton.allowed(this)) {
            quickSub.setText("Needs setting up");
            quickSub.setTextColor(WARN);
        } else {
            quickSub.setText(!QuickButton.wanted(this) ? "Off"
                    : inSet == 0 ? "On, nothing picked" : "On  \u00B7  switches off " + inSet + (inSet == 1 ? " nag" : " nags"));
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
