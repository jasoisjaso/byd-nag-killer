package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Side camera on the dash (#101): gets the pictures. An app can't open the car's surround cameras,
 * the shell user can: nkcam (app/nkcam/nkcam.c, our own) is put in /data/local/tmp and started over
 * the app's own debugging link, and streams the camera asked for to this app on 127.0.0.1. It
 * lets the cameras go by itself as soon as this side hangs up, also when BYD stops the app.
 *
 * Reads pictures only. Nothing is kept and nothing leaves the car.
 */
final class SideCam {
    static final int W = 576, H = 390;
    /** What the tool cuts out of the fisheye: a door mirror's look back along the car (nkcam's
     *  "view"), set by eye on stills from the owner's car. */
    static final String VIEW = "49,4,74,27";
    private static final int PORT = 5590, MAGIC = 0x4E4B4346;
    private static final String ASSET = "nkcam", PATH = "/data/local/tmp/nkcam", LOG = PATH + ".log";

    /** One picture. The bitmap is used again a few pictures later: draw it, don't keep it. */
    static final class Frame {
        final Bitmap bitmap;
        final int input;
        final long at;

        Frame(Bitmap b, int input, long at) {
            bitmap = b;
            this.input = input;
            this.at = at;
        }
    }

    /** The newest picture, null when there is none. */
    static volatile Frame last;

    private final Context app;
    private final Runnable onFrame;
    private volatile boolean wanted;
    private volatile Socket socket;
    private volatile Thread thread;
    private volatile int input = -1;
    private int sent = -1;
    private volatile int fails;
    private volatile long nextTry;

    // for the car report
    private static volatile String state = "not started";
    private static volatile int shows, frames;
    private static volatile long firstMs = -1, worstFirst = -1, worstGap = -1;
    private long askedAt = -1, lastAt = -1;

    /** onFrame runs on the reading thread for every picture. */
    SideCam(Context c, Runnable onFrame) {
        app = c.getApplicationContext();
        this.onFrame = onFrame;
    }

    static String report() {
        return state + "; shown " + shows + " times, " + frames + " pictures"
                + (firstMs < 0 ? "" : ", first one after " + firstMs + " ms (slowest " + worstFirst + ")")
                + (worstGap < 0 ? "" : ", longest gap " + worstGap + " ms");
    }

    /** Called ten times a second from the dash loop. run = cameras on; input = the one to show,
     *  -1 none. */
    void tick(boolean run, int input) {
        long now = SystemClock.elapsedRealtime();
        if (!run) {
            if (wanted) stop();
            return;
        }
        wanted = true;
        Thread t = thread;
        if (t == null || !t.isAlive()) {
            if (nextTry < 0 || now < nextTry) return;
            t = new Thread(this::session, "naglab-sidecam");
            thread = t;
            t.start();
        }
        ask(input);
    }

    private synchronized void ask(int want) {
        input = want;
        Socket s = socket;
        if (s == null || want == sent) return;
        try {
            s.getOutputStream().write(want < 0 ? 0xFF : want);
            sent = want;
            if (want >= 0) {
                shows++;
                askedAt = SystemClock.elapsedRealtime();
                lastAt = -1;
            } else {
                askedAt = -1;
                last = null;
            }
        } catch (IOException e) {
            hangUp();
        }
    }

    /** Lets the cameras go. */
    void stop() {
        wanted = false;
        hangUp();
        last = null;
        state = "off";
    }

    /** The switch went on: the earlier failures don't count any more. */
    void forgive() {
        fails = 0;
        nextTry = 0;
    }

    private void hangUp() {
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void session() {
        long t0 = SystemClock.elapsedRealtime();
        String why = null;
        try {
            state = "starting";
            String token = Long.toHexString(new java.security.SecureRandom().nextLong() | 1L << 62);
            launch(token);
            if (!wanted) return;   // out of D meanwhile: nobody comes, and it ends after 5 s
            Socket s = connect();
            try {
                s.getOutputStream().write(token.getBytes(StandardCharsets.US_ASCII));
                synchronized (this) {
                    sent = -1;
                    socket = s;
                }
                if (!wanted) return;
                state = "cameras on";
                NagService.event(app, "side camera: cameras on after " + (SystemClock.elapsedRealtime() - t0) + " ms");
                ask(input);
                read(new DataInputStream(s.getInputStream()));
            } finally {
                synchronized (this) {
                    socket = null;
                }
                s.close();
            }
            why = "the pictures ended";
        } catch (Throwable t) {
            why = t instanceof java.io.EOFException ? "the camera tool stopped"
                    : t instanceof AdbLocal.KeyNotTrustedException ? "the car hasn't allowed the app's debugging key"
                    : t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        } finally {
            last = null;
            if (wanted) {   // nobody asked for this
                long wait = SideCamPlan.retryAfter(++fails);
                nextTry = wait < 0 ? -1 : SystemClock.elapsedRealtime() + wait;
                String line = "side camera: stopped, " + why + toolSaid() + (wait < 0 ? "; no more tries this start" : "; again in " + wait / 1000 + " s");
                state = line;
                NagService.event(app, line);
            }
        }
    }

    /** Only a run this long clears earlier failures: one that keeps coming and dropping must still
     *  reach the end of its tries. */
    private static final long GOOD_MS = 60_000;

    /** Reads pictures until the line closes. */
    private void read(DataInputStream in) throws IOException {
        byte[] head = new byte[24], px = new byte[W * H * 2];
        Bitmap[] ring = new Bitmap[4];   // the dash may still be drawing the last one or two
        int k = 0;
        boolean any = false;
        long begun = SystemClock.elapsedRealtime();
        while (wanted) {
            try {
                in.readFully(head);
                ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
                int magic = h.getInt(), cam = h.getInt(), w = h.getInt(), ht = h.getInt();
                if (magic != MAGIC || w != W || ht != H) throw new IOException("a picture that isn't one");
                in.readFully(px);
                long now = SystemClock.elapsedRealtime();
                any = true;
                if (cam != input) continue;   // the last one of the other side
                if (ring[k] == null) ring[k] = Bitmap.createBitmap(W, H, Bitmap.Config.RGB_565);
                ring[k].copyPixelsFromBuffer(ByteBuffer.wrap(px));
                last = new Frame(ring[k], cam, now);
                k = (k + 1) % ring.length;
                frames++;
                if (askedAt >= 0 && lastAt < 0) {
                    firstMs = now - askedAt;
                    worstFirst = Math.max(worstFirst, firstMs);
                } else if (lastAt >= 0) {
                    worstGap = Math.max(worstGap, now - lastAt);
                }
                lastAt = now;
                onFrame.run();
            } finally {
                if (any && SystemClock.elapsedRealtime() - begun > GOOD_MS) fails = 0;
            }
        }
    }

    private Socket connect() throws IOException {
        IOException e = null;
        for (int i = 0; i < 30 && wanted; i++) {
            Socket s = new Socket();
            try {
                s.setReceiveBufferSize(W * H * 2);   // one picture, not a queue of old ones
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress("127.0.0.1", PORT), 500);
                return s;
            } catch (IOException x) {
                e = x;
                s.close();
                SystemClock.sleep(100);
            }
        }
        throw e == null ? new IOException("not wanted any more") : new IOException("the camera tool didn't answer");
    }

    private AdbLocal link() throws Exception {
        if (android.provider.Settings.Global.getInt(app.getContentResolver(), "adb_enabled", 1) == 0) {
            throw new IOException("debugging is off");
        }
        return AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7", 3000, false, 10_000, null);
    }

    /** Puts the tool on the car if it isn't there (or is an older one) and starts it. */
    private void launch(String token) throws Exception {
        byte[] tool = asset();
        String sum = sha256(tool);
        AdbLocal a = link();
        try {
            if (!a.shell("sha256sum " + PATH + " 2>/dev/null").startsWith(sum)) {
                for (String c : HelperScript.uploadBytes(tool, PATH, LOG)) a.shell(c);
                if (!a.shell("chmod 755 " + PATH + "; sha256sum " + PATH).startsWith(sum)) {
                    throw new IOException("couldn't put the camera tool on the car");
                }
            }
            a.shell(start(token));
        } finally {
            a.close();
        }
    }

    /** One still running from before gets 2 s to let go; then a new one, cut loose from this link. */
    static String start(String token) {
        return "i=0; while pidof nkcam >/dev/null && [ $i -lt 10 ]; do sleep 0.2; i=$((i+1)); done; "
                + "setsid nohup " + PATH + " serve " + PORT + " 1,3 " + W + " " + H + " " + token + " " + VIEW
                + " >" + LOG + " 2>&1 </dev/null & sleep 0.3";
    }

    /** The tool's own last words, for the event line. */
    private String toolSaid() {
        try {
            AdbLocal a = link();
            try {
                String s = a.shell("tail -n 4 " + LOG + " 2>/dev/null").trim().replaceAll("\\s*\\n\\s*", "; ");
                return s.isEmpty() ? "" : " (" + (s.length() > 240 ? s.substring(0, 240) : s) + ")";
            } finally {
                a.close();
            }
        } catch (Throwable t) {
            return "";
        }
    }

    private byte[] asset() throws IOException {
        try (InputStream in = app.getAssets().open(ASSET)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    private static String sha256(byte[] b) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte x : java.security.MessageDigest.getInstance("SHA-256").digest(b)) {
            s.append(String.format(java.util.Locale.US, "%02x", x));
        }
        return s.toString();
    }
}
