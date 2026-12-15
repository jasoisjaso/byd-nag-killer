package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.CardSwitch;
import com.chrisfriday.driverprofiles.profiles.Lang;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Installs and removes the home screen card add-on from Settings, over the car's shell ({@link CarShell}, so wireless ADB must be on, and the first
 * time the car asks to allow this app). The add-on's APK is inside this one. Installing it makes the car's card strip add the card;
 * removing it takes the card away. An app of the same name that isn't ours is never touched.
 */
final class HomeCardAddon {
    private static final String TEMP = "/data/local/tmp/driverprofiles_homecard.apk";

    private static final Handler main = new Handler(Looper.getMainLooper());
    /** The switch in Settings: what it shows, and which screen is told when that changes. */
    static final CardSwitch shows = new CardSwitch(main::post);

    private HomeCardAddon() {}

    /** Add or remove the card, on a thread of its own, reporting to {@link #shows}. Does nothing while an earlier call is still working. */
    static void set(Context c, final boolean add) {
        if (!shows.begin(add)) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            String problem;
            try {
                problem = run(app, add);
            } catch (CarShell.Failure e) {
                Log.w(Cars.TAG, "home card add-on", e);
                if (e.why == CarShell.Why.DEBUGGING_OFF) problem = Lang.t("homecard.noadb");
                else if (e.why == CarShell.Why.NOT_ALLOWED) problem = Lang.t("homecard.untrusted");
                else problem = failed(add, e.reason());
            } catch (Exception e) {
                Log.w(Cars.TAG, "home card add-on", e);
                problem = failed(add, String.valueOf(e.getMessage()));
            }
            Log.i(Cars.TAG, "home card " + (add ? "add: " : "remove: ") + (problem == null ? "done" : problem));
            if (add && problem == null) HomeCard.refresh(app);
            shows.end(problem);
        }, "driverprofiles-homecard").start();
    }

    /** @return null when done, otherwise why not */
    private static String run(Context c, boolean add) throws Exception {
        CardSwitch.Card card = HomeCard.state(c);
        if (card == CardSwitch.Card.TAKEN) return Lang.t("homecard.taken");   // someone else's app: never replaced, never removed
        if (!add && card == CardSwitch.Card.NOT_INSTALLED) return null;
        try (CarShell.Session shell = Cars.shell(c).ask(() -> shows.say(Lang.t("helper.allow")))) {
            String said = add ? HomeCardScript.add(shell, asset(c, "homecard.apk"), TEMP) : HomeCardScript.remove(shell, HomeCard.ADDON);
            return said == null ? null : failed(add, said);
        }
    }

    private static String failed(boolean add, String detail) {
        return Lang.t(add ? "homecard.add.failed" : "homecard.remove.failed", Lang.detail(detail));
    }

    private static byte[] asset(Context c, String name) throws IOException {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }
}
