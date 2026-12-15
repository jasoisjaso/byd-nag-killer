package com.chrisfriday.driverprofiles;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The home screen card add-on asks for the card. Anyone may ask: the answer goes only to the add-on, and only if it carries this app's signature. */
public class HomeCardReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        HomeCard.send(c);
    }
}
