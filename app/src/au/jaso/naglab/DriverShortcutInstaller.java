package au.jaso.naglab;

import android.content.Context;
import android.util.Log;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Installs the bundled standalone "Who's Driving?" dock shortcut APK (au.m1ckyb.bydpulse.driver)
 * directly from BYD Pulse's assets via local ADB (127.0.0.1:5555). Because it is a separate
 * package, installing it does not kill BYD Pulse and it stays pinned on BYD's home screen dock
 * across BYD Pulse updates and reinstalls.
 */
final class DriverShortcutInstaller {
    static final String PKG = "au.m1ckyb.bydpulse.driver";
    private static final String ASSET = "bydpulse-driver.apk";
    private static final String TAG = DmsClient.TAG;

    private DriverShortcutInstaller() {
    }

    static boolean isInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static void install(final MainActivity a, final Runnable onDone) {
        final Sheet progress = new Sheet(a, "Who's Driving? Dock Shortcut");
        final TextView status = a.text("Extracting bundled shortcut APK...", 18, MainActivity.TEXT, false);
        status.setLineSpacing(a.dp(4), 1f);
        progress.view(status);
        progress.button("Close", false, null);
        progress.show();

        final Context app = a.getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                byte[] apk = readAsset(app, ASSET);
                a.runOnUiThread(() -> status.setText("Connecting to local ADB (127.0.0.1:5555)..."));
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, true, 90_000, () -> a.runOnUiThread(() ->
                                status.setText("The car is asking \"Allow USB debugging?\"\nTick \"Always allow\" and tap Allow.")));

                String dir = HelperSetup.workDir(adb);
                String apkPath = dir + "/bydpulse_driver.apk";
                String logPath = dir + "/bydpulse_driver.log";

                // Fast path: write to external files dir and copy via shell; fallback to ADB base64 stream
                String copied = "";
                File ext = app.getExternalFilesDir(null);
                if (ext != null) {
                    File tmp = new File(ext, ASSET);
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write(apk);
                    }
                    copied = adb.shell("cp " + HelperScript.quote(tmp.getAbsolutePath()) + " "
                            + apkPath + " 2>/dev/null && wc -c < " + apkPath).trim();
                    tmp.delete();
                }
                if (!copied.equals(String.valueOf(apk.length))) {
                    a.runOnUiThread(() -> status.setText("Uploading shortcut APK via local ADB..."));
                    String last = "";
                    for (String cmd : HelperScript.uploadBytes(apk, apkPath, logPath)) {
                        last = adb.shell(cmd).trim();
                    }
                    copied = last;
                }
                if (!copied.equals(String.valueOf(apk.length))) {
                    throw new Exception("upload failed (" + copied + " vs " + apk.length + ")");
                }

                a.runOnUiThread(() -> status.setText("Installing \"Who's Driving?\" shortcut..."));
                String res = adb.shell("cat " + apkPath + " | pm install -r -S " + apk.length
                        + " 2>&1; rm -f " + apkPath + " " + logPath).trim();
                Log.w(TAG, "driver-shortcut install: " + res);
                if (res.contains("Success")) {
                    a.runOnUiThread(() -> {
                        status.setText("Installed! You can now pin \"Who's Driving?\" to your BYD home screen dock.\n\nIt will stay on your dock even when BYD Pulse is updated or reinstalled.");
                        if (onDone != null) onDone.run();
                    });
                } else {
                    final String err = res.isEmpty() ? "no output from pm install" : res;
                    a.runOnUiThread(() -> status.setText("Install failed:\n" + err));
                }
            } catch (java.net.ConnectException e) {
                a.runOnUiThread(() -> status.setText("Wireless ADB is off.\n\nTurn Wireless ADB on briefly (or tap \"Enable both ADB modes\" below), then tap Install again."));
            } catch (AdbLocal.KeyNotTrustedException e) {
                a.runOnUiThread(() -> status.setText("The car hasn't allowed this app's ADB key yet.\n\nTap Install again and tap Allow when prompted."));
            } catch (Throwable t) {
                Log.w(TAG, "driver-shortcut install failed", t);
                a.runOnUiThread(() -> status.setText("Install failed: " + t.getMessage()));
            } finally {
                if (adb != null) adb.close();
            }
        }, "pulse-driver-shortcut-install").start();
    }

    private static byte[] readAsset(Context c, String name) throws Exception {
        try (InputStream in = c.getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
