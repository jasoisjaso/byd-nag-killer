package au.jaso.naglab;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Live (#53, test build): the car's live figures on one page. Driving: speed and power big, the
 * rest small. Plugged in: charging power big, battery, time to full and range added. Read-only,
 * twice a second while the page is open, through the service's car connection. A figure the car
 * doesn't give (or gives as a filler) shows "–", never a made-up number.
 */
public class LiveActivity extends Activity {
    private static final long TICK_MS = 500;
    private static final int BG = MainActivity.BG, CARD = MainActivity.CARD, TEXT = MainActivity.TEXT,
            SUB = MainActivity.SUB;

    private HandlerThread worker;
    private Handler bg;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running;

    private TextView bigNum, bigUnit, bigLabel, powerNum, powerLabel, tyreLabel, rawLine;
    private final TextView[] gears = new TextView[4];
    private final TextView[] rowNum = new TextView[4], rowUnit = new TextView[4], rowLabel = new TextView[4];
    private LiveViews.PowerBar power;
    private BatteryViews.Bar battery;
    private View powerBox, batteryBox;
    private LiveViews.TyreCar car;
    private LiveViews.Gauge gauge;
    private float lastLoggedPower = Float.NaN;
    private long lastLogAt;
    private boolean wasCharging;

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
            } catch (Throwable t) {
                s.ok = false;
            }
        }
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
        float speed = Float.NaN, kw = Float.NaN;
        int gear = -1, plug = -1, rest = -1, state = -1, soc = -1, range = -1, real = -1;
        float[] live;
    }

    // ---- Showing (UI thread)

    private static final String NONE = "–";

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
            View m = gauge;
            m.setAlpha(0.4f);
            m.animate().alpha(1f).setDuration(260).start();
        }
        powerBox.setVisibility(charging ? View.GONE : View.VISIBLE);
        batteryBox.setVisibility(charging ? View.VISIBLE : View.GONE);
        String gearNow = gear(s.gear);
        for (TextView g : gears) {
            boolean on = !charging && g.getText().toString().equals(gearNow);
            g.setTextColor(on ? MainActivity.BG : SUB);
            g.setBackground(on ? pill(TEXT) : null);
        }

        if (charging) {
            boolean on = s.state == 1 && !Float.isNaN(s.kw);
            bigNum.setText(on ? one(s.kw) : (s.soc >= 0 ? String.valueOf(s.soc) : NONE));
            bigUnit.setText(on ? "kW" : "%");
            bigLabel.setText(Words.t(s.state == 2 ? "live_charge_done" : on ? "live_charging" : "live_battery"));
            battery.set(-1, Math.max(0, s.soc), on);
            gauge.setCharge(on ? one(s.kw) : NONE, "kW", s.soc, s.soc >= 0 ? s.soc + "%" : NONE,
                    Words.t(s.state == 2 ? "live_charge_done" : on ? "live_charging" : "live_battery"));
            int add = on ? Live.kmPerHour(s.kw, per100) : -1;
            row(0, s.soc >= 0 ? String.valueOf(s.soc) : NONE, "%", Words.t("live_battery"));
            row(1, s.rest >= 0 ? (s.rest / 60) + ":" + String.format(java.util.Locale.US, "%02d", s.rest % 60) : NONE,
                    "", Words.t("live_to_full"));
            row(2, add >= 0 ? "+" + add : NONE, "km", Words.t("live_per_hour"));
            row(3, s.range >= 0 ? String.valueOf(s.range) : NONE, "km",
                    s.real >= 0 ? Words.t("live_range") + " · ~" + s.real + " km" : Words.t("live_range"));
        } else {
            bigNum.setText(Float.isNaN(s.speed) ? NONE : String.valueOf(Math.round(s.speed)));
            bigUnit.setText(Words.t("live_kmh"));
            bigLabel.setText(Words.t("live_speed"));
            float d = Live.drive(v[0]);
            power.set(d);
            powerNum.setText(Float.isNaN(d) ? NONE : Math.round(Math.abs(d)) + " kW");
            powerLabel.setText(Words.t("live_power_test"));
            gauge.setDrive(Float.isNaN(s.speed) ? NONE : String.valueOf(Math.round(s.speed)), Words.t("live_kmh"),
                    d, Float.isNaN(d) ? NONE : (d < -0.5f ? "−" : "") + Math.round(Math.abs(d)) + " kW",
                    Words.t("live_power_test"));
            logPower(s.speed, v[0], v[1]);
            row(0, s.soc >= 0 ? String.valueOf(s.soc) : NONE, "%", Words.t("live_battery"));
            row(1, s.range >= 0 ? String.valueOf(s.range) : NONE, "km", Words.t("live_range"));
            row(2, s.real >= 0 ? "~" + s.real : NONE, "km", Words.t("live_real_range"));
            row(3, Live.consumptionOk(per100) ? one(per100) : NONE, "", Words.t("live_last50"));
        }
        car.set(Live.tyreText(v[3]), Live.tyreText(v[4]), Live.tyreText(v[5]), Live.tyreText(v[6]));
        tyreLabel.setText(Live.tyreTempOk(v[7]) ? Words.f("live_tyres_temp", Math.round(v[7])) : Words.t("live_tyres"));
        // For testers (#53): what the car handed over, untouched.
        rawLine.setText((s.ok ? Words.t("live_test_note") : Words.t("live_no_car")) + "   ·   "
                + Words.t("live_raw") + " power " + raw(v[0]) + ", motor " + raw(v[1]) + ", plug " + s.plug + "/" + s.state);
    }

    /** #53: the power reading's sign is a guess. A line in the log when it moves (at most every
     *  2 s while the page is open) lines it up with speed on the next drive. */
    private void logPower(float speed, float raw, float motor) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (Float.isNaN(raw) || now - lastLogAt < 2000) return;
        if (!Float.isNaN(lastLoggedPower) && Math.abs(raw - lastLoggedPower) < 3) return;
        lastLoggedPower = raw;
        lastLogAt = now;
        android.util.Log.w(DmsClient.TAG, "live: speed " + raw(speed) + " power raw " + raw(raw) + " motor " + raw(motor));
    }

    private void row(int i, String num, String unit, String label) {
        rowNum[i].setText(num);
        rowUnit[i].setText(unit);
        rowLabel[i].setText(label);
    }

    private static String one(float v) {
        return String.format(java.util.Locale.US, "%.1f", v);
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

    // ---- Building. Landscape: the drive on the left (gear, speed, power), the car on the right
    // with the figures under it. Upright: the same, stacked.

    private View build() {
        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(8), dp(32), dp(14));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 34, TEXT);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setBackground(ripple());
        back.setContentDescription(Words.t("btn_close"));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView title = text(Words.t("live_title"), 20, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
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

        // The drive
        LinearLayout drive = new LinearLayout(this);
        drive.setOrientation(LinearLayout.VERTICAL);
        drive.setGravity(Gravity.CENTER_VERTICAL);
        drive.setPadding(dp(24), dp(4), dp(24), dp(4));
        LinearLayout bigRow = new LinearLayout(this);
        bigRow.setGravity(Gravity.BOTTOM);
        bigNum = text(NONE, 168, TEXT);
        bigNum.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        bigNum.setIncludeFontPadding(false);
        bigNum.setLetterSpacing(-0.03f);
        bigRow.addView(bigNum);
        bigUnit = text("", 26, SUB);
        bigUnit.setPadding(dp(14), 0, 0, dp(26));
        bigRow.addView(bigUnit);
        bigLabel = text("", 15, SUB);
        gauge = new LiveViews.Gauge(this);
        drive.addView(gauge, new LinearLayout.LayoutParams(-1, -1));

        LinearLayout pw = new LinearLayout(this);
        pw.setOrientation(LinearLayout.VERTICAL);
        pw.setPadding(dp(4), dp(36), 0, 0);
        power = new LiveViews.PowerBar(this);
        pw.addView(power, new LinearLayout.LayoutParams(-1, dp(10)));
        LinearLayout pl = new LinearLayout(this);
        pl.setPadding(0, dp(12), 0, 0);
        powerLabel = text("", 15, SUB);
        pl.addView(powerLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        powerNum = text(NONE, 20, TEXT);
        pl.addView(powerNum);
        pw.addView(pl);
        powerBox = pw;

        LinearLayout bb = new LinearLayout(this);
        bb.setOrientation(LinearLayout.VERTICAL);
        bb.setPadding(dp(4), dp(36), 0, 0);
        battery = new BatteryViews.Bar(this);
        bb.addView(battery, new LinearLayout.LayoutParams(-1, dp(10)));
        batteryBox = bb;
        bb.setVisibility(View.GONE);
        main.addView(drive, wide ? new LinearLayout.LayoutParams(0, -1, 1.25f) : new LinearLayout.LayoutParams(-1, 0, 1f));

        // The car and the figures
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(dp(16), 0, 0, 0);
        car = new LiveViews.TyreCar(this);
        side.addView(car, new LinearLayout.LayoutParams(-1, 0, 1f));
        tyreLabel = text("", 14, SUB);
        tyreLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        side.addView(tyreLabel, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(24), dp(18), 0, 0);
        LinearLayout gridRow = null;
        for (int i = 0; i < 4; i++) {
            if (i % 2 == 0) {
                gridRow = new LinearLayout(this);
                gridRow.setPadding(0, i == 0 ? 0 : dp(14), 0, 0);
                grid.addView(gridRow);
            }
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            LinearLayout nr = new LinearLayout(this);
            nr.setGravity(Gravity.BOTTOM);
            rowNum[i] = text(NONE, 30, TEXT);
            rowNum[i].setSingleLine(true);
            rowNum[i].setIncludeFontPadding(false);
            nr.addView(rowNum[i]);
            rowUnit[i] = text("", 15, SUB);
            rowUnit[i].setPadding(dp(5), 0, 0, dp(3));
            nr.addView(rowUnit[i]);
            cell.addView(nr);
            rowLabel[i] = text("", 14, SUB);
            rowLabel[i].setPadding(0, dp(4), 0, 0);
            cell.addView(rowLabel[i]);
            gridRow.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        side.addView(grid);
        main.addView(side, wide ? new LinearLayout.LayoutParams(0, -1, 1f) : new LinearLayout.LayoutParams(-1, 0, 1.1f));
        root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1f));

        rawLine = text("", 13, SUB);
        rawLine.setPadding(dp(44), dp(12), 0, 0);
        rawLine.setSingleLine(true);
        root.addView(rawLine);
        return root;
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
