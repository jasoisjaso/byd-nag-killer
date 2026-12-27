package au.jaso.naglab;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.Calendar;
import java.util.List;

/**
 * Two tabs. Charging: the battery now (live while plugged in with the car on), and on the right
 * this month, the prices, kWh per month and every charge the app has seen. Health: the battery
 * test's figure with a verdict and a scale (or, before any test, the steps to run one) and the
 * battery report.
 *
 * Nothing here is measured by the app. A charge is the difference between the battery at the
 * end of one trip and at the start of the next (the app is not running while the car is off),
 * and the test result is the car's battery computer's own sums over one charge, so it is always
 * worded as an estimate. Drawn from what NagService already read: this screen never talks to the car.
 */
final class BatteryScreen {
    private final MainActivity a;
    private final View root;
    private final Calendar cal = Calendar.getInstance();
    private BatteryViews.Bar liveBar;
    private TextView priceText, pctSub, timeSub;
    private View priceRow, timeBox, kwBox, chargingRow;
    /** The week, month or year on the Charging tab (#94): kWh, how many charges, what they cost,
     *  the average per kWh, and the AC / DC / Free split. */
    private TextView monthKwh, monthCount, monthCountSub, monthCost, monthAvg;
    private View monthStats, monthCostBox, monthAvgBox, mixBox;
    private BatteryViews.Mix mix;
    private final TextView[] mixHead = new TextView[3], mixSub = new TextView[3];
    private TextView[] periodTabs;
    private int period = Trips.MONTH;
    static final String KEY_PERIOD = "charging_period";
    /** + when the charge began: AC, DC or Free as the owner said (ChargeSums). */
    static final String KEY_KIND = "chg_kind_";
    /** Parked: km and kWh since the last charge (NaN = nothing to show). */
    private TextView sinceKm, sinceKwh;
    private View sinceRow, sinceKwhBox;
    private String lifeShown = "";
    private String packText = "";
    private boolean packWarn;
    static final String KEY_PACK = "pack_choice";   // 0 = work it out, 1 = 82.56, 2 = 91.3

    /** Sets Trips.PACK_KWH from the owner's pick, or from the battery test when left to the app.
     *  A car sold with one battery (the Shark 6) has nothing to pick or work out. */
    private void applyPack() {
        if (Trips.CAR.onePack()) {
            Trips.PACK_KWH = Trips.CAR.pack();
            Trips.PACK_NOTE = "";
            packText = "";
            packWarn = false;
            return;
        }
        Trips.TestRun done = NagService.testRun(a);
        float full = done.state == Trips.TestRun.DONE ? done.fullKwh : Float.NaN;
        int pick = prefs(a).getInt(KEY_PACK, 0);
        // The car's own odometer, or until the first reading after a start, where the test was done
        float odo = NagService.live != null && !Float.isNaN(NagService.live.odo) ? NagService.live.odo : done.lowOdo;
        float guess = prefs(a).getBoolean(Trips.KEY_SEEN_BIG, false) ? Trips.PACK_BIG : Trips.guessPack(full, odo);
        packWarn = false;
        if (pick == 0) {
            Trips.PACK_KWH = Float.isNaN(guess) ? Trips.PACK_STD : guess;
            packText = Words.f(Float.isNaN(full) ? "batt_pack_auto_assumed"
                    : Float.isNaN(guess) ? "batt_pack_auto_unsure"
                    : "batt_pack_auto_tested", Trips.one(Trips.PACK_KWH));
            packWarn = !Float.isNaN(full) && Float.isNaN(guess);
            Trips.PACK_NOTE = Float.isNaN(guess) ? "The app assumed this size; the owner has not confirmed it."
                    : "The app worked this out from the battery test; the owner has not confirmed it.";
        } else {
            Trips.PACK_KWH = pick == 2 ? Trips.PACK_BIG : Trips.PACK_STD;
            packWarn = !Float.isNaN(guess) && guess != Trips.PACK_KWH;
            packText = packWarn ? Words.f("batt_pack_pick_mismatch", Trips.one(Trips.PACK_KWH), Trips.one(guess))
                    : Words.f("batt_pack_pick", Trips.one(Trips.PACK_KWH));
            Trips.PACK_NOTE = "The owner chose this size." + (packWarn ? " The battery test points to the "
                    + Trips.one(guess) + " kWh battery instead, so treat the percentages with caution."
                    : Float.isNaN(guess) ? " The battery test can neither confirm nor rule it out."
                    : " The battery test agrees with it.");
        }
    }

    private void packDialog() {
        final android.content.SharedPreferences p = prefs(a);
        final int[] pick = {p.getInt(KEY_PACK, 0)};
        Sheet sh = new Sheet(a, Words.t("batt_pack_title"));
        sh.text(Words.t("batt_pack_body"));
        final String[] names = {Words.t("batt_pack_auto"), "82.6 kWh", "91.3 kWh"};
        final String[] subs = {Words.t("batt_pack_auto_sub"), Words.t("batt_pack_std_sub"), Words.t("batt_pack_big_sub")};
        final TextView[] rows = new TextView[3];
        final Runnable paint = () -> {
            for (int i = 0; i < 3; i++) {
                boolean on = i == pick[0];
                rows[i].setBackground(MainActivity.round(on ? MainActivity.TEXT : MainActivity.RAISED, a.dp(10)));
                android.text.SpannableString t = new android.text.SpannableString(names[i] + "\n" + subs[i]);
                t.setSpan(new android.text.style.RelativeSizeSpan(0.78f), names[i].length(), t.length(), 0);
                t.setSpan(new android.text.style.ForegroundColorSpan(on ? MainActivity.BG : MainActivity.TEXT), 0, names[i].length(), 0);
                t.setSpan(new android.text.style.ForegroundColorSpan(on ? 0xFF45474D : MainActivity.SUB), names[i].length(), t.length(), 0);
                rows[i].setText(t);
            }
        };
        for (int i = 0; i < 3; i++) {
            final int which = i;
            TextView r = a.text("", 20, MainActivity.TEXT, true);
            r.setPadding(a.dp(22), a.dp(12), a.dp(22), a.dp(12));
            r.setLineSpacing(a.dp(3), 1f);
            r.setClickable(true);
            r.setOnClickListener(v -> {
                pick[0] = which;
                paint.run();
            });
            rows[i] = r;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(12);
            sh.body().addView(r, lp);
        }
        paint.run();
        sh.button(Words.t("btn_cancel"), false, null).button(Words.t("btn_save"), true, () -> {
            // Saving also forgets a "charged at over 165 kW" sighting, so a wrong one can be undone.
            p.edit().putInt(KEY_PACK, pick[0]).remove(Trips.KEY_SEEN_BIG).apply();
            shownVersion = -1;
            render();
        }).show();
    }
    private TextView rightLabel, rightSum, livePct, liveKw, liveTime, liveFoot, rightNote;
    private View monthBox, rightParked;
    private WeekBars months;
    private LinearLayout list;
    private int shownVersion = -1, shownCurSoc = -2;
    private int shownTest = -1;
    private List<Trips.Trip> done;

    BatteryScreen(MainActivity a) {
        this.a = a;
        // Two tabs' worth: Charging (the battery now, big, and every charge) and Health (the
        // ring, big, and what it rests on). One thing to look at per side, nothing boxed in
        // that doesn't need to be.
        root = a.twoPane(buildNow(), 0.85f, buildHistory(), 1.15f);
        health = buildHealth();
    }

    /** The Charging tab. */
    View view() {
        return root;
    }

    /** A tab was just opened: the battery fills up to its level. */
    void entered(int tab) {
        if (tab == MainActivity.TAB_BATTERY) liveBar.replay();
    }

    /** The Health tab. */
    View healthView() {
        return health;
    }

    private final View health;

    /** At or under this the battery bar turns amber (the car's own low-battery warning is 20%). */
    static final int LOW_PCT = 20;

    /** Big thin numerals: the look of the whole app's headline figures. */
    private TextView thin(String s, float sp, int color) {
        TextView t = a.text(s, sp, color, false);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout stat(TextView val, TextView sub) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        // wrap_content, not the vertical layout's default match_parent: with match_parent a
        // TextView doesn't ask for a new layout when its text gets longer, so the box kept the
        // old width and "10.4" lost its last digit once kWh used passed 10 (owner, 19 Dec)
        c.addView(val, new LinearLayout.LayoutParams(-2, -2));
        c.addView(sub, new LinearLayout.LayoutParams(-2, -2));
        return c;
    }

    /** Charging tab, left: the battery itself. No box around it: it is the page. */
    private View buildNow() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, a.dp(8), a.dp(8));

        LinearLayout hd = new LinearLayout(a);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        rightLabel = a.eyebrow(Words.t("batt_battery_label"));
        hd.addView(rightLabel);
        rightSum = a.text("", 17, MainActivity.SUB, false);
        rightSum.setPadding(a.dp(16), 0, 0, 0);
        hd.addView(rightSum);
        col.addView(hd);


        LinearLayout nums = new LinearLayout(a);
        nums.setGravity(Gravity.BOTTOM);
        // Not lined up by text baseline: a smaller note's baseline pulled the big figure up
        // out of the row, and the row cut its top off (#48, every car).
        nums.setBaselineAligned(false);
        livePct = thin("–", 100, MainActivity.TEXT);
        nums.addView(livePct);
        pctSub = a.text("", 20, MainActivity.SUB, false);
        pctSub.setMaxLines(2);
        pctSub.setPadding(a.dp(14), 0, 0, a.dp(20));
        nums.addView(pctSub);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = a.dp(10);
        col.addView(nums, np);

        liveBar = new BatteryViews.Bar(a);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, a.dp(14));
        bl.topMargin = a.dp(20);
        col.addView(liveBar, bl);

        // Plugged in: the two numbers people look for next, time left then power.
        LinearLayout two = new LinearLayout(a);
        liveTime = thin("", 44, MainActivity.TEXT);
        timeSub = a.text(Words.t("batt_to_full"), 16, MainActivity.SUB, false);
        timeBox = stat(liveTime, timeSub);
        LinearLayout.LayoutParams tb = new LinearLayout.LayoutParams(-2, -2);
        tb.rightMargin = a.dp(56);
        two.addView(timeBox, tb);
        liveKw = thin("", 44, MainActivity.GREEN);
        kwBox = stat(liveKw, a.text(Words.t("batt_kw_going_in"), 16, MainActivity.SUB, false));
        two.addView(kwBox);
        LinearLayout.LayoutParams twp = new LinearLayout.LayoutParams(-1, -2);
        twp.topMargin = a.dp(16);
        col.addView(two, twp);
        chargingRow = two;

        // Parked: what this charge has done so far, in the same slot and the same figures.
        LinearLayout since = new LinearLayout(a);
        sinceKm = thin("", 44, MainActivity.TEXT);
        LinearLayout.LayoutParams skp = new LinearLayout.LayoutParams(-2, -2);
        skp.rightMargin = a.dp(56);
        since.addView(stat(sinceKm, a.text(Words.t("batt_km_since_charge"), 16, MainActivity.SUB, false)), skp);
        sinceKwh = thin("", 44, MainActivity.TEXT);
        sinceKwhBox = stat(sinceKwh, a.text(Words.t("batt_kwh_used"), 16, MainActivity.SUB, false));
        since.addView(sinceKwhBox);
        LinearLayout.LayoutParams snp = new LinearLayout.LayoutParams(-1, -2);
        snp.topMargin = a.dp(16);
        col.addView(since, snp);
        sinceRow = since;

        liveFoot = a.text("", 19, MainActivity.SUB, false);
        liveFoot.setPadding(0, a.dp(12), 0, 0);
        liveFoot.setLineSpacing(a.dp(6), 1f);
        liveFoot.setMaxLines(2);
        col.addView(liveFoot);
        return col;
    }

    /** Charging tab, right: this month, your prices, kWh per month, every charge. */
    private View buildHistory() {
        FrameLayout f = new FrameLayout(a);

        // Week | Month | Year, as on Trips (#94), then what went in, how many times, what it cost
        // and the average per kWh. Every figure on the card follows the switch.
        LinearLayout pr = new LinearLayout(a);
        pr.setOrientation(LinearLayout.VERTICAL);
        pr.setPadding(a.dp(28), a.dp(12), a.dp(28), a.dp(4));
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        String[] names = {Words.t("period_week"), Words.t("period_month"), Words.t("period_year")};
        periodTabs = new TextView[names.length];
        period = prefs(a).getInt(KEY_PERIOD, Trips.MONTH);   // what the card showed before: this month
        LinearLayout seg = new LinearLayout(a);
        for (int i = 0; i < names.length; i++) {
            final int which = i;
            TextView t = a.text(names[i], 17, MainActivity.SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setMinWidth(a.dp(66));
            t.setPadding(a.dp(12), 0, a.dp(12), 0);
            t.setClickable(true);
            t.setOnClickListener(v -> {
                period = which;
                prefs(a).edit().putInt(KEY_PERIOD, which).apply();
                shownVersion = -1;
                render();
            });
            seg.addView(t, new LinearLayout.LayoutParams(-2, a.dp(48)));
            periodTabs[i] = t;
        }
        top.addView(seg, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView costs = pill(Words.t("batt_prices"), this::pricesDialog);
        costs.setTextSize(18);
        costs.setPadding(a.dp(24), 0, a.dp(24), 0);
        top.addView(costs, new LinearLayout.LayoutParams(-2, a.dp(52)));
        pr.addView(top);
        priceText = a.text("", 16, MainActivity.SUB, false);
        priceText.setSingleLine(true);
        priceText.setPadding(0, a.dp(4), 0, 0);
        pr.addView(priceText);
        LinearLayout ms = new LinearLayout(a);
        monthKwh = thin("–", 36, MainActivity.TEXT);
        ms.addView(stat(monthKwh, a.text(Words.t("batt_kwh_charged"), 15, MainActivity.SUB, false)),
                new LinearLayout.LayoutParams(0, -2, 0.95f));
        monthCount = thin("–", 36, MainActivity.TEXT);
        monthCountSub = a.text(Words.t("batt_charges"), 15, MainActivity.SUB, false);
        ms.addView(stat(monthCount, monthCountSub), new LinearLayout.LayoutParams(0, -2, 0.7f));
        monthCost = thin("", 36, MainActivity.TEXT);
        monthCostBox = stat(monthCost, a.text(Words.t("batt_estimated_cost"), 15, MainActivity.SUB, false));
        ms.addView(monthCostBox, new LinearLayout.LayoutParams(0, -2, 1.2f));
        monthAvg = thin("", 36, MainActivity.TEXT);
        monthAvgBox = stat(monthAvg, a.text(Words.t("batt_avg_kwh"), 15, MainActivity.SUB, false));
        ms.addView(monthAvgBox, new LinearLayout.LayoutParams(0, -2, 1.05f));
        LinearLayout.LayoutParams msp = new LinearLayout.LayoutParams(-1, -2);
        msp.topMargin = a.dp(8);
        pr.addView(ms, msp);
        monthStats = ms;

        // The split: one bar in three parts, and under it each kind's kWh and money.
        LinearLayout mb = new LinearLayout(a);
        mb.setOrientation(LinearLayout.VERTICAL);
        mix = new BatteryViews.Mix(a);
        LinearLayout.LayoutParams mxp = new LinearLayout.LayoutParams(-1, a.dp(10));
        mxp.topMargin = a.dp(14);
        mb.addView(mix, mxp);
        LinearLayout keys = new LinearLayout(a);
        for (int k = 0; k < 3; k++) {
            LinearLayout key = new LinearLayout(a);
            View sw = BatteryViews.swatch(a, k);
            LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(a.dp(10), a.dp(10));
            swp.topMargin = a.dp(6);
            swp.rightMargin = a.dp(8);
            key.addView(sw, swp);
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(LinearLayout.VERTICAL);
            mixHead[k] = a.text("", 15, MainActivity.TEXT, true);
            mixHead[k].setSingleLine(true);
            words.addView(mixHead[k]);
            mixSub[k] = a.text("", 14, MainActivity.SUB, false);
            mixSub[k].setMaxLines(2);   // "environ 8,54 € économisés" needs two in a third of the card
            words.addView(mixSub[k]);
            key.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (k > 0) kp.leftMargin = a.dp(10);
            keys.addView(key, kp);
        }
        LinearLayout.LayoutParams ksp = new LinearLayout.LayoutParams(-1, -2);
        ksp.topMargin = a.dp(8);
        mb.addView(keys, ksp);
        pr.addView(mb, new LinearLayout.LayoutParams(-1, -2));
        mixBox = mb;
        priceRow = pr;

        months = new WeekBars(a);
        LinearLayout mw = new LinearLayout(a);
        mw.setPadding(a.dp(28), a.dp(8), a.dp(28), a.dp(8));
        mw.addView(months, new LinearLayout.LayoutParams(-1, a.dp(a.portrait ? 124 : 80)));
        monthBox = mw;

        LinearLayout listCard = a.card();
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);
        sv.setFadingEdgeLength(a.dp(32));
        sv.addView(list, new FrameLayout.LayoutParams(-1, -2));
        listCard.addView(sv, new LinearLayout.LayoutParams(-1, -1));
        f.addView(listCard, new FrameLayout.LayoutParams(-1, -1));
        rightParked = listCard;

        rightNote = a.text(Words.t("batt_history_parked"), 24, MainActivity.SUB, false);
        rightNote.setGravity(Gravity.CENTER);
        f.addView(rightNote, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    // ---- Health: one figure, a verdict, and where it sits against the warranty line. Until a
    // battery test has been run: the steps to get one, with where the battery is up to.

    private TextView hPct, hVerdict, hTested, figNow, figNew, chgLink, testBtn, packLine;
    /** Sharing: the baseline line, the "this is shared" line and its two links. */
    private TextView othersLine, shareLine, shareMore, shareStop;
    private View shareBox;
    /** Trips.driveAfter for the finished test, from the last rebuild; null without one. */
    private float[] drive;
    private TextView checkLine, codeLine, hChecked;
    /** The finished test as it would be shared. Rebuilt with the page, not every second. */
    private Share.Result shareResult;
    private View hDot;
    private BatteryViews.Scale scale;
    private View tested, untested;
    private TextView uHead, uSub, uBtn, uHint;
    private final TextView[] stepNum = new TextView[3], stepTitle = new TextView[3], stepSub = new TextView[3];
    private final View[] stepRow = new View[3];
    private BatteryViews.Bar uBar;
    private final TextView[] lifeLines = new TextView[2];

    private View buildHealth() {
        FrameLayout f = new FrameLayout(a);
        tested = a.twoPane(healthFigure(), 0.8f, healthSide(), 1.2f);
        untested = healthSteps();
        f.addView(tested, new FrameLayout.LayoutParams(-1, -1));
        f.addView(untested, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    private TextView lifeLine(int i) {
        // What the battery has done since new, straight from the car's own counters.
        TextView t = a.text("", 16, MainActivity.SUB, false);
        t.setVisibility(View.GONE);
        lifeLines[i] = t;
        return t;
    }

    /** Tested, left: the figure, the verdict, when it was tested, and the two buttons. */
    private View healthFigure() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(a.eyebrow(Words.t("batt_health_label")));
        LinearLayout nums = new LinearLayout(a);
        nums.setGravity(Gravity.BOTTOM);
        hPct = thin("–", 124, MainActivity.TEXT);
        nums.addView(hPct);
        TextView pc = thin("%", 54, MainActivity.SUB);
        pc.setPadding(a.dp(18), 0, 0, a.dp(16));
        nums.addView(pc);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = a.dp(6);
        col.addView(nums, np);

        LinearLayout v = new LinearLayout(a);
        v.setGravity(Gravity.CENTER_VERTICAL);
        hDot = new View(a);
        hDot.setBackground(MainActivity.round(MainActivity.SUB, a.dp(6)));
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(a.dp(11), a.dp(11));
        dp.rightMargin = a.dp(10);
        v.addView(hDot, dp);
        hVerdict = a.text("", 20, MainActivity.TEXT, true);
        v.addView(hVerdict, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1, -2);
        vp.topMargin = a.dp(8);
        col.addView(v, vp);
        hTested = a.text("", 17, MainActivity.SUB, false);
        hTested.setPadding(0, a.dp(6), 0, 0);
        col.addView(hTested);
        hChecked = a.text("", 17, MainActivity.TEXT, false);
        hChecked.setPadding(0, a.dp(14), 0, 0);
        hChecked.setVisibility(View.GONE);
        col.addView(hChecked);

        if (!a.portrait) col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
        LinearLayout foot = new LinearLayout(a);
        foot.addView(a.btn(Words.t("batt_report"), this::report), new LinearLayout.LayoutParams(0, a.dp(54), 1f));
        testBtn = a.btn(Words.t("batt_test_again"), this::testDialog);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, a.dp(54), 1f);
        tp.leftMargin = a.dp(10);
        foot.addView(testBtn, tp);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = a.dp(24);
        fp.bottomMargin = a.dp(20);
        col.addView(foot, fp);
        return col;
    }

    /** Tested, right: the scale with the warranty line, what the battery holds, and the rest. */
    private View healthSide() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, a.dp(a.portrait ? 4 : 34), 0, 0);
        scale = new BatteryViews.Scale(a);
        col.addView(scale, new LinearLayout.LayoutParams(-1, a.dp(104)));
        // How other cars with this battery at this distance sit, once enough owners have shared.
        othersLine = a.text("", 16, MainActivity.TEXT, false);
        othersLine.setPadding(a.dp(12), a.dp(4), 0, 0);
        othersLine.setVisibility(View.GONE);
        col.addView(othersLine);

        LinearLayout figs = new LinearLayout(a);
        figNow = thin("", 34, MainActivity.TEXT);
        figs.addView(stat(figNow, a.text(Words.t("batt_kwh_full_now"), 16, MainActivity.SUB, false)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        figNew = thin("", 34, MainActivity.TEXT);
        LinearLayout nb = stat(figNew, a.text(Words.t("batt_kwh_new"), 16, MainActivity.SUB, false));
        nb.setClickable(true);
        nb.setOnClickListener(x -> packDialog());
        figs.addView(nb, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!a.portrait) col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
        gp.topMargin = a.dp(22);
        col.addView(figs, gp);

        packLine = a.text("", 16, MainActivity.WARN, false);
        packLine.setPadding(0, a.dp(10), 0, 0);
        packLine.setClickable(true);
        packLine.setOnClickListener(x -> packDialog());
        col.addView(packLine);
        if (!a.portrait) col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));

        // Sharing: said in plain sight, with the way out next to it.
        LinearLayout sb = new LinearLayout(a);
        sb.setOrientation(LinearLayout.VERTICAL);
        shareLine = a.text("", 16, MainActivity.SUB, false);
        shareLine.setLineSpacing(a.dp(2), 1f);
        sb.addView(shareLine);
        LinearLayout links = new LinearLayout(a);
        shareMore = link("", this::shareDialog);
        links.addView(shareMore);
        shareStop = link("", () -> setSharing(!ShareClient.on(a)));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.leftMargin = a.dp(28);
        links.addView(shareStop, sp);
        sb.addView(links);
        LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(-1, -2);
        sbp.topMargin = a.dp(10);
        col.addView(sb, sbp);
        shareBox = sb;

        // The outside check: what the charger said it gave, if the owner typed it in.
        chgLink = a.text("", 16, MainActivity.SUB, false);
        chgLink.setGravity(Gravity.CENTER_VERTICAL);
        chgLink.setMinHeight(a.dp(48));
        chgLink.setClickable(true);
        chgLink.setOnClickListener(x -> testDialog());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        col.addView(chgLink, cp);
        checkLine = a.text("", 16, MainActivity.SUB, false);
        checkLine.setVisibility(View.GONE);
        col.addView(checkLine);
        codeLine = a.text("", 15, MainActivity.SUB, false);
        codeLine.setPadding(0, a.dp(6), 0, 0);
        codeLine.setVisibility(View.GONE);
        col.addView(codeLine);
        TextView life = lifeLine(0);
        life.setPadding(0, 0, 0, a.dp(20));
        col.addView(life);
        return col;
    }

    /** Not tested yet (or a test is running): the three steps, and where it is up to. */
    private View healthSteps() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(a.eyebrow(Words.t("batt_health_label")));
        uHead = thin("", 40, MainActivity.TEXT);
        uHead.setPadding(0, a.dp(4), 0, 0);
        col.addView(uHead);
        uSub = a.text("", 17, MainActivity.SUB, false);
        uSub.setPadding(0, a.dp(4), 0, a.dp(8));
        col.addView(uSub);
        for (int i = 0; i < 3; i++) {
            LinearLayout row = new LinearLayout(a);
            stepNum[i] = a.text(String.valueOf(i + 1), 18, MainActivity.TEXT, true);
            stepNum[i].setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(a.dp(38), a.dp(38));
            sp.rightMargin = a.dp(18);
            sp.topMargin = a.dp(2);
            row.addView(stepNum[i], sp);
            LinearLayout w = new LinearLayout(a);
            w.setOrientation(LinearLayout.VERTICAL);
            stepTitle[i] = a.text("", 20, MainActivity.TEXT, true);
            w.addView(stepTitle[i]);
            stepSub[i] = a.text("", 16, MainActivity.SUB, false);
            stepSub[i].setPadding(0, a.dp(2), 0, 0);
            w.addView(stepSub[i]);
            if (i == 0) {
                uBar = new BatteryViews.Bar(a);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(a.dp(a.portrait ? 280 : 350), a.dp(8));
                bp.topMargin = a.dp(9);
                w.addView(uBar, bp);
            }
            row.addView(w, new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = a.dp(14);
            col.addView(row, rp);
            stepRow[i] = row;
        }
        LinearLayout foot = new LinearLayout(a);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        uBtn = a.btn(Words.t("batt_start_test"), this::testDialog);
        foot.addView(uBtn, new LinearLayout.LayoutParams(-2, a.dp(54)));
        uHint = a.text("", 16, MainActivity.SUB, false);
        uHint.setPadding(a.dp(16), 0, a.dp(16), 0);
        foot.addView(uHint, new LinearLayout.LayoutParams(0, -2, 1f));
        foot.addView(a.btn(Words.t("batt_report"), this::report), new LinearLayout.LayoutParams(-2, a.dp(54)));
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = a.dp(22);
        col.addView(foot, fp);
        TextView life = lifeLine(1);
        life.setPadding(0, a.dp(14), 0, 0);
        col.addView(life);
        if (!a.portrait) return col;
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    /** One step of the test: done (a tick), the one to do now (white), or still to come. */
    private void step(int i, int at, String title, String sub) {
        boolean done = i < at, now = i == at;
        stepNum[i].setText(done ? "\u2713" : String.valueOf(i + 1));
        stepNum[i].setTextColor(now ? MainActivity.BG : done ? MainActivity.SUB : MainActivity.TEXT);
        stepNum[i].setBackground(MainActivity.round(now ? MainActivity.TEXT : MainActivity.RAISED, a.dp(19)));
        stepTitle[i].setText(title);
        stepTitle[i].setTextColor(done ? MainActivity.SUB : MainActivity.TEXT);
        stepSub[i].setText(sub);
    }

    private void showHealth(Trips.TestRun run) {
        boolean done = run.state == Trips.TestRun.DONE;
        tested.setVisibility(done ? View.VISIBLE : View.GONE);
        untested.setVisibility(done ? View.GONE : View.VISIBLE);
        int soc = NagService.live == null ? -1 : NagService.live.soc;
        if (done) {
            float pct = run.fullKwh / Trips.PACK_KWH * 100f;
            String shown = Trips.pctShown(run.fullKwh);
            hPct.setText(shown);
            hVerdict.setText(Trips.verdict(pct));
            hVerdict.setTextColor(pct < Trips.WARRANTY_PCT ? MainActivity.ACCENT_TEXT : MainActivity.TEXT);
            ((android.graphics.drawable.GradientDrawable) hDot.getBackground()).setColor(
                    pct >= Trips.HEALTHY_PCT ? MainActivity.GREEN : pct >= Trips.WARRANTY_PCT ? MainActivity.SUB : MainActivity.ACCENT);
            hTested.setText(Float.isNaN(run.lowOdo) ? Words.f("batt_tested", Trips.dateShown(run.endWall, cal))
                    : Words.f("batt_tested_at", Trips.dateShown(run.endWall, cal),
                    String.format(java.util.Locale.US, "%,.0f", run.lowOdo)));
            scale.set(pct, shown);
            figNow.setText(Trips.one(run.fullKwh));
            figNew.setText(Trips.one(Trips.PACK_KWH));
            float chg = testCharger(run.endWall);
            chgLink.setText(Float.isNaN(chg) ? Words.t("batt_charger_add")
                    : Words.f("batt_charger_gave", Trips.one(chg), Math.round(run.kwhIn() / chg * 100f)));
            showChecks(run);
            packLine.setText(packText + "  \u203A");
            packLine.setVisibility(packWarn ? View.VISIBLE : View.GONE);
            showSharing(run);
            return;
        }
        boolean running = run.running(), ready = Trips.TestRun.canStart(NagService.live);
        // A plug-in hybrid keeps about 20% in reserve, so it never gets down to the test's start
        // (Shark 6 owners Peter and Grugly84, 21 Dec): say so plainly instead of the steps.
        boolean noTest = Trips.CAR.hybrid && !running;
        for (View row : stepRow) row.setVisibility(noTest ? View.GONE : View.VISIBLE);
        uBtn.setVisibility(noTest ? View.GONE : View.VISIBLE);
        uHint.setVisibility(noTest ? View.GONE : View.VISIBLE);
        if (noTest) {
            uHead.setText(Words.t("batt_hybrid_head"));
            uSub.setText(Words.t("batt_hybrid_sub"));
            uSub.setTextColor(MainActivity.SUB);
            return;
        }
        int at = running ? 2 : ready ? 1 : 0;
        uHead.setText(Words.t(running ? "batt_test_running" : run.state == Trips.TestRun.FAILED ? "batt_test_stopped" : "batt_not_tested"));
        uSub.setText(run.state == Trips.TestRun.FAILED ? run.reasonShown()
                : Words.t("batt_test_why"));
        uSub.setTextColor(run.state == Trips.TestRun.FAILED ? MainActivity.ACCENT_TEXT : MainActivity.SUB);
        step(0, at, Words.f("batt_step1_title", Trips.TEST_FROM_PCT), at > 0 ? (running ? Words.f("batt_step1_started", run.lowSoc)
                : Words.f("batt_step1_low", soc)) : soc >= 0 ? Words.f("batt_step1_now", soc) : Words.t("batt_step1_drive"));
        uBar.setVisibility(at == 0 && soc >= 0 ? View.VISIBLE : View.GONE);
        if (soc >= 0) uBar.set(-1, Math.round((100 - soc) * 100f / (100 - Trips.TEST_FROM_PCT)), false);
        // Below 10% the car stops keeping its 12V battery charged while parked; left like that too
        // long it won't wake (sealion7.wordpress.com FAQ). The test takes people there, so say it.
        step(1, at, Words.t("batt_step2_title"), Words.t("batt_step2_sub"));
        step(2, at, Words.t("batt_step3_title"), !running ? Words.t("batt_step3_sub")
                : NagService.plugged ? (soc >= 0 ? Words.f("batt_step3_charging_at", soc) : Words.t("batt_step3_charging"))
                : run.lastSoc > run.lowSoc + 1 ? Words.f("batt_step3_part", run.lastSoc)
                : Words.t("batt_step3_plug"));
        uBtn.setText(Words.t(running ? "batt_test_running" : "batt_start_test"));
        uBtn.setEnabled(running || ready);
        uBtn.setTextColor(running || ready ? (ready && !running ? MainActivity.BG : MainActivity.TEXT) : MainActivity.SUB);
        uBtn.setBackground(MainActivity.round(ready && !running ? MainActivity.TEXT : MainActivity.RAISED, a.dp(8)));
        uHint.setText(running || ready ? "" : Words.f("batt_ready_at", Trips.TEST_FROM_PCT));
    }

    /** The driving check and the report code, under the charger line. */
    private void showChecks(Trips.TestRun run) {
        String line = null;
        int colour = MainActivity.SUB;
        if (drive != null) {
            int lo = Math.round(Trips.DRIVE_LO * 100f), hi = Math.round(Trips.DRIVE_HI * 100f);
            if (drive[1] >= Trips.DRIVE_MIN_KWH) {
                float r = drive[0] / drive[1];
                int pc = Math.round(r * 100f);
                line = Words.f(Trips.driveAgrees(r) ? "batt_drive_ok" : r < Trips.DRIVE_LO ? "batt_drive_low" : "batt_drive_high", pc, lo, hi);
                if (!Trips.driveAgrees(r)) colour = MainActivity.ACCENT_TEXT;
            } else if (drive[3] > 0) {
                line = Words.f("batt_drive_ended", Trips.km(Trips.DRIVE_MIN_KWH));
            } else {
                line = Words.f("batt_drive_waiting", Trips.one(drive[1]), Trips.km(Trips.DRIVE_MIN_KWH));
            }
        }
        // The verdict on the left: how many of the outside checks there are, and whether they agree.
        float chg = testCharger(run.endWall);
        int checks = 0, agree = 0;
        if (!Float.isNaN(chg) && chg > 0) {
            checks++;
            if (Trips.chargerAgrees(run.kwhIn() / chg)) agree++;
        }
        if (drive != null && drive[1] >= Trips.DRIVE_MIN_KWH) {
            checks++;
            if (Trips.driveAgrees(drive[0] / drive[1])) agree++;
        }
        hChecked.setText(checks == 0 ? "" : Words.t(agree < checks ? "batt_checks_disagree" : checks == 2 ? "batt_checks_two" : !Float.isNaN(chg) && chg > 0 ? "batt_checks_one" : "batt_checks_drive"));
        hChecked.setTextColor(agree < checks ? MainActivity.ACCENT_TEXT : MainActivity.GREEN);
        hChecked.setVisibility(checks == 0 ? View.GONE : View.VISIBLE);
        checkLine.setText(line == null ? "" : line);
        checkLine.setTextColor(colour);
        checkLine.setVisibility(line == null ? View.GONE : View.VISIBLE);
        String code = ShareClient.verifyCode(a, run.endWall);
        codeLine.setText(code == null ? "" : Words.f("batt_verify_code", code));
        codeLine.setVisibility(code == null ? View.GONE : View.VISIBLE);
    }

    private TextView link(String s, final Runnable r) {
        TextView t = a.text(s, 16, MainActivity.TEXT, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(a.dp(48));
        t.setSingleLine(true);
        t.setClickable(true);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    /** The baseline (when there is one) and where sharing stands for this test. */
    private void showSharing(Trips.TestRun run) {
        Share.Result r = shareResult;
        shareBox.setVisibility(r == null ? View.GONE : View.VISIBLE);
        if (r == null) {
            othersLine.setVisibility(View.GONE);
            return;
        }
        boolean on = ShareClient.on(a), sent = ShareClient.sent(a, r);
        Share.Baseline b = sent ? ShareClient.lastReply(a) : null;
        if (b == null || !b.enough) {   // not shared, or too few yet: what this version shipped with
            Share.Baseline shipped = Share.bundled(Share.BUNDLED, Trips.PACK_KWH, r.odo);
            if (shipped != null) b = shipped;
        }
        String others = Share.line(b);
        othersLine.setText(others == null ? "" : others);
        othersLine.setTextColor(b != null && b.enough ? MainActivity.TEXT : MainActivity.SUB);
        othersLine.setVisibility(others == null ? View.GONE : View.VISIBLE);
        if (!on) {
            shareLine.setText(Words.t("batt_share_not"));
            shareMore.setText(Words.t("batt_share_what_would"));
            shareStop.setText(Words.t("batt_share_it"));
        } else if (sent) {
            shareLine.setText(Words.t("batt_share_done"));
            shareMore.setText(Words.t("batt_share_whats"));
            shareStop.setText(Words.t("batt_share_stop"));
        } else {
            // On screen now: the minute to say no starts (once per test).
            ShareClient.noticeShown(a, r, Trips.PACK_KWH);
            int left = ShareClient.secondsLeft(a, r);
            shareLine.setText(left > 0 ? Words.f("batt_share_pending_secs", left)
                    : Words.t(left == 0 ? "batt_share_pending_online" : "batt_share_pending"));
            shareMore.setText(Words.t("batt_share_see"));
            shareStop.setText(Words.t("batt_share_dont"));
            ShareClient.tick(a);
        }
    }

    private void setSharing(boolean on) {
        ShareClient.setOn(a, on);
        shownVersion = -1;
        render();
    }

    /** Every item that goes, in words, and what never does. */
    private void shareDialog() {
        Share.Result r = shareResult;
        if (r == null) return;
        Sheet sh = new Sheet(a, Words.t(ShareClient.on(a) ? "batt_share_whats" : "batt_share_what_would"));
        sh.note(Words.t("batt_share_note"));
        for (String[] row : Share.shown(r, cal)) {
            LinearLayout line = new LinearLayout(a);
            line.addView(a.text(row[0], 17, MainActivity.SUB, false), new LinearLayout.LayoutParams(a.dp(210), -2));
            line.addView(a.text(row[1], 17, MainActivity.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(7);
            sh.body().addView(line, lp);
        }
        final boolean on = ShareClient.on(a);
        sh.button(Words.t(on ? (ShareClient.sent(a, r) ? "batt_share_stop" : "batt_share_dont") : "batt_share_it"), false,
                () -> setSharing(!on)).button(Words.t("btn_close"), true, null).show();
    }



    private View chargeRow(Trips.Charge c, long now) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(20), a.dp(6), a.dp(20), a.dp(6));
        r.setMinimumHeight(a.dp(72));

        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        String day = Trips.day(c.to, now, cal);
        final int kd = kind(a, c);
        LinearLayout l1 = new LinearLayout(a);
        l1.setGravity(Gravity.BOTTOM);
        l1.addView(a.text(day, 22, MainActivity.TEXT, true));
        TextView kind = a.text(Words.t(kd == ChargeSums.FREE ? "batt_free" : kd == ChargeSums.DC ? "batt_dc" : "batt_ac"),
                16, MainActivity.SUB, true);
        kind.setPadding(a.dp(12), 0, 0, a.dp(2));
        if (kd == ChargeSums.FREE) {
            kind.setCompoundDrawables(BatteryViews.sun(MainActivity.SUB, a.dp(17)), null, null, null);
            kind.setCompoundDrawablePadding(a.dp(5));
        }
        l1.addView(kind);
        l.addView(l1);
        // The real times where the app saw them; else all it knows is the time it stood parked.
        List<Trips.Seen> seen = seen(a);
        long[] when = Trips.seenFor(c, seen);
        TextView s = a.text(Trips.chargeWhen(c, when[0], when[1], now, cal), 17, MainActivity.SUB, false);
        s.setMaxLines(2);   // a park over several days with the dates in front can need two
        s.setPadding(0, a.dp(4), 0, 0);
        l.addView(s);
        // Why it stopped, only when the car said so (nothing at all when it didn't).
        String why = Trips.stopText(Trips.stopFor(c, seen, stops(a)));
        if (!why.isEmpty()) {
            TextView w = a.text(why, 17, MainActivity.SUB, false);
            w.setMaxLines(2);
            w.setPadding(0, a.dp(2), 0, 0);
            l.addView(w);
        }
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER);
        BatteryViews.Bar b = new BatteryViews.Bar(a);
        b.setQuiet();
        b.set(c.socFrom, c.socTo, false);
        mid.addView(b, new LinearLayout.LayoutParams(a.dp(80), a.dp(12)));
        TextView pc = a.text(c.socFrom + "% → " + c.socTo + "%", 16, MainActivity.SUB, false);
        pc.setPadding(0, a.dp(6), 0, 0);
        pc.setSingleLine(true);
        mid.addView(pc, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
        mp.leftMargin = a.dp(8);
        mp.rightMargin = a.dp(16);
        r.addView(mid, mp);

        String kwh = c.measured() ? "+" + Trips.km(c.kwh()) + " kWh" : Words.f("trips_about_kwh", Trips.km(c.kwh()));
        LinearLayout kc = new LinearLayout(a);
        kc.setOrientation(LinearLayout.VERTICAL);
        kc.setMinimumWidth(a.dp(120));
        TextView k = a.text(kwh, 20, MainActivity.TEXT, true);
        k.setGravity(Gravity.END);
        kc.addView(k, new LinearLayout.LayoutParams(-1, -2));
        float cost = cost(a, c);
        if (!Float.isNaN(cost)) {
            boolean exact = !Float.isNaN(paid(a, c));
            String said = exact ? Words.f("batt_paid", Trips.dollars(cost))
                    : kd == ChargeSums.FREE ? Words.t("batt_free_cost") : Trips.dollars(cost);
            TextView ct = a.text(said, 17, exact ? MainActivity.TEXT : MainActivity.SUB, false);
            ct.setGravity(Gravity.END);
            kc.addView(ct, new LinearLayout.LayoutParams(-1, -2));
        }
        r.addView(kc);
        TextView go = a.text("\u203A", 26, MainActivity.SUB, false);
        go.setPadding(a.dp(12), 0, 0, a.dp(4));
        go.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(go);
        // Tap a row to say which kind of charger it was (the car can't always tell afterwards).
        r.setClickable(true);
        r.setOnClickListener(v -> kindDialog(c));
        r.setContentDescription(Words.f(c.measured() ? "batt_row_spoken" : "batt_row_spoken_about",
                day, c.socFrom, c.socTo, Trips.km(c.kwh())));
        return r;
    }

    /** The trip under way, if it counts yet: a charge shows as soon as the plug is out (while
     *  it's in, the charging card shows it live). */
    private static Trips.Trip currentTrip() {
        Trips.Trip cur = NagService.tripNow;
        return cur != null && (cur.km >= Trips.MIN_KM || !NagService.plugged) ? cur : null;
    }

    private void rebuild(long now) {
        done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        Trips.Trip moved = currentTrip();
        List<Trips.Charge> charges = Trips.charges(done, moved);

        // Health = the battery test. One result, from one full charge; nothing read day to day.
        applyPack();
        shareResult = ShareClient.build(a);
        Trips.TestRun tr = NagService.testRun(a);
        drive = tr.state == Trips.TestRun.DONE ? Trips.driveAfter(done, tr.endWall) : null;

        // The week, month or year: what went in, how often, what it cost, AC / DC / Free (#94)
        android.content.SharedPreferences pp = prefs(a);
        int ac = pp.getInt(KEY_PRICE, 0), dcp = pp.getInt(KEY_PRICE_DC, 0);
        int[] kinds = new int[charges.size()];
        float[] paid = new float[charges.size()];
        boolean[] sorted = new boolean[charges.size()];
        for (int i = 0; i < charges.size(); i++) {
            kinds[i] = kind(a, charges.get(i));
            paid[i] = paid(a, charges.get(i));
            sorted[i] = sorted(a, charges.get(i));
        }
        float loss = acLoss(a);
        ChargeSums.Period p = ChargeSums.period(charges, kinds, paid, now, cal, period, ac, dcp, loss);
        months.set(p.paid, p.free, p.labels, Words.t("batt_kwh_charged") + ":", p.now);
        monthKwh.setText(p.n == 0 ? "0" : Trips.km(p.kwh));
        monthCount.setText(String.valueOf(p.n));
        monthCountSub.setText(Words.t(p.n == 1 ? "batt_charge" : "batt_charges"));
        monthCost.setText(Trips.dollars(p.cost));
        monthCostBox.setVisibility(p.anyCost ? View.VISIBLE : View.INVISIBLE);
        float avg = p.avgCents();
        monthAvg.setText(Float.isNaN(avg) ? "" : Words.f("money_cents", Math.round(avg)));
        monthAvgBox.setVisibility(Float.isNaN(avg) ? View.INVISIBLE : View.VISIBLE);
        String[] pn = {Words.t("period_week"), Words.t("period_month"), Words.t("period_year")};
        monthStats.setContentDescription(pn[period] + ": " + monthKwh.getText() + " " + Words.t("batt_kwh_charged") + ", "
                + p.n + " " + monthCountSub.getText()
                + (p.anyCost ? ", " + monthCost.getText() + " " + Words.t("batt_estimated_cost") : "")
                + (Float.isNaN(avg) ? "" : ", " + monthAvg.getText() + " " + Words.t("batt_avg_kwh")));
        for (int i = 0; i < periodTabs.length; i++) {
            boolean on = i == period;
            periodTabs[i].setTextColor(on ? MainActivity.TEXT : MainActivity.SUB);
            periodTabs[i].setBackground(on ? MainActivity.round(MainActivity.RAISED, a.dp(14)) : null);
            periodTabs[i].setContentDescription(periodTabs[i].getText() + (on ? ", " + Words.t("selected") : ""));
        }
        // The split shows once there is anything but plain AC: on an AC-only card it says nothing new.
        mixBox.setVisibility(p.n > 0 && p.mixed() ? View.VISIBLE : View.GONE);
        mix.set(p.kindKwh[ChargeSums.AC], p.kindKwh[ChargeSums.DC], p.kindKwh[ChargeSums.FREE]);
        String[] kn = {"AC", "DC", Words.t("batt_free")};
        for (int k = 0; k < 3; k++) {
            mixHead[k].setText(kn[k] + "  " + Trips.km(p.kindKwh[k]) + " kWh");
            // a kind not used in the period leaves its place empty, so the three keep their columns
            ((View) mixHead[k].getParent().getParent()).setVisibility(p.kindKwh[k] > 0 ? View.VISIBLE : View.INVISIBLE);
            float money = p.kindCost[k];
            mixSub[k].setText(k == ChargeSums.FREE ? (Float.isNaN(p.saved) || p.kindKwh[k] <= 0 ? "" : Words.f("batt_saved_about", Trips.dollars(p.saved)))
                    : Float.isNaN(money) ? "" : Trips.dollars(money));
        }
        priceText.setText(ac + dcp == 0 ? Words.t("batt_price_unset")
                : ac > 0 && dcp > 0 ? Words.f("batt_price_both", ac, dcp)
                : ac > 0 ? Words.f("batt_price_ac_only", ac) : Words.f("batt_price_dc_only", dcp));

        // List, newest first; the newest one nobody has sorted gets the one-tap buttons
        int ask = ChargeSums.askFor(charges, sorted);
        list.removeAllViews();
        list.addView(priceRow);
        list.addView(monthBox);
        if (charges.isEmpty()) {
            TextView e = a.text(Words.t("batt_no_charges"),
                    20, MainActivity.SUB, false);
            e.setPadding(a.dp(28), a.dp(20), a.dp(28), a.dp(28));
            list.addView(e);
        }
        int n = 0;
        for (int i = charges.size() - 1; i >= 0; i--) {
            View row = chargeRow(charges.get(i), now);
            list.addView(i == ask ? askRow(row, charges.get(i), ac, dcp) : row);
            if (++n >= 60) break;
        }
        if (list.getParent() instanceof ScrollView) ((ScrollView) list.getParent()).scrollTo(0, 0);
        shownVersion = NagService.tripsVersion;
        shownTest = NagService.testVersion;
        shownCurSoc = moved == null ? -1 : moved.socStart;
        shownPlugged = NagService.plugged;
    }

    private boolean shownPlugged;

    static final String REPORT_FILE = "battery-report.html";

    /** Writes the report next to the car report and offers it to a phone. The page is put
     *  together here; the files are written and the little server started off the main thread. */
    private void report() {
        if (reportBusy) return;
        final File dir = a.getExternalFilesDir(null);
        final List<Trips.Trip> all;
        final Trips.TestRun test;
        final String html;
        try {
            if (dir == null) throw new java.io.IOException("no storage");
            all = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
            Trips.Reading r = NagService.live;
            String ver = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
            test = NagService.testRun(a);
            applyPack();
            html = Trips.report(all, currentTrip(), test, testCharger(test.endWall),
                    NagService.vin, r == null ? Float.NaN : r.odo, r == null ? Float.NaN : r.life,
                    r == null ? Float.NaN : r.life100,
                    ver, System.currentTimeMillis(), cal, ShareClient.verifyCode(a, test.endWall));
        } catch (Exception e) {
            new Sheet(a, Words.t("batt_report")).text(Words.f("batt_report_failed", e.getMessage()))
                    .button(Words.t("btn_done"), true, null).show();
            return;
        }
        reportBusy = true;
        new Thread(() -> {
            final File f = new File(dir, REPORT_FILE);
            String err = null;
            ReportServer srv = null;
            List<String> ips = new java.util.ArrayList<>();
            try {
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                    o.write(html.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                File csvF = new File(dir, "trips.csv");
                Trips.exportCsv(all, csvF, Calendar.getInstance());
                ips = ReportServer.addresses();
                if (!ips.isEmpty()) {
                    srv = new ReportServer(html, java.nio.file.Files.readAllBytes(csvF.toPath()));
                    if (!srv.start()) srv = null;
                }
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final String fErr = err;
            final ReportServer fSrv = srv;
            final List<String> fIps = ips;
            a.runOnUiThread(() -> showReport(test, f, fErr, fSrv, fIps));
        }, "naglab-battery-report").start();
    }

    private void showReport(Trips.TestRun test, File f, String err, ReportServer srv, List<String> ips) {
        reportBusy = false;
        if (a.isFinishing() || a.isDestroyed()) {   // the screen was turned or left meanwhile
            if (srv != null) srv.stop();
            return;
        }
        closeReport();
        server = srv;
        Sheet sh = new Sheet(a, Words.t("batt_report"));
        if (err != null) {
            sh.text(Words.f("batt_report_failed", err));
        } else {
            sh.text(test.state == Trips.TestRun.DONE
                    ? Words.f("batt_report_tested", Trips.pctShown(test.fullKwh), Trips.dateShown(test.endWall, cal))
                    : Words.t("batt_report_untested"));
            if (server != null) {
                sh.text(Words.t("batt_report_open_wifi")).big("http://" + ips.get(0) + ":" + ReportServer.PORT);
                if (ips.size() > 1) {
                    sh.text(Words.t("batt_report_open_hotspot")).big("http://" + ips.get(1) + ":" + ReportServer.PORT);
                }
                sh.note(Words.t("batt_report_keep_open"));
            } else {
                sh.text(Words.t("batt_report_no_wifi")).note(Words.f("batt_report_saved", f.getPath()));
            }
        }
        reportSheet = sh;
        sh.button(Words.t("btn_done"), true, null).onDismiss(() -> {
            if (server != null) server.stop();
            server = null;
            reportSheet = null;
        }).show();
    }

    /** The report box and the server behind it go away together: on Done, and whenever the
     *  screen is left or turned (MainActivity.onPause), so the report with the VIN on it is
     *  never left being served with nothing on screen saying so. */
    void closeReport() {
        if (reportSheet != null) reportSheet.dismiss();
        if (server != null) server.stop();
        server = null;
        reportSheet = null;
    }

    private ReportServer server;
    private Sheet reportSheet;
    private boolean reportBusy;

    // ---- Prices: what the owner pays. Nothing is assumed; no price = no dollar figures.
    static final String KEY_PRICE = "price_cents", KEY_PRICE_DC = "price_dc_cents",
            KEY_PETROL = "petrol_cents", KEY_L100 = "petrol_l100_x10";
    /** + the test's end time: the kWh the charger showed for that battery test, typed in by the owner. */
    static final String KEY_TEST_KWH = "test_kwh_";

    /** The charging the app saw itself (see Trips.Seen). */
    static List<Trips.Seen> seen(android.content.Context c) {
        return Trips.ChargeWatch.load(prefs(c).getString(Trips.KEY_CHARGES_SEEN, "")).log;
    }

    /** Why charges stopped, the car's word (see Trips.ChargeStops). */
    static List<Trips.Stop> stops(android.content.Context c) {
        return Trips.ChargeStops.load(prefs(c).getString(Trips.KEY_CHARGE_STOPS, "")).log;
    }

    static android.content.SharedPreferences prefs(android.content.Context c) {
        return c.getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE);
    }

    /** Fast (DC) or not: what the owner said for this charge if they said, else what the car
     *  showed (more than AC can do, seen live or worked out from the time it had). */
    static boolean isDc(android.content.Context c, Trips.Charge ch) {
        return kind(c, ch) == ChargeSums.DC;
    }

    /** AC, DC or Free (#94): what the owner said for this charge (Free only ever by hand), else
     *  what the car showed. Keyed on when the charge began: that never moves. Charges sorted
     *  before 0.10.27 kept only DC yes/no (chg_dc_), which still counts. */
    static int kind(android.content.Context c, Trips.Charge ch) {
        android.content.SharedPreferences p = prefs(c);
        String k = KEY_KIND + ch.from;
        if (p.contains(k)) {
            int v = p.getInt(k, ChargeSums.AC);
            if (v >= ChargeSums.AC && v <= ChargeSums.FREE) return v;
        }
        String d = "chg_dc_" + ch.from;
        if (p.contains(d)) return p.getBoolean(d, false) ? ChargeSums.DC : ChargeSums.AC;
        long seen = p.getLong(NagService.KEY_DC_SEEN, 0);
        return ch.mustBeDc() || (seen >= ch.from && seen <= ch.until()) ? ChargeSums.DC : ChargeSums.AC;
    }

    /** The owner has said what this charge was (its kind or what it cost). */
    static boolean sorted(android.content.Context c, Trips.Charge ch) {
        android.content.SharedPreferences p = prefs(c);
        return p.contains(KEY_KIND + ch.from) || p.contains("chg_dc_" + ch.from) || p.contains("chg_paid_" + ch.from);
    }

    /** Saves the owner's answer for one charge. DC yes/no goes along too, for what read it before. */
    static void setKind(android.content.Context c, Trips.Charge ch, int kind) {
        prefs(c).edit().putInt(KEY_KIND + ch.from, kind).putBoolean("chg_dc_" + ch.from, kind == ChargeSums.DC).apply();
    }

    /** Dollars for this charge, NaN if the price for its kind isn't set. Free costs nothing
     *  unless an amount was typed for the part that came from the grid. */
    static float cost(android.content.Context c, Trips.Charge ch) {
        android.content.SharedPreferences p = prefs(c);
        return ChargeSums.cost(ch, kind(c, ch), paid(c, ch), p.getInt(KEY_PRICE, 0), p.getInt(KEY_PRICE_DC, 0), acLoss(c));
    }

    /** Wall kWh per battery kWh on AC, from this car's battery test if the charger's figure was
     *  typed in (Trips.acLoss), else the default. */
    static float acLoss(android.content.Context c) {
        Trips.TestRun t = NagService.testRun(c);
        if (t == null || t.state != Trips.TestRun.DONE || Float.isNaN(t.lowBat) || Float.isNaN(t.endBat)) {
            return Trips.AC_LOSS_DEFAULT;
        }
        return Trips.acLoss(prefs(c).getFloat(KEY_TEST_KWH + t.endWall, Float.NaN), t.endBat - t.lowBat);
    }

    private float testCharger(long to) {
        return prefs(a).getFloat(KEY_TEST_KWH + to, Float.NaN);
    }

    private android.widget.EditText field(LinearLayout into, String label, String hint, String value, boolean decimal) {
        TextView l = a.text(label, 18, MainActivity.TEXT, true);
        l.setPadding(0, a.dp(8), 0, 0);
        into.addView(l);
        android.widget.EditText e = new android.widget.EditText(a);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | (decimal ? android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        if (decimal) {
            // A plain number field takes only the point, and silently drops a comma: "7,4" typed
            // the way the German and Polish hints show it went in as 74. Take either (toInt
            // reads both), keep the number keyboard, and still only one of them.
            e.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789.,"));
            e.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            e.setFilters(new android.text.InputFilter[]{ONE_MARK});
        }
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(22);
        e.setTextColor(MainActivity.TEXT);
        e.setHintTextColor(MainActivity.SUB);
        e.setSingleLine(true);
        into.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    /** Refuses whatever would put a second decimal mark (comma or point) in the field. */
    private static final android.text.InputFilter ONE_MARK = (src, start, end, dest, dstart, dend) -> {
        int marks = 0;
        for (int i = start; i < end; i++) if (src.charAt(i) == '.' || src.charAt(i) == ',') marks++;
        if (marks == 0) return null;
        for (int i = 0; i < dest.length(); i++) {
            if ((i < dstart || i >= dend) && (dest.charAt(i) == '.' || dest.charAt(i) == ',')) marks++;
        }
        return marks > 1 ? "" : null;
    };

    private static int toInt(android.widget.EditText e, float times) {
        try {
            return Math.max(0, Math.round(Float.parseFloat(e.getText().toString().trim().replace(',', '.')) * times));
        } catch (NumberFormatException x) {
            return 0;   // empty = not set
        }
    }

    private void pricesDialog() {
        final android.content.SharedPreferences p = prefs(a);
        Sheet sh = new Sheet(a, Words.t("batt_prices_title"));
        LinearLayout box = sh.body();
        int ac = p.getInt(KEY_PRICE, 0), dc = p.getInt(KEY_PRICE_DC, 0), pet = p.getInt(KEY_PETROL, 0),
                l100 = p.getInt(KEY_L100, 0);
        final android.widget.EditText eAc = field(box, Words.t("batt_price_ac"),
                Words.t("batt_price_ac_hint"), ac > 0 ? String.valueOf(ac) : "", false);
        final android.widget.EditText eDc = field(box, Words.t("batt_price_dc"), Words.t("batt_price_dc_hint"),
                dc > 0 ? String.valueOf(dc) : "", false);
        final android.widget.EditText ePet = field(box, Words.t("batt_price_petrol"), Words.t("batt_price_petrol_hint"),
                pet > 0 ? String.valueOf(pet) : "", false);
        final android.widget.EditText eL = field(box, Words.t("batt_price_l100"),
                Words.t("batt_price_l100_hint"), l100 > 0 ? Trips.one(l100 / 10f) : "", true);
        sh.note(Words.t("batt_prices_note"));
        sh.button(Words.t("btn_cancel"), false, null).button(Words.t("btn_save"), true, () -> {
            p.edit().putInt(KEY_PRICE, Math.min(500, toInt(eAc, 1))).putInt(KEY_PRICE_DC, Math.min(500, toInt(eDc, 1)))
                    .putInt(KEY_PETROL, Math.min(1000, toInt(ePet, 1))).putInt(KEY_L100, Math.min(300, toInt(eL, 10)))
                    .apply();
            shownVersion = -1;
            render();
        }).show();
    }

    /** Start it, see where it is up to, stop it, or (once done) type in what the charger showed. */
    private void testDialog() {
        final Trips.TestRun run = NagService.testRun(a);
        String[] steps = {
                Words.t("batt_test_step1"), Words.t("batt_test_step2"), Words.t("batt_test_step3")};
        final boolean ready = Trips.TestRun.canStart(NagService.live);
        int socNow = NagService.live == null ? -1 : NagService.live.soc;
        if (run.running()) {
            new Sheet(a, Words.t("batt_test_running_title"))
                    .text(Words.f("batt_test_started", Trips.dateShown(run.startWall, cal), Trips.clock(run.startWall, cal),
                            run.lowSoc))
                    .steps(steps)
                    .button(Words.t("batt_test_stop"), false, () -> {
                        run.stop();
                        saveTest();
                    }).button(Words.t("batt_keep_going"), true, null).show();
        } else if (run.state == Trips.TestRun.DONE) {
            Sheet sh = new Sheet(a, Words.t("batt_test_result"))
                    .text(Words.f("batt_test_result_body", Trips.dateShown(run.endWall, cal), run.lowSoc,
                            Trips.one(run.kwhIn()), Trips.one(run.fullKwh), Trips.pctShown(run.fullKwh)))
                    .note(Words.t("batt_test_result_note"));
            float ch = testCharger(run.endWall);
            final android.widget.EditText eK = field(sh.body(), Words.t("batt_charger_kwh"), Words.t("batt_charger_kwh_hint"),
                    Float.isNaN(ch) ? "" : Trips.one(ch), true);
            // Always a way to test again (owner, 19 Dec: above the start level there was only
            // Save, so a done test looked like it could never be run again). Too full to start:
            // the same "run it down to X%" sheet a first test gets.
            sh.button(Words.t("batt_test_new"), false, () -> {
                if (ready) startTest(run);
                else newTestSheet(run, false, socNow, steps);
            });
            sh.button(Words.t("btn_save"), true, () -> {
                float v = toInt(eK, 10) / 10f;
                android.content.SharedPreferences.Editor e = prefs(a).edit();
                if (v > 0) e.putFloat(KEY_TEST_KWH + run.endWall, v);
                else e.remove(KEY_TEST_KWH + run.endWall);
                e.apply();
                shownVersion = -1;
                render();
            }).show();
        } else {
            newTestSheet(run, ready, socNow, steps);
        }
    }

    /** How a test goes, and Start (low enough) or how low the battery has to be first. */
    private void newTestSheet(final Trips.TestRun run, boolean ready, int socNow, String[] steps) {
        {
            Sheet sh = new Sheet(a, Words.t("batt_test_title"));
            if (run.state == Trips.TestRun.FAILED) sh.text(Words.f("batt_test_last_stopped", run.reasonShown()));
            sh.text(Words.t("batt_test_intro"));
            // The steps before the background note: they're what a driver needs, and the note
            // pushed step 1 behind the buttons.
            if (ready) {
                sh.text(Words.f("batt_test_ready", socNow)).steps(steps)
                        .note(Words.t("batt_test_ready_note"))
                        .note(Words.t("batt_test_intro_note"))
                        .button(Words.t("btn_not_now"), false, null).button(Words.t("batt_test_start"), true, () -> startTest(run)).show();
            } else {
                sh.text(socNow >= 0 ? Words.f("batt_test_wait_at", Trips.TEST_FROM_PCT, socNow)
                        : Words.f("batt_test_wait", Trips.TEST_FROM_PCT))
                        .steps(steps).note(Words.t("batt_test_intro_note")).button(Words.t("btn_ok"), true, null).show();
            }
        }
    }

    private void startTest(Trips.TestRun run) {
        if (!run.start(System.currentTimeMillis(), NagService.live)) return;
        saveTest();
    }

    /** The test changed on a tap: show it now, write its small file off the main thread. */
    private void saveTest() {
        final android.content.Context c = a.getApplicationContext();
        new Thread(() -> NagService.saveTest(c), "naglab-test-save").start();
        shownVersion = -1;
        render();
    }

    private TextView pill(String s, Runnable r) {
        TextView t = a.text(s, 26, MainActivity.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(8)));
        t.setClickable(true);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    /** The car can't always tell afterwards which kind of charger it was, and the kinds cost very
     *  different money. A question, not a flip, so a stray touch changes nothing. Free (#94): own
     *  solar or a charger nobody paid for; the amount box then asks for the grid part, if any. */
    void kindDialog(final Trips.Charge c) {
        final int[] kind = {kind(a, c)};
        final android.content.SharedPreferences p = prefs(a);
        Sheet sh = new Sheet(a, Words.t("batt_charge_title"));
        sh.text(Words.f(c.measured() ? "batt_charge_body" : "batt_charge_body_about",
                Trips.day(c.to, System.currentTimeMillis(), cal), c.socFrom, c.socTo, Trips.km(c.kwh())));
        // Which kind: three pills, the chosen one lit. Starts on what the car showed.
        LinearLayout kinds = new LinearLayout(a);
        final TextView[] b = {
                a.text(Words.t("batt_ac"), 19, MainActivity.TEXT, true),
                a.text(Words.t("batt_dc"), 19, MainActivity.TEXT, true),
                a.text(Words.t("batt_free"), 19, MainActivity.TEXT, true)};
        float paid = p.getFloat("chg_paid_" + c.from, Float.NaN);
        final TextView[] label = new TextView[1];
        final android.widget.EditText[] field = new android.widget.EditText[1];
        final Runnable paint = () -> {
            for (int i = 0; i < 3; i++) MainActivity.paintPick(b[i], kind[0] == i);
            boolean free = kind[0] == ChargeSums.FREE;
            if (label[0] != null) label[0].setText(Words.t(free ? "batt_paid_label_free" : "batt_paid_label"));
            if (field[0] != null) field[0].setHint(Words.t(free ? "batt_paid_hint_free" : "batt_paid_hint"));
        };
        for (int i = 0; i < 3; i++) {
            final int which = i;
            b[i].setGravity(Gravity.CENTER);
            b[i].setClickable(true);
            b[i].setMaxLines(2);   // "Szybka ładowarka DC" takes two lines in a third of the upright box
            b[i].setTextSize(18);
            b[i].setPadding(a.dp(8), 0, a.dp(8), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(60), 1f);
            if (i > 0) lp.leftMargin = a.dp(12);
            kinds.addView(b[i], lp);
            b[i].setOnClickListener(v -> {
                kind[0] = which;
                paint.run();
            });
        }
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2);
        kp.topMargin = a.dp(16);
        sh.body().addView(kinds, kp);
        sh.note(Words.t("batt_kind_note"));
        sh.note(Words.t("batt_free_note"));
        final android.widget.EditText eP = field(sh.body(), Words.t("batt_paid_label"),
                Words.t("batt_paid_hint"), Float.isNaN(paid) ? "" : String.format(java.util.Locale.US, "%.2f", paid), true);
        field[0] = eP;
        int at = sh.body().indexOfChild(eP);
        if (at > 0 && sh.body().getChildAt(at - 1) instanceof TextView) label[0] = (TextView) sh.body().getChildAt(at - 1);
        paint.run();
        sh.button(Words.t("btn_cancel"), false, null).button(Words.t("btn_save"), true, () -> {
            setKind(a, c, kind[0]);
            android.content.SharedPreferences.Editor e = p.edit();
            float v = toInt(eP, 100) / 100f;
            if (v > 0) e.putFloat("chg_paid_" + c.from, v);
            else e.remove("chg_paid_" + c.from);
            e.apply();
            shownVersion = -1;
            render();
        }).show();
    }

    /** The newest charge nobody has said anything about (#94): the row, then three buttons right
     *  under it, so it's one tap. What the car showed (AC or DC) with its price, Free, or Other,
     *  which opens the charge's box for the rest (the other kind, a typed amount). */
    private View askRow(View row, final Trips.Charge c, int acCents, int dcCents) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(row);
        TextView q = a.text(Words.t("batt_how_paid"), 16, MainActivity.SUB, false);
        q.setPadding(a.dp(20), 0, a.dp(20), a.dp(8));
        box.addView(q);
        LinearLayout chips = new LinearLayout(a);
        chips.setPadding(a.dp(20), 0, a.dp(20), a.dp(12));
        final int shown = kind(a, c);
        int cents = shown == ChargeSums.DC ? dcCents : acCents;
        String first = (shown == ChargeSums.DC ? "DC" : "AC") + (cents > 0 ? " " + Words.f("money_cents", cents) : "");
        TextView[] t = {
                chip(first, () -> answer(c, shown)),
                chip(Words.t("batt_free"), () -> answer(c, ChargeSums.FREE)),
                chip(Words.t("batt_other"), () -> kindDialog(c))};
        // the sun sits right before the word (a drawable on the side would go to the button's edge)
        android.text.SpannableString sp = new android.text.SpannableString("*  " + Words.t("batt_free"));
        sp.setSpan(new android.text.style.ImageSpan(BatteryViews.sun(MainActivity.TEXT, a.dp(19)),
                android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM), 0, 1, 0);
        t[1].setText(sp);
        t[1].setContentDescription(Words.t("batt_free"));
        for (int i = 0; i < t.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(52), 1f);
            if (i > 0) lp.leftMargin = a.dp(10);
            chips.addView(t[i], lp);
        }
        box.addView(chips);
        return box;
    }

    private TextView chip(String s, Runnable r) {
        TextView t = a.text(s, 17, MainActivity.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(a.dp(8), 0, a.dp(8), 0);
        t.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(12)));
        t.setClickable(true);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    /** One of the one-tap buttons: saved, and the buttons go. */
    private void answer(Trips.Charge c, int kind) {
        setKind(a, c, kind);
        shownVersion = -1;
        render();
    }

    /** What the owner typed for this one charge, else NaN. */
    static float paid(android.content.Context c, Trips.Charge ch) {
        return prefs(c).getFloat("chg_paid_" + ch.from, Float.NaN);
    }

    /** Plugged in, not moving, and power is going into the battery. */
    static boolean chargingNow(Trips.Reading r) {
        return NagService.plugged && r != null && !r.moving() && r.soc >= 0
                && !Float.isNaN(NagService.chargeKw) && NagService.chargeKw > 0.2f;
    }

    private int lastEnd = -1, lastEndVersion = -1;

    /** Battery % this charge started from = at the end of the last trip, or -1 when not known.
     *  The trips are only read again when one was added: the menu asks every second. */
    int chargeFrom(int soc) {
        int v = NagService.tripsVersion;
        if (lastEndVersion != v) {
            List<Trips.Trip> l = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
            lastEnd = l.isEmpty() ? -1 : l.get(l.size() - 1).socEnd;
            lastEndVersion = v;
        }
        return lastEnd >= 0 && lastEnd <= soc ? lastEnd : -1;
    }

    /** Called about once a second while one of the two tabs is on screen. */
    void render() {
        long now = System.currentTimeMillis();
        Trips.Reading r = NagService.live;
        boolean moving = r != null && r.moving();
        Trips.Trip cur = NagService.tripNow;
        int curSoc = cur == null || (cur.km < Trips.MIN_KM && NagService.plugged) ? -1 : cur.socStart;
        if (done == null || shownVersion != NagService.tripsVersion || shownPlugged != NagService.plugged
                || shownTest != NagService.testVersion
                || shownCurSoc != curSoc) {
            rebuild(now);
        }
        showHealth(NagService.testRun(a));   // cheap, and the battery % in its steps moves
        // The charge history shows while driving too (#53, pama84; owner 21 Dec: fine while
        // driving). It's only rebuilt when something changes, never on the second.
        rightParked.setVisibility(View.VISIBLE);
        rightNote.setVisibility(View.GONE);

        String life = r == null ? "" : Trips.sinceNewLine(r.odo, r.life, r.life100);
        boolean lifeOk = !life.isEmpty();
        if (!life.equals(lifeShown)) {
            lifeShown = life;
            for (TextView l : lifeLines) {
                l.setText(life);
                l.setVisibility(lifeOk ? View.VISIBLE : View.GONE);
            }
        }

        boolean plugged = NagService.plugged && !moving;
        boolean charging = chargingNow(r);
        chargingRow.setVisibility(charging ? View.VISIBLE : View.GONE);
        int soc = r == null ? -1 : r.soc;
        livePct.setText(soc < 0 ? "–" : soc + "%");
        // The car's range, and under it the same battery at your own recent driving (PR #16).
        // Two lines: side by side doesn't fit under the battery % at 500+ km.
        int realKm = NagService.realRangeKm(a);
        String range = r != null && r.range >= 0 ? Words.f("batt_range", r.range) : "";
        if (realKm >= 0) range += (range.isEmpty() ? "" : "\n") + Words.f("batt_range_real", realKm);
        if (!charging) {
            rightLabel.setText(Words.t("batt_battery_label"));
            rightSum.setText(plugged ? Words.t(soc >= 100 || NagService.chargeDone ? "batt_charge_complete" : "batt_plugged_not_charging")
                    : NagService.testRun(a).running() ? Words.t("batt_test_running_see") : "");
            pctSub.setText(range);
            liveBar.setLow(soc >= 0 && soc <= LOW_PCT);
            liveBar.set(-1, Math.max(0, soc), false);
            // Since the last charge, the drive in progress included (issue #28: it used to wait
            // for the next car start before it counted a drive).
            float[] sc = Trips.sinceCharge(done, currentTrip(), r);
            float sinceKmV = sc[0], sinceKwhV = sc[1];
            boolean since = !Float.isNaN(sinceKmV);
            sinceRow.setVisibility(since ? View.VISIBLE : View.GONE);
            if (since) {
                sinceKm.setText(Trips.km(sinceKmV));
                sinceKwh.setText(Trips.km(sinceKwhV));
                sinceKwhBox.setVisibility(sinceKwhV > 0 ? View.VISIBLE : View.GONE);
                sinceRow.setContentDescription(sinceKwhV > 0 ? Words.f("batt_since_spoken_kwh", Trips.km(sinceKmV), Trips.km(sinceKwhV))
                        : Words.f("batt_since_spoken", Trips.km(sinceKmV)));
            }
            // When the battery last got to 100% (the Blade battery wants that now and then).
            String full = Trips.fullLine(Trips.sinceFull(done, currentTrip(), r, now), now, cal);
            liveFoot.setText(full);
            liveFoot.setVisibility(full.isEmpty() ? View.GONE : View.VISIBLE);
            return;
        }
        sinceRow.setVisibility(View.GONE);
        // Where this charge started: the battery at the end of the last trip.
        Trips.Trip last = done.isEmpty() ? null : done.get(done.size() - 1);
        int from = chargeFrom(soc);
        float added = last != null && !Float.isNaN(last.batEnd) && !Float.isNaN(r.bat) ? r.bat - last.batEnd
                : Float.NaN;
        rightLabel.setText(Words.t("batt_charging_label"));
        rightSum.setText("");
        pctSub.setText(range);
        liveKw.setText(Trips.one(NagService.chargeKw));
        liveBar.setLow(false);
        liveBar.set(from, soc, true);
        int rest = NagService.chargeRestMin;
        timeBox.setVisibility(rest > 0 ? View.VISIBLE : View.GONE);
        if (rest > 0) {
            // How long, and when that is: one place for both, so the line underneath stays short.
            liveTime.setText(Trips.duration(rest));
            timeSub.setText(Words.f("batt_to_full_at", Trips.clock(now + rest * 60_000L, cal)));
        }
        StringBuilder foot = new StringBuilder();
        if (rest == 0) foot.append(Words.t("batt_nearly_full"));
        String sep = "  ·  ";
        if (!Float.isNaN(added) && added >= 0.1f) {
            foot.append(foot.length() > 0 ? sep : "").append(Words.f("batt_kwh_added", Trips.one(added)));
        } else if (from >= 0 && soc > from) {
            foot.append(foot.length() > 0 ? sep : "").append(Words.f("batt_pct_added", soc - from));
        }
        // Range this charge has added: the car's own range figure, shared out by battery %.
        if (from >= 0 && soc > from && r.range > 0) {
            foot.append(sep).append(Words.f("batt_km_added", Math.round(r.range * (soc - from) / (float) soc)));
        }
        liveFoot.setText(foot);
        liveFoot.setVisibility(View.VISIBLE);
    }
}
