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
        /** The car's speed (km/h) and power (kW, regen below 0) when the fix came in; NaN when
         *  the car didn't give them (and on every point from before 0.10.27-exp4). */
        final float kmh, kw;

        Point(long wall, double lat, double lon) {
            this(wall, lat, lon, Float.NaN, Float.NaN);
        }

        Point(long wall, double lat, double lon, float kmh, float kw) {
            this.wall = wall;
            this.lat = lat;
            this.lon = lon;
            this.kmh = kmh;
            this.kw = kw;
        }

        boolean hasPower() {
            return !Float.isNaN(kw);
        }

        String line() {
            if (Float.isNaN(kmh) && Float.isNaN(kw)) return String.format(Locale.US, "%d\t%.5f\t%.5f\n", wall, lat, lon);
            return String.format(Locale.US, "%d\t%.5f\t%.5f\t%s\t%s\n", wall, lat, lon, num(kmh), num(kw));
        }

        private static String num(float v) {
            return Float.isNaN(v) ? "-" : String.format(Locale.US, "%.1f", v);
        }

        private static float num(String s) {
            return "-".equals(s) ? Float.NaN : Float.parseFloat(s);
        }

        /** null = a line cut short by the power going off. Three columns (before 0.10.27-exp4)
         *  or five (with speed and power). */
        static Point parse(String line) {
            String[] f = line.split("\t");
            if (f.length != 3 && f.length != 5) return null;
            try {
                double lat = Double.parseDouble(f[1]), lon = Double.parseDouble(f[2]);
                if (f.length == 3) return new Point(Long.parseLong(f[0]), lat, lon);
                return new Point(Long.parseLong(f[0]), lat, lon, num(f[3]), num(f[4]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Enough points carry the car's power to draw the route by effort and the energy strip. */
    static boolean hasPower(List<Point> route) {
        int n = 0;
        for (Point p : route) if (p.hasPower()) n++;
        return n >= 10 && n * 2 >= route.size();
    }

    /** How hard the car worked over a stretch, for the line's shade: REGEN (energy back),
     *  EASY, STEADY, HARD. Power evened over about 16 s (the car gives a reading a second, a
     *  point is kept every 2 s or 15 m), so one stab at the pedal doesn't paint a block white. */
    static final int REGEN = 0, EASY = 1, STEADY = 2, HARD = 3, UNKNOWN = -1;
    static final float REGEN_KW = -2f, STEADY_KW = 6f, HARD_KW = 20f;

    static int effort(float kw) {
        if (Float.isNaN(kw)) return UNKNOWN;
        return kw < REGEN_KW ? REGEN : kw < STEADY_KW ? EASY : kw < HARD_KW ? STEADY : HARD;
    }

    /** Power evened over the points around each one (4 either side), NaN kept where none had it. */
    static float[] smoothed(List<Point> route) {
        int n = route.size();
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            float sum = 0;
            int c = 0;
            for (int j = Math.max(0, i - 4); j <= Math.min(n - 1, i + 4); j++) {
                if (route.get(j).hasPower()) {
                    sum += route.get(j).kw;
                    c++;
                }
            }
            out[i] = c == 0 ? Float.NaN : sum / c;
        }
        return out;
    }

    /** Metres along the route at each point, from the start. */
    static double[] along(List<Point> route) {
        double[] d = new double[route.size()];
        for (int i = 1; i < d.length; i++) d[i] = d[i - 1] + metres(route.get(i - 1), route.get(i));
        return d;
    }

    /** The point nearest a share (0..1) of the way along. -1 for an empty route. */
    static int at(double[] along, double share) {
        if (along.length == 0) return -1;
        double want = Math.max(0, Math.min(1, share)) * along[along.length - 1];
        int best = 0;
        for (int i = 1; i < along.length; i++) if (Math.abs(along[i] - want) < Math.abs(along[best] - want)) best = i;
        return best;
    }

    /** The point that had the most power (the strip's handle starts there), or -1. */
    static int hardest(List<Point> route) {
        float[] k = smoothed(route);
        int best = -1;
        for (int i = 0; i < k.length; i++) if (!Float.isNaN(k[i]) && (best < 0 || k[i] > k[best])) best = i;
        return best;
    }

    /** Energy back from slowing, kWh, worked out from the points' power (trapezoids between
     *  points, gaps of over 30 s skipped). NaN without power on the route. */
    static float regenKwh(List<Point> route) {
        if (!hasPower(route)) return Float.NaN;
        double kwh = 0;
        for (int i = 1; i < route.size(); i++) {
            Point a = route.get(i - 1), b = route.get(i);
            long dt = b.wall - a.wall;
            if (!a.hasPower() || !b.hasPower() || dt <= 0 || dt > 30_000) continue;
            double back = (Math.max(0, -a.kw) + Math.max(0, -b.kw)) / 2;
            kwh += back * dt / 3_600_000.0;
        }
        return (float) kwh;
    }

    /** Indices of the points closest after every 5 minutes of the drive (the time marks), not
     *  the first or within 3 minutes of the end. */
    static List<Integer> marks(List<Point> route, long every) {
        List<Integer> out = new ArrayList<>();
        if (route.size() < 2) return out;
        long t0 = route.get(0).wall, end = route.get(route.size() - 1).wall, next = t0 + every;
        for (int i = 1; i < route.size(); i++) {
            long w = route.get(i).wall;
            if (w >= next) {
                if (end - w >= 3 * 60_000L) out.add(i);
                while (next <= w) next += every;
            }
        }
        return out;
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
