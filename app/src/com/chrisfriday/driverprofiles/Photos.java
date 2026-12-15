package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.util.LruCache;

import com.chrisfriday.driverprofiles.profiles.CropMath;
import com.chrisfriday.driverprofiles.profiles.PhotoMath;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.StagedPhotos;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;

/**
 * Profile photos (spec 4.3 / 6): square JPEGs, at most 512 x 512, in the app's private storage.
 * Accepts any photo the phone sends (any size, rotated by EXIF), crops it square and shrinks it.
 */
final class Photos {
    private static final LruCache<String, Bitmap> cache = new LruCache<>(12);

    private Photos() {}

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "photos");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** Decode and orient the ORIGINAL and shrink it to at most SRC_MAX on its long edge. @throws IOException if it isn't a photo */
    static Bitmap source(byte[] data) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("That doesn't look like a photo");
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = PhotoMath.sampleSize(o.outWidth, o.outHeight);   // never decode a 12 MP photo in full
        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, d);
        if (bmp == null) throw new IOException("That doesn't look like a photo");

        int rotation = 0;
        try {
            rotation = PhotoMath.rotationFor(new ExifInterface(new ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1));
        } catch (IOException ignored) { }
        float scale = PhotoMath.sourceScale(bmp.getWidth(), bmp.getHeight());
        if (rotation == 0 && scale == 1f) return bmp;
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        if (rotation != 0) m.postRotate(rotation);
        Bitmap out = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
        if (out != bmp) bmp.recycle();
        return out;
    }

    /** The square the crop picks out of the original, at most MAX across. */
    static Bitmap render(Bitmap src, float cx, float cy, float zoom) {
        int[] r = CropMath.square(src.getWidth(), src.getHeight(), cx, cy, zoom);
        float scale = PhotoMath.squareScale(r[2]);
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        return Bitmap.createBitmap(src, r[0], r[1], r[2], r[2], m, true);
    }

    private static void writeJpeg(File f, Bitmap bmp, int quality) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, o)) throw new IOException("Couldn't save the photo");
        }
        if (!tmp.renameTo(f)) throw new IOException("Couldn't save the photo");
    }

    private static File sourceFile(Context c, Profile p) { return new File(dir(c), p.id + ".src.jpg"); }

    /**
     * Save as this profile's photo and return the file name. The original is kept next to it, and {@code crop} ({cx, cy, zoom}, see CropMath; null = the centre) says
     * where the square was cut; the profile's own fields are updated, the caller saves the profile.
     */
    static String save(Context c, Profile p, byte[] data, float[] crop) throws IOException {
        Bitmap src = source(data);
        writeJpeg(sourceFile(c, p), src, 90);
        cut(c, p, src, crop == null ? 0.5f : crop[0], crop == null ? 0.5f : crop[1], crop == null ? 1f : crop[2]);
        return p.id + ".jpg";
    }

    static String save(Context c, Profile p, byte[] data) throws IOException { return save(c, p, data, null); }

    /** The original to frame: the kept one, or for a photo saved before originals were kept, the photo itself. Null when there is none. */
    static Bitmap loadSource(Context c, Profile p) {
        if (p == null || p.photo == null) return null;
        File f = sourceFile(c, p);
        if (!f.isFile()) f = new File(dir(c), p.photo);
        return f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null;
    }

    /** Cut the photo again from its original with a new framing; the caller saves the profile. */
    static void recrop(Context c, Profile p, float cx, float cy, float zoom) throws IOException {
        File keep = sourceFile(c, p);
        Bitmap src = loadSource(c, p);
        if (src == null) throw new IOException("There is no photo to move");
        if (!keep.isFile()) writeJpeg(keep, src, 90);   // an older photo: keep it now, so later moves start from the same picture
        cut(c, p, src, cx, cy, zoom);
    }

    /** Cut the square out of the original, write it as the profile's photo and record where it was cut (clamped, see CropMath). Recycles {@code src}. */
    private static void cut(Context c, Profile p, Bitmap src, float cx, float cy, float zoom) throws IOException {
        cx = CropMath.unit(cx); cy = CropMath.unit(cy); zoom = CropMath.zoom(zoom);
        Bitmap sq = render(src, cx, cy, zoom);
        try {
            writeJpeg(new File(dir(c), p.id + ".jpg"), sq, 88);
        } finally {
            if (sq != src) sq.recycle();
            src.recycle();
            cache.evictAll();
        }
        p.photoCx = cx; p.photoCy = cy; p.photoZoom = zoom;
    }

    static Bitmap load(Context c, Profile p) {
        if (p == null || p.photo == null) return null;
        File f = new File(dir(c), p.photo);
        if (!f.isFile()) return null;
        String key = f.getPath() + ":" + f.lastModified();
        Bitmap b = cache.get(key);
        if (b == null) {
            b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) cache.put(key, b);
        }
        return b;
    }

    static void delete(Context c, Profile p) {
        if (p.photo != null) new File(dir(c), p.photo).delete();
        sourceFile(c, p).delete();
        p.photoCx = 0.5f; p.photoCy = 0.5f; p.photoZoom = 1f;
        cache.evictAll();
    }

    /**
     * Install-time photos (spec 6, option 2): `adb push Alex.jpg` into {@link #stagingDir()} and the
     * app adopts it on the next start. The file name (without extension) is the profile's name or id.
     * @return how many photos were imported
     */
    /** Where `install.sh --photo` leaves photos (shared storage: adb can write there, the app's own folder is locked). */
    static File stagingDir() {
        return new File(android.os.Environment.getExternalStorageDirectory(), "DriverProfiles/import");
    }

    static int importStaged(final Context c) {
        final File dir = stagingDir();
        final android.content.SharedPreferences seen = c.getSharedPreferences("photo_import", Context.MODE_PRIVATE);
        return StagedPhotos.importAll(new StagedPhotos.Folder() {
            @Override public java.util.List<StagedPhotos.Entry> list() {
                File[] files = dir.listFiles();   // null: folder missing, or no storage permission yet
                java.util.List<StagedPhotos.Entry> out = new java.util.ArrayList<>();
                if (files != null) for (File f : files) out.add(new StagedPhotos.Entry(f.getName(), f.length(), f.lastModified()));
                return out;
            }
            @Override public byte[] read(String name) throws IOException { return java.nio.file.Files.readAllBytes(new File(dir, name).toPath()); }
            @Override public void delete(String name) { new File(dir, name).delete(); }
            @Override public void markFailed(String name) { File f = new File(dir, name); f.renameTo(new File(f.getPath() + ".failed")); }
        }, Cars.store(c), new StagedPhotos.Seen() {
            // Without write access the file can't be removed after import; remember it instead
            @Override public boolean has(String stamp) { return seen.getBoolean(stamp, false); }
            @Override public void add(String stamp) { seen.edit().putBoolean(stamp, true).apply(); }
        }, (p, data) -> save(c, p, data), line -> android.util.Log.w(Cars.TAG, line));
    }

    static String describe(Profile p) { return p.photo == null ? Lang.t("photo.none") : Lang.t("photo.set"); }

    static String lower(String s) { return s.toLowerCase(Locale.ROOT); }
}
