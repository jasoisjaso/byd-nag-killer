package au.jaso.naglab;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.os.SystemClock;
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
 *
 * Second use, only with "Keep over phone maps" on: Android lets an accessibility service add a
 * window above the phone's map on the dash (LiveDash). Still no events and no screen content.
 */
public class NagAccess extends AccessibilityService {
    /** The service while Android has it connected, for LiveDash's window; null otherwise. */
    static volatile NagAccess self;
    /** Connected since (elapsedRealtime). */
    volatile long since;

    @Override
    public boolean onUnbind(Intent i) {
        gone();
        return super.onUnbind(i);
    }

    @Override
    public void onDestroy() {
        gone();
        super.onDestroy();
    }

    /** Dropped (unbind and destroy both come here, once counts). Whether we're still in Android's
     *  list says who did it: out = something rewrote the list, in = Android let go by itself. */
    private void gone() {
        if (self != this) return;
        self = null;
        if (!NagService.dashOverOn(this)) return;
        String list;
        try {
            list = NagService.hookListed(this) ? "still in Android's list" : "taken out of Android's list";
        } catch (Throwable t) {
            list = "can't read Android's list";
        }
        NagService.event(this, "live dash over phone maps: service dropped after "
                + (SystemClock.elapsedRealtime() - since) / 1000 + " s, " + list);
    }

    @Override
    protected void onServiceConnected() {
        since = SystemClock.elapsedRealtime();
        boolean already = self == this;
        self = this;
        if (!already && NagService.dashOverOn(this)) {
            NagService.event(this, "live dash over phone maps: service connected");
        }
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
