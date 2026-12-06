package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Truly silent background playback resume via Android's MediaBrowserService (issue #22).
 *
 * BYD force-stops third-party apps on ACC-off, which leaves them in Android's STOPPED state where
 * implicit MEDIA_BUTTON broadcasts are ignored. Binding an app's MediaBrowserService (the same
 * service Android Auto / CarPlay hosts bind to) wakes the app in the background with zero screen
 * flash and lets us send TransportControls.play() directly to its MediaSession.
 */
final class MediaWake {
    private static final String ACTION_MEDIA_BROWSER = "android.media.browse.MediaBrowserService";

    private MediaWake() {
    }

    /** Find the package's MediaBrowserService component, or null if it does not expose one. */
    static ComponentName findBrowserService(Context ctx, String pkg) {
        if (ctx == null || pkg == null || pkg.isEmpty()) return null;
        try {
            Intent q = new Intent(ACTION_MEDIA_BROWSER).setPackage(pkg);
            List<ResolveInfo> list = ctx.getPackageManager().queryIntentServices(q, PackageManager.MATCH_ALL);
            if (list == null || list.isEmpty()) return null;
            ResolveInfo ri = list.get(0);
            if (ri.serviceInfo == null) return null;
            return new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Try to resume playback silently in the background via MediaBrowserService.
     * Must be called off the main thread. Returns true if play() was dispatched.
     */
    static boolean trySilentPlay(final Context ctx, final String pkg, long timeoutMs) {
        final ComponentName comp = findBrowserService(ctx, pkg);
        if (comp == null) return false;
        final Context app = ctx.getApplicationContext();
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);
        final AtomicReference<MediaBrowser> ref = new AtomicReference<>();
        final Handler mainH = new Handler(Looper.getMainLooper());
        mainH.post(() -> {
            try {
                MediaBrowser.ConnectionCallback cb = new MediaBrowser.ConnectionCallback() {
                    @Override
                    public void onConnected() {
                        try {
                            MediaBrowser mb = ref.get();
                            if (mb != null) {
                                MediaSession.Token tok = mb.getSessionToken();
                                if (tok != null) {
                                    MediaController mc = new MediaController(app, tok);
                                    mc.getTransportControls().play();
                                    ok.set(true);
                                    Log.w(DmsClient.TAG, "open: silent play dispatched via MediaBrowserService (" + pkg + ")");
                                }
                            }
                        } catch (Throwable t) {
                            Log.w(DmsClient.TAG, "open: MediaBrowser play failed (" + pkg + "): " + t.getMessage());
                        } finally {
                            latch.countDown();
                        }
                    }

                    @Override
                    public void onConnectionFailed() {
                        latch.countDown();
                    }

                    @Override
                    public void onConnectionSuspended() {
                        latch.countDown();
                    }
                };
                MediaBrowser browser = new MediaBrowser(app, comp, cb, null);
                ref.set(browser);
                browser.connect();
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "open: MediaBrowser connect error (" + pkg + "): " + t.getMessage());
                latch.countDown();
            }
        });
        try {
            latch.await(Math.max(500L, timeoutMs), TimeUnit.MILLISECONDS);
            if (ok.get()) Thread.sleep(300L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            mainH.post(() -> {
                MediaBrowser mb = ref.getAndSet(null);
                if (mb != null) {
                    try {
                        mb.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        return ok.get();
    }
}
