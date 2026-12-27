package au.jaso.naglab;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class RoutesTest {
    static int fails;

    static void check(boolean ok, String what) {
        if (ok) return;
        fails++;
        System.out.println("FAIL " + what);
    }

    static final long T = 1_766_700_000_000L, MIN = 60_000L;

    static Routes.Point at(long wall, double lat, double lon) {
        return new Routes.Point(wall, lat, lon);
    }

    /** A drive of n points, 2 s apart. */
    static void drive(File dir, long from, int n) throws Exception {
        for (int i = 0; i < n; i++) Routes.append(dir, at(from + i * 2000L, -33.8 + i * 0.001, 151.2));
    }

    static File dir() throws Exception {
        return new File(Files.createTempDirectory("routes").toFile(), Routes.DIR);
    }

    public static void main(String[] args) throws Exception {
        keep();
        tripsFindTheirRoute();
        joinedTrip();
        restartMidDrive();
        cutShort();
        oldOnesGo();
        fit();
        power();
        System.out.println(fails == 0 ? "RoutesTest: all passed" : "RoutesTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    /** Waiting at the lights and poor fixes (a car park, a tunnel) add nothing. */
    static void keep() {
        Routes.Point a = at(T, 13.7563, 100.5018);
        check(Routes.keep(null, a, 5), "the first point is kept");
        check(!Routes.keep(null, a, 80), "a fix 80 m out isn't");
        check(!Routes.keep(a, at(T + 2000, 13.75635, 100.5018), 5), "6 m on isn't");
        check(Routes.keep(a, at(T + 2000, 13.7565, 100.5018), 5), "22 m on is");
        check(Math.abs(Routes.metres(at(T, 60, 10), at(T, 60, 11)) - 55_597) < 60, "a degree east at 60 N is about 55.6 km");
    }

    static void tripsFindTheirRoute() throws Exception {
        File d = dir();
        check(!Routes.any(d) && !Routes.has(d, T, T + MIN), "nothing recorded yet");
        drive(d, T, 100);
        drive(d, T + 60 * MIN, 50);
        check(Routes.between(d, T, T + 4 * MIN).size() == 100, "the first trip has its own points only");
        check(Routes.between(d, T + 60 * MIN, T + 62 * MIN).size() == 50, "the second too");
        check(!Routes.has(d, T + 30 * MIN, T + 40 * MIN), "a trip without a route says so");
        // the car's counters are read once a minute: the trip can look shorter than the drive
        check(Routes.between(d, T + 30_000, T + 2 * MIN + 30_000).size() == 100, "a trip a little short of the drive");
        Routes.clear(d);
        check(!Routes.any(d), "deleted");
    }

    /** The list joins trips over a short stop: both halves show. */
    static void joinedTrip() throws Exception {
        File d = dir();
        drive(d, T, 30);
        drive(d, T + 9 * MIN, 30);
        check(d.list().length == 2, "a 9 minute stop starts a new file");
        check(Routes.between(d, T, T + 10 * MIN).size() == 60, "the joined trip has both");
    }

    static void restartMidDrive() throws Exception {
        File d = dir();
        drive(d, T, 30);
        drive(d, T + 2 * MIN, 30);
        check(d.list().length == 1, "the app restarted mid-drive: the same file goes on");
    }

    /** Power off in the middle of a write. */
    static void cutShort() throws Exception {
        File d = dir();
        drive(d, T, 10);
        File f = d.listFiles()[0];
        long was = f.lastModified();
        try (FileOutputStream o = new FileOutputStream(f, true)) {
            o.write("17667000".getBytes("UTF-8"));
        }
        f.setLastModified(was);
        check(Routes.between(d, T, T + MIN).size() == 10, "a line cut short is skipped");
    }

    static void oldOnesGo() throws Exception {
        File d = dir();
        drive(d, T - Routes.KEEP_MS - MIN, 10);
        drive(d, T, 10);
        Routes.prune(d, T);
        check(d.list().length == 1 && Routes.has(d, T, T + MIN), "only the route older than 90 days goes");
    }

    /** From 0.10.27-exp4 a point carries the car's speed and power: old 3-column files still read. */
    static void power() throws Exception {
        File d = dir();
        Routes.append(d, at(T, -27.5, 153.1));   // an old-style point
        for (int i = 1; i <= 40; i++) {
            float kw = i < 20 ? 30f : i < 30 ? 4f : -15f;   // hard, easy, then slowing
            Routes.append(d, new Routes.Point(T + i * 2000L, -27.5 + i * 0.0003, 153.1, 50f + i, kw));
        }
        List<Routes.Point> r = Routes.between(d, T, T + MIN * 2);
        check(r.size() == 41, "old and new points read together: " + r.size());
        check(!r.get(0).hasPower() && Float.isNaN(r.get(0).kmh) && r.get(5).kw == 30f && r.get(5).kmh == 55f, "speed and power read back");
        check(Routes.hasPower(r), "a route with power on most points is drawn by effort");
        check(Routes.Point.parse("1\t-27.5\t153.1\t-\t-12.5").kw == -12.5f
                && Float.isNaN(Routes.Point.parse("1\t-27.5\t153.1\t-\t-12.5").kmh), "a missing speed is a dash");
        check(Routes.Point.parse("1\t-27.5\t153.1\t5") == null, "4 columns is a cut-off line");
        check(Routes.effort(30) == Routes.HARD && Routes.effort(10) == Routes.STEADY && Routes.effort(3) == Routes.EASY
                && Routes.effort(-5) == Routes.REGEN && Routes.effort(Float.NaN) == Routes.UNKNOWN, "effort bands");
        float back = Routes.regenKwh(r);
        // 10 steps of 2 s at 15 kW back = 20 s x 15 kW = 0.083 kWh (the step into it counts half)
        check(back > 0.07f && back < 0.09f, "energy back from slowing: " + back);
        check(Routes.hardest(r) >= 0 && Routes.hardest(r) < 20, "the strip starts on the hardest part");
        double[] al = Routes.along(r);
        check(Routes.at(al, 0) == 0 && Routes.at(al, 1) == r.size() - 1, "the strip's ends are the route's ends");
        List<Routes.Point> old = new ArrayList<>();
        for (int i = 0; i < 40; i++) old.add(at(T + i * 2000L, -27.5, 153.1 + i * 0.001));
        check(!Routes.hasPower(old) && Float.isNaN(Routes.regenKwh(old)), "an old route stays one plain line");
        // a mark every 5 minutes, none in the last 3
        List<Routes.Point> m = new ArrayList<>();
        for (int i = 0; i <= 26 * 30; i++) m.add(at(T + i * 2000L, -27.5 + i * 0.0001, 153.1));
        List<Integer> marks = Routes.marks(m, 5 * MIN);
        check(marks.size() == 4, "a 26 minute drive gets marks at 5, 10, 15 and 20 min: " + marks.size());
        check(m.get(marks.get(0)).wall - T == 5 * MIN, "the first mark is at 5 minutes");
    }

    static void fit() {
        check(Math.abs(Routes.x(0) - 0.5) < 1e-9 && Math.abs(Routes.y(0) - 0.5) < 1e-9, "0,0 is the middle of the map");
        // the formula on OpenStreetMap's wiki (Slippy map tilenames), written the other way
        double lat = Math.toRadians(-33.8568), t = Math.tan(lat);
        double wiki = (1 - Math.log(t + 1 / Math.cos(lat)) / Math.PI) / 2;
        check(Math.abs(Routes.y(-33.8568) - wiki) < 1e-9, "the tile row matches: " + Routes.y(-33.8568) + ", " + wiki);
        List<Routes.Point> r = new ArrayList<>();
        r.add(at(T, 13.70, 100.50));
        r.add(at(T, 13.80, 100.70));
        double[] f = Routes.fit(r, 1000, 600, 50);
        double world = Routes.TILE * Math.pow(2, f[2]);
        check(Math.abs((Routes.x(100.70) - Routes.x(100.50)) * world - 900) < 1, "the route fills the width less the margins");
        r.remove(1);
        check(Routes.fit(r, 1000, 600, 50)[2] == Routes.MAX_ZOOM, "a single point stops at the closest zoom");
    }
}
