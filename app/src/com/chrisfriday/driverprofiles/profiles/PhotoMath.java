package com.chrisfriday.driverprofiles.profiles;

/**
 * The numbers behind a Profile photo: how big the kept original and the cut square may be, how far to shrink while decoding, and how the camera's
 * EXIF orientation turns into a rotation. The crop itself is {@link CropMath}. Pure Java, so it is tested on the Mac.
 * The phone's framing page (UploadPageHtml) shrinks to the same {@link #SRC_MAX}; the two numbers have to stay equal.
 */
public final class PhotoMath {
    private PhotoMath() {}

    /** The cut square is at most this many pixels across. */
    public static final int MAX = 512;

    /** The kept original is at most this many pixels on its long edge. */
    public static final int SRC_MAX = 1600;

    /** The turn in degrees clockwise for an EXIF orientation value (6, 3 and 8 are 90, 180 and 270); anything else, mirrored values included, is none. */
    public static int rotationFor(int exifOrientation) {
        return exifOrientation == 6 ? 90 : exifOrientation == 3 ? 180 : exifOrientation == 8 ? 270 : 0;
    }

    /** The power of two to decode by, so a large photo is never decoded in full yet the result stays at least SRC_MAX on its long edge. */
    public static int sampleSize(int width, int height) {
        int sample = 1;
        while (Math.max(width, height) / (sample * 2) >= SRC_MAX) sample *= 2;
        return sample;
    }

    /** How much to shrink a decoded original: 1 when it already fits SRC_MAX. */
    public static float sourceScale(int width, int height) {
        return Math.min(1f, (float) SRC_MAX / Math.max(1, Math.max(width, height)));
    }

    /** How much to shrink a cut square of {@code side} pixels: 1 when it already fits MAX. */
    public static float squareScale(int side) {
        return Math.min(1f, (float) MAX / Math.max(1, side));
    }
}
