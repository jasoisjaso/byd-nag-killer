package au.jaso.naglab;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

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

    /** Why the last run failed, in plain English for the event log and car report (never
     *  translated: the words on screen are). null = it worked, or none has finished yet. */
    static volatile String lastWhy;

    /** " (why: ...)" for an event line, or "" when the last run worked. */
    static String why() {
        String w = lastWhy;
        return w == null ? "" : " (why: " + w + ")";
    }

    /** ", debugging setting 1": Settings.Global adb_enabled as the car has it now. */
    private static String adbSetting(Context c) {
        try {
            String v = android.provider.Settings.Global.getString(c.getContentResolver(), "adb_enabled");
            return ", debugging setting " + (v == null ? "not set" : "0".equals(v) ? "0 (off)" : v);
        } catch (Throwable t) {
            return ", debugging setting unreadable";
        }
    }

    /** D65: the car was asked and hasn't allowed this app's debugging key. The helper can be
     *  running all the same (the installer starts it with the computer's key), and then nothing
     *  used to offer ours: updates did, but Open at start and the rest failed without a word. */
    static volatile boolean keyRefused;
    /** The last run found nothing on the debugging port. */
    static volatile boolean portClosed;
    private static volatile boolean checking;

    /** Looks, on its own thread, whether the car has allowed the key; no box on the car's screen.
     *  then runs on that thread when it's known. Debugging off or no answer = not known, and an
     *  unknown never reads as refused. */
    static void checkKey(Context ctx, final Runnable then) {
        final Context c = ctx.getApplicationContext();
        if (busy || checking) return;
        if (android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.ADB_ENABLED, 0) != 1) {
            keyRefused = false;
            return;
        }
        checking = true;
        new Thread(() -> {
            try {
                Boolean t = AdbLocal.trusts("127.0.0.1", 5555, loadKey(c), "naglab@sealion7", 3000);
                if (busy) return;   // the owner tapped meanwhile: that run says how it ended
                keyRefused = Boolean.FALSE.equals(t);
                portClosed = false;
                then.run();
            } catch (Throwable t) {
                Log.w(TAG, "key check failed: " + t);
            } finally {
                checking = false;
            }
        }, "naglab-key").start();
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
        lastWhy = null;
        portClosed = false;
        try {
            p.step(Words.t("svc_connecting"));
            AdbLocal.Key key = loadKey(ctx);
            adb = AdbLocal.connect("127.0.0.1", 5555, key, "naglab@sealion7", 3000,
                    interactive, interactive ? 90_000 : 30_000, new AdbLocal.AuthPrompt() {
                        @Override
                        public void onWaitingForUser() {
                            p.step(Words.t("svc_allow_prompt"));
                        }
                    });
            keyRefused = false;
            p.step(Words.t("svc_helper_installing"));
            Log.w(TAG, "grants: " + adb.shell(HelperScript.grants(ctx.getPackageName())).trim());

            final String dir;
            try {
                dir = workDir(adb);
            } catch (Exception e) {
                saveError(ctx, e.getMessage());
                throw e;
            }
            Log.w(TAG, "helper folder: " + dir);
            // Sealion 5 only (D63): ask the watchdog to keep the boot hook (NagAccess) on.
            // Everywhere else the marker is removed, so the watchdog never touches the list.
            adb.shell(HelperScript.a11yWant(dir, D50fTest.here()));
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
            lastWhy = out.contains("NAGLAB_ALREADY_RUNNING") || out.contains("NAGLAB_STARTED") ? null
                    : "the shell answered: " + (out.length() > 200 ? out.substring(out.length() - 200) : out);
            if (out.contains("NAGLAB_ALREADY_RUNNING")) {
                p.done(true, Words.t("svc_helper_already"));
            } else if (out.contains("NAGLAB_STARTED")) {
                p.done(true, Words.t("svc_helper_started"));
            } else if (out.contains("NAGLAB_DISABLED")) {
                p.done(false, Words.t("svc_helper_disabled"));
            } else {
                p.done(false, Words.t("svc_helper_not_started"));
            }
        } catch (java.net.ConnectException e) {
            portClosed = true;
            lastWhy = "nothing answers on the debugging port (127.0.0.1:5555)" + adbSetting(ctx);   // no getMessage: it names a new local port each try
            p.done(false, Words.t("svc_helper_debug_off"));
        } catch (AdbLocal.KeyNotTrustedException e) {
            keyRefused = true;
            lastWhy = "the car didn't accept the app's debugging key" + adbSetting(ctx);
            p.done(false, Words.t("svc_helper_not_allowed"));
        } catch (Throwable t) {
            Log.w(TAG, "helper setup failed", t);
            String m = String.valueOf(t);
            lastWhy = (m.length() > 200 ? m.substring(0, 200) : m) + adbSetting(ctx);
            p.done(false, Words.t("svc_helper_failed"));
        } finally {
            if (adb != null) adb.close();
        }
    }

    /** #103: lifts BYD's block on the car's own mobile data for this app, where there is one
     *  (HelperScript.dataBlock). Off the main thread; null when the helper's debugging
     *  connection isn't there. */
    static String liftDataBlock(Context app) {
        // The car's debugging off: nothing to ask through (and no use timing out on 5555).
        if (android.provider.Settings.Global.getInt(app.getContentResolver(), android.provider.Settings.Global.ADB_ENABLED, 0) != 1) {
            return "debugging off";
        }
        AdbLocal adb = null;
        try {
            adb = AdbLocal.connect("127.0.0.1", 5555, loadKey(app), "naglab@sealion7", 3000, false, 10_000, null);
            return adb.shell(HelperScript.dataBlock(android.os.Process.myUid())).trim();
        } catch (Throwable t) {
            Log.w(TAG, "mobile data check failed: " + t.getMessage());
            return null;
        } finally {
            if (adb != null) adb.close();
        }
    }

    /** Location access (HelperScript.locationGrants) through the car's own debugging. Blocks:
     *  not on the UI thread. True when the app has it. */
    static boolean grantLocation(Context app) {
        AdbLocal adb = null;
        try {
            // offerKey=false: no "Allow USB debugging?"; without the helper's key this fails
            adb = AdbLocal.connect("127.0.0.1", 5555, loadKey(app), "naglab@sealion7", 3000, false, 10_000, null);
            adb.shell(HelperScript.locationGrants(app.getPackageName()));
        } catch (Throwable t) {
            Log.w(TAG, "location grant failed: " + t.getMessage());
        } finally {
            if (adb != null) adb.close();
        }
        return SavedWifi.allowed(app);
    }

    static AdbLocal.Key loadKey(Context ctx) throws Exception {
        File priv = new File(ctx.getFilesDir(), "adbkey");
        File pub = new File(ctx.getFilesDir(), "adbkey.x509");
        if (priv.isFile() && pub.isFile()) {
            try {
                return AdbLocal.Key.load(readFile(priv), readFile(pub));
            } catch (Exception e) {
                Log.w(TAG, "stored adb key unreadable, making a new one", e);
            }
        }
        AdbLocal.Key k = AdbLocal.Key.generate();
        write(priv, k.privateBytes());
        write(pub, k.publicBytes());
        return k;
    }

    /** The whole file. Not Files.readAllBytes: on Android that one fails when the thread has been
     *  interrupted, and the D50F keep thread is, each time the screen comes on. Its notes then read
     *  as empty (9DCTFK, YT638A), and a debugging key that fails to load is replaced by a new one. */
    static byte[] readFile(File f) throws java.io.IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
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
