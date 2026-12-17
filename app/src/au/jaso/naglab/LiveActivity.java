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
    private int ticks, mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE;
    /** AdasClient.driveConfig, as of the last slow reading. */
    private int driveConfig = Integer.MIN_VALUE;

    private LiveDial speedDial, powerDial;
    private LiveViews.TyreCar car;
    private TextView tabDrive, tabModes, tyreLabel, rawLine, dashBtn, miniBtn, peaksLine;
    /** Power in PS instead of kW (#53): a tap on the power dial switches. */
    private boolean ps;
    /** How see-through the mini window is (shown while it's on). */
    private android.widget.SeekBar solidBar;
    private TextView solidLabel, homeChip;
    private LinearLayout miniRow;
    private final TextView[] aNum = new TextView[3], aUnit = new TextView[3], aLabel = new TextView[3];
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
        synchronized (Live.drive) {
            s.outKwh = Live.drive.outKwh;
            s.inKwh = Live.drive.inKwh;
            s.peakOut = Live.drive.peakOut;
            s.peakIn = Live.drive.peakIn;
            s.topSpeed = Live.drive.topSpeed;
        }
        s.back = Live.drive.backPct();
        Trips.Reading r = NagService.live;
        s.soc = r == null ? -1 : r.soc;
        s.range = r == null ? -1 : r.range;
        s.real = r == null ? -1 : NagService.realRangeKm(this);
        ui.post(() -> show(s));
        Handler h = bg;
        if (running && h != null) h.postDelayed(this::tick, TICK_MS);
    }

    private static final class Snap {
        boolean ok;
        float speed = Float.NaN, kw = Float.NaN, peakOut, peakIn, topSpeed;
        double outKwh, inKwh;
        int gear = -1, plug = -1, rest = -1, state = -1, soc = -1, range = -1, real = -1, back = -1;
        int mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE, driveConfig = Integer.MIN_VALUE;
        float[] live;
    }

    // ---- Showing (UI thread)

    private void show(Snap s) {
        if (isFinishing()) return;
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
            peaksLine.setText("");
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
            powerDial.centre(Float.isNaN(d) ? NONE : String.valueOf(Math.round(Math.abs(Live.power(d, ps)))),
                    Live.powerUnit(ps, Words.t("live_ps_unit")),
                    Words.t(rg ? "live_regen" : "live_power"), rg ? MainActivity.ACCENT_TEXT : SUB);
            powerDial.top(mk == null ? "" : Words.t(mk), mc, regenText, high ? MainActivity.ACCENT : SUB, high);
            powerDial.bottom(s.soc >= 0 ? s.soc + " %" : NONE, TEXT, recent);
            logPower(sp, v[0], v[1]);

            boolean some = s.outKwh >= 0.005 || s.inKwh >= 0.005;
            a(0, some ? kwh(s.outKwh) : NONE, "kWh", Words.t("live_used"), mc);
            a(1, some ? kwh(s.inKwh) : NONE, "kWh", Words.t("live_recovered"), MainActivity.ACCENT_TEXT);
            a(2, s.back >= 0 ? String.valueOf(s.back) : NONE, "%", Words.t("live_back"), TEXT);
            peaksLine.setText(Live.peaks(s.topSpeed, s.peakOut, s.peakIn, ps, Words.t("live_ps_unit"),
                    Words.t("live_top"), Words.t("live_peak"), Words.t("live_regen")));
        }

        car.set(new String[]{Live.tyreText(v[3]), Live.tyreText(v[4]), Live.tyreText(v[5]), Live.tyreText(v[6])},
                new String[4]);
        car.setDrive(charging ? Float.NaN : Live.drive(v[0]), awd, mc);
        String drive = awd ? Words.t("live_awd") : Live.rwd(s.driveConfig, v[1], s.peakOut) ? Words.t("live_rwd") : "";
        tyreLabel.setText((drive.isEmpty() ? "" : drive + "  ·  ") + Words.t("live_tyres"));
        if (showModes && statsTick++ % 4 == 0) fillModes();
        // For testers (#53): what the car handed over, untouched.
        rawLine.setText((s.ok ? Words.t("live_test_note") : Words.t("live_no_car")) + "   ·   "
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

    private void miniLook() {
        boolean on = NagService.miniWanted(this);
        miniBtn.setText(Words.t(on ? "live_mini_on" : "live_mini"));
        miniBtn.setTextColor(on ? BG : TEXT);
        miniBtn.setBackground(pill(on ? TEXT : MainActivity.RAISED));
        if (miniRow == null) return;   // built after the bar
        miniRow.setVisibility(on ? View.VISIBLE : View.GONE);
        boolean home = NagService.miniHomeOnly(this);
        homeChip.setText((home ? "✓ " : "") + Words.t("live_mini_home"));
        homeChip.setTextColor(home ? TEXT : SUB);
        homeChip.setBackground(outline(home));
    }

    private void dashLook() {
        boolean on = NagService.dashWanted(this);
        dashBtn.setText(Words.t(on ? "live_dash_on" : "live_dash"));
        dashBtn.setTextColor(on ? BG : TEXT);
        dashBtn.setBackground(pill(on ? TEXT : MainActivity.RAISED));
    }

    private void setTab(boolean modes) {
        showModes = modes;
        tabDrive.setTextColor(modes ? SUB : TEXT);
        tabModes.setTextColor(modes ? TEXT : SUB);
        tabDrive.setBackground(modes ? null : underline());
        tabModes.setBackground(modes ? underline() : null);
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
        // #53: Live on the car's dash, in place of the map. White when on (selected), tone when off.
        dashBtn = text(Words.t("live_dash"), 16, TEXT);
        dashBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        dashBtn.setGravity(Gravity.CENTER);
        dashBtn.setPadding(dp(22), 0, dp(22), 0);
        dashBtn.setClickable(true);
        dashBtn.setOnClickListener(x -> {
            NagService.setDash(this, !NagService.dashWanted(this));
            dashLook();
        });
        // #53: a small window over the other apps with the key figures (LiveMini).
        miniBtn = text(Words.t("live_mini"), 16, TEXT);
        miniBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        miniBtn.setGravity(Gravity.CENTER);
        miniBtn.setPadding(dp(22), 0, dp(22), 0);
        miniBtn.setClickable(true);
        miniBtn.setOnClickListener(x -> {
            NagService.setMini(this, !NagService.miniWanted(this));
            miniLook();
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, dp(48));
        mlp.rightMargin = dp(12);
        top.addView(miniBtn, mlp);
        top.addView(dashBtn, new LinearLayout.LayoutParams(-2, dp(48)));
        dashLook();
        miniLook();
        root.addView(top);
        // The mini window's own settings, on a row of their own under the bar while it's on
        // (in the bar they squeezed the title out upright in Polish).
        miniRow = new LinearLayout(this);
        miniRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        solidLabel = text(Words.t("live_mini_solid"), 13, SUB);
        solidLabel.setPadding(0, 0, dp(4), 0);
        miniRow.addView(solidLabel);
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
        miniRow.addView(solidBar, new LinearLayout.LayoutParams(dp(200), dp(44)));
        // Home screen only: a tick chip, like the car's own filter chips.
        homeChip = text("", 14, TEXT);
        homeChip.setGravity(Gravity.CENTER);
        homeChip.setPadding(dp(14), 0, dp(14), 0);
        homeChip.setClickable(true);
        homeChip.setOnClickListener(x -> {
            NagService.setMiniHomeOnly(this, !NagService.miniHomeOnly(this));
            miniLook();
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-2, dp(40));
        hlp.leftMargin = dp(16);
        miniRow.addView(homeChip, hlp);
        root.addView(miniRow, new LinearLayout.LayoutParams(-1, -2));
        miniLook();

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
        centre.addView(car, new LinearLayout.LayoutParams(-1, 0, 1f));
        tyreLabel = text("", 13, SUB);
        tyreLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        tyreLabel.setSingleLine(true);
        tyreLabel.setEllipsize(TextUtils.TruncateAt.END);
        centre.addView(tyreLabel, new LinearLayout.LayoutParams(-1, -2));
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
        peaksLine = text("", 14, SUB);
        peaksLine.setGravity(Gravity.CENTER_HORIZONTAL);
        peaksLine.setSingleLine(true);
        peaksLine.setEllipsize(TextUtils.TruncateAt.END);
        peaksLine.setPadding(0, dp(10), 0, 0);
        dp0.addView(peaksLine, new LinearLayout.LayoutParams(-1, -2));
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

        rawLine = text("", 12, SUB);
        rawLine.setPadding(dp(16), dp(6), 0, 0);
        rawLine.setSingleLine(true);
        rawLine.setEllipsize(TextUtils.TruncateAt.END);
        rawLine.setAlpha(0.7f);
        root.addView(rawLine);
        setTab(false);
        return root;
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
            cell.addView(nr);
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
        g.setColor(TEXT);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{g});
        l.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        l.setLayerHeight(0, dp(2));
        return l;
    }

    /** A chip: hairline outline, filled a touch when chosen. */
    private android.graphics.drawable.Drawable outline(boolean chosen) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(chosen ? MainActivity.RAISED : 0);
        g.setStroke(dp(1), chosen ? SUB : MainActivity.RAISED);
        g.setCornerRadius(dp(20));
        return g;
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
