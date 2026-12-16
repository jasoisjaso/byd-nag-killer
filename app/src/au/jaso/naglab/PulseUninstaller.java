package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.TextView;

/**
 * Clean one-tap "Backup & Uninstall BYD Pulse" flow (ideal before dealer servicing):
 *   1. Saves a local JSON backup of settings, driver profiles, dock & trips.
 *   2. Releases default Home launcher, stops and deletes the background helper watchdog over local ADB,
 *      and revokes notification-listener auto-revive.
 *   3. Uninstalls BYD Pulse via detached `pm uninstall` over local ADB, falling back to Android's
 *      standard ACTION_DELETE prompt if Wireless ADB is off.
 */
final class PulseUninstaller {
    private static final String TAG = DmsClient.TAG;

    private PulseUninstaller() {
    }

    static void show(final MainActivity a) {
        new Sheet(a, "Backup & Uninstall " + BrandConfig.APP_NAME)
                .text("Cleanly removes " + BrandConfig.APP_NAME + " and its background helper from the car:")
                .steps(
                        "Save a local JSON backup of settings, driver profiles, dock & trips.",
                        "Stop and delete the background helper watchdog via local ADB and release default Home.",
                        "Uninstall " + BrandConfig.APP_NAME + " (" + a.getPackageName() + ") from the head unit."
                )
                .note("Tip: Turn Wireless ADB on first so the background helper is removed immediately and uninstall runs automatically.")
                .button("Cancel", false, null)
                .button("Backup & Uninstall", true, () -> runFlow(a))
                .show();
    }

    private static void runFlow(final MainActivity a) {
        final Sheet progress = new Sheet(a, "Uninstalling " + BrandConfig.APP_NAME);
        final TextView status = a.text("Step 1/3: Backing up settings, profiles & trips...", 18, MainActivity.TEXT, false);
        status.setLineSpacing(a.dp(4), 1f);
        progress.view(status);
        progress.button("Close", false, null);
        progress.show();

        new Thread(() -> {
            final PulseBackup.Summary res = PulseBackup.backup(a);
            a.runOnUiThread(() -> {
                if (res.ok) {
                    status.setText("Step 1/3: " + res.message + "\n\nStep 2/3: Removing background helper...");
                    removeHelperAndUninstall(a, progress, status);
                } else {
                    progress.dismiss();
                    new Sheet(a, "Backup Warning")
                            .text("Local backup did not complete:\n" + res.message)
                            .note("Continue uninstalling anyway, or cancel to check storage permissions first?")
                            .button("Cancel", false, null)
                            .button("Uninstall Anyway", true, () -> {
                                final Sheet p2 = new Sheet(a, "Uninstalling " + BrandConfig.APP_NAME);
                                final TextView st2 = a.text("Step 2/3: Removing background helper...", 18, MainActivity.TEXT, false);
                                st2.setLineSpacing(a.dp(4), 1f);
                                p2.view(st2);
                                p2.button("Close", false, null);
                                p2.show();
                                removeHelperAndUninstall(a, p2, st2);
                            })
                            .show();
                }
            });
        }, "bydpulse-uninstall-backup").start();
    }

    private static void removeHelperAndUninstall(final MainActivity a, final Sheet progress, final TextView status) {
        final Context app = a.getApplicationContext();
        final String pkg = app.getPackageName();

        new Thread(() -> {
            // 1. Disable launcher home lock and ADB rescue so nothing fights the uninstall
            try {
                LauncherStore.setKeepDefaultHome(app, false);
                AdbRescue.setEnabled(app, false);
                app.getPackageManager().clearPackagePreferredActivities(pkg);
            } catch (Throwable t) {
                Log.w(TAG, "uninstall prep warning: " + t);
            }

            // 2. Connect to local ADB to kill & delete the helper watchdog and run detached pm uninstall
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
                adbRemovedHelper = out.contains("PULSE_HELPER_REMOVED");

                a.runOnUiThread(() -> status.setText(
                        "Step 2/3: Background helper removed.\n\nStep 3/3: Uninstalling " + BrandConfig.APP_NAME + "..."));

                // Stop foreground service cleanly right before pm uninstall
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

            // 3. Fallback when Wireless ADB is off: stop service & launch standard Android uninstall prompt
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
                            + "\n\nYou can uninstall " + BrandConfig.APP_NAME + " from Android Settings -> Apps.");
                }
            });
        }, "pulse-uninstall").start();
    }
}
