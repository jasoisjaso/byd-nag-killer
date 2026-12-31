package au.jaso.naglab;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Live (#53, test build), laid out like a premium virtual cockpit: two round instruments with
 * the car between them. Left, speed, with the gear in it and the range under it. Right, power
 * (regen orange back from zero, red near full), with the drive mode and regen level in it and
 * the battery under it. Middle, the car from above with its tyre pressures, and this drive's
 * energy or the by-mode totals. Plugged in, the left dial is the battery and the right one the
 * charging power. Read-only, twice a second while the page is open; this drive's energy is
 * counted by the service whether the page is open or not. A figure the car doesn't give shows
 * "–", never a made-up number.
 */
public class LiveActivity extends Activity {
    // Speed, gear and power four times a second; the slow figures (charging, tyres, recent use,
    // drive mode, regen level) every 2 s. Each reading is a call into the car, so fewer = snappier.
    private static final long TICK_MS = 250;
    private static final int SLOW_EVERY = 8;
    /** Battery preheat (#69): the button, its two-tap logic, and a command on its way. */
    private PreheatButton preBtn;
    private final PreheatControl preCtl = new PreheatControl();
    private volatile boolean preBusy;
    private boolean preHas;
    private int preAllow = Integer.MIN_VALUE, preState = Integer.MIN_VALUE;
    private float[] slowLive;
    private float[] slowCharge;
    private long lastTickMs;
    private static final int BG = MainActivity.BG, TEXT = MainActivity.TEXT, SUB = MainActivity.SUB;
    private static final String NONE = "–";
    private static final String[] GEARS = {"P", "R", "N", "D"};

    private HandlerThread worker;
    private Handler bg;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private int ticks, mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE, socRead = -1;
    /** AdasClient.driveConfig, as of the last slow reading. */
    private int driveConfig = Integer.MIN_VALUE;

    private LiveDial speedDial, powerDial;
    private LiveViews.TyreCar car;
    private TextView tabDrive, tabModes, tyreLabel, twelveLine, rawLine;
    /** Power in PS instead of kW (#53): a tap on the power dial switches. */
    private boolean ps;
    /** The settings box (#53: Pama found the switches across the top distracting): the mini
     *  window and its two settings, and Show on dash, behind one button in the top bar. */
    private View settingsBtn, settingsScrim;
    private LinearLayout settingsCard, miniMore;
    private Toggle miniTg, homeTg, dashTg, navWakeTg, longTg, overTg, mediaDashTg, sideCamTg, sideTg;
    /** The driver sits on the left (#53): settings button bottom left, not top right. */
    private boolean driverLeft;
    private static volatile String propArea, propCode;
    private static volatile boolean propsRead;
    private View navWakeRow, longRow, overRow, mediaDashRow, sideCamRow;
    private TextView overNote;
    /** The settings box's two pages: the switches, and the look (DashStyle). */
    private LinearLayout settingsMain, settingsLookPage;
    private TextView lookSummary;
    /** The look page's rows: their current value, and its colour dot (null: no dot). */
    private final TextView[] lookVal = new TextView[5];
    private final View[] lookDot = new View[5];
    private android.widget.SeekBar solidBar;
    private final TextView[] aNum = new TextView[3], aUnit = new TextView[3], aLabel = new TextView[3];
    /** This drive's top speed, peak power and peak regen (#53), as figures under the first row. */
    private final TextView[] bNum = new TextView[3], bUnit = new TextView[3], bLabel = new TextView[3];
    private View peaksRow;
    /** #118: this drive against recent use, the dash's scale. */
    private LiveCompare compareRow;
    /** The rule under a chosen tab, in the drive mode's colour as on the dash. */
    private int ruleColor = TEXT;
    private View drivePanel;
    private LinearLayout modesPanel;
    private boolean showModes, wasCharging;
    private int seenMode = Integer.MIN_VALUE, seenRegen = Integer.MIN_VALUE, statsTick;
    private float lastLoggedPower = Float.NaN;
    private long lastLogAt;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Lang.apply(this);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(build());
    }

    @Override
    protected void onResume() {
        super.onResume();
        running = true;
        NagService.liveOpen = true;
        worker = new HandlerThread("naglab-live");
        worker.start();
        bg = new Handler(worker.getLooper());
        bg.post(this::tick);
    }

    @Override
    protected void onDestroy() {
        if (liveMap != null) liveMap.close();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        running = false;
        NagService.liveOpen = false;
        if (worker != null) worker.quitSafely();
        worker = null;
        super.onPause();
    }

    // ---- Reading (worker thread)

    private void tick() {
        if (!running) return;
        AdasClient adas = NagService.adasNow();
        final Snap s = new Snap();
        if (adas != null && adas.isReady()) {
            try {
                s.ok = true;
                long t0 = SystemClock.elapsedRealtime();
                s.speed = adas.speed();
                s.gear = adas.gear();
                boolean slow = ticks++ % SLOW_EVERY == 0 || slowLive == null
                        || (slowCharge != null && Live.charging((int) slowCharge[0]) && ticks % 2 == 0);
                if (slow) {
                    slowCharge = adas.readCharge();
                    slowLive = adas.readLive();
                    mode = adas.driveMode();
                    regen = adas.regenLevel();
                    driveConfig = adas.driveConfig();
                    socRead = adas.socNow();
                    preHas = adas.hasPreheatSwitch();
                    if (preHas) {
                        preAllow = adas.preheatAllow();
                        preState = adas.preheatState();
                    }
                } else {
                    float[] l = slowLive.clone();
                    l[0] = adas.power();
                    slowLive = l;
                }
                s.plug = (int) slowCharge[0];
                s.kw = slowCharge[1];
                s.rest = (int) slowCharge[2];
                s.state = (int) slowCharge[3];
                s.live = slowLive;
                lastTickMs = SystemClock.elapsedRealtime() - t0;
            } catch (Throwable t) {
                s.ok = false;
            }
        }
        s.mode = mode;
        s.regen = regen;
        s.driveConfig = driveConfig;
        s.preLook = PreheatControl.look(preHas, preAllow, preState);
        double driveKm;
        synchronized (Live.drive) {
            driveKm = Live.drive.km;
            s.outKwh = Live.drive.outKwh;
            s.inKwh = Live.drive.inKwh;
            s.peakOut = Live.drive.peakOut;
            s.peakIn = Live.drive.peakIn;
            s.topSpeed = Live.drive.topSpeed;
        }
        s.back = Live.drive.backPct();
        Trips.Reading r = NagService.live;
        s.soc = socRead >= 0 ? socRead : r == null ? -1 : r.soc;
        s.range = r == null ? -1 : r.range;
        s.real = r == null ? -1 : NagService.realRangeKm(this);
        // the same sources as the dash (NagService.dashLoop)
        s.use = Live.driveUse(NagService.tripNow, driveKm, s.outKwh, s.inKwh).per100;
        s.longTerm = NagService.dashLongOn(this);
        s.life100 = r == null || Float.isNaN(r.life100) ? Float.NaN : Units.per100Km(r.life100);
        final java.util.List<Routes.Point> pts = mapPoints();
        ui.post(() -> {
            show(s);
            showRoute(pts);
        });
        Handler h = bg;
        if (running && h != null) h.postDelayed(this::tick, TICK_MS);
    }

    private static final class Snap {
        boolean ok;
        float speed = Float.NaN, kw = Float.NaN, peakOut, peakIn, topSpeed;
        double outKwh, inKwh;
        int gear = -1, plug = -1, rest = -1, state = -1, soc = -1, range = -1, real = -1, back = -1;
        int mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE, driveConfig = Integer.MIN_VALUE;
        int preLook = PreheatControl.HIDDEN;
        float use = -1, life100 = Float.NaN;
        boolean longTerm;
        float[] live;
    }

    // ---- Showing (UI thread)

    private void show(Snap s) {
        if (isFinishing()) return;
        preBtn.set(s.preLook, preCtl.armed(SystemClock.elapsedRealtime()), preBusy);
        float[] v = s.live;
        if (v == null) {
            v = new float[8];
            java.util.Arrays.fill(v, Float.NaN);
        }
        float per100 = v[2];
        boolean charging = Live.charging(s.plug);
        if (charging != wasCharging) {   // plugged in or out: the page changes over, softly
            wasCharging = charging;
            for (View d : new View[]{speedDial, powerDial}) {
                d.setAlpha(0.4f);
                d.animate().alpha(1f).setDuration(260).start();
            }
        }
        String mk = Live.modeKey(s.mode), rk = Live.regenKey(s.regen);
        int mc = mk == null ? TEXT : Live.modeColor(s.mode);
        boolean high = s.regen == 3;
        if (mc != ruleColor) {
            ruleColor = mc;
            rules();
        }
        String regenText = rk == null ? "" : Words.t("live_regen") + " " + Words.t(rk);
        // a change while the page is open: tell the driver it took
        if (mk != null && seenMode != Integer.MIN_VALUE && s.mode != seenMode) {
            powerDial.flash(Words.t(mk), mc);
            speedDial.flash("", mc);
        } else if (rk != null && seenRegen != Integer.MIN_VALUE && s.regen != seenRegen) {
            powerDial.flash(regenText, MainActivity.ACCENT);
        }
        if (mk != null) seenMode = s.mode;
        if (rk != null) seenRegen = s.regen;

        String range = s.range >= 0 ? s.range + " km" : NONE;
        String real = s.real >= 0 ? Words.t("live_your_range") + "  ~" + s.real + " km" : "";
        String recent = Live.consumptionOk(per100) ? Words.t("live_recent") + "  " + one(per100) + " kWh/100" : "";
        boolean awd = Live.awd(s.driveConfig, v[1], s.peakOut);
        if (charging) {
            boolean on = s.state == 1 && !Float.isNaN(s.kw);
            speedDial.scale(0, 100, 0, 2.5f, 25, Float.NaN);
            speedDial.look(MainActivity.ACCENT, false);
            speedDial.value(s.soc >= 0 ? s.soc : Float.NaN, Float.NaN, Float.NaN);
            speedDial.centre(s.soc >= 0 ? String.valueOf(s.soc) : NONE, "%", Words.t("live_battery"), SUB);
            speedDial.top(Words.t(s.state == 2 ? "live_charge_done" : "live_charging"), MainActivity.ACCENT, "", SUB, false);
            speedDial.bottom(s.rest >= 0 ? (s.rest / 60) + ":" + String.format(java.util.Locale.US, "%02d", s.rest % 60) : NONE,
                    TEXT, Words.t("live_to_full"));
            float kwMax = Live.chargeDialMax(on ? s.kw : Float.NaN);
            powerDial.scale(0, kwMax, 0, kwMax / 40f, kwMax > 25 ? 50 : 5, Float.NaN);
            powerDial.look(MainActivity.ACCENT, false);
            powerDial.value(on ? s.kw : Float.NaN, Float.NaN, Float.NaN);
            powerDial.centre(on ? one(s.kw) : NONE, "kW", Words.t("live_charging"), MainActivity.ACCENT_TEXT);
            peaksRow.setVisibility(View.GONE);
            compareRow.setVisibility(View.GONE);
            powerDial.top(mk == null ? "" : Words.t(mk), mc, "", SUB, false);
            int add = on ? Live.kmPerHour(s.kw, per100) : -1;
            powerDial.bottom(add >= 0 ? "+" + add + " km" : NONE, MainActivity.ACCENT_TEXT, Words.t("live_per_hour"));
            a(0, s.range >= 0 ? String.valueOf(s.range) : NONE, "km", Words.t("live_range"), TEXT);
            a(1, s.real >= 0 ? "~" + s.real : NONE, "km", Words.t("live_your_range"), TEXT);
            a(2, Live.consumptionOk(per100) ? one(per100) : NONE, "kWh/100", Words.t("live_recent"), TEXT);
        } else {
            float sp = s.speed;
            speedDial.scale(0, Live.speedDialMax(awd, sp), 0, 5, 20, Float.NaN);
            speedDial.look(mc, false);
            speedDial.value(sp, Float.NaN, Float.NaN);
            speedDial.centre(Float.isNaN(sp) ? NONE : String.valueOf(Math.round(sp)), Words.t("live_kmh"), "", SUB);
            speedDial.gears(GEARS, gearIndex(s.gear));
            speedDial.bottom(range, TEXT, real);

            float d = Live.drive(v[0]);
            float driveMax = Live.driveDialMax(awd, d, s.peakOut);
            // In PS the whole dial is PS (scale, needle, peaks), not only the figure in it.
            powerDial.scale(-Live.power(Live.regenDialMax(ps), ps), Live.power(driveMax, ps), 0, Live.power(10, ps), 50,
                    Live.power(driveMax * 0.85f, ps));
            powerDial.look(mc, high);
            powerDial.value(Live.power(d, ps), s.peakOut > 1 ? Live.power(s.peakOut, ps) : Float.NaN,
                    s.peakIn > 1 ? -Live.power(s.peakIn, ps) : Float.NaN);
            boolean rg = !Float.isNaN(d) && d < -0.5f;
            powerDial.centre(Float.isNaN(d) ? NONE : Live.powerFigure(d, ps),
                    Live.powerUnit(ps, Words.t("live_ps_unit")),
                    Words.t(rg ? "live_regen" : "live_power"), rg ? MainActivity.ACCENT_TEXT : SUB);
            powerDial.top(mk == null ? "" : Words.t(mk), mc, regenText, high ? MainActivity.ACCENT : SUB, high);
            powerDial.bottom(s.soc >= 0 ? s.soc + " %" : NONE, Live.socColor(s.soc, TEXT), recent);
            logPower(sp, v[0], v[1]);

            boolean some = s.outKwh >= 0.005 || s.inKwh >= 0.005;
            a(0, some ? kwh(s.outKwh) : NONE, "kWh", Words.t("live_used"), mc);
            a(1, some ? kwh(s.inKwh) : NONE, "kWh", Words.t("live_recovered"), MainActivity.ACCENT_TEXT);
            a(2, s.back >= 0 ? String.valueOf(s.back) : NONE, "%", Words.t("live_back"), TEXT);
            peaksRow.setVisibility(View.VISIBLE);
            compareRow.setVisibility(View.VISIBLE);
            compareRow.set(Live.compare(s.use, s.longTerm ? s.life100 : per100), s.longTerm);
            String pu = Live.powerUnit(ps, Words.t("live_ps_unit"));
            b(0, s.topSpeed >= 1 ? String.valueOf(Math.round(s.topSpeed)) : NONE, "km/h", Words.t("live_top"), TEXT);
            b(1, s.peakOut >= 1 ? String.valueOf(Math.round(Live.power(s.peakOut, ps))) : NONE, pu, Words.t("live_peak"), mc);
            b(2, s.peakIn >= 1 ? String.valueOf(Math.round(Live.power(s.peakIn, ps))) : NONE, pu, Words.t("live_regen"),
                    MainActivity.ACCENT_TEXT);
        }

        car.set(new String[]{Live.tyreText(v[3]), Live.tyreText(v[4]), Live.tyreText(v[5]), Live.tyreText(v[6])},
                new String[4]);
        car.setDrive(charging ? Float.NaN : Live.drive(v[0]), awd, mc);
        String drive = awd ? Words.t("live_awd") : Live.rwd(s.driveConfig, v[1], s.peakOut) ? Words.t("live_rwd") : "";
        tyreLabel.setText((drive.isEmpty() ? "" : drive + "  ·  ") + Words.t("live_tyres"));
        showTwelve();
        if (showModes && statsTick++ % 4 == 0) fillModes();
        // For testers (#53): what the car handed over, untouched.
        // "Test build" only on test builds: a full release said it too (20 Dec).
        rawLine.setText((s.ok ? (Lang.testBuild(this) ? Words.t("live_test_note") + "   ·   " : "") : Words.t("live_no_car") + "   ·   ")
                + Words.t("live_raw") + " power " + raw(v[0]) + ", motor " + raw(v[1])
                + ", drive " + (s.driveConfig == Integer.MIN_VALUE ? NONE : s.driveConfig) + ", plug " + s.plug + "/" + s.state
                + ", mode " + (s.mode == Integer.MIN_VALUE ? NONE : s.mode)
                + ", regen " + (s.regen == Integer.MIN_VALUE ? NONE : s.regen) + ", read " + lastTickMs + " ms, dash " + NagService.dashState(this));
    }

    private static int gearIndex(int g) {
        switch (g) {
            case 1: return 0;
            case 2: return 1;
            case 3: return 2;
            case 4: return 3;
            default: return -1;
        }
    }

    /** By mode: each drive mode and regen level the car has been driven in, side by side. */
    /** The 12 V check's line (TwelveVolt), hidden until there's a reading. */
    void showTwelve() {
        TwelveVolt t = NagService.twelve(this);
        int st = t.status(System.currentTimeMillis());
        String key = TwelveVolt.key(st);
        if (key == null) {
            twelveLine.setVisibility(View.GONE);
            return;
        }
        twelveLine.setText(st == TwelveVolt.WATCH ? Words.f(key, t.lowDrives(System.currentTimeMillis()), t.lastVolts)
                : Words.f(key, t.lastVolts));
        twelveLine.setTextColor(TwelveVolt.warn(st) ? MainActivity.WARN : SUB);
        twelveLine.setVisibility(View.VISIBLE);
    }

    private void fillModes() {
        modesPanel.removeAllViews();
        java.util.List<double[]> rows = Live.stats.list();
        LinearLayout head = new LinearLayout(this);
        head.addView(text("", 14, SUB), new LinearLayout.LayoutParams(0, -2, 1.7f));
        for (String k : new String[]{"live_m_use", "live_back", "live_m_km"}) {
            TextView t = text(Words.t(k), 13, SUB);
            t.setGravity(Gravity.END);
            head.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        modesPanel.addView(head);
        int shown = 0;
        for (double[] r : rows) {
            int m = (int) r[0], g = (int) r[1];
            if (Live.modeKey(m) == null || Live.regenKey(g) == null) continue;
            if (r[2] < 0.05 && r[3] + r[4] < 0.005) continue;
            if (shown++ >= 6) break;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, 0);
            LinearLayout name = new LinearLayout(this);
            name.setGravity(Gravity.CENTER_VERTICAL);
            View dot = new View(this);
            dot.setBackground(pill(Live.modeColor(m)));
            name.addView(dot, new LinearLayout.LayoutParams(dp(9), dp(9)));
            TextView n = text(Words.t(Live.modeKey(m)) + " · " + Words.t(Live.regenKey(g)), 16, TEXT);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.END);
            n.setPadding(dp(10), 0, 0, 0);
            name.addView(n);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1.7f));
            float p100 = Live.per100(r[2], r[3], r[4]);
            int back = Live.backPct(r[3], r[4]);
            String km = r[2] < 10 ? String.format(java.util.Locale.US, "%.1f", r[2]) : String.valueOf(Math.round(r[2]));
            String[] f = {p100 >= 0 ? one(p100) : NONE, back >= 0 ? back + " %" : NONE, km};
            for (int i = 0; i < 3; i++) {
                TextView t = text(f[i], 20, i == 1 ? MainActivity.ACCENT_TEXT : TEXT);
                t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
                t.setGravity(Gravity.END);
                row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            modesPanel.addView(row);
        }
        TextView e = text(Words.t(shown == 0 ? "live_modes_empty" : "live_modes_note"), 13, SUB);
        e.setPadding(0, dp(12), 0, 0);
        modesPanel.addView(e);
    }

    /** The settings box's switches as they stand. */
    private void settingsLook() {
        boolean mini = NagService.miniWanted(this);
        miniTg.setOn(mini, true);
        miniMore.setVisibility(mini ? View.VISIBLE : View.GONE);
        homeTg.setOn(NagService.miniHomeOnly(this), true);
        boolean dash = NagService.dashWanted(this);
        dashTg.setOn(dash, true);
        navWakeTg.setOn(NagService.navWakeOn(this), true);
        navWakeRow.setVisibility(dash ? View.VISIBLE : View.GONE);
        longTg.setOn(NagService.dashLongOn(this), true);
        longRow.setVisibility(dash ? View.VISIBLE : View.GONE);
        overTg.setOn(NagService.dashOverOn(this), true);
        // without its permission the switch does nothing (3HXDF8): say so where it is
        overNote.setText(Words.t(NagService.adbPermitted(this) ? "live_dash_over_phone_note" : "live_dash_over_phone_need"));
        overRow.setVisibility(dash ? View.VISIBLE : View.GONE);
        mediaDashTg.setOn(NagService.dashMediaOn(this), true);
        mediaDashRow.setVisibility(dash ? View.VISIBLE : View.GONE);
        sideCamTg.setOn(NagService.sideCamOn(this), true);
        sideCamRow.setVisibility(dash && Trips.CAR == CarModel.SEALION_7 ? View.VISIBLE : View.GONE);
        sideTg.setOn(driverLeft, false);
        lookShow();
    }

    /** The look page's values as saved. */
    private void lookShow() {
        DashStyle s = NagService.dashStyle(this);
        String[] w = {Words.t(DashStyle.layoutWord(s.layout)), Words.t(DashStyle.colourWord(s.colour)),
                Words.t(DashStyle.regenWord(s.regen)), Words.t(DashStyle.tileWord(s.left)),
                Words.t(DashStyle.tileWord(s.right))};
        for (int i = 0; i < 5; i++) lookVal[i].setText(w[i]);
        int fixed = DashStyle.fixed(s.colour, false);
        dot(lookDot[1], fixed);
        dot(lookDot[2], DashStyle.regenColour(s.regen, false, MainActivity.ACCENT));
        lookSummary.setText(w[0] + " · " + w[1]);
    }

    private void dot(View d, int color) {
        d.setVisibility(color == 0 ? View.GONE : View.VISIBLE);
        if (color != 0) d.setBackground(MainActivity.round(color, dp(8)));
    }

    /** Which page of the settings box shows. */
    private void lookPage(boolean look) {
        settingsMain.setVisibility(look ? View.GONE : View.VISIBLE);
        settingsLookPage.setVisibility(look ? View.VISIBLE : View.GONE);
        if (look) {
            lookShow();
            settingsLookPage.setAlpha(0f);
            settingsLookPage.setTranslationX(dp(24));
            settingsLookPage.animate().alpha(1f).translationX(0).setDuration(160).start();
        }
    }

    /** A tap on look row i: the next choice, saved; the dash and mini pick it up on their next frame. */
    private void lookNext(int i) {
        DashStyle s = NagService.dashStyle(this);
        String[] keys = {DashStyle.KEY_LAYOUT, DashStyle.KEY_COLOUR, DashStyle.KEY_REGEN, DashStyle.KEY_LEFT,
                DashStyle.KEY_RIGHT};
        int[] v = {s.layout, s.colour, s.regen, s.left, s.right};
        int[] n = {DashStyle.LAYOUTS, DashStyle.COLOURS, DashStyle.REGENS, DashStyle.TILES, DashStyle.TILES};
        getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putInt(keys[i], DashStyle.next(v[i], n[i])).apply();
        lookShow();
    }

    /** One line of the look page: its name, then its value and a chevron. A tap moves to the next value. */
    private LinearLayout choiceRow(String name, int i) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        TextView n = text(name, 19, TEXT);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1f);
        np.rightMargin = dp(16);
        row.addView(n, np);
        View d = new View(this);
        d.setVisibility(View.GONE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(16), dp(16));
        dl.rightMargin = dp(10);
        row.addView(d, dl);
        lookDot[i] = d;
        TextView v = text("", 19, MainActivity.ACCENT_TEXT);
        v.setSingleLine(true);
        row.addView(v);
        lookVal[i] = v;
        TextView ch = text("›", 24, SUB);
        ch.setPadding(dp(12), 0, 0, dp(3));
        row.addView(ch);
        row.setClickable(true);
        row.setContentDescription(name);
        row.setOnClickListener(x -> lookNext(i));
        return row;
    }

    private void settings(boolean open) {
        if (open) {
            settingsLook();
            lookPage(false);
        }
        settingsCard.setVisibility(open ? View.VISIBLE : View.GONE);
        settingsScrim.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            settingsCard.setAlpha(0f);
            settingsCard.setTranslationY(driverLeft ? dp(8) : -dp(8));
            settingsCard.animate().alpha(1f).translationY(0).setDuration(160).start();
        }
    }

    @Override
    public void onBackPressed() {
        if (settingsLookPage != null && settingsLookPage.getVisibility() == View.VISIBLE) lookPage(false);
        else if (settingsCard != null && settingsCard.getVisibility() == View.VISIBLE) settings(false);
        else super.onBackPressed();
    }

    /** One line of the settings box: its name, and a switch. A tap anywhere on it flips. */
    private LinearLayout switchRow(String name, Toggle t, Toggle.OnChange changed) {
        return switchRow(name, (TextView) null, t, changed);
    }

    private LinearLayout switchRow(String name, String note, Toggle t, Toggle.OnChange changed) {
        return switchRow(name, text(note, 14, SUB), t, changed);
    }

    /** The same with a small line under the name, for what the owner has to know before
     *  switching it on. Kept to one line (the screen check says so), so the row stays as tall. */
    private LinearLayout switchRow(String name, TextView note, Toggle t, Toggle.OnChange changed) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));   // ten rows, and the box still ends inside the screen
        TextView n = text(name, 19, TEXT);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1f);
        np.rightMargin = dp(16);
        if (note == null) {
            row.addView(n, np);
        } else {
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(n);
            words.addView(note);
            row.addView(words, np);
        }
        t.setLabel(name);
        t.setOnChange(changed);
        row.addView(t, new LinearLayout.LayoutParams(dp(MainActivity.SWITCH_W), dp(MainActivity.SWITCH_H)));
        row.setClickable(true);
        row.setOnClickListener(x -> t.flip());
        return row;
    }

    /** Does the driver sit on the left (Live.driverLeft)? BYD's market props are read once per
     *  run: two quick getprop calls, the same way the car report reads them. */
    static boolean sideLeft(android.content.Context c) {
        int saved = c.getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getInt(Live.KEY_DRIVER_SIDE, Live.SIDE_AUTO);
        if (saved != Live.SIDE_LEFT && saved != Live.SIDE_RIGHT && !propsRead) {
            propArea = prop("persist.sys.area_prefix");
            propCode = prop("persist.sys.byd.countrycode");
            propsRead = true;
        }
        return Live.driverLeft(propArea, propCode, java.util.TimeZone.getDefault().getID(), saved);
    }

    private static String prop(String name) {
        try {
            Process p = new ProcessBuilder("getprop", name).redirectErrorStream(true).start();
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
                String l = r.readLine();
                p.waitFor();
                return l == null ? null : l.trim();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private View buildSettings() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        // tight top and bottom so the box fits the car's screen
        card.setPadding(dp(28), dp(12), dp(28), dp(8));
        card.setBackground(MainActivity.round(0xFF232427, dp(18)));
        card.setElevation(dp(12));
        card.setClickable(true);   // a tap on the box itself doesn't close it
        TextView eb = text(Words.t("live_settings"), 14, SUB);
        eb.setLetterSpacing(0.14f);
        eb.setAllCaps(true);
        eb.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        eb.setPadding(0, 0, 0, dp(6));
        card.addView(eb);
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        miniTg = new Toggle(this);
        main.addView(switchRow(Words.t("live_mini"), miniTg, on -> {
            NagService.setMini(this, on);
            miniMore.setVisibility(on ? View.VISIBLE : View.GONE);
        }));
        // the mini window's own two settings, only while it's on
        miniMore = new LinearLayout(this);
        miniMore.setOrientation(LinearLayout.VERTICAL);
        miniMore.setPadding(dp(20), 0, 0, 0);
        homeTg = new Toggle(this);
        miniMore.addView(switchRow(Words.t("live_mini_home"), homeTg, on -> NagService.setMiniHomeOnly(this, on)));
        LinearLayout solid = new LinearLayout(this);
        solid.setGravity(Gravity.CENTER_VERTICAL);
        solid.setMinimumHeight(dp(48));
        TextView sl = text(Words.t("live_mini_solid"), 19, TEXT);
        sl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        solid.addView(sl, new LinearLayout.LayoutParams(-2, -2));
        solidBar = new android.widget.SeekBar(this);
        solidBar.setMax(100 - LiveMini.SOLID_MIN);
        solidBar.setProgress(getSharedPreferences(NagService.PREFS, MODE_PRIVATE)
                .getInt(LiveMini.KEY_SOLID, LiveMini.SOLID_DEFAULT) - LiveMini.SOLID_MIN);
        solidBar.setContentDescription(Words.t("live_mini_solid"));
        solidBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar b, int p, boolean user) {
                if (user) getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit()
                        .putInt(LiveMini.KEY_SOLID, LiveMini.SOLID_MIN + p).apply();
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar b) {
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        bp.leftMargin = dp(8);
        solid.addView(solidBar, bp);
        miniMore.addView(solid);
        main.addView(miniMore);
        // #86 comfort buttons moved to Start-up (owner, 25 Dec: they aren't part of Live, and they
        // need their own background setting: the mini window's made them vanish)
        View line = new View(this);
        line.setBackgroundColor(MainActivity.RAISED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        lp.topMargin = dp(2);
        lp.bottomMargin = dp(2);
        main.addView(line, lp);
        dashTg = new Toggle(this);
        main.addView(switchRow(Words.t("live_dash"), dashTg, on -> {
            NagService.setDash(this, on);
            navWakeRow.setVisibility(on ? View.VISIBLE : View.GONE);
            longRow.setVisibility(on ? View.VISIBLE : View.GONE);
            overRow.setVisibility(on ? View.VISIBLE : View.GONE);
            mediaDashRow.setVisibility(on ? View.VISIBLE : View.GONE);
            sideCamRow.setVisibility(on && Trips.CAR == CarModel.SEALION_7 ? View.VISIBLE : View.GONE);
        }));
        // only matters with Live on the dash (#53)
        navWakeTg = new Toggle(this);
        // it opens the map through the car's debugging, and comes to nothing with that off
        navWakeRow = switchRow(Words.t("live_dash_nav_wake"), Words.t("live_dash_nav_wake_note"), navWakeTg,
                on -> NagService.setNavWake(this, on));
        navWakeRow.setPadding(dp(20), 0, 0, 0);
        main.addView(navWakeRow);
        // #53 (syonius): this drive against the car's lifetime average instead of recent use
        longTg = new Toggle(this);
        longRow = switchRow(Words.t("live_dash_long"), longTg, on -> NagService.setDashLong(this, on));
        longRow.setPadding(dp(20), 0, 0, 0);
        main.addView(longRow);
        // stay up while CarPlay or Android Auto navigates, instead of making way for its map
        overTg = new Toggle(this);
        overNote = text(Words.t("live_dash_over_phone_note"), 14, SUB);
        overRow = switchRow(Words.t("live_dash_over_phone"), overNote, overTg, on -> NagService.setDashOver(this, on));
        overRow.setPadding(dp(20), 0, 0, 0);
        main.addView(overRow);
        // #114 (syonius): optional Now Playing media card (album art, title, artist) in the right wing
        mediaDashTg = new Toggle(this);
        mediaDashRow = switchRow(Words.t("live_dash_media"), mediaDashTg, on -> NagService.setDashMedia(this, on));
        mediaDashRow.setPadding(dp(20), 0, 0, 0);
        main.addView(mediaDashRow);
        // #101: that side's camera in the side panel while he indicates
        sideCamTg = new Toggle(this);
        sideCamRow = switchRow(Words.t("live_dash_side_cam"), sideCamTg, on -> NagService.setSideCam(this, on));
        sideCamRow.setPadding(dp(20), 0, 0, 0);
        main.addView(sideCamRow);
        View line3 = new View(this);
        line3.setBackgroundColor(MainActivity.RAISED);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        l3.topMargin = dp(2);
        l3.bottomMargin = dp(2);
        main.addView(line3, l3);
        // #53: which side this button sits; starts from the car's market, the owner can change it
        sideTg = new Toggle(this);
        main.addView(switchRow(Words.t("live_driver_left"), sideTg, on -> {
            getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit()
                    .putInt(Live.KEY_DRIVER_SIDE, on ? Live.SIDE_LEFT : Live.SIDE_RIGHT).apply();
            settingsBtn.postDelayed(this::recreate, 200);   // let the switch finish moving first
        }));
        View line2 = new View(this);
        line2.setBackgroundColor(MainActivity.RAISED);
        // (the Look page is kept but not offered: one gauge replaces the layouts, 19 Dec)
        // the look: its own page in the same box, so the box doesn't outgrow the screen
        LinearLayout look = new LinearLayout(this);
        look.setGravity(Gravity.CENTER_VERTICAL);
        look.setMinimumHeight(dp(64));
        TextView ln = text(Words.t("live_look"), 19, TEXT);
        ln.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lnp = new LinearLayout.LayoutParams(0, -2, 1f);
        lnp.rightMargin = dp(16);
        look.addView(ln, lnp);
        lookSummary = text("", 17, SUB);
        lookSummary.setSingleLine(true);
        look.addView(lookSummary);
        TextView lch = text("›", 24, SUB);
        lch.setPadding(dp(12), 0, 0, dp(3));
        look.addView(lch);
        look.setClickable(true);
        look.setContentDescription(Words.t("live_look"));
        look.setOnClickListener(x -> lookPage(true));
        card.addView(main);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setVisibility(View.GONE);
        TextView back = text("‹  " + Words.t("live_look"), 19, TEXT);
        back.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setMinHeight(dp(56));
        back.setClickable(true);
        back.setContentDescription(Words.t("live_settings"));
        back.setOnClickListener(x -> lookPage(false));
        page.addView(back);
        String[] names = {"live_look_layout", "live_look_colour", "live_look_regen", "live_look_left", "live_look_right"};
        for (int i = 0; i < 5; i++) page.addView(choiceRow(Words.t(names[i]), i));
        TextView note = text(Words.t("live_look_note"), 14, SUB);
        note.setPadding(0, dp(6), 0, 0);
        page.addView(note);
        settingsLookPage = page;
        settingsMain = main;
        card.addView(page);
        settingsCard = card;
        return card;
    }

    /** The settings button: three sliders, drawn (no icon font on the car). */
    static final class SlidersIcon extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        SlidersIcon(android.content.Context c) {
            super(c);
            p.setColor(TEXT);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), half = 11 * d, cx = w / 2, cy = h / 2;
            float[] ys = {cy - 7 * d, cy, cy + 7 * d}, knobs = {cx + 5 * d, cx - 5 * d, cx + 2 * d};
            for (int i = 0; i < 3; i++) {
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(2 * d);
                c.drawLine(cx - half, ys[i], cx + half, ys[i], p);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0xFF2A2B2F);
                c.drawCircle(knobs[i], ys[i], 3.6f * d, p);
                p.setColor(TEXT);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                c.drawCircle(knobs[i], ys[i], 3.6f * d, p);
            }
        }
    }

    // ---- #103 the map while driving: this drive so far, following the car, nothing to tap

    static final String KEY_LIVE_MAP = "live_middle_map";
    private volatile boolean showMap;
    private TextView segCar, segMap, mapNote;
    private android.widget.FrameLayout mapFrame;
    private RouteMap liveMap;
    /** The route is read again from the files every 4 s (a point is kept every 2 s or 15 m). */
    private static final long MAP_READ_MS = 4_000;
    private volatile long mapReadAt;

    private void setMiddle(boolean map) {
        showMap = map;
        // only a tap saves it: maps off for now mustn't forget the choice
        if (segCar != null) getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putBoolean(KEY_LIVE_MAP, map).apply();
        if (segCar != null) {
            segCar.setTextColor(map ? SUB : TEXT);
            segMap.setTextColor(map ? TEXT : SUB);
            segCar.setBackground(map ? null : underline());
            segMap.setBackground(map ? underline() : null);
        }
        car.setVisibility(map ? View.GONE : View.VISIBLE);
        if (tyreLabel != null) tyreLabel.setVisibility(map ? View.GONE : View.VISIBLE);   // the car's caption
        mapFrame.setVisibility(map ? View.VISIBLE : View.GONE);
        mapReadAt = 0;
        if (map) NagService.liftDataBlockSoon(this, false);
    }

    /** Worker thread: this drive's points so far, or null when it isn't time to look again. */
    private java.util.List<Routes.Point> mapPoints() {
        long now = SystemClock.elapsedRealtime();
        if (!showMap || now - mapReadAt < MAP_READ_MS) return null;
        mapReadAt = now;
        Trips.Trip t = NagService.tripNow;
        // no drive yet, or the last one's counters still up at a car start: say "waiting", not
        // the previous drive
        if (t == null || t.start <= 0 || t.unseen || t.stale) return new java.util.ArrayList<>();
        long end = System.currentTimeMillis(), start = t.start;
        return Routes.between(NagService.routesDir(this), start, end);
    }

    /** UI thread. */
    private void showRoute(java.util.List<Routes.Point> pts) {
        if (pts == null || isFinishing()) return;
        if (pts.isEmpty()) {
            mapNote.setText(Words.t(NagService.routesOn(this) ? "live_map_wait" : "live_map_off"));
            mapNote.setVisibility(View.VISIBLE);
            return;
        }
        mapNote.setVisibility(View.GONE);
        if (liveMap == null) {
            RouteMap.mobileOk = NagService.mapMobile(this);
            liveMap = new RouteMap(this, pts, yes -> { });
            liveMap.setFollow(true);
            liveMap.setContentDescription(Words.t("route_map_spoken"));
            mapFrame.addView(liveMap, 0, new android.widget.FrameLayout.LayoutParams(-1, -1));
            TextView credit = text(RouteMap.CREDIT, 11, SUB);
            credit.setPadding(dp(8), dp(3), dp(8), dp(3));
            credit.setBackground(MainActivity.round(0xE6121315, dp(8)));
            android.widget.FrameLayout.LayoutParams cp = new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            cp.rightMargin = dp(8);
            cp.bottomMargin = dp(8);
            mapFrame.addView(credit, cp);
            liveMap.keepClear(credit);
        } else if (pts.size() != liveMap.route().size()) {
            liveMap.setRoute(pts);
        }
    }

    private void rules() {
        tabDrive.setBackground(showModes ? null : underline());
        tabModes.setBackground(showModes ? underline() : null);
        if (segCar != null) {
            segCar.setBackground(showMap ? null : underline());
            segMap.setBackground(showMap ? underline() : null);
        }
    }

    private void setTab(boolean modes) {
        showModes = modes;
        tabDrive.setTextColor(modes ? SUB : TEXT);
        tabModes.setTextColor(modes ? TEXT : SUB);
        rules();
        drivePanel.setVisibility(modes ? View.GONE : View.VISIBLE);
        modesPanel.setVisibility(modes ? View.VISIBLE : View.GONE);
        if (modes) {
            statsTick = 0;
            fillModes();
        }
    }

    /** #53: a line in the log when the power reading moves (at most every 2 s while the page is
     *  open), to line it up with speed on testers' drives. */
    private void logPower(float speed, float raw, float motor) {
        long now = SystemClock.elapsedRealtime();
        if (Float.isNaN(raw) || now - lastLogAt < 2000) return;
        if (!Float.isNaN(lastLoggedPower) && Math.abs(raw - lastLoggedPower) < 3) return;
        lastLoggedPower = raw;
        lastLogAt = now;
        android.util.Log.w(DmsClient.TAG, "live: speed " + raw(speed) + " power raw " + raw(raw) + " motor " + raw(motor));
    }

    private void a(int i, String num, String unit, String label, int color) {
        aNum[i].setText(num);
        aNum[i].setTextColor(NONE.equals(num) ? SUB : color);
        aUnit[i].setText(unit);
        aLabel[i].setText(label);
    }

    private static String one(float v) {
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    private static String kwh(double v) {
        return String.format(java.util.Locale.US, v < 10 ? "%.2f" : "%.1f", v);
    }

    private static String raw(float v) {
        return Float.isNaN(v) ? NONE : String.valueOf(Math.round(v));
    }

    // ---- Building. Landscape: speed | car and figures | power. Upright: the dials side by side
    // on top, the car and figures under them.

    private View build() {
        driverLeft = sideLeft(this);
        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(6), dp(24), dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 34, TEXT);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setBackground(ripple());
        back.setContentDescription(Words.t("btn_close"));
        back.setOnClickListener(x -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView title = text(Words.t("live_title"), 20, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        // #53: the mini window and Live on the dash are set in a box behind this one button.
        SlidersIcon gear = new SlidersIcon(this);
        gear.setBackground(pill(MainActivity.RAISED));
        gear.setClickable(true);
        gear.setContentDescription(Words.t("live_settings"));
        gear.setOnClickListener(x -> settings(settingsCard.getVisibility() != View.VISIBLE));
        settingsBtn = gear;
        // #69: battery preheat, as BYD's own settings switch; only when the car can do it
        preBtn = new PreheatButton(this);
        preBtn.setOnClickListener(x -> preheatTap());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, dp(48));
        pp.rightMargin = dp(10);
        top.addView(preBtn, pp);
        if (!driverLeft) top.addView(gear, new LinearLayout.LayoutParams(dp(56), dp(48)));
        root.addView(top);

        speedDial = new LiveDial(this);
        powerDial = new LiveDial(this);
        ps = getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getBoolean(Live.KEY_PS, false);
        powerDial.setClickable(true);
        powerDial.setContentDescription(Words.t("live_ps_hint"));
        powerDial.setOnClickListener(x -> {
            ps = !ps;
            getSharedPreferences(NagService.PREFS, MODE_PRIVATE).edit().putBoolean(Live.KEY_PS, ps).apply();
        });

        // the middle: car, then this drive / by mode
        LinearLayout centre = new LinearLayout(this);
        centre.setOrientation(LinearLayout.VERTICAL);
        centre.setPadding(dp(12), 0, dp(12), 0);
        car = new LiveViews.TyreCar(this);
        // #103: the middle shows the car, or this drive on the map (Map my trips on)
        showMap = getSharedPreferences(NagService.PREFS, MODE_PRIVATE).getBoolean(KEY_LIVE_MAP, false);
        if (NagService.routesOn(this)) {
            LinearLayout seg = new LinearLayout(this);
            seg.setGravity(Gravity.CENTER);
            segCar = tab(Words.t("live_view_car"));
            segCar.setOnClickListener(x -> setMiddle(false));
            segMap = tab(Words.t("live_view_map"));
            segMap.setOnClickListener(x -> setMiddle(true));
            seg.addView(segCar);
            seg.addView(segMap);
            centre.addView(seg, new LinearLayout.LayoutParams(-1, -2));
        } else {
            showMap = false;
        }
        android.widget.FrameLayout mid = new android.widget.FrameLayout(this);
        mid.addView(car, new android.widget.FrameLayout.LayoutParams(-1, -1));
        mapFrame = new android.widget.FrameLayout(this);
        mapFrame.setBackground(MainActivity.round(MainActivity.CARD, dp(20)));
        mapFrame.setClipToOutline(true);
        mapNote = text(Words.t("live_map_wait"), 15, SUB);
        mapNote.setGravity(Gravity.CENTER);
        mapNote.setPadding(dp(16), dp(16), dp(16), dp(16));
        mapFrame.addView(mapNote, new android.widget.FrameLayout.LayoutParams(-1, -1));
        mid.addView(mapFrame, new android.widget.FrameLayout.LayoutParams(-1, -1));
        centre.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));
        tyreLabel = text("", 13, SUB);
        tyreLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        tyreLabel.setSingleLine(true);
        tyreLabel.setEllipsize(TextUtils.TruncateAt.END);
        centre.addView(tyreLabel, new LinearLayout.LayoutParams(-1, -2));
        // The 12 V check: one quiet line, only once the car has given a reading while driving.
        twelveLine = text("", 12, SUB);
        twelveLine.setGravity(Gravity.CENTER_HORIZONTAL);
        twelveLine.setMaxLines(2);
        twelveLine.setVisibility(View.GONE);
        centre.addView(twelveLine, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout tabs = new LinearLayout(this);
        tabs.setGravity(Gravity.CENTER_HORIZONTAL);
        tabs.setPadding(0, dp(10), 0, 0);
        tabDrive = tab(Words.t("live_tab_drive"));
        tabDrive.setOnClickListener(x -> setTab(false));
        tabs.addView(tabDrive);
        tabModes = tab(Words.t("live_tab_modes"));
        tabModes.setOnClickListener(x -> setTab(true));
        tabs.addView(tabModes);
        centre.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout lower = new LinearLayout(this);
        lower.setOrientation(LinearLayout.VERTICAL);
        LinearLayout figs = figures(aNum, aUnit, aLabel, 3, 30);
        LinearLayout dp0 = new LinearLayout(this);
        dp0.setOrientation(LinearLayout.VERTICAL);
        dp0.addView(figs, new LinearLayout.LayoutParams(-1, -2));
        peaksRow = figures(bNum, bUnit, bLabel, 3, 26);
        dp0.addView(peaksRow, new LinearLayout.LayoutParams(-1, -2));
        compareRow = new LiveCompare(this);
        dp0.addView(compareRow, new LinearLayout.LayoutParams(-1, dp(66)));
        drivePanel = dp0;
        lower.addView(dp0, new LinearLayout.LayoutParams(-1, -2));
        modesPanel = new LinearLayout(this);
        modesPanel.setOrientation(LinearLayout.VERTICAL);
        modesPanel.setPadding(0, dp(4), 0, 0);
        modesPanel.setVisibility(View.GONE);
        lower.addView(modesPanel, new LinearLayout.LayoutParams(-1, -2));
        centre.addView(lower, new LinearLayout.LayoutParams(-1, dp(wide ? 210 : 230)));

        if (wide) {
            LinearLayout main = new LinearLayout(this);
            main.setGravity(Gravity.CENTER_VERTICAL);
            main.addView(speedDial, new LinearLayout.LayoutParams(0, -1, 1f));
            main.addView(centre, new LinearLayout.LayoutParams(0, -1, 0.95f));
            main.addView(powerDial, new LinearLayout.LayoutParams(0, -1, 1f));
            root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            LinearLayout dials = new LinearLayout(this);
            dials.addView(speedDial, new LinearLayout.LayoutParams(0, -1, 1f));
            dials.addView(powerDial, new LinearLayout.LayoutParams(0, -1, 1f));
            root.addView(dials, new LinearLayout.LayoutParams(-1, 0, 1f));
            root.addView(centre, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        setMiddle(showMap);
        rawLine = text("", 12, SUB);
        rawLine.setPadding(dp(16), dp(6), 0, 0);
        // Up to two lines: on test builds "Test version" goes in front, and in Polish and Thai on
        // an upright screen beside the left-hand settings button one line wasn't enough.
        rawLine.setMaxLines(2);
        rawLine.setEllipsize(TextUtils.TruncateAt.END);
        rawLine.setAlpha(0.7f);
        root.addView(rawLine);
        setTab(false);

        // The settings box floats over the page under its button; a tap beside it closes it.
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        frame.addView(root, new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (driverLeft) {
            // #53 (pama84): on a left-hand drive car the button sits nearest the driver
            android.widget.FrameLayout.LayoutParams gp = new android.widget.FrameLayout.LayoutParams(
                    dp(56), dp(48), Gravity.BOTTOM | Gravity.START);
            gp.leftMargin = dp(16);
            gp.bottomMargin = dp(10);
            frame.addView(settingsBtn, gp);
            rawLine.setPadding(dp(16) + dp(64), dp(6), 0, 0);
        }
        settingsScrim = new View(this);
        settingsScrim.setClickable(true);
        settingsScrim.setOnClickListener(x -> settings(false));
        frame.addView(settingsScrim, new android.widget.FrameLayout.LayoutParams(-1, -1));
        android.widget.FrameLayout.LayoutParams cp = new android.widget.FrameLayout.LayoutParams(
                Math.min(dp(500), getResources().getDisplayMetrics().widthPixels - dp(32)), -2,
                driverLeft ? Gravity.BOTTOM | Gravity.START : Gravity.TOP | Gravity.END);
        if (driverLeft) {
            cp.bottomMargin = dp(66);
            cp.leftMargin = dp(16);
        } else {
            cp.topMargin = dp(64);
            cp.rightMargin = dp(16);
        }
        frame.addView(buildSettings(), cp);
        settings(false);
        return frame;
    }

    /** A tap on the preheat button (PreheatControl.tap). */
    private void preheatTap() {
        if (preBusy) return;
        long now = SystemClock.elapsedRealtime();
        int look = preBtn.look(), action = preCtl.tap(look, now);
        switch (action) {
            case PreheatControl.ARM:
                preBtn.set(look, true, false);
                preBtn.postDelayed(() -> preBtn.set(preBtn.look(), preCtl.armed(SystemClock.elapsedRealtime()), preBusy),
                        PreheatControl.ARM_MS + 50);
                break;
            case PreheatControl.SAY_NOT_NEEDED:
                android.widget.Toast.makeText(this, Words.t("preheat_not_needed"), android.widget.Toast.LENGTH_LONG).show();
                break;
            case PreheatControl.SEND_ON:
            case PreheatControl.SEND_OFF:
                preBusy = true;
                preBtn.set(look, false, true);
                NagService.sendPreheat(this, action, ok -> {
                    preBusy = false;
                    if (isFinishing()) return;
                    if (!ok && action == PreheatControl.SEND_ON) {
                        android.widget.Toast.makeText(this, Words.t("preheat_refused"), android.widget.Toast.LENGTH_LONG).show();
                    } else if (ok && action == PreheatControl.SEND_OFF) {
                        android.widget.Toast.makeText(this, Words.t("preheat_stopped"), android.widget.Toast.LENGTH_SHORT).show();
                    }
                    ticks = 0;   // read the car again at the next tick, not in two seconds
                });
                break;
            default:
                break;
        }
    }

    private void b(int i, String num, String unit, String label, int color) {
        bNum[i].setText(num);
        bNum[i].setTextColor(NONE.equals(num) ? SUB : color);
        bUnit[i].setText(unit);
        bLabel[i].setText(label);
    }

    /** A row of figures: number and unit on one line, the label under it. No boxes. */
    private LinearLayout figures(TextView[] num, TextView[] unit, TextView[] label, int n, float sp) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(12), 0, 0);
        for (int i = 0; i < n; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout nr = new LinearLayout(this);
            nr.setGravity(Gravity.BOTTOM);
            num[i] = text(NONE, sp, TEXT);
            num[i].setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            num[i].setSingleLine(true);
            num[i].setIncludeFontPadding(false);
            nr.addView(num[i]);
            unit[i] = text("", 13, SUB);
            unit[i].setSingleLine(true);
            unit[i].setPadding(dp(4), 0, 0, dp(2));
            nr.addView(unit[i]);
            cell.addView(nr, new LinearLayout.LayoutParams(-2, -2));   // as wide as it is, so it sits over its label
            label[i] = text("", 13, SUB);
            label[i].setSingleLine(true);
            label[i].setEllipsize(TextUtils.TruncateAt.END);
            label[i].setGravity(Gravity.CENTER_HORIZONTAL);
            label[i].setPadding(dp(4), dp(4), dp(4), 0);
            cell.addView(label[i], new LinearLayout.LayoutParams(-1, -2));
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        return row;
    }

    private TextView tab(String s) {
        TextView t = text(s, 14, SUB);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        t.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(48));
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        t.setLayoutParams(lp);
        return t;
    }

    /** The chosen tab: a short line under it, no box. */
    private android.graphics.drawable.Drawable underline() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT);
        int c = ruleColor & 0x00FFFFFF;
        g.setColors(new int[]{c, 0xF0000000 | c, c});
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{g});
        l.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        l.setLayerHeight(0, dp(2));
        return l;
    }

    private android.graphics.drawable.Drawable pill(int color) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(10));
        return g;
    }

    private android.graphics.drawable.Drawable ripple() {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(MainActivity.RAISED), null, pill(0xFFFFFFFF));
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
}
