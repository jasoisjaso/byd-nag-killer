package au.jaso.naglab;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Starts NagService after head-unit boot and after an app update, if enabled. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Log.w(DmsClient.TAG, "boot receiver: " + i.getAction());
        // D63: no car report has ever shown a boot start. Write down that it came at all (the
        // listener or watchdog may have started the app first, and only the first start is logged).
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) {
            NagService.event(c.getApplicationContext(), "boot broadcast came, up "
                    + android.os.SystemClock.elapsedRealtime() / 60_000 + " min since screen boot");
            D50fKeep.carStarted();
        }
        if (NagService.shouldRun(c)) {
            c.startForegroundService(new Intent(c, NagService.class).putExtra("why", "boot receiver: " + i.getAction()));
            // After an update, a watchdog that is already running keeps running the OLD script
            // (the app only set it up again when it had stopped pinging). Hand it the new one:
            // HelperScript.ensure leaves it alone when the script is the same, restarts it when
            // it isn't. Automatic = never shows the debugging dialog. (D63: exp12's watchdog fix
            // could never reach a car whose watchdog was already up.)
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) {
                HelperSetup.start(c.getApplicationContext(), false, new HelperSetup.Progress() {
                    @Override
                    public void step(String text) {
                    }

                    @Override
                    public void done(boolean ok, String text) {
                        NagService.event(c.getApplicationContext(), "helper after update: " + (ok ? "ok" : "failed") + ", " + text + HelperSetup.why());
                    }
                });
            }
        }
    }
}
