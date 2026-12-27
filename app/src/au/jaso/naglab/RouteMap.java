package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One route on OpenStreetMap's map: drag, pinch, double tap. Drawn
 *  directly like WeekBars: no map library, no API key. Without internet the route still shows. */
final class RouteMap extends View {
    interface OnOffline {
        void offline(boolean yes);
    }

    static final String CREDIT = "© OpenStreetMap contributors";
    static final String TILES = "tiles";
    // OpenStreetMap asks apps to say who they are and to keep tiles for a week.
    private static final String AGENT = "NagKiller (github.com/jasoisjaso/byd-nag-killer)";
    private static final long FRESH_MS = 7L * 86_400_000L;

    private final List<Routes.Point> route;
    private final OnOffline onOffline;
    private final File dir;
    private final float density;
    private final LruCache<String, Bitmap> tiles = new LruCache<>(80);
    private final Set<String> loading = new HashSet<>();
    private final ExecutorService loader = Executors.newFixedThreadPool(3);
    private final Paint tile = new Paint(Paint.FILTER_BITMAP_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final GestureDetector drag;
    private final ScaleGestureDetector pinch;
    /** The middle of the view on Routes' 0..1 world, and the zoom; NaN until the first layout. */
    private double cx, cy, zoom = Double.NaN;

    RouteMap(Context c, List<Routes.Point> route, OnOffline onOffline) {
        super(c);
        this.route = route;
        this.onOffline = onOffline;
        dir = new File(c.getCacheDir(), TILES);
        density = c.getResources().getDisplayMetrics().density;
        // OpenStreetMap's own street-map colours, dimmed a little for a dark cabin. Turned dark
        // instead, the buildings look like a satellite picture.
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0.55f);
        ColorMatrix dim = new ColorMatrix();
        dim.setScale(0.72f, 0.72f, 0.72f, 1);
        m.postConcat(dim);
        tile.setColorFilter(new ColorMatrixColorFilter(m));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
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

    void zoomBy(double by) {
        zoomBy(by, getWidth() / 2f, getHeight() / 2f);
    }

    /** The place under (fx, fy) stays under it. */
    private void zoomBy(double by, float fx, float fy) {
        double was = world();
        zoom = Math.max(2, Math.min(Routes.MAX_ZOOM + 1, zoom + by));
        double k = 1 / was - 1 / world();
        cx += (fx - getWidth() / 2f) * k;
        cy += (fy - getHeight() / 2f) * k;
        invalidate();
    }

    /** The whole world's width at this zoom, px. */
    private double world() {
        return Routes.TILE * Math.pow(2, zoom);
    }

    void close() {
        loader.shutdownNow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (!Double.isNaN(zoom) || route.isEmpty()) return;
        double[] f = Routes.fit(route, w, h, Math.round(56 * density));
        cx = f[0];
        cy = f[1];
        zoom = f[2];
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // inside the Trips page's scrolling column: a drag moves the map, not the page
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) drag.onTouchEvent(e);
        return true;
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
        path.rewind();
        float x = 0, y = 0, x0 = 0, y0 = 0;
        for (int i = 0; i < route.size(); i++) {
            x = (float) (Routes.x(route.get(i).lon) * world - left);
            y = (float) (Routes.y(route.get(i).lat) * world - top);
            if (i == 0) path.moveTo(x0 = x, y0 = y);
            else path.lineTo(x, y);
        }
        p.setStyle(Paint.Style.STROKE);
        // White with a dark edge, a ring where it began and a dot where it ended: orange means
        // "needs a look" in the app and red isn't one of its colours (DESIGN.md).
        line(c, MainActivity.BG, 9);
        line(c, MainActivity.TEXT, 5);
        p.setStyle(Paint.Style.FILL);
        dot(c, x0, y0, MainActivity.TEXT);
        p.setColor(MainActivity.BG);
        c.drawCircle(x0, y0, 4 * density, p);
        dot(c, x, y, MainActivity.TEXT);
    }

    private void line(Canvas c, int color, float dp) {
        p.setColor(color);
        p.setStrokeWidth(dp * density);
        c.drawPath(path, p);
    }

    private void dot(Canvas c, float x, float y, int color) {
        p.setColor(MainActivity.BG);
        c.drawCircle(x, y, 12 * density, p);
        p.setColor(color);
        c.drawCircle(x, y, 9 * density, p);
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

    private Bitmap load(String name, String at) {
        File f = new File(dir, name);
        if (System.currentTimeMillis() - f.lastModified() > FRESH_MS) {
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
