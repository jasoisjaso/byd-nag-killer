package com.chrisfriday.driverprofiles.profiles;

/**
 * Where a driver's photo is cut from its original. The crop is a square given by the point it is centred on (cx and cy, 0 to 1 across and down the original)
 * and a zoom (1 = the largest square that fits, 2 = half that side, and so on). The same three numbers come from the phone's framing page and from the car's
 * own editor, so a photo can be moved again later from the original. Pure Java so it is tested on the Mac.
 */
public final class CropMath {
    private CropMath() {}

    public static final float MAX_ZOOM = 6f;

    public static float zoom(float z) { return Float.isNaN(z) ? 1f : Math.max(1f, Math.min(MAX_ZOOM, z)); }

    public static float unit(float v) { return Float.isNaN(v) ? 0.5f : Math.max(0f, Math.min(1f, v)); }

    /** The square to cut: {left, top, side} in pixels of a w x h original. The square always lies inside the original. */
    public static int[] square(int w, int h, float cx, float cy, float zoom) {
        int side = Math.max(1, Math.round(Math.min(w, h) / zoom(zoom)));
        int left = Math.round(unit(cx) * w - side / 2f), top = Math.round(unit(cy) * h - side / 2f);
        left = Math.max(0, Math.min(w - side, left));
        top = Math.max(0, Math.min(h - side, top));
        return new int[]{left, top, side};
    }

    /** The centre that keeps the same square after the zoom changes, so zooming in and out stays on the face. Returns {cx, cy}, clamped so the square fits. */
    public static float[] recentre(int w, int h, float cx, float cy, float zoom) {
        int[] s = square(w, h, cx, cy, zoom);
        return new float[]{(s[0] + s[2] / 2f) / w, (s[1] + s[2] / 2f) / h};
    }

    /** Move the crop by dx, dy pixels of the ORIGINAL (positive = the square moves right / down). Returns {cx, cy}. */
    public static float[] pan(int w, int h, float cx, float cy, float zoom, float dx, float dy) {
        int[] s = square(w, h, cx, cy, zoom);
        return recentre(w, h, (s[0] + s[2] / 2f + dx) / w, (s[1] + s[2] / 2f + dy) / h, zoom);
    }
}
