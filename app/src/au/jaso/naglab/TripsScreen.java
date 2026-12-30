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
 * While the car is moving the page stays the same; a trip's map opens while driving too, and the
 * drive in progress's map follows the car (#103, pama84). Everything is drawn from what
 * NagService already read: this screen never talks to the car itself.
 */
final class TripsScreen {
    private final MainActivity a;
    private final View root;
    private TextView heroLabel, heroFoot, kmVal, effVal, timeVal, timeUnit, weekSum, rangeVal, rangeUnit;
    private View rightParked, rightNote;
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
        root = a.twoPane(buildLeft(), 0.92f, buildRight(), 1.08f);
    }

    View view() {
        return root;
    }

    /** The tab was just opened: the bars grow. Leaving it closes a picked trip. */
    void entered(boolean me) {
        if (me) bars.replay();
        else unpick();
    }

    /**
     * The tab is on screen again. The list stays as it was unless something it shows was changed
     * elsewhere meanwhile: building its 60 rows at every visit made the tab slow to open (#116,
     * pama84). A finished trip is not in here: tripsVersion says that, wherever the owner is.
     */
    void back() {
        String s = shownWith();
        if (!s.equals(listWith)) shownVersion = -1;
        listWith = s;
        updateLiveRow(NagService.tripNow);   // its minutes and kWh go on while parked with the car on
    }

    private String listWith;

    /** Everything the rows and the lines over them are made from besides the trips themselves. */
    private String shownWith() {
        android.content.SharedPreferences p = prefs();
        java.util.Calendar c = java.util.Calendar.getInstance();   // "Today", and which week it is
        return c.get(java.util.Calendar.YEAR) + "/" + c.get(java.util.Calendar.DAY_OF_YEAR) + "/" + c.getTimeZone().getID()
                + "/" + NagService.tripsOn(a) + "/" + Units.miles() + "/" + Trips.PACK_KWH
                + "/" + p.getInt(BatteryScreen.KEY_PRICE, 0) + "/" + p.getInt(BatteryScreen.KEY_PETROL, 0)
                + "/" + p.getInt(BatteryScreen.KEY_L100, 0) + "/" + BatteryScreen.acLoss(a)
                + "/" + (Drivers.two(a) ? Drivers.name(a, 1) + "/" + Drivers.name(a, 2) : "");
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
            // wrap: at the column's width a longer number later ("8" to "1:04") was drawn cut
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
        sumsView = buildSums();
        col.addView(sumsView, new LinearLayout.LayoutParams(-1, -2));
        // A trip picked in the list (Map my trips, #96): its map takes the summaries' place
        // and the switches' place until it's closed: a map needs the room more than they do.
        mapBox = new FrameLayout(a);
        mapBox.setBackground(MainActivity.round(MainActivity.CARD, a.dp(24)));
        mapBox.setClipToOutline(true);
        mapBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams mbp = a.portrait ? new LinearLayout.LayoutParams(-1, a.dp(332))   // the switches and the summaries' room
                : new LinearLayout.LayoutParams(-1, 0, 1f);
        col.addView(mapBox, mbp);
        // Landscape: Record trips and its map at the very bottom (pama84). Upright the page scrolls, so the
        // bottom would be under the trip list: there it stays under the card.
        if (!a.portrait) {
            gap = new View(a);
            col.addView(gap, new LinearLayout.LayoutParams(1, 0, 1f));
        }

        switches = new LinearLayout(a);
        switches.setOrientation(LinearLayout.VERTICAL);
        col.addView(switches, new LinearLayout.LayoutParams(-1, -2));
        // Record trips on/off, small, under the summaries (pama84, #81). Shown while driving too,
        // but it's a setting: while moving it's dimmed and a tap does nothing.
        recToggle = new Toggle(a);
        recWord = a.text("", 14, MainActivity.SUB, true);
        recRow = switchRow(Words.t("trips_record"), a.text(Words.t("trips_record_sub"), 13, MainActivity.SUB, false),
                recWord, recToggle);
        recToggle.setOn(NagService.tripsOn(a), false);
        recToggle.setOnChange(on -> {
            a.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(NagService.KEY_TRIPS, on).apply();
            NagService.sync(a);
            render();
        });
        // FBT year log (PR #97): Australian cars only, off by default, just above Record trips.
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = a.dp(8);
        switches.addView(buildFbtRow(), flp);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = a.dp(8);
        switches.addView(recRow, rlp);

        // Under it, the same way: the map behind each trip, off until asked for.
        mapToggle = new Toggle(a);
        mapWord = a.text("", 14, MainActivity.SUB, true);
        mapSub = a.text(Words.t("trips_map_sub"), 13, MainActivity.SUB, false);
        mapToggle.setOn(NagService.routesOn(a), false);
        mapToggle.setOnChange(on -> {
            if (!on) {
                mapOff();
                return;
            }
            mapToggle.setOn(false, false);   // stays off until the yes
            askMap();
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = a.dp(8);
        mapRow = switchRow(Words.t("trips_map"), mapSub, mapWord, mapToggle);
        switches.addView(mapRow, mlp);

        ScrollView sv = new ScrollView(a);   // short screens: scroll rather than clip
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    private View recRow, mapRow, sumsView, gap;
    private LinearLayout switches;
    private FrameLayout mapBox;

    // ---- #96 a trip picked in the list: the left side becomes that trip, with its map

    private Trips.Trip picked;
    private String pickedWhen;
    private View pickedRow;
    private RouteMap pickedMap;
    /** The picked row is the drive in progress: its map follows the car and grows (#103).
     *  pickedDrive = NagService.tripNow's start when it was picked, to see the drive end. */
    private boolean pickedLive;
    private long pickedDrive, routeReadAt;
    private static final long ROUTE_READ_MS = 4_000;   // as the Live page's map
    private static final java.util.concurrent.ExecutorService READER = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** A row with a saved route was tapped, parked or driving (#103, pama84: "it should also be
     *  possible to open the map while driving"); the same row again closes it. */
    private void pick(Trips.Trip t, String when, View row, boolean current) {
        if (picked != null && picked.start == t.start) {
            unpick();
            return;
        }
        unmark();
        picked = t;
        pickedWhen = when;
        Trips.Trip cur = NagService.tripNow;
        pickedLive = current && cur != null;
        pickedDrive = pickedLive ? cur.start : 0;
        mark(row);
        showMap(t);
        render();
    }

    /** Back to the last trip and its summaries. */
    private void unpick() {
        if (picked == null) return;
        picked = null;
        pickedLive = false;
        unmark();
        if (pickedMap != null) pickedMap.close();
        pickedMap = null;
        mapBox.removeAllViews();
        mapBox.setVisibility(View.GONE);
        sumsView.setVisibility(View.VISIBLE);
        switches.setVisibility(View.VISIBLE);
        if (gap != null) gap.setVisibility(View.VISIBLE);
        render();
    }

    private void mark(View row) {
        pickedRow = row;
        row.setBackground(MainActivity.round(MainActivity.RAISED, a.dp(16)));
    }

    private void unmark() {
        if (pickedRow != null) pickedRow.setBackground(a.ripple());
        pickedRow = null;
    }

    private void showMap(Trips.Trip t) {
        if (pickedMap != null) pickedMap.close();
        mapBox.removeAllViews();
        TextView offline = mapLabel(Words.t("route_offline"), 15, MainActivity.TEXT);
        offline.setVisibility(View.GONE);
        NagService.liftDataBlockSoon(a, false);   // a car that keeps apps off its SIM (#103)
        boolean live = pickedLive;
        List<Routes.Point> route = Routes.between(NagService.routesDir(a), t.start, live ? System.currentTimeMillis() : t.end);
        routeReadAt = android.os.SystemClock.elapsedRealtime();
        // The map, and under it in the same card the drive's power where it was saved.
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        mapBox.addView(card, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout over = new FrameLayout(a);
        card.addView(over, new LinearLayout.LayoutParams(-1, 0, 1f));
        pickedMap = new RouteMap(a, route,
                yes -> offline.setVisibility(yes ? View.VISIBLE : View.GONE));
        pickedMap.setContentDescription(Words.t("route_map_spoken"));
        if (live) pickedMap.setFollow(true);   // this drive: the car stays in the middle
        over.addView(pickedMap, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        op.leftMargin = a.dp(12);
        op.topMargin = a.dp(12);
        over.addView(offline, op);

        DriverScreen.Icon x = new DriverScreen.Icon(a, DriverScreen.Icon.X, MainActivity.TEXT);
        x.setBackground(MainActivity.round(0xF02E2F33, a.dp(14)));
        x.setClickable(true);
        x.setContentDescription(Words.t("route_close_spoken"));
        x.setOnClickListener(v -> unpick());
        FrameLayout.LayoutParams xp = new FrameLayout.LayoutParams(a.dp(48), a.dp(48), Gravity.TOP | Gravity.END);
        xp.rightMargin = a.dp(10);
        xp.topMargin = a.dp(10);
        over.addView(x, xp);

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
        full.setOnClickListener(v -> openMap(t, pickedWhen, pickedLive));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(-2, a.dp(44), Gravity.BOTTOM | Gravity.START);
        fp.leftMargin = a.dp(10);
        fp.bottomMargin = a.dp(10);
        over.addView(full, fp);

        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cp.rightMargin = a.dp(10);
        cp.bottomMargin = a.dp(10);
        TextView credit = mapLabel(RouteMap.CREDIT, 12, MainActivity.SUB);
        over.addView(credit, cp);
        pickedMap.keepClear(offline, x, full, credit);
        // The drive's power comes once it's over: while it goes on the map is all there is.
        if (!live && pickedMap.hasPower()) card.addView(powerStrip(route, pickedMap), new LinearLayout.LayoutParams(-1, -2));

        sumsView.setVisibility(View.GONE);
        switches.setVisibility(View.GONE);
        if (gap != null) gap.setVisibility(View.GONE);
        mapBox.setVisibility(View.VISIBLE);
    }

    /** UI thread, from render: the followed drive's newest points (read off the UI thread, every
     *  4 s like the Live page's map), and when the drive is over its map as a finished trip's. */
    private void followDrive(Trips.Trip cur) {
        if (picked == null || !pickedLive || pickedMap == null) return;
        if (cur == null || cur.start != pickedDrive) {   // the drive ended (or a new one began)
            pickedLive = false;
            showMap(picked);
            return;
        }
        if (cur.end > picked.end) picked.end = cur.end;   // where the finished map will end
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - routeReadAt < ROUTE_READ_MS) return;
        routeReadAt = now;
        final RouteMap map = pickedMap;
        final long from = picked.start;
        final File dir = NagService.routesDir(a);
        READER.execute(() -> {
            final List<Routes.Point> pts = Routes.between(dir, from, System.currentTimeMillis());
            map.post(() -> {
                if (map == pickedMap && pickedLive && pts.size() != map.route().size()) map.setRoute(pts);
            });
        });
    }

    /** The drive's power from start to end, under its map: at rest what slowing put back (which
     *  is also what the green on the map means), touched the moment under the finger. */
    private View powerStrip(List<Routes.Point> route, RouteMap map) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(2));
        float kwh = Routes.regenKwh(route);
        boolean some = kwh >= 0.05f;
        TextView read = a.text(some ? Words.f("trip_regen_back", Trips.one(kwh)) : Words.t("trip_strip_spoken"),
                16, some ? MainActivity.TEXT : MainActivity.SUB, some);
        read.setPadding(a.dp(8), 0, a.dp(8), 0);
        read.setSingleLine(true);
        if (some) {
            android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dot.setColor(MainActivity.GREEN);
            dot.setSize(a.dp(9), a.dp(9));
            read.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
            read.setCompoundDrawablePadding(a.dp(8));
        }
        box.addView(read, new LinearLayout.LayoutParams(-1, -2));
        TripStrip strip = new TripStrip(a);
        strip.set(route, i -> {
            map.setMarker(i);
            Routes.Point q = route.get(i);
            read.setCompoundDrawablesRelative(null, null, null, null);
            read.setTextColor(MainActivity.TEXT);
            read.setText(Words.f(!Float.isNaN(q.kw) && q.kw < 0 ? "trip_strip_at_back" : "trip_strip_at", Trips.clock(q.wall, cal),
                    Float.isNaN(q.kmh) ? "–" : String.valueOf(Math.round(q.kmh)),
                    Units.miles() ? Words.t("unit_mph") : Words.t("unit_kmh"),
                    Float.isNaN(q.kw) ? "–" : String.valueOf(Math.round(Math.abs(q.kw)))));
        });
        box.addView(strip, new LinearLayout.LayoutParams(-1, a.dp(64)));
        return box;
    }

    /** Words over the map, on a patch of the page's background so they read on any of it. */
    private TextView mapLabel(String s, float sp, int color) {
        TextView t = a.text(s, sp, color, false);
        t.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4));
        t.setBackground(MainActivity.round(0xE6121315, a.dp(10)));
        return t;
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
                    .putBoolean(NagService.KEY_ROUTES, true)
                    .remove(NagService.KEY_MAP_MOBILE).apply();   // its own switch was only in 0.10.27-exp4
            a.runOnUiThread(() -> {
                mapGranting = false;
                if (a.isFinishing() || a.isDestroyed()) return;
                mapToggle.setOn(ok, true);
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
        RowSub s = new RowSub(a);
        s.setTextSize(18);
        s.setTextColor(MainActivity.SUB);
        s.set(rowSub(t), t.min >= 60);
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
        if (Routes.has(routeSpans, t.start, t.end)) {
            // The arrow sits in the row's own margin: the figures stay in their column, and
            // the times keep the room they need for one line.
            r.setPadding(a.dp(28), a.dp(6), a.dp(8), a.dp(6));
            TextView chev = a.text("\u203A", 22, MainActivity.SUB, false);
            chev.setGravity(Gravity.END);
            chev.setPadding(0, 0, 0, a.dp(3));
            chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            r.addView(chev, new LinearLayout.LayoutParams(a.dp(20), -2));
            r.setBackground(a.ripple());
            r.setOnClickListener(v -> pick(t, when, r, current));
            if (picked != null && picked.start == t.start) {   // the list was rebuilt
                mark(r);
                if (!current || pickedLive) picked = t;   // its newest figures (the finished drive's when it's over)
            }
        }
        if (current) liveRow = new LiveRow(r, t.start, when, s, kmT, es);
        return r;
    }

    /** The trip's own page, driving too (#103); the drive in progress's follows the car there. */
    private void openMap(Trips.Trip t, String when, boolean live) {
        RouteActivity.open(a, t.start, live ? 0 : t.end, when.replace("\n", "  "), rowKm(t) + "  ·  " + Trips.duration(t.min));
    }

    /** The drive in progress's row in the list: rewritten as the drive goes on (#81, pama84:
     *  "the value on the right does not update"), without rebuilding the list, so nothing jumps. */
    private static final class LiveRow {
        final View row;
        final String when;
        final RowSub sub;
        final TextView km, right;

        final long start;

        LiveRow(View row, long start, String when, RowSub sub, TextView km, TextView right) {
            this.start = start;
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
        liveRow.sub.set(rowSub(t), t.min >= 60);
        liveRow.km.setText(rowKm(t));
        liveRow.right.setText(rowRight(t));
        float e = t.efficiency();
        liveRow.row.setContentDescription(Words.f("trips_row_spoken", liveRow.when, Trips.km(t.km), Trips.duration(t.min))
                + (Float.isNaN(e) ? "" : ", " + Words.f("trips_eff_spoken", Trips.one(e))));
    }

    /** The time, and the battery from start to end with what it used (#104): {time, battery or null}. */
    private static String[] rowSub(Trips.Trip t) {
        if (t.socStart < 0 || t.socEnd < 0) return new String[]{Trips.duration(t.min), null};
        String bat = t.socStart + "%\u00A0→\u00A0" + t.socEnd + "%";
        // #104, the way pama84 wrote it ("36% → 11% = 25%")
        int used = t.used();
        if (used > 0) bat += "\u00A0=\u00A0" + used + "%";
        return new String[]{Trips.duration(t.min), bat};
    }

    /**
     * A row's line under the times: time and battery on one line where they fit, the battery
     * under the time where they don't (an hour and up always: "1 h 04 min"), so the line never
     * breaks inside the battery or leaves a dot hanging at its end.
     */
    static final class RowSub extends TextView {
        private String time = "", bat;
        private boolean hour;

        RowSub(Context c) {
            super(c);
        }

        void set(String[] parts, boolean hour) {
            time = parts[0];
            bat = parts[1];
            this.hour = hour;
            setText(pick(-1));
            requestLayout();
        }

        private String pick(int room) {
            if (bat == null) return time;
            String one = time + "  ·  " + bat;
            if (hour || room >= 0 && getPaint().measureText(one) > room) return time + "\n" + bat;
            return one;
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            if (MeasureSpec.getMode(wSpec) != MeasureSpec.UNSPECIFIED) {
                String want = pick(MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight());
                if (!want.contentEquals(getText())) setText(want);
            }
            super.onMeasure(wSpec, hSpec);
        }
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

    /** The saved drives as rebuildList found them, for its rows. */
    private long[][] routeSpans = {};

    private void rebuildList(long now) {
        done = Trips.load(new File(a.getFilesDir(), NagService.TRIPS_FILE));
        Trips.Trip cur = NagService.tripNow;
        if (cur != null) cur.live = true;
        List<Trips.Trip> all = Trips.newestFirst(done, cur);
        List<Trips.Charge> charges = Trips.charges(done, cur);
        lastShown = Trips.lastShown(done);
        list.removeAllViews();
        liveRow = null;
        routeSpans = Routes.spans(NagService.routesDir(a));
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

    /** The page was opened in P and left open while driving off: its list has no row for this
     *  drive, so there was nothing to tap for its map (#103). Built again once when the drive has
     *  gone somewhere, and once when its route has begun and the row can open the map. */
    private long nowRowFor, nowRowLooked;
    private boolean nowRowDue(Trips.Trip cur, long now) {
        if (cur == null || cur.km < Trips.MIN_KM) return false;
        if (liveRow == null) {
            if (nowRowFor == cur.start) return false;
            nowRowFor = cur.start;
            return true;
        }
        if (liveRow.row.isClickable() || now - nowRowLooked < 10_000) return false;
        nowRowLooked = now;
        return Routes.has(NagService.routesDir(a), liveRow.start, now);
    }

    /** Called about once a second while the tab is on screen. */
    void render() {
        long now = System.currentTimeMillis();
        Trips.Reading r = NagService.live;
        boolean moving = r != null && r.moving();
        Trips.Trip cur = NagService.tripNow;
        followDrive(cur);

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
        if (picked != null && !pickedLive) {   // a trip picked in the list is shown instead (#96)
            hero = picked;
            last = true;
        }
        heroLabel.setText(picked != null && !pickedLive ? Words.f("trips_picked_trip", Trips.day(hero.start, now, cal),
                Trips.clock(hero.start, cal), Trips.clock(hero.end, cal))
                : last ? Words.f("trips_last_trip", Trips.day(hero.start, now, cal), Trips.clock(hero.start, cal))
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
                int used = hero.used();   // as in the rows (#104)
                if (used > 0) foot.append("\u00A0=\u00A0").append(used).append("%");
            }
            if (!last && r != null && r.range >= 0) {
                if (foot.length() > 0) foot.append("  ·  ");
                // kept in one piece: a line break mustn't part the number from its km
                foot.append(Words.f("trips_left", Trips.rangeText(r.range, realKm)).replace(' ', '\u00A0'));
            }
            // A finished trip's too (#103, pama84 missed them in the card when the old page came back).
            heroFoot.setText(foot);
            heroFoot.setVisibility(foot.length() > 0 ? View.VISIBLE : View.GONE);
        }

        // Week and list show while driving too (#53, owner 21 Dec); the settings row only parked.
        // Always shown, so nothing under it jumps (#81, pama84); locked while moving. While
        // moving the list is rebuilt only when a trip is added.
        if (recToggle.isEnabled() == moving) {
            recToggle.setEnabled(!moving);
            recRow.setEnabled(!moving);
            recRow.setAlpha(moving ? 0.6f : 1f);
        }
        boolean mapLocked = moving || !NagService.tripsOn(a);   // no trips, nothing to map
        if (mapToggle.isEnabled() == mapLocked) {
            mapToggle.setEnabled(!mapLocked);
            mapRow.setEnabled(!mapLocked);
            mapRow.setAlpha(mapLocked ? 0.6f : 1f);
        }
        rightParked.setVisibility(View.VISIBLE);
        rightNote.setVisibility(View.GONE);
        rangeVal.setText(r != null && r.range >= 0 ? String.valueOf(r.range) : "–");
        // Same words as the Charging page (the narrow column there has no room for more).
        rangeUnit.setText(realKm >= 0 ? Words.f("trips_km_left_real", realKm) : Words.t("trips_km_left"));
        recWord.setText(Words.t(recToggle.isOn() ? "on" : "off"));
        boolean map = NagService.routesOn(a);
        mapWord.setText(Words.t(map ? "on" : "off"));
        mapSub.setText(Words.t(!map ? "trips_map_sub" : a.getSystemService(android.location.LocationManager.class)
                .isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ? "trips_map_sub_on" : "trips_map_gps_off"));
        float curKm = cur == null ? -1 : cur.km;
        if (shownVersion != NagService.tripsVersion
                || (!moving && curKm != shownCurKm && now - listBuiltWall > 30_000)
                || (moving && nowRowDue(cur, now))) {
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
