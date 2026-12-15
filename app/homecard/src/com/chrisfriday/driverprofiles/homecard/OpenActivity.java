package com.chrisfriday.driverprofiles.homecard;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Opened from a list of apps, if anywhere: go to Driver Profiles. */
public class OpenActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent app = getPackageManager().getLaunchIntentForPackage(CardWidget.APP);
        if (app != null) startActivity(app);
        finish();
    }
}
