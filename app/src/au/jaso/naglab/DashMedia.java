package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Locale;

/**
 * Read-only Now Playing metadata & album art reader for Live on the dash (#114).
 *
 * Reads active media from three sources (preferring whichever is actively playing):
 *   1. Apple CarPlay (DiLink 5 ICarPlayAppManager via ts-platform-library PathClassLoader,
 *      with automatic INowPlayingListener re-registration across car power cycles).
 *   2. Android Auto (com.ts.androidauto.projectionservice/.AndroidAutoService).
 *   3. Android MediaSessionManager via NagListener (Spotify, YouTube Music, BT Audio, etc.).
 *
 * Never sends any write/control commands; read-only display for LiveDash.
 */
final class DashMedia {
    static final class Track {
        String title = "";
        String artist = "";
        boolean playing;
        boolean hasSession;
        float progress = -1f;
        Bitmap art;
    }

    private static final String AA_PKG = "com.ts.androidauto.projectionservice";
    private static final String AA_ACTION = "com.ts.androidauto.projectionservice.AndroidAutoService";
    private static final String AA_DESC = "com.ts.androidauto.projectionservice.IAndroidAutoService";
    private static final int TX_GET_MUSIC_STATUS = 21;
    private static final int TX_GET_SESSION_STATUS = 26;
    private static final int TX_GET_MEDIA_METADATA = 35;

    private static volatile IBinder aaBinder;
    private static boolean aaBound;

    private static volatile boolean cpInitAttempted;
    private static volatile Object cpManager;
    private static volatile Object cpNpProxy;
    private static volatile Method cpRegNpMethod;
    private static volatile Method cpUnregNpMethod;
    private static volatile Context cpAppCtx;
    private static volatile boolean cpConnected;
    private static volatile boolean cpPlaying;
    private static volatile String cpTitle = "";
    private static volatile String cpArtist = "";
    private static volatile Bitmap cpArt;
    private static volatile long cpDurationMs, cpElapsedMs;
    private static volatile int cpNpCount;
    private static volatile int cpLastStatus = -1;
    private static volatile int cpRegAttempts;
    private static volatile long cpLastRegMs;
    private static volatile long cpLastRebindMs;
    private static volatile String cpDiag = "not bound yet";

    private static final ServiceConnection aaConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aaBinder = service;
            Log.w(DmsClient.TAG, "dash-media: bound to AndroidAutoService");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            aaBinder = null;
        }
    };

    private DashMedia() {}

    static void bind(Context ctx) {
        Context app = ctx.getApplicationContext();
        if (!aaBound) {
            try {
                Intent i = new Intent(AA_ACTION);
                i.setPackage(AA_PKG);
                aaBound = app.bindService(i, aaConn, Context.BIND_AUTO_CREATE);
            } catch (Throwable ignored) {
            }
        }
        bindCarPlay(app);
    }

    static String carPlayDiag() {
        int st = -1;
        Object mgr = cpManager;
        if (mgr != null) {
            try {
                Object r = mgr.getClass().getMethod("getCarPlaySessionStatus").invoke(mgr);
                if (r instanceof Integer) st = (Integer) r;
            } catch (Throwable ignored) {
            }
        }
        return cpDiag + ", status=" + st + ", conn=" + cpConnected + ", play=" + cpPlaying
                + ", np=" + cpNpCount + ", reg=" + cpRegAttempts
                + ", art=" + (cpArt != null ? "yes" : "no");
    }

    private static void bindCarPlay(final Context app) {
        if (cpInitAttempted) return;
        cpInitAttempted = true;
        cpAppCtx = app;
        try {
            ClassLoader cl = app.getClassLoader();
            String loaderTag = "default";
            Class<?> spCls = null;
            try {
                spCls = cl.loadClass("com.ts.car.core.ServiceProvider");
            } catch (ClassNotFoundException ignored) {
                File f1 = new File("/system/framework/ts-platform-library.jar");
                File f2 = new File("/system/framework/ts-carplay-adapter.jar");
                if (f1.exists() && f2.exists()) {
                    cl = new dalvik.system.PathClassLoader(
                            f1.getAbsolutePath() + ":" + f2.getAbsolutePath(), app.getClassLoader());
                    spCls = cl.loadClass("com.ts.car.core.ServiceProvider");
                    loaderTag = "PathClassLoader";
                }
            }
            if (spCls == null) {
                cpDiag = "no ts-platform-library.jar";
                return;
            }
            Class<?> mgrCls = cl.loadClass("ts.car.service.carplay.ICarPlayAppManager");
            final Object mgr = spCls.getMethod("get", Class.class, Context.class).invoke(null, mgrCls, app);
            if (mgr == null) {
                cpDiag = "ServiceProvider.get=null (" + loaderTag + ")";
                return;
            }
            cpManager = mgr;
            Class<?> npCls = cl.loadClass("ts.car.service.carplay.INowPlayingListener");
            Object npProxy = Proxy.newProxyInstance(cl, new Class<?>[]{npCls}, (proxy, method, args) -> {
                String ml = method.getName().toLowerCase(Locale.ROOT);
                if ((ml.contains("nowplaying") || ml.contains("art") || ml.contains("cover")
                        || ml.contains("image") || ml.contains("media")) && args != null) {
                    for (Object arg : args) {
                        if (arg != null) onCarPlayNowPlaying(arg);
                    }
                }
                return null;
            });
            cpNpProxy = npProxy;
            cpRegNpMethod = mgrCls.getMethod("registerNowPlayingListener", npCls);
            try {
                cpUnregNpMethod = mgrCls.getMethod("unregisterNowPlayingListener", npCls);
            } catch (Throwable ignored) {
            }
            Class<?> connCls = cl.loadClass("ts.car.service.IServiceConnectionListener");
            Object connProxy = Proxy.newProxyInstance(cl, new Class<?>[]{connCls}, (proxy, method, args) -> {
                String mn = method.getName();
                if ("onServiceConnected".equals(mn)) {
                    reregisterCarPlay("onServiceConnected");
                } else if ("onServiceDisconnected".equals(mn)) {
                    cpConnected = false;
                    cpPlaying = false;
                    cpLastStatus = 0;
                }
                return null;
            });
            mgrCls.getMethod("registerConnectionListener", connCls).invoke(mgr, connProxy);
            reregisterCarPlay("bind");
            cpDiag = "bound (" + loaderTag + ")";
            Log.w(DmsClient.TAG, "dash-media: bound CarPlay ICarPlayAppManager via " + loaderTag);
        } catch (Throwable t) {
            cpDiag = "err: " + t.getClass().getSimpleName();
        }
    }

    private static void reregisterCarPlay(String why) {
        Object mgr = cpManager, proxy = cpNpProxy;
        Method reg = cpRegNpMethod;
        if (mgr == null || proxy == null || reg == null) return;
        cpLastRegMs = SystemClock.elapsedRealtime();
        cpRegAttempts++;
        try {
            Method unreg = cpUnregNpMethod;
            if (unreg != null) {
                try { unreg.invoke(mgr, proxy); } catch (Throwable ignored) {}
            }
            reg.invoke(mgr, proxy);
            Log.w(DmsClient.TAG, "dash-media: CarPlay NowPlayingListener registered (" + why + ", #" + cpRegAttempts + ")");
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "dash-media: CarPlay register failed (" + why + "): " + t.getMessage());
        }
    }

    private static void onCarPlayNowPlaying(Object info) {
        try {
            cpNpCount++;
            if (tryDecodeArt(info)) {
                cpConnected = true;
                return;
            }
            String title = reflectStr(info, "mMediaItemTitle");
            String artist = reflectStr(info, "mMediaItemArtist");
            int status = reflectInt(info, "mPlaybackStatus", -1);
            long dur = reflectLong(info, "mMediaItemPlaybackDurationMs", 0L);
            long el = reflectLong(info, "mPlaybackElapsedTimeMs", 0L);
            if (!title.isEmpty()) cpTitle = title;
            if (!artist.isEmpty() || !title.isEmpty()) cpArtist = artist;
            if (status >= 0) cpPlaying = (status == 1);
            if (dur > 0) cpDurationMs = dur;
            if (el >= 0) cpElapsedMs = el;
            cpConnected = true;
            for (Field f : info.getClass().getDeclaredFields()) {
                String fl = f.getName().toLowerCase(Locale.ROOT);
                Class<?> ft = f.getType();
                if (fl.contains("art") || fl.contains("cover") || ft == Bitmap.class || ft == byte[].class || ft == Uri.class) {
                    try {
                        f.setAccessible(true);
                        if (tryDecodeArt(f.get(info))) break;
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean tryDecodeArt(Object v) {
        if (v == null) return false;
        if (v instanceof Bitmap) {
            cpArt = (Bitmap) v;
            return true;
        }
        if (v instanceof byte[]) {
            byte[] b = (byte[]) v;
            if (b.length > 0) {
                Bitmap bmp = BitmapFactory.decodeByteArray(b, 0, b.length);
                if (bmp != null) {
                    cpArt = bmp;
                    return true;
                }
            }
            return false;
        }
        if (v instanceof Uri && cpAppCtx != null) {
            try (InputStream is = cpAppCtx.getContentResolver().openInputStream((Uri) v)) {
                if (is != null) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) {
                        cpArt = bmp;
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static boolean isCarPlayActive() {
        Object mgr = cpManager;
        if (mgr == null) return cpConnected;
        try {
            Object r = mgr.getClass().getMethod("getCarPlaySessionStatus").invoke(mgr);
            if (r instanceof Integer) {
                int st = (Integer) r;
                if (st > 0) {
                    long now = SystemClock.elapsedRealtime();
                    if (cpLastStatus == 0) {
                        cpRegAttempts = 0;
                        reregisterCarPlay("session-up");
                    } else if (cpNpCount == 0 && (now - cpLastRegMs) >= 10_000L) {
                        if (cpRegAttempts < 2) {
                            reregisterCarPlay("np0-retry");
                        } else if (cpAppCtx != null && (now - cpLastRebindMs) >= 30_000L) {
                            cpLastRebindMs = now;
                            cpRegAttempts = 0;
                            cpInitAttempted = false;
                            bindCarPlay(cpAppCtx);
                        }
                    }
                    cpLastStatus = st;
                    cpConnected = true;
                    return true;
                }
                if (st == 0) {
                    if (cpLastStatus > 0) {
                        cpTitle = "";
                        cpArtist = "";
                        cpArt = null;
                        cpNpCount = 0;
                        cpRegAttempts = 0;
                    }
                    cpLastStatus = 0;
                    cpConnected = false;
                    cpPlaying = false;
                    return false;
                }
            }
        } catch (Throwable ignored) {
        }
        return cpConnected;
    }

    /** Read the best currently active Now Playing track (CarPlay, Android Auto, or MediaSession). */
    static Track read(Context ctx) {
        Track cp = readCarPlay();
        if (cp != null && cp.playing && !cp.title.isEmpty()) return cp;

        Track session = readMediaSession(ctx);
        if (session != null && session.playing && !session.title.isEmpty()) return session;

        Track aa = readAndroidAuto();
        if (aa != null && aa.playing && !aa.title.isEmpty()) return aa;

        if (cp != null && !cp.title.isEmpty()) return cp;
        if (session != null && !session.title.isEmpty()) return session;
        if (aa != null && !aa.title.isEmpty()) return aa;
        return null;
    }

    private static Track readCarPlay() {
        if (!isCarPlayActive() || cpTitle.isEmpty()) return null;
        Track t = new Track();
        t.hasSession = true;
        t.title = cpTitle;
        t.artist = cpArtist;
        t.playing = cpPlaying;
        t.art = cpArt;
        if (cpDurationMs > 0) {
            t.progress = Math.max(0f, Math.min(1f, (float) cpElapsedMs / (float) cpDurationMs));
        }
        return t;
    }

    private static Track readAndroidAuto() {
        IBinder b = aaBinder;
        if (b == null) return null;
        try {
            int st = aaInt(b, TX_GET_SESSION_STATUS);
            if (st <= 0) return null;
            int mst = aaInt(b, TX_GET_MUSIC_STATUS);
            String[] meta = aaStrings(b, TX_GET_MEDIA_METADATA);
            if (meta == null || meta.length == 0 || meta[0] == null || meta[0].isEmpty()) return null;
            Track t = new Track();
            t.hasSession = true;
            t.title = meta[0];
            t.artist = meta.length > 1 && meta[1] != null ? meta[1] : "";
            t.playing = (mst == 1 || mst == 3);
            return t;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Track readMediaSession(Context ctx) {
        try {
            MediaSessionManager msm = ctx.getSystemService(MediaSessionManager.class);
            if (msm == null) return null;
            List<MediaController> list = msm.getActiveSessions(new ComponentName(ctx, NagListener.class));
            if (list == null || list.isEmpty()) return null;
            MediaController best = null;
            for (MediaController mc : list) {
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                    best = mc;
                    break;
                }
                if (best == null && mc.getMetadata() != null) best = mc;
            }
            if (best == null) return null;
            MediaMetadata mm = best.getMetadata();
            if (mm == null) return null;
            String title = mm.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (title == null || title.isEmpty()) return null;
            Track t = new Track();
            t.hasSession = true;
            t.title = title;
            String artist = mm.getString(MediaMetadata.METADATA_KEY_ARTIST);
            t.artist = artist == null ? "" : artist;
            PlaybackState ps = best.getPlaybackState();
            t.playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            long dur = mm.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (dur > 0 && ps != null && ps.getPosition() >= 0) {
                t.progress = Math.max(0f, Math.min(1f, (float) ps.getPosition() / (float) dur));
            }
            Bitmap bmp = mm.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bmp == null) bmp = mm.getBitmap(MediaMetadata.METADATA_KEY_ART);
            t.art = bmp;
            return t;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int aaInt(IBinder b, int code) {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(AA_DESC);
            if (b.transact(code, data, reply, 0)) {
                reply.readException();
                return reply.readInt();
            }
        } catch (Throwable ignored) {
        } finally {
            data.recycle();
            reply.recycle();
        }
        return -1;
    }

    private static String[] aaStrings(IBinder b, int code) {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(AA_DESC);
            if (b.transact(code, data, reply, 0)) {
                reply.readException();
                return reply.createStringArray();
            }
        } catch (Throwable ignored) {
        } finally {
            data.recycle();
            reply.recycle();
        }
        return null;
    }

    private static String reflectStr(Object o, String name) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object v = f.get(o);
            return v == null ? "" : String.valueOf(v).trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int reflectInt(Object o, String name, int def) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getInt(o);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static long reflectLong(Object o, String name, long def) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getLong(o);
        } catch (Throwable ignored) {
            return def;
        }
    }
}
