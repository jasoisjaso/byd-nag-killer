package au.jaso.naglab;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Where the car went, for the map behind a trip (off unless the owner switches it on). Points
 * are stored by time only, one small file per drive, and a trip looks up the points between its
 * own start and end. So Trips stays as it is, and a trip the list joins over a short stop gets
 * the whole route.
 *
 * Pure Java (no Android APIs) so it is tested on a computer.
 */
final class Routes {
    private Routes() {
    }

    static final String DIR = "routes";
    /** The trip list goes back about two months; older routes can't be opened, so they go. */
    static final long KEEP_MS = 90L * 86_400_000L;
    /** A stop longer than this starts a new file. */
    static final long NEW_FILE_MS = 5 * 60_000L;
    /** A trip's times come from the car's counters, read about once a minute (NagService). */
    static final long SLACK_MS = 60_000L;
    static final float MAX_ERROR_M = 30f, MIN_STEP_M = 15f;

    static final class Point {
        final long wall;
        final double lat, lon;

        Point(long wall, double lat, double lon) {
            this.wall = wall;
            this.lat = lat;
            this.lon = lon;
        }

        String line() {
            return String.format(Locale.US, "%d\t%.5f\t%.5f\n", wall, lat, lon);
        }

        /** null = a line cut short by the power going off. */
        static Point parse(String line) {
            String[] f = line.split("\t");
            if (f.length != 3) return null;
            try {
                return new Point(Long.parseLong(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Worth storing: a good fix, and the car has moved on from the last one stored. */
    static boolean keep(Point last, Point p, float errorM) {
        return errorM <= MAX_ERROR_M && (last == null || metres(last, p) >= MIN_STEP_M);
    }

    static double metres(Point a, Point b) {
        double y = Math.toRadians(b.lat - a.lat);
        double x = Math.toRadians(b.lon - a.lon) * Math.cos(Math.toRadians((a.lat + b.lat) / 2));
        return 6_371_000 * Math.sqrt(x * x + y * y);
    }

    /** Oldest first. The name is the time of the first point, the file's date that of the last. */
    private static File[] files(File dir) {
        File[] l = dir.listFiles((d, n) -> n.matches("\\d+\\.tsv"));
        if (l == null) return new File[0];
        Arrays.sort(l, (a, b) -> Long.compare(began(a), began(b)));
        return l;
    }

    private static long began(File f) {
        return Long.parseLong(f.getName().replace(".tsv", ""));
    }

    private static boolean covers(File f, long start, long end) {
        return began(f) <= end + SLACK_MS && f.lastModified() >= start - SLACK_MS;
    }

    static void append(File dir, Point p) throws IOException {
        File[] all = files(dir);
        File f = all.length == 0 ? null : all[all.length - 1];
        if (f == null || p.wall - f.lastModified() > NEW_FILE_MS) {
            dir.mkdirs();
            f = new File(dir, p.wall + ".tsv");
        }
        try (FileOutputStream o = new FileOutputStream(f, true)) {
            o.write(p.line().getBytes(StandardCharsets.UTF_8));
        }
        f.setLastModified(p.wall);
    }

    /** Is there a route for a trip between these times? Looks at names and dates only. */
    static boolean has(File dir, long start, long end) {
        for (File f : files(dir)) if (covers(f, start, end)) return true;
        return false;
    }

    static List<Point> between(File dir, long start, long end) {
        List<Point> out = new ArrayList<>();
        for (File f : files(dir)) {
            if (!covers(f, start, end)) continue;
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                for (String s; (s = r.readLine()) != null; ) {
                    Point p = Point.parse(s);
                    if (p != null && p.wall >= start - SLACK_MS && p.wall <= end + SLACK_MS) out.add(p);
                }
            } catch (IOException e) {
                // unreadable: the rest of the route still shows
            }
        }
        return out;
    }

    static void prune(File dir, long now) {
        for (File f : files(dir)) if (now - f.lastModified() > KEEP_MS) f.delete();
    }

    static boolean any(File dir) {
        return files(dir).length > 0;
    }

    static void clear(File dir) {
        for (File f : files(dir)) f.delete();
    }

    // ---- The map: the whole world as a square (Web Mercator, what OpenStreetMap's tiles use),
    // 0..1 from the left and from the top.

    static final int TILE = 256, MAX_ZOOM = 18;

    static double x(double lon) {
        return (lon + 180) / 360;
    }

    static double y(double lat) {
        double s = Math.sin(Math.toRadians(lat));
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }

    /** {middle x, middle y, zoom} that shows the whole route in w x h px with this much margin. */
    static double[] fit(List<Point> route, int w, int h, int margin) {
        double x0 = 1, x1 = 0, y0 = 1, y1 = 0;
        for (Point p : route) {
            x0 = Math.min(x0, x(p.lon));
            x1 = Math.max(x1, x(p.lon));
            y0 = Math.min(y0, y(p.lat));
            y1 = Math.max(y1, y(p.lat));
        }
        double world = Math.min((w - 2.0 * margin) / Math.max(x1 - x0, 1e-9), (h - 2.0 * margin) / Math.max(y1 - y0, 1e-9));
        return new double[]{(x0 + x1) / 2, (y0 + y1) / 2, Math.max(0, Math.min(MAX_ZOOM, Math.log(world / TILE) / Math.log(2)))};
    }
}
