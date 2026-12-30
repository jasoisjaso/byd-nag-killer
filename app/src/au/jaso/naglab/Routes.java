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

    /** Below this (evened) the car is putting energy back into the battery. */
    static final float REGEN_KW = -2f;
    /** A shorter stretch of energy back than this is left out of the map, and a shorter break in
     *  one is drawn over: otherwise the line is a row of dots in town. */
    private static final double BACK_M = 60, BACK_BREAK_M = 40;

    /** For each point, true = the stretch from the one before it put energy back (drawn green). */
    static boolean[] back(List<Point> route) {
        int n = route.size();
        boolean[] out = new boolean[n];
        if (!hasPower(route)) return out;
        float[] k = smoothed(route);
        for (int i = 1; i < n; i++) out[i] = !Float.isNaN(k[i]) && !Float.isNaN(k[i - 1]) && (k[i] + k[i - 1]) / 2 < REGEN_KW;
        double[] d = along(route);
        fill(out, d, false, BACK_BREAK_M);
        fill(out, d, true, BACK_M);
        return out;
    }

    /** Turns every run of `what` shorter than m metres into its opposite (the ends stay). */
    private static void fill(boolean[] v, double[] d, boolean what, double m) {
        for (int i = 1; i < v.length; ) {
            int j = i;
            while (j < v.length && v[j] == v[i]) j++;
            boolean inside = i > 1 && j < v.length;
            if (v[i] == what && d[j - 1] - d[i - 1] < m && (what || inside)) for (int x = i; x < j; x++) v[x] = !what;
            i = j;
        }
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

    /** A time along the drive: a round clock time and the point the car was at. */
    static final class Mark {
        final int index;
        final long wall;

        Mark(int index, long wall) {
            this.index = index;
            this.wall = wall;
        }
    }

    private static final int[] STEPS_MIN = {5, 10, 15, 30, 60, 120, 240};

    /** Round clock times along the drive (9:45, 9:50, or 10:00, 10:30 on a long one), the
     *  closest together that gives no more than `most`. None right beside the start or the end,
     *  which have their own times. */
    static List<Mark> marks(List<Point> route, int most, java.util.TimeZone tz) {
        List<Mark> out = new ArrayList<>();
        if (route.size() < 2) return out;
        long t0 = route.get(0).wall, end = route.get(route.size() - 1).wall;
        for (int min : STEPS_MIN) {
            long step = min * 60_000L, off = tz.getOffset(t0), clear = step * 2 / 5;
            out.clear();
            int i = 1;
            for (long w = Math.floorDiv(t0 + off, step) * step + step - off; w <= end - clear; w += step) {
                if (w < t0 + clear) continue;
                while (i < route.size() - 1 && route.get(i).wall < w) i++;
                // Standing at the lights stores no points: the car was still at the one before.
                Point a = route.get(i - 1), b = route.get(i);
                out.add(new Mark(b.wall - w > 30_000L || w - a.wall < b.wall - w ? i - 1 : i, w));
            }
            if (out.size() <= most) break;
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
        return covers(began(f), f.lastModified(), start, end);
    }

    private static boolean covers(long first, long last, long start, long end) {
        return first <= end + SLACK_MS && last >= start - SLACK_MS;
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
        return has(spans(dir), start, end);
    }

    /** Every saved drive's {first, last} time, to ask has() about many trips with one look at the
     *  folder: the trip list asked for each of its 60 rows (#116). */
    static long[][] spans(File dir) {
        File[] l = files(dir);
        long[][] out = new long[l.length][];
        for (int i = 0; i < l.length; i++) out[i] = new long[]{began(l[i]), l[i].lastModified()};
        return out;
    }

    static boolean has(long[][] spans, long start, long end) {
        for (long[] s : spans) if (covers(s[0], s[1], start, end)) return true;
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
