package com.chrisfriday.driverprofiles.homecard;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

/** The widget itself. When the system wants it drawn (just added, the car restarted, this app updated), ask Driver Profiles for the card. */
public class CardWidget extends AppWidgetProvider {
    static final String APP = "com.chrisfriday.driverprofiles";

    @Override public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        c.sendBroadcast(new Intent(APP + ".CARD_WANTED").setComponent(new ComponentName(APP, APP + ".HomeCardReceiver"))
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES));   // the car force-stops apps; this must still reach it
    }
}
