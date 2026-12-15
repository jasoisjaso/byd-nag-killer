package com.chrisfriday.driverprofiles.profiles;

/** Where a photo is cut (CropMath), how the framing survives in a profile file, and how the phone's framing arrives (UploadServer.cropOf). Run from app/ by test/run.sh. */
public class CropMathTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static boolean near(float a, float b) { return Math.abs(a - b) < 0.002f; }

    public static void main(String[] args) throws Exception {
        // 800 x 400 original: the largest square is 400, centred it starts at x 200
        int[] c = CropMath.square(800, 400, 0.5f, 0.5f, 1f);
        check(c[0] == 200 && c[1] == 0 && c[2] == 400, "centred, no zoom: the middle 400 x 400");
        int[] z = CropMath.square(800, 400, 0.5f, 0.5f, 2f);
        check(z[2] == 200 && z[0] == 300 && z[1] == 100, "zoom 2: half the side, still centred");
        int[] edge = CropMath.square(800, 400, 0f, 0f, 2f);
        check(edge[0] == 0 && edge[1] == 0 && edge[2] == 200, "a centre at the corner is pulled back so the square stays inside the photo");
        int[] far = CropMath.square(800, 400, 1f, 1f, 4f);
        check(far[0] + far[2] == 800 && far[1] + far[2] == 400, "...and at the far corner");
        int[] bad = CropMath.square(800, 400, Float.NaN, 5f, 0.1f);
        check(bad[2] == 400 && bad[0] >= 0 && bad[1] >= 0 && bad[0] + bad[2] <= 800, "nonsense numbers are clamped to something inside the photo");
        check(CropMath.zoom(100f) == CropMath.MAX_ZOOM && CropMath.zoom(0.2f) == 1f && CropMath.zoom(Float.NaN) == 1f, "zoom is held between 1 and the maximum");
        // portrait original: the long side is vertical
        int[] p = CropMath.square(300, 900, 0.5f, 0.2f, 1f);
        check(p[2] == 300 && p[0] == 0 && p[1] == 30, "portrait: a face high in the picture (0.2 down) is framed there");
        // zooming keeps the picture where it was
        float[] r = CropMath.recentre(800, 400, 0f, 0f, 2f);
        check(near(r[0], 100f / 800) && near(r[1], 100f / 400), "recentre: the centre moves so the square fits");
        float[] m = CropMath.pan(800, 400, 0.5f, 0.5f, 2f, 100f, 0f);
        check(near(m[0], 0.5f + 100f / 800) && near(m[1], 0.5f), "pan: moves by original pixels");
        float[] stuck = CropMath.pan(800, 400, 0.5f, 0.5f, 1f, 500f, 500f);
        check(near(stuck[0], 0.75f) && near(stuck[1], 0.5f), "pan at zoom 1 of a wide photo slides along its long side only, and stops at the edge");
        // the profile file keeps the framing, and an old file without it reads as centred
        Profile pr = new Profile(); pr.id = "a"; pr.name = "A"; pr.photo = "a.jpg"; pr.photoCx = 0.3f; pr.photoCy = 0.6f; pr.photoZoom = 2.5f;
        Profile back = Profile.fromMap(MiniJson.parseObject(MiniJson.write(pr.toMap())));
        check(near(back.photoCx, 0.3f) && near(back.photoCy, 0.6f) && near(back.photoZoom, 2.5f), "a profile keeps its photo framing through its file");
        Profile old = Profile.fromMap(MiniJson.parseObject("{\"schema\":1,\"id\":\"b\",\"name\":\"B\",\"photo\":\"b.jpg\"}"));
        check(old.photoCx == 0.5f && old.photoCy == 0.5f && old.photoZoom == 1f, "an older profile file reads as centred, no zoom");
        Profile wild = Profile.fromMap(MiniJson.parseObject("{\"schema\":1,\"id\":\"c\",\"name\":\"C\",\"photo\":\"c.jpg\",\"photoCx\":9,\"photoCy\":-3,\"photoZoom\":99}"));
        check(wild.photoCx == 1f && wild.photoCy == 0f && wild.photoZoom == CropMath.MAX_ZOOM, "a hand-edited file cannot put the framing outside the photo");
        Profile none = new Profile(); none.id = "d"; none.name = "D";
        check(!none.toMap().containsKey("photoCx"), "no photo, no framing in the file");
        // the framing the phone sends
        float[] q = UploadServer.cropOf("cx=0.25&cy=0.5&z=2");
        check(q != null && near(q[0], 0.25f) && near(q[1], 0.5f) && near(q[2], 2f), "the phone's cx, cy and z are read");
        check(UploadServer.cropOf("") == null && UploadServer.cropOf(null) == null && UploadServer.cropOf("cx=0.5&cy=0.5") == null, "missing numbers: no framing, the car centres");
        float[] w = UploadServer.cropOf("cx=7&cy=-1&z=500");
        check(w != null && w[0] == 1f && w[1] == 0f && w[2] == CropMath.MAX_ZOOM, "out-of-range numbers are clamped");
        check(UploadServer.cropOf("cx=abc&cy=0.5&z=1") == null && UploadServer.cropOf("cx=NaN&cy=0.5&z=1") == null, "numbers that are not numbers are ignored");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
