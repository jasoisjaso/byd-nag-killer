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
    /** This month on the Charging tab: kWh, how many charges, what they cost. */
    private TextView monthKwh, monthCount, monthCountSub, monthCost;
    private View monthStats, monthCostBox;
    /** Parked: km and kWh since the last charge (NaN = nothing to show). */
    private TextView sinceKm, sinceKwh;
    private View sinceRow, sinceKwhBox;
    private float sinceKmV = Float.NaN, sinceKwhV;
    private String lifeShown = "";
    private String packText = "";
    private boolean packWarn;
    static final String KEY_PACK = "pack_choice";   // 0 = work it out, 1 = 82.56, 2 = 91.3

    /** Sets Trips.PACK_KWH from the owner's pick, or from the battery test when left to the app. */
    private void applyPack() {
        Trips.TestRun done = NagService.testRun(a);
        float full = done.state == Trips.TestRun.DONE ? done.fullKwh : Float.NaN;
        int pick = prefs(a).getInt(KEY_PACK, 0);
        // The car's own odometer, or until the first reading after a start, where the test was done
        float odo = NagService.live != null && !Float.isNaN(NagService.live.odo) ? NagService.live.odo : done.lowOdo;
        float guess = prefs(a).getBoolean(Trips.KEY_SEEN_BIG, false) ? Trips.PACK_BIG : Trips.guessPack(full, odo);
        packWarn = false;
        if (pick == 0) {
            Trips.PACK_KWH = Float.isNaN(guess) ? Trips.PACK_STD : guess;
            packText = "Battery: " + Trips.one(Trips.PACK_KWH) + " kWh new, "
                    + (Float.isNaN(full) ? "assumed until the battery test"
                    : Float.isNaN(guess) ? "assumed, the test can't tell on a car this age: please check"
                    : "worked out from the battery test");
            packWarn = !Float.isNaN(full) && Float.isNaN(guess);
            Trips.PACK_NOTE = Float.isNaN(guess) ? "The app assumed this size; the owner has not confirmed it."
                    : "The app worked this out from the battery test; the owner has not confirmed it.";
        } else {
            Trips.PACK_KWH = pick == 2 ? Trips.PACK_BIG : Trips.PACK_STD;
            packWarn = !Float.isNaN(guess) && guess != Trips.PACK_KWH;
            packText = "Battery: " + Trips.one(Trips.PACK_KWH) + " kWh new, your pick"
                    + (packWarn ? ", but the car looks like the " + Trips.one(guess) + " kWh one" : "");
            Trips.PACK_NOTE = "The owner chose this size." + (packWarn ? " The battery test points to the "
                    + Trips.one(guess) + " kWh battery instead, so treat the percentages with caution."
                    : Float.isNaN(guess) ? " The battery test can neither confirm nor rule it out."
                    : " The battery test agrees with it.");
        }
    }

    private void packDialog() {
        final android.content.SharedPreferences p = prefs(a);
        final int[] pick = {p.getInt(KEY_PACK, 0)};
        Sheet sh = new Sheet(a, "Which battery?");
        sh.text("Battery health is measured against what the battery held new, and the Sealion 7 comes with two sizes. "
                + "The car doesn't say which it has.");
        final String[] names = {"Work it out for me", "82.6 kWh", "91.3 kWh"};
        final String[] subs = {"From your battery test, or a very fast charge. Best choice on most cars.",
                "Every Australian and NZ car. Comfort and Design in the UK and Europe.",
                "Excellence AWD in the UK and Europe."};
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
        sh.button("Cancel", false, null).button("Save", true, () -> {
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
        c.addView(val);
        c.addView(sub);
        return c;
    }

    /** Charging tab, left: the battery itself. No box around it: it is the page. */
    private View buildNow() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, a.dp(8), a.dp(8));

        LinearLayout hd = new LinearLayout(a);
        hd.setGravity(Gravity.CENTER_VERTICAL);
        rightLabel = a.eyebrow("BATTERY");
        hd.addView(rightLabel);
        rightSum = a.text("", 17, MainActivity.SUB, false);
        rightSum.setPadding(a.dp(16), 0, 0, 0);
        hd.addView(rightSum);
        col.addView(hd);


        LinearLayout nums = new LinearLayout(a);
        nums.setGravity(Gravity.BOTTOM);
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
        timeSub = a.text("to full", 16, MainActivity.SUB, false);
        timeBox = stat(liveTime, timeSub);
        LinearLayout.LayoutParams tb = new LinearLayout.LayoutParams(-2, -2);
        tb.rightMargin = a.dp(56);
        two.addView(timeBox, tb);
        liveKw = thin("", 44, MainActivity.ACCENT_TEXT);
        kwBox = stat(liveKw, a.text("kW going in", 16, MainActivity.SUB, false));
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
        since.addView(stat(sinceKm, a.text("km since the last charge", 16, MainActivity.SUB, false)), skp);
        sinceKwh = thin("", 44, MainActivity.TEXT);
        sinceKwhBox = stat(sinceKwh, a.text("kWh used", 16, MainActivity.SUB, false));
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

        // This month: what went in, how many times, what it cost. Three figures, read at a glance.
        LinearLayout pr = new LinearLayout(a);
        pr.setOrientation(LinearLayout.VERTICAL);
        pr.setPadding(a.dp(28), a.dp(14), a.dp(28), a.dp(4));
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(a.eyebrow("THIS MONTH"));
        priceText = a.text("", 16, MainActivity.SUB, false);
        priceText.setGravity(Gravity.END);
        LinearLayout.LayoutParams ptp = new LinearLayout.LayoutParams(0, -2, 1f);
        ptp.leftMargin = a.dp(16);
        ptp.rightMargin = a.dp(16);
        top.addView(priceText, ptp);
        TextView costs = pill("Prices", this::pricesDialog);
        costs.setTextSize(18);
        costs.setPadding(a.dp(24), 0, a.dp(24), 0);
        top.addView(costs, new LinearLayout.LayoutParams(-2, a.dp(56)));
        pr.addView(top);
        LinearLayout ms = new LinearLayout(a);
        monthKwh = thin("–", 36, MainActivity.TEXT);
        ms.addView(stat(monthKwh, a.text("kWh charged", 16, MainActivity.SUB, false)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        monthCount = thin("–", 36, MainActivity.TEXT);
        monthCountSub = a.text("charges", 16, MainActivity.SUB, false);
        ms.addView(stat(monthCount, monthCountSub), new LinearLayout.LayoutParams(0, -2, 1f));
        monthCost = thin("", 36, MainActivity.TEXT);
        monthCostBox = stat(monthCost, a.text("estimated cost", 16, MainActivity.SUB, false));
        ms.addView(monthCostBox, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams msp = new LinearLayout.LayoutParams(-1, -2);
        msp.topMargin = a.dp(2);
        pr.addView(ms, msp);
        monthStats = ms;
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

        rightNote = a.text("Charging history shows when you're parked.", 24, MainActivity.SUB, false);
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
    /** The finished test as it would be shared. Rebuilt with the page, not every second. */
    private Share.Result shareResult;
    private View hDot;
    private BatteryViews.Scale scale;
    private View tested, untested;
    private TextView uHead, uSub, uBtn, uHint;
    private final TextView[] stepNum = new TextView[3], stepTitle = new TextView[3], stepSub = new TextView[3];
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
        col.addView(a.eyebrow("BATTERY HEALTH"));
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

        if (!a.portrait) col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
        LinearLayout foot = new LinearLayout(a);
        foot.addView(a.btn("Battery report", this::report), new LinearLayout.LayoutParams(0, a.dp(54), 1f));
        testBtn = a.btn("Test again", this::testDialog);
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
        figs.addView(stat(figNow, a.text("kWh a full battery holds now", 16, MainActivity.SUB, false)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        figNew = thin("", 34, MainActivity.TEXT);
        LinearLayout nb = stat(figNew, a.text("kWh when new  \u203A", 16, MainActivity.SUB, false));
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
        TextView life = lifeLine(0);
        life.setPadding(0, 0, 0, a.dp(20));
        col.addView(life);
        return col;
    }

    /** Not tested yet (or a test is running): the three steps, and where it is up to. */
    private View healthSteps() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(a.eyebrow("BATTERY HEALTH"));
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
        }
        LinearLayout foot = new LinearLayout(a);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        uBtn = a.btn("Start test", this::testDialog);
        foot.addView(uBtn, new LinearLayout.LayoutParams(-2, a.dp(54)));
        uHint = a.text("", 16, MainActivity.SUB, false);
        uHint.setPadding(a.dp(16), 0, a.dp(16), 0);
        foot.addView(uHint, new LinearLayout.LayoutParams(0, -2, 1f));
        foot.addView(a.btn("Battery report", this::report), new LinearLayout.LayoutParams(-2, a.dp(54)));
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
            int shown = Trips.pctOfNew(run.fullKwh);
            hPct.setText(String.valueOf(shown));
            hVerdict.setText(Trips.verdict(pct));
            hVerdict.setTextColor(pct < Trips.WARRANTY_PCT ? MainActivity.ACCENT_TEXT : MainActivity.TEXT);
            ((android.graphics.drawable.GradientDrawable) hDot.getBackground()).setColor(
                    pct >= Trips.HEALTHY_PCT ? GREEN : pct >= Trips.WARRANTY_PCT ? MainActivity.SUB : MainActivity.ACCENT);
            hTested.setText("Tested " + Trips.dateLong(run.endWall, cal)
                    + (Float.isNaN(run.lowOdo) ? "" : String.format(java.util.Locale.US, " at %,.0f km", run.lowOdo)));
            scale.set(pct, shown);
            figNow.setText(Trips.one(run.fullKwh));
            figNew.setText(Trips.one(Trips.PACK_KWH));
            float chg = testCharger(run.endWall);
            chgLink.setText(Float.isNaN(chg) ? "Add what the charger showed, as an outside check  \u203A"
                    : "The charger gave " + Trips.one(chg) + " kWh, so " + Math.round(run.kwhIn() / chg * 100f)
                    + "% reached the battery  \u203A");
            packLine.setText(packText + "  \u203A");
            packLine.setVisibility(packWarn ? View.VISIBLE : View.GONE);
            showSharing(run);
            return;
        }
        String low = Trips.TEST_FROM_PCT + "%";
        boolean running = run.running(), ready = Trips.TestRun.canStart(NagService.live);
        int at = running ? 2 : ready ? 1 : 0;
        uHead.setText(running ? "Test running" : run.state == Trips.TestRun.FAILED ? "Test stopped" : "Not tested yet");
        uSub.setText(run.state == Trips.TestRun.FAILED ? run.reason
                : "BYD asks for this calibration charge every 3 to 6 months. It also measures what the battery really holds.");
        uSub.setTextColor(run.state == Trips.TestRun.FAILED ? MainActivity.ACCENT_TEXT : MainActivity.SUB);
        step(0, at, "Run the battery down to " + low, at > 0 ? (running ? "Started at " + run.lowSoc + "%." : "It's at "
                + soc + "%: low enough.") : soc >= 0 ? "It's at " + soc + "% now. Just drive as normal." : "Just drive as normal.");
        uBar.setVisibility(at == 0 && soc >= 0 ? View.VISIBLE : View.GONE);
        if (soc >= 0) uBar.set(-1, Math.round((100 - soc) * 100f / (100 - Trips.TEST_FROM_PCT)), false);
        // Below 10% the car stops keeping its 12V battery charged while parked; left like that too
        // long it won't wake (sealion7.wordpress.com FAQ). The test takes people there, so say it.
        step(1, at, "Tap Start test, then plug in at home", "A home (AC) charger, not a fast charger. The car can be off. "
                + "Plug in the same day: under 10% the car stops charging its small 12V battery while parked.");
        step(2, at, "Leave it until 100%", !running ? "About 11 to 13 hours on a 7 kW wallbox. Don't drive it in between."
                : NagService.plugged ? "Charging" + (soc >= 0 ? ", " + soc + "%" : "") + ". Leave it until 100%."
                : run.lastSoc > run.lowSoc + 1 ? "Part way: " + run.lastSoc + "%. Plug back in and leave it until 100%. Don't drive."
                : "Plug into an AC charger now and charge to 100%. Don't drive until it's full.");
        uBtn.setText(running ? "Test running" : "Start test");
        uBtn.setEnabled(running || ready);
        uBtn.setTextColor(running || ready ? (ready && !running ? MainActivity.BG : MainActivity.TEXT) : MainActivity.SUB);
        uBtn.setBackground(MainActivity.round(ready && !running ? MainActivity.TEXT : MainActivity.RAISED, a.dp(8)));
        uHint.setText(running || ready ? "" : "Ready at " + low + " or less");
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
            shareLine.setText("This result isn't shared.");
            shareMore.setText("What would be shared");
            shareStop.setText("Share it");
        } else if (sent) {
            shareLine.setText("Shared without your name or VIN.");
            shareMore.setText("What's shared");
            shareStop.setText("Stop sharing");
        } else {
            // On screen now: the minute to say no starts (once per test).
            ShareClient.noticeShown(a, r, Trips.PACK_KWH);
            int left = ShareClient.secondsLeft(a, r);
            shareLine.setText("Shared without your name or VIN, to build a battery baseline for all owners."
                    + (left > 0 ? " Goes in " + left + " s." : left == 0 ? " Going when the car is online." : ""));
            shareMore.setText("See what's shared");
            shareStop.setText("Don't share");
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
        Sheet sh = new Sheet(a, ShareClient.on(a) ? "What's shared" : "What would be shared");
        sh.note("One battery test result, so owners can see how their battery compares. Never your VIN, "
                + "where the car is, your trips or your name.");
        for (String[] row : Share.shown(r, cal)) {
            LinearLayout line = new LinearLayout(a);
            line.addView(a.text(row[0], 17, MainActivity.SUB, false), new LinearLayout.LayoutParams(a.dp(210), -2));
            line.addView(a.text(row[1], 17, MainActivity.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = a.dp(7);
            sh.body().addView(line, lp);
        }
        final boolean on = ShareClient.on(a);
        sh.button(on ? (ShareClient.sent(a, r) ? "Stop sharing" : "Don't share") : "Share it", false, () -> setSharing(!on))
                .button("Close", true, null).show();
    }

    /** The one green in the app: the dot beside a "Healthy" verdict. */
    private static final int GREEN = 0xFF05D77C;


    private View chargeRow(Trips.Charge c, long now) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(20), a.dp(6), a.dp(20), a.dp(6));
        r.setMinimumHeight(a.dp(72));

        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        String day = Trips.day(c.to, now, cal);
        final boolean dc = isDc(a, c);
        LinearLayout l1 = new LinearLayout(a);
        l1.setGravity(Gravity.BOTTOM);
        l1.addView(a.text(day, 22, MainActivity.TEXT, true));
        TextView kind = a.text(dc ? "DC fast charger" : "AC charger", 16, MainActivity.SUB, true);
        kind.setPadding(a.dp(12), 0, 0, a.dp(2));
        l1.addView(kind);
        l.addView(l1);
        // The app wasn't watching: all it knows is the window the charge happened in.
        String fromDay = Trips.day(c.from, now, cal);
        TextView s = a.text((fromDay.equals(day) ? "" : fromDay + " ") + Trips.clock(c.from, cal) + " – "
                        + Trips.clock(c.seenUntil > c.from ? c.seenUntil : c.to, cal),
                17, MainActivity.SUB, false);
        s.setSingleLine(true);
        s.setPadding(0, a.dp(4), 0, 0);
        l.addView(s);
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

        String kwh = (c.measured() ? "+" : "about ") + Trips.km(c.kwh()) + " kWh";
        LinearLayout kc = new LinearLayout(a);
        kc.setOrientation(LinearLayout.VERTICAL);
        kc.setMinimumWidth(a.dp(120));
        TextView k = a.text(kwh, 20, MainActivity.TEXT, true);
        k.setGravity(Gravity.END);
        kc.addView(k, new LinearLayout.LayoutParams(-1, -2));
        float cost = cost(a, c);
        if (!Float.isNaN(cost)) {
            boolean exact = !Float.isNaN(paid(a, c));
            TextView ct = a.text(Trips.dollars(cost) + (exact ? " paid" : ""), 17, exact ? MainActivity.TEXT : MainActivity.SUB, false);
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
        r.setContentDescription(day + ", charged from " + c.socFrom + " to " + c.socTo + " percent, "
                + (c.measured() ? "" : "about ") + Trips.km(c.kwh()) + " kilowatt hours");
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

        // This month, the price, and kWh per month
        float[] m = Trips.months(charges, now, cal, 6);
        String[] ml = Trips.monthLabels(now, cal, 6);
        months.set(m, ml, "Kilowatt hours charged per month:");
        int inMonth = 0;
        float spent = 0;
        boolean anyCost = false;
        cal.setTimeInMillis(now);
        int ym = cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH);
        for (Trips.Charge c : charges) {
            cal.setTimeInMillis(c.to);
            if (cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH) != ym) continue;
            inMonth++;
            float cs = cost(a, c);
            if (!Float.isNaN(cs)) {
                spent += cs;
                anyCost = true;
            }
        }
        monthKwh.setText(inMonth == 0 ? "0" : Trips.km(m[5]));
        monthCount.setText(String.valueOf(inMonth));
        monthCountSub.setText(inMonth == 1 ? "charge" : "charges");
        monthCost.setText(Trips.dollars(spent));
        monthCostBox.setVisibility(anyCost ? View.VISIBLE : View.INVISIBLE);
        monthStats.setContentDescription("This month: " + (inMonth == 0 ? "no charges yet"
                : Trips.km(m[5]) + " kilowatt hours charged in " + inMonth + (inMonth == 1 ? " charge" : " charges")
                + (anyCost ? ", about " + Trips.dollars(spent) : "")));
        android.content.SharedPreferences pp = prefs(a);
        int ac = pp.getInt(KEY_PRICE, 0), dcp = pp.getInt(KEY_PRICE_DC, 0);
        priceText.setText(ac + dcp == 0 ? "Set what you pay to see costs"
                : (ac > 0 ? "AC " + ac + "c" : "") + (ac > 0 && dcp > 0 ? "  ·  " : "") + (dcp > 0 ? "DC fast " + dcp + "c" : "")
                + " per kWh");

        // Since the last charge, for the battery card when nothing is plugged in
        Trips.Charge lastC = charges.isEmpty() ? null : charges.get(charges.size() - 1);
        float km = 0, kwh = 0;
        for (Trips.Trip t : done) {
            if (lastC != null && t.start < lastC.to) continue;
            km += t.km;
            if (!Float.isNaN(t.kwh)) kwh += t.kwh;
        }
        sinceKmV = lastC == null || km < 0.1f ? Float.NaN : km;
        sinceKwhV = kwh;

        // List, newest first
        list.removeAllViews();
        list.addView(priceRow);
        list.addView(monthBox);
        if (charges.isEmpty()) {
            TextView e = a.text("No charges seen yet. A charge shows up after the first drive that follows it.",
                    20, MainActivity.SUB, false);
            e.setPadding(a.dp(28), a.dp(20), a.dp(28), a.dp(28));
            list.addView(e);
        }
        int n = 0;
        for (int i = charges.size() - 1; i >= 0; i--) {
            list.addView(chargeRow(charges.get(i), now));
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
                    ver, System.currentTimeMillis(), cal);
        } catch (Exception e) {
            new Sheet(a, "Battery report").text("Couldn't write the report: " + e.getMessage())
                    .button("Done", true, null).show();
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
        Sheet sh = new Sheet(a, "Battery report");
        if (err != null) {
            sh.text("Couldn't write the report: " + err);
        } else {
            sh.text(test.state == Trips.TestRun.DONE ? "Battery tested at " + Trips.pctOfNew(test.fullKwh)
                    + "% of new on " + Trips.dateLong(test.endWall, cal) + "."
                    : "No battery test yet, so it only has your charging and trips. "
                    + "For a report worth showing a buyer, run the battery test first.");
            if (server != null) {
                sh.text("On a phone on the same Wi-Fi as the car, open:").big("http://" + ips.get(0) + ":" + ReportServer.PORT);
                if (ips.size() > 1) {
                    sh.text("Or join the car's own hotspot and open:").big("http://" + ips.get(1) + ":" + ReportServer.PORT);
                }
                sh.note("Keep this open while you do. From there you can save, print or send it. It has your VIN on it, "
                        + "and anyone on the same Wi-Fi can open it while this box is open. Press Done and it stops.");
            } else {
                sh.text("The car isn't on Wi-Fi, so it can't hand it to your phone right now. Connect the car to your "
                        + "phone's hotspot or home Wi-Fi and press Battery report again.").note("Saved on the car as " + f.getPath());
            }
        }
        reportSheet = sh;
        sh.button("Done", true, null).onDismiss(() -> {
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

    static android.content.SharedPreferences prefs(android.content.Context c) {
        return c.getSharedPreferences(NagService.PREFS, android.content.Context.MODE_PRIVATE);
    }

    /** Fast (DC) or not: what the owner said for this charge if they said, else what the car
     *  showed (more than AC can do, seen live or worked out from the time it had). */
    static boolean isDc(android.content.Context c, Trips.Charge ch) {
        android.content.SharedPreferences p = prefs(c);
        String k = "chg_dc_" + ch.from;   // keyed on when the charge began: that never moves
        if (p.contains(k)) return p.getBoolean(k, false);
        long seen = p.getLong(NagService.KEY_DC_SEEN, 0);
        return ch.mustBeDc() || (seen >= ch.from && seen <= ch.until());
    }

    /** Dollars for this charge, NaN if the price for its kind isn't set. */
    static float cost(android.content.Context c, Trips.Charge ch) {
        android.content.SharedPreferences p = prefs(c);
        float paid = p.getFloat("chg_paid_" + ch.from, Float.NaN);
        if (!Float.isNaN(paid)) return paid;   // what it really cost beats any sum
        return Trips.chargeCost(ch, isDc(c, ch), p.getInt(KEY_PRICE, 0), p.getInt(KEY_PRICE_DC, 0), acLoss(c));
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
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(22);
        e.setTextColor(MainActivity.TEXT);
        e.setHintTextColor(MainActivity.SUB);
        e.setSingleLine(true);
        into.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private static int toInt(android.widget.EditText e, float times) {
        try {
            return Math.max(0, Math.round(Float.parseFloat(e.getText().toString().trim().replace(',', '.')) * times));
        } catch (NumberFormatException x) {
            return 0;   // empty = not set
        }
    }

    private void pricesDialog() {
        final android.content.SharedPreferences p = prefs(a);
        Sheet sh = new Sheet(a, "Your prices");
        LinearLayout box = sh.body();
        int ac = p.getInt(KEY_PRICE, 0), dc = p.getInt(KEY_PRICE_DC, 0), pet = p.getInt(KEY_PETROL, 0),
                l100 = p.getInt(KEY_L100, 0);
        final android.widget.EditText eAc = field(box, "AC charging (home, wallbox, power point): cents per kWh",
                "your power bill rate, e.g. 28", ac > 0 ? String.valueOf(ac) : "", false);
        final android.widget.EditText eDc = field(box, "DC fast chargers: cents per kWh", "what the fast charger shows, e.g. 65",
                dc > 0 ? String.valueOf(dc) : "", false);
        final android.widget.EditText ePet = field(box, "Petrol: cents per litre", "what you'd pay at the pump, e.g. 210",
                pet > 0 ? String.valueOf(pet) : "", false);
        final android.widget.EditText eL = field(box, "Fuel a petrol car would use: litres per 100 km (not engine size)",
                "a medium SUV uses about 7.4, a hybrid about 4.5", l100 > 0 ? Trips.one(l100 / 10f) : "", true);
        sh.note("Leave one empty and its figures don't show. The real bill runs a little higher (charging losses).");
        sh.button("Cancel", false, null).button("Save", true, () -> {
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
                "Plug into an AC charger, 7 kW (32 amp) if you can. Not a fast charger. A power point works but "
                        + "takes about a day and a half.",
                "Let it charge to 100% without stopping. The car can be off. Don't drive it until it's full.",
                "Start the car. The result is here, and on the battery report."};
        final boolean ready = Trips.TestRun.canStart(NagService.live);
        int socNow = NagService.live == null ? -1 : NagService.live.soc;
        if (run.running()) {
            new Sheet(a, "Battery test is running")
                    .text("Started " + Trips.dateLong(run.startWall, cal) + " at " + Trips.clock(run.startWall, cal)
                            + " from " + run.lowSoc + "%. The app is following it, and the Health tab says where it is up to.")
                    .steps(steps)
                    .button("Stop the test", false, () -> {
                        run.stop();
                        saveTest();
                    }).button("Keep going", true, null).show();
        } else if (run.state == Trips.TestRun.DONE) {
            Sheet sh = new Sheet(a, "Battery test result")
                    .text(Trips.dateLong(run.endWall, cal) + ": from " + run.lowSoc + "% to 100% the battery took "
                            + Trips.one(run.kwhIn()) + " kWh. A full battery is " + Trips.one(run.fullKwh) + " kWh, "
                            + Trips.pctOfNew(run.fullKwh) + "% of new.")
                    .note("If the charger showed how many kWh it delivered, type it in. The battery should have taken "
                            + "80 to 95% of it, and that goes on the report as an outside check.");
            float ch = testCharger(run.endWall);
            final android.widget.EditText eK = field(sh.body(), "kWh the charger showed", "e.g. 86.4",
                    Float.isNaN(ch) ? "" : Trips.one(ch), true);
            if (ready) sh.button("Run a new test", false, () -> startTest(run));
            sh.button("Save", true, () -> {
                float v = toInt(eK, 10) / 10f;
                android.content.SharedPreferences.Editor e = prefs(a).edit();
                if (v > 0) e.putFloat(KEY_TEST_KWH + run.endWall, v);
                else e.remove(KEY_TEST_KWH + run.endWall);
                e.apply();
                shownVersion = -1;
                render();
            }).show();
        } else {
            Sheet sh = new Sheet(a, "Battery test");
            if (run.state == Trips.TestRun.FAILED) sh.text("The last test stopped: " + run.reason);
            sh.text("The proper way to measure the battery: one uninterrupted charge from nearly empty to full. It "
                    + "gives the figure that goes on the battery report, the one to show a buyer.");
            sh.note("The figure comes from the car's own battery computer, read over one full charge, which is when "
                    + "it is most reliable. Afterwards you can type in what the charger "
                    + "delivered, and that goes on the report as an outside check.");
            if (ready) {
                sh.text("The battery is at " + socNow + "%, low enough to start now.").steps(steps)
                        .note("Press Start and the app follows it from here. Nothing is counted unless you start it.")
                        .button("Not now", false, null).button("Start the test", true, () -> startTest(run)).show();
            } else {
                sh.text("It starts from " + Trips.TEST_FROM_PCT + "% or less" + (socNow >= 0 ? ", and the battery is at "
                        + socNow + "%" : "") + ". Come back here when it's that low and the Start button will be here. Then:")
                        .steps(steps).button("OK", true, null).show();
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

    /** The car can't always tell afterwards which kind of charger it was, and the two cost very
     *  different money. A question, not a flip, so a stray touch changes nothing. */
    private void kindDialog(final Trips.Charge c) {
        final boolean[] dc = {isDc(a, c)};
        final android.content.SharedPreferences p = prefs(a);
        Sheet sh = new Sheet(a, "This charge");
        sh.text(Trips.day(c.to, System.currentTimeMillis(), cal) + ", " + c.socFrom + "% → " + c.socTo + "%, "
                + (c.measured() ? "" : "about ") + Trips.km(c.kwh()) + " kWh into the battery");
        // Which kind: two pills, the chosen one lit. Starts on what the car showed.
        LinearLayout kinds = new LinearLayout(a);
        final TextView acB = a.text("AC charger", 19, MainActivity.TEXT, true);
        final TextView dcB = a.text("DC fast charger", 19, MainActivity.TEXT, true);
        final Runnable paint = () -> {
            MainActivity.paintPick(acB, !dc[0]);
            MainActivity.paintPick(dcB, dc[0]);
        };
        for (final TextView b : new TextView[]{acB, dcB}) {
            b.setGravity(Gravity.CENTER);
            b.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(60), 1f);
            if (b == dcB) lp.leftMargin = a.dp(16);
            kinds.addView(b, lp);
        }
        acB.setOnClickListener(v -> {
            dc[0] = false;
            paint.run();
        });
        dcB.setOnClickListener(v -> {
            dc[0] = true;
            paint.run();
        });
        paint.run();
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-1, -2);
        kp.topMargin = a.dp(16);
        sh.body().addView(kinds, kp);
        sh.note("AC: a wallbox, a portable charger or a power point. DC: a public fast charger, the thick cable.");
        float paid = p.getFloat("chg_paid_" + c.from, Float.NaN);
        final android.widget.EditText eP = field(sh.body(), "What this charge cost you, in dollars",
                "leave empty to use your usual price", Float.isNaN(paid) ? "" : String.format(java.util.Locale.US, "%.2f", paid), true);
        sh.button("Cancel", false, null).button("Save", true, () -> {
            android.content.SharedPreferences.Editor e = p.edit().putBoolean("chg_dc_" + c.from, dc[0]);
            float v = toInt(eP, 100) / 100f;
            if (v > 0) e.putFloat("chg_paid_" + c.from, v);
            else e.remove("chg_paid_" + c.from);
            e.apply();
            shownVersion = -1;
            render();
        }).show();
    }

    /** What the owner typed for this one charge, else NaN. */
    static float paid(android.content.Context c, Trips.Charge ch) {
        return prefs(c).getFloat("chg_paid_" + ch.from, Float.NaN);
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
        rightParked.setVisibility(moving ? View.GONE : View.VISIBLE);
        rightNote.setVisibility(moving ? View.VISIBLE : View.GONE);

        boolean lifeOk = r != null && !Float.isNaN(r.odo) && !Float.isNaN(r.life) && r.odo >= 1;
        String life = !lifeOk ? "" : String.format(java.util.Locale.US,
                "Since new: %,.0f km  \u00B7  %,.0f kWh  \u00B7  %.1f kWh/100km", r.odo, r.life, r.life / r.odo * 100f);
        if (!life.equals(lifeShown)) {
            lifeShown = life;
            for (TextView l : lifeLines) {
                l.setText(life);
                l.setVisibility(lifeOk ? View.VISIBLE : View.GONE);
            }
        }

        boolean plugged = NagService.plugged && !moving;
        boolean charging = plugged && r != null && r.soc >= 0 && !Float.isNaN(NagService.chargeKw)
                && NagService.chargeKw > 0.2f;
        chargingRow.setVisibility(charging ? View.VISIBLE : View.GONE);
        int soc = r == null ? -1 : r.soc;
        livePct.setText(soc < 0 ? "–" : soc + "%");
        // The car's range, and under it the same battery at your own recent driving (PR #16).
        // Two lines: side by side doesn't fit under the battery % at 500+ km.
        int realKm = NagService.realRangeKm(a);
        String range = r != null && r.range >= 0 ? r.range + " km range" : "";
        if (realKm >= 0) range += (range.isEmpty() ? "" : "\n") + "~" + realKm + " km real";
        if (!charging) {
            rightLabel.setText("BATTERY");
            rightSum.setText(plugged ? (soc >= 100 || NagService.chargeDone ? "Charge complete" : "Plugged in, not charging")
                    : NagService.testRun(a).running() ? "Battery test running (see Health)" : "");
            pctSub.setText(range);
            liveBar.setLow(soc >= 0 && soc <= LOW_PCT);
            liveBar.set(-1, Math.max(0, soc), false);
            boolean since = !Float.isNaN(sinceKmV);
            sinceRow.setVisibility(since ? View.VISIBLE : View.GONE);
            if (since) {
                sinceKm.setText(Trips.km(sinceKmV));
                sinceKwh.setText(Trips.km(sinceKwhV));
                sinceKwhBox.setVisibility(sinceKwhV > 0 ? View.VISIBLE : View.GONE);
                sinceRow.setContentDescription(Trips.km(sinceKmV) + " kilometres since the last charge"
                        + (sinceKwhV > 0 ? ", " + Trips.km(sinceKwhV) + " kilowatt hours used" : ""));
            }
            liveFoot.setVisibility(View.GONE);
            return;
        }
        sinceRow.setVisibility(View.GONE);
        // Where this charge started: the battery at the end of the last trip.
        Trips.Trip last = done.isEmpty() ? null : done.get(done.size() - 1);
        int from = last != null && last.socEnd >= 0 && last.socEnd <= soc ? last.socEnd : -1;
        float added = last != null && !Float.isNaN(last.batEnd) && !Float.isNaN(r.bat) ? r.bat - last.batEnd
                : Float.NaN;
        rightLabel.setText("CHARGING");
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
            timeSub.setText("to full, about " + Trips.clock(now + rest * 60_000L, cal));
        }
        StringBuilder foot = new StringBuilder();
        if (rest == 0) foot.append("Nearly full");
        String sep = "  ·  ";
        if (!Float.isNaN(added) && added >= 0.1f) {
            foot.append(foot.length() > 0 ? sep : "").append("+").append(Trips.one(added)).append(" kWh added");
        } else if (from >= 0 && soc > from) {
            foot.append(foot.length() > 0 ? sep : "").append("+").append(soc - from).append("% added");
        }
        // Range this charge has added: the car's own range figure, shared out by battery %.
        if (from >= 0 && soc > from && r.range > 0) {
            foot.append(sep).append("about +").append(Math.round(r.range * (soc - from) / (float) soc)).append(" km");
        }
        liveFoot.setText(foot);
        liveFoot.setVisibility(View.VISIBLE);
    }
}
