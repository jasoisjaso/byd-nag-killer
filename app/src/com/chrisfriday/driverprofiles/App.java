package com.chrisfriday.driverprofiles;

import android.app.Application;
import android.util.Log;

/**
 * Runs whenever the app's process starts, whatever started it (the boot receiver, the revive hook, the
 * service, a fake-car event, the launcher). Start-up detection is set up here so it is listening before
 * any screen exists (spec 8.2).
 */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        LangLoader.init(this);
        try {
            Cars.startup(this);
            Theme.refresh(this);
            Cars.startRecording(this);
            HomeCard.refresh(this);   // also after the car force-stopped the app, which cancels the card's taps
            BtWatcher.start(this);
        } catch (RuntimeException e) {
            Log.w(Cars.TAG, "start-up detection couldn't start: " + e);
        }
    }
}
