package au.jaso.naglab;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Kinex-inspired Split Cockpit Custom Home Launcher for BYD DiLink 5 (1920x1080 landscape).
 *
 * Layout:
 *  - Top Status Bar: BYD PULSE badge, Clock/Date, Drive Mode, Regen, 12V, Outside Temp,
 *    OEM Home shortcut, Default Launcher switcher
 *  - Split Cockpit:
 *      Left  (~54%): Live Battery/Range/Speed/TPMS Telemetry Card + Now Playing Media Card
 *      Right (~46%): Comfort Scenes & Quick Climate/Nags Card + Body Controls (Shade/Windows/Tailgate)
 *  - Bottom App Dock: All Apps Drawer + 6 customizable pinned apps (long-press to change) + BYD Pulse Hub
 */
public class LauncherActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE, d MMM", Locale.getDefault());

    // Top bar
    private TextView clockTv, dateTv, pillMode, pillRegen, pill12v, pillOutTemp, driverBtn;

    // Telemetry card
    private TextView heroSoc, heroRange, heroRangeSub, heroSpeed, heroCabin, heroShade;
    private BatteryViews.Bar heroBar;
    private LinearLayout powerSection, chargeSection;
    private TextView powerValTv, chargeTitleTv, chargeEtaTv, tripStripTv;
    private PowerMeterView powerMeter;
    private BatteryViews.Bar chargeBar;
    private LinearLayout tpTileFl, tpTileFr, tpTileRl, tpTileRr;
    private TextView tpFl, tpFr, tpRl, tpRr;
    private List<Trips.Trip> cachedTrips;
    private int cachedTripsVer = -1;

    // Media card
    private ImageView mediaArt;
    private TextView mediaTitle, mediaArtist, mediaApp, mediaPlayBtn;

    // Dynamic comfort & seat controls
    private ImageView seatModeChip;
    private IconTile driverSeatBtn, passSeatBtn, extraSeatBtn;
    /** 0 = auto from temp, 1 = forced cool (ventilation), 2 = forced heat. */
    private int seatModeOverride;

    // Dynamic body controls
    private TextView shadePctLbl;
    private IconTile shadeDynBtn, winDynBtn, tgDynBtn;
    private SeekBar shadeSlider;
    private boolean shadeDragging;
    private long shadeMovingUntil, tgMovingUntil;
    private boolean shadeTargetOpen, winAssumedOpen, tgTargetOpen;
    private boolean shadeHasOptimistic, winHasOptimistic, tgHasOptimistic;
    private long winAskedAt, tgAskedAt;   // when the windows / tailgate button was last tapped

    // Dock & layout
    private LinearLayout dockSlotsRow;
    private int tickCount;
    private boolean portrait;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            NagService.pulseRefreshPower(LauncherActivity.this);
            render();
            if (tickCount++ % 10 == 0) {
                NagService.pulseRefreshTelemetry(LauncherActivity.this);
            }
            ui.postDelayed(this, 500);
        }
    };

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable pillBg(int fill, float radius, int strokeColor, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    private TextView txt(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(pillBg(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
        l.setPadding(dp(18), dp(14), dp(18), dp(14));
        return l;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Lang.apply(this);
        NagService.sync(this);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        portrait = dm.heightPixels > dm.widthPixels;
        setContentView(buildRoot());
        rebuildDock();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NagService.pulseVisible = true;
        NagService.pulseRefreshTelemetry(this);
        MediaWidgetHelper.bind(this);
        rebuildDock();
        render();
        ui.removeCallbacks(ticker);
        ui.postDelayed(ticker, 1000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        NagService.pulseVisible = false;
        ui.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        MediaWidgetHelper.unbind(this);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // Stay calmly on the home screen when acting as a launcher
        if (!LauncherStore.isDefaultLauncher(this)) {
            super.onBackPressed();
        }
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BrandConfig.BG);
        root.setPadding(dp(portrait ? 14 : 16), dp(10), dp(portrait ? 14 : 16), dp(10));

        // 1. Top Minimal Status Bar
        root.addView(buildTopBar(), new LinearLayout.LayoutParams(-1, -2));

        // 2. Main Cockpit (Landscape: 2-column split | Portrait: vertical stack)
        if (portrait) {
            LinearLayout stack = new LinearLayout(this);
            stack.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams stackLp = new LinearLayout.LayoutParams(-1, 0, 1f);
            stackLp.topMargin = dp(10);
            stackLp.bottomMargin = dp(10);

            stack.addView(buildTelemetryCard(), new LinearLayout.LayoutParams(-1, 0, 1.15f));

            LinearLayout.LayoutParams mediaLp = new LinearLayout.LayoutParams(-1, -2);
            mediaLp.topMargin = dp(10);
            stack.addView(buildMediaCard(), mediaLp);

            LinearLayout.LayoutParams comfortLp = new LinearLayout.LayoutParams(-1, 0, 1.05f);
            comfortLp.topMargin = dp(10);
            stack.addView(buildComfortCard(), comfortLp);

            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1.15f);
            bodyLp.topMargin = dp(10);
            stack.addView(buildBodyCard(), bodyLp);

            root.addView(stack, stackLp);
            // 3. Bottom Customizable App Dock (2-row portrait dock)
            root.addView(buildDockBar(), new LinearLayout.LayoutParams(-1, dp(122)));
        } else {
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(-1, 0, 1f);
            splitLp.topMargin = dp(10);
            splitLp.bottomMargin = dp(10);

            LinearLayout leftCol = new LinearLayout(this);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams teleLp = new LinearLayout.LayoutParams(-1, 0, 1.35f);
            leftCol.addView(buildTelemetryCard(), teleLp);
            LinearLayout.LayoutParams mediaLp = new LinearLayout.LayoutParams(-1, 0, 0.85f);
            mediaLp.topMargin = dp(10);
            leftCol.addView(buildMediaCard(), mediaLp);

            LinearLayout rightCol = new LinearLayout(this);
            rightCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams comfortLp = new LinearLayout.LayoutParams(-1, 0, 1.0f);
            rightCol.addView(buildComfortCard(), comfortLp);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1.2f);
            bodyLp.topMargin = dp(10);
            rightCol.addView(buildBodyCard(), bodyLp);

            split.addView(leftCol, new LinearLayout.LayoutParams(0, -1, 1.12f));
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, 0.88f);
            rightLp.leftMargin = dp(12);
            split.addView(rightCol, rightLp);
            root.addView(split, splitLp);

            // 3. Bottom Customizable App Dock
            root.addView(buildDockBar(), new LinearLayout.LayoutParams(-1, dp(74)));
        }
        return root;
    }

    private View buildTopBar() {
        // Live status pills (Drive Mode pill is interactive: tap to cycle, long-press to pick)
        pillMode = statusPill("Mode: —", BrandConfig.ACCENT_TEXT);
        pillMode.setClickable(true);
        pillMode.setOnClickListener(v -> {
            int next = NagService.pulseCycleDriveMode(this);
            toast("Drive Mode → " + PulseFeatures.driveModeLabel(next));
            render();
        });
        pillMode.setOnLongClickListener(v -> {
            showDriveModePicker();
            return true;
        });
        pillRegen = statusPill("Regen: —", BrandConfig.TEXT);
        pillRegen.setClickable(true);
        pillRegen.setOnClickListener(v -> {
            int cur = NagService.pulseTelemetry != null ? NagService.pulseTelemetry.regen : -1;
            int next = (cur == 2) ? PulseFeatures.REGEN_STANDARD : PulseFeatures.REGEN_HIGH;
            NagService.setPulseRegenPick(this, next);
            toast("Regen → " + (next == PulseFeatures.REGEN_HIGH ? "High" : "Standard"));
            render();
        });
        pill12v = statusPill("12V: —", BrandConfig.GREEN);
        pillOutTemp = statusPill("—°C", BrandConfig.TEXT);

        // Brand + Clock
        TextView brand = txt("BYD PULSE", 14, BrandConfig.ACCENT, true);
        brand.setLetterSpacing(0.12f);

        clockTv = txt("12:00 PM", 20, BrandConfig.TEXT, true);
        clockTv.setPadding(dp(portrait ? 12 : 16), 0, dp(8), 0);

        dateTv = txt("Wed, 2 Dec", 14, BrandConfig.SUB, false);

        // Driver Profiles button (opens profile switcher modal)
        driverBtn = topActionBtn("👤 Drivers", BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, this::showDriverModal);

        if (portrait) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setBackground(pillBg(BrandConfig.CARD, dp(14), BrandConfig.LINE, dp(1)));
            wrap.setPadding(dp(14), dp(8), dp(14), dp(8));

            LinearLayout row1 = new LinearLayout(this);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            row1.setGravity(Gravity.CENTER_VERTICAL);
            row1.addView(brand);
            row1.addView(clockTv);
            row1.addView(dateTv);
            row1.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            addPill(row1, driverBtn);
            wrap.addView(row1, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout row2 = new LinearLayout(this);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            row2.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(-1, -2);
            r2Lp.topMargin = dp(8);
            row2.addView(pillMode);
            addPill(row2, pillRegen);
            addPill(row2, pill12v);
            row2.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            addPill(row2, pillOutTemp);
            wrap.addView(row2, r2Lp);
            return wrap;
        }

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(pillBg(BrandConfig.CARD, dp(14), BrandConfig.LINE, dp(1)));
        bar.setPadding(dp(16), dp(8), dp(14), dp(8));

        bar.addView(brand);
        bar.addView(clockTv);
        bar.addView(dateTv);
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        addPill(bar, pillMode);
        addPill(bar, pillRegen);
        addPill(bar, pill12v);
        addPill(bar, pillOutTemp);
        addPill(bar, driverBtn);

        return bar;
    }

    private TextView statusPill(String text, int color) {
        TextView p = txt(text, 13, color, true);
        p.setBackground(pillBg(BrandConfig.RAISED, dp(99), BrandConfig.LINE, dp(1)));
        p.setPadding(dp(11), dp(5), dp(11), dp(5));
        p.setSingleLine(true);
        return p;
    }

    private TextView topActionBtn(String label, int bg, int fg, Runnable onClick) {
        TextView b = txt(label, 13, fg, true);
        b.setBackground(pillBg(bg, dp(10), BrandConfig.LINE, dp(1)));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setSingleLine(true);
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private void addPill(LinearLayout bar, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(8);
        bar.addView(v, lp);
    }

    private View buildTelemetryCard() {
        LinearLayout c = card();

        // Top row: Hero SoC + Range on left, Speed/Gear + Cabin/Shade on right
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout socBox = new LinearLayout(this);
        socBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout socRow = new LinearLayout(this);
        socRow.setGravity(Gravity.BOTTOM);
        heroSoc = txt("—%", 44, BrandConfig.TEXT, true);
        heroSoc.setIncludeFontPadding(false);
        socRow.addView(heroSoc);
        heroRange = txt("— km", 20, BrandConfig.ACCENT_TEXT, true);
        heroRange.setPadding(dp(12), 0, 0, dp(6));
        socRow.addView(heroRange);
        socBox.addView(socRow);

        heroRangeSub = txt("Car — km · — kWh/100km", 12, BrandConfig.SUB, false);
        heroRangeSub.setSingleLine(true);
        heroRangeSub.setEllipsize(TextUtils.TruncateAt.END);
        heroRangeSub.setPadding(0, dp(2), 0, 0);
        socBox.addView(heroRangeSub);

        heroBar = new BatteryViews.Bar(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(240), dp(8));
        barLp.topMargin = dp(6);
        socBox.addView(heroBar, barLp);
        top.addView(socBox, new LinearLayout.LayoutParams(0, -2, 1.2f));

        LinearLayout rightInfo = new LinearLayout(this);
        rightInfo.setOrientation(LinearLayout.VERTICAL);
        rightInfo.setGravity(Gravity.END);
        heroSpeed = txt("PARKED", 20, BrandConfig.ACCENT, true);
        heroCabin = txt("Cabin Set: — / —", 14, BrandConfig.SUB, false);
        heroShade = txt("Sunshade: —", 14, BrandConfig.SUB, false);
        rightInfo.addView(heroSpeed);
        rightInfo.addView(heroCabin);
        rightInfo.addView(heroShade);
        top.addView(rightInfo, new LinearLayout.LayoutParams(0, -2, 0.9f));

        c.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // Live Regen (Green) / Power Usage (Red) bidirectional meter (hidden while charging)
        powerSection = new LinearLayout(this);
        powerSection.setOrientation(LinearLayout.VERTICAL);
        LinearLayout pwrHdr = new LinearLayout(this);
        pwrHdr.setOrientation(LinearLayout.HORIZONTAL);
        pwrHdr.setGravity(Gravity.CENTER_VERTICAL);
        pwrHdr.setPadding(0, dp(10), 0, dp(4));
        TextView regenLbl = txt("◀ REGEN", 11, BrandConfig.GREEN, true);
        regenLbl.setLetterSpacing(0.08f);
        powerValTv = txt("0 kW", 13, BrandConfig.SUB, true);
        powerValTv.setGravity(Gravity.CENTER);
        TextView useLbl = txt("POWER ▶", 11, 0xFFEF4444, true);
        useLbl.setLetterSpacing(0.08f);
        useLbl.setGravity(Gravity.END);
        pwrHdr.addView(regenLbl, new LinearLayout.LayoutParams(0, -2, 1f));
        pwrHdr.addView(powerValTv, new LinearLayout.LayoutParams(0, -2, 1.2f));
        pwrHdr.addView(useLbl, new LinearLayout.LayoutParams(0, -2, 1f));
        powerSection.addView(pwrHdr, new LinearLayout.LayoutParams(-1, -2));

        powerMeter = new PowerMeterView();
        powerSection.addView(powerMeter, new LinearLayout.LayoutParams(-1, dp(12)));
        c.addView(powerSection, new LinearLayout.LayoutParams(-1, -2));

        // Live Charging Banner (replaces Power/Regen meter when plugged in)
        chargeSection = new LinearLayout(this);
        chargeSection.setOrientation(LinearLayout.VERTICAL);
        chargeSection.setBackground(pillBg(0xFF0E291C, dp(12), BrandConfig.GREEN, dp(1)));
        chargeSection.setPadding(dp(12), dp(8), dp(12), dp(8));
        chargeSection.setVisibility(View.GONE);
        LinearLayout chTop = new LinearLayout(this);
        chTop.setOrientation(LinearLayout.HORIZONTAL);
        chTop.setGravity(Gravity.CENTER_VERTICAL);
        chargeTitleTv = txt("⚡ CHARGING", 13, BrandConfig.GREEN, true);
        chargeEtaTv = txt("", 12, BrandConfig.TEXT, true);
        chargeEtaTv.setGravity(Gravity.END);
        chTop.addView(chargeTitleTv, new LinearLayout.LayoutParams(0, -2, 1.2f));
        chTop.addView(chargeEtaTv, new LinearLayout.LayoutParams(0, -2, 1f));
        chargeSection.addView(chTop, new LinearLayout.LayoutParams(-1, -2));
        chargeBar = new BatteryViews.Bar(this);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(-1, dp(8));
        cbLp.topMargin = dp(6);
        chargeSection.addView(chargeBar, cbLp);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(-1, -2);
        csLp.topMargin = dp(8);
        c.addView(chargeSection, csLp);

        // Compact Current Trip strip (shown while a trip is in progress)
        tripStripTv = txt("", 12, BrandConfig.ACCENT_TEXT, true);
        tripStripTv.setSingleLine(true);
        tripStripTv.setEllipsize(TextUtils.TruncateAt.END);
        tripStripTv.setPadding(0, dp(8), 0, 0);
        tripStripTv.setVisibility(View.GONE);
        c.addView(tripStripTv, new LinearLayout.LayoutParams(-1, -2));

        // 4-Wheel TPMS strip
        TextView tpLbl = txt("TYRE PRESSURES", 11, BrandConfig.SUB, true);
        tpLbl.setLetterSpacing(0.1f);
        tpLbl.setPadding(0, dp(8), 0, dp(6));
        c.addView(tpLbl);

        LinearLayout tpRow = new LinearLayout(this);
        tpFl = txt("—", 15, BrandConfig.TEXT, true);
        tpFr = txt("—", 15, BrandConfig.TEXT, true);
        tpRl = txt("—", 15, BrandConfig.TEXT, true);
        tpRr = txt("—", 15, BrandConfig.TEXT, true);
        tpTileFl = addTpTile(tpRow, "FL", tpFl, false);
        tpTileFr = addTpTile(tpRow, "FR", tpFr, true);
        tpTileRl = addTpTile(tpRow, "RL", tpRl, true);
        tpTileRr = addTpTile(tpRow, "RR", tpRr, true);
        c.addView(tpRow, new LinearLayout.LayoutParams(-1, 0, 1f));
        return c;
    }

    private LinearLayout addTpTile(LinearLayout row, String corner, TextView val, boolean margin) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        tile.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView lbl = txt(corner, 11, BrandConfig.SUB, true);
        lbl.setLetterSpacing(0.08f);
        tile.addView(lbl);
        val.setSingleLine(true);
        val.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(val);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        if (margin) lp.leftMargin = dp(8);
        row.addView(tile, lp);
        return tile;
    }

    private View buildMediaCard() {
        LinearLayout c = card();
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);

        mediaArt = new ImageView(this);
        mediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        c.addView(mediaArt, artLp);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(dp(14), 0, dp(10), 0);
        mediaApp = txt("NOW PLAYING", 11, BrandConfig.ACCENT_TEXT, true);
        mediaApp.setLetterSpacing(0.08f);
        mediaTitle = txt("Nothing playing", 18, BrandConfig.TEXT, true);
        mediaTitle.setSingleLine(true);
        mediaTitle.setEllipsize(TextUtils.TruncateAt.END);
        mediaArtist = txt("Start Spotify, YouTube Music or Radio", 14, BrandConfig.SUB, false);
        mediaArtist.setSingleLine(true);
        mediaArtist.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(mediaApp);
        meta.addView(mediaTitle);
        meta.addView(mediaArtist);
        c.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

        // Transport buttons
        LinearLayout ctrls = new LinearLayout(this);
        ctrls.setOrientation(LinearLayout.HORIZONTAL);
        ctrls.setGravity(Gravity.CENTER_VERTICAL);
        ctrls.addView(mediaBtn("⏮", BrandConfig.RAISED, BrandConfig.TEXT, () -> {
            MediaWidgetHelper.prev(this);
            ui.postDelayed(this::renderMedia, 300);
        }));
        mediaPlayBtn = mediaBtn("▶", BrandConfig.ACCENT, BrandConfig.BG, () -> {
            MediaWidgetHelper.playPause(this);
            ui.postDelayed(this::renderMedia, 300);
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        pLp.leftMargin = dp(8);
        ctrls.addView(mediaPlayBtn, pLp);
        TextView nextB = mediaBtn("⏭", BrandConfig.RAISED, BrandConfig.TEXT, () -> {
            MediaWidgetHelper.next(this);
            ui.postDelayed(this::renderMedia, 300);
        });
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        nLp.leftMargin = dp(8);
        ctrls.addView(nextB, nLp);
        c.addView(ctrls, new LinearLayout.LayoutParams(-2, -2));
        return c;
    }

    private TextView mediaBtn(String sym, int bg, int fg, Runnable onClick) {
        TextView b = txt(sym, 18, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pillBg(bg, dp(27), 0, 0));
        b.setClickable(true);
        b.setOnClickListener(v -> onClick.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return b;
    }

    private View buildComfortCard() {
        LinearLayout c = card();
        LinearLayout hdrRow = new LinearLayout(this);
        hdrRow.setOrientation(LinearLayout.HORIZONTAL);
        hdrRow.setGravity(Gravity.CENTER_VERTICAL);
        hdrRow.setPadding(0, 0, 0, dp(8));
        TextView hdr = txt("COMFORT & DYNAMIC SEATS", 11, BrandConfig.SUB, true);
        hdr.setLetterSpacing(0.1f);
        hdrRow.addView(hdr, new LinearLayout.LayoutParams(0, -2, 1f));

        seatModeChip = new ImageView(this);
        seatModeChip.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        seatModeChip.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10), BrandConfig.ACCENT_PRIMARY, dp(1)));
        seatModeChip.setPadding(dp(8), dp(5), dp(8), dp(5));
        seatModeChip.setClickable(true);
        seatModeChip.setFocusable(true);
        seatModeChip.setOnClickListener(v -> {
            // Cycle Auto -> Cool -> Heat -> Auto (or flip current mode)
            boolean curHeat = isSeatHeatMode();
            seatModeOverride = curHeat ? 1 : 2;
            renderDynamicControls();
            toast(curHeat ? "Switched to Seat Ventilation" : "Switched to Seat Heating");
        });
        hdrRow.addView(seatModeChip, new LinearLayout.LayoutParams(dp(34), dp(30)));
        c.addView(hdrRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout scenes = new LinearLayout(this);
        addIconTile(scenes, R.drawable.ic_heat, "Warm up", BrandConfig.WARN, true,
                "Winter Warmup: seat heat, wheel heat and sunshade open", () -> {
                    NagService.pulseScene(this, "winter");
                    toast("Winter Warmup triggered");
                }, false);
        addIconTile(scenes, R.drawable.ic_cool, "Cool down", BrandConfig.ACCENT, true,
                "Summer Cool: seat fan, sunshade close and vent windows", () -> {
                    NagService.pulseScene(this, "summer");
                    toast("Summer Cool triggered");
                }, true);
        addIconTile(scenes, R.drawable.ic_power, "All off", BrandConfig.ACCENT, false,
                "All comfort off: seats, wheel, sunshade and windows", () -> {
                    NagService.pulseScene(this, "comfort_off");
                    NagService.seatDriver = Seats.OFF;
                    NagService.seatPass = Seats.OFF;
                    NagService.wheelHeat = Seats.WHEEL_OFF;
                    renderDynamicControls();
                    toast("All seat & wheel comfort off");
                }, true);
        c.addView(scenes, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout seatRow = new LinearLayout(this);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        qLp.topMargin = dp(8);
        // AUDM / RHD layout: Passenger on the left, Wheel Heat (when cold) in center, Driver on the right
        passSeatBtn = new IconTile(R.drawable.ic_seat_vent, "Passenger", "Passenger seat", () -> cycleSeat(false));
        passSeatBtn.setMirrored(true);
        extraSeatBtn = new IconTile(R.drawable.ic_steering, "Wheel heat", "Steering wheel heat", this::onExtraSeatTap);
        extraSeatBtn.setVisibility(View.GONE);
        driverSeatBtn = new IconTile(R.drawable.ic_seat_vent, "Driver", "Driver seat", () -> cycleSeat(true));
        seatRow.addView(passSeatBtn, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, -1, 1f);
        eLp.leftMargin = dp(8);
        seatRow.addView(extraSeatBtn, eLp);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, -1, 1f);
        dLp.leftMargin = dp(8);
        seatRow.addView(driverSeatBtn, dLp);
        c.addView(seatRow, qLp);
        return c;
    }

    private boolean isSeatHeatMode() {
        if (seatModeOverride == 1) return false;
        if (seatModeOverride == 2) return true;
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        float out = (t != null && !Float.isNaN(t.outsideTemp)) ? t.outsideTemp : NagService.outsideTemp;
        if (Float.isNaN(out)) return false;   // default warm/ventilation when temp unknown
        return out < NagService.seatHeatBelow(this);
    }

    private void cycleSeat(boolean driver) {
        boolean heat = isSeatHeatMode();
        int cur = driver ? NagService.seatDriver : NagService.seatPass;
        int next;
        if (heat) {
            next = (cur == Seats.HEAT_LOW) ? Seats.HEAT_HIGH
                    : (cur == Seats.HEAT_HIGH) ? Seats.OFF : Seats.HEAT_LOW;
        } else {
            next = (cur == Seats.FAN_LOW) ? Seats.FAN_HIGH
                    : (cur == Seats.FAN_HIGH) ? Seats.OFF : Seats.FAN_LOW;
        }
        NagService.pulseSetSeat(this, driver, next);
        renderDynamicControls();
        toast((driver ? "Driver " : "Passenger ") + Seats.WORDS[next]);
    }

    private void onExtraSeatTap() {
        int cur = NagService.wheelHeat;
        int next = (cur == Seats.WHEEL_LOW) ? Seats.WHEEL_HIGH
                : (cur == Seats.WHEEL_HIGH || cur == Seats.WHEEL_MED) ? Seats.WHEEL_OFF : Seats.WHEEL_LOW;
        NagService.pulseSetWheel(this, next);
        renderDynamicControls();
        toast("Wheel Heat: " + Seats.WHEEL_WORDS[next]);
    }

    private View buildBodyCard() {
        LinearLayout c = card();
        TextView hdr = txt("DYNAMIC BODY CONTROLS", 11, BrandConfig.SUB, true);
        hdr.setLetterSpacing(0.1f);
        hdr.setPadding(0, 0, 0, dp(6));
        c.addView(hdr);

        // Sunshade row: a 0–100% slider across the card.
        LinearLayout shRow = new LinearLayout(this);
        shRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout sliderBox = new LinearLayout(this);
        sliderBox.setOrientation(LinearLayout.HORIZONTAL);
        sliderBox.setGravity(Gravity.CENTER_VERTICAL);
        sliderBox.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        sliderBox.setPadding(dp(12), 0, dp(10), 0);

        shadePctLbl = txt("Shade 0%", 13, BrandConfig.TEXT, true);
        shadePctLbl.setMinWidth(dp(74));
        sliderBox.addView(shadePctLbl);

        shadeSlider = new SeekBar(this);
        shadeSlider.setMax(20); // 0..20 => 0%..100% in 5% steps
        shadeSlider.getProgressDrawable().setTint(BrandConfig.ACCENT);
        shadeSlider.getThumb().setTint(BrandConfig.ACCENT);
        shadeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    shadePctLbl.setText("Shade " + (progress * 5) + "%");
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                shadeDragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                shadeDragging = false;
                int pct = bar.getProgress() * 5;
                NagService.pulseShadePercent(LauncherActivity.this, pct);
                shadeMovingUntil = SystemClock.elapsedRealtime() + 8000;
                shadeTargetOpen = pct >= 25;
                shadeHasOptimistic = true;
                shadePctLbl.setText("Shade " + pct + "%");
                renderDynamicControls();
                toast("Sunshade -> " + pct + "%");
            }
        });
        sliderBox.addView(shadeSlider, new LinearLayout.LayoutParams(0, -2, 1f));
        shRow.addView(sliderBox, new LinearLayout.LayoutParams(-1, -1, 1f));
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(-1, 0, 0.75f);
        c.addView(shRow, shLp);

        // One row of body icons: sunshade, windows and tailgate each show their own state and the
        // arrow in the corner is the action a tap will take.
        LinearLayout bodyRow = new LinearLayout(this);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-1, 0, 1.25f);
        bLp.topMargin = dp(8);
        shadeDynBtn = new IconTile(R.drawable.ic_sunshade_closed, "Sunshade", "Sunshade", this::onShadeDynTap);
        winDynBtn = new IconTile(R.drawable.ic_window_closed, "Windows", "Windows", this::onWinDynTap);
        tgDynBtn = new IconTile(R.drawable.ic_tailgate_closed, "Tailgate", "Tailgate", this::onTgDynTap);
        shadeDynBtn.setIconSize(48);
        winDynBtn.setIconSize(48);
        tgDynBtn.setIconSize(48);
        bodyRow.addView(shadeDynBtn, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(0, -1, 1f);
        wLp.leftMargin = dp(8);
        bodyRow.addView(winDynBtn, wLp);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, -1, 1f);
        tLp.leftMargin = dp(8);
        bodyRow.addView(tgDynBtn, tLp);
        c.addView(bodyRow, bLp);
        return c;
    }

    private boolean isShadeOpen() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null && t.sunshadePct >= 0 && !shadeHasOptimistic) return t.sunshadePct >= 25;
        if (shadeHasOptimistic) return shadeTargetOpen;
        return t != null && t.sunshadePct >= 25;
    }

    private void onShadeDynTap() {
        long now = SystemClock.elapsedRealtime();
        if (now < shadeMovingUntil) {
            NagService.pulseShade(this, PulseFeatures.SHADE_STOP);
            shadeMovingUntil = 0;
            renderDynamicControls();
            toast("Stopped sunshade");
            return;
        }
        boolean open = isShadeOpen();
        if (open) {
            NagService.pulseShade(this, PulseFeatures.SHADE_CLOSE);
            shadeTargetOpen = false;
            toast("Closing sunshade");
        } else {
            NagService.pulseShade(this, PulseFeatures.SHADE_OPEN);
            shadeTargetOpen = true;
            toast("Opening sunshade");
        }
        shadeHasOptimistic = true;
        shadeMovingUntil = now + 10000;
        renderDynamicControls();
    }

    private boolean isWinOpen() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null && t.windowOpenPct >= 0 && !winHasOptimistic) return t.windowOpenPct > 0;
        if (winHasOptimistic) return winAssumedOpen;
        return t != null && t.windowOpenPct > 0;
    }

    private void onWinDynTap() {
        boolean open = isWinOpen();
        if (open) {
            NagService.pulseWindows(this, 0);
            winAssumedOpen = false;
            toast("Closing all 4 windows");
        } else {
            NagService.pulseWindows(this, 10);
            winAssumedOpen = true;
            toast("Venting all 4 windows (10%)");
        }
        winHasOptimistic = true;
        winAskedAt = SystemClock.elapsedRealtime();
        renderDynamicControls();
    }

    private boolean isTgOpen() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null && t.tailgateState >= 0 && !tgHasOptimistic) return t.tailgateState == 1;
        if (tgHasOptimistic) return tgTargetOpen;
        return t != null && t.tailgateState == 1;
    }

    private void onTgDynTap() {
        long now = SystemClock.elapsedRealtime();
        if (now < tgMovingUntil) {
            NagService.pulseTailgate(this, PulseFeatures.TAILGATE_STOP);
            tgMovingUntil = 0;
            renderDynamicControls();
            toast("Stopped tailgate");
            return;
        }
        boolean open = isTgOpen();
        if (open) {
            NagService.pulseTailgate(this, PulseFeatures.TAILGATE_CLOSE);
            tgTargetOpen = false;
            toast("Closing tailgate");
        } else {
            NagService.pulseTailgate(this, PulseFeatures.TAILGATE_OPEN);
            tgTargetOpen = true;
            toast("Opening tailgate");
        }
        tgHasOptimistic = true;
        tgAskedAt = now;
        tgMovingUntil = now + 8000;
        renderDynamicControls();
    }

    private void addIconTile(LinearLayout row, int iconRes, String label, int accent, boolean active,
                             String desc, Runnable onClick, boolean margin) {
        IconTile b = new IconTile(iconRes, label, desc, onClick);
        b.set(iconRes, 0, 0, 0, accent, active, desc);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        if (margin) lp.leftMargin = dp(8);
        row.addView(b, lp);
    }

    /** An icon-first launcher button: the icon carries the control, dots carry the level, the
     *  corner arrow carries the next action (open / close), and a short label names the button. */
    private final class IconTile extends LinearLayout {
        private final ImageView icon;
        private final ImageView badge;
        private final Pips pips;
        private final TextView caption;
        private final FrameLayout iconBox;
        private int iconDp = 36;

        IconTile(int iconRes, String label, String desc, Runnable onClick) {
            super(LauncherActivity.this);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(2), dp(2), dp(2), dp(1));
            setClickable(true);
            setFocusable(true);
            setOnClickListener(v -> onClick.run());

            iconBox = new FrameLayout(LauncherActivity.this);
            icon = new ImageView(LauncherActivity.this);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iconBox.addView(icon, new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));

            badge = new ImageView(LauncherActivity.this);
            badge.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            badge.setVisibility(View.GONE);
            FrameLayout.LayoutParams badgeLp =
                    new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.END | Gravity.BOTTOM);
            badgeLp.rightMargin = dp(1);
            iconBox.addView(badge, badgeLp);
            addView(iconBox, new LinearLayout.LayoutParams(-1, 0, 1f));

            pips = new Pips();
            addView(pips, new LinearLayout.LayoutParams(-1, dp(7)));

            caption = txt(label, 12, BrandConfig.SUB, true);
            caption.setGravity(Gravity.CENTER);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setIncludeFontPadding(false);
            caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(caption, new LinearLayout.LayoutParams(-1, -2));

            set(iconRes, 0, 0, 0, BrandConfig.ACCENT, false, desc);
        }

        /** Use a bigger icon in the taller body card; the badge stays attached to its corner. */
        void setIconSize(int sizeDp) {
            iconDp = sizeDp;
            icon.setLayoutParams(new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
        }

        /** Mirror just the icon (not the badge/pips), for the passenger-side seat. */
        void setMirrored(boolean mirrored) {
            icon.setScaleX(mirrored ? -1f : 1f);
        }

        void set(int iconRes, int badgeRes, int level, int maxLevel,
                 int accent, boolean active, String desc) {
            icon.setImageResource(iconRes);
            icon.setColorFilter(active ? accent : BrandConfig.TEXT);
            if (badgeRes == 0) {
                badge.setVisibility(View.GONE);
            } else {
                badge.setImageResource(badgeRes);
                badge.setColorFilter(active ? accent : BrandConfig.TEXT);
                badge.setVisibility(View.VISIBLE);
            }
            pips.set(level, maxLevel, active ? accent : BrandConfig.DIM);
            caption.setTextColor(active ? accent : BrandConfig.SUB);
            setBackground(pillBg(active ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED, dp(12),
                    active ? accent : BrandConfig.LINE, dp(1)));
            setContentDescription(desc);
            setTooltipText(desc);
        }
    }

    /** The 1-2-3 level strip under seat and wheel icons (lit dots show the current setting). */
    private final class Pips extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lit, count, color = BrandConfig.DIM;

        Pips() {
            super(LauncherActivity.this);
            paint.setStyle(Paint.Style.FILL);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void set(int lit, int count, int color) {
            this.count = Math.max(0, count);
            this.lit = Math.max(0, Math.min(lit, this.count));
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (count <= 0) return;
            float r = dp(2.4f);
            float gap = dp(5f);
            float total = count * 2 * r + (count - 1) * gap;
            float x = (getWidth() - total) / 2f + r;
            float y = getHeight() / 2f;
            for (int i = 0; i < count; i++) {
                paint.setColor(i < lit ? color : BrandConfig.DIM);
                c.drawCircle(x, y, r, paint);
                x += 2 * r + gap;
            }
        }
    }

    private View buildDockBar() {
        TextView drawerBtn = txt(portrait ? "⊞  All Apps" : "⊞  Apps", 15, BrandConfig.ACCENT, true);
        drawerBtn.setGravity(Gravity.CENTER);
        drawerBtn.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(12), BrandConfig.ACCENT_PRIMARY, dp(1)));
        drawerBtn.setPadding(dp(18), 0, dp(18), 0);
        drawerBtn.setClickable(true);
        drawerBtn.setOnClickListener(v -> openAppDrawer(-1));

        dockSlotsRow = new LinearLayout(this);
        dockSlotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dockSlotsRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView pulseBtn = txt("⚡ Pulse Hub", 15, BrandConfig.BG, true);
        pulseBtn.setGravity(Gravity.CENTER);
        pulseBtn.setBackground(pillBg(BrandConfig.ACCENT, dp(12), 0, 0));
        pulseBtn.setPadding(dp(18), 0, dp(18), 0);
        pulseBtn.setClickable(true);
        pulseBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class);
            startActivity(i);
        });

        if (portrait) {
            LinearLayout dock = new LinearLayout(this);
            dock.setOrientation(LinearLayout.VERTICAL);
            dock.setBackground(pillBg(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
            dock.setPadding(dp(10), dp(8), dp(10), dp(8));

            dock.addView(dockSlotsRow, new LinearLayout.LayoutParams(-1, 0, 1f));

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(-1, dp(42));
            actLp.topMargin = dp(6);
            actions.addView(drawerBtn, new LinearLayout.LayoutParams(0, -1, 1f));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, -1, 1f);
            pLp.leftMargin = dp(8);
            actions.addView(pulseBtn, pLp);
            dock.addView(actions, actLp);
            return dock;
        }

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setBackground(pillBg(BrandConfig.CARD, dp(16), BrandConfig.LINE, dp(1)));
        dock.setPadding(dp(12), dp(6), dp(12), dp(6));

        dock.addView(drawerBtn, new LinearLayout.LayoutParams(-2, -1));
        LinearLayout.LayoutParams slotsLp = new LinearLayout.LayoutParams(0, -1, 1f);
        slotsLp.leftMargin = dp(10);
        slotsLp.rightMargin = dp(10);
        dock.addView(dockSlotsRow, slotsLp);
        dock.addView(pulseBtn, new LinearLayout.LayoutParams(-2, -1));
        return dock;
    }

    private void rebuildDock() {
        if (dockSlotsRow == null) return;
        dockSlotsRow.removeAllViews();
        List<String> pkgs = LauncherStore.getDockPackages(this);
        for (int i = 0; i < LauncherStore.DOCK_SLOTS; i++) {
            final int slotIdx = i;
            final String pkg = pkgs.get(i);
            LauncherStore.AppEntry entry = LauncherStore.findByPkg(this, pkg);

            LinearLayout slot = new LinearLayout(this);
            slot.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            slot.setGravity(Gravity.CENTER);
            slot.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            slot.setPadding(dp(portrait ? 4 : 10), dp(4), dp(portrait ? 4 : 10), dp(4));
            slot.setClickable(true);

            if (entry != null) {
                if (entry.icon != null) {
                    ImageView iv = new ImageView(this);
                    iv.setImageDrawable(entry.icon);
                    int sz = dp(portrait ? 30 : 34);
                    slot.addView(iv, new LinearLayout.LayoutParams(sz, sz));
                }
                TextView lbl = txt(entry.label, portrait ? 11 : 13, BrandConfig.TEXT, true);
                lbl.setSingleLine(true);
                lbl.setEllipsize(TextUtils.TruncateAt.END);
                if (portrait) {
                    lbl.setGravity(Gravity.CENTER);
                    lbl.setPadding(0, dp(2), 0, 0);
                } else {
                    lbl.setPadding(dp(8), 0, 0, 0);
                }
                slot.addView(lbl);
                slot.setOnClickListener(v -> LauncherStore.launchApp(this, entry.pkg));
            } else {
                TextView plus = txt(portrait ? "+ Pin" : "+ Pin App", portrait ? 11 : 13, BrandConfig.SUB, false);
                slot.addView(plus);
                slot.setOnClickListener(v -> openAppDrawer(slotIdx));
            }
            slot.setOnLongClickListener(v -> {
                openAppDrawer(slotIdx);
                return true;
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) lp.leftMargin = dp(portrait ? 6 : 8);
            dockSlotsRow.addView(slot, lp);
        }
    }

    /** Full-screen smooth App Drawer. When pinSlot >= 0, tapping an app pins it to that dock slot. */
    private void openAppDrawer(final int pinSlot) {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(BrandConfig.BG);
        wrap.setPadding(dp(24), dp(18), dp(24), dp(18));

        // Header + Search + Close
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        String title = pinSlot >= 0 ? ("Pick App for Dock Slot #" + (pinSlot + 1)) : "All Apps (long-press to pin)";
        top.addView(txt(title, 20, BrandConfig.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));

        final EditText search = new EditText(this);
        search.setHint("Search apps...");
        search.setHintTextColor(BrandConfig.SUB);
        search.setTextColor(BrandConfig.TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(pillBg(BrandConfig.RAISED, dp(10), BrandConfig.LINE, dp(1)));
        search.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(portrait ? 190 : 260), -2);
        sLp.rightMargin = dp(12);
        top.addView(search, sLp);

        TextView closeBtn = topActionBtn("Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss);
        top.addView(closeBtn);
        wrap.addView(top, new LinearLayout.LayoutParams(-1, -2));

        final GridLayout grid = new GridLayout(this);
        grid.setColumnCount(portrait ? 4 : 6);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(grid, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        svLp.topMargin = dp(16);
        wrap.addView(sv, svLp);

        final List<LauncherStore.AppEntry> all = LauncherStore.getApps(this, false);
        final Runnable populate = new Runnable() {
            @Override
            public void run() {
                String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
                grid.removeAllViews();
                for (final LauncherStore.AppEntry app : all) {
                    if (!q.isEmpty() && !app.label.toLowerCase(Locale.ROOT).contains(q)) continue;
                    LinearLayout item = new LinearLayout(LauncherActivity.this);
                    item.setOrientation(LinearLayout.VERTICAL);
                    item.setGravity(Gravity.CENTER);
                    item.setBackground(pillBg(BrandConfig.CARD, dp(14), BrandConfig.LINE, dp(1)));
                    item.setPadding(dp(10), dp(14), dp(10), dp(12));
                    item.setClickable(true);

                    if (app.icon != null) {
                        ImageView iv = new ImageView(LauncherActivity.this);
                        iv.setImageDrawable(app.icon);
                        item.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
                    }
                    TextView name = txt(app.label, 13, BrandConfig.TEXT, true);
                    name.setSingleLine(true);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    name.setGravity(Gravity.CENTER);
                    name.setPadding(0, dp(8), 0, 0);
                    item.addView(name, new LinearLayout.LayoutParams(-1, -2));

                    item.setOnClickListener(v -> {
                        if (pinSlot >= 0) {
                            LauncherStore.setDockSlot(LauncherActivity.this, pinSlot, app.pkg);
                            rebuildDock();
                            toast("Pinned " + app.label + " to Dock");
                            dlg.dismiss();
                        } else {
                            dlg.dismiss();
                            LauncherStore.launchApp(LauncherActivity.this, app.pkg);
                        }
                    });
                    item.setOnLongClickListener(v -> {
                        int targetSlot = pinSlot >= 0 ? pinSlot : 0;
                        LauncherStore.setDockSlot(LauncherActivity.this, targetSlot, app.pkg);
                        rebuildDock();
                        toast("Pinned " + app.label + " to Dock slot #" + (targetSlot + 1));
                        return true;
                    });

                    GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                    glp.width = 0;
                    glp.height = dp(112);
                    glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                    glp.setMargins(dp(6), dp(6), dp(6), dp(6));
                    grid.addView(item, glp);
                }
            }
        };
        populate.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { populate.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        dlg.setContentView(wrap);
        dlg.show();
    }

    private void render() {
        Date now = new Date();
        clockTv.setText(clockFmt.format(now));
        dateTv.setText(dateFmt.format(now));
        if (driverBtn != null) {
            int cur = Drivers.current(this);
            boolean two = Drivers.two(this);
            String dName = two ? Drivers.name(this, cur) : "Drivers";
            int col = two ? Drivers.colour(this, cur) : BrandConfig.ACCENT;
            driverBtn.setText("👤 " + dName);
            driverBtn.setTextColor(col);
            driverBtn.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10), col, dp(1)));
        }

        Trips.Reading r = NagService.live;
        int soc = r == null ? -1 : r.soc;
        heroSoc.setText(soc < 0 ? "—%" : soc + "%");

        int ver = NagService.tripsVersion;
        if (cachedTrips == null || cachedTripsVer != ver) {
            NagService.ensureTripsImported(this);
            cachedTrips = Trips.load(new java.io.File(getFilesDir(), NagService.TRIPS_FILE));
            cachedTripsVer = ver;
        }
        PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(cachedTrips, r);
        int carRange = r == null ? -1 : r.range;
        String combined = Trips.rangeText(carRange, rr.realKm);
        if (rr.realKm >= 0) {
            heroRange.setText(combined);
            heroRange.setTextColor(BrandConfig.ACCENT);
            String full = rr.fullKm > 0 ? (" · 100% ≈ " + rr.fullKm + " km") : "";
            heroRangeSub.setText(PulseFeatures.effText(rr.recentEff) + full);
        } else {
            heroRange.setText(combined.isEmpty() ? "— km" : combined);
            heroRange.setTextColor(BrandConfig.ACCENT_TEXT);
            heroRangeSub.setText("Drive 10+ km with Trips on for real-world range");
        }
        if (heroBar != null) {
            heroBar.setLow(soc >= 0 && soc <= BatteryScreen.LOW_PCT);
            heroBar.set(-1, Math.max(0, soc), false);
        }
        if (r != null && r.speed > 0.5f) {
            heroSpeed.setText(Math.round(r.speed) + " km/h");
            heroSpeed.setTextColor(BrandConfig.ACCENT);
        } else {
            heroSpeed.setText("PARKED");
            heroSpeed.setTextColor(BrandConfig.SUB);
        }

        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        if (t != null) {
            int dm = t.driveMode;
            pillMode.setText("Mode: " + PulseFeatures.driveModeLabel(dm) + " ↻");
            int dmColor = dm == 1 ? BrandConfig.GREEN
                    : dm == 2 ? BrandConfig.WARN
                    : dm == 3 ? 0xFF60A5FA
                    : BrandConfig.ACCENT_TEXT;
            pillMode.setTextColor(dmColor);
            pillMode.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10),
                    dm >= 0 ? dmColor : BrandConfig.LINE, dp(1)));
            pillRegen.setText("Regen: " + PulseFeatures.regenLabel(t.regen));
            String v12 = PulseFeatures.voltage12vLabel(t.battery12v, t.undervoltage12v);
            pill12v.setText("12V: " + v12);
            pill12v.setTextColor("Low".equals(v12) ? BrandConfig.WARN : BrandConfig.GREEN);
            pillOutTemp.setText(Float.isNaN(t.outsideTemp) ? "—°C" : Math.round(t.outsideTemp) + "°C");

            String setL = t.mainTemp > 0 ? t.mainTemp + "°C" : "—";
            String setR = t.deputyTemp > 0 ? t.deputyTemp + "°C" : "—";
            heroCabin.setText("A/C Set: " + setL + " / " + setR);
            heroShade.setText("Sunshade: " + (t.sunshadePct >= 0 ? t.sunshadePct + "%" : "—"));

            tpFl.setText(PulseFeatures.tyreText(t.fl));
            tpFr.setText(PulseFeatures.tyreText(t.fr));
            tpRl.setText(PulseFeatures.tyreText(t.rl));
            tpRr.setText(PulseFeatures.tyreText(t.rr));
            float[] allPsi = {
                    PulseFeatures.tyrePsi(t.fl), PulseFeatures.tyrePsi(t.fr),
                    PulseFeatures.tyrePsi(t.rl), PulseFeatures.tyrePsi(t.rr)
            };
            styleTpTile(tpTileFl, tpFl, PulseFeatures.tyreAlertLevel(allPsi[0], allPsi));
            styleTpTile(tpTileFr, tpFr, PulseFeatures.tyreAlertLevel(allPsi[1], allPsi));
            styleTpTile(tpTileRl, tpRl, PulseFeatures.tyreAlertLevel(allPsi[2], allPsi));
            styleTpTile(tpTileRr, tpRr, PulseFeatures.tyreAlertLevel(allPsi[3], allPsi));

            // Clear optimistic overrides once real telemetry settles
            long nowMs = SystemClock.elapsedRealtime();
            if (nowMs >= shadeMovingUntil && t.sunshadePct >= 0) shadeHasOptimistic = false;
            if (nowMs >= tgMovingUntil && t.tailgateState >= 0) tgHasOptimistic = false;
            // The windows guess goes once the car has answered that tap: read back, or held
            // back because the car isn't in Park.
            if (winHasOptimistic && NagService.pulseWindowsAnsweredAt >= winAskedAt && t.windowOpenPct >= 0) {
                winHasOptimistic = false;
            }
        }
        // A tailgate tap held back for Park moved nothing: no Stop button, no guess.
        if (tgHasOptimistic && NagService.pulseTailgateHeldAt >= tgAskedAt) {
            tgHasOptimistic = false;
            tgMovingUntil = 0;
        }

        renderPowerMeter();
        renderDynamicControls();
        renderMedia();
    }

    private void styleTpTile(LinearLayout tile, TextView val, int alertLevel) {
        if (tile == null || val == null) return;
        if (alertLevel >= 2) {
            tile.setBackground(pillBg(0xFF2E1418, dp(12), 0xFFEF4444, dp(2)));
            val.setTextColor(0xFFEF4444);
        } else if (alertLevel == 1) {
            tile.setBackground(pillBg(0xFF2B2110, dp(12), BrandConfig.WARN, dp(1)));
            val.setTextColor(BrandConfig.WARN);
        } else {
            tile.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
            val.setTextColor(BrandConfig.TEXT);
        }
    }

    private void renderPowerMeter() {
        // Current Trip strip (shown whenever a trip is active)
        if (tripStripTv != null) {
            String ts = PulseFeatures.formatTripStrip(NagService.tripNow);
            if (!ts.isEmpty()) {
                tripStripTv.setText(ts);
                tripStripTv.setVisibility(View.VISIBLE);
            } else {
                tripStripTv.setVisibility(View.GONE);
            }
        }

        // Swap Power/Regen meter for Live Charging Banner when plugged in
        if (NagService.plugged && chargeSection != null && powerSection != null) {
            powerSection.setVisibility(View.GONE);
            chargeSection.setVisibility(View.VISIBLE);
            float ckw = NagService.chargeKw;
            if (NagService.chargeDone) {
                chargeTitleTv.setText("⚡ CHARGE COMPLETE");
            } else if (!Float.isNaN(ckw) && ckw > 0.1f) {
                chargeTitleTv.setText(String.format(Locale.US, "⚡ CHARGING  ·  %.1f kW", ckw));
            } else {
                chargeTitleTv.setText("⚡ PLUGGED IN");
            }
            String eta = PulseFeatures.formatEta(NagService.chargeRestMin);
            Trips.Reading r = NagService.live;
            int soc = r != null ? r.soc : -1;
            chargeEtaTv.setText(!eta.isEmpty() ? (eta + " to 100%") : (soc >= 0 ? soc + "%" : ""));
            if (chargeBar != null) {
                chargeBar.setLow(false);
                chargeBar.set(-1, Math.max(0, soc), true);
            }
            return;
        }
        if (chargeSection != null && powerSection != null) {
            chargeSection.setVisibility(View.GONE);
            powerSection.setVisibility(View.VISIBLE);
        }

        if (powerMeter == null || powerValTv == null) return;
        float kw = NagService.pulsePowerKw;
        if (Float.isNaN(kw) && NagService.pulseTelemetry != null) {
            kw = NagService.pulseTelemetry.livePowerKw;
        }
        powerMeter.setPowerKw(kw);
        if (Float.isNaN(kw)) {
            powerValTv.setText("— kW");
            powerValTv.setTextColor(BrandConfig.SUB);
        } else if (kw <= -1f) {
            powerValTv.setText(PulseFeatures.powerKwText(kw) + " REGEN");
            powerValTv.setTextColor(BrandConfig.GREEN);
        } else if (kw >= 1f) {
            powerValTv.setText(PulseFeatures.powerKwText(kw) + " USAGE");
            powerValTv.setTextColor(0xFFEF4444);
        } else {
            powerValTv.setText("0 kW");
            powerValTv.setTextColor(BrandConfig.SUB);
        }
    }

    /** Center-zero bidirectional EV power bar: Green left for Regen, Red right for Power Usage. */
    private final class PowerMeterView extends View {
        private static final float MAX_REGEN_KW = 80f;
        private static final float MAX_USAGE_KW = 160f;
        private static final int COLOR_USAGE = 0xFFEF4444;
        private static final int COLOR_TRACK = 0xFF1B2432;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float targetKw = 0f;
        private float displayKw = 0f;
        private boolean animating;

        PowerMeterView() {
            super(LauncherActivity.this);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setPowerKw(float kw) {
            float next = Float.isNaN(kw) ? 0f : kw;
            if (Math.abs(next - targetKw) < 0.05f && !animating) return;
            targetKw = next;
            if (!animating) {
                animating = true;
                postOnAnimation(step);
            }
        }

        private final Runnable step = new Runnable() {
            @Override
            public void run() {
                float diff = targetKw - displayKw;
                if (Math.abs(diff) < 0.25f) {
                    displayKw = targetKw;
                    animating = false;
                    invalidate();
                    return;
                }
                displayKw += diff * 0.30f;
                invalidate();
                postOnAnimation(this);
            }
        };

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            float mid = w / 2f;

            // Background pill track
            paint.setColor(COLOR_TRACK);
            c.drawRoundRect(0, 0, w, h, r, r, paint);

            // Bidirectional fill from center
            if (displayKw < -0.2f) {
                float frac = Math.min(1f, (-displayKw) / MAX_REGEN_KW);
                float left = mid - frac * (mid - dp(2));
                paint.setColor(BrandConfig.GREEN);
                c.drawRoundRect(left, 0, mid, h, r, r, paint);
            } else if (displayKw > 0.2f) {
                float frac = Math.min(1f, displayKw / MAX_USAGE_KW);
                float right = mid + frac * (mid - dp(2));
                paint.setColor(COLOR_USAGE);
                c.drawRoundRect(mid, 0, right, h, r, r, paint);
            }

            // Crisp center zero tick
            paint.setColor(BrandConfig.TEXT);
            float tickW = dp(2);
            c.drawRoundRect(mid - tickW / 2f, 0, mid + tickW / 2f, h, tickW / 2f, tickW / 2f, paint);
        }
    }

    private void renderDynamicControls() {
        long now = SystemClock.elapsedRealtime();

        // 1. Dynamic Seat Controls (Ventilation when warm/hot, Heating when cold)
        boolean heat = isSeatHeatMode();
        if (seatModeChip != null) {
            String autoTag = seatModeOverride == 0 ? " (auto)" : "";
            seatModeChip.setImageResource(heat ? R.drawable.ic_heat : R.drawable.ic_cool);
            seatModeChip.setColorFilter(heat ? BrandConfig.WARN : BrandConfig.ACCENT);
            seatModeChip.setContentDescription("Seat mode: "
                    + (heat ? "heating" : "ventilation") + autoTag + ". Tap to switch.");
            seatModeChip.setTooltipText("Seat mode: "
                    + (heat ? "heating" : "ventilation") + autoTag + ". Tap to switch.");
            seatModeChip.setBackground(pillBg(BrandConfig.ACCENT_DEEP, dp(10),
                    heat ? BrandConfig.WARN : BrandConfig.ACCENT_PRIMARY, dp(1)));
        }
        styleSeatBtn(passSeatBtn, "Passenger", NagService.seatPass, heat);
        styleSeatBtn(driverSeatBtn, "Driver", NagService.seatDriver, heat);
        if (extraSeatBtn != null) {
            if (heat) {
                extraSeatBtn.setVisibility(View.VISIBLE);
                int w = NagService.wheelHeat;
                int level = w == Seats.WHEEL_HIGH ? 3 : w == Seats.WHEEL_MED ? 2
                        : w == Seats.WHEEL_LOW ? 1 : 0;
                String state = level == 3 ? "high" : level == 2 ? "medium"
                        : level == 1 ? "low" : "off";
                extraSeatBtn.set(R.drawable.ic_steering, 0, level, 3, BrandConfig.WARN,
                        level > 0, "Steering wheel heat " + state);
            } else {
                extraSeatBtn.setVisibility(View.GONE);
            }
        }

        // 2. Dynamic Sunshade slider + Open / Stop / Close button
        PulseFeatures.Telemetry st = NagService.pulseTelemetry;
        if (!shadeDragging && shadeSlider != null && shadePctLbl != null && st != null && st.sunshadePct >= 0) {
            int p = Math.max(0, Math.min(100, st.sunshadePct));
            shadeSlider.setProgress(Math.round(p / 5f));
            shadePctLbl.setText("Shade " + p + "%");
        }
        if (shadeDynBtn != null) {
            if (now < shadeMovingUntil) {
                shadeDynBtn.set(R.drawable.ic_stop, 0, 0, 0,
                        BrandConfig.WARN, true, "Stop sunshade");
            } else {
                boolean open = isShadeOpen();
                shadeDynBtn.set(open ? R.drawable.ic_sunshade_open : R.drawable.ic_sunshade_closed,
                        open ? R.drawable.ic_arrow_down : R.drawable.ic_arrow_up,
                        0, 0, BrandConfig.ACCENT, open,
                        open ? "Sunshade open, tap to close" : "Sunshade closed, tap to open");
            }
        }

        // 3. Dynamic Windows button: Vent (10%) <-> Close All
        if (winDynBtn != null) {
            boolean open = isWinOpen();
            winDynBtn.set(open ? R.drawable.ic_window_open : R.drawable.ic_window_closed,
                    open ? R.drawable.ic_arrow_down : R.drawable.ic_arrow_up,
                    0, 0, BrandConfig.ACCENT, open,
                    open ? "Windows open, tap to close" : "Windows closed, tap to vent 10%");
        }

        // 4. Dynamic Tailgate button: Open -> Stop (while moving) -> Close
        if (tgDynBtn != null) {
            if (now < tgMovingUntil) {
                tgDynBtn.set(R.drawable.ic_stop, 0, 0, 0,
                        BrandConfig.WARN, true, "Stop tailgate");
            } else {
                boolean open = isTgOpen();
                tgDynBtn.set(open ? R.drawable.ic_tailgate_open : R.drawable.ic_tailgate_closed,
                        open ? R.drawable.ic_arrow_down : R.drawable.ic_arrow_up,
                        0, 0, BrandConfig.ACCENT, open,
                        open ? "Tailgate open, tap to close" : "Tailgate closed, tap to open");
            }
        }
    }

    private void styleSeatBtn(IconTile btn, String who, int cur, boolean heatMode) {
        if (btn == null) return;
        boolean curIsHeat = (cur == Seats.HEAT_LOW || cur == Seats.HEAT_HIGH);
        boolean curIsFan = (cur == Seats.FAN_LOW || cur == Seats.FAN_HIGH);
        int level = (curIsHeat || curIsFan) ? Seats.pickLevel(cur) : 0;
        boolean active = level > 0;
        // Always reflect the true active mode (Heat vs Ventilation) so Heating is never displayed
        // as active Ventilation when toggling the mode chip, and vice versa.
        boolean showHeat = curIsHeat ? true : curIsFan ? false : heatMode;
        String state = level == 2 ? "high" : level == 1 ? "low" : "off";
        btn.set(showHeat ? R.drawable.ic_seat_heat : R.drawable.ic_seat_vent, 0,
                level, 2, showHeat ? BrandConfig.WARN : BrandConfig.ACCENT, active,
                who + " seat " + (showHeat ? "heat " : "ventilation ") + state);
    }

    private void renderMedia() {
        MediaWidgetHelper.TrackInfo info = MediaWidgetHelper.read(this);
        mediaTitle.setText(info.title);
        mediaArtist.setText(info.artist);
        mediaApp.setText(info.appName.isEmpty() ? "NOW PLAYING" : info.appName.toUpperCase(Locale.ROOT));
        mediaPlayBtn.setText(info.playing ? "⏸" : "▶");
        if (info.art != null) {
            mediaArt.setImageBitmap(info.art);
        } else {
            mediaArt.setImageDrawable(null);
            mediaArt.setBackground(pillBg(BrandConfig.RAISED, dp(12), BrandConfig.LINE, dp(1)));
        }
    }

    private void showDriverModal() {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(pillBg(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        box.setPadding(dp(24), dp(20), dp(24), dp(20));
        box.setMinimumWidth(dp(portrait ? 380 : 480));

        TextView title = txt("Driver Profiles", 20, BrandConfig.TEXT, true);
        box.addView(title);
        TextView sub = txt(Drivers.two(this)
                        ? "Tap a driver to switch nags, seat position, seat comfort, and start-up apps."
                        : "Set up a second driver in Pulse Hub to switch profiles with one tap.",
                13, BrandConfig.SUB, false);
        sub.setPadding(0, dp(4), 0, dp(16));
        box.addView(sub);

        int count = Drivers.two(this) ? 2 : 1;
        int cur = Drivers.current(this);
        for (int i = 1; i <= count; i++) {
            final int driverNum = i;
            boolean active = (i == cur);
            int col = Drivers.colour(this, i);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(pillBg(active ? BrandConfig.ACCENT_DEEP : BrandConfig.RAISED,
                    dp(14), active ? col : BrandConfig.LINE, dp(active ? 2 : 1)));
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            row.setClickable(true);

            TextView badge = txt(Drivers.initials(this, i), 16, BrandConfig.BG, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(pillBg(col, dp(22), 0, 0));
            row.addView(badge, new LinearLayout.LayoutParams(dp(44), dp(44)));

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(14), 0, dp(10), 0);
            info.addView(txt(Drivers.name(this, i), 17, BrandConfig.TEXT, true));
            String meta = active ? "Active driver"
                    : (Drivers.seatSaved(this, i) ? "Tap to switch & move seat (in Park)" : "Tap to switch profile");
            info.addView(txt(meta, 13, active ? col : BrandConfig.SUB, false));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

            if (active) {
                TextView chk = txt("Active ✓", 13, col, true);
                row.addView(chk);
            }

            row.setOnClickListener(v -> {
                if (driverNum != Drivers.current(this)) {
                    NagService.switchDriver(this, driverNum, "launcher");
                    toast("Switched to " + Drivers.name(this, driverNum));
                    render();
                }
                dlg.dismiss();
            });

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 1) rLp.topMargin = dp(10);
            box.addView(row, rLp);
        }

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(18);

        TextView manageBtn = topActionBtn(Drivers.two(this) ? "Manage Profiles" : "Set up 2nd Driver",
                BrandConfig.RAISED, BrandConfig.ACCENT, () -> {
                    dlg.dismiss();
                    Intent i = new Intent(this, MainActivity.class);
                    i.putExtra("open_drivers", true);
                    startActivity(i);
                });
        footer.addView(manageBtn);

        TextView closeBtn = topActionBtn("Close", BrandConfig.RAISED, BrandConfig.TEXT, dlg::dismiss);
        addPill(footer, closeBtn);
        box.addView(footer, fLp);

        dlg.setContentView(box);
        dlg.show();
    }

    private void showDriveModePicker() {
        final String[] labels = {"Normal", "Eco", "Sport", "Snow"};
        new android.app.AlertDialog.Builder(this)
                .setTitle("Drive Mode")
                .setItems(labels, (d, which) -> {
                    NagService.pulseSetDriveMode(this, which);
                    toast("Drive Mode → " + labels[which]);
                    render();
                })
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
