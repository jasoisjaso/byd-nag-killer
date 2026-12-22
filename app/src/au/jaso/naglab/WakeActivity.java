package au.jaso.naglab;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * An invisible screen the shell watchdog opens when the car won't start the app any other way
 * (D63, Sealion 5): BYD's quickboot force-stops the app at car off ("stop au.jaso.naglab due to
 * quickboot", report FDMBYZ) and after that both `am start-foreground-service` and the HelperPing
 * broadcast fail, while the owner opening the app always works. Opening this screen is a launch
 * like a tap, so it should lift the stopped state too. It starts NagService (only when the owner
 * has something kept off) and closes before anything is drawn (Theme.NoDisplay).
 */
public final class WakeActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            if (NagService.shouldRun(this)) {
                startForegroundService(new Intent(this, NagService.class).putExtra("why", "watchdog wake screen"));
            }
        } catch (RuntimeException e) {
            Log.w(DmsClient.TAG, "wake screen: couldn't start NagService: " + e);
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
