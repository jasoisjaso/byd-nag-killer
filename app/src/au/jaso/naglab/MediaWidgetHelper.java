package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.util.List;

/**
 * Reads active media sessions (Spotify, YouTube Music, Apple Music, Radio, etc.) AND
 * binds directly to BYD DiLink 5's AndroidAutoService (IAndroidAutoService) to show live
 * Android Auto song title, artist, album art, and native Play/Pause/Prev/Next controls.
 */
final class MediaWidgetHelper {
    private static final String AA_PKG = "com.ts.androidauto.projectionservice";
    private static final String AA_ACTION = "com.ts.androidauto.action.AndroidAutoService";
    private static final String AA_DESC = "com.ts.androidauto.sdk.aidl.IAndroidAutoService";
    private static final int TX_GET_MUSIC_STATUS = 21;
    private static final int TX_PLAY = 22;
    private static final int TX_PAUSE = 23;
    private static final int TX_NEXT = 24;
    private static final int TX_PREVIOUS = 25;
    private static final int TX_GET_SESSION_STATUS = 26;
    private static final int TX_GET_MEDIA_METADATA = 35;

    private static volatile IBinder aaBinder;
    private static boolean aaBound;
    private static String lastArtSong;
    private static Bitmap lastArtBmp;
    private static int lastAaStatusLogged = -999;

    private static final ServiceConnection aaConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aaBinder = service;
            Log.w(DmsClient.TAG, "media: bound to BYD AndroidAutoService");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            aaBinder = null;
        }
    };

    static void bind(Context ctx) {
        if (aaBound) return;
        try {
            Intent i = new Intent(AA_ACTION);
            i.setPackage(AA_PKG);
            aaBound = ctx.getApplicationContext().bindService(i, aaConn, Context.BIND_AUTO_CREATE);
            Log.w(DmsClient.TAG, "media: bindService AndroidAutoService -> " + aaBound);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: bindService AndroidAutoService failed: " + t.getMessage());
        }
    }

    static void unbind(Context ctx) {
        if (!aaBound) return;
        try {
            ctx.getApplicationContext().unbindService(aaConn);
        } catch (Throwable ignored) {
        }
        aaBound = false;
        aaBinder = null;
    }

    private static int aaCallInt(int code) {
        IBinder b = aaBinder;
        if (b == null) return -1;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(AA_DESC);
            if (!b.transact(code, d, r, 0)) return -1;
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static boolean aaCallVoid(int code) {
        IBinder b = aaBinder;
        if (b == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(AA_DESC);
            if (!b.transact(code, d, r, 0)) return false;
            r.readException();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static TrackInfo readAndroidAuto() {
        IBinder b = aaBinder;
        if (b == null) return null;
        int session = aaCallInt(TX_GET_SESSION_STATUS);
        int musicStatus = aaCallInt(TX_GET_MUSIC_STATUS);
        if (musicStatus != lastAaStatusLogged) {
            lastAaStatusLogged = musicStatus;
            Log.w(DmsClient.TAG, "media: AA session=" + session + " musicStatus=" + musicStatus);
        }
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(AA_DESC);
            if (!b.transact(TX_GET_MEDIA_METADATA, d, r, 0)) return null;
            r.readException();
            if (r.readInt() == 0) {
                return session > 0 ? new TrackInfo(true, true, musicStatus == 1 || musicStatus == 3,
                        "Android Auto", "Connected", "Android Auto", null) : null;
            }
            String song = str(r.readString());
            String album = str(r.readString());
            String artist = str(r.readString());
            String artPath = str(r.readString());
            r.readInt(); // durationSeconds
            int artLen = r.readInt();
            Bitmap art = null;
            String key = song + "|" + artist + "|" + artLen;
            if (artLen > 0 && artLen < 4 * 1024 * 1024) {
                byte[] bytes = new byte[artLen];
                r.readByteArray(bytes);
                if (key.equals(lastArtSong) && lastArtBmp != null) {
                    art = lastArtBmp;
                } else {
                    art = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    lastArtSong = key;
                    lastArtBmp = art;
                }
            } else if (!artPath.isEmpty()) {
                if (key.equals(lastArtSong) && lastArtBmp != null) {
                    art = lastArtBmp;
                } else {
                    art = BitmapFactory.decodeFile(artPath);
                    lastArtSong = key;
                    lastArtBmp = art;
                }
            }
            if (song.isEmpty() && artist.isEmpty() && session <= 0) return null;
            if (song.isEmpty()) song = "Android Auto";
            if (artist.isEmpty()) artist = !album.isEmpty() ? album : "Android Auto";
            // BYD AA musicStatus: 1 or 3 = playing (2 = paused, 0 = stopped)
            boolean playing = (musicStatus == 1 || musicStatus == 3);
            return new TrackInfo(true, true, playing, song, artist, "Android Auto", art);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: AA getMediaMetadata error: " + t.getMessage());
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    static final class TrackInfo {
        final boolean permissionOk;
        final boolean hasSession;
        final boolean playing;
        final String title;
        final String artist;
        final String appName;
        final Bitmap art;

        TrackInfo(boolean permissionOk, boolean hasSession, boolean playing,
                  String title, String artist, String appName, Bitmap art) {
            this.permissionOk = permissionOk;
            this.hasSession = hasSession;
            this.playing = playing;
            this.title = title;
            this.artist = artist;
            this.appName = appName;
            this.art = art;
        }
    }

    private MediaWidgetHelper() {
    }

    private static MediaController activeController(Context ctx) {
        MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return null;
        List<MediaController> list = msm.getActiveSessions(new ComponentName(ctx, NagListener.class));
        if (list == null || list.isEmpty()) return null;
        // Prefer an actively playing session; otherwise pick the first session with metadata.
        for (MediaController mc : list) {
            PlaybackState st = mc.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return mc;
        }
        return list.get(0);
    }

    static TrackInfo read(Context ctx) {
        // 1. If a native car app is actively playing, show it first
        MediaController playingNative = playingController(ctx);
        if (playingNative != null) {
            TrackInfo nativeInfo = fromController(ctx, playingNative, true);
            if (nativeInfo != null) return nativeInfo;
        }
        // 2. Otherwise check BYD's live AndroidAutoService (song, artist, album art)
        TrackInfo aa = readAndroidAuto();
        if (aa != null) return aa;

        // 3. Fall back to any paused/idle native MediaSession
        try {
            MediaController mc = activeController(ctx);
            if (mc == null) {
                return new TrackInfo(true, false, false, "Nothing playing", "Start Android Auto, Spotify or Radio", "", null);
            }
            PlaybackState st = mc.getPlaybackState();
            boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
            return fromController(ctx, mc, playing);
        } catch (SecurityException se) {
            return new TrackInfo(false, false, false, "Media access needed", "Grant Notification Access for Now Playing", "", null);
        } catch (Throwable t) {
            return new TrackInfo(true, false, false, "Nothing playing", "", "", null);
        }
    }

    private static TrackInfo fromController(Context ctx, MediaController mc, boolean playing) {
        MediaMetadata md = mc.getMetadata();
        String title = md != null ? str(md.getString(MediaMetadata.METADATA_KEY_TITLE)) : "";
        String artist = md != null ? str(md.getString(MediaMetadata.METADATA_KEY_ARTIST)) : "";
        if (artist.isEmpty() && md != null) artist = str(md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
        if (title.isEmpty()) title = "Media Active";
        if (artist.isEmpty()) artist = appLabel(ctx, mc.getPackageName());
        Bitmap art = null;
        if (md != null) {
            art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        }
        return new TrackInfo(true, true, playing, title, artist, appLabel(ctx, mc.getPackageName()), art);
    }

    private static boolean dispatchKey(Context ctx, int keyCode) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            long now = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static MediaController playingController(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            List<MediaController> list = msm.getActiveSessions(new ComponentName(ctx, NagListener.class));
            if (list == null) return null;
            for (MediaController mc : list) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return mc;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static boolean playPause(Context ctx) {
        try {
            MediaController mc = playingController(ctx);
            if (mc != null) {
                mc.getTransportControls().pause();
                return true;
            }
            if (aaBinder != null && aaCallInt(TX_GET_SESSION_STATUS) > 0) {
                int st = aaCallInt(TX_GET_MUSIC_STATUS);
                if (aaCallVoid((st == 1 || st == 3) ? TX_PAUSE : TX_PLAY)) return true;
            }
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        } catch (Throwable t) {
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        }
    }

    static boolean next(Context ctx) {
        try {
            MediaController mc = playingController(ctx);
            if (mc != null) {
                mc.getTransportControls().skipToNext();
                return true;
            }
            if (aaBinder != null && aaCallInt(TX_GET_SESSION_STATUS) > 0 && aaCallVoid(TX_NEXT)) {
                return true;
            }
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT);
        } catch (Throwable t) {
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT);
        }
    }

    static boolean prev(Context ctx) {
        try {
            MediaController mc = playingController(ctx);
            if (mc != null) {
                mc.getTransportControls().skipToPrevious();
                return true;
            }
            if (aaBinder != null && aaCallInt(TX_GET_SESSION_STATUS) > 0 && aaCallVoid(TX_PREVIOUS)) {
                return true;
            }
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        } catch (Throwable t) {
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        }
    }

    private static String str(String s) {
        return s == null ? "" : s.trim();
    }

    private static String appLabel(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        try {
            PackageManager pm = ctx.getPackageManager();
            CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return cs != null ? cs.toString() : pkg;
        } catch (Throwable t) {
            return pkg;
        }
    }
}
