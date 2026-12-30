package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A drive on OpenStreetMap's map: drag, pinch, double tap. Drawn directly like WeekBars: no map
 * library, no API key. Without internet the route still shows.
 *
 * The streets sit back (dark, almost without colour) so the drive is the brightest thing here:
 * one white line on a dark edge, green where slowing put energy back (green = energy into the
 * battery, DESIGN.md). A ring where it began and a dot where it ended, each with its time, and
 * round clock times between them, only as many as there's room for. Every time goes on the side
 * where it covers the least of the line (MapLabels) and is left out where none is free.
 * Following (the drive in progress, the Live page) keeps the car's last point in the middle; a
 * finger on it stops that, so it can be pinched and moved too, and it follows the car again a
 * while after the last touch (MapRules.Follow, #103).
 */
final class RouteMap extends View {
    interface OnOffline {
        void offline(boolean yes);
    }

    static final String CREDIT = "© OpenStreetMap contributors";
    static final String TILES = "tiles";
    // OpenStreetMap asks apps to say who they are and to keep tiles for a week.
    private static final String AGENT = "NagKiller (github.com/jasoisjaso/byd-nag-killer)";
    private static final long FRESH_MS = 7L * 86_400_000L;
    private static final int ANY = Integer.MAX_VALUE;
    private static final int EDGE = 0xD9121315;
    /** One time along the drive for about this much of the map's width, 3 to 8 of them. */
    private static final int MARK_ROOM_DP = 110;
    /** Without a picture for a place (no internet yet, or the car only just let the app onto
     *  its SIM, #103), it's asked for again after this long while the map is open. */
    private static final long RETRY_MS = 8_000;
    /** Following: the zoom the car is shown at (about 1.2 km across a 500 dp map). */
    private static final double FOLLOW_ZOOM = 15.3;

    private List<Routes.Point> route;
    private final OnOffline onOffline;
    private final File dir;
    private final float density;
    private final LruCache<String, Bitmap> tiles = new LruCache<>(80);
    private final Set<String> loading = new HashSet<>();
    private final ExecutorService loader = Executors.newFixedThreadPool(3);
    private final Paint tile = new Paint(Paint.FILTER_BITMAP_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG),
            words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final GestureDetector drag;
    /** Two fingers: how far apart they were at the last look, 0 = not two fingers. */
    private float span;
    private final Calendar cal = Calendar.getInstance();
    private final CornerPathEffect soft;
    private final Runnable again = this::invalidate;
    /** The middle of the view on Routes' 0..1 world, and the zoom; NaN until the first layout. */
    private double cx, cy, zoom = Double.NaN;
    /** Following now: the car in the middle. Stops while a finger has been on it lately. */
    private boolean follow, power;
    private final MapRules.Follow followRule = new MapRules.Follow();
    private final MapRules.Tiles tileWatch = new MapRules.Tiles();
    private final MapRules.Fetches fetches = new MapRules.Fetches();
    /** What the map last said about the internet. */
    private boolean offlineSaid;
    private final Runnable backToFollow = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.uptimeMillis();
            if (!followRule.wanted()) return;
            if (followRule.following(now)) {
                follow = true;
                centreOnCar();
                invalidate();
            } else {
                postDelayed(this, followRule.backIn(now));
            }
        }
    };
    private boolean[] back = new boolean[0];
    private List<Routes.Mark> marks = new ArrayList<>();
    private int marksFor = -1;
    private View[] clear = {};
    /** The point the energy strip's finger is on, -1 for none. */
    private int marker = -1;
    /** Map pictures over the car's own mobile data (the Trips setting); Wi-Fi always. */
    static volatile boolean mobileOk = true;

    RouteMap(Context c, List<Routes.Point> route, OnOffline onOffline) {
        super(c);
        this.onOffline = onOffline;
        dir = new File(c.getCacheDir(), TILES);
        density = c.getResources().getDisplayMetrics().density;
        // OpenStreetMap's own street map, darkened well below the line for the cabin: only
        // dimmed, land and roads came out a mid grey and the drive sank into them. Not turned negative: buildings then look like a satellite picture.
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0.4f);
        float k = 0.5f, down = -45f;
        m.postConcat(new ColorMatrix(new float[]{k, 0, 0, 0, down, 0, k, 0, 0, down, 0, 0, k, 0, down + 4, 0, 0, 0, 1, 0}));
        tile.setColorFilter(new ColorMatrixColorFilter(m));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        words.setTextSize(14 * c.getResources().getDisplayMetrics().scaledDensity);
        words.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        soft = new CornerPathEffect(7 * density);
        setRoute(route);
        drag = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent e, float dx, float dy) {
                cx += dx / world();
                cy += dy / world();
                invalidate();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                zoomBy(1, e.getX(), e.getY());
                return true;
            }
        });
    }

    /** A new or longer route (the drive going on, or another trip picked). */
    void setRoute(List<Routes.Point> route) {
        boolean first = this.route == null;
        this.route = route == null ? new ArrayList<>() : route;
        power = Routes.hasPower(this.route);
        back = Routes.back(this.route);
        marksFor = -1;
        marker = -1;
        if (follow) centreOnCar();
        else if (!first && !followRule.wanted()) refit();   // a drive looked round by hand stays where the finger left it
        invalidate();
    }

    /** Buttons and words lying over the map (its siblings): no time goes under them. */
    void keepClear(View... over) {
        clear = over;
        invalidate();
    }

    /** Keeps the newest point in the middle, except for a while after a finger moved it. */
    void setFollow(boolean on) {
        followRule.set(on);
        follow = on;
        removeCallbacks(backToFollow);
        if (on) centreOnCar();
        invalidate();
    }

    void setMarker(int i) {
        marker = i;
        invalidate();
    }

    boolean hasPower() {
        return power;
    }

    List<Routes.Point> route() {
        return route;
    }

    private void centreOnCar() {
        if (route.isEmpty()) return;
        Routes.Point last = route.get(route.size() - 1);
        cx = Routes.x(last.lon);
        cy = Routes.y(last.lat);
        if (Double.isNaN(zoom)) zoom = FOLLOW_ZOOM;
    }

    void zoomBy(double by) {
        zoomBy(by, getWidth() / 2f, getHeight() / 2f);
    }

    /** The place under (fx, fy) stays under it. */
    private void zoomBy(double by, float fx, float fy) {
        if (Double.isNaN(zoom)) return;
        double was = world();
        zoom = Math.max(2, Math.min(Routes.MAX_ZOOM + 1, zoom + by));
        double k = 1 / was - 1 / world();
        if (!follow) {
            cx += (fx - getWidth() / 2f) * k;
            cy += (fy - getHeight() / 2f) * k;
        }
        invalidate();
    }

    /** The whole world's width at this zoom, px. */
    private double world() {
        return Routes.TILE * Math.pow(2, zoom);
    }

    void close() {
        removeCallbacks(again);
        removeCallbacks(backToFollow);
        loader.shutdownNow();
    }

    private void refit() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || route.isEmpty()) return;
        // room round the edge for the time tags and the buttons over the map
        double[] f = Routes.fit(route, w, h, Math.round(Math.min(52 * density, h / 6f)));
        cx = f[0];
        cy = f[1];
        zoom = Math.min(f[2], 17);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (route.isEmpty()) return;
        if (follow) centreOnCar();
        else if (!followRule.wanted()) refit();   // paused by a finger: keep where it left the map
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (followRule.wanted()) {
            // the drive's map: a finger stops the following for a while (#103)
            followRule.touched(SystemClock.uptimeMillis());
            follow = false;
            removeCallbacks(backToFollow);
            postDelayed(backToFollow, MapRules.Follow.BACK_MS);
        }
        // inside the Trips page's scrolling column: a drag moves the map, not the page
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        // Android's own pinch only begins with the fingers 27 mm apart, and this screen says it has
        // 321 px to the inch: 341 px, over half the small map's width (#103, pama84).
        if (e.getPointerCount() >= 2 && e.getActionMasked() != MotionEvent.ACTION_POINTER_UP) {
            float x0 = e.getX(0), y0 = e.getY(0), x1 = e.getX(1), y1 = e.getY(1);
            float now = Math.max((float) Math.hypot(x1 - x0, y1 - y0), 24 * density);
            if (span > 0 && now != span) zoomBy(Math.log(now / span) / Math.log(2), (x0 + x1) / 2, (y0 + y1) / 2);
            span = now;
        } else {
            span = 0;
        }
        drag.onTouchEvent(e);
        return true;
    }

    private float sx(Routes.Point q, double world, double left) {
        return (float) (Routes.x(q.lon) * world - left);
    }

    private float sy(Routes.Point q, double world, double top) {
        return (float) (Routes.y(q.lat) * world - top);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (Double.isNaN(zoom)) return;
        double world = world(), left = cx * world - getWidth() / 2.0, top = cy * world - getHeight() / 2.0;
        int z = Math.min(Routes.MAX_ZOOM, (int) zoom), n = 1 << z;
        double size = world / n;
        boolean missing = false;
        for (int ty = Math.max(0, (int) (top / size)); ty < n && ty * size < top + getHeight(); ty++) {
            for (int tx = Math.max(0, (int) (left / size)); tx < n && tx * size < left + getWidth(); tx++) {
                Bitmap b = tile(z, tx, ty);
                if (b == null) {
                    missing = true;
                    continue;
                }
                // whole pixels, so no seams show between tiles
                r.set(Math.round(tx * size - left), Math.round(ty * size - top),
                        Math.round((tx + 1) * size - left), Math.round((ty + 1) * size - top));
                c.drawBitmap(b, null, r, tile);
            }
        }
        // the squares that failed have left the view and all in it are drawn: nothing to say
        if (!missing && offlineSaid) {
            offlineSaid = tileWatch.allDrawn(SystemClock.uptimeMillis());
            onOffline.offline(offlineSaid);
        }
        if (route.isEmpty()) return;
        float[] on = line(world, left, top);
        p.setPathEffect(soft);
        stroke(c, EDGE, 7.5f);
        stroke(c, MainActivity.TEXT, 3.5f);
        for (int i = 1; i < back.length; ) {
            if (!back[i]) {
                i++;
                continue;
            }
            int j = i;
            while (j < back.length && back[j]) j++;
            piece(i - 1, j - 1, world, left, top);
            stroke(c, MainActivity.GREEN, 3.5f);
            i = j;
        }
        p.setPathEffect(null);
        Routes.Point a = route.get(0), b = route.get(route.size() - 1);
        float ax = sx(a, world, left), ay = sy(a, world, top), bx = sx(b, world, left), by = sy(b, world, top);

        List<float[]> taken = new ArrayList<>();
        for (View v : clear) {
            if (v.getVisibility() == VISIBLE) taken.add(new float[]{v.getLeft() - getLeft(), v.getTop() - getTop(), v.getRight() - getLeft(), v.getBottom() - getTop()});
        }
        float ring = 11 * density;
        taken.add(new float[]{ax - ring, ay - ring, ax + ring, ay + ring});
        taken.add(new float[]{bx - ring, by - ring, bx + ring, by + ring});
        // the start and the end first: they win a clash with a time along the way
        words.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
        String as = Trips.clock(a.wall, cal), bs = Trips.clock(b.wall, cal);
        float[] endTag = followRule.wanted() ? null : spot(bs, 9, 5, bx, by, 14, ANY, on, taken);
        float[] startTag = spot(as, 9, 5, ax, ay, 14, ANY, on, taken);
        int most = Math.max(3, Math.min(8, Math.round(getWidth() / (MARK_ROOM_DP * density))));
        if (marksFor != most) {
            marks = Routes.marks(route, most, cal.getTimeZone());
            marksFor = most;
        }
        words.setTextSize(13 * getResources().getDisplayMetrics().scaledDensity);
        for (Routes.Mark m : marks) {
            Routes.Point q = route.get(m.index);
            float x = sx(q, world, left), y = sy(q, world, top);
            // "9:50", not "9:50 am": the start and the end say which half of the day it is
            String t = Trips.clock(m.wall, cal).split("[\\s\u00A0]")[0];
            float[] box = spot(t, 3, 1, x, y, 9, 0, on, taken);
            if (box == null) continue;   // a dot with no time says nothing
            p.setStyle(Paint.Style.FILL);
            p.setColor(MainActivity.BG);
            c.drawCircle(x, y, 4.5f * density, p);
            p.setColor(MainActivity.TEXT);
            c.drawCircle(x, y, 2.5f * density, p);
            // no patch behind it, only a dark edge round the letters: the streets stay whole
            words.setStyle(Paint.Style.STROKE);
            words.setStrokeWidth(4 * density);
            words.setStrokeJoin(Paint.Join.ROUND);
            write(c, t, box, EDGE);
            words.setStyle(Paint.Style.FILL);
            write(c, t, box, MainActivity.TEXT);
        }
        words.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
        if (followRule.wanted()) car(c, bx, by, heading(world, left, top));
        else dot(c, bx, by);
        ring(c, ax, ay);
        if (startTag != null) tag(c, as, startTag);
        if (endTag != null) tag(c, bs, endTag);
        if (marker >= 0 && marker < route.size()) {
            Routes.Point q = route.get(marker);
            float x = sx(q, world, left), y = sy(q, world, top);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x47F4F5F7);
            c.drawCircle(x, y, 14 * density, p);
            p.setColor(MainActivity.BG);
            c.drawCircle(x, y, 8 * density, p);
            p.setColor(MainActivity.TEXT);
            c.drawCircle(x, y, 5.5f * density, p);
        }
    }

    /** A free box for these words beside a point, on at most `most` of the line, now taken; null = none, or it's off the map. */
    private float[] spot(String s, float padX, float padY, float x, float y, float gap, int most, float[] on, List<float[]> taken) {
        if (x < 0 || y < 0 || x > getWidth() || y > getHeight()) return null;
        Paint.FontMetrics fm = words.getFontMetrics();
        float[] b = MapLabels.place(x, y, words.measureText(s) + 2 * padX * density, fm.descent - fm.ascent + 2 * padY * density,
                gap * density, 6 * density, getWidth(), getHeight(), most, on, taken);
        if (b != null) taken.add(b);
        return b;
    }

    private void write(Canvas c, String s, float[] box, int color) {
        words.setColor(color);
        Paint.FontMetrics fm = words.getFontMetrics();
        c.drawText(s, (box[0] + box[2] - words.measureText(s)) / 2, (box[1] + box[3] - fm.ascent - fm.descent) / 2, words);
    }

    /** The whole drive into `path`, and the same line as points at most 8 dp apart. */
    private float[] line(double world, double left, double top) {
        piece(0, route.size() - 1, world, left, top);
        android.graphics.PathMeasure pm = new android.graphics.PathMeasure(path, false);
        int n = Math.min(3000, (int) (pm.getLength() / (8 * density)) + 1);
        float[] out = new float[(n + 1) * 2], at = new float[2];
        for (int i = 0; i <= n; i++) {
            if (!pm.getPosTan(pm.getLength() * i / n, at, null)) return new float[0];
            out[i * 2] = at[0];
            out[i * 2 + 1] = at[1];
        }
        return out;
    }

    /** The drive from one point to another into `path`. Points on top of each other at this zoom
     *  are skipped: they only make the line knobbly. */
    private void piece(int from, int to, double world, double left, double top) {
        path.rewind();
        float px = 0, py = 0;
        for (int i = from; i <= to; i++) {
            float x = sx(route.get(i), world, left), y = sy(route.get(i), world, top);
            if (i == from) path.moveTo(x, y);
            else if (i < to && Math.hypot(x - px, y - py) < 2 * density) continue;
            else path.lineTo(x, y);
            px = x;
            py = y;
        }
    }

    private void stroke(Canvas c, int color, float dp) {
        p.setStyle(Paint.Style.STROKE);
        p.setColor(color);
        p.setStrokeWidth(dp * density);
        c.drawPath(path, p);
    }

    private void tag(Canvas c, String s, float[] b) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF0121315);
        r.set(b[0], b[1], b[2], b[3]);
        c.drawRoundRect(r, 9 * density, 9 * density, p);
        write(c, s, b, MainActivity.TEXT);
    }

    private void ring(Canvas c, float x, float y) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(MainActivity.BG);
        c.drawCircle(x, y, 10 * density, p);
        p.setColor(MainActivity.TEXT);
        c.drawCircle(x, y, 7 * density, p);
        p.setColor(MainActivity.BG);
        c.drawCircle(x, y, 3.2f * density, p);
    }

    private void dot(Canvas c, float x, float y) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(MainActivity.BG);
        c.drawCircle(x, y, 10 * density, p);
        p.setColor(MainActivity.TEXT);
        c.drawCircle(x, y, 7 * density, p);
    }

    /** Which way the car is going, from the last 60 m or so of its route; NaN = can't tell. */
    private float heading(double world, double left, double top) {
        int n = route.size();
        if (n < 2) return Float.NaN;
        Routes.Point b = route.get(n - 1);
        int i = n - 2;
        while (i > 0 && Routes.metres(route.get(i), b) < 60) i--;
        Routes.Point a = route.get(i);
        double dx = sx(b, world, left) - sx(a, world, left), dy = sy(b, world, top) - sy(a, world, top);
        if (Math.hypot(dx, dy) < 1) return Float.NaN;
        return (float) Math.toDegrees(Math.atan2(dx, -dy));
    }

    /** The car: an arrow the way it's heading, on a soft disc. */
    private void car(Canvas c, float x, float y, float deg) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x29F4F5F7);
        c.drawCircle(x, y, 16 * density, p);
        if (Float.isNaN(deg)) {
            dot(c, x, y);
            return;
        }
        c.save();
        c.rotate(deg, x, y);
        path.rewind();
        float d = density;
        path.moveTo(x, y - 10 * d);
        path.lineTo(x + 7.5f * d, y + 8 * d);
        path.lineTo(x, y + 4 * d);
        path.lineTo(x - 7.5f * d, y + 8 * d);
        path.close();
        p.setColor(MainActivity.TEXT);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * d);
        p.setColor(MainActivity.BG);
        c.drawPath(path, p);
        c.restore();
    }

    private Bitmap tile(int z, int x, int y) {
        final String name = z + "-" + x + "-" + y + ".png", at = z + "/" + x + "/" + y + ".png";
        Bitmap have = tiles.get(name);
        if (have == null && !loader.isShutdown() && loading.add(name)) {
            loader.execute(() -> {
                final int[] how = {MapRules.Fetches.KEPT};
                final Bitmap b = load(name, at, how);
                post(() -> {
                    loading.remove(name);
                    // one slow square isn't "no internet" (#103): MapRules.Tiles
                    offlineSaid = tileWatch.result(name, b != null, SystemClock.uptimeMillis());
                    onOffline.offline(offlineSaid);
                    // the car is asked again by what came over the network, not by what's drawn:
                    // squares kept from before hid that BYD's block was back (UPR4TK)
                    boolean stuck = fetches.result(how[0]);
                    if (stuck || how[0] == MapRules.Fetches.CAME) NagService.mapLoading(getContext(), stuck);
                    if (b == null) {
                        removeCallbacks(again);
                        if (isAttachedToWindow() && !loader.isShutdown()) postDelayed(again, RETRY_MS);
                        return;
                    }
                    tiles.put(name, b);
                    invalidate();
                });
            });
        }
        return have;
    }

    /** Fetching is allowed: Wi-Fi (or a phone's hotspot), or the car's own mobile data if the
     *  owner left that on. */
    private boolean mayFetch() {
        if (mobileOk) return true;
        android.net.ConnectivityManager cm = getContext().getSystemService(android.net.ConnectivityManager.class);
        if (cm == null) return true;
        android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return nc == null || !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR);
    }

    /** how[0] says where it came from (MapRules.Fetches). */
    private Bitmap load(String name, String at, int[] how) {
        File f = new File(dir, name);
        if (System.currentTimeMillis() - f.lastModified() > FRESH_MS && mayFetch()) {
            try {
                byte[] png = fetch("https://tile.openstreetmap.org/" + at);
                how[0] = MapRules.Fetches.CAME;
                dir.mkdirs();
                try (FileOutputStream o = new FileOutputStream(f)) {
                    o.write(png);
                }
            } catch (IOException e) {
                if (how[0] != MapRules.Fetches.CAME) how[0] = MapRules.Fetches.FAILED;   // else only the saving failed
                Log.w(NagService.TAG, "map tile: " + e);   // an older copy will do
            }
        }
        return BitmapFactory.decodeFile(f.getPath());
    }

    private static byte[] fetch(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        c.setRequestProperty("User-Agent", AGENT);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    /** The tiles show where the car has been too: they go with the routes. */
    static void clear(Context c) {
        File[] l = new File(c.getCacheDir(), TILES).listFiles();
        if (l != null) for (File f : l) f.delete();
    }
}
