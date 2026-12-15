package com.chrisfriday.driverprofiles;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import com.chrisfriday.driverprofiles.profiles.Scheduler;

/**
 * A {@link Scheduler} on a thread of its own, for work that calls the car (binder) and so must stay off the main
 * thread. The clock is the monotonic one: it keeps counting while the head unit sleeps and never jumps.
 */
final class WorkerScheduler implements Scheduler {
    private final Handler handler;

    WorkerScheduler(String threadName) {
        HandlerThread t = new HandlerThread(threadName);
        t.setDaemon(true);
        t.start();
        handler = new Handler(t.getLooper());
    }

    @Override public long now() { return SystemClock.elapsedRealtime(); }

    @Override public void after(long delayMs, Runnable r) { handler.postDelayed(r, delayMs); }
}
