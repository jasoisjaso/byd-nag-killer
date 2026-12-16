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
 * Live (#53, test build): the car's live figures on one page, laid out like an instrument
 * cluster. Left, the power meter (real kW, regen in orange, this drive's peaks) with speed in
 * the middle. Right, this drive's energy (used, back from regen, how much of it came back), the
 * car from above with its tyre pressures, and battery and range. Top: drive mode, regen level,
 * gear. Plugged in, the meter becomes the battery and the figures turn to charging.
 * Read-only, twice a second while the page is open. A figure the car doesn't give (or gives as
 * a filler) shows "–", never a made-up number.
 */
public class LiveActivity extends Activity {
    private static final long TICK_MS = 500;
    private static final int SLOW_EVERY = 4;   // drive mode and regen level: every 2 s
    private static final int BG = MainActivity.BG, TEXT = MainActivity.TEXT, SUB = MainActivity.SUB;
    private static final String NONE = "–";

    private HandlerThread worker;
    private Handler bg;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private int ticks, mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE;

    private TextView modeText, regenText, caption, tyreLabel, rawLine;
    private final TextView[] gears = new TextView[4];
    private final TextView[] aNum = new TextView[3], aUnit = new TextView[3], aLabel = new TextView[3];
    private final TextView[] bNum = new TextView[4], bUnit = new TextView[4], bLabel = new TextView[4];
    private final View[] bCell = new View[4];
    private LiveViews.Gauge gauge;
    private LiveViews.TyreCar car;
    private boolean wasCharging;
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
        worker = new HandlerThread("naglab-live");
        worker.start();
        bg = new Handler(worker.getLooper());
        bg.post(this::tick);
    }

    @Override
    protected void onPause() {
        running = false;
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
                s.speed = adas.speed();
                s.gear = adas.gear();
                float[] ch = adas.readCharge();
                s.plug = (int) ch[0];
                s.kw = ch[1];
                s.rest = (int) ch[2];
                s.state = (int) ch[3];
                s.live = adas.readLive();
                if (ticks++ % SLOW_EVERY == 0) {
                    mode = adas.driveMode();
                    regen = adas.regenLevel();
                }
            } catch (Throwable t) {
                s.ok = false;
            }
        }
        s.mode = mode;
        s.regen = regen;
        if (s.live != null && !Live.charging(s.plug)) Live.drive.add(Live.drive(s.live[0]), SystemClock.elapsedRealtime());
        synchronized (Live.drive) {
            s.outKwh = Live.drive.outKwh;
            s.inKwh = Live.drive.inKwh;
            s.peakOut = Live.drive.peakOut;
            s.peakIn = Live.drive.peakIn;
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
        float speed = Float.NaN, kw = Float.NaN, peakOut, peakIn;
        double outKwh, inKwh;
        int gear = -1, plug = -1, rest = -1, state = -1, soc = -1, range = -1, real = -1, back = -1;
        int mode = Integer.MIN_VALUE, regen = Integer.MIN_VALUE;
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
            gauge.setAlpha(0.4f);
            gauge.animate().alpha(1f).setDuration(260).start();
        }

        String mk = Live.modeKey(s.mode), rk = Live.regenKey(s.regen);
        modeText.setText(mk == null ? "" : Words.t(mk));
        regenText.setText(rk == null ? "" : Words.t("live_regen") + " " + Words.t(rk));
        String gearNow = gear(s.gear);
        for (TextView g : gears) {
            boolean on = !charging && g.getText().toString().equals(gearNow);
            g.setTextColor(on ? BG : SUB);
            g.setBackground(on ? pill(TEXT) : null);
        }

        if (charging) {
            boolean on = s.state == 1 && !Float.isNaN(s.kw);
            gauge.setCharge(on ? one(s.kw) : NONE, "kW", s.soc, s.soc >= 0 ? s.soc + " %" : NONE,
                    Words.t(s.state == 2 ? "live_charge_done" : on ? "live_charging" : "live_battery"));
            caption.setText(Words.t(s.state == 2 ? "live_charge_done" : "live_charging"));
            int add = on ? Live.kmPerHour(s.kw, per100) : -1;
            a(0, s.rest >= 0 ? (s.rest / 60) + ":" + String.format(java.util.Locale.US, "%02d", s.rest % 60) : NONE,
                    "", Words.t("live_to_full"), TEXT);
            a(1, add >= 0 ? "+" + add : NONE, "km", Words.t("live_per_hour"), MainActivity.ACCENT_TEXT);
            a(2, s.real >= 0 ? "~" + s.real : NONE, "km", Words.t("live_your_range"), TEXT);
            b(2, Live.consumptionOk(per100) ? one(per100) : NONE, "kWh/100", Words.t("live_recent"));
        } else {
            float d = Live.drive(v[0]);
            gauge.setDrive(Float.isNaN(s.speed) ? NONE : String.valueOf(Math.round(s.speed)), Words.t("live_kmh"),
                    d, s.peakOut, s.peakIn, Float.isNaN(d) ? NONE : Math.round(Math.abs(d)) + " kW",
                    Words.t(!Float.isNaN(d) && d < -0.5f ? "live_regen" : "live_power"));
            logPower(s.speed, v[0], v[1]);
            caption.setText(Words.t("live_session"));
            boolean some = s.outKwh >= 0.005 || s.inKwh >= 0.005;
            a(0, some ? kwh(s.outKwh) : NONE, "kWh", Words.t("live_used"), TEXT);
            a(1, some ? kwh(s.inKwh) : NONE, "kWh", Words.t("live_recovered"), MainActivity.ACCENT_TEXT);
            a(2, s.back >= 0 ? String.valueOf(s.back) : NONE, "%", Words.t("live_back"), TEXT);
            b(2, s.real >= 0 ? "~" + s.real : NONE, "km", Words.t("live_your_range"));
            b(3, Live.consumptionOk(per100) ? one(per100) : NONE, "kWh/100", Words.t("live_recent"));
        }
        b(0, s.soc >= 0 ? String.valueOf(s.soc) : NONE, "%", Words.t("live_battery"));
        b(1, s.range >= 0 ? String.valueOf(s.range) : NONE, "km", Words.t("live_range"));
        bCell[3].setVisibility(charging ? View.INVISIBLE : View.VISIBLE);

        car.set(Live.tyreText(v[3]), Live.tyreText(v[4]), Live.tyreText(v[5]), Live.tyreText(v[6]));
        tyreLabel.setText(Live.tyreTempOk(v[7]) ? Words.f("live_tyres_temp", Math.round(v[7])) : Words.t("live_tyres"));
        // For testers (#53): what the car handed over, untouched.
        rawLine.setText((s.ok ? Words.t("live_test_note") : Words.t("live_no_car")) + "   ·   "
                + Words.t("live_raw") + " power " + raw(v[0]) + ", motor " + raw(v[1]) + ", plug " + s.plug + "/" + s.state
                + ", mode " + (s.mode == Integer.MIN_VALUE ? NONE : s.mode)
                + ", regen " + (s.regen == Integer.MIN_VALUE ? NONE : s.regen));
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

    private void b(int i, String num, String unit, String label) {
        bNum[i].setText(num);
        bUnit[i].setText(unit);
        bLabel[i].setText(label);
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

    private static String gear(int g) {
        switch (g) {
            case 1: return "P";
            case 2: return "R";
            case 3: return "N";
            case 4: return "D";
            default: return "";
        }
    }

    // ---- Building. Landscape: the meter on the left, the figures on the right. Upright: stacked.

    private View build() {
        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(8), dp(32), dp(12));

        // top: back, title; drive mode, regen level, gear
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
        modeText = text("", 18, TEXT);
        modeText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        modeText.setAllCaps(true);
        modeText.setLetterSpacing(0.12f);
        top.addView(modeText);
        regenText = text("", 16, SUB);
        regenText.setPadding(dp(20), 0, dp(28), 0);
        top.addView(regenText);
        LinearLayout strip = new LinearLayout(this);
        String[] g = {"P", "R", "N", "D"};
        for (int i = 0; i < 4; i++) {
            gears[i] = text(g[i], 20, SUB);
            gears[i].setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            gears[i].setGravity(Gravity.CENTER);
            strip.addView(gears[i], new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        top.addView(strip);
        root.addView(top);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        gauge = new LiveViews.Gauge(this);
        main.addView(gauge, wide ? new LinearLayout.LayoutParams(0, -1, 1.1f) : new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(dp(wide ? 40 : 8), dp(8), 0, 0);
        caption = text("", 14, SUB);
        caption.setAllCaps(true);
        caption.setLetterSpacing(0.08f);
        side.addView(caption);
        side.addView(figures(aNum, aUnit, aLabel, null, 3, 36), new LinearLayout.LayoutParams(-1, -2));
        car = new LiveViews.TyreCar(this);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, 0, 1f);
        cp.topMargin = dp(16);
        side.addView(car, cp);
        tyreLabel = text("", 14, SUB);
        tyreLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        side.addView(tyreLabel, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout lower = figures(bNum, bUnit, bLabel, bCell, 4, 26);
        lower.setPadding(0, dp(20), 0, 0);
        side.addView(lower, new LinearLayout.LayoutParams(-1, -2));
        main.addView(side, wide ? new LinearLayout.LayoutParams(0, -1, 1f) : new LinearLayout.LayoutParams(-1, 0, 1.1f));
        root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1f));

        rawLine = text("", 12, SUB);
        rawLine.setPadding(dp(16), dp(10), 0, 0);
        rawLine.setSingleLine(true);
        rawLine.setEllipsize(TextUtils.TruncateAt.END);
        rawLine.setAlpha(0.7f);
        root.addView(rawLine);
        return root;
    }

    /** A row of figures: number and unit on one line, the label under it. No boxes. */
    private LinearLayout figures(TextView[] num, TextView[] unit, TextView[] label, View[] cells, int n, float sp) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(10), 0, 0);
        for (int i = 0; i < n; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            if (cells != null) cells[i] = cell;
            LinearLayout nr = new LinearLayout(this);
            nr.setGravity(Gravity.BOTTOM);
            num[i] = text(NONE, sp, TEXT);
            num[i].setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            num[i].setSingleLine(true);
            num[i].setIncludeFontPadding(false);
            nr.addView(num[i]);
            unit[i] = text("", 14, SUB);
            unit[i].setSingleLine(true);
            unit[i].setPadding(dp(5), 0, 0, dp(2));
            nr.addView(unit[i]);
            cell.addView(nr);
            label[i] = text("", 14, SUB);
            label[i].setSingleLine(true);
            label[i].setEllipsize(TextUtils.TruncateAt.END);
            label[i].setPadding(0, dp(4), dp(8), 0);
            cell.addView(label[i]);
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        return row;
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
