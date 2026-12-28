package au.jaso.naglab;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The Trips tab, by day (layout E, owner 28 Dec 2026: "Live is now, Trips is the drives you've
 * done"). Along the top the days with driving in them, then Totals and the trip settings.
 *
 * A day: on the left its drives, the time the car sat on without going anywhere (#105) and its
 * charges, in the order they happened, with the day's km, kWh and battery used (#104) and what
 * it cost against petrol. On the right the drive picked in that list (the last one when the day
 * opens): its three big figures, then the whole day on one map (that drive bright and shaded by
 * how hard the car worked, the others dashed) and the energy strip under it.
 *
 * Totals: Since start / Since charge / Long term and, on an Australian car, the FBT year log, on
 * the left; the week / month / year card on the right. The switches (Record trips, Map my
 * trips, maps over mobile data) and Back up to your phone (#106) are behind the settings button.
 *
 * While the car is moving the right side is this trip's figures and the range (one glance, no
 * map: the map while driving is on the Live page, #103). Everything is drawn from what
 * NagService already read: this screen never talks to the car itself.
 */
final class TripsScreen {
    private final MainActivity a;
    private final View root;
    private TextView heroLabel, heroFoot, kmVal, effVal, timeVal, timeUnit, weekSum, rangeVal, rangeUnit;
    private LinearLayout list;
    private WeekBars bars;
    private Toggle recToggle, mapToggle;
    private TextView recWord, mapWord, mapSub;
    private int shownVersion = -1;
    private long listBuiltWall;
    private float shownCurKm = -2;
    /** The drive's km the week line was last written for. */
    private float periodKm = -2;
    private List<Trips.Trip> done;
    private final Calendar cal = Calendar.getInstance();

    TripsScreen(MainActivity a) {
        this.a = a;
        root = build();
    }

    View view() {
        return root;
    }

    /** The tab was just opened: the bars grow, and it opens on the newest day. */
    void entered(boolean me) {
        if (me) {
            bars.replay();
            NagService.liftDataBlockSoon(a, false);
        } else {
            dayStart = 0;
            unpick();
            closeMap();
        }
    }

    /** The map's tile threads stop; it's built again when the tab is back. */
    private void closeMap() {
        if (map != null) map.close();
        map = null;
        mapFor = -1;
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
            // wrap_content, not the column's default match_parent: a TextView with a fixed width
            // only redraws inside it when its text grows, so "8" -> "1:04" was cut at 126 px
            s.addView(v, new LayoutParams(-2, -2));
            s.addView(u, new LayoutParams(-2, -2));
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

    // ---- the page: the day bar, then a day or the totals

    private LinearLayout chips;
    private HorizontalScrollView chipScroll;
    private TextView totalsChip;
    private View dayView, totalsView, settingsBtn;
    /** The day shown (Trips.dayStart); 0 = the newest. */
    private long dayStart;
    private boolean totals;
    static final String KEY_TOTALS = "trips_totals_open";
    private List<TripDays.Day> days = new ArrayList<>();
    private TripDays.Day day;
    private TextView dayTitle, daySum, saving;

    private View build() {
        totals = prefs().getBoolean(KEY_TOTALS, false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(buildBar(), new LinearLayout.LayoutParams(-1, a.dp(60)));
        FrameLayout body = new FrameLayout(a);
        dayView = a.twoPane(buildDayLeft(), 0.92f, buildDayRight(), 1.08f);
        totalsView = a.twoPane(buildTotalsLeft(), 1f, buildPeriodCard(), 1f);
        body.addView(dayView, new FrameLayout.LayoutParams(-1, -1));
        body.addView(totalsView, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, 0, 1f);
        bp.topMargin = a.dp(10);
        col.addView(body, bp);
        showView();
        return col;
    }

    private View buildBar() {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        chipScroll = new HorizontalScrollView(a);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setHorizontalFadingEdgeEnabled(true);
        chipScroll.setFadingEdgeLength(a.dp(28));
        chips = new LinearLayout(a);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chipScroll.addView(chips, new FrameLayout.LayoutParams(-2, -1));
        bar.addView(chipScroll, new LinearLayout.LayoutParams(0, -1, 1f));
        totalsChip = chip(Words.t("trips_totals"), Words.t("trips_totals_sub"));
        totalsChip.setOnClickListener(v -> {
            totals = true;
            prefs().edit().putBoolean(KEY_TOTALS, true).apply();
            showView();
            render();
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -1);
        tp.leftMargin = a.dp(8);
        bar.addView(totalsChip, tp);
        LiveActivity.SlidersIcon gear = new LiveActivity.SlidersIcon(a);
        gear.setBackground(a.buttonBg(MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(14), 0));
        gear.setClickable(true);
        gear.setContentDescription(Words.t("trips_settings"));
        gear.setOnClickListener(v -> settings());
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(a.dp(60), -1);
        gp.leftMargin = a.dp(8);
        bar.addView(gear, gp);
        settingsBtn = gear;
        return bar;
    }

    /** A day (or Totals) along the top: its name, and a short line under it. */
    private TextView chip(String name, String sub) {
        TextView t = a.text("", 16, MainActivity.TEXT, true);
        t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        t.setPadding(a.dp(16), 0, a.dp(16), 0);
        t.setMinWidth(a.dp(96));
        t.setSingleLine(false);
        t.setMaxLines(2);
        t.setLineSpacing(0, 0.95f);
        t.setClickable(true);
        t.setTag(new String[]{name, sub});
        chipLook(t, false);
        return t;
    }

    private void chipLook(TextView t, boolean on) {
        String[] w = (String[]) t.getTag();
        android.text.SpannableString s = new android.text.SpannableString(w[0] + "\n" + w[1]);
        s.setSpan(new android.text.style.RelativeSizeSpan(0.82f), w[0].length() + 1, s.length(), 0);
        s.setSpan(new android.text.style.TypefaceSpan("sans-serif"), w[0].length() + 1, s.length(), 0);
        if (!on) s.setSpan(new android.text.style.ForegroundColorSpan(MainActivity.SUB), w[0].length() + 1, s.length(), 0);
        t.setText(s);
        t.setTextColor(on ? MainActivity.BG : MainActivity.TEXT);
        t.setBackground(MainActivity.round(on ? MainActivity.TEXT : MainActivity.CARD, a.dp(14)));
        t.setContentDescription(w[0] + ", " + w[1] + (on ? ", " + Words.t("selected") : ""));
    }

    private void showView() {
        dayView.setVisibility(totals ? View.GONE : View.VISIBLE);
        totalsView.setVisibility(totals ? View.VISIBLE : View.GONE);
        chipLook(totalsChip, totals);
        if (chips != null) for (int i = 0; i < chips.getChildCount(); i++) {
            chipLook((TextView) chips.getChildAt(i), !totals && day != null && chipDay(i) == day.start);
        }
    }

    private final List<Long> chipDays = new ArrayList<>();

    private long chipDay(int i) {
        return i < chipDays.size() ? chipDays.get(i) : -1;
    }

    private void buildChips(long now) {
        chips.removeAllViews();
        chipDays.clear();
        int i = 0;
        for (TripDays.Day d : days) {
            String sub = d.km >= Trips.MIN_KM ? Trips.km(d.km) + " " + Words.t("unit_km")
                    + (d.used > 0 ? "  ·  " + Words.f("trips_used", d.used) : "")
                    : d.used > 0 ? Words.f("trips_used", d.used) : Words.t("trips_day_no_km");
            final TextView c = chip(Trips.day(d.start, now, cal), sub);
            final long ds = d.start;
            c.setOnClickListener(v -> {
                totals = false;
                prefs().edit().putBoolean(KEY_TOTALS, false).apply();
                if (dayStart != ds) {
                    dayStart = ds;
                    unpick();
                }
                shownVersion = -1;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
            if (i > 0) lp.leftMargin = a.dp(8);
            chips.addView(c, lp);
            chipDays.add(ds);
            i++;
        }
    }

    // ---- a day, left: what happened, in order

    private View buildDayLeft() {
        LinearLayout card = a.card();
        card.setPadding(0, a.dp(14), 0, a.dp(10));
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(a.dp(24), 0, a.dp(24), a.dp(6));
        dayTitle = a.text("", 21, MainActivity.TEXT, true);
        dayTitle.setSingleLine(true);
        head.addView(dayTitle);
        daySum = a.text("", 16, MainActivity.SUB, false);
        daySum.setPadding(0, a.dp(2), 0, 0);
        head.addView(daySum);
        card.addView(head);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setVerticalFadingEdgeEnabled(true);   // a cut row reads as "scroll for more"
        sv.setFadingEdgeLength(a.dp(32));
        sv.addView(list, new FrameLayout.LayoutParams(-1, -2));
        listScroll = sv;
        card.addView(sv, a.portrait ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(-1, 0, 1f));
        // The money line gets its own, brighter line: it is the one people look for.
        saving = a.text("", 17, MainActivity.TEXT, true);
        saving.setPadding(a.dp(24), a.dp(8), a.dp(24), a.dp(4));
        saving.setMaxLines(2);
        saving.setVisibility(View.GONE);
        card.addView(saving);
        return card;
    }

    private ScrollView listScroll;

    // ---- a day, right: the picked drive, its map and its energy

    private FrameLayout mapBox;
    private LinearLayout stripBox;
    private TextView stripRead, stripBack;
    private TripStrip strip;
    private View rangeBox, heroBox;
    private RouteMap map;
    private TextView mapNote, offline;
    private View mapZoom, mapFull, legend;
    /** What the map was built for: the drive's start and the list version. */
    private long mapFor = -1;
    private int mapVersion = -1;

    private View buildDayRight() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(a.dp(4), 0, a.dp(8), a.dp(10));
        heroLabel = a.eyebrow(Words.t("trips_this_trip"));
        heroLabel.setSingleLine(true);
        heroLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(heroLabel);
        Figures nums = new Figures(a);
        nums.setPadding(0, a.dp(8), 0, 0);
        kmVal = nums.add(Words.t("unit_km"), "88.8")[0];
        effVal = nums.add(Words.t("unit_kwh_100km"), "88.8")[0];
        TextView[] time = nums.add(Words.t("unit_min"), "88");
        timeVal = time[0];
        timeUnit = time[1];
        card.addView(nums, new LinearLayout.LayoutParams(-1, -2));
        heroFoot = a.text("", 17, MainActivity.SUB, false);
        heroFoot.setPadding(0, a.dp(8), 0, 0);
        heroFoot.setMaxLines(2);
        card.addView(heroFoot);
        heroBox = card;
        col.addView(card, new LinearLayout.LayoutParams(-1, -2));

        mapBox = new FrameLayout(a);
        mapBox.setBackground(MainActivity.round(MainActivity.CARD, a.dp(22)));
        mapBox.setClipToOutline(true);
        mapNote = a.text("", 17, MainActivity.SUB, false);
        mapNote.setGravity(Gravity.CENTER);
        mapNote.setPadding(a.dp(28), a.dp(20), a.dp(28), a.dp(20));
        mapBox.addView(mapNote, new FrameLayout.LayoutParams(-1, -1));
        col.addView(mapBox, a.portrait ? new LinearLayout.LayoutParams(-1, a.dp(260)) : new LinearLayout.LayoutParams(-1, 0, 1f));

        // under the map: one moment of the drive read out, and the strip to pick it with
        stripBox = new LinearLayout(a);
        stripBox.setOrientation(LinearLayout.VERTICAL);
        stripBox.setBackground(MainActivity.round(MainActivity.CARD, a.dp(18)));
        stripBox.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(2));
        LinearLayout sr = new LinearLayout(a);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        stripRead = a.text("", 16, MainActivity.TEXT, true);
        stripRead.setSingleLine(true);
        sr.addView(stripRead, new LinearLayout.LayoutParams(0, -2, 1f));
        stripBack = a.text("", 15, MainActivity.SUB, false);
        stripBack.setSingleLine(true);
        sr.addView(stripBack);
        stripBox.addView(sr);
        strip = new TripStrip(a);
        stripBox.addView(strip, new LinearLayout.LayoutParams(-1, a.dp(64)));
        stripBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = a.dp(8);
        col.addView(stripBox, sp);

        // Driving: what's left in the battery, in the same big figures as the trip.
        LinearLayout drive = new LinearLayout(a);
        drive.setOrientation(LinearLayout.VERTICAL);
        drive.setPadding(a.dp(4), a.dp(18), a.dp(8), 0);
        drive.addView(a.eyebrow(Words.t("trips_range")));
        Figures rf = new Figures(a);
        rf.setPadding(0, a.dp(8), 0, 0);
        TextView[] rPair = rf.add(Words.t("trips_km_left"), "888");
        rangeVal = rPair[0];
        rangeUnit = rPair[1];
        drive.addView(rf, new LinearLayout.LayoutParams(-1, -2));
        TextView rn = a.text(Words.t("trips_map_on_live"), 17, MainActivity.SUB, false);
        rn.setPadding(0, a.dp(12), 0, 0);
        drive.addView(rn);
        drive.setVisibility(View.GONE);
        rangeBox = drive;
        col.addView(drive, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    /** Words over the map, on a patch of the page's background so they read on any of it. */
    private TextView mapLabel(String s, float sp, int color) {
        TextView t = a.text(s, sp, color, false);
        t.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4));
        t.setBackground(MainActivity.round(0xE6121315, a.dp(10)));
        return t;
    }

    private TextView mapButton(String label, String spoken, Runnable r) {
        TextView t = a.text(label, label.length() <= 1 ? 24 : 15, MainActivity.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(a.dp(12), 0, a.dp(12), 0);
        t.setBackground(MainActivity.round(0xF02E2F33, a.dp(14)));
        t.setClickable(true);
        t.setContentDescription(spoken);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    /** The legend: each shade of the line in words (DESIGN.md: a state is a word, not only a colour). */
    private View legend() {
        LinearLayout l = new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(a.dp(10), a.dp(6), a.dp(12), a.dp(6));
        l.setBackground(MainActivity.round(0xF01E1F22, a.dp(12)));
        int[] c = {RouteMap.EASY_C, RouteMap.HARD_C, MainActivity.GREEN};
        String[] w = {Words.t("map_easy"), Words.t("map_hard"), Words.t("map_back")};
        for (int i = 0; i < 3; i++) {
            View dot = new View(a);
            dot.setBackground(MainActivity.round(c[i], a.dp(5)));
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(a.dp(10), a.dp(10));
            dp.leftMargin = i == 0 ? 0 : a.dp(12);
            dp.rightMargin = a.dp(6);
            l.addView(dot, dp);
            l.addView(a.text(w[i], 14, MainActivity.TEXT, false));
        }
        return l;
    }

    /** The map for the picked drive, with the day's other drives under it. Parked only. */
    private void showMap(Trips.Trip t) {
        if (map != null) map.close();
        map = null;
        mapBox.removeAllViews();
        mapBox.addView(mapNote, new FrameLayout.LayoutParams(-1, -1));
        stripBox.setVisibility(View.GONE);
        File dir = NagService.routesDir(a);
        List<Routes.Point> route = t == null ? new ArrayList<>() : Routes.between(dir, t.start, t.end);
        if (route.size() < 2) {
            mapNote.setText(Words.t(!NagService.routesOn(a) ? "trips_no_map_off" : t == null ? "trips_no_map_day" : "trips_no_map"));
            mapNote.setVisibility(View.VISIBLE);
            return;
        }
        mapNote.setVisibility(View.GONE);
        List<List<Routes.Point>> others = new ArrayList<>();
        if (day != null) for (TripDays.Item i : day.items) {
            if (i.kind != TripDays.DRIVE || i.trip == t) continue;
            List<Routes.Point> o = Routes.between(dir, i.trip.start, i.trip.end);
            if (o.size() >= 2) others.add(o);
        }
        offline = mapLabel(Words.t("route_offline"), 15, MainActivity.TEXT);
        offline.setVisibility(View.GONE);
        final TextView off = offline;
        RouteMap.mobileOk = NagService.mapMobile(a);
        map = new RouteMap(a, route, yes -> off.setVisibility(yes ? View.VISIBLE : View.GONE));
        map.setOthers(others);
        map.setContentDescription(Words.t("route_map_spoken"));
        mapBox.addView(map, new FrameLayout.LayoutParams(-1, -1));

        if (map.hasPower()) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            lp.leftMargin = a.dp(10);
            lp.topMargin = a.dp(10);
            mapBox.addView(legend(), lp);
        }
        LinearLayout zoom = new LinearLayout(a);
        zoom.setOrientation(LinearLayout.VERTICAL);
        final RouteMap m = map;
        zoom.addView(mapButton("+", Words.t("route_zoom_in"), () -> m.zoomBy(1)), new LinearLayout.LayoutParams(a.dp(52), a.dp(52)));
        LinearLayout.LayoutParams zo = new LinearLayout.LayoutParams(a.dp(52), a.dp(52));
        zo.topMargin = a.dp(8);
        zoom.addView(mapButton("−", Words.t("route_zoom_out"), () -> m.zoomBy(-1)), zo);
        FrameLayout.LayoutParams zp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        zp.rightMargin = a.dp(10);
        zp.topMargin = a.dp(10);
        mapBox.addView(zoom, zp);

        LinearLayout full = new LinearLayout(a);
        full.setGravity(Gravity.CENTER_VERTICAL);
        full.setPadding(a.dp(12), 0, a.dp(14), 0);
        full.setBackground(MainActivity.round(0xF02E2F33, a.dp(14)));
        Glyph g = new Glyph(a, Glyph.EXPAND);
        g.setColor(MainActivity.TEXT);
        full.addView(g, new LinearLayout.LayoutParams(a.dp(20), a.dp(20)));
        TextView ft = a.text(Words.t("route_full_map"), 15, MainActivity.TEXT, true);
        ft.setPadding(a.dp(8), 0, 0, 0);
        full.addView(ft);
        full.setClickable(true);
        full.setContentDescription(Words.t("route_full_map"));
        full.setOnClickListener(v -> openMap(t));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(-2, a.dp(48), Gravity.BOTTOM | Gravity.START);
        fp.leftMargin = a.dp(10);
        fp.bottomMargin = a.dp(10);
        mapBox.addView(full, fp);

        // top left, under the legend: at the bottom it sat over the start of the route
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        op.leftMargin = a.dp(10);
        op.topMargin = a.dp(map.hasPower() ? 54 : 10);
        op.rightMargin = a.dp(72);   // clear of + and −
        mapBox.addView(offline, op);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cp.rightMargin = a.dp(10);
        cp.bottomMargin = a.dp(10);
        mapBox.addView(mapLabel(RouteMap.CREDIT, 12, MainActivity.SUB), cp);

        if (map.hasPower()) {
            final List<Routes.Point> r = route;
            float back = Routes.regenKwh(route);
            stripBack.setText(Float.isNaN(back) ? "" : Words.f("trip_regen_back", Trips.one(back)));
            strip.set(route, Trips.km(t.km) + " " + Words.t("unit_km"), i -> {
                m.setMarker(i);
                Routes.Point q = r.get(i);
                String kmh = Float.isNaN(q.kmh) ? "–" : String.valueOf(Math.round(q.kmh));
                String kw = Float.isNaN(q.kw) ? "–" : String.valueOf(Math.round(Math.abs(q.kw)));
                stripRead.setText(Words.f(!Float.isNaN(q.kw) && q.kw < 0 ? "trip_strip_at_back" : "trip_strip_at",
                        Trips.clock(q.wall, cal), kmh, Units.miles() ? Words.t("unit_mph") : Words.t("unit_kmh"), kw));
            });
            stripBox.setVisibility(View.VISIBLE);
        }
    }

    /** Parked only, like the settings: a map is something to look at, not to drive by. */
    private void openMap(Trips.Trip t) {
        Trips.Reading r = NagService.live;
        if (r != null && r.moving()) return;
        RouteActivity.open(a, t.start, t.end, Trips.day(t.start, System.currentTimeMillis(), cal) + "  "
                + Trips.clock(t.start, cal) + " → " + Trips.clock(t.end, cal), rowKm(t) + "  ·  " + Trips.duration(t.min));
    }

    // ---- Totals: what used to share the page with the trip

    private View buildTotalsLeft() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        sumsView = buildSums();
        col.addView(sumsView, new LinearLayout.LayoutParams(-1, -2));
        // FBT year log (PR #97): Australian cars only, off by default. Kept in plain sight here,
        // not in the settings: it's what a novated lease needs at tax time.
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = a.dp(10);
        View fbt = buildFbtRow();
        fbt.setBackground(MainActivity.round(MainActivity.CARD, a.dp(18)));
        col.addView(fbt, flp);
        ScrollView sv = new ScrollView(a);   // short screens: scroll rather than clip
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    private View sumsView;

    // ---- the trip settings (behind the button on the bar)

    private Toggle mobileToggle;
    private TextView mobileWord, mobileSub;
    private View mobileRow;

    private void settings() {
        recToggle = new Toggle(a);
        recWord = a.text("", 14, MainActivity.SUB, true);
        View recRow = switchRow(Words.t("trips_record"), a.text(Words.t("trips_record_sub"), 13, MainActivity.SUB, false),
                recWord, recToggle);
        recToggle.setOn(NagService.tripsOn(a), false);
        recWord.setText(Words.t(recToggle.isOn() ? "on" : "off"));
        recToggle.setOnChange(on -> {
            prefs().edit().putBoolean(NagService.KEY_TRIPS, on).apply();
            recWord.setText(Words.t(on ? "on" : "off"));
            NagService.sync(a);
            shownVersion = -1;
            render();
        });

        mapToggle = new Toggle(a);
        mapWord = a.text("", 14, MainActivity.SUB, true);
        mapSub = a.text("", 13, MainActivity.SUB, false);
        View mapRow = switchRow(Words.t("trips_map"), mapSub, mapWord, mapToggle);
        mapToggle.setOn(NagService.routesOn(a), false);
        mapToggle.setOnChange(on -> {
            if (!on) {
                mapOff();
                return;
            }
            mapToggle.setOn(false, false);   // stays off until the yes
            askMap();
        });

        mobileToggle = new Toggle(a);
        mobileWord = a.text("", 14, MainActivity.SUB, true);
        mobileSub = a.text("", 13, MainActivity.SUB, false);
        mobileRow = switchRow(Words.t("trips_mobile"), mobileSub, mobileWord, mobileToggle);
        mobileToggle.setOn(NagService.mapMobile(a), false);
        mobileToggle.setOnChange(on -> {
            prefs().edit().putBoolean(NagService.KEY_MAP_MOBILE, on).apply();
            RouteMap.mobileOk = on;
            if (on) NagService.liftDataBlockSoon(a, true);
            settingsWords();
        });
        settingsWords();

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(recRow);
        box.addView(mapRow);
        box.addView(mobileRow);
        LinearLayout bk = new LinearLayout(a);
        bk.setGravity(Gravity.CENTER_VERTICAL);
        bk.setPadding(a.dp(16), a.dp(6), 0, a.dp(6));
        LinearLayout bt = new LinearLayout(a);
        bt.setOrientation(LinearLayout.VERTICAL);
        bt.addView(a.text(Words.t("trips_backup"), 15, MainActivity.TEXT, true));
        TextView bs = a.text(Words.t("trips_backup_sub"), 13, MainActivity.SUB, false);
        bs.setPadding(0, a.dp(1), a.dp(12), 0);
        bt.addView(bs);
        bk.addView(bt, new LinearLayout.LayoutParams(0, -2, 1f));
        bk.addView(a.btn(Words.t("trips_backup_btn"), this::backup), new LinearLayout.LayoutParams(-2, a.dp(52)));
        box.addView(bk);
        settingsSheet = new Sheet(a, Words.t("trips_settings")).view(box);
        settingsSheet.button(Words.t("btn_done"), true, null).onDismiss(() -> {
            settingsSheet = null;
            recToggle = mapToggle = mobileToggle = null;
        }).show();
    }

    private Sheet settingsSheet;

    private void settingsWords() {
        Trips.Reading r = NagService.live;
        boolean moving = r != null && r.moving();
        if (mapToggle != null) {
            boolean map = NagService.routesOn(a);
            mapToggle.setOn(map, false);
            mapWord.setText(Words.t(map ? "on" : "off"));
            mapSub.setText(Words.t(!map ? "trips_map_sub" : a.getSystemService(android.location.LocationManager.class)
                    .isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ? "trips_map_sub_on" : "trips_map_gps_off"));
            boolean mapLocked = moving || !NagService.tripsOn(a);   // no trips, nothing to map
            mapToggle.setEnabled(!mapLocked);
            ((View) mapToggle.getParent()).setAlpha(mapLocked ? 0.6f : 1f);
            ((View) mapToggle.getParent()).setEnabled(!mapLocked);
            mobileRow.setVisibility(map ? View.VISIBLE : View.GONE);
        }
        if (recToggle != null) {
            recToggle.setEnabled(!moving);
            ((View) recToggle.getParent()).setAlpha(moving ? 0.6f : 1f);
            ((View) recToggle.getParent()).setEnabled(!moving);
        }
        if (mobileToggle != null) {
            boolean on = mobileToggle.isOn();
            mobileWord.setText(Words.t(on ? "on" : "off"));
            mobileSub.setText(Words.t(on ? "trips_mobile_sub" : "trips_mobile_sub_off"));
        }
    }

    // ---- #106 Back up to your phone: the same file the remover saves, handed over the Wi-Fi

    private ReportServer backupServer;
    private Sheet backupSheet;
    private boolean backupBusy;

    /** Bumped when the backup box closes (or the screen is left): a backup still being made
     *  for an older one stops its server instead of showing it. */
    private int backupToken;

    private void backup() {
        if (backupBusy) return;
        backupBusy = true;
        final int tok = backupToken;
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            String err = null;
            ReportServer srv = null;
            List<String> ips = new ArrayList<>();
            try {
                byte[] text = SettingsBackup.saveNow(app).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                File csv = new File(app.getExternalFilesDir(null), "trips.csv");
                byte[] csvBytes = csv.isFile() ? java.nio.file.Files.readAllBytes(csv.toPath()) : new byte[0];
                ips = ReportServer.addresses();
                if (!ips.isEmpty()) {
                    String html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                            + "<title>Nag Killer backup</title><body style='font:17px/1.5 sans-serif;max-width:36em;margin:1.5em auto;padding:0 1em'>"
                            + "<h2 style='font-weight:500'>" + esc(Words.t("backup_page_title")) + "</h2>"
                            + "<p><a href='/" + SettingsFile.NAME + "' style='font-size:20px'>" + esc(Words.t("backup_page_file")) + "</a></p>"
                            + "<p>" + esc(Words.t("backup_page_keep")) + "</p>"
                            + "<p>" + esc(Words.t("backup_page_restore")) + "</p>"
                            + (csvBytes.length > 0 ? "<p><a href='/trips.csv'>" + esc(Words.t("backup_page_csv")) + "</a></p>" : "")
                            + "</body>";
                    srv = new ReportServer(html, csvBytes).file("/" + SettingsFile.NAME, "text/plain; charset=utf-8", text);
                    if (!srv.start()) srv = null;
                }
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final String fErr = err;
            final ReportServer fSrv = srv;
            final List<String> fIps = ips;
            a.runOnUiThread(() -> showBackup(tok, fErr, fSrv, fIps));
        }, "naglab-backup").start();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void showBackup(int tok, String err, ReportServer srv, List<String> ips) {
        backupBusy = false;
        if (tok != backupToken || a.isFinishing() || a.isDestroyed()) {
            if (srv != null) srv.stop();
            return;
        }
        closeBackup();
        backupServer = srv;
        Sheet sh = new Sheet(a, Words.t("backup_title"));
        if (err != null) {
            sh.text(Words.f("batt_report_failed", err));
        } else if (srv != null) {
            sh.text(Words.t("batt_report_open_wifi")).big("http://" + ips.get(0) + ":" + ReportServer.PORT);
            sh.note(Words.t("backup_keep"));
        } else {
            sh.text(Words.f("backup_no_wifi", SettingsFile.NAME));
        }
        sh.note(Words.t("backup_restore"));
        backupSheet = sh;
        sh.button(Words.t("btn_done"), true, null).onDismiss(() -> {
            if (backupServer != null) backupServer.stop();
            backupServer = null;
            backupSheet = null;
        }).show();
    }

    private void closeBackup() {
        backupToken++;
        if (backupSheet != null) backupSheet.dismiss();
        if (backupServer != null) backupServer.stop();
        backupServer = null;
        backupSheet = null;
    }

    /** A setting's name with a line under it, On or Off, and its switch. */
    private View switchRow(String name, TextView sub, TextView word, Toggle toggle) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(a.dp(16), 0, 0, 0);
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(a.text(name, 15, MainActivity.TEXT, true));
        sub.setPadding(0, a.dp(1), a.dp(12), 0);
        t.addView(sub);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        word.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(a.dp(64), -2);
        wp.rightMargin = a.dp(8);
        row.addView(word, wp);
        toggle.setLabel(name);
        row.addView(toggle, new LinearLayout.LayoutParams(a.dp(56), a.dp(30)));
        row.setMinimumHeight(a.dp(56));
        row.setOnClickListener(x -> toggle.flip());
        return row;
    }

    // ---- Map my trips (Routes): location is only read after a yes here, with what it means said first
    /** UI thread: location access is being asked of the car. */
    private boolean mapGranting;

    private void askMap() {
        new Sheet(a, Words.t("trips_map_ask"))
                .text(Words.t("trips_map_ask_text"))
                .note(Words.t("trips_map_ask_stays"))
                .note(Words.t("trips_map_ask_osm"))
                .button(Words.t("btn_not_now"), false, null)
                .button(Words.t("trips_map_yes"), true, this::mapOn)
                .show();
    }

    private void mapOn() {
        if (mapGranting) return;
        mapGranting = true;
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            final boolean ok = SavedWifi.allowed(app) || HelperSetup.grantLocation(app);
            if (ok) app.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(NagService.KEY_ROUTES, true).apply();
            a.runOnUiThread(() -> {
                mapGranting = false;
                if (a.isFinishing() || a.isDestroyed()) return;
                if (mapToggle != null) mapToggle.setOn(ok, true);
                if (ok) NagService.liftDataBlockSoon(a, true);
                if (settingsSheet != null) settingsWords();
                shownVersion = -1;
                render();
                if (!ok) new Sheet(a, Words.t("trips_map")).text(Words.t("trips_map_denied"))
                        .button(Words.t("btn_ok"), true, null).show();
            });
        }, "naglab-map-grant").start();
    }

    private void mapOff() {
        prefs().edit().putBoolean(NagService.KEY_ROUTES, false).apply();
        render();
        if (!Routes.any(NagService.routesDir(a))) return;
        new Sheet(a, Words.t("trips_map_delete")).text(Words.t("trips_map_delete_text"))
                .button(Words.t("trips_map_delete_no"), false, null)
                .button(Words.t("trips_map_delete_yes"), true, () -> {
                    Routes.clear(NagService.routesDir(a));
                    RouteMap.clear(a);
                    shownVersion = -1;
                    render();
                }).show();
    }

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
    private TextView sumKmUnit, sumKwhUnit, sumEffUnit, taxBtn;
    private View resetBtn;
    /** The fourth tab: the FBT year log. */
    static final int FBT = 3;
    private TripSums.Sum[] sums;

    private View buildSums() {
        sumTab = Math.max(0, Math.min(FBT, prefs().getInt(KEY_SUM_TAB, 0)));
        LinearLayout card = a.card();
        card.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(12));
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout seg = new LinearLayout(a);
        seg.setGravity(Gravity.CENTER_VERTICAL);
        sumTabs = new TextView[4];   // by TripSums.START/CHARGE/LIFE, laid out in TripSums.ORDER, then FBT
        int[] order = {TripSums.ORDER[0], TripSums.ORDER[1], TripSums.ORDER[2], FBT};
        for (final int which : order) {
            TextView t = a.text(which == FBT ? Words.t("fbt_tab") : sumName(which), 15, MainActivity.SUB, true);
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
        resetBtn = reset;
        // On the FBT year tab the same place holds Tax time: nothing there resets.
        taxBtn = a.text(Words.t("fbt_tax"), 15, MainActivity.TEXT, true);
        taxBtn.setGravity(Gravity.CENTER);
        taxBtn.setSingleLine(true);
        taxBtn.setPadding(a.dp(14), 0, a.dp(14), 0);
        taxBtn.setBackground(a.buttonBg(MainActivity.RAISED, MainActivity.LINE, MainActivity.RAISED, a.dp(8), 0));
        taxBtn.setClickable(true);
        taxBtn.setOnClickListener(v -> taxTime());
        taxBtn.setVisibility(View.GONE);
        top.addView(taxBtn, new LinearLayout.LayoutParams(-2, a.dp(48)));
        card.addView(top);

        LinearLayout five = new LinearLayout(a);
        five.setPadding(a.dp(8), a.dp(4), 0, 0);
        // km and kWh get a little more: Long term runs to four figures ("3,412")
        TextView[] k = sumCell(five, Words.t("unit_km"), 1.1f);
        sumKm = k[0];
        sumKmUnit = k[1];
        TextView[] t = sumCell(five, Words.t("unit_min"), 1.05f);
        sumTime = t[0];
        sumTimeUnit = t[1];
        TextView[] kw = sumCell(five, "kWh", 1f);   // pama84: kWh on all three
        sumKwh = kw[0];
        sumKwhUnit = kw[1];
        TextView[] ef = sumCell(five, Words.t("unit_kwh_100km"), 1.15f);
        sumEff = ef[0];
        sumEffUnit = ef[1];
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

    // ---- FBT year log (reworked from m1ckyb's PR #97; the counting is in FbtYear)

    /** Australian car? Read from the car's own region once (getprop, off the main thread);
     *  null until known, and then the switch stays hidden. Scenes set it directly. */
    static volatile Boolean auCar;
    private View fbtRow;
    private Toggle fbtToggle;
    private TextView fbtWord;
    private static final java.util.TimeZone TZ() {
        return java.util.TimeZone.getDefault();
    }

    private boolean fbtShown() {
        return Boolean.TRUE.equals(auCar) && prefs().getBoolean(FbtYear.KEY_ON, false);
    }

    private View buildFbtRow() {
        LinearLayout rr = new LinearLayout(a);
        rr.setGravity(Gravity.CENTER_VERTICAL);
        rr.setPadding(a.dp(16), 0, 0, 0);
        LinearLayout rt = new LinearLayout(a);
        rt.setOrientation(LinearLayout.VERTICAL);
        rt.addView(a.text(Words.t("fbt_switch"), 15, MainActivity.TEXT, true));
        TextView rs = a.text(Words.t("fbt_switch_sub"), 13, MainActivity.SUB, false);
        rs.setPadding(0, a.dp(1), a.dp(12), 0);
        rt.addView(rs);
        rr.addView(rt, new LinearLayout.LayoutParams(0, -2, 1f));
        // the same On/Off word and switch as Record trips under it, so the two line up
        fbtWord = a.text("", 14, MainActivity.SUB, true);
        fbtWord.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fw = new LinearLayout.LayoutParams(a.dp(64), -2);
        fw.rightMargin = a.dp(8);
        rr.addView(fbtWord, fw);
        fbtToggle = new Toggle(a);
        fbtToggle.setLabel(Words.t("fbt_switch"));
        rr.addView(fbtToggle, new LinearLayout.LayoutParams(a.dp(56), a.dp(30)));
        rr.setMinimumHeight(a.dp(56));
        rr.setOnClickListener(x -> fbtToggle.flip());
        fbtToggle.setOn(prefs().getBoolean(FbtYear.KEY_ON, false), false);
        fbtWord.setText(Words.t(fbtToggle.isOn() ? "on" : "off"));
        fbtToggle.setOnChange(on -> {
            fbtWord.setText(Words.t(on ? "on" : "off"));
            fbtSwitched(on);
        });
        fbtRow = rr;
        rr.setVisibility(Boolean.TRUE.equals(auCar) ? View.VISIBLE : View.GONE);
        if (auCar == null) {
            new Thread(() -> {
                boolean au = FbtYear.australian(CarReport.prop("persist.sys.area_prefix"),
                        CarReport.prop("persist.sys.byd.countrycode"));
                auCar = au;
                a.runOnUiThread(() -> {
                    if (fbtRow != null) fbtRow.setVisibility(au ? View.VISIBLE : View.GONE);
                    sumTab = Math.max(0, Math.min(FBT, prefs().getInt(KEY_SUM_TAB, 0)));   // FBT tab kept if it was open
                    showSums();
                });
            }, "naglab-region").start();
        }
        return rr;
    }

    private FbtYear.State fbtState() {
        return FbtYear.State.load(prefs().getString(FbtYear.KEY_STATE, null));
    }

    private void saveFbt(FbtYear.State st) {
        prefs().edit().putString(FbtYear.KEY_STATE, st.save()).apply();
    }

    private void fbtSwitched(boolean on) {
        android.content.SharedPreferences.Editor e = prefs().edit().putBoolean(FbtYear.KEY_ON, on);
        if (on) {
            sumTab = FBT;
            e.putInt(KEY_SUM_TAB, FBT);
        } else if (sumTab == FBT) {
            sumTab = 0;
            e.putInt(KEY_SUM_TAB, 0);
        }
        e.apply();
        FbtYear.State st = fbtState();
        if (on && !st.started()) {
            Trips.Reading r = NagService.live;
            if (r != null && FbtYear.look(st, System.currentTimeMillis(), r.odo, TZ())) saveFbt(st);
        }
        showSums();
        // Switched on after 1 April: the car never saw that day's reading, so ask for it.
        if (on && st.started() && st.source == FbtYear.INSTALL) askApril();
    }

    private static String whole(float v) {
        return String.format(java.util.Locale.US, "%,.0f", v);
    }

    private static String dayMonth(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        String[] m = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
        return cal.get(Calendar.DAY_OF_MONTH) + " " + m[cal.get(Calendar.MONTH)];
    }

    private void showFbt(long now) {
        FbtYear.State st = fbtState();
        int target = prefs().getInt(FbtYear.KEY_TARGET, 0);
        Trips.Reading r = NagService.live;
        FbtYear.View v = FbtYear.view(st, now, r == null ? Float.NaN : r.odo, target, TZ());
        boolean est = v != null && target > 0;
        ((View) sumSpeed.getParent()).setVisibility(View.GONE);
        ((View) sumEff.getParent()).setVisibility(est ? View.VISIBLE : View.GONE);
        sumKmUnit.setText(Words.t("unit_km"));
        sumNote.setTextColor(MainActivity.SUB);
        if (v == null) {
            for (TextView t : new TextView[]{sumKm, sumTime, sumKwh}) t.setText("–");
            sumTimeUnit.setText(Words.t("fbt_odometer"));
            sumKwhUnit.setText(Words.t("fbt_days_left"));
            sumNote.setText(Words.t("fbt_waiting"));
            return;
        }
        sumKm.setText(whole(v.km));
        if (est) {
            sumTime.setText(whole(Math.max(0, v.left)));
            sumTimeUnit.setText(Words.t("fbt_km_left"));
            sumKwh.setText(whole(v.perMonth));
            sumKwhUnit.setText(Words.t("fbt_a_month"));
            sumEff.setText(String.valueOf(v.daysLeft));
            sumEffUnit.setText(Words.t("fbt_days_left"));
        } else {
            sumTime.setText(whole(v.odoNow));
            sumTimeUnit.setText(Words.t("fbt_odometer"));
            sumKwh.setText(String.valueOf(v.daysLeft));
            sumKwhUnit.setText(Words.t("fbt_days_left"));
        }
        TextView[] values = {sumKm, sumTime, sumKwh, sumEff};
        int longest = 0;
        for (TextView t : values) longest = Math.max(longest, t.length());
        for (TextView t : values) t.setTextSize(longest >= 6 ? 23 : 28);

        String first = v.source == FbtYear.INSTALL ? Words.f("fbt_since_on", dayMonth(v.from, cal))
                : Words.f("fbt_since", dayMonth(v.from, cal), whole(v.startOdo));
        cal.setTimeInMillis(v.end - 1);
        String until = Words.f("fbt_until", "31 Mar " + cal.get(Calendar.YEAR));
        String second;
        switch (v.verdict) {
            case FbtYear.ON_PLAN: second = Words.f("fbt_on_plan", whole(target)); break;
            case FbtYear.UNDER: second = Words.f("fbt_under", whole(-v.ahead)); break;
            case FbtYear.AHEAD: second = Words.f("fbt_ahead", whole(v.ahead)); break;
            case FbtYear.OVER: second = Words.f("fbt_over", whole(target), whole(v.km - v.allowance)); break;
            default: second = v.source == FbtYear.INSTALL ? Words.t("fbt_add_april") : until;
        }
        android.text.SpannableString sp = new android.text.SpannableString(first + "\n" + second);
        if (v.attention()) {   // orange only when it needs a look, and the line says why in words
            sp.setSpan(new android.text.style.ForegroundColorSpan(MainActivity.ACCENT_TEXT), first.length() + 1,
                    sp.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sumNote.setText(sp);
    }

    /** Tax time: the year's figures, saved on the car and served to a phone while the box is up. */
    private ReportServer taxServer;
    private Sheet taxSheet;
    private boolean taxBusy;

    private void taxTime() {
        if (taxBusy) return;
        final long now = System.currentTimeMillis();
        final FbtYear.State st = fbtState();
        final int target = prefs().getInt(FbtYear.KEY_TARGET, 0);
        Trips.Reading r = NagService.live;
        final FbtYear.View v = FbtYear.view(st, now, r == null ? Float.NaN : r.odo, target, TZ());
        if (v == null) {
            new Sheet(a, Words.t("fbt_tax")).text(Words.t("fbt_waiting"))
                    .button(Words.t("fbt_april_btn"), false, this::askApril)
                    .button(Words.t("btn_done"), true, null).show();
            return;
        }
        if (done == null) done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        final List<Trips.Trip> in = FbtYear.trips(done, v);
        final String text = FbtYear.summary(st, v, in.size(), now, TZ());
        final java.io.File dir = a.getExternalFilesDir(null);
        final String base = "fbt-" + FbtYear.label(v.year, TZ()).replace("–", "-");
        taxBusy = true;
        new Thread(() -> {
            String err = null;
            ReportServer srv = null;
            List<String> ips = new java.util.ArrayList<>();
            try {
                if (dir == null) throw new java.io.IOException("no storage");
                java.io.File txt = new java.io.File(dir, base + ".txt");
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(txt)) {
                    o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                java.io.File csv = new java.io.File(dir, base + "-trips.csv");
                Trips.exportCsv(in, csv, Calendar.getInstance());
                ips = ReportServer.addresses();
                if (!ips.isEmpty()) {
                    String html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                            + "<title>" + base + "</title><pre style='font:16px/1.5 sans-serif;white-space:pre-wrap'>"
                            + text.replace("&", "&amp;").replace("<", "&lt;")
                            + "</pre><p><a href='/trips.csv' style='font:18px sans-serif'>Trip list (CSV)</a></p>";
                    srv = new ReportServer(html, java.nio.file.Files.readAllBytes(csv.toPath()));
                    if (!srv.start()) srv = null;
                }
            } catch (Exception e) {
                err = String.valueOf(e.getMessage());
            }
            final String fErr = err;
            final ReportServer fSrv = srv;
            final List<String> fIps = ips;
            a.runOnUiThread(() -> showTax(st, v, base, fErr, fSrv, fIps));
        }, "naglab-fbt").start();
    }

    void showTax(FbtYear.State st, FbtYear.View v, String base, String err, ReportServer srv, List<String> ips) {
        taxBusy = false;
        if (a.isFinishing() || a.isDestroyed()) {
            if (srv != null) srv.stop();
            return;
        }
        closeTax();
        taxServer = srv;
        Sheet sh = new Sheet(a, Words.f("fbt_tax_title", FbtYear.label(v.year, TZ())));
        String src = Words.t(v.source == FbtYear.TYPED ? "fbt_src_typed" : v.source == FbtYear.AUTO ? "fbt_src_auto" : "fbt_src_install");
        StringBuilder lines = new StringBuilder(Words.f("fbt_tax_from", dayMonth(v.from, cal), whole(v.startOdo), src))
                .append('\n').append(Words.f("fbt_tax_now", whole(v.odoNow)))
                .append('\n').append(Words.f("fbt_tax_driven", whole(v.km)));
        if (v.target > 0) lines.append('\n').append(Words.f("fbt_target_line", whole(v.target), whole(Math.max(0, v.left))));
        FbtYear.Closed last = st.lastYear();
        if (last != null) {
            lines.append('\n').append(Words.f("fbt_last_year", FbtYear.label(last.year, TZ()), whole(last.km()),
                    whole(last.fromOdo), whole(last.toOdo)));
        }
        sh.text(lines.toString());
        if (err != null) {
            sh.text(Words.f("batt_report_failed", err));
        } else if (taxServer != null) {
            sh.text(Words.t("batt_report_open_wifi")).big("http://" + ips.get(0) + ":" + ReportServer.PORT);
        } else {
            sh.note(Words.f("fbt_saved", base + ".txt"));
        }
        sh.note(Words.t("fbt_disclaimer"));
        taxSheet = sh;
        sh.button(Words.t("fbt_april_btn"), false, this::askApril)
                .button(Words.t("fbt_target_btn"), false, this::askTarget)
                .button(Words.t("btn_done"), true, null)
                .onDismiss(() -> {
                    if (taxServer != null) taxServer.stop();
                    taxServer = null;
                    taxSheet = null;
                }).show();
    }

    /** The box and its server go together: Done, or the screen left or turned (MainActivity.onPause). */
    void closeTax() {
        closeBackup();   // the backup box and its server too
        closeMap();
        if (taxSheet != null) taxSheet.dismiss();
        if (taxServer != null) taxServer.stop();
        taxServer = null;
        taxSheet = null;
    }

    /** A big figure with -/+ steps under it, no keyboard (typing waits for parking anyway). */
    private View stepper(final float[] val, final float lo, final float hi, int[] steps, final Runnable shown) {
        LinearLayout row = new LinearLayout(a);
        for (final int step : steps) {
            TextView b = a.text((step > 0 ? "+" : "−") + whole(Math.abs(step)), 18, MainActivity.TEXT, true);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(10)));
            b.setClickable(true);
            b.setOnClickListener(x -> {
                val[0] = Math.max(lo, Math.min(hi, val[0] + step));
                shown.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, a.dp(56), 1f);
            lp.leftMargin = row.getChildCount() == 0 ? 0 : a.dp(8);
            row.addView(b, lp);
        }
        return row;
    }

    void askApril() {
        final FbtYear.State st = fbtState();
        Trips.Reading r = NagService.live;
        float now = r != null && FbtYear.goodOdo(r.odo) ? r.odo : st.lastOdo;
        final float hi = FbtYear.goodOdo(now) ? now : 2_000_000f;
        final float[] val = {st.source == FbtYear.TYPED && st.started() ? st.odo : (FbtYear.goodOdo(now) ? Math.round(now) : 0)};
        final TextView big = a.text("", 56, MainActivity.TEXT, false);
        big.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        big.setGravity(Gravity.CENTER);
        final Runnable shown = () -> big.setText(whole(val[0]) + " " + Words.t("unit_km"));
        shown.run();
        Sheet sh = new Sheet(a, Words.t("fbt_april_title")).text(Words.t("fbt_april_text")).view(big)
                .view(stepper(val, 0, hi, new int[]{-1000, -100, -1, 1, 100, 1000}, shown));
        sh.button(Words.t("fbt_from_today"), false, null)
                .button(Words.t("btn_save"), true, () -> {
                    FbtYear.State s2 = fbtState();
                    FbtYear.typed(s2, Math.round(val[0]), System.currentTimeMillis(), TZ());
                    saveFbt(s2);
                    showSums();
                }).show();
    }

    void askTarget() {
        int t = prefs().getInt(FbtYear.KEY_TARGET, 0);
        final float[] val = {t > 0 ? t : 15_000};
        final TextView big = a.text("", 56, MainActivity.TEXT, false);
        big.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        big.setGravity(Gravity.CENTER);
        final Runnable shown = () -> big.setText(whole(val[0]) + " " + Words.t("unit_km"));
        shown.run();
        new Sheet(a, Words.t("fbt_target_title")).text(Words.t("fbt_target_text")).view(big)
                .view(stepper(val, 1_000, 200_000, new int[]{-1000, -100, 100, 1000}, shown))
                .button(Words.t("fbt_no_target"), false, () -> {
                    prefs().edit().remove(FbtYear.KEY_TARGET).apply();
                    showSums();
                })
                .button(Words.t("btn_save"), true, () -> {
                    prefs().edit().putInt(FbtYear.KEY_TARGET, Math.round(val[0])).apply();
                    showSums();
                }).show();
    }

    private void updateSums(Trips.Trip cur, Trips.Reading r) {
        if (done == null) done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        sums = TripSums.of(done, cur, r, TripSums.Reset.parse(prefs().getString(KEY_RESET_START, null)),
                TripSums.Reset.parse(prefs().getString(KEY_RESET_CHARGE, null)),
                TripSums.Reset.parse(prefs().getString(KEY_RESET_LIFE, null)));
        showSums();
    }

    private void showSums() {
        if (sums == null) return;
        long now = System.currentTimeMillis();
        boolean fbt = fbtShown();
        if (sumTab == FBT && !fbt) sumTab = 0;
        sumTabs[FBT].setVisibility(fbt ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 4; i++) {
            boolean on = i == sumTab;
            sumTabs[i].setTextColor(on ? MainActivity.TEXT : MainActivity.SUB);
            sumTabs[i].setBackground(on ? MainActivity.round(MainActivity.RAISED, a.dp(14)) : null);
            sumTabs[i].setContentDescription(sumTabs[i].getText() + (on ? ", " + Words.t("selected") : ""));
        }
        boolean fbtTab = sumTab == FBT;
        resetBtn.setVisibility(fbtTab ? View.GONE : View.VISIBLE);
        taxBtn.setVisibility(fbtTab ? View.VISIBLE : View.GONE);
        for (TextView c : new TextView[]{sumTime, sumKwh, sumEff, sumSpeed}) ((View) c.getParent()).setVisibility(View.VISIBLE);
        if (fbtTab) {
            showFbt(now);
            return;
        }
        sumKmUnit.setText(Words.t("unit_km"));
        sumKwhUnit.setText("kWh");
        sumEffUnit.setText(Words.t("unit_kwh_100km"));
        sumNote.setTextColor(MainActivity.SUB);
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
    private TextView periodStats, periodSaving;

    /** Week | Month | Year: the bars, the totals and the petrol line (Totals, right). */
    private View buildPeriodCard() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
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
        week.addView(wh);
        // its own line under Week | Month | Year: Totals is half the page, too narrow for both
        weekSum.setPadding(a.dp(8), a.dp(8), 0, 0);
        week.addView(weekSum);
        bars = new WeekBars(a);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, a.dp(a.portrait ? 124 : 88));
        bl.topMargin = a.dp(8);
        week.addView(bars, bl);
        periodStats = a.text("", 17, MainActivity.SUB, false);
        periodStats.setPadding(a.dp(8), a.dp(8), 0, 0);
        periodStats.setMaxLines(2);
        week.addView(periodStats);
        // The money line gets its own, brighter line: it is the one people look for.
        periodSaving = a.text("", 19, MainActivity.TEXT, true);
        periodSaving.setPadding(a.dp(8), a.dp(6), 0, a.dp(4));
        periodSaving.setMaxLines(2);
        periodSaving.setVisibility(View.GONE);
        week.addView(periodSaving);

        col.addView(week, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    // ---- the day's list

    /** The drive shown on the right; null = the day's last (or the one in progress). */
    private Trips.Trip picked;
    private View pickedRow;

    /** A drive in the list was tapped. Parked only (a map is to look at, not to drive by); the
     *  same row again goes back to the day's last drive. */
    private void pick(Trips.Trip t, View row) {
        Trips.Reading r = NagService.live;
        if (r != null && r.moving()) return;
        if (picked != null && picked.start == t.start) {
            unpick();
            render();
            return;
        }
        unmark();
        picked = t;
        mark(row);
        render();
    }

    private void unpick() {
        picked = null;
        unmark();
    }

    private void mark(View row) {
        pickedRow = row;
        row.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(16)));
    }

    private void unmark() {
        if (pickedRow != null) pickedRow.setBackground(a.ripple());
        pickedRow = null;
    }

    /** The drive the right side is about: the one tapped, else the day's last (or this one). */
    private Trips.Trip shownTrip() {
        Trips.Trip p = day == null ? null : day.find(picked);
        if (p != null) return p;
        return day == null ? null : day.lastDrive();
    }

    /** A drive in the day's list: when (the day is the list's heading), how long and the
     *  battery (#104: \"36% → 11%, 25% used\"), the km and the energy. */
    private View tripRow(Trips.Trip t, boolean current) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(24), a.dp(6), a.dp(12), a.dp(6));
        r.setMinimumHeight(a.dp(72));

        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        String startClock = Trips.clock(t.start, cal).replace(' ', '\u00A0');
        String endClock = (!current && t.end > t.start) ? Trips.clock(t.end, cal).replace(' ', '\u00A0') : "";
        boolean hasRange = !endClock.isEmpty() && !endClock.equals(startClock);
        String when = (hasRange ? startClock + " → " + endClock : startClock) + (current ? "  ·  " + Words.t("trips_now") : "");
        TextView whenView = a.text(when, 19, MainActivity.TEXT, true);
        whenView.setSingleLine(true);
        if (t.driver > 0 && Drivers.two(a)) {
            // Who drove: a small badge in their colour before the time (#71).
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
        TextView s = a.text(rowSub(t), 16, MainActivity.SUB, false);
        s.setPadding(0, a.dp(3), 0, 0);
        l.addView(s);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout rr = new LinearLayout(a);
        rr.setOrientation(LinearLayout.VERTICAL);
        rr.setGravity(Gravity.END);
        rr.setPadding(a.dp(12), 0, 0, 0);
        TextView kmT = a.text(rowKm(t), 24, MainActivity.TEXT, true);
        kmT.setGravity(Gravity.END);
        kmT.setSingleLine(true);
        rr.addView(kmT, new LinearLayout.LayoutParams(-1, -2));
        TextView es = a.text(rowRight(t), 16, MainActivity.SUB, false);
        es.setGravity(Gravity.END);
        rr.addView(es);
        r.addView(rr);
        float e = t.efficiency();
        String spoken = Words.f("trips_row_spoken", Trips.day(t.start, System.currentTimeMillis(), cal) + " " + when,
                Trips.km(t.km), Trips.duration(t.min)) + (Float.isNaN(e) ? "" : ", " + Words.f("trips_eff_spoken", Trips.one(e)));
        int used = TripDays.used(t);
        if (used >= 0) spoken += ", " + Words.f("trips_used", used);
        r.setContentDescription(spoken);
        // The arrow sits in the row's own margin: there's a map behind this one.
        TextView chev = a.text(Routes.has(NagService.routesDir(a), t.start, t.end) ? "\u203A" : "", 22, MainActivity.SUB, false);
        chev.setGravity(Gravity.END);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(chev, new LinearLayout.LayoutParams(a.dp(18), -2));
        r.setBackground(a.ripple());
        r.setOnClickListener(v -> pick(t, r));
        Trips.Trip shown = shownTrip();
        if (shown != null && shown.start == t.start) mark(r);   // the list was rebuilt
        if (current) liveRow = new LiveRow(r, when, s, kmT, es);
        return r;
    }

    /** Car on, parked, going nowhere (#105): quieter than a drive, never a trip. */
    private View parkedRow(Trips.Trip t) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(24), a.dp(6), a.dp(30), a.dp(6));
        r.setMinimumHeight(a.dp(64));
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        String when = Trips.clock(t.start, cal).replace(' ', '\u00A0') + " → " + Trips.clock(t.end, cal).replace(' ', '\u00A0');
        l.addView(a.text(when + "  ·  " + Words.t("trips_parked_on"), 17, MainActivity.SUB, true));
        int used = TripDays.used(t);
        String sub = Trips.duration(t.min) + (used >= 0 ? "  ·  " + Words.f("trips_used", used) : "");
        TextView s = a.text(sub, 16, MainActivity.SUB, false);
        s.setPadding(0, a.dp(2), 0, 0);
        l.addView(s);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView k = a.text(Trips.one(t.kwh) + " kWh", 18, MainActivity.SUB, false);
        r.addView(k);
        r.setContentDescription(Words.f("trips_parked_spoken", Trips.duration(t.min), Trips.one(t.kwh)));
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
    }

    private static String rowSub(Trips.Trip t) {
        String sub = Trips.duration(t.min);
        if (t.socStart >= 0 && t.socEnd >= 0) {
            // An hour and up is too long to share the line: battery under it, no dot left hanging.
            sub += (t.min >= 60 ? "\n" : "  ·  ") + t.socStart + "%\u00A0→\u00A0" + t.socEnd + "%";
            int used = TripDays.used(t);
            if (used > 0) sub += ",\u00A0" + Words.f("trips_used", used).replace(' ', '\u00A0');
        }
        return sub;
    }

    private static String rowKm(Trips.Trip t) {
        return Trips.km(t.km) + " " + Words.t("unit_km");
    }

    private static String rowRight(Trips.Trip t) {
        float e = t.efficiency();
        boolean hasKwh = !Float.isNaN(t.kwh) && t.kwh > 0;
        if (hasKwh && !Float.isNaN(e)) return Trips.one(t.kwh) + " kWh  ·  " + Trips.one(e);
        if (hasKwh) return Trips.one(t.kwh) + " kWh";
        if (!Float.isNaN(e)) return Trips.one(e) + " " + Words.t("unit_kwh_100km");
        return " ";
    }

    private View chargeRow(Trips.Charge c) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(24), a.dp(8), a.dp(30), a.dp(8));
        r.setMinimumHeight(a.dp(52));
        String what = Words.f("trips_charged", c.socFrom, c.socTo);
        r.addView(a.text(what, 17, MainActivity.SUB, true), new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(a.text(c.measured() ? Trips.km(c.kwh()) + " kWh" : Words.f("trips_about_kwh", Trips.km(c.kwh())), 16, MainActivity.SUB, false));
        r.setContentDescription(Words.f("trips_charged_spoken", c.socFrom, c.socTo, Trips.km(c.kwh())));
        return r;
    }

    private void rebuildList(long now) {
        done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        Trips.Trip cur = NagService.tripNow;
        if (cur != null) cur.live = true;
        List<Trips.Trip> all = Trips.newestFirst(done, cur);
        List<Trips.Trip> parked = Trips.loadParked(new File(a.getFilesDir(), NagService.PARKED_FILE));
        days = TripDays.of(all, parked, Trips.charges(done, cur), cal, 45);
        day = dayStart == 0 ? (days.isEmpty() ? null : days.get(0)) : TripDays.find(days, dayStart);
        if (day == null && !days.isEmpty()) {
            day = days.get(0);
            dayStart = 0;
            unpick();
        }
        if (picked != null && (day == null || !day.has(picked))) unpick();   // gone from this day
        buildChips(now);
        showView();
        list.removeAllViews();
        liveRow = null;
        pickedRow = null;
        if (day == null) {
            dayTitle.setText(Words.t("main_tab_trips"));
            daySum.setText("");
            TextView e = a.text(NagService.tripsOn(a) ? Words.t("trips_none_yet") : Words.t("trips_recording_off"), 20, MainActivity.SUB, false);
            e.setPadding(a.dp(24), a.dp(20), a.dp(24), a.dp(20));
            list.addView(e);
            saving.setVisibility(View.GONE);
        } else {
            dayTitle.setText(Trips.day(day.start, now, cal));
            showDaySum();
            for (TripDays.Item i : day.items) {
                if (i.kind == TripDays.DRIVE) list.addView(tripRow(i.trip, i.trip == cur || i.trip.live));
                else if (i.kind == TripDays.PARKED) list.addView(parkedRow(i.trip));
                else list.addView(chargeRow(i.charge));
            }
            // the newest at the bottom of the day: start there
            listScroll.post(() -> listScroll.fullScroll(View.FOCUS_DOWN));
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
        mapVersion = -1;   // the day's other drives may have changed
    }

    /** The day's sums under its name, and what its driving cost against petrol. */
    private void showDaySum() {
        if (day == null) return;
        StringBuilder b = new StringBuilder();
        if (day.drives > 0) {
            b.append(day.drives == 1 ? Words.t("trips_one_trip") : Words.f("trips_n_trips", day.drives))
                    .append("  ·  ").append(Trips.km(day.km)).append(' ').append(Words.t("unit_km"));
            if (day.kwh > 0) b.append("  ·  ").append(Trips.one(day.kwh)).append(" kWh");
        }
        if (day.used > 0) {
            if (b.length() > 0) b.append("  ·  ");
            b.append(Words.f("trips_used", day.used));
        }
        if (day.parkedKwh > 0) {
            if (b.length() > 0) b.append('\n');
            b.append(Words.f("trips_day_parked", Trips.one(day.parkedKwh)));
        }
        daySum.setText(b);
        CharSequence cost = petrolLine(day.km, day.kwh);
        saving.setText(cost == null ? "" : cost);
        saving.setVisibility(cost == null ? View.GONE : View.VISIBLE);
    }

    /** "About $6.80 less than petrol ($8.00 of petrol, $1.20 of electricity)", or null. */
    private CharSequence petrolLine(float km, float kwh) {
        // Against petrol: the same km in the car the owner picked, against what this driving's
        // electricity cost at what they pay at home (energy used, not energy bought).
        android.content.SharedPreferences pp = BatteryScreen.prefs(a);
        float petrol = Trips.petrolCost(Units.toKm(km), pp.getInt(BatteryScreen.KEY_L100, 0), pp.getInt(BatteryScreen.KEY_PETROL, 0));
        int home = pp.getInt(BatteryScreen.KEY_PRICE, 0);
        if (Float.isNaN(petrol) || home <= 0 || kwh <= 0 || km < 1) return null;
        // kwh came out of the battery; the bill is for what went in at the wall (losses).
        float elec = kwh * BatteryScreen.acLoss(a) * home / 100f, diff = petrol - elec;
        String head = Words.f(diff >= 0 ? "trips_less_than_petrol" : "trips_more_than_petrol", Trips.dollars(Math.abs(diff)));
        android.text.SpannableString sp = new android.text.SpannableString(head + "  "
                + Words.f("trips_petrol_vs_elec", Trips.dollars(petrol), Trips.dollars(elec)));
        sp.setSpan(new android.text.style.ForegroundColorSpan(MainActivity.SUB), head.length(), sp.length(), 0);
        sp.setSpan(new android.text.style.TypefaceSpan("sans-serif"), head.length(), sp.length(), 0);
        return sp;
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
        CharSequence cost = petrolLine(p.km, p.kwh);
        periodSaving.setText(cost == null ? "" : cost);
        periodSaving.setVisibility(cost == null ? View.GONE : View.VISIBLE);
        periodStats.setText(st);
    }

    /** Called about once a second while the tab is on screen. */
    void render() {
        long now = System.currentTimeMillis();
        Trips.Reading r = NagService.live;
        boolean moving = r != null && r.moving();
        Trips.Trip cur = NagService.tripNow;
        if (moving && (picked != null || dayStart != 0)) {   // driving: today, this trip
            unpick();
            dayStart = 0;
            shownVersion = -1;
        }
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
        if (settingsSheet != null) settingsWords();
        if (totals) {
            updateSums(cur, r);
            return;
        }

        // The right side: this trip while it goes on (or just after a car start, the last one,
        // said so: #81), else the drive picked in the list, else the day's last.
        Trips.Trip hero = null;
        boolean live = false;
        boolean today = day != null && day.start == Trips.dayStart(now, cal);
        if (cur != null && (moving || (picked == null && (today || day == null) && cur.km >= Trips.MIN_KM && !cur.unseen && !cur.stale))) {
            hero = cur;
            live = true;
        }
        if (hero == null) hero = shownTrip();
        if (live) {
            heroLabel.setText(Words.t("trips_this_trip"));
        } else if (hero != null) {
            heroLabel.setText(Words.f("trips_picked_trip", Trips.day(hero.start, now, cal),
                    Trips.clock(hero.start, cal), Trips.clock(hero.end, cal)));
        } else {
            heroLabel.setText(Words.t("trips_this_trip"));
        }
        int realKm = NagService.realRangeKm(a);   // from the owner's own recent driving, -1 not known
        if (hero == null) {
            kmVal.setText("–");
            effVal.setText("–");
            timeVal.setText("–");
            timeUnit.setText(Words.t("unit_min"));
            heroFoot.setText(NagService.running ? Words.t("trips_waiting") : "");
        } else {
            kmVal.setText(Trips.km(hero.km));
            effVal.setText(Trips.one(hero.efficiency()));
            showTime(timeVal, timeUnit, hero.min);
            StringBuilder foot = new StringBuilder();
            if (!Float.isNaN(hero.kwh)) foot.append(Words.f("trips_kwh_used", Trips.one(hero.kwh)));
            if (hero.socStart >= 0 && hero.socEnd >= 0) {
                if (foot.length() > 0) foot.append("  ·  ");
                foot.append(hero.socStart).append("% → ").append(hero.socEnd).append("%");
                int used = TripDays.used(hero);
                if (used > 0) foot.append(",\u00A0").append(Words.f("trips_used", used).replace(' ', '\u00A0'));
            }
            if (live && r != null && r.range >= 0) {
                if (foot.length() > 0) foot.append("  ·  ");
                // kept in one piece: a line break mustn't part the number from its km
                foot.append(Words.f("trips_left", Trips.rangeText(r.range, realKm)).replace(' ', '\u00A0'));
            }
            heroFoot.setText(foot);
        }

        // Moving: no map here (it's on the Live page, #103), the range instead.
        mapBox.setVisibility(moving ? View.GONE : View.VISIBLE);
        rangeBox.setVisibility(moving ? View.VISIBLE : View.GONE);
        if (moving) {
            stripBox.setVisibility(View.GONE);
            if (map != null) map.close();
            map = null;
            mapFor = -1;
            rangeVal.setText(r.range >= 0 ? String.valueOf(r.range) : "–");
            rangeUnit.setText(realKm >= 0 ? Words.f("trips_km_left_real", realKm) : Words.t("trips_km_left"));
        } else {
            long want = hero == null ? 0 : hero.start;
            if (want != mapFor || mapVersion != shownVersion || (map == null && mapNote.getVisibility() != View.VISIBLE)) {
                mapFor = want;
                mapVersion = shownVersion;
                showMap(hero);
            }
        }
    }
}
