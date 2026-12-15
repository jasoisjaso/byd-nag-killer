package com.chrisfriday.driverprofiles.profiles;

/** The photo numbers: EXIF rotation, decode sampling and the two size limits. Run from app/ by test/run.sh. */
public class PhotoMathTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        // EXIF orientation: 1 normal, 6 / 3 / 8 the turns, the mirrored ones (2, 4, 5, 7) and unknown values are left alone
        check(PhotoMath.rotationFor(6) == 90 && PhotoMath.rotationFor(3) == 180 && PhotoMath.rotationFor(8) == 270, "orientation 6, 3, 8 turn 90, 180, 270");
        boolean none = true;
        for (int o : new int[] {0, 1, 2, 4, 5, 7, 9, -1}) none &= PhotoMath.rotationFor(o) == 0;
        check(none, "normal, mirrored and unknown orientations do not turn");

        // decode sampling: halve while the result stays at least SRC_MAX on the long edge
        check(PhotoMath.sampleSize(800, 600) == 1 && PhotoMath.sampleSize(1600, 1200) == 1, "a photo at or under SRC_MAX is decoded in full");
        check(PhotoMath.sampleSize(3199, 2000) == 1 && PhotoMath.sampleSize(3200, 2000) == 2, "halved only once the half is still SRC_MAX");
        check(PhotoMath.sampleSize(4032, 3024) == 2, "a 12 MP photo is halved");
        check(PhotoMath.sampleSize(8064, 6048) == 4 && PhotoMath.sampleSize(6048, 8064) == 4, "a 48 MP photo is quartered, portrait or landscape");
        boolean stays = true;
        for (int w = 100; w < 20000; w += 137) { int s = PhotoMath.sampleSize(w, w / 2 + 1); stays &= Integer.bitCount(s) == 1 && (s == 1 || w / s >= PhotoMath.SRC_MAX); }
        check(stays, "the sample is a power of two and never decodes below SRC_MAX");

        // size limits
        check(PhotoMath.sourceScale(1600, 900) == 1f && PhotoMath.sourceScale(800, 600) == 1f, "an original that fits is not shrunk");
        check(PhotoMath.sourceScale(3200, 1000) == 0.5f && PhotoMath.sourceScale(1000, 3200) == 0.5f, "the long edge decides the shrink");
        check(PhotoMath.squareScale(512) == 1f && PhotoMath.squareScale(100) == 1f && PhotoMath.squareScale(1024) == 0.5f, "a square over MAX is shrunk to it");
        check(PhotoMath.sourceScale(0, 0) == 1f && PhotoMath.squareScale(0) == 1f, "degenerate sizes do not divide by zero");
        check(PhotoMath.MAX == 512 && PhotoMath.SRC_MAX == 1600, "the limits are the ones the phone page uses");
        check(UploadPageHtml.TEMPLATE.contains("var SRC_MAX = " + PhotoMath.SRC_MAX + ";"), "the phone page shrinks to the same SRC_MAX");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
