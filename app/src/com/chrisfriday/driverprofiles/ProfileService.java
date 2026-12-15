package com.chrisfriday.driverprofiles;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.AlertRound;
import com.chrisfriday.driverprofiles.profiles.AppSettings;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.HudAutoPort;
import com.chrisfriday.driverprofiles.profiles.HudAutoTick;
import com.chrisfriday.driverprofiles.profiles.SunPosition;
import com.chrisfriday.driverprofiles.profiles.AlertSwitch;
import com.chrisfriday.driverprofiles.profiles.AlertTick;
import com.chrisfriday.driverprofiles.profiles.Alerts;
import com.chrisfriday.driverprofiles.profiles.DriveStart;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.Scheduler;
import com.chrisfriday.driverprofiles.profiles.Setting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Applies the loaded driver's driver-assistance choices at the start of a drive (driver monitoring via BYD's
 * SettingsService; lane assist, speed-limit chime, child detection, AEB and the rest via CarAdapterService,
 * see AdasClient).
 *
 * It does NOT keep anything off. The car resets some of these at every start (seen on the car 2026-10-18:
 * driver monitoring back ON after ACC on, head unit did not reboot), so for a short settle window after the
 * choice is applied it re-applies one that the car switched back. After that the driver is in charge: if
 * they turn lane assist back on during the drive it stays on, and the park prompt offers to save the change
 * to their profile (see ChangeDetector).
 *
 * A start is noticed from SCREEN_ON / USER_PRESENT (car waking up) and from every service start (the shell
 * watchdog starts us again after BYD's ACC-off force-stop and kicks us at power-on). Polls every 10 s for
 * 3 min after start/wake, then every 60 s, only to keep the readings fresh.
 *
 * Overdrive wake-up (ACC_ON to its BootReceiver after a short stop at home) lives in watchdog.sh only:
 * this car never broadcasts com.byd.action.ACC_ON, so an in-app receiver for it would never fire.
 */
public class ProfileService extends Service implements DmsClient.Listener {
    static final String TAG = DmsClient.TAG;
    static final String PREFS = "driverprofiles";
    /** Re-read the settings. */
    static final String ACTION_SYNC = "com.chrisfriday.driverprofiles.SYNC";
    /** Carry out what the app has just asked DriveStart for (a profile load, Undo). The intent carries nothing:
     *  the requests wait in DriveStart, which only in-app code can reach. */
    static final String ACTION_APPLY = "com.chrisfriday.driverprofiles.APPLY";
    private static final String CHANNEL = "driverprofiles";

    private static final long FAST_POLL_MS = 10_000;
    private static final long SLOW_POLL_MS = 60_000;
    private static final long FAST_WINDOW_MS = 180_000;

    // Read by the screens (same process).
    static volatile boolean running;
    /** The service while it runs, for {@link #refreshNow}. */
    private static volatile ProfileService live;

    private HandlerThread thread;
    private Handler h;
    private DmsClient client;
    private AdasClient adas;
    /** One poll of the car for the Alerts and seat fans; built in onCreate, once the car clients exist. */
    private AlertTick alertTick;
    /** The look at the light for automatic HUD brightness, every few seconds; built in onCreate. */
    private HudAutoTick hudAuto;
    private static final long HUD_AUTO_MS = 5_000;
    private AlertSwitch alertSwitch;
    private AlertCar alertCar;
    private AlertRound alertRound;
    private long fastUntil;
    private final Handler mainH = new Handler(Looper.getMainLooper());

    /** A drive may be starting (service started, screen woke): poll quickly, and let DriveStart apply a first time. */
    private void opened() {
        long now = SystemClock.elapsedRealtime();
        fastUntil = now + FAST_WINDOW_MS;
        driveStart.onStart(now);
    }

    /** Send an action to the service (it always runs). */
    static void send(Context c, String action) {
        c.startForegroundService(new Intent(c, ProfileService.class).setAction(action));
    }

    /** Start the service, or ask it to read its settings again. It always runs: driver detection and the start-up picker need a running process before any profile is known (spec 9a). */
    static void sync(Context c) {
        c.startForegroundService(new Intent(c, ProfileService.class).setAction(ACTION_SYNC));
    }

    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Log.w(TAG, "wake event " + i.getAction());
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                driveStart.onScreenOff();
                return;
            }
            Cars.startup(c).onScreenWake();   // the screen woke: a driver may have just arrived (spec 8.2)
            checkHelperLater(20_000);
            h.post(new Runnable() {
                @Override
                public void run() {
                    opened();
                    tick();
                }
            });
        }
    };

    /** The poll loop below is running (touched only on the handler thread). */
    private boolean polling;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            tick();
            long next = SystemClock.elapsedRealtime() < fastUntil ? FAST_POLL_MS : SLOW_POLL_MS;
            h.postDelayed(this, next);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, Lang.t("app.name"),
                NotificationManager.IMPORTANCE_MIN));
        Intent open = new Intent(this, ProfilesActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle(Lang.t("app.name"))
                .setContentText(Lang.t("service.ready"))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(1, n);

        thread = new HandlerThread("driverprofiles");
        thread.start();
        mainH.post(() -> Cars.startup(this).onStart());   // after this method: the car link below is not set up yet
        h = new Handler(thread.getLooper());
        client = new DmsClient(this, this);
        Cars.link.dms = client;
        adas = new AdasClient(this);
        Cars.link.car = adas;
        alertCar = new AlertCar(this, adas, client, Cars.link);
        final PrefsStore remembered = new PrefsStore(getSharedPreferences(PREFS, MODE_PRIVATE));
        alertSwitch = new AlertSwitch(alertCar, Cars.link.alerts, remembered, line -> Log.w(TAG, line));   // remembered: what each Alert was set to before it was switched off
        final Scheduler alertScheduler = new Scheduler() {   // the service's thread, on the monotonic clock DriveStart's Settle window uses
            @Override public long now() { return SystemClock.elapsedRealtime(); }
            @Override public void after(long delayMs, Runnable r) { h.postDelayed(r, delayMs); }
        };
        alertTick = new AlertTick(alertCar, driveStart, Cars.link.alerts, alertSwitch, () -> Cars.active(this), alertScheduler,
                line -> Log.w(TAG, line), System::currentTimeMillis);
        alertRound = new AlertRound(alertCar, alertSwitch, alertTick, Cars.link.alerts, alertScheduler, line -> Log.w(TAG, line));
        adas.setEventTap(new AdasClient.EventTap() {   // the car says something changed: read it now (coalesced), instead of waiting up to a minute
            private long last;
            @Override public void onCarEvent() {
                long now = SystemClock.elapsedRealtime();
                if (now - last < 1_000) return;
                last = now;
                h.post(new Runnable() { @Override public void run() { Log.w(TAG, "car event -> reading now"); alertCar.readCarState(); } });
            }
        });
        hudAuto = new HudAutoTick(new HudAutoPort(Cars.settings(this), () -> Cars.car(this).state().power == CarState.Power.ON,
                () -> Cars.car(this).capability(Setting.HUD), () -> adas.probeRead("sensor", "getLightIntensity"), SystemClock::elapsedRealtime, line -> Log.w(TAG, line)));
        h.postDelayed(new Runnable() {
            @Override public void run() {
                try { hudAuto.tick(); } catch (Throwable t) { Log.w(TAG, "HUD auto tick failed: " + t); }
                h.postDelayed(this, HUD_AUTO_MS);
            }
        }, HUD_AUTO_MS);
        adas.connect();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(wake, f);


        running = true;
        live = this;
        opened();
        Log.w(TAG, "service created");
    }

    /**
     * For the validation tool (debug): read the car now, instead of using a poll up to a minute old. Reads only. Waits up to {@code waitMs}.
     * @return false when the service isn't running or didn't answer in time
     */
    static boolean refreshNow(long waitMs) {
        final ProfileService s = live;
        if (s == null) return false;
        final CountDownLatch done = new CountDownLatch(1);
        s.h.post(() -> {
            try {
                s.alertTick.refresh();
                if (s.client.isReady()) s.client.query();   // driver monitoring answers a moment later
                else s.client.connect();
            } catch (RuntimeException e) {
                Log.w(TAG, "refresh: " + e);
            } finally {
                done.countDown();
            }
        });
        try { return done.await(waitMs, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    /** The screen turned or was split: the floating button must not be left off the edge of it. */
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_SYNC.equals(action)) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    // A service that has only ever been started this way (the real car backend wakes it with a sync when it
                    // needs the car) must still poll: without the loop the cached car reading stays empty for ever, the app
                    // believes the car is moving, and nothing that waits for Park ever runs.
                    if (!polling) { polling = true; opened(); poll.run(); }
                    else alertTick.tick();
                }
            });
            return START_STICKY;
        }
        if (ACTION_APPLY.equals(action)) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    runRequests();
                }
            });
            return START_STICKY;
        }
        // Every start (watchdog revive after ACC off, watchdog's power-on kick, app button)
        // reopens the fast-poll window: DMS resets to ON right after power level 0->2.
        h.removeCallbacks(poll);
        h.post(new Runnable() {
            @Override
            public void run() {
                polling = true;
                opened();
                poll.run();
            }
        });
        checkHelperLater(20_000);   // a live watchdog pings us within ~2 s of starting us
        return START_STICKY;
    }

    static boolean pref(Context c, String key) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(key, false);
    }

    // ---- The Alerts (profiles/Alerts). A profile can switch each one off at the start of a drive; the button re-applies them.

    /** What the loaded driver's Profile applies at a drive start, and when to apply it again (see DriveStart). */
    static final DriveStart driveStart = new DriveStart();

    /** Does the loaded driver's profile want this alert off? (Ticked, fixed, and set to off.) */
    static boolean wantedOff(Context c, Setting alert) {
        return DriveStart.wantedOff(Cars.active(c), alert);
    }

    /** Switch an alert off (true) or back to how it was (false), once. Nothing keeps it that way afterwards. */
    static void requestAlert(Context c, Setting s, boolean off) {
        driveStart.requestAlert(s, off, SystemClock.elapsedRealtime());
        wake(c);
    }

    /** Set a seat fan now. */
    static void requestSeat(Context c, boolean driver, int level) {
        driveStart.requestSeat(driver, level);
        wake(c);
    }

    private static void wake(Context c) {
        c.startForegroundService(new Intent(c, ProfileService.class).setAction(ACTION_APPLY));
    }

    /** On the handler thread: carry out the requests DriveStart is holding. */
    private void runRequests() {
        for (DriveStart.Action a : driveStart.drainRequests()) {
            if (a.type == DriveStart.Action.Type.SEAT_FAN) {
                alertTick.applySeat(a.driver, a.level, "profile");
            } else {
                List<Setting> one = new ArrayList<>();
                one.add(a.setting);
                apply(one, a.type == DriveStart.Action.Type.ALERT_OFF, "profile");
            }
        }
    }

    // ---- Seat fans: what DriveStart asks for is carried out here.
    /** Only for the one-time upgrade from the single-driver app, which kept the levels here. */
    static final String KEY_SEAT_DRIVER = "seat_driver", KEY_SEAT_PASS = "seat_pass";

    static int legacySeatFan(Context c, boolean driver) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(driver ? KEY_SEAT_DRIVER : KEY_SEAT_PASS, com.chrisfriday.driverprofiles.profiles.SeatFans.OFF);
    }

    private void tick() {
        alertTick.tick();
        if (!client.isReady()) {
            client.connect();
            return;
        }
        client.query();
    }

    private static final long HELPER_RETRY_MS = 10 * 60_000L;
    private long lastHelperTry;

    /** No heartbeat from the shell watchdog (e.g. after a screen reboot): try to start it via
     *  Wireless ADB on 127.0.0.1. Quietly fails if ADB is off; the app screen shows the state. */
    private void checkHelperLater(long delayMs) {
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (HelperPing.isAlive(ProfileService.this)) return;
                long now = SystemClock.elapsedRealtime();
                if (lastHelperTry != 0 && now - lastHelperTry < HELPER_RETRY_MS) return;
                lastHelperTry = now;
                Log.w(TAG, "no helper heartbeat -> trying to start it via local ADB");
                HelperSetup.start(ProfileService.this, false, new HelperSetup.Progress() {
                    @Override
                    public void step(String text) {
                    }

                    @Override
                    public void done(boolean ok, String text) {
                        Log.w(TAG, "helper auto-start: " + text);
                    }
                });
            }
        }, delayMs);
    }

    /** Only for the one-time upgrade from the single-driver app, which kept these on. */
    static boolean legacyKilled(Context c, Setting alert) {
        return pref(c, Alerts.prefKey(alert));
    }

    /**
     * Switch a set of alerts off (kill = true) or back on (false), once, then read the car back and report what really happened
     * (an Alert round). An empty set answers straight away.
     */
    private void apply(final List<Setting> set, final boolean kill, final String why) {
        h.post(new Runnable() {
            @Override
            public void run() {
                alertRound.run(set, kill, why, new AlertRound.Done() {
                    @Override public void finished(List<AlertRound.Outcome> outcomes) { report(outcomes, kill); }
                });
            }
        });
    }

    private void report(List<AlertRound.Outcome> outcomes, boolean kill) {
        Log.w(TAG, "result: " + Report.summary(outcomes, kill));
    }

    @Override
    public void onConnected() {
        Cars.link.connected = true;
        h.post(new Runnable() {
            @Override
            public void run() {
                alertRound.dmsConnected();
            }
        });
    }

    @Override
    public void onDisconnected() {
        Cars.link.connected = false;
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                client.connect();
            }
        }, 2000);
    }

    @Override
    public void onSwitch(String which, int value) {
        int old;
        if ("dms".equals(which)) { old = Cars.link.alerts.readings.dms; Cars.link.alerts.readings.dms = value; }
        else if ("fatigue".equals(which)) { old = Cars.link.alerts.readings.fatigue; Cars.link.alerts.readings.fatigue = value; }
        else if ("attention".equals(which)) { old = Cars.link.alerts.readings.attention; Cars.link.alerts.readings.attention = value; }
        else return;
        if (value != old) Log.w(TAG, "state " + which + "=" + value);   // changes only: small log buffer
    }

    @Override
    public void onDestroy() {
        running = false;
        live = null;
        Cars.link.connected = false;
        try {
            unregisterReceiver(wake);
        } catch (Throwable ignored) {
        }
        h.removeCallbacksAndMessages(null);
        mainH.removeCallbacksAndMessages(null);
        client.disconnect();
        Cars.link.car = null;
        Cars.link.dms = null;
        adas.disconnect();
        thread.quitSafely();
        Log.w(TAG, "service destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
