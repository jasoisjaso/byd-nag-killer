package au.jaso.naglab;

import android.content.Context;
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
 * The Trips tab (layout A in the design brief): left = this trip / last trip in three big
 * numbers, right = this week (bars + total) and the trip list.
 *
 * While the car is moving only the left card is shown (one glance, three numbers); the week and
 * the list come back in P. Everything is drawn from what NagService already read: this screen
 * never talks to the car itself.
 */
final class TripsScreen {
    private final MainActivity a;
    private final View root;
    private TextView heroLabel, heroFoot, kmVal, effVal, timeVal, timeUnit, weekSum, rangeVal, rangeUnit;
    private View rightParked, rightNote;
    private LinearLayout list;
    private WeekBars bars;
    private Toggle recToggle;
    private TextView recWord;
    private int shownVersion = -1;
    private long listBuiltWall;
    private float shownCurKm = -2;
    /** The drive's km the week line was last written for. */
    private float periodKm = -2;
    private List<Trips.Trip> done;
    private final Calendar cal = Calendar.getInstance();

    TripsScreen(MainActivity a) {
        this.a = a;
        root = a.twoPane(buildLeft(), 0.92f, buildRight(), 1.08f);
    }

    View view() {
        return root;
    }

    /** The tab was just opened: the bars grow. */
    void entered(boolean me) {
        if (me) bars.replay();
    }

    /** Something the list shows was changed elsewhere (a price, a charge's kind). */
    void invalidate() {
        shownVersion = -1;
    }

    /** The three big figures: their size, and the least space between two of them. */
    private static final float FIGURE_SP = 76;
    private static final int FIGURE_GAP_DP = 28;

    /**
     * The row of big figures. Each figure gets the width its own number needs and whatever is
     * left over goes between them, so two can never run into each other (in fixed columns a
     * 46.5 km trip read "46.517.8"). When the numbers are too long for the row, all of them
     * shrink together. A figure keeps room for a usual number even while it shows a shorter
     * one, so the row doesn't shuffle sideways each time a number gains a digit.
     */
    private static final class Figures extends LinearLayout {
        private final MainActivity a;
        private final java.util.List<TextView> vals = new java.util.ArrayList<>(), units = new java.util.ArrayList<>();
        private final java.util.List<String> usual = new java.util.ArrayList<>();
        private final java.util.List<Integer> held = new java.util.ArrayList<>();
        private final android.text.TextPaint ruler = new android.text.TextPaint();
        private final float full;
        private float size = -1;

        Figures(MainActivity a) {
            super(a);
            this.a = a;
            full = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, FIGURE_SP,
                    a.getResources().getDisplayMetrics());
        }

        /** Adds a figure with its unit underneath. usual = a number of the usual length ("88.8"). */
        TextView[] add(String unit, String usualNumber) {
            LinearLayout s = new LinearLayout(a);
            s.setOrientation(LinearLayout.VERTICAL);
            TextView v = a.text("–", FIGURE_SP, MainActivity.TEXT, false);
            v.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
            v.setSingleLine(true);
            TextView u = a.text(unit, 20, MainActivity.SUB, false);
            u.setSingleLine(true);
            s.addView(v);
            s.addView(u);
            if (!vals.isEmpty()) addView(new View(a), new LayoutParams(0, 1, 1f));   // the space between
            addView(s, new LayoutParams(-2, -2));
            vals.add(v);
            units.add(u);
            usual.add(usualNumber);
            held.add(-1);
            return new TextView[]{v, u};
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int room = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
            if (MeasureSpec.getMode(wSpec) != MeasureSpec.UNSPECIFIED && room > 0) fit(room);
            super.onMeasure(wSpec, hSpec);
        }

        private void fit(int room) {
            int n = vals.size();
            ruler.set(vals.get(0).getPaint());
            ruler.setTextSize(full);
            float[] w = new float[n], floor = new float[n], keep = new float[n];
            for (int i = 0; i < n; i++) {
                keep[i] = ruler.measureText(usual.get(i));
                w[i] = Math.max(ruler.measureText(vals.get(i).getText().toString()), keep[i]) + 1;   // +1: widths round up
                TextView u = units.get(i);
                floor[i] = u.getPaint().measureText(u.getText().toString()) + 1;
            }
            float px = (float) Math.floor(full * Trips.figureScale(room, a.dp(FIGURE_GAP_DP), w, floor));
            for (int i = 0; i < n; i++) {
                if (px != size) vals.get(i).setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
                int hold = (int) Math.ceil(keep[i] * px / full);
                if (hold != held.get(i)) {
                    held.set(i, hold);
                    vals.get(i).setMinWidth(hold);
                }
            }
            size = px;
        }
    }

    private View buildLeft() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);

        // The trip itself sits straight on the page, no box: it is what the tab is for.
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(0, 0, a.dp(24), a.dp(20));   // the label sits at the top left, like every page's
        heroLabel = a.eyebrow(Words.t("trips_this_trip"));
        card.addView(heroLabel);

        Figures nums = new Figures(a);
        nums.setPadding(0, a.dp(16), 0, 0);
        kmVal = nums.add(Words.t("unit_km"), "88.8")[0];
        effVal = nums.add(Words.t("unit_kwh_100km"), "88.8")[0];
        TextView[] time = nums.add(Words.t("unit_min"), "88");
        timeVal = time[0];
        timeUnit = time[1];
        card.addView(nums, new LinearLayout.LayoutParams(-1, -2));

        heroFoot = a.text("", 20, MainActivity.SUB, false);
        heroFoot.setPadding(0, a.dp(20), 0, 0);
        card.addView(heroFoot);
        col.addView(card, new LinearLayout.LayoutParams(-1, -2));

        // #81: Since start | Long term | Since charge, straight under the trip.
        col.addView(buildSums(), new LinearLayout.LayoutParams(-1, -2));

        // Annual distance budget card (e.g. lease / FBT allowance until a chosen reset date)
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-1, -2);
        bLp.topMargin = a.dp(10);
        col.addView(buildKmBudget(), bLp);
        // Landscape: Record trips at the very bottom (pama84). Upright the page scrolls, so the
        // bottom would be under the trip list: there it stays under the card.
        if (!a.portrait) col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));

        // Record trips on/off, small, under the summaries (pama84, #81). Shown while driving too,
        // but it's a setting: while moving it's dimmed and a tap does nothing.
        LinearLayout rr = new LinearLayout(a);
        rr.setGravity(Gravity.CENTER_VERTICAL);
        rr.setPadding(a.dp(16), 0, 0, 0);
        LinearLayout rt = new LinearLayout(a);
        rt.setOrientation(LinearLayout.VERTICAL);
        rt.addView(a.text(Words.t("trips_record"), 15, MainActivity.TEXT, true));
        TextView rs = a.text(Words.t("trips_record_sub"), 13, MainActivity.SUB, false);
        rs.setPadding(0, a.dp(1), a.dp(12), 0);
        rt.addView(rs);
        rr.addView(rt, new LinearLayout.LayoutParams(0, -2, 1f));
        recWord = a.text("", 14, MainActivity.SUB, true);
        recWord.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rw = new LinearLayout.LayoutParams(a.dp(64), -2);
        rw.rightMargin = a.dp(8);
        rr.addView(recWord, rw);
        recToggle = new Toggle(a);
        recToggle.setLabel(Words.t("trips_record"));
        rr.addView(recToggle, new LinearLayout.LayoutParams(a.dp(56), a.dp(30)));
        rr.setMinimumHeight(a.dp(56));
        rr.setOnClickListener(x -> recToggle.flip());
        recToggle.setOn(NagService.tripsOn(a), false);
        recToggle.setOnChange(on -> {
            a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(NagService.KEY_TRIPS, on).apply();
            NagService.sync(a);
            render();
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = a.dp(8);
        col.addView(rr, rlp);
        recRow = rr;

        ScrollView sv = new ScrollView(a);   // short screens: scroll rather than clip
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    private View recRow;

    // ---- #81 the three summaries (TripSums does the counting)
    static final String KEY_SUM_TAB = "trips_sum_tab", KEY_RESET_START = "trips_reset_start",
            KEY_RESET_CHARGE = "trips_reset_charge", KEY_RESET_LIFE = "trips_reset_life";
    private static String sumName(int tab) {
        return tab == TripSums.START ? Words.t("trips_sum_start")
                : tab == TripSums.CHARGE ? Words.t("trips_sum_charge") : Words.t("trips_sum_life");
    }

    /** A drive's time as the big figures show it: minutes, or h:mm from an hour. */
    static void showTime(TextView val, TextView unit, int min) {
        if (min >= 60) {
            val.setText(String.format(java.util.Locale.US, "%d:%02d", min / 60, min % 60));
            unit.setText(Words.t("unit_h_min"));
        } else {
            val.setText(min < 0 ? "–" : String.valueOf(min));
            unit.setText(Words.t("unit_min"));
        }
    }
    private int sumTab;
    private TextView[] sumTabs;
    private TextView sumNote, sumKm, sumTime, sumTimeUnit, sumKwh, sumEff, sumSpeed, sumSpeedUnit;
    private TripSums.Sum[] sums;

    private View buildSums() {
        sumTab = Math.max(0, Math.min(2, prefs().getInt(KEY_SUM_TAB, 0)));
        LinearLayout card = a.card();
        card.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(12));
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout seg = new LinearLayout(a);
        seg.setGravity(Gravity.CENTER_VERTICAL);
        sumTabs = new TextView[3];   // by TripSums.START/CHARGE/LIFE, laid out in TripSums.ORDER
        for (final int which : TripSums.ORDER) {
            TextView t = a.text(sumName(which), 15, MainActivity.SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(a.dp(6), 0, a.dp(6), 0);
            t.setClickable(true);
            t.setOnClickListener(v -> {
                sumTab = which;
                prefs().edit().putInt(KEY_SUM_TAB, which).apply();
                showSums();
            });
            seg.addView(t, new LinearLayout.LayoutParams(0, a.dp(48), 1f));
            sumTabs[which] = t;
        }
        head.addView(seg, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(head);   // the tabs get the whole row: long words ("Długoterminowo") fit

        // pama84: "the heading and reset button at the top, with the values underneath"
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, a.dp(4), 0, 0);
        sumNote = a.text("", 14, MainActivity.SUB, false);
        sumNote.setPadding(a.dp(8), 0, a.dp(12), 0);
        sumNote.setMaxLines(2);
        sumNote.setMinLines(2);   // the card keeps its height whichever tab is open
        top.addView(sumNote, new LinearLayout.LayoutParams(0, -2, 1f));
        // Reset as an icon (pama84), the word stays for screen readers. Always there, moving or
        // not (#81): it only changes what the card counts from, and the sheet asks first.
        FrameLayout reset = new FrameLayout(a);
        reset.setBackground(a.buttonBg(MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(8), 0));
        reset.setClickable(true);
        reset.setContentDescription(Words.t("trips_sum_reset"));
        reset.setOnClickListener(v -> askReset());
        Glyph g = new Glyph(a, Glyph.RESET);
        g.setColor(MainActivity.TEXT);
        reset.addView(g, new FrameLayout.LayoutParams(a.dp(26), a.dp(26), Gravity.CENTER));
        top.addView(reset, new LinearLayout.LayoutParams(a.dp(52), a.dp(44)));
        card.addView(top);

        LinearLayout five = new LinearLayout(a);
        five.setPadding(a.dp(8), a.dp(4), 0, 0);
        // km and kWh get a little more: Long term runs to four figures ("3,412")
        sumKm = sumCell(five, Words.t("unit_km"), 1.1f)[0];
        TextView[] t = sumCell(five, Words.t("unit_min"), 1.05f);
        sumTime = t[0];
        sumTimeUnit = t[1];
        sumKwh = sumCell(five, "kWh", 1f)[0];   // pama84: kWh on all three
        sumEff = sumCell(five, Words.t("unit_kwh_100km"), 1.15f)[0];
        TextView[] sp = sumCell(five, "", 0.7f);
        sumSpeed = sp[0];
        sumSpeedUnit = sp[1];
        card.addView(five);

        return card;
    }

    private TextView[] sumCell(LinearLayout row, String unit, float weight) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, a.dp(2), a.dp(6), a.dp(2));
        TextView v = a.text("–", 28, MainActivity.TEXT, false);   // five across: 28, not 32
        v.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        v.setSingleLine(true);
        TextView u = a.text(unit, 14, MainActivity.SUB, false);
        u.setSingleLine(true);
        c.addView(v);
        c.addView(u);
        row.addView(c, new LinearLayout.LayoutParams(0, -2, weight));
        return new TextView[]{v, u};
    }

    private android.content.SharedPreferences prefs() {
        return a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
    }

    private static final String KEY_KB_ANNUAL = "trips_kb_annual",
            KEY_KB_MONTH = "trips_kb_month", KEY_KB_DAY = "trips_kb_day",
            KEY_KB_START_ODO = "trips_kb_start_odo";
    private TextView kbTitle, kbBadge, kbHeadline, kbSub, kbDetail;

    private View buildKmBudget() {
        LinearLayout card = a.card();
        card.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12));

        LinearLayout hdr = new LinearLayout(a);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        kbTitle = a.eyebrow("ANNUAL BUDGET (TO 31 MAR)");
        hdr.addView(kbTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        kbBadge = a.text("On track", 12, 0xFF4ADE80, true);
        kbBadge.setPadding(a.dp(8), a.dp(3), a.dp(8), a.dp(3));
        kbBadge.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(8)));
        LinearLayout.LayoutParams badLp = new LinearLayout.LayoutParams(-2, -2);
        badLp.rightMargin = a.dp(8);
        hdr.addView(kbBadge, badLp);

        TextView editBtn = a.text("Edit", 13, MainActivity.ACCENT_TEXT, true);
        editBtn.setGravity(Gravity.CENTER);
        editBtn.setPadding(a.dp(12), a.dp(5), a.dp(12), a.dp(5));
        editBtn.setBackground(MainActivity.round(MainActivity.ACCENT_DEEP, a.dp(8)));
        editBtn.setClickable(true);
        editBtn.setOnClickListener(v -> showKmBudgetDialog());
        hdr.addView(editBtn, new LinearLayout.LayoutParams(-2, -2));
        card.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout mid = new LinearLayout(a);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(0, a.dp(4), 0, 0);
        kbHeadline = a.text("–", 26, MainActivity.TEXT, true);
        mid.addView(kbHeadline, new LinearLayout.LayoutParams(-2, -2));
        kbSub = a.text("", 14, MainActivity.SUB, false);
        kbSub.setPadding(a.dp(12), 0, 0, 0);
        mid.addView(kbSub, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(mid, new LinearLayout.LayoutParams(-1, -2));

        kbDetail = a.text("", 13, MainActivity.SUB, false);
        kbDetail.setPadding(0, a.dp(3), 0, 0);
        card.addView(kbDetail, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private void showKmBudget(Trips.Trip cur, Trips.Reading r) {
        if (kbTitle == null) return;
        android.content.SharedPreferences p = prefs();
        int annual = p.getInt(KEY_KB_ANNUAL, KmBudget.DEFAULT_ANNUAL);
        int month = p.getInt(KEY_KB_MONTH, KmBudget.DEFAULT_RESET_MONTH);
        int day = p.getInt(KEY_KB_DAY, KmBudget.DEFAULT_RESET_DAY);
        float startOdo = p.getFloat(KEY_KB_START_ODO, 0f);
        double curOdo = (r != null && !Float.isNaN(r.odo) && r.odo > 0) ? r.odo : Double.NaN;
        KmBudget.Result res = KmBudget.compute(Calendar.getInstance(), annual, month, day, startOdo, curOdo, done, cur);
        kbTitle.setText("ANNUAL BUDGET (TO " + res.resetLabel().toUpperCase(java.util.Locale.US) + ")");
        kbHeadline.setText(res.headline());
        kbSub.setText(res.subline());
        kbDetail.setText(res.detailLine());
        kbBadge.setText(res.statusLabel());
        int col = res.status == KmBudget.STATUS_OVER ? 0xFFF87171
                : res.status == KmBudget.STATUS_TIGHT ? MainActivity.WARN : 0xFF4ADE80;
        kbBadge.setTextColor(col);
    }

    private void showKmBudgetDialog() {
        android.content.SharedPreferences p = prefs();
        final int[] annual = { p.getInt(KEY_KB_ANNUAL, KmBudget.DEFAULT_ANNUAL) };
        final int[] month = { p.getInt(KEY_KB_MONTH, KmBudget.DEFAULT_RESET_MONTH) };
        final int[] day = { p.getInt(KEY_KB_DAY, KmBudget.DEFAULT_RESET_DAY) };
        final float[] startOdo = { p.getFloat(KEY_KB_START_ODO, 0f) };

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(24), a.dp(18), a.dp(24), a.dp(18));

        TextView annVal = a.text("", 18, MainActivity.TEXT, true);
        TextView rstVal = a.text("", 16, MainActivity.TEXT, true);
        TextView odoVal = a.text("", 15, MainActivity.SUB, false);
        Runnable syncLabels = () -> {
            String u = Units.word();
            annVal.setText(String.format(java.util.Locale.US, "Annual allowance: %,d %s", annual[0], u));
            String[] ms = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
            rstVal.setText("Reset date: " + day[0] + " " + ms[Math.max(0, Math.min(11, month[0] - 1))]);
            odoVal.setText(startOdo[0] > 0
                    ? String.format(java.util.Locale.US, "Start odometer: %,.0f %s", startOdo[0], u)
                    : "Start odometer: Auto (from logged trips)");
        };
        syncLabels.run();

        box.addView(annVal);
        LinearLayout r1 = new LinearLayout(a);
        r1.setPadding(0, a.dp(6), 0, a.dp(12));
        for (int delta : new int[]{-5000, -1000, 1000, 5000}) {
            TextView b = a.text((delta > 0 ? "+" : "") + (delta / 1000) + "k", 14, MainActivity.TEXT, true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(8)));
            b.setClickable(true);
            b.setOnClickListener(v -> {
                annual[0] = Math.max(1000, Math.min(200000, annual[0] + delta));
                syncLabels.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(42), 1f);
            lp.rightMargin = a.dp(6);
            r1.addView(b, lp);
        }
        box.addView(r1);

        box.addView(rstVal);
        LinearLayout r2 = new LinearLayout(a);
        r2.setPadding(0, a.dp(6), 0, a.dp(6));
        int[][] presets = {{3, 31}, {6, 30}, {12, 31}};
        String[] pNames = {"31 Mar (FBT)", "30 Jun (EOFY)", "31 Dec"};
        for (int i = 0; i < presets.length; i++) {
            final int pm = presets[i][0], pd = presets[i][1];
            TextView b = a.text(pNames[i], 13, MainActivity.ACCENT_TEXT, true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(MainActivity.round(MainActivity.ACCENT_DEEP, a.dp(8)));
            b.setClickable(true);
            b.setOnClickListener(v -> {
                month[0] = pm;
                day[0] = pd;
                syncLabels.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(40), 1f);
            lp.rightMargin = a.dp(6);
            r2.addView(b, lp);
        }
        box.addView(r2);

        LinearLayout r2b = new LinearLayout(a);
        r2b.setPadding(0, 0, 0, a.dp(12));
        int[] maxDays = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
        String[] stepLbls = {"Day −", "Day +", "Month −", "Month +"};
        for (int i = 0; i < 4; i++) {
            final int kind = i;
            TextView sb = a.text(stepLbls[i], 13, MainActivity.TEXT, true);
            sb.setGravity(Gravity.CENTER);
            sb.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(8)));
            sb.setClickable(true);
            sb.setOnClickListener(v -> {
                if (kind == 0) {
                    int mx = maxDays[Math.max(0, Math.min(11, month[0] - 1))];
                    day[0] = day[0] <= 1 ? mx : day[0] - 1;
                } else if (kind == 1) {
                    int mx = maxDays[Math.max(0, Math.min(11, month[0] - 1))];
                    day[0] = day[0] >= mx ? 1 : day[0] + 1;
                } else if (kind == 2) {
                    month[0] = month[0] <= 1 ? 12 : month[0] - 1;
                    day[0] = Math.min(day[0], maxDays[month[0] - 1]);
                } else {
                    month[0] = month[0] >= 12 ? 1 : month[0] + 1;
                    day[0] = Math.min(day[0], maxDays[month[0] - 1]);
                }
                syncLabels.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(38), 1f);
            lp.rightMargin = a.dp(6);
            r2b.addView(sb, lp);
        }
        box.addView(r2b);

        box.addView(odoVal);
        android.widget.EditText odoInput = new android.widget.EditText(a);
        odoInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        odoInput.setHint("Manual start odometer (blank = Auto from trips)");
        odoInput.setHintTextColor(MainActivity.SUB);
        odoInput.setTextColor(MainActivity.TEXT);
        odoInput.setTextSize(15);
        odoInput.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));
        odoInput.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(8)));
        if (startOdo[0] > 0) odoInput.setText(String.valueOf(Math.round(startOdo[0])));
        LinearLayout.LayoutParams oiLp = new LinearLayout.LayoutParams(-1, -2);
        oiLp.topMargin = a.dp(6);
        box.addView(odoInput, oiLp);

        LinearLayout r3 = new LinearLayout(a);
        r3.setPadding(0, a.dp(6), 0, 0);
        TextView autoB = a.text("Auto (Trips)", 13, MainActivity.TEXT, true);
        autoB.setGravity(Gravity.CENTER);
        autoB.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(8)));
        autoB.setClickable(true);
        autoB.setOnClickListener(v -> {
            startOdo[0] = 0f;
            odoInput.setText("");
            syncLabels.run();
        });
        LinearLayout.LayoutParams o1 = new LinearLayout.LayoutParams(0, a.dp(40), 1f);
        o1.rightMargin = a.dp(6);
        r3.addView(autoB, o1);

        TextView curB = a.text("Set = Current Odo", 13, MainActivity.ACCENT_TEXT, true);
        curB.setGravity(Gravity.CENTER);
        curB.setBackground(MainActivity.round(MainActivity.ACCENT_DEEP, a.dp(8)));
        curB.setClickable(true);
        curB.setOnClickListener(v -> {
            Trips.Reading liveR = NagService.live;
            if (liveR != null && !Float.isNaN(liveR.odo) && liveR.odo > 0) {
                startOdo[0] = liveR.odo;
                odoInput.setText(String.valueOf(Math.round(liveR.odo)));
                syncLabels.run();
            }
        });
        r3.addView(curB, new LinearLayout.LayoutParams(0, a.dp(40), 1f));
        box.addView(r3);

        android.widget.ScrollView dlgScroll = new android.widget.ScrollView(a);
        dlgScroll.addView(box);

        new android.app.AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Annual Distance Budget")
                .setView(dlgScroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String rawOdo = odoInput.getText() != null ? odoInput.getText().toString().trim() : "";
                    float parsedOdo = 0f;
                    if (!rawOdo.isEmpty()) {
                        try { parsedOdo = Math.max(0f, Float.parseFloat(rawOdo)); } catch (NumberFormatException ignored) {}
                    }
                    prefs().edit()
                            .putInt(KEY_KB_ANNUAL, annual[0])
                            .putInt(KEY_KB_MONTH, month[0])
                            .putInt(KEY_KB_DAY, day[0])
                            .putFloat(KEY_KB_START_ODO, parsedOdo)
                            .apply();
                    showKmBudget(NagService.tripNow, NagService.live);
                })
                .show();
    }

    private void updateSums(Trips.Trip cur, Trips.Reading r) {
        if (done == null) done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        sums = TripSums.of(done, cur, r, TripSums.Reset.parse(prefs().getString(KEY_RESET_START, null)),
                TripSums.Reset.parse(prefs().getString(KEY_RESET_CHARGE, null)),
                TripSums.Reset.parse(prefs().getString(KEY_RESET_LIFE, null)));
        showSums();
        showKmBudget(cur, r);
    }

    private void showSums() {
        if (sums == null) return;
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            boolean on = i == sumTab;
            sumTabs[i].setTextColor(on ? MainActivity.TEXT : MainActivity.SUB);
            sumTabs[i].setBackground(on ? MainActivity.round(MainActivity.RAISED, a.dp(14)) : null);
            sumTabs[i].setContentDescription(sumTabs[i].getText() + (on ? ", " + Words.t("selected") : ""));
        }
        TripSums.Sum s = sums[sumTab];
        sumKm.setText(big(s.km, Trips.km(s.km)));
        showTime(sumTime, sumTimeUnit, s.min);
        sumKwh.setText(big(s.kwh, Trips.one(s.kwh)));
        sumEff.setText(Trips.one(s.eff()));
        float v = s.speed();
        sumSpeed.setText(Float.isNaN(v) ? "–" : String.valueOf(Math.round(v)));
        // Five across: a long drive ("10:18", "101.2") goes a size down so they don't run together.
        TextView[] values = {sumKm, sumTime, sumKwh, sumEff, sumSpeed};
        int longest = 0;
        for (TextView t : values) longest = Math.max(longest, t.length());
        for (TextView t : values) t.setTextSize(longest >= 5 ? 23 : 28);
        sumSpeedUnit.setText(Units.miles() ? Words.t("unit_mph") : Words.t("unit_kmh"));
        String note;
        if (s.resetAt > 0) {
            note = Words.f("trips_sum_reset_at", Trips.day(s.resetAt, now, cal), Trips.clock(s.resetAt, cal).replace(' ', '\u00A0'));
        } else if (sumTab == TripSums.START) {
            note = Words.t("trips_sum_now");
        } else if (sumTab == TripSums.CHARGE) {
            note = s.socTo < 0 ? Words.t("trips_sum_charge_none")
                    : Words.f("trips_sum_charge_from", s.socFrom, s.socTo, Trips.day(s.from, now, cal),
                            Trips.clock(s.from, cal).replace(' ', '\u00A0'));   // "8:20 am" stays on one line
        } else {
            // the car's own since-new figures (Seali7Aut) are the Health page's, not this
            note = s.from == 0 ? Words.f("trips_sum_life_none", Words.t("main_tab_health"))
                    : Words.f("trips_sum_life_note", Trips.day(s.from, now, cal), Words.t("main_tab_health"));
        }
        sumNote.setText(note);
    }

    /** Four figures and up with a thousands comma ("3,412"), else as given. */
    private static String big(float v, String usual) {
        return !Float.isNaN(v) && v >= 1000 ? String.format(java.util.Locale.US, "%,.0f", v) : usual;
    }

    private void askReset() {
        final int which = sumTab;
        new Sheet(a, Words.f("trips_sum_reset_title", sumName(which)))
                .text(which == TripSums.START ? Words.t("trips_sum_reset_start")
                        : which == TripSums.CHARGE ? Words.t("trips_sum_reset_charge") : Words.t("trips_sum_reset_life"))
                .button(Words.t("btn_cancel"), false, null)
                .button(Words.t("trips_sum_reset"), true, () -> {
                    TripSums.Reset r = TripSums.Reset.at(System.currentTimeMillis(), NagService.tripNow);
                    prefs().edit().putString(which == TripSums.START ? KEY_RESET_START
                            : which == TripSums.CHARGE ? KEY_RESET_CHARGE : KEY_RESET_LIFE, r.line()).apply();
                    updateSums(NagService.tripNow, NagService.live);
                })
                .show();
    }
    static final String KEY_PERIOD = "trips_period";
    private int period = Trips.WEEK;
    private TextView[] periodTabs;
    private TextView periodStats, saving;
    private Trips.Trip lastShown;

    private View buildRight() {
        FrameLayout f = new FrameLayout(a);

        LinearLayout parked = new LinearLayout(a);
        parked.setOrientation(LinearLayout.VERTICAL);

        LinearLayout week = a.card();
        week.setPadding(a.dp(20), a.dp(8), a.dp(28), a.dp(8));
        LinearLayout wh = new LinearLayout(a);
        wh.setGravity(Gravity.CENTER_VERTICAL);
        // Week | Month | Year
        String[] names = {Words.t("period_week"), Words.t("period_month"), Words.t("period_year")};
        periodTabs = new TextView[names.length];
        period = a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getInt(KEY_PERIOD, Trips.WEEK);
        LinearLayout seg = new LinearLayout(a);
        for (int i = 0; i < names.length; i++) {
            final int which = i;
            TextView t = a.text(names[i], 17, MainActivity.SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setMinWidth(a.dp(66));
            t.setClickable(true);
            t.setOnClickListener(v -> {
                period = which;
                a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_PERIOD, which).apply();
                shownVersion = -1;   // redraw the card
                render();
            });
            seg.addView(t, new LinearLayout.LayoutParams(-2, a.dp(48)));
            periodTabs[i] = t;
        }
        wh.addView(seg);
        weekSum = a.text("", 19, MainActivity.TEXT, true);
        weekSum.setSingleLine(true);
        weekSum.setGravity(Gravity.END);
        wh.addView(weekSum, new LinearLayout.LayoutParams(0, -2, 1f));
        week.addView(wh);
        bars = new WeekBars(a);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, a.dp(a.portrait ? 124 : 88));
        bl.topMargin = a.dp(8);
        week.addView(bars, bl);
        periodStats = a.text("", 17, MainActivity.SUB, false);
        periodStats.setPadding(a.dp(8), a.dp(8), 0, 0);
        periodStats.setMaxLines(2);
        week.addView(periodStats);
        // The money line gets its own, brighter line: it is the one people look for.
        saving = a.text("", 19, MainActivity.TEXT, true);
        saving.setPadding(a.dp(8), a.dp(6), 0, a.dp(4));
        saving.setMaxLines(2);
        saving.setVisibility(View.GONE);
        week.addView(saving);
        parked.addView(week, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout listCard = a.card();
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);   // a cut row reads as "scroll for more"
        sv.setFadingEdgeLength(a.dp(32));
        sv.addView(list, new FrameLayout.LayoutParams(-1, -2));
        listCard.addView(sv, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lp.topMargin = a.dp(12);
        parked.addView(listCard, lp);
        f.addView(parked, new FrameLayout.LayoutParams(-1, -1));
        rightParked = parked;

        // Driving: what's left in the battery, in the same big figures as the trip, at the same
        // height. One glance covers both halves.
        LinearLayout drive = new LinearLayout(a);
        drive.setOrientation(LinearLayout.VERTICAL);
        drive.setPadding(a.dp(a.portrait ? 0 : 40), 0, a.dp(24), a.dp(20));   // level with THIS TRIP
        TextView rl = a.eyebrow(Words.t("trips_range"));
        drive.addView(rl);
        Figures rf = new Figures(a);
        rf.setPadding(0, a.dp(16), 0, 0);
        TextView[] rPair = rf.add(Words.t("trips_km_left"), "888");
        rangeVal = rPair[0];
        rangeUnit = rPair[1];
        drive.addView(rf, new LinearLayout.LayoutParams(-1, -2));
        TextView rn = a.text(Words.t("trips_history_parked"), 20, MainActivity.SUB, false);
        rn.setPadding(0, a.dp(20), 0, 0);
        drive.addView(rn);
        f.addView(drive, new FrameLayout.LayoutParams(-1, -1));
        rightNote = drive;
        return f;
    }

    private View tripRow(Trips.Trip t, boolean current, long now) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(28), a.dp(6), a.dp(28), a.dp(6));
        r.setMinimumHeight(a.dp(72));

        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        // Put day on line 1 and time range on line 2 so 12-hour "9:57 pm → 10:57 pm" never wraps mid-time.
        String day = Trips.day(t.start, now, cal);
        String startClock = Trips.clock(t.start, cal).replace(' ', '\u00A0');
        String endClock = (!current && t.end > t.start) ? Trips.clock(t.end, cal).replace(' ', '\u00A0') : "";
        boolean hasRange = !endClock.isEmpty() && !endClock.equals(startClock);
        String range = hasRange ? startClock + " → " + endClock : startClock;
        String when = current ? day + "\n" + range + "  ·  " + Words.t("trips_now")   // two lines, as the finished ones
                : (hasRange ? day + "\n" + range : day + "  " + range);
        TextView whenView = a.text(when, 20, MainActivity.TEXT, true);
        if (t.driver > 0 && Drivers.two(a)) {
            // Who drove: a small badge in their colour before the time so long 12-hour timestamps
            // wrapping to two lines can never push the badge off the right edge (#71).
            LinearLayout top = new LinearLayout(a);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView tag = a.text(Drivers.initials(a, t.driver), 13, 0xFFFFFFFF, true);
            tag.setGravity(Gravity.CENTER);
            tag.setSingleLine(true);
            tag.setPadding(a.dp(7), 0, a.dp(7), 0);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(Drivers.colour(a, t.driver));
            g.setCornerRadius(a.dp(11));
            tag.setBackground(g);
            tag.setMinWidth(a.dp(22));
            tag.setContentDescription(Words.f("trips_driven_by", Drivers.name(a, t.driver)));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, a.dp(22));
            tl.rightMargin = a.dp(10);
            top.addView(tag, tl);
            top.addView(whenView, new LinearLayout.LayoutParams(0, -2, 1f));
            l.addView(top);
        } else {
            l.addView(whenView);
        }
        TextView s = a.text(rowSub(t), 18, MainActivity.SUB, false);
        s.setPadding(0, a.dp(4), 0, 0);
        l.addView(s);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout rr = new LinearLayout(a);
        rr.setOrientation(LinearLayout.VERTICAL);
        rr.setGravity(Gravity.END);
        rr.setPadding(a.dp(16), 0, 0, 0);   // long drives: keep clear of the battery % beside it
        TextView kmT = a.text(rowKm(t), 28, MainActivity.TEXT, true);
        kmT.setGravity(Gravity.END);
        rr.addView(kmT, new LinearLayout.LayoutParams(-1, -2));
        float e = t.efficiency();
        TextView es = a.text(rowRight(t), 18, MainActivity.SUB, false);
        es.setGravity(Gravity.END);
        rr.addView(es);
        r.addView(rr);
        r.setContentDescription(Words.f("trips_row_spoken", when, Trips.km(t.km), Trips.duration(t.min))
                + (Float.isNaN(e) ? "" : ", " + Words.f("trips_eff_spoken", Trips.one(e))));
        if (current) liveRow = new LiveRow(r, when, s, kmT, es);
        return r;
    }

    /** The drive in progress's row in the list: rewritten as the drive goes on (#81, pama84:
     *  "the value on the right does not update"), without rebuilding the list, so nothing jumps. */
    private static final class LiveRow {
        final View row;
        final String when;
        final TextView sub, km, right;

        LiveRow(View row, String when, TextView sub, TextView km, TextView right) {
            this.row = row;
            this.when = when;
            this.sub = sub;
            this.km = km;
            this.right = right;
        }
    }
    private LiveRow liveRow;

    private void updateLiveRow(Trips.Trip t) {
        if (liveRow == null || t == null) return;
        liveRow.sub.setText(rowSub(t));
        liveRow.km.setText(rowKm(t));
        liveRow.right.setText(rowRight(t));
        float e = t.efficiency();
        liveRow.row.setContentDescription(Words.f("trips_row_spoken", liveRow.when, Trips.km(t.km), Trips.duration(t.min))
                + (Float.isNaN(e) ? "" : ", " + Words.f("trips_eff_spoken", Trips.one(e))));
    }

    private static String rowSub(Trips.Trip t) {
        String sub = Trips.duration(t.min);
        // An hour and up is too long to share the line: battery under it, no dot left hanging.
        if (t.socStart >= 0 && t.socEnd >= 0) sub += (t.min >= 60 ? "\n" : "  ·  ") + t.socStart + "%\u00A0→\u00A0" + t.socEnd + "%";
        return sub;
    }

    private static String rowKm(Trips.Trip t) {
        return Trips.km(t.km) + " " + Words.t("unit_km");
    }

    private static String rowRight(Trips.Trip t) {
        float e = t.efficiency();
        boolean hasKwh = !Float.isNaN(t.kwh) && t.kwh > 0;
        if (hasKwh && !Float.isNaN(e)) return Trips.one(t.kwh) + " kWh  ·  " + Trips.one(e) + " " + Words.t("unit_kwh_100km");
        if (hasKwh) return Trips.one(t.kwh) + " kWh";
        if (!Float.isNaN(e)) return Trips.one(e) + " " + Words.t("unit_kwh_100km");
        return " ";
    }

    private View chargeRow(Trips.Charge c) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(28), a.dp(8), a.dp(28), a.dp(8));
        r.setMinimumHeight(a.dp(56));
        String what = Words.f("trips_charged", c.socFrom, c.socTo);
        r.addView(a.text(what, 19, MainActivity.SUB, true), new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(a.text(c.measured() ? Trips.km(c.kwh()) + " kWh" : Words.f("trips_about_kwh", Trips.km(c.kwh())), 18, MainActivity.SUB, false));
        r.setContentDescription(Words.f("trips_charged_spoken", c.socFrom, c.socTo, Trips.km(c.kwh())));
        return r;
    }

    private void rebuildList(long now) {
        done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        Trips.Trip cur = NagService.tripNow;
        if (cur != null) cur.live = true;
        List<Trips.Trip> all = Trips.newestFirst(done, cur);
        List<Trips.Charge> charges = Trips.charges(done, cur);
        lastShown = Trips.lastShown(done);
        list.removeAllViews();
        liveRow = null;
        if (all.isEmpty()) {
            TextView e = a.text(NagService.tripsOn(a)
                    ? Words.t("trips_none_yet")
                    : Words.t("trips_recording_off"), 22, MainActivity.SUB, false);
            e.setPadding(a.dp(28), a.dp(28), a.dp(28), a.dp(28));
            list.addView(e);
        }
        int n = 0;
        for (Trips.Trip t : all) {
            list.addView(tripRow(t, t == NagService.tripNow || t.live, now));
            for (Trips.Charge c : charges) {   // the charge before this trip sits under it
                if (c.to == t.start) {
                    list.addView(chargeRow(c));
                }
            }
            if (++n >= 60) break;   // a couple of months is plenty on a car screen
        }
        Trips.Period p = Trips.period(all, now, cal, period);
        String[] spoken = {Words.t("trips_chart_week_spoken"), Words.t("trips_chart_month_spoken"), Words.t("trips_chart_year_spoken")};
        bars.set(p.bars, p.labels, spoken[period], p.now);
        showPeriod(p);
        for (int i = 0; i < periodTabs.length; i++) {
            boolean on = i == period;
            periodTabs[i].setTextColor(on ? MainActivity.TEXT : MainActivity.SUB);
            periodTabs[i].setBackground(on ? MainActivity.round(MainActivity.RAISED, a.dp(14)) : null);
            periodTabs[i].setContentDescription(periodTabs[i].getText() + (on ? ", " + Words.t("selected") : ""));
        }
        shownVersion = NagService.tripsVersion;
        listBuiltWall = now;
    }

    /** The week (month, year) line, its stats and the petrol line. Cheap: rewritten as the drive
     *  goes on, so it keeps up with Since start beside it (#81, pama84); the bars and the list
     *  wait for rebuildList, so they never jump while driving. */
    private void showPeriod(Trips.Period p) {
        weekSum.setText(p.km <= 0 ? Words.t("trips_no_driving")
                : Trips.km(p.km) + " " + Words.t("unit_km") + (Float.isNaN(p.eff) ? "" : "  ·  " + Trips.one(p.eff) + " " + Words.t("unit_kwh_100km")));
        StringBuilder st = new StringBuilder();
        if (p.trips > 0) {
            st.append(p.trips == 1 ? Words.t("trips_one_trip") : Words.f("trips_n_trips", p.trips)).append("  ·  ")
                    .append(Words.f("trips_driving_time", Trips.duration(p.min)));
            if (p.kwh > 0) st.append("  ·  ").append(Words.f("trips_kwh_used", Trips.km(p.kwh)));
        }
        // (what was charged and what it cost lives on the Charging tab)
        // Against petrol: the same km in the car the owner picked, against what this driving's
        // electricity cost at what they pay at home (the honest comparison: energy used, not
        // energy bought, so a full or empty battery at either end doesn't skew it).
        android.content.SharedPreferences pp = BatteryScreen.prefs(a);
        float petrol = Trips.petrolCost(Units.toKm(p.km), pp.getInt(BatteryScreen.KEY_L100, 0), pp.getInt(BatteryScreen.KEY_PETROL, 0));
        int home = pp.getInt(BatteryScreen.KEY_PRICE, 0);
        if (!Float.isNaN(petrol) && home > 0 && p.kwh > 0 && p.km >= 1) {
            // p.kwh came out of the battery; the bill is for what went in at the wall (losses).
            float elec = p.kwh * BatteryScreen.acLoss(a) * home / 100f, diff = petrol - elec;
            // The answer first, bright; how it was worked out after it, dimmer.
            String head = Words.f(diff >= 0 ? "trips_less_than_petrol" : "trips_more_than_petrol", Trips.dollars(Math.abs(diff)));
            android.text.SpannableString sp = new android.text.SpannableString(head + "  "
                    + Words.f("trips_petrol_vs_elec", Trips.dollars(petrol), Trips.dollars(elec)));
            sp.setSpan(new android.text.style.ForegroundColorSpan(MainActivity.SUB), head.length(), sp.length(), 0);
            sp.setSpan(new android.text.style.TypefaceSpan("sans-serif"), head.length(), sp.length(), 0);
            saving.setText(sp);
            saving.setVisibility(View.VISIBLE);
        } else {
            saving.setVisibility(View.GONE);
        }
        periodStats.setText(st);
    }

    /** Called about once a second while the tab is on screen. */
    void render() {
        long now = System.currentTimeMillis();
        Trips.Reading r = NagService.live;
        boolean moving = r != null && r.moving();
        Trips.Trip cur = NagService.tripNow;

        // Hero: the trip in progress if it has gone anywhere, else the last finished one.
        Trips.Trip hero = cur;
        boolean last = false;
        // Just after a car start the drive in hand can still be the last one (#81): say so.
        if (hero != null && hero.km >= Trips.MIN_KM && (hero.unseen || hero.stale) && !moving) {
            last = true;
        } else if ((hero == null || hero.km < Trips.MIN_KM) && !moving) {
            if (done == null) {
                done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
                lastShown = Trips.lastShown(done);
            }
            if (lastShown != null) {   // the same (short stops merged) trip the list shows
                hero = lastShown;
                last = true;
            }
        }
        heroLabel.setText(last ? Words.f("trips_last_trip", Trips.day(hero.start, now, cal), Trips.clock(hero.start, cal))
                : Words.t("trips_this_trip"));
        int realKm = NagService.realRangeKm(a);   // from the owner's own recent driving, -1 not known
        if (hero == null) {
            kmVal.setText("–");
            effVal.setText("–");
            timeVal.setText("–");
            timeUnit.setText(Words.t("unit_min"));
            heroFoot.setText(NagService.running ? Words.t("trips_waiting") : "");
            heroFoot.setVisibility(View.VISIBLE);
        } else {
            kmVal.setText(Trips.km(hero.km));
            effVal.setText(Trips.one(hero.efficiency()));
            showTime(timeVal, timeUnit, hero.min);
            StringBuilder foot = new StringBuilder();
            if (!Float.isNaN(hero.kwh)) foot.append(Words.f("trips_kwh_used", Trips.one(hero.kwh)));
            if (hero.socStart >= 0 && hero.socEnd >= 0) {
                if (foot.length() > 0) foot.append("  ·  ");
                foot.append(hero.socStart).append("% → ").append(hero.socEnd).append("%");
            }
            if (!last && r != null && r.range >= 0) {
                if (foot.length() > 0) foot.append("  ·  ");
                // kept in one piece: a line break mustn't part the number from its km
                foot.append(Words.f("trips_left", Trips.rangeText(r.range, realKm)).replace(' ', '\u00A0'));
            }
            heroFoot.setText(last ? "" : foot);   // a finished trip's battery figures are in the list
            heroFoot.setVisibility(last ? View.GONE : View.VISIBLE);
        }

        // Week and list show while driving too (#53, owner 21 Dec); the settings row only parked.
        // Always shown, so nothing under it jumps (#81, pama84); locked while moving. While
        // moving the list is rebuilt only when a trip is added.
        if (recToggle.isEnabled() == moving) {
            recToggle.setEnabled(!moving);
            recRow.setEnabled(!moving);
            recRow.setAlpha(moving ? 0.6f : 1f);
        }
        rightParked.setVisibility(View.VISIBLE);
        rightNote.setVisibility(View.GONE);
        rangeVal.setText(r != null && r.range >= 0 ? String.valueOf(r.range) : "–");
        // Same words as the Charging page (the narrow column there has no room for more).
        rangeUnit.setText(realKm >= 0 ? Words.f("trips_km_left_real", realKm) : Words.t("trips_km_left"));
        recWord.setText(Words.t(recToggle.isOn() ? "on" : "off"));
        float curKm = cur == null ? -1 : cur.km;
        if (shownVersion != NagService.tripsVersion
                || (!moving && curKm != shownCurKm && now - listBuiltWall > 30_000)) {
            shownCurKm = curKm;
            rebuildList(now);
            periodKm = curKm;
        } else if (curKm != periodKm && done != null) {
            periodKm = curKm;
            if (cur != null) cur.live = true;
            showPeriod(Trips.period(Trips.newestFirst(done, cur), now, cal, period));
            updateLiveRow(cur);
        }
        updateSums(cur, r);
    }
}
