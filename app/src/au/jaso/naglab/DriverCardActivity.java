package au.jaso.naglab;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * Transparent no-UI trampoline launched by the standalone "Who's Driving?" dock shortcut app.
 * Pops up the floating "Who's driving?" driver-switch overlay directly over the current screen
 * without opening the full BYD Pulse settings UI. Never switches drivers by itself (the human
 * still taps Driver 1 / Driver 2 in the overlay).
 */
public class DriverCardActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Lang.apply(this);
        if (Drivers.two(this) && QuickButton.allowed(this)) {
            NagService.showDriverCard(this);
        } else {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("open_drivers", true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        }
        finish();
    }
}
