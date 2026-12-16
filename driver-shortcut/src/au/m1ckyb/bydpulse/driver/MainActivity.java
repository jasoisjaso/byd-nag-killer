package au.m1ckyb.bydpulse.driver;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Tiny permanent dock shortcut ("Who's Driving?") that stays pinned on BYD's home screen dock
 * even when BYD Pulse is updated or uninstalled/reinstalled. Tapping it pops up BYD Pulse's
 * floating "Who's driving?" driver-switch overlay directly.
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName("au.m1ckyb.bydpulse", "au.jaso.naglab.DriverCardActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(this, "BYD Pulse is not installed or needs update", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
