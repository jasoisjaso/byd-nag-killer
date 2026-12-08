package au.jaso.naglab;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Starts the shell watchdog from inside the car, no Mac needed: connect to the car's own
 * adbd on 127.0.0.1:5555 (Wireless ADB must be on), upload the bundled watchdog script to
 * /data/local/tmp (or shared storage where the car refuses that, see HelperScript.WORK_DIRS)
 * and start it with setsid. Idempotent: if the same script is already running
 * it is left alone. Interactive (button): first time the car asks "Allow USB debugging?" for
 * this app's key, and an owner's naglab_watchdog.disabled marker is overridden. Automatic
 * (service): never offers the key (no dialog while driving) and honours the marker.
 */
final class HelperSetup {
    interface Progress {
        void step(String text);

        void done(boolean ok, String text);
    }

    private static final String TAG = DmsClient.TAG;
    private static volatile boolean busy;
    /** Why the last helper setup failed at the upload, for the car report. Gone once it works. */
    static final String KEY_LAST_ERROR = "helper_last_error";

    private static void saveError(Context ctx, String err) {
        android.content.SharedPreferences.Editor e = ctx.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit();
        if (err == null) e.remove(KEY_LAST_ERROR);
        else e.putString(KEY_LAST_ERROR, err.length() > 600 ? err.substring(0, 600) : err);
        e.apply();
    }

    /** The folder the shell may write (HelperScript.WORK_DIRS). If none, the exception says why
     *  for each one, for the car report. */
    static String workDir(AdbLocal adb) throws Exception {
        String dir = adb.shell(HelperScript.workDir(HelperScript.WORK_DIRS)).trim();
        if (dir.startsWith("/")) return dir;
        StringBuilder why = new StringBuilder("the car won't let debugging write a file in any folder");
        for (String d : HelperScript.WORK_DIRS) why.append('\n').append(d).append(": ").append(adb.shell(HelperScript.diagnose(d)).trim());
        throw new Exception(why.toString());
    }

    static boolean isBusy() {
        return busy;
    }

    /** Runs on its own thread. Returns false if a setup is already in progress. */
    static boolean start(final Context ctx, final boolean interactive, final Progress p) {
        synchronized (HelperSetup.class) {
            if (busy) return false;
            busy = true;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    run0(ctx.getApplicationContext(), interactive, p);
                } finally {
                    busy = false;
                }
            }
        }, "naglab-helper").start();
        return true;
    }

    private static void run0(Context ctx, boolean interactive, final Progress p) {
        AdbLocal adb = null;
        try {
            p.step("Connecting to the car's debugging...");
            AdbLocal.Key key = loadKey(ctx);
            adb = AdbLocal.connect("127.0.0.1", 5555, key, "naglab@sealion7", 3000,
                    interactive, interactive ? 90_000 : 30_000, new AdbLocal.AuthPrompt() {
                        @Override
                        public void onWaitingForUser() {
                            p.step("The car is asking \"Allow USB debugging?\"\n"
                                    + "Tick \"Always allow\" and tap Allow.");
                        }
                    });
            p.step("Connected. Installing the background helper...");
            Log.w(TAG, "grants: " + adb.shell(HelperScript.grants(ctx.getPackageName())).trim());

            final String dir;
            try {
                dir = workDir(adb);
            } catch (Exception e) {
                saveError(ctx, e.getMessage());
                throw e;
            }
            Log.w(TAG, "helper folder: " + dir);
            final String NEW = dir + "/naglab_watchdog.sh.new";
            String script = readAsset(ctx, "naglab_watchdog.sh");
            byte[] bytes = script.getBytes(StandardCharsets.UTF_8);
            StringBuilder said = new StringBuilder();
            for (String cmd : HelperScript.upload(script, NEW)) {
                // keep what the shell says: on one Shark 6 firmware nothing got written (#22)
                String o = adb.shell(cmd).trim();   // the shell's stderr comes back too
                if (!o.isEmpty() && said.length() < 400) said.append(o).append('\n');
            }
            String size = adb.shell("wc -c < " + NEW + " 2>&1").trim();
            if (!size.equals(String.valueOf(bytes.length))) {
                String why = adb.shell(HelperScript.diagnose(dir)).trim();
                String err = "upload: " + (said.length() > 0 ? said.toString().trim() : "no output")
                        + " / size " + size + " vs " + bytes.length + "\n" + why;
                saveError(ctx, err);
                throw new Exception(err);
            }
            saveError(ctx, null);

            String out = adb.shell(HelperScript.ensure(dir, interactive)).trim();
            Log.w(TAG, "helper setup: " + out);
            if (out.contains("NAGLAB_ALREADY_RUNNING")) {
                p.done(true, "Background helper was already running.");
            } else if (out.contains("NAGLAB_STARTED")) {
                p.done(true, "Background helper started. You can turn debugging off again.");
            } else if (out.contains("NAGLAB_DISABLED")) {
                p.done(false, "The background helper was switched off on purpose. "
                        + "Tap Start to bring it back.");
            } else {
                p.done(false, "The helper didn't start. Tap Start to try again.");
            }
        } catch (java.net.ConnectException e) {
            p.done(false, "Debugging is off. Turn it on the way you did to install, then tap Start again.");
        } catch (AdbLocal.KeyNotTrustedException e) {
            p.done(false, "The car hasn't allowed this app yet. With debugging on, "
                    + "tap Start, then tap Allow when the car asks.");
        } catch (Throwable t) {
            Log.w(TAG, "helper setup failed", t);
            p.done(false, "Couldn't start the helper. Tap Start to try again.");
        } finally {
            if (adb != null) adb.close();
        }
    }

    static AdbLocal.Key loadKey(Context ctx) throws Exception {
        File priv = new File(ctx.getFilesDir(), "adbkey");
        File pub = new File(ctx.getFilesDir(), "adbkey.x509");
        if (priv.isFile() && pub.isFile()) {
            try {
                return AdbLocal.Key.load(Files.readAllBytes(priv.toPath()),
                        Files.readAllBytes(pub.toPath()));
            } catch (Exception e) {
                Log.w(TAG, "stored adb key unreadable, making a new one", e);
            }
        }
        AdbLocal.Key k = AdbLocal.Key.generate();
        write(priv, k.privateBytes());
        write(pub, k.publicBytes());
        return k;
    }

    private static void write(File f, byte[] b) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(b);
        }
    }

    private static String readAsset(Context ctx, String name) throws Exception {
        try (InputStream in = ctx.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
