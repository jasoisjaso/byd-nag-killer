package au.jaso.naglab;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Starts NagService after head-unit boot and after an app update, if enabled. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String action = i == null ? "UNKNOWN" : String.valueOf(i.getAction());
        Log.w(DmsClient.TAG, "boot receiver: " + action);
        AdbRescue.onBoot(c, action);
        LauncherStore.onBoot(c);
        if (NagService.shouldRun(c)) {
            c.startForegroundService(new Intent(c, NagService.class).putExtra("why", "boot receiver: " + i.getAction()));
        }
    }
}
