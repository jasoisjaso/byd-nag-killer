package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Watched;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Starts the shell watchdog from inside the car, no Mac needed, over the car's shell ({@link CarShell}; wireless ADB must be on): the steps are
 * {@link HelperScript}'s. Idempotent: if the same script is already running it is left alone. Interactive (button): the first time the car asks "Allow
 * USB debugging?" for this app's key, and an owner's driverprofiles_watchdog.disabled marker is overridden. Automatic (service): never offers the key
 * (no dialog while driving) and honours the marker.
 */
final class HelperSetup {
    interface Progress {
        void step(String text);

        void done(boolean ok, String text);
    }

    private static final String TAG = DmsClient.TAG;
    /** How long an automatic attempt waits for the car to let the app in. */
    private static final int QUIET_MS = 30_000;
    private static volatile boolean busy;
    /** What the latest set-up the owner asked for (or the app tried for them on its screen) said last. */
    private static volatile String words;
    /** The screen showing the helper's line watches this. */
    static final Watched status = new Watched(new Handler(Looper.getMainLooper())::post);

    static boolean isBusy() {
        return busy;
    }

    static String words() {
        return words;
    }

    /** Drop what was said (the app's screen is closing). */
    static void forget() {
        if (!busy) words = null;
    }

    /**
     * Runs on its own thread. An interactive one's progress is kept in {@link #words} and told to {@link #status}; any set-up tells it when it ends.
     * Returns false, and does nothing, if one is already in progress.
     * @param also told the progress as well, or null
     */
    static boolean start(final Context ctx, final boolean interactive, final Progress also) {
        synchronized (HelperSetup.class) {
            if (busy) return false;
            busy = true;
            if (interactive) words = null;
        }
        final Progress p = new Progress() {
            @Override public void step(String text) {
                if (interactive) { words = text; status.changed(); }
                if (also != null) also.step(text);
            }

            @Override public void done(boolean ok, String text) {
                if (interactive) words = text;
                if (also != null) also.done(ok, text);
            }
        };
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    run0(ctx.getApplicationContext(), interactive, p);
                } finally {
                    busy = false;
                    status.changed();   // after busy is off, so the screen draws it as over
                }
            }
        }, "driverprofiles-helper").start();
        return true;
    }

    private static void run0(Context ctx, boolean interactive, final Progress p) {
        try {
            p.step(Lang.t("helper.connecting"));
            CarShell shell = Cars.shell(ctx);
            try (CarShell.Session s = interactive ? shell.ask(() -> p.step(Lang.t("helper.allow"))) : shell.quiet(QUIET_MS)) {
                p.step(Lang.t("helper.installing"));
                HelperScript.Outcome o = HelperScript.install(s, ctx.getPackageName(), asset(ctx, "driverprofiles_watchdog.sh"), interactive, m -> Log.w(TAG, m));
                switch (o) {
                    case RUNNING: p.done(true, Lang.t("helper.running")); break;
                    case STARTED: p.done(true, Lang.t("helper.started")); break;
                    case DISABLED: p.done(false, Lang.t("helper.disabled")); break;
                    default: p.done(false, Lang.t("helper.failed"));
                }
            }
        } catch (CarShell.Failure e) {
            if (e.why == CarShell.Why.DEBUGGING_OFF) p.done(false, Lang.t("helper.debugoff"));
            else if (e.why == CarShell.Why.NOT_ALLOWED) p.done(false, Lang.t("helper.untrusted"));
            else {
                Log.w(TAG, "helper setup failed", e);
                p.done(false, Lang.t("helper.error"));
            }
        } catch (Throwable t) {
            Log.w(TAG, "helper setup failed", t);
            p.done(false, Lang.t("helper.error"));
        }
    }

    private static byte[] asset(Context ctx, String name) throws IOException {
        try (InputStream in = ctx.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }
}
