package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Side camera on the dash, step 1 (owner OK, 20 Dec): a parked test. Only in P. It looks at the
 * car's video devices (read-only shell), then opens the one camera Android lists for 2 seconds,
 * counts frames, times them, and keeps one picture, so we can see whether it's the reversing
 * camera alone or BYD's four cameras side by side. It never takes a camera from BYD: if
 * Android says the camera is in use, it stops there. The result and a small copy of the
 * picture go into the next car report (top, so the 96 KB cut can't drop them).
 */
final class CamTest {
    private CamTest() {
    }

    /** The last result, for the car report: text, and the picture as base64 JPEG (or null). */
    static volatile String lastText, lastPicture;

    private static final long RUN_MS = 2_000;
    private static final int THUMB_W = 960, THUMB_MAX = 22 * 1024;

    static final String SHELL = "echo \"video devices: $(ls -l /dev/video* 2>&1 | awk '{print $1, $3, $4, $NF}' | tr '\\n' ';' | cut -c1-700)\"; "
            + "for f in /vendor/bin/ais_v4l2loopback_config.xml /system/bin/ais_v4l2loopback_config.xml /vendor/etc/ais_v4l2loopback_config.xml; do "
            + "[ -r \"$f\" ] && echo \"loopback config $f: $(tr -s ' \\n\\t' ' ' < \"$f\" | cut -c1-1500)\"; done; "
            + "echo \"camera streams: $(dumpsys media.camera 2>/dev/null | grep -iE 'Device [0-9]|availableStreamConfigurations|Facing|state|Client|PID' | head -20 | tr -s ' ' | tr '\\n' ';' | cut -c1-1200)\"";

    /** Runs the whole test on its own thread and calls done with a short summary. */
    static void start(Context c, java.util.function.Consumer<String> done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            String r;
            try {
                r = run(app);
            } catch (Throwable t) {
                r = "camera test failed: " + t;
            }
            lastText = r;
            final String out = r;
            new Handler(android.os.Looper.getMainLooper()).post(() -> done.accept(out));
        }, "naglab-camtest").start();
    }

    private static String run(Context c) throws Exception {
        StringBuilder b = new StringBuilder();
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date());
        b.append("run ").append(stamp).append('\n');
        AdasClient adas = NagService.adasNow();
        int gear = adas == null ? Integer.MIN_VALUE : adas.gear();
        if (gear != Trips.GEAR_P) {
            lastPicture = null;
            return b.append("not run: only in P (gear reads ").append(gear == Integer.MIN_VALUE ? "no answer" : gear).append(")").toString();
        }
        // the shell part: the camera permission (shell can grant it), and a look at the devices
        AdbLocal a = null;
        try {
            a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000, false, 0, () -> { });
            a.shell("pm grant " + c.getPackageName() + " android.permission.CAMERA 2>&1");
            String s = a.shell(SHELL);
            b.append(s == null ? "shell: no answer" : s.trim()).append('\n');
        } catch (Throwable t) {
            b.append("shell: couldn't connect: ").append(t).append('\n');
        } finally {
            if (a != null) {
                try {
                    a.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (c.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            lastPicture = null;
            return b.append("camera: permission not given, nothing opened").toString();
        }
        b.append(camera(c));
        return b.toString();
    }

    private static String camera(Context c) throws Exception {
        StringBuilder b = new StringBuilder();
        CameraManager cm = c.getSystemService(CameraManager.class);
        String[] ids = cm.getCameraIdList();
        b.append("cameras Android lists: ").append(ids.length).append('\n');
        if (ids.length == 0) return b.toString();
        HandlerThread ht = new HandlerThread("naglab-cam");
        ht.start();
        Handler h = new Handler(ht.getLooper());
        // which cameras are free right now: the callback says so for each at registration
        final Set<String> free = Collections.synchronizedSet(new HashSet<>()), busy = Collections.synchronizedSet(new HashSet<>());
        CameraManager.AvailabilityCallback av = new CameraManager.AvailabilityCallback() {
            @Override
            public void onCameraAvailable(String id) {
                free.add(id);
                busy.remove(id);
            }

            @Override
            public void onCameraUnavailable(String id) {
                busy.add(id);
                free.remove(id);
            }
        };
        cm.registerAvailabilityCallback(av, h);
        SystemClock.sleep(600);
        try {
            String id = ids[0];
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING), ts = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            b.append("camera ").append(id).append(": facing ").append(facing).append(", timestamps ")
                    .append(ts != null && ts == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME ? "realtime" : "unknown").append('\n');
            Size yuv = biggest(map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888));
            Size jpg = biggest(map == null ? null : map.getOutputSizes(ImageFormat.JPEG));
            b.append("  sizes: yuv ").append(list(map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888)))
                    .append(", jpeg ").append(list(map == null ? null : map.getOutputSizes(ImageFormat.JPEG))).append('\n');
            if (busy.contains(id) || !free.contains(id)) {
                lastPicture = null;
                return b.append("  in use (").append(busy.contains(id) ? "BYD has it" : "no answer").append("): not opened, nothing taken from BYD\n").toString();
            }
            boolean useYuv = yuv != null;
            Size size = useYuv ? yuv : jpg;
            if (size == null) return b.append("  no picture size offered\n").toString();
            b.append(grab(cm, id, size, useYuv ? ImageFormat.YUV_420_888 : ImageFormat.JPEG,
                    ts != null && ts == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME, h, c));
        } finally {
            cm.unregisterAvailabilityCallback(av);
            ht.quitSafely();
        }
        return b.toString();
    }

    private static String grab(CameraManager cm, String id, Size size, int format, boolean realtime, Handler h, Context c) throws Exception {
        StringBuilder b = new StringBuilder();
        ImageReader reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), format, 3);
        final AtomicReference<CameraDevice> dev = new AtomicReference<>();
        final AtomicReference<String> err = new AtomicReference<>();
        final AtomicInteger frames = new AtomicInteger();
        final AtomicLong firstAt = new AtomicLong(-1), lagSum = new AtomicLong(), lagMax = new AtomicLong();
        final AtomicReference<byte[]> pic = new AtomicReference<>();
        final long t0 = SystemClock.elapsedRealtime();
        CountDownLatch opened = new CountDownLatch(1);
        reader.setOnImageAvailableListener(r -> {
            Image im = r.acquireLatestImage();
            if (im == null) return;
            try {
                int n = frames.incrementAndGet();
                if (firstAt.get() < 0) firstAt.set(SystemClock.elapsedRealtime() - t0);
                if (realtime) {
                    long lag = (SystemClock.elapsedRealtimeNanos() - im.getTimestamp()) / 1_000_000;
                    if (lag >= 0 && lag < 5_000) {
                        lagSum.addAndGet(lag);
                        if (lag > lagMax.get()) lagMax.set(lag);
                    }
                }
                if (n == 15 || pic.get() == null) pic.set(jpeg(im));   // a later frame: exposure has settled
            } catch (Throwable t) {
                err.compareAndSet(null, "frame: " + t);
            } finally {
                im.close();
            }
        }, h);
        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice d) {
                dev.set(d);
                opened.countDown();
            }

            @Override
            public void onDisconnected(CameraDevice d) {
                err.compareAndSet(null, "disconnected (BYD took it back?)");
                d.close();
                opened.countDown();
            }

            @Override
            public void onError(CameraDevice d, int e) {
                err.compareAndSet(null, "open error " + e);
                d.close();
                opened.countDown();
            }
        }, h);
        try {
            if (!opened.await(5, TimeUnit.SECONDS) || dev.get() == null) {
                return b.append("  open: ").append(err.get() == null ? "timed out" : err.get()).append('\n').toString();
            }
            b.append("  opened in ").append(SystemClock.elapsedRealtime() - t0).append(" ms, ").append(size.getWidth())
                    .append('x').append(size.getHeight()).append(format == ImageFormat.JPEG ? " jpeg" : " yuv").append('\n');
            CountDownLatch configured = new CountDownLatch(1);
            final AtomicReference<CameraCaptureSession> sess = new AtomicReference<>();
            CameraDevice d = dev.get();
            d.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    sess.set(s);
                    try {
                        CaptureRequest.Builder rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        rb.addTarget(reader.getSurface());
                        s.setRepeatingRequest(rb.build(), null, h);
                    } catch (Throwable t) {
                        err.compareAndSet(null, "request: " + t);
                    }
                    configured.countDown();
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    err.compareAndSet(null, "session refused");
                    configured.countDown();
                }
            }, h);
            configured.await(5, TimeUnit.SECONDS);
            long runFrom = SystemClock.elapsedRealtime();
            SystemClock.sleep(RUN_MS);
            int n = frames.get();
            long ran = SystemClock.elapsedRealtime() - runFrom;
            b.append(String.format(Locale.US, "  frames: %d in %d ms (%.1f a second), first after %d ms", n, ran,
                    n * 1000f / Math.max(1, ran), firstAt.get())).append('\n');
            if (realtime && n > 0) {
                b.append("  camera to app: average ").append(lagSum.get() / n).append(" ms, worst ").append(lagMax.get()).append(" ms\n");
            }
            if (err.get() != null) b.append("  problem: ").append(err.get()).append('\n');
            if (sess.get() != null) {
                try {
                    sess.get().stopRepeating();
                } catch (Throwable ignored) {
                }
            }
        } finally {
            if (dev.get() != null) dev.get().close();
            reader.close();
        }
        byte[] p = pic.get();
        if (p == null) {
            lastPicture = null;
            return b.append("  no picture\n").toString();
        }
        File f = new File(c.getExternalFilesDir(null), "camera-test.jpg");
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(p);
        }
        lastPicture = thumb(p);
        b.append("  picture: ").append(f).append(", copy in this report ").append(lastPicture == null ? "failed" : lastPicture.length() / 1024 + " KB").append('\n');
        return b.toString();
    }

    private static Size biggest(Size[] s) {
        Size best = null;
        if (s != null) for (Size z : s) if (best == null || (long) z.getWidth() * z.getHeight() > (long) best.getWidth() * best.getHeight()) best = z;
        return best;
    }

    private static String list(Size[] s) {
        if (s == null || s.length == 0) return "none";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length && i < 8; i++) b.append(i == 0 ? "" : " ").append(s[i].getWidth()).append('x').append(s[i].getHeight());
        return b.toString();
    }

    /** One frame as JPEG bytes. */
    private static byte[] jpeg(Image im) {
        if (im.getFormat() == ImageFormat.JPEG) {
            ByteBuffer buf = im.getPlanes()[0].getBuffer();
            byte[] out = new byte[buf.remaining()];
            buf.get(out);
            return out;
        }
        int w = im.getWidth(), hgt = im.getHeight();
        byte[] nv21 = new byte[w * hgt * 3 / 2];
        Image.Plane[] p = im.getPlanes();
        copy(p[0], w, hgt, nv21, 0, 1);
        // NV21: V then U, interleaved, at half size
        int off = w * hgt;
        ByteBuffer u = p[1].getBuffer(), v = p[2].getBuffer();
        int rs = p[1].getRowStride(), ps = p[1].getPixelStride();
        for (int y = 0; y < hgt / 2; y++) {
            for (int x = 0; x < w / 2; x++) {
                int i = y * rs + x * ps;
                nv21[off++] = v.get(Math.min(i, v.limit() - 1));
                nv21[off++] = u.get(Math.min(i, u.limit() - 1));
            }
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        new YuvImage(nv21, ImageFormat.NV21, w, hgt, null).compressToJpeg(new Rect(0, 0, w, hgt), 85, o);
        return o.toByteArray();
    }

    private static void copy(Image.Plane pl, int w, int h, byte[] out, int off, int step) {
        ByteBuffer buf = pl.getBuffer();
        int rs = pl.getRowStride(), ps = pl.getPixelStride();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) out[off + (y * w + x) * step] = buf.get(Math.min(y * rs + x * ps, buf.limit() - 1));
        }
    }

    /** A small copy for the report, base64, under THUMB_MAX. */
    private static String thumb(byte[] jpg) {
        Bitmap full = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
        if (full == null) return null;
        int w = Math.min(THUMB_W, full.getWidth()), h = Math.max(1, Math.round(full.getHeight() * (w / (float) full.getWidth())));
        Bitmap s = Bitmap.createScaledBitmap(full, w, h, true);
        for (int q = 60; q >= 15; q -= 10) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            s.compress(Bitmap.CompressFormat.JPEG, q, o);
            String b64 = Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
            if (b64.length() <= THUMB_MAX || q == 20) return b64;
        }
        return null;
    }
}
