package au.jaso.naglab;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Boot hook for the Sealion 5, not an accessibility feature (D63, EGT3XC). After a full head-unit
 * reboot that car never started the app: no boot broadcast, and the notification listener
 * (NagListener) not bound for 20+ minutes, so the nags stayed on until the owner opened Nag Killer.
 * Android binds every enabled accessibility service at boot, which starts our process; we only
 * use that moment to start NagService (which then restarts the shell watchdog over local ADB).
 *
 * Asks for no events, reads no screen content, does nothing else. The watchdog puts it in
 * Android's list (marker naglab_a11y.want, written by the helper setup on the Sealion 5 only) and
 * back again after BYD's force-stop at car off, which takes it out.
 */
public class NagAccess extends AccessibilityService {
    @Override
    protected void onServiceConnected() {
        Log.w(DmsClient.TAG, "accessibility hook connected (system revive)");
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.eventTypes = 0;   // nothing: we never want a single event
            setServiceInfo(info);
        }
        if (NagService.shouldRun(this)) {
            try {
                startForegroundService(new Intent(this, NagService.class).putExtra("why", "accessibility hook"));
            } catch (RuntimeException e) {
                Log.w(DmsClient.TAG, "accessibility hook: could not start NagService: " + e);
            }
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
