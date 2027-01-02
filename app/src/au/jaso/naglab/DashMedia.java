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
import java.util.Map;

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
        /** The song's length, -1 when the source doesn't give it (the running time on the dash). */
        long lengthMs = -1;
        Bitmap art;
        boolean isRadio;
    }

    private static final String AA_PKG = "com.ts.androidauto.projectionservice";
    private static final String AA_CLS = AA_PKG + ".AndroidAutoService";
    private static final String AA_DESC = "com.ts.androidauto.sdk.aidl.IAndroidAutoService";
    private static final String AA_STUB = "Lcom/ts/androidauto/sdk/aidl/IAndroidAutoService$Stub;";
    /** The car's own numbers for a link that is up and for music playing (AndroidAutoConst). */
    private static final int AA_LINK_UP = 4, AA_PLAYING = 1;
    /** The whole song with its cover comes over each time: not at every look. */
    private static final long AA_EVERY_MS = 2_000L;

    private static volatile IBinder aaBinder;
    private static boolean aaTried;
    /** Command numbers read from that app itself, null until they are. */
    private static volatile Map<String, Integer> aaCodes;
    private static Track aaTrack;
    private static long aaReadAt = -AA_EVERY_MS;
    private static int aaArtKey;
    private static Bitmap aaArt;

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
    /** Rebinds with CarPlay up and no song yet: each adds listeners in BYD's library, and CarPlay
     *  can be on for hours with no music. Counted from nothing when CarPlay goes. */
    private static final int CP_REBINDS = 5, CP_UP = 2;
    private static volatile int cpRebinds;
    /** elapsedRealtime of cpElapsedMs, to move the bar on between the phone's updates. */
    private static volatile long cpElapsedAt;
    private static volatile String cpDiag = "not bound yet";

    private static BydRadioWidgetBridge bydRadioBridge;
    private static volatile boolean bydHasInfo;
    private static volatile String bydTitle = "";
    private static volatile String bydArtist = "";
    private static volatile Bitmap bydArt;
    private static volatile boolean bydIsRadio;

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
        if (!aaTried) {
            aaTried = true;
            new Thread(() -> {   // reading the numbers out of the app's file takes a moment
                try {
                    Map<String, Integer> m = Codes.inPackage(app, AA_PKG, AA_STUB);
                    if (!m.containsKey("getAndroidAutoSessionStatus") || !m.containsKey("getMusicStatus")
                            || !m.containsKey("getMediaMetadata")) return;
                    aaCodes = m;
                    app.bindService(new Intent().setClassName(AA_PKG, AA_CLS), aaConn, Context.BIND_AUTO_CREATE);
                } catch (Throwable t) {
                    Log.w(DmsClient.TAG, "dash-media: no Android Auto service: " + t.getClass().getSimpleName());
                }
            }, "naglab-dash-media").start();
        }
        bindCarPlay(app);
        if (bydRadioBridge == null) {
            bydRadioBridge = new BydRadioWidgetBridge(app);
        }
        bydRadioBridge.start();
    }

    /** For the car report: what each source says, never the song. */
    static String report() {
        IBinder b = aaBinder;
        Map<String, Integer> codes = aaCodes;
        return "CarPlay " + carPlayDiag() + "; Android Auto " + (codes == null ? "no command numbers"
                : b == null ? "not bound" : "link " + aaInt(b, codes.get("getAndroidAutoSessionStatus")) + ", music "
                + aaInt(b, codes.get("getMusicStatus")) + ", song " + (aaTrack != null ? "yes" : "no"));
    }

    private static String carPlayDiag() {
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
                return own(proxy, method.getName(), args);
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
                    cpTitle = "";   // not the last song when it's back
                    cpArtist = "";
                    cpArt = null;
                    cpNpCount = 0;
                }
                return own(proxy, mn, args);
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
            unregisterCarPlay();
            reg.invoke(mgr, proxy);
            Log.w(DmsClient.TAG, "dash-media: CarPlay NowPlayingListener registered (" + why + ", #" + cpRegAttempts + ")");
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "dash-media: CarPlay register failed (" + why + "): " + t.getMessage());
        }
    }

    /** What every object answers: a null from equals or hashCode would throw inside BYD's library. */
    private static Object own(Object proxy, String method, Object[] args) {
        switch (method) {
            case "equals": return args != null && args.length == 1 && proxy == args[0];
            case "hashCode": return System.identityHashCode(proxy);
            case "toString": return "naglab listener";
            default: return null;
        }
    }

    private static void unregisterCarPlay() {
        Object mgr = cpManager, proxy = cpNpProxy;
        Method unreg = cpUnregNpMethod;
        if (mgr == null || proxy == null || unreg == null) return;
        try {
            unreg.invoke(mgr, proxy);
        } catch (Throwable ignored) {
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
            if (!title.isEmpty() && !title.equals(cpTitle)) cpDurationMs = 0;   // not the last song's length
            if (!title.isEmpty()) cpTitle = title;
            if (!artist.isEmpty() || !title.isEmpty()) cpArtist = artist;
            if (status >= 0) cpPlaying = (status == 1);
            if (dur > 0) cpDurationMs = dur;
            if (el >= 0) {
                cpElapsedMs = el;
                cpElapsedAt = SystemClock.elapsedRealtime();
            }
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
                    // BYD's library only takes a listener once CarPlay is really up, not while it connects
                    if (cpLastStatus == 0 || st == CP_UP && cpLastStatus != CP_UP) {
                        cpRebinds = 0;
                        cpRegAttempts = 0;
                        reregisterCarPlay("session-up");
                    } else if (cpNpCount == 0 && (now - cpLastRegMs) >= 10_000L) {
                        if (cpRegAttempts < 2) {
                            reregisterCarPlay("np0-retry");
                        } else if (cpAppCtx != null && cpRebinds < CP_REBINDS && (now - cpLastRebindMs) >= 30_000L) {
                            cpLastRebindMs = now;
                            cpRebinds++;
                            unregisterCarPlay();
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
                        cpRebinds = 0;
                        cpDurationMs = 0;
                        cpElapsedMs = 0;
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

    /** Read the best currently active Now Playing track (CarPlay, Android Auto, MediaSession, or BYD Radio). */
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
        return readBydRadio(aa);
    }

    /** True when a bitmap is empty/transparent or a flat solid placeholder (e.g. BYD Radio's blank black card). */
    static boolean isBlankOrSolidArt(Bitmap b) {
        if (b == null || b.isRecycled()) return true;
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return true;
        int steps = 8;
        int total = 0, transparent = 0, refR = -1, refG = -1, refB = -1, sameAsRef = 0;
        for (int yi = 0; yi < steps; yi++) {
            int y = (h - 1) * yi / (steps - 1);
            for (int xi = 0; xi < steps; xi++) {
                int x = (w - 1) * xi / (steps - 1);
                int p = b.getPixel(x, y);
                int a = (p >>> 24) & 0xFF;
                total++;
                if (a < 24) {
                    transparent++;
                    continue;
                }
                int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, bl = p & 0xFF;
                if (refR < 0) {
                    refR = r; refG = g; refB = bl;
                    sameAsRef++;
                } else if (Math.abs(r - refR) <= 12 && Math.abs(g - refG) <= 12 && Math.abs(bl - refB) <= 12) {
                    sameAsRef++;
                }
            }
        }
        int opaque = total - transparent;
        return opaque <= 2 || sameAsRef * 100 >= opaque * 95;
    }

    /** Receives live FM/AM/DAB station or Local Music updates from BydRadioWidgetBridge. */
    static void onBydWidgetUpdate(String title, String artist, Bitmap art) {
        if (title == null) title = "";
        if (artist == null) artist = "";
        if (title.isEmpty() && artist.isEmpty()) return;
        bydHasInfo = true;
        if (!title.isEmpty()) bydTitle = title;
        if (!artist.isEmpty()) bydArtist = artist;
        else if (bydArtist.isEmpty()) bydArtist = "Radio";
        String up = (title + " " + artist).toUpperCase(Locale.US);
        boolean isRadio = up.contains("FM") || up.contains("AM") || up.contains("DAB")
                || up.contains("MHZ") || up.contains("KHZ") || up.contains("RADIO");
        bydIsRadio = isRadio;
        if (art != null && !isBlankOrSolidArt(art)) {
            bydArt = art;
        } else if (isRadio) {
            bydArt = null;
        }
    }

    private static Track readBydRadio(Track aaInfo) {
        if (!bydHasInfo || bydTitle.isEmpty()) return null;
        // BYD's MusicWidgetProvider can mirror Android Auto's song title while AA is active.
        if (aaInfo != null && aaInfo.title != null && !aaInfo.title.isEmpty()
                && !"Android Auto".equalsIgnoreCase(aaInfo.title)
                && aaInfo.title.equalsIgnoreCase(bydTitle)) {
            return null;
        }
        Track t = new Track();
        t.hasSession = true;
        t.playing = true;
        t.title = bydTitle;
        t.artist = bydArtist;
        t.art = bydArt;
        t.isRadio = bydIsRadio;
        return t;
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
            long at = cpElapsedMs + (cpPlaying ? SystemClock.elapsedRealtime() - cpElapsedAt : 0);
            t.progress = Math.max(0f, Math.min(1f, (float) at / (float) cpDurationMs));
            t.lengthMs = cpDurationMs;
        }
        return t;
    }

    /** Laid out as the car's app writes it (its MediaMetadata); the way @m1ckyb's BYDPulse reads it. */
    private static Track readAndroidAuto() {
        IBinder b = aaBinder;
        Map<String, Integer> codes = aaCodes;
        if (b == null || codes == null) return null;
        long now = SystemClock.elapsedRealtime();
        if (now - aaReadAt < AA_EVERY_MS) return aaTrack;
        aaReadAt = now;
        aaTrack = null;
        if (aaInt(b, codes.get("getAndroidAutoSessionStatus")) != AA_LINK_UP) return null;
        int music = aaInt(b, codes.get("getMusicStatus"));
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(AA_DESC);
            if (!b.transact(codes.get("getMediaMetadata"), data, reply, 0)) return null;
            reply.readException();
            if (reply.readInt() == 0) return null;
            Track t = new Track();
            t.title = text(reply.readString());
            reply.readString();   // album
            t.artist = text(reply.readString());
            reply.readString();   // where the cover is: a file only that app may read
            int seconds = reply.readInt();
            if (reply.readInt() > 0) t.art = aaCover(reply.createByteArray());
            if (t.title.isEmpty()) return null;
            t.hasSession = true;
            t.playing = music == AA_PLAYING;
            Integer progress = codes.get("getMediaProgress");
            int at = progress == null || seconds <= 0 ? -1 : aaInt(b, progress);
            if (at >= 0) {
                t.progress = Math.min(1f, at / (float) seconds);
                t.lengthMs = seconds * 1000L;
            }
            aaTrack = t;
            return t;
        } catch (Throwable ignored) {
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }

    /** Unpacked once per cover. */
    private static Bitmap aaCover(byte[] b) {
        if (b == null || b.length == 0) return null;
        int key = java.util.Arrays.hashCode(b);
        if (aaArt == null || key != aaArtKey) {
            aaArt = BitmapFactory.decodeByteArray(b, 0, b.length);
            aaArtKey = key;
        }
        return aaArt;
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
                t.lengthMs = dur;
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
