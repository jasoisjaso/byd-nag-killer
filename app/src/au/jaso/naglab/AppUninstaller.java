package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.TextView;

/**
 * Clean one-tap "Backup & Uninstall" flow (ideal before dealer servicing):
 *   1. Saves a local JSON backup of settings (both drivers), trips, and battery test state.
 *   2. Stops and deletes the background helper watchdog over local ADB and revokes
 *      notification-listener auto-revive.
 *   3. Uninstalls the app via detached `pm uninstall` over local ADB, falling back to Android's
 *      standard ACTION_DELETE prompt if Wireless ADB is off.
 */
final class AppUninstaller {
    private static final String TAG = DmsClient.TAG;

    private AppUninstaller() {
    }

    static void show(final MainActivity a) {
        new Sheet(a, "Backup & Uninstall Nag Killer")
                .text("Cleanly removes Nag Killer and its background helper from the car:")
                .steps(
                        "Save a local JSON backup of all settings (both drivers), trips, and battery test state.",
                        "Stop and delete the background helper watchdog via local ADB.",
                        "Uninstall Nag Killer (" + a.getPackageName() + ") from the head unit."
                )
                .note("Tip: Turn Wireless ADB on first so the background helper is removed immediately and uninstall runs automatically.")
                .button("Cancel", false, null)
                .button("Backup & Uninstall", true, () -> runFlow(a))
                .show();
    }

    private static void runFlow(final MainActivity a) {
        final Sheet progress = new Sheet(a, "Uninstalling Nag Killer");
        final TextView status = a.text("Step 1/3: Saving local backup...", 18, MainActivity.TEXT, false);
        status.setLineSpacing(a.dp(4), 1f);
        progress.view(status);
        progress.button("Close", false, null);
        progress.show();

        LocalBackup.Summary res = LocalBackup.backup(a);
        if (res.ok) {
            status.setText("Step 1/3: " + res.message + "\n\nStep 2/3: Removing background helper...");
            removeHelperAndUninstall(a, progress, status);
        } else {
            progress.dismiss();
            new Sheet(a, "Backup Warning")
                    .text("Local backup failed:\n" + res.message)
                    .note("Continue uninstalling anyway, or cancel first?")
                    .button("Cancel", false, null)
                    .button("Uninstall Anyway", true, () -> {
                        final Sheet p2 = new Sheet(a, "Uninstalling Nag Killer");
                        final TextView st2 = a.text("Step 2/3: Removing background helper...", 18, MainActivity.TEXT, false);
                        st2.setLineSpacing(a.dp(4), 1f);
                        p2.view(st2);
                        p2.button("Close", false, null);
                        p2.show();
                        removeHelperAndUninstall(a, p2, st2);
                    })
                    .show();
        }
    }

    private static void removeHelperAndUninstall(final MainActivity a, final Sheet progress, final TextView status) {
        final Context app = a.getApplicationContext();
        final String pkg = app.getPackageName();

        new Thread(() -> {
            boolean adbRemovedHelper = false;
            boolean adbTriggeredUninstall = false;
            String adbNote = "";
            AdbLocal adb = null;
            try {
                AdbLocal.Key key = HelperSetup.loadKey(app);
                adb = AdbLocal.connect("127.0.0.1", 5555, key, "naglab@sealion7", 3000,
                        true, 30_000, () -> a.runOnUiThread(() ->
                                status.setText("The car is asking \"Allow USB debugging?\"\nTap Allow to remove the helper and uninstall.")));
                String out = adb.shell(HelperScript.removeHelper(pkg)).trim();
                Log.w(TAG, "uninstall helper cleanup: " + out);
                adbRemovedHelper = out.contains("NAGLAB_HELPER_REMOVED");

                a.runOnUiThread(() -> status.setText(
                        "Step 2/3: Background helper removed.\n\nStep 3/3: Uninstalling Nag Killer..."));

                try {
                    app.stopService(new Intent(app, NagService.class));
                } catch (Throwable ignored) {
                }

                adb.shell(HelperScript.detachedUninstall(pkg));
                adbTriggeredUninstall = true;
            } catch (Throwable t) {
                Log.w(TAG, "uninstall local ADB unavailable: " + t);
                adbNote = "Local ADB was off — background helper will stop on next head-unit reboot.";
            } finally {
                if (adb != null) adb.close();
            }

            if (adbTriggeredUninstall) {
                return;
            }

            try {
                app.stopService(new Intent(app, NagService.class));
            } catch (Throwable ignored) {
            }
            final String finalNote = adbNote;
            final boolean helperOk = adbRemovedHelper;
            a.runOnUiThread(() -> {
                status.setText((helperOk ? "Background helper removed.\n\n" : finalNote + "\n\n")
                        + "Opening Android uninstall confirmation...");
                try {
                    Intent del = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
                    del.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    a.startActivity(del);
                    progress.dismiss();
                } catch (Throwable t) {
                    status.setText("Could not open system uninstaller: " + t.getMessage()
                            + "\n\nYou can uninstall Nag Killer from Android Settings -> Apps.");
                }
            });
        }, "naglab-uninstall").start();
    }
}
