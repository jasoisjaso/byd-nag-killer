package au.jaso.naglab;

import java.util.List;

/**
 * Where a time goes beside its point on a drive's map: on the side where it covers the least of
 * the route, never over another time or a button, never off the map. Boxes are {left, top,
 * right, bottom} in px. No Android here, so it's tested on a computer.
 */
final class MapLabels {
    private MapLabels() {
    }

    /** Which way from the point, best first: right, left, above, below, then the corners. */
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, -1}, {0, 1}, {1, -1}, {-1, -1}, {1, 1}, {-1, 1}};

    /**
     * The box for a w x h label at (x, y), or null when every side is taken (the time is then
     * left out: a time that can't be read is worse than none).
     *
     * @param gap   from the point to the label
     * @param edge  the least room left to the map's edge
     * @param most  the most points of the line it may cover
     * @param line  the route on screen: x, y, x, y, ... close enough together that a label can't
     *              slip between two points
     * @param taken boxes already used (other times, the buttons over the map)
     */
    static float[] place(float x, float y, float w, float h, float gap, float edge, float mapW, float mapH,
                         int most, float[] line, List<float[]> taken) {
        float[] best = null;
        int bestHits = Integer.MAX_VALUE;
        for (int[] s : SIDES) {
            // a corner sits closer in: its own corner is what's near the point
            float g = s[0] != 0 && s[1] != 0 ? gap * 0.7f : gap;
            float l = s[0] > 0 ? x + g : s[0] < 0 ? x - g - w : x - w / 2;
            float t = s[1] > 0 ? y + g : s[1] < 0 ? y - g - h : y - h / 2;
            float[] b = {l, t, l + w, t + h};
            if (l < edge || t < edge || b[2] > mapW - edge || b[3] > mapH - edge) continue;
            boolean free = true;
            for (float[] o : taken) if (meet(b, o)) free = false;
            if (!free) continue;
            int hits = 0;
            for (int i = 0; i + 1 < line.length; i += 2) {
                if (line[i] >= l && line[i] <= b[2] && line[i + 1] >= t && line[i + 1] <= b[3]) hits++;
            }
            if (hits <= most && hits < bestHits) {
                best = b;
                bestHits = hits;
            }
        }
        return best;
    }

    static boolean meet(float[] a, float[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }
}
