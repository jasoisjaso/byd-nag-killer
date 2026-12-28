package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.Log;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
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
 * The route is a thin line on a dark edge (owner, 28 Dec: the old 5 dp white line hid the
 * streets under it). Where its points carry the car's power (from 0.10.27-exp4) the line is
 * shaded by how hard the car worked: grey easy, light grey steady, white hard, green where
 * slowing put energy back (green = energy into the battery, DESIGN.md). A mark every 5
 * minutes with its time, a ring where it began and a dot where it ended, each with its time.
 * The day's other drives can sit under it, dashed. Following (the Live page while driving)
 * keeps the car's last point in the middle and takes no touches.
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
    /** The line's shades, by Routes.effort. */
    static final int EASY_C = 0xFF8A8F97, STEADY_C = 0xFFC9CCD1, HARD_C = 0xFFFFFFFF;
    static final long MARK_EVERY_MS = 5 * 60_000L;
    /** Following: the zoom the car is shown at (about 1.2 km across a 500 dp map). */
    private static final double FOLLOW_ZOOM = 15.3;

    private List<Routes.Point> route;
    private List<List<Routes.Point>> others = new ArrayList<>();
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
    private final ScaleGestureDetector pinch;
    private final Calendar cal = Calendar.getInstance();
    private final DashPathEffect dash;
    /** The middle of the view on Routes' 0..1 world, and the zoom; NaN until the first layout. */
    private double cx, cy, zoom = Double.NaN;
    private boolean follow, power;
    private float[] kw = new float[0];
    private List<Integer> marks = new ArrayList<>();
    /** The point the energy strip's finger is on, -1 for none. */
    private int marker = -1;
    /** Map pictures over the car's own mobile data (the Trips setting); Wi-Fi always. */
    static volatile boolean mobileOk = true;

    RouteMap(Context c, List<Routes.Point> route, OnOffline onOffline) {
        super(c);
        this.onOffline = onOffline;
        dir = new File(c.getCacheDir(), TILES);
        density = c.getResources().getDisplayMetrics().density;
        // OpenStreetMap's own street-map colours, dimmed for a dark cabin. Turned dark instead,
        // the buildings look like a satellite picture.
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0.45f);
        ColorMatrix dim = new ColorMatrix();
        dim.setScale(0.62f, 0.62f, 0.62f, 1);
        m.postConcat(dim);
        tile.setColorFilter(new ColorMatrixColorFilter(m));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        words.setTextSize(14 * c.getResources().getDisplayMetrics().scaledDensity);
        words.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        dash = new DashPathEffect(new float[]{6 * density, 6 * density}, 0);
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
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoomBy(Math.log(d.getScaleFactor()) / Math.log(2), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
    }

    /** A new or longer route (the drive going on, or another trip picked). */
    void setRoute(List<Routes.Point> route) {
        boolean first = this.route == null;
        this.route = route == null ? new ArrayList<>() : route;
        power = Routes.hasPower(this.route);
        kw = power ? Routes.smoothed(this.route) : new float[0];
        marks = Routes.marks(this.route, MARK_EVERY_MS);
        marker = -1;
        if (follow) centreOnCar();
        else if (!first) refit();
        invalidate();
    }

    /** The day's other drives, drawn faint and dashed under this one. */
    void setOthers(List<List<Routes.Point>> others) {
        this.others = others == null ? new ArrayList<>() : others;
        if (!follow) refit();
        invalidate();
    }

    /** Keeps the newest point in the middle; no dragging (it's watched while driving). */
    void setFollow(boolean on) {
        follow = on;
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
        loader.shutdownNow();
    }

    private void refit() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || route.isEmpty()) return;
        List<Routes.Point> all = new ArrayList<>(route);
        for (List<Routes.Point> o : others) all.addAll(o);
        // room round the edge for the time tags and the buttons over the map
        double[] f = Routes.fit(all, w, h, Math.round(52 * density));
        cx = f[0];
        cy = f[1];
        zoom = Math.min(f[2], 17);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (route.isEmpty()) return;
        if (follow) centreOnCar();
        else refit();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (follow) return false;
        // inside the Trips page's scrolling column: a drag moves the map, not the page
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) drag.onTouchEvent(e);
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
        for (int ty = Math.max(0, (int) (top / size)); ty < n && ty * size < top + getHeight(); ty++) {
            for (int tx = Math.max(0, (int) (left / size)); tx < n && tx * size < left + getWidth(); tx++) {
                Bitmap b = tile(z, tx, ty);
                if (b == null) continue;
                // whole pixels, so no seams show between tiles
                r.set(Math.round(tx * size - left), Math.round(ty * size - top),
                        Math.round((tx + 1) * size - left), Math.round((ty + 1) * size - top));
                c.drawBitmap(b, null, r, tile);
            }
        }
        // the day's other drives: thin, dashed, under everything
        for (List<Routes.Point> o : others) {
            if (o.size() < 2) continue;
            line(o, world, left, top);
            stroke(c, MainActivity.BG, 4.5f);
            p.setPathEffect(dash);
            stroke(c, MainActivity.SUB, 2f);
            p.setPathEffect(null);
        }
        if (route.isEmpty()) return;
        line(route, world, left, top);
        stroke(c, MainActivity.BG, 5.5f);
        if (!power) {
            stroke(c, MainActivity.TEXT, 2.6f);
        } else {
            // piece by piece, each in its own shade; hard driving a little wider
            for (int i = 1; i < route.size(); i++) {
                float k = Float.isNaN(kw[i]) || Float.isNaN(kw[i - 1]) ? Float.NaN : (kw[i] + kw[i - 1]) / 2;
                int e = Routes.effort(k);
                p.setColor(shade(e));
                p.setStrokeWidth((e == Routes.HARD ? 3.4f : 2.6f) * density);
                c.drawLine(sx(route.get(i - 1), world, left), sy(route.get(i - 1), world, top),
                        sx(route.get(i), world, left), sy(route.get(i), world, top), p);
            }
        }
        p.setStyle(Paint.Style.FILL);
        Routes.Point a = route.get(0), b = route.get(route.size() - 1);
        float ax = sx(a, world, left), ay = sy(a, world, top), bx = sx(b, world, left), by = sy(b, world, top);
        for (int i : marks) {
            Routes.Point q = route.get(i);
            float x = sx(q, world, left), y = sy(q, world, top);
            p.setColor(MainActivity.BG);
            c.drawCircle(x, y, 5 * density, p);
            p.setColor(MainActivity.TEXT);
            c.drawCircle(x, y, 3 * density, p);
        }
        // the start and end tags win a clash with a time mark
        List<RectF> taken = new ArrayList<>();
        RectF startTag = tagBox(Trips.clock(a.wall, cal), ax, ay), endTag = follow ? null : tagBox(Trips.clock(b.wall, cal), bx, by);
        if (endTag != null && RectF.intersects(startTag, endTag)) endTag.offset(0, startTag.bottom - endTag.top + 4 * density);
        taken.add(startTag);
        if (endTag != null) taken.add(endTag);
        for (int i : marks) {
            Routes.Point q = route.get(i);
            RectF box = tagBox(Trips.clock(q.wall, cal), sx(q, world, left), sy(q, world, top));
            boolean clash = false;
            for (RectF t : taken) if (RectF.intersects(t, box)) clash = true;
            if (clash) continue;
            taken.add(box);
            tag(c, Trips.clock(q.wall, cal), box, MainActivity.SUB);
        }
        if (follow) car(c, bx, by, heading(world, left, top));
        else dot(c, bx, by);
        ring(c, ax, ay);
        tag(c, Trips.clock(a.wall, cal), startTag, MainActivity.TEXT);
        if (endTag != null) tag(c, Trips.clock(b.wall, cal), endTag, MainActivity.TEXT);
        if (marker >= 0 && marker < route.size()) {
            Routes.Point q = route.get(marker);
            float x = sx(q, world, left), y = sy(q, world, top);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x38F4F5F7);
            c.drawCircle(x, y, 13 * density, p);
            p.setColor(MainActivity.BG);
            c.drawCircle(x, y, 7 * density, p);
            p.setColor(MainActivity.TEXT);
            c.drawCircle(x, y, 5 * density, p);
        }
    }

    static int shade(int effort) {
        switch (effort) {
            case Routes.REGEN: return MainActivity.GREEN;
            case Routes.HARD: return HARD_C;
            case Routes.STEADY: return STEADY_C;
            case Routes.EASY: return EASY_C;
            default: return MainActivity.TEXT;
        }
    }

    private void line(List<Routes.Point> pts, double world, double left, double top) {
        path.rewind();
        for (int i = 0; i < pts.size(); i++) {
            float x = sx(pts.get(i), world, left), y = sy(pts.get(i), world, top);
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
    }

    private void stroke(Canvas c, int color, float dp) {
        p.setStyle(Paint.Style.STROKE);
        p.setColor(color);
        p.setStrokeWidth(dp * density);
        c.drawPath(path, p);
    }

    /** The tag beside a point: to its right and a little up, kept inside the map. */
    private RectF tagBox(String s, float x, float y) {
        float w = words.measureText(s) + 16 * density, h = words.getTextSize() + 10 * density;
        float l = x + 12 * density, t = y - h - 4 * density;
        if (l + w > getWidth() - 6 * density) l = x - 12 * density - w;
        l = Math.max(6 * density, Math.min(getWidth() - w - 6 * density, l));
        t = Math.max(6 * density, Math.min(getHeight() - h - 6 * density, t));
        return new RectF(l, t, l + w, t + h);
    }

    private void tag(Canvas c, String s, RectF box, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xEB121315);
        c.drawRoundRect(box, 8 * density, 8 * density, p);
        words.setColor(color);
        Paint.FontMetrics fm = words.getFontMetrics();
        c.drawText(s, box.left + 8 * density, box.centerY() - (fm.ascent + fm.descent) / 2, words);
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
                final Bitmap b = load(name, at);
                post(() -> {
                    loading.remove(name);
                    onOffline.offline(b == null);
                    if (b == null) return;   // asked for again at the next touch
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

    private Bitmap load(String name, String at) {
        File f = new File(dir, name);
        if (System.currentTimeMillis() - f.lastModified() > FRESH_MS && mayFetch()) {
            try {
                byte[] png = fetch("https://tile.openstreetmap.org/" + at);
                dir.mkdirs();
                try (FileOutputStream o = new FileOutputStream(f)) {
                    o.write(png);
                }
            } catch (IOException e) {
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
