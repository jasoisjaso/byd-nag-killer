package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

public class MapLabelsTest {
    static int fails;

    static void check(boolean ok, String what) {
        if (ok) return;
        fails++;
        System.out.println("FAIL " + what);
    }

    /** A straight line of points 5 px apart. */
    static float[] line(float x0, float y0, float x1, float y1) {
        int n = (int) (Math.hypot(x1 - x0, y1 - y0) / 5) + 1;
        float[] p = new float[n * 2 + 2];
        for (int i = 0; i <= n; i++) {
            p[i * 2] = x0 + (x1 - x0) * i / n;
            p[i * 2 + 1] = y0 + (y1 - y0) * i / n;
        }
        return p;
    }

    static float[] put(float x, float y, float[] line, List<float[]> taken) {
        return MapLabels.place(x, y, 60, 20, 12, 6, 400, 300, 2, line, taken);
    }

    public static void main(String[] args) {
        List<float[]> none = new ArrayList<>();
        float[] b = put(200, 150, line(200, 50, 200, 250), none);
        check(b != null && b[0] == 212, "a road going up: the time sits to its right");
        b = put(200, 150, line(50, 150, 350, 150), none);
        check(b != null && b[3] <= 150 - 12, "a road going across: the time sits above it, not on it");
        b = put(380, 150, line(380, 50, 380, 250), none);
        check(b != null && b[2] <= 380, "no room at the right edge: the time goes left");
        List<float[]> taken = new ArrayList<>();
        taken.add(new float[]{205, 100, 300, 200});
        b = put(200, 150, line(200, 50, 200, 250), taken);
        check(b != null && b[2] <= 200, "a button to the right: the time goes left");
        taken.clear();
        taken.add(new float[]{100, 50, 300, 250});
        check(put(200, 150, line(200, 50, 200, 250), taken) == null, "no free side: no time at all");
        check(put(500, 150, new float[0], none) == null, "a point off the map has no time stuck to the edge");
        float[] all = new float[2 * 40 * 40];   // a knot of roads all round
        for (int i = 0; i < 1600; i++) {
            all[i * 2] = 100 + i % 40 * 5;
            all[i * 2 + 1] = 50 + i / 40 * 5;
        }
        check(put(200, 150, all, none) == null, "every side over the drive: no time on top of it");
        System.out.println(fails == 0 ? "MapLabelsTest: all passed" : "MapLabelsTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
