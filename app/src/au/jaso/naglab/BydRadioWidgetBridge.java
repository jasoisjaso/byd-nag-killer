package au.jaso.naglab;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Headless read-only AppWidgetHost bridge for BYD's native MusicWidgetProvider
 * (com.byd.localmusic/com.byd.music.utils.mediahelper.MusicWidgetProvider).
 *
 * On DiLink 5, BydLocalMedia keeps FM/AM/DAB radio state in-process and only publishes
 * live station name, frequency, and artwork via AppWidgetManager.updateAppWidget().
 * This bridge binds MusicWidgetProvider once (temporarily granting BIND_APPWIDGET via
 * local ADB with offerKey=false and revoking it immediately after binding), listens
 * invisibly, and forwards live text + non-blank artwork into DashMedia (#114).
 */
final class BydRadioWidgetBridge {
    private static final int HOST_ID = 0x42594452; // "BYDR"
    private static final String KEY_WIDGET_ID = "byd_radio_widget_id";
    private static final ComponentName PROVIDER = new ComponentName(
            "com.byd.localmusic",
            "com.byd.music.utils.mediahelper.MusicWidgetProvider");

    private final Context appCtx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AppWidgetHost host;
    private AppWidgetHostView hostView;
    private ViewGroup hiddenContainer;
    private volatile boolean started;
    private volatile boolean binding;
    private String lastLogged = "";

    BydRadioWidgetBridge(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    void start() {
        if (started) return;
        started = true;
        main.post(() -> {
            if (!started) return;
            try {
                hiddenContainer = new FrameLayout(appCtx);
                host = new AppWidgetHost(appCtx, HOST_ID) {
                    @Override
                    protected AppWidgetHostView onCreateView(Context context, int appWidgetId,
                                                             AppWidgetProviderInfo appWidget) {
                        return new SpyHostView(context);
                    }
                };
                host.startListening();
                ensureBoundAsync();
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "dash-media: BydWidget host startListening failed: " + t.getMessage());
                started = false;
            }
        });
    }

    void stop() {
        started = false;
        main.post(() -> {
            if (hostView != null && hiddenContainer != null) {
                try {
                    hiddenContainer.removeView(hostView);
                } catch (Throwable ignored) {
                }
            }
            hostView = null;
            hiddenContainer = null;
            if (host != null) {
                try {
                    host.stopListening();
                } catch (Throwable ignored) {
                }
                host = null;
            }
        });
    }

    private void ensureBoundAsync() {
        if (binding) return;
        binding = true;
        new Thread(() -> {
            try {
                AppWidgetManager awm = AppWidgetManager.getInstance(appCtx);
                if (awm == null) return;
                SharedPreferences prefs = appCtx.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
                int id = prefs.getInt(KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
                AppWidgetProviderInfo info = id != AppWidgetManager.INVALID_APPWIDGET_ID
                        ? awm.getAppWidgetInfo(id) : null;

                if (info == null || !PROVIDER.equals(info.provider)) {
                    if (id != AppWidgetManager.INVALID_APPWIDGET_ID && host != null) {
                        try {
                            host.deleteAppWidgetId(id);
                        } catch (Throwable ignored) {
                        }
                    }
                    if (host == null) return;
                    id = host.allocateAppWidgetId();
                    boolean bound = tryBind(awm, id);
                    if (!bound) {
                        grantBindViaAdb(true);
                        bound = tryBind(awm, id);
                        grantBindViaAdb(false);
                    }
                    if (!bound) {
                        Log.w(DmsClient.TAG, "dash-media: BydWidget bindAppWidgetIdIfAllowed failed");
                        try {
                            host.deleteAppWidgetId(id);
                        } catch (Throwable ignored) {
                        }
                        return;
                    }
                    prefs.edit().putInt(KEY_WIDGET_ID, id).apply();
                    info = awm.getAppWidgetInfo(id);
                    Log.w(DmsClient.TAG, "dash-media: BydWidget bound MusicWidgetProvider id=" + id);
                }

                final int finalId = id;
                final AppWidgetProviderInfo finalInfo = info;
                if (finalInfo != null) {
                    main.post(() -> attachHostView(finalId, finalInfo));
                }
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "dash-media: BydWidget bind error: " + t.getMessage());
            } finally {
                binding = false;
            }
        }, "naglab-byd-radio-bind").start();
    }

    private boolean tryBind(AppWidgetManager awm, int id) {
        try {
            return awm.bindAppWidgetIdIfAllowed(id, PROVIDER);
        } catch (Throwable t) {
            return false;
        }
    }

    private void grantBindViaAdb(boolean grant) {
        AdbLocal adb = null;
        try {
            String pkg = appCtx.getPackageName();
            String cmd = "appwidget " + (grant ? "grantbind" : "revokebind")
                    + " --package " + pkg + " --user 0";
            adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(appCtx),
                    "naglab@sealion7", 3000, false, 0, () -> { });
            adb.shell(cmd);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "dash-media: BydWidget ADB " + (grant ? "grantbind" : "revokebind")
                    + " failed: " + t.getMessage());
        } finally {
            if (adb != null) {
                try {
                    adb.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void attachHostView(int id, AppWidgetProviderInfo info) {
        if (!started || host == null || hiddenContainer == null) return;
        try {
            if (hostView != null) {
                hiddenContainer.removeView(hostView);
            }
            hostView = host.createView(appCtx, id, info);
            hostView.setAppWidget(id, info);
            hiddenContainer.addView(hostView, new ViewGroup.LayoutParams(1, 1));
            extractFromView(hostView);
            // Ask MusicWidgetProvider to push its current FM/DAB/Media state immediately
            Intent upd = new Intent("com.byd.music.appwidgetprovider.music.update");
            upd.setComponent(PROVIDER);
            appCtx.sendBroadcast(upd);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "dash-media: BydWidget attachHostView failed: " + t.getMessage());
        }
    }

    private void extractFromView(View root) {
        if (root == null) return;
        List<String> texts = new ArrayList<>();
        Bitmap[] bestArt = {null};
        walk(root, texts, bestArt);
        String[] pair = pickWidgetText(texts);
        String title = pair[0];
        String artist = pair[1];
        if (!title.isEmpty() || !artist.isEmpty()) {
            String sig = title + "|" + artist;
            if (!sig.equals(lastLogged)) {
                lastLogged = sig;
                Log.w(DmsClient.TAG, "dash-media: BydWidget title='" + title + "' artist='" + artist + "'");
            }
            DashMedia.onBydWidgetUpdate(title, artist, bestArt[0]);
        }
    }

    /** Picks [title, artist] from MusicWidgetProvider's TextViews, ignoring empty/placeholder strings. */
    static String[] pickWidgetText(List<String> texts) {
        String title = "";
        String artist = "";
        if (texts == null) return new String[]{title, artist};
        for (String raw : texts) {
            if (raw == null) continue;
            String s = raw.trim();
            if (s.isEmpty() || s.equals("--") || s.equals("—")) continue;
            if (title.isEmpty()) title = s;
            else if (artist.isEmpty() && !s.equalsIgnoreCase(title)) {
                artist = s;
                break;
            }
        }
        return new String[]{title, artist};
    }

    private void walk(View v, List<String> texts, Bitmap[] bestArt) {
        if (v == null) return;
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) {
                String s = cs.toString().trim();
                if (!s.isEmpty()) texts.add(s);
            }
        } else if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            if (d instanceof BitmapDrawable) {
                Bitmap b = ((BitmapDrawable) d).getBitmap();
                if (b != null && !b.isRecycled() && b.getWidth() >= 64 && b.getHeight() >= 64) {
                    if (bestArt[0] == null || b.getWidth() * b.getHeight() > bestArt[0].getWidth() * bestArt[0].getHeight()) {
                        bestArt[0] = b;
                    }
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                walk(vg.getChildAt(i), texts, bestArt);
            }
        }
    }

    private final class SpyHostView extends AppWidgetHostView {
        SpyHostView(Context context) {
            super(context);
        }

        @Override
        public void updateAppWidget(RemoteViews remoteViews) {
            super.updateAppWidget(remoteViews);
            extractFromView(this);
        }
    }
}
