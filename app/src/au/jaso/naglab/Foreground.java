package au.jaso.naglab;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Process;

/**
 * Which app is on the car's main screen, for the mini window's "Home screen only" (#53).
 *
 * Read from Android's own app-use events (the ones Settings > Screen time is built on): each
 * time an app comes to the front it's an event, so a look costs one small query, no polling of
 * the car and no shell. It needs the usage-access grant (appops GET_USAGE_STATS), which the app
 * gives itself once through the car's debugging connection (NagService.grantUsage), the same way
 * it gets "display over other apps". Without it: null, and the mini window just shows as before.
 *
 * Not thread-safe: one caller (the service's mini loop).
 */
final class Foreground {
    private static final long FIRST_LOOK_MS = 30 * 60_000L;
    private final Context c;
    private final UsageStatsManager usage;
    private long lookedTo = -1;
    private String front;
    private String home;

    Foreground(Context c) {
        this.c = c.getApplicationContext();
        usage = this.c.getSystemService(UsageStatsManager.class);
    }

    /** Usage access granted? */
    boolean allowed() {
        try {
            AppOpsManager ops = c.getSystemService(AppOpsManager.class);
            return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                    == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The car's home screen app (com.android.launcher3 on the Sealion 7), null if none. */
    String home() {
        if (home == null) {
            try {
                ResolveInfo r = c.getPackageManager().resolveActivity(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
                if (r != null && r.activityInfo != null) home = r.activityInfo.packageName;
            } catch (Throwable ignored) {
            }
        }
        return home;
    }

    /** The app that last came to the front, null when that can't be known (no access yet, or
     *  nothing has come to the front since the screen started). */
    String front(long nowWall) {
        if (usage == null || !allowed()) return null;
        // a little overlap: an event can land a moment after its own time stamp
        long from = lookedTo < 0 ? nowWall - FIRST_LOOK_MS : lookedTo - 3_000;
        try {
            UsageEvents ev = usage.queryEvents(from, nowWall + 1);
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev != null && ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) front = e.getPackageName();
            }
            lookedTo = nowWall + 1;
        } catch (Throwable t) {
            return null;
        }
        return front;
    }
}
