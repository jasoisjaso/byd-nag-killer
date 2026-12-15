package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * carplay-log.txt, in the app's files folder on the shared storage: where adb can read it from the release build, as the car report is, and where it
 * survives the Wi-Fi dropping while CarPlay moves. The check panel and a profile load both write to it. Phones only ever as numbers: no name, no address.
 */
final class CarPlayLog {
    private CarPlayLog() {}

    static synchronized void write(Context c, String line) {
        File f = new File(c.getApplicationContext().getExternalFilesDir(null), "carplay-log.txt");
        try (FileWriter w = new FileWriter(f, f.length() < 200_000)) {   // starts over rather than growing for ever
            w.write(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + line + "\n");
        } catch (IOException e) {
            Log.w(Cars.TAG, "carplay log: " + e);
        }
    }
}
