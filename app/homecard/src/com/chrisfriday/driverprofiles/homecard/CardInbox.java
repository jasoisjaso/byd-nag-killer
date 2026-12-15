package com.chrisfriday.driverprofiles.homecard;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** The card as Driver Profiles drew it (its own layout, pictures and tap actions): put it on every copy of the widget. */
public class CardInbox extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        RemoteViews views = i.getParcelableExtra("views");
        if (views == null) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        manager.updateAppWidget(new ComponentName(c, CardWidget.class), views);
    }
}
