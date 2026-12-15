package com.chrisfriday.driverprofiles;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.IOException;

/**
 * A driver tapped on the home screen card: load them, as a tap on their card in the app does (the seat and mirrors move only under the loader's
 * own rules), and show "Loaded / Undo". A receiver, not a screen: a screen coming to the front would make the car hide its cards.
 */
public class HomeCardTap extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String id = i.getData() == null ? null : i.getData().getSchemeSpecificPart();
        try {
            Log.i(Cars.TAG, "home card: load " + id);
            ProfileService.sync(c);
            com.chrisfriday.driverprofiles.profiles.ProfileLoader.Result r = Cars.loadProfile(c, id, true);
            if (r == null) HomeCard.refresh(c);   // an old card naming a driver who is gone
            else Bubbles.show(c, r);
        } catch (IOException e) {
            Log.w(Cars.TAG, "home card load: " + e);
        }
    }
}
