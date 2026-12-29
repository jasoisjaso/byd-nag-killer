package au.jaso.naglab;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One trip on the map, opened from its row on the Trips page. The top bar is the Live page's.
 *  end 0 = the drive in progress (#103): the map follows the car and grows as it goes. */
public class RouteActivity extends Activity {
    private static final String START = "start", END = "end", TITLE = "title", SUB = "sub";
    private RouteMap map;
    private TextView title;
    private boolean live, shown;
    /** NagService.tripNow's start when the page was opened, to see the drive end. */
    private static final String DRIVE = "drive";
    private long drive, driveEnd;
    private static final long READ_MS = 4_000;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    /** Only while the page is on the screen, and only until the drive is over. */
    private final Runnable grow = new Runnable() {
        @Override
        public void run() {
            if (!live || !shown) return;
            Trips.Trip cur = NagService.tripNow;
            // none at all = the service is only starting up again: the drive isn't over for that
            final boolean over = cur != null && cur.start != drive;
            if (!over && cur != null) driveEnd = Math.max(driveEnd, cur.end);
            final long from = getIntent().getLongExtra(START, 0), seen = driveEnd;
            new Thread(() -> {
                final long to = over ? endOf(seen) : System.currentTimeMillis();
                final java.util.List<Routes.Point> pts = Routes.between(NagService.routesDir(RouteActivity.this), from, to);
                h.post(() -> {
                    if (!live || !shown || isDestroyed()) return;
                    if (over) {
                        finished(pts, from, to);
                        return;
                    }
                    if (pts.size() != map.route().size()) map.setRoute(pts);
                    h.removeCallbacks(grow);   // left and opened again while this was reading: one is enough
                    h.postDelayed(grow, READ_MS);
                });
            }, "naglab-route-grow").start();
        }
    };

    /** When the drive ended, from the list of finished trips (it may have gone on for long after
     *  this page left the screen), or the last this page saw of it. Worker thread. */
    private long endOf(long seen) {
        for (Trips.Trip t : Trips.load(new java.io.File(getFilesDir(), NagService.TRIPS_FILE))) {
            if (t.start == drive) return Math.max(seen, t.end);
        }
        return seen;
    }

    /** The drive is over: from here the page is a finished trip's, like the one on Trips. */
    private void finished(java.util.List<Routes.Point> pts, long from, long to) {
        live = false;
        String was = getIntent().getStringExtra(TITLE), now = "  ·  " + Words.t("trips_now");
        if (was != null && was.endsWith(now)) {
            was = was.substring(0, was.length() - now.length()) + " → "
                    + Trips.clock(to, java.util.Calendar.getInstance()).replace(' ', '\u00A0');
            title.setText(was);
        }
        getIntent().putExtra(END, to).putExtra(TITLE, was);   // drawn again (turned round): finished too
        map.setFollow(false);
        map.setRoute(pts);
    }

    static void open(Context c, long start, long end, String title, String sub) {
        Trips.Trip cur = NagService.tripNow;
        c.startActivity(new Intent(c, RouteActivity.class).putExtra(START, start).putExtra(END, end)
                .putExtra(TITLE, title).putExtra(SUB, sub).putExtra(DRIVE, end == 0 && cur != null ? cur.start : 0));
    }

    @Override
    protected void onStart() {
        super.onStart();
        shown = true;
        h.removeCallbacks(grow);
        if (live) h.post(grow);
    }

    @Override
    protected void onStop() {
        shown = false;
        h.removeCallbacks(grow);
        super.onStop();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Lang.apply(this);
        getWindow().setStatusBarColor(MainActivity.BG);
        getWindow().setNavigationBarColor(MainActivity.BG);
        setContentView(build());
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(grow);
        map.close();
        super.onDestroy();
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(MainActivity.BG);
        root.setPadding(dp(16), dp(6), dp(24), dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 34, MainActivity.TEXT);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setBackground(new RippleDrawable(ColorStateList.valueOf(MainActivity.RAISED), null,
                MainActivity.round(0xFFFFFFFF, dp(10))));
        back.setContentDescription(Words.t("btn_close"));
        back.setOnClickListener(x -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(56), dp(56)));
        title = text(getIntent().getStringExtra(TITLE), 20, MainActivity.TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        top.addView(title);
        TextView sub = text(getIntent().getStringExtra(SUB), 18, MainActivity.SUB);
        sub.setSingleLine(true);
        sub.setPadding(dp(16), 0, dp(16), 0);
        top.addView(sub, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams out = new LinearLayout.LayoutParams(dp(56), dp(48));
        out.rightMargin = dp(10);
        top.addView(zoom("−", "route_zoom_out", -1), out);
        top.addView(zoom("+", "route_zoom_in", 1), new LinearLayout.LayoutParams(dp(56), dp(48)));
        root.addView(top);

        FrameLayout card = new FrameLayout(this);
        card.setBackground(MainActivity.round(MainActivity.CARD, dp(24)));
        card.setClipToOutline(true);
        TextView offline = label(Words.t("route_offline"), 17, MainActivity.TEXT);
        offline.setVisibility(View.GONE);
        long end = getIntent().getLongExtra(END, 0);
        live = end == 0;
        drive = getIntent().getLongExtra(DRIVE, 0);
        map = new RouteMap(this, Routes.between(NagService.routesDir(this), getIntent().getLongExtra(START, 0),
                live ? System.currentTimeMillis() : end), yes -> offline.setVisibility(yes ? View.VISIBLE : View.GONE));
        map.setContentDescription(Words.t("route_map_spoken"));
        driveEnd = map.route().isEmpty() ? 0 : map.route().get(map.route().size() - 1).wall;
        if (live) map.setFollow(true);
        card.addView(map, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        op.leftMargin = dp(16);
        op.bottomMargin = dp(12);
        card.addView(offline, op);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cp.rightMargin = dp(16);
        cp.bottomMargin = dp(12);
        TextView credit = label(RouteMap.CREDIT, 13, MainActivity.SUB);
        card.addView(credit, cp);
        map.keepClear(offline, credit);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, 0, 1f);
        mp.leftMargin = dp(8);
        mp.topMargin = dp(6);
        root.addView(card, mp);
        return root;
    }

    private TextView zoom(String sign, String spoken, int by) {
        TextView t = text(sign, 26, MainActivity.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(MainActivity.round(MainActivity.RAISED, dp(10)));
        t.setClickable(true);
        t.setContentDescription(Words.t(spoken));
        t.setOnClickListener(x -> map.zoomBy(by));
        return t;
    }

    /** Words over the map, on a patch of the page's background so they read on any of it. */
    private TextView label(String s, float sp, int color) {
        TextView t = text(s, sp, color);
        t.setPadding(dp(12), dp(5), dp(12), dp(5));
        t.setBackground(MainActivity.round(0xE6121315, dp(10)));
        return t;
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
