package au.jaso.naglab;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the nags the owner picked OFF: driver monitoring (DMS, via BYD's SettingsService) and
 * the rest (lane assist, speed-limit chime, child detection, emergency lane keeping, cross
 * traffic brake, emergency braking) via CarAdapterService, see AdasClient.
 * Also hosts the floating quick button, sets the seat fans or heat at each car start and keeps the
 * trip log. Runs while any of those is switched on or the app screen is open (shouldRun).
 *
 * DMS switches itself back ON at every car start (seen on the car 2026-10-18: off before
 * ACC off, all three switches back to 1 after ACC on, head unit did not reboot). So we:
 *  - stay bound to BYD's SettingsService and subscribe to DMS callbacks: any switch
 *    reported as 1 -> turn all three off again;
 *  - re-check on SCREEN_ON / USER_PRESENT (car waking up) and on every start (the shell
 *    watchdog starts us again after BYD's ACC-off force-stop and kicks us at power-on);
 *  - poll every 10 s for 3 min after start/wake, then every 60 s, as a safety net
 *    in case the reset happens without a callback.
 *
 * Overdrive wake-up (ACC_ON to its BootReceiver after a short stop at home) lives in
 * watchdog.sh only: this car never broadcasts com.byd.action.ACC_ON, so an in-app
 * receiver for it would never fire.
 */
public class NagService extends Service implements DmsClient.Listener {
    static final String TAG = DmsClient.TAG;
    static final String PREFS = "naglab";
    /** Switch the button set off right now (quick button, app button). Never switches anything on. */
    static final String ACTION_KILL_ALL = "au.jaso.naglab.KILL_ALL";
    /** Re-read the quick-button choice and show/hide the overlay. */
    static final String ACTION_SYNC = "au.jaso.naglab.SYNC";
    /** Switch one nag: extras nag (NAG_*), kill (true = off + keep off, false = back on). */
    static final String ACTION_SET = "au.jaso.naglab.SET";
    /** A seat's choice (fan or heat) changed in the app: apply the saved choice now (car on). */
    static final String ACTION_SEATS = "au.jaso.naglab.SEATS";
    private static final String CHANNEL = "naglab";

    private static final long FAST_POLL_MS = 10_000;
    private static final long SLOW_POLL_MS = 60_000;
    private static final long FAST_WINDOW_MS = 180_000;
    /** Right after the screen comes on: look every 2 s for 40 s so a car start is caught fast. */
    private static final long WAKE_POLL_MS = 2_000;
    private static final long WAKE_WINDOW_MS = 40_000;
    private long wakeUntil;
    private static final long MIN_ENFORCE_GAP_MS = 4_000;
    /** Keep-off backs off a nag the car won't take the write for (handler thread). */
    private final KeepOffTries keepOff = new KeepOffTries();
    /** The first onStartCommand of this process is logged with what started it. */
    private boolean startLogged;
    /** When "start at boot" was found switched off and switched back on (wall ms, prefs). */
    static final String KEY_BOOT_FIXED = "boot_receiver_fixed";

    // Read by MainActivity for the status screen (same process).
    static volatile boolean running;
    static volatile boolean connected;
    static volatile int dms = -1, fatigue = -1, attention = -1;
    /** What Keep off switches off for driver monitoring (#55): DmsMode.ALL or DISTRACTION. */
    static volatile int dmsMode = DmsMode.ALL;

    static void loadDmsMode(Context c) {
        dmsMode = DmsMode.clean(c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(DmsMode.KEY, DmsMode.ALL));
    }

    /** From the Nags page. Applies at once when driver monitoring is kept off. */
    static void setDmsMode(Context c, int mode) {
        Context app = c.getApplicationContext();
        app.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(DmsMode.KEY, DmsMode.clean(mode)).apply();
        int was = dmsMode;
        loadDmsMode(app);
        Log.w(TAG, "driver monitoring: keep off " + (dmsMode == DmsMode.DISTRACTION ? "distraction only" : "everything"));
        final NagService s = self;
        if (s != null && was != dmsMode && killed(app, NAG_DMS)) s.h.post(() -> s.act(NAG_DMS, true));
    }

    /** What Keep off does to lane assist (#83): LaneMode.OFF or WARNING; and the Alert Mode to
     *  keep (LaneMode.ALERT_*, LEAVE = the car's own). */
    static volatile int laneMode = LaneMode.OFF, laneAlert = LaneMode.ALERT_LEAVE;
    /** Alert Mode as read: 0 Vibration, 1 Audio, 2 Both; MIN = no answer (row not on this car). */
    static volatile int alarm = Integer.MIN_VALUE;
    private long alertTried;

    static void loadLaneMode(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        laneMode = LaneMode.clean(p.getInt(LaneMode.KEY, LaneMode.OFF));
        laneAlert = LaneMode.cleanAlert(p.getInt(LaneMode.ALERT_KEY, LaneMode.ALERT_LEAVE));
    }

    /** From the Nags page. Applies at once when lane assist is kept off. */
    static void setLaneMode(Context c, int mode) {
        Context app = c.getApplicationContext();
        app.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(LaneMode.KEY, LaneMode.clean(mode)).apply();
        int was = laneMode;
        loadLaneMode(app);
        Log.w(TAG, "lane assist: keep off " + (laneMode == LaneMode.WARNING ? "steering only (Warning)" : "everything"));
        final NagService s = self;
        if (s == null || was == laneMode || !killed(app, NAG_LANE)) return;
        s.h.post(() -> {
            // already fully off and now Warning is wanted: put Warning back now, not at the next start
            if (laneMode == LaneMode.WARNING && lane == 0) {
                Log.w(TAG, "lane assist 0 -> warning only: " + s.adas.setLane(LaneMode.write(laneMode)));
                s.adasRead();
            } else {
                s.act(NAG_LANE, true);
            }
        });
    }

    static void setLaneAlert(Context c, int want) {
        Context app = c.getApplicationContext();
        app.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(LaneMode.ALERT_KEY, LaneMode.cleanAlert(want)).apply();
        loadLaneMode(app);
        Log.w(TAG, "lane assist alert: keep " + laneAlert);
        final NagService s = self;
        if (s != null) s.h.post(() -> {
            s.alertTried = 0;
            s.adasRead();
        });
    }

    /** Alert Mode differs from the one picked: write it, at most once a minute (the car keeps it). */
    private void keepAlert() {
        if (!LaneMode.alertNeeds(laneAlert, alarm)) return;
        long now = SystemClock.elapsedRealtime();
        if (alertTried != 0 && now - alertTried < 60_000) return;
        alertTried = now;
        Log.w(TAG, "lane assist alert " + alarm + " -> " + laneAlert + ": " + adas.setAlarm(LaneMode.alertWrite(laneAlert)));
    }

    /** Switch driver monitoring off the way the owner picked. */
    private boolean killDms() {
        int[] t = DmsMode.target(dmsMode);
        return client.set(t[0], t[1], t[2]);
    }
    static volatile long lastFixWall;
    static volatile int fixCount;
    static volatile long lastSummaryWall;
    /** Lane assist mode (0 off .. 3 both, MIN = unknown); tone / speed-limit warning:
     *  1 on, 0 off, -1 unknown (normalised: the car's read and write encodings differ). */
    static volatile int lane = Integer.MIN_VALUE, tone = -1, slw = -1;
    static volatile int cpd = -1, cpdRaw = Integer.MIN_VALUE;
    /** Front cross traffic brake / emergency lane keeping: 1 on, 0 off, -1 unknown or not fitted. */
    static volatile int fctb = -1, elka = -1, aeb = -1;
    /** A switch/button action is still being applied + read back: don't stop until it reports. */
    private static volatile long busyUntil;
    /** DMS write asked for before the DMS binder was ready: -1 none, else the value to set. */
    private int pendingDms = -1;

    private HandlerThread thread;
    private Handler h;
    private DmsClient client;
    private AdasClient adas;
    private long fastUntil;
    private long lastEnforce;
    private QuickButton quick;
    private DriverOverlay drivers;
    private final Handler mainH = new Handler(Looper.getMainLooper());

    /** The quick button and the driver button, to match the saved choices. Main thread. */
    private void syncOverlays() {
        quick.sync();
        if (drivers != null) drivers.sync();
        if (h != null) {
            // Remove + run on the handler thread itself: removing from here can miss a run in
            // progress, which then reposts itself next to ours (two looks a second from then on).
            h.post(() -> {
                h.removeCallbacks(driverLook);
                driverLook.run();
            });
        }
    }

    /** The driver button on the car's home screen only (DriverStart.buttonShown): a look at
     *  which app is in front once a second, the way the mini window does it (Foreground: one
     *  small query, no shell). Only runs while that choice is made; syncOverlays starts it
     *  again after a change. Handler thread. */
    private static final long DRIVER_LOOK_MS = 1_000;
    private final Runnable driverLook = new Runnable() {
        @Override
        public void run() {
            if (!running || Drivers.buttonMode(NagService.this) != DriverStart.BUTTON_HOME
                    || !QuickButton.allowed(NagService.this)) return;
            mainH.post(() -> {   // frontLoop looks, and says so at once when it changes
                if (running && drivers != null) drivers.front(cards.front(), cards.home());
            });
            h.postDelayed(this, DRIVER_LOOK_MS);
        }
    };

    // ---- Driver profiles (see Drivers, DriverKeys). A switch puts the new driver's choices into
    // effect at once, except the seat position, which only moves in Park.
    /** A seat position waiting for Park (0 = none). Handler thread. */
    private int pendingSeat;
    /** The driver notice has been shown for this start (armed when the car reads off). */
    private static volatile boolean noticeDone;

    /**
     * Make driver n the current driver: from a tap in the app or on the switch card. A plain
     * method, never a service action (the service is exported, and a switch can turn a safety
     * system off for a person: docs/adr/0002).
     */
    static void switchDriver(Context c, int n, String why) {
        Context app = c.getApplicationContext();
        List<String> before = kept(app);
        boolean dashBefore = dashWanted(app);
        if (!Drivers.swapTo(app, n)) return;
        Log.w(TAG, "driver " + n + " (" + why + ")");
        NagService s = self;
        if (s == null) {
            // Nothing running: the keep-off loop switches the new set off when it starts, and
            // what the old driver kept off is put back on from wantOn (see adasTick).
            for (String x : before) if (!killed(app, x)) wantOn(x);
            sync(app);
            return;
        }
        s.driverSwitched(before, dashBefore, n);
    }

    /** The cabin light starts or stops following the driver. On: remember the colour the car
     *  has now (once); it is the current driver's from here, nothing is changed. Off: put that
     *  remembered colour back, like every other setting the app changes. */
    static void ambientFollow(Context c, final boolean on) {
        final Context app = c.getApplicationContext();
        Drivers.setAmbientSync(app, on);
        final NagService s = self;
        if (s == null || s.h == null) return;
        s.h.post(() -> {
            // the light as it is becomes the driver's, or the car's own again: nothing to wait for
            s.lightHand.sent(0);
            s.brightHand.sent(0);
            s.fxHand.sent(0);
            s.lightFrom = 0;
            if (s.adas == null || !s.adas.isReady()) return;
            if (on) {
                int now = s.lightColour();
                if (Drivers.ambientBefore(app) <= 0) {
                    Log.w(TAG, "ambient: the car's own colour reads " + now);
                    Drivers.setAmbientBefore(app, now);
                }
                // a reading the car didn't give isn't kept (Drivers.save* drop it)
                Drivers.saveAmbientBright(app, Drivers.current(app), s.adas.ambientBrightness());
                Drivers.saveAmbientColour(app, Drivers.current(app), now);
                int[] fx = s.adas.lightEffects();
                Drivers.saveAmbientFx(app, Drivers.current(app), CabinLight.fx(fx[0], fx[1]));
            } else {
                int before = Drivers.ambientBefore(app);
                if (before > 0) {
                    s.lightGiven();
                    s.adas.setAmbientRawIal(before);
                }
                Log.w(TAG, "ambient: following the driver off, car colour " + (before > 0 ? before + " put back" : "unknown, left"));
                Drivers.setAmbientBefore(app, 0);
            }
        });
    }

    /** More colours (driver page): show car colour raw in the cabin while a finger is on the
     *  strip. had = the colour the cabin had when the box opened. Nothing is kept and nothing
     *  is logged as an event: Keep goes through driverLights, and Back puts back the colour
     *  the cabin had (lightBack). That colour is noted, so it still goes back when the box
     *  never gets to say so (CabinLight.Try). Only when the service and the car are there. */
    static void previewLight(Context c, final int raw, final int had) {
        final NagService s = self;
        if (s == null || s.h == null || !CabinLight.ok(raw)) return;
        s.h.removeCallbacksAndMessages(PREVIEW);
        s.h.postAtTime(() -> {
            s.lightAsk++;
            LIGHT_TRY.show(s.cabin, s.lightNote, raw, had);
        }, PREVIEW, SystemClock.uptimeMillis() + 60);   // a drag sends the colour it settles on, not every one it crosses
    }

    /** More colours closed without a colour kept for the cabin, or its page went away with it
     *  open: the cabin gets the colour it had. With no service there is nothing to send now;
     *  the note stands, and the next run's look puts it back (lightLeftBehind). */
    static void lightBack(Context c) {
        final NagService s = self;
        if (s == null || s.h == null) return;
        s.h.removeCallbacksAndMessages(PREVIEW);
        s.h.post(() -> LIGHT_TRY.back(s.cabin, s.lightNote, SystemClock.elapsedRealtime()));
    }

    /** Keep, for the cabin: the colour on show is the driver's now and nothing goes back.
     *  Called before the colour is sent, so a colour still waiting to be tried can't follow it. */
    static void lightKept(Context c) {
        final Context app = c.getApplicationContext();
        final NagService s = self;
        if (s == null || s.h == null) {
            LIGHT_TRY.kept(lightNoteIn(app));   // nothing is trying colours without the service
            return;
        }
        s.h.removeCallbacksAndMessages(PREVIEW);
        s.h.post(() -> LIGHT_TRY.kept(s.lightNote));
    }

    private static final Object PREVIEW = new Object();
    /** The colour on trial, for the whole app: a box can outlive one run of the service. */
    private static final CabinLight.Try LIGHT_TRY = new CabinLight.Try();

    /** The cabin's light for CabinLight.Try. Handler thread. */
    private final CabinLight.Try.Cabin cabin = new CabinLight.Try.Cabin() {
        @Override
        public boolean ready() {
            return adas != null && adas.isReady();
        }

        @Override
        public int colour() {
            return adas.ambientColour();
        }

        @Override
        public void show(int raw) {
            adas.setAmbientRawIal(raw);
        }
    };

    /** Where a colour on trial is noted: two numbers in the app's settings, written at once so
     *  they are there when the car is switched off a moment later. */
    private static CabinLight.Try.Note lightNoteIn(Context app) {
        final SharedPreferences p = app.getSharedPreferences(PREFS, MODE_PRIVATE);
        return new CabinLight.Try.Note() {
            @Override
            public int before() {
                return p.getInt(CabinLight.Try.KEY_BEFORE, 0);
            }

            @Override
            public int last() {
                return p.getInt(CabinLight.Try.KEY_LAST, 0);
            }

            @Override
            public void put(int before, int last) {
                p.edit().putInt(CabinLight.Try.KEY_BEFORE, before).putInt(CabinLight.Try.KEY_LAST, last).commit();
            }

            @Override
            public void forget() {
                if (!p.contains(CabinLight.Try.KEY_BEFORE) && !p.contains(CabinLight.Try.KEY_LAST)) return;
                p.edit().remove(CabinLight.Try.KEY_BEFORE).remove(CabinLight.Try.KEY_LAST).commit();
            }
        };
    }

    private CabinLight.Try.Note lightNote;

    /** A colour left on show by a More colours box that never closed (the car was switched
     *  off, or the app stopped, with it open), or a put-back the car didn't take: the cabin
     *  gets the colour it had. Every poll with the car on, and before the cabin's colour is
     *  taken for a driver's own; with nothing noted it is one look at the app's settings.
     *  Returns the colour the cabin counts as while that is on its way, else 0. Handler thread. */
    private int lightLeftBehind() {
        int sent = LIGHT_TRY.puts();
        int counts = LIGHT_TRY.leftBehind(cabin, lightNote, SystemClock.elapsedRealtime());
        if (LIGHT_TRY.puts() > sent) {
            String line = "cabin light: colour " + counts + " put back (a colour tried in More colours was still on show)";
            Log.w(TAG, line);
            event(this, line);
        }
        return counts;
    }

    /** The cabin's colour as it counts for a driver: never a colour on trial from More colours
     *  (CabinLight.Try.counts). Only while the car answers. Handler thread. */
    private int lightColour() {
        int back = lightLeftBehind();
        return back > 0 ? back : LIGHT_TRY.counts(cabin, lightNote, SystemClock.elapsedRealtime());
    }

    /** The cabin is about to be given a colour on purpose (a swatch, Keep, a driver switch,
     *  the car's own colour put back): a trial, or a put-back still on its way, is over, and
     *  no later look may undo the new colour. Handler thread. */
    private void lightGiven() {
        lightAsk++;
        LIGHT_TRY.kept(lightNote);
    }

    // ---- Driver page (#67). Every change is read back from the car and the page is told what
    // the car said (DriverPage.TOOK / DIDNT_TAKE / NOT_READ), or that it was kept for the other
    // driver (KEPT), waits (WAIT_*), or there's no car connection (NO_CAR). Logged as events, so
    // the car report shows what happened. Only a change the car took (or one waiting to go in)
    // is kept as the driver's own.

    interface Answer {
        /** Main thread. */
        void got(int result);
    }

    /** The car's reading needs a moment to catch up with a write (brake feel: 1.5 s). */
    private static final long PAGE_READ_BACK_MS = 900L;
    /** A HUD switched on or off at a driver switch is read back after this (it reads the old state at once). */
    private static final long HUD_POWER_READ_MS = 1500L;
    /** The blind takes ~12 s end to end (owner's car, 27 Dec: 0 -> 34% in 4 s), so a switch reads it after this. */
    static final long SUNSHADE_READ_MS = 15_000L;

    private static void answer(final Answer cb, final int r) {
        new Handler(Looper.getMainLooper()).post(() -> cb.got(r));
    }

    private static void pageEvent(Context app, String what, int n, Object sent, Object read, int r) {
        String line = "driver page: " + what + " " + sent + " for driver " + n + ", car reads " + read + " ("
                + (r == DriverPage.TOOK ? "took" : r == DriverPage.DIDNT_TAKE ? "didn't take" : "no reading") + ")";
        Log.w(TAG, line);
        event(app, line);
    }

    /** Shared-by-both changes waiting to go in (0 = none): the car is the only place they live,
     *  so they wait here instead of in a driver's copy. Handler thread. */
    private int sharedTemp;
    private int[] sharedHud;
    private int sharedHudPower;

    private void sharedTick() {
        if (sharedTemp > 0 && DriverPage.tempNow(adas.acStateRaw(), coolAt != 0) == DriverPage.NOW) {
            Log.w(TAG, "temp: shared " + sharedTemp + " C (A/C on now)");
            adas.setTempDriver(sharedTemp);
            sharedTemp = 0;
        }
        if (sharedHudPower > 0 && DriverPage.hudNow(adas.speed()) == DriverPage.NOW) {
            Log.w(TAG, "hud: shared power " + sharedHudPower + " (standing still now)");
            adas.setHudPower(sharedHudPower);
            sharedHudPower = 0;
        }
        if (sharedHud != null && DriverPage.hudNow(adas.speed()) == DriverPage.NOW) {
            Log.w(TAG, "hud: shared " + sharedHud[0] + "/" + sharedHud[1] + " (standing still now)");
            adas.setHud(sharedHud[0], sharedHud[1]);
            sharedHud = null;
        }
    }

    /** Counts everything the cabin light is asked for, so a second send (LIGHT_AGAIN_MS) never
     *  goes out over something newer. Handler thread. */
    private int lightAsk;
    /** BYD's effects need a moment to stop before the light holds what it's given: its own light
     *  page sends a colour twice, this far apart. */
    private static final long LIGHT_AGAIN_MS = 350L;

    /** Driver n's lights from their page: colour (car number 1-127) or brightness (1-6); the
     *  other one 0. */
    static void driverLights(Context c, final int n, final int colour, final int bright, final Answer cb) {
        final Context app = c.getApplicationContext();
        final boolean follow = Drivers.two(app) && Drivers.ambientSync(app);
        if (DriverPage.route(follow, n, Drivers.current(app)) == DriverPage.KEEP) {
            Drivers.saveAmbientColour(app, n, colour);
            Drivers.saveAmbientBright(app, n, bright);
            // a colour (or Off) picked for them is what they want to see, not an effect over it
            if (CabinLight.needsStill(colour, bright)) Drivers.saveAmbientFx(app, n, CabinLight.FX_OFF);
            answer(cb, DriverPage.KEPT);
            return;
        }
        final NagService s = self;
        if (s == null || s.h == null) {
            answer(cb, DriverPage.NO_CAR);
            return;
        }
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady()) {
                answer(cb, DriverPage.NO_CAR);
                return;
            }
            // BYD's multi-colour and music effects run the light by themselves: they go off
            // first, or the colour doesn't stay and an off light comes back on
            final int[] fx = s.adas.lightEffects();
            final boolean still = CabinLight.needsStill(colour, bright)
                    && (CabinLight.effectOn(fx[0]) || CabinLight.effectOn(fx[1]));
            if (still) {
                s.adas.lightEffectsOff(fx);
                s.fxHand.sent(0);   // picked on purpose: from here the car's reading is theirs
            }
            s.lightAsk++;
            if (colour > 0) s.lightGiven();
            final Runnable send = () -> {
                if (colour > 0) s.adas.setAmbientRawIal(colour);
                else s.adas.setAmbientBrightness(bright);
            };
            send.run();
            final int ask = s.lightAsk;
            if (still) s.h.postDelayed(() -> {
                if (ask == s.lightAsk && s.adas.isReady()) send.run();
            }, LIGHT_AGAIN_MS);
            s.h.postDelayed(() -> {
                // More colours opened on top of this within the second: the colour on trial
                // there isn't the car's answer to this one (lightColour)
                int read = colour > 0 ? s.lightColour() : s.adas.ambientBrightness();
                int r = colour > 0 ? DriverPage.colourVerdict(colour, read) : DriverPage.brightVerdict(bright, read);
                // only while nothing newer went to the light (a driver switch since: its wait stands)
                if (r == DriverPage.TOOK && colour > 0 && ask == s.lightAsk) s.lightHand.chosen();
                if (r == DriverPage.TOOK && bright > 0 && ask == s.lightAsk) s.brightHand.chosen();
                if (r == DriverPage.TOOK && follow) {
                    Drivers.saveAmbientColour(app, n, colour);
                    Drivers.saveAmbientBright(app, n, bright);
                }
                pageEvent(app, colour > 0 ? "light colour" : "light brightness", n, colour > 0 ? colour : bright, read, r);
                if (still) {
                    int[] after = s.adas.lightEffects();
                    String line = "cabin light: BYD's multi-colour / music effects read " + fx[0] + "/" + fx[1]
                            + ", sent off, read " + after[0] + "/" + after[1] + " (1 on, 2 off)";
                    Log.w(TAG, line);
                    event(app, line);
                    r = CabinLight.verdict(r, true, after[0], after[1]);
                }
                answer(cb, r);
            }, PAGE_READ_BACK_MS);
        });
    }

    /** The colour sent to the cabin at the last driver switch, until it shows (#113). Handler thread. */
    private CabinLight.Handover lightHand;
    /** The same for the brightness: a switch undone within the second still read the first
     *  driver's brightness, and it was kept as the other one's. Handler thread. */
    private CabinLight.Handover brightHand;
    /** And for BYD's light effects (CabinLight.fx). Handler thread. */
    private CabinLight.Handover fxHand;
    /** Drivers switched while the car wasn't answering: whose light the cabin still has, 0 = the
     *  driver's own. Handler thread. */
    private int lightFrom;

    /** Where a Handover is kept, so it lives through BYD stopping the app at every power-off:
     *  without it the next start took the cabin's old colour for the new driver's own. */
    private static CabinLight.Handover handover(Context app, final String key) {
        final SharedPreferences p = app.getSharedPreferences(PREFS, MODE_PRIVATE);
        return new CabinLight.Handover(new CabinLight.Handover.Keep() {
            @Override
            public int sent() {
                return p.getInt(key + "_sent", 0);
            }

            @Override
            public int before() {
                return p.getInt(key + "_before", 0);
            }

            @Override
            public void put(int sent, int before) {
                if (sent == 0) p.edit().remove(key + "_sent").remove(key + "_before").commit();
                else p.edit().putInt(key + "_sent", sent).putInt(key + "_before", before).commit();
            }
        });
    }
    /** A driver switch's light is read back after this: the car reads a write about a second late. */
    private static final long LIGHT_SWITCH_READ_MS = 1500L;
    /** At a driver switch the colour goes this long after the brightness, on its own like a tap on
     *  the page. Both in one go: the brightness went in and the colour didn't, three times out of
     *  three on m1ckyb's car, while a tap took at once (#113). Why the car does that isn't known. */
    private static final long LIGHT_COLOUR_AFTER_MS = 500L;

    /** The cabin's light goes from driver `from` to driver n. Handler thread, the car answering. */
    private void lightSwitch(int from, int n) {
        lightFrom = 0;
        if (from == n) return;   // switched there and back before the car answered: it's theirs already
        // Colour and brightness are remembered like the HUD: as they are now = the
        // last driver's, whether set on their page or in BYD's own menu (#67). A
        // reading the car didn't give isn't kept (Drivers.save* drop it).
        // A colour still on trial from More colours is nobody's: the one the cabin
        // had is the last driver's, and it goes back before anything else.
        int was = lightColour();
        LIGHT_TRY.back(cabin, lightNote, SystemClock.elapsedRealtime());
        int wasBright = adas.ambientBrightness();
        if (brightHand.mayKeep(wasBright)) Drivers.saveAmbientBright(this, from, wasBright);
        // The cabin is the last driver's only once the colour sent for them at the
        // switch before really showed (#113): until then it's the driver before's.
        if (lightHand.mayKeep(was)) Drivers.saveAmbientColour(this, from, was);
        else if (lightHand.waiting() && CabinLight.ok(was)) lightNotKept(from, was);
        // BYD's multi-colour and music effects are each driver's own too: a switch to a driver
        // with a plain colour used to end them for good for the one who had them on.
        int[] fx = adas.lightEffects();
        int wasFx = CabinLight.fx(fx[0], fx[1]);
        if (fxHand.mayKeep(wasFx)) Drivers.saveAmbientFx(this, from, wasFx);
        int col = Drivers.ambientColour(this, n);
        // never kept yet: a car set up before 0.10.25 shows the shade of the colour
        // that driver had then; otherwise the light stays as it is and becomes theirs
        if (col <= 0 && Drivers.hadColour(this, n)) col = DriverKeys.ialForIndex(Drivers.colourIndex(this, n));
        int b = Drivers.ambientBright(this, n);
        lightToDriver(n, col, b, was, wasBright, fx);
    }

    /** Driver n's light at a driver switch (colour 1-127 and brightness 1-6, 0 = leave it), sent
     *  the way their page sends it: BYD's multi-colour and music effects this driver doesn't have
     *  off first (they run the light by themselves, so the colour never showed: #113), the
     *  brightness, then the colour on its own (LIGHT_COLOUR_AFTER_MS), then read back and written as one event line. Effects
     *  they do have go on last, over their colour. Until the cabin shows the colour, it isn't
     *  kept as anyone's (lightHand). fx = the effects as the car reads them now. Handler thread. */
    private void lightToDriver(final int n, final int col, final int b, int cabinBefore, int brightBefore, final int[] fx) {
        final int wantFx = CabinLight.fxFor(Drivers.ambientFx(this, n), col, b, fx);
        final int hadFx = CabinLight.fx(fx[0], fx[1]);
        final int onItsWay = fxHand.pending();   // sent at a switch a moment ago, not showing yet
        final boolean change = wantFx != 0
                && (CabinLight.fxSend(fx[0], onItsWay, wantFx, 0) || CabinLight.fxSend(fx[1], onItsWay, wantFx, 1));
        // the light stays put after this: a colour sent while an effect was stopping goes again
        final boolean still = change && wantFx == CabinLight.FX_OFF;
        if (change) adas.lightEffects(fx, onItsWay, wantFx, false);
        fxHand.sent(wantFx, hadFx);
        if (col > 0) lightGiven();
        lightAsk++;
        lightHand.sent(col, cabinBefore);
        brightHand.sent(b, brightBefore);
        final int ask = lightAsk;
        if (b > 0) {
            adas.setAmbientBrightness(b);
            if (still) h.postDelayed(() -> {
                if (ask == lightAsk && adas.isReady()) adas.setAmbientBrightness(b);
            }, LIGHT_AGAIN_MS);
        }
        final long colourAt = col > 0 && b > 0 ? LIGHT_COLOUR_AFTER_MS + (still ? LIGHT_AGAIN_MS : 0) : 0;
        final Runnable colour = () -> {
            if (col > 0) adas.setAmbientRawIal(col);
            if (change) adas.lightEffects(fx, onItsWay, wantFx, true);
        };
        if (colourAt == 0) colour.run();
        else h.postDelayed(() -> {
            if (ask == lightAsk && adas.isReady()) colour.run();
        }, colourAt);
        if (still && col > 0) h.postDelayed(() -> {
            if (ask == lightAsk && adas.isReady()) adas.setAmbientRawIal(col);
        }, colourAt + LIGHT_AGAIN_MS);
        if (col <= 0 && b <= 0 && !change) return;
        lightCheck(n, col, b, fx, wantFx, change, still, ask, false, colourAt + LIGHT_SWITCH_READ_MS);
    }

    /** Reads driver n's light back after a switch and writes the event line. A colour that didn't
     *  take goes once more on its own (again = that was this one). Handler thread. */
    private void lightCheck(final int n, final int col, final int b, final int[] fx, final int wantFx, final boolean change,
                            final boolean still, final int ask, final boolean again, long inMs) {
        h.postDelayed(() -> {
            // something newer went to the light meanwhile: this read-back would judge that one
            if (ask != lightAsk || !adas.isReady()) return;
            StringBuilder line = new StringBuilder("cabin light for driver " + n + " (driver switch" + (again ? ", colour sent again)" : ")"));
            boolean retry = false;
            if (col > 0) {
                int read = lightColour();
                lightHand.read(read);
                int r = DriverPage.colourVerdict(col, read);
                // not over a colour somebody picked meanwhile, nor over an effect that runs the light
                retry = !again && r == DriverPage.DIDNT_TAKE && lightHand.waiting() && (wantFx == 0 || wantFx == CabinLight.FX_OFF);
                line.append(": colour ").append(col).append(", car reads ").append(read).append(" (")
                        .append(r == DriverPage.TOOK ? "took" : r == DriverPage.DIDNT_TAKE ? "didn't take" : "no reading").append(")");
            }
            if (b > 0) {
                int read = adas.ambientBrightness();
                brightHand.read(read);
                int r = DriverPage.brightVerdict(b, read);
                line.append(col > 0 ? ", brightness " : ": brightness ").append(b).append(", car reads ").append(read).append(" (")
                        .append(r == DriverPage.TOOK ? "took" : r == DriverPage.DIDNT_TAKE ? "didn't take" : "no reading").append(")");
            }
            if (change) {
                int[] after = adas.lightEffects();
                fxHand.read(CabinLight.fx(after[0], after[1]));
                line.append(", BYD's multi-colour / music effects read ").append(fx[0]).append("/").append(fx[1])
                        .append(", sent ").append(still ? "off" : (CabinLight.fxOn(wantFx, 0) ? "1/" : "2/") + (CabinLight.fxOn(wantFx, 1) ? "1" : "2"))
                        .append(", read ").append(after[0]).append("/").append(after[1]).append(" (1 on, 2 off)");
            }
            Log.w(TAG, line.toString());
            event(this, line.toString());
            if (retry) {
                adas.setAmbientRawIal(col);
                lightCheck(n, col, b, fx, wantFx, change, still, ask, true, LIGHT_SWITCH_READ_MS);
            }
        }, inMs);
    }

    /** The cabin's colour at a switch isn't the last driver's (the one sent for them never
     *  showed), so their saved colour stays as it was. Handler thread. */
    private void lightNotKept(int n, int read) {
        String line = "cabin light: driver " + n + "'s colour left as saved, the cabin still reads " + read
                + " (the colour sent at the last switch never showed)";
        Log.w(TAG, line);
        event(this, line);
    }

    /** Driver n's temperature (C) from their page. Goes in only while the A/C reads on; never
     *  switches the A/C on, never fights Hot day start's Max minute. */
    static void driverTemp(Context c, final int n, final int t, final Answer cb) {
        final Context app = c.getApplicationContext();
        if (!DriverKeys.tempOk(t)) return;
        final boolean follow = Drivers.two(app) && Drivers.tempSync(app);
        if (DriverPage.route(follow, n, Drivers.current(app)) == DriverPage.KEEP) {
            Drivers.saveTemp(app, n, t);
            answer(cb, DriverPage.KEPT);
            return;
        }
        final NagService s = self;
        if (s == null || s.h == null) {
            answer(cb, DriverPage.NO_CAR);
            return;
        }
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady()) {
                answer(cb, DriverPage.NO_CAR);
                return;
            }
            int when = DriverPage.tempNow(s.adas.acStateRaw(), s.coolAt != 0);
            if (when != DriverPage.NOW) {
                // it goes in by itself later: as the driver's own (applyTemp), or the shared one
                if (follow) {
                    Drivers.saveTemp(app, n, t);
                    s.pendingTemp = true;
                } else {
                    s.sharedTemp = t;
                }
                answer(cb, when);
                return;
            }
            s.adas.setTempDriver(t);
            s.h.postDelayed(() -> {
                int read = s.adas.setTempMain();
                int r = DriverPage.tempVerdict(t, read);
                if (r == DriverPage.TOOK && follow) Drivers.saveTemp(app, n, t);
                pageEvent(app, "temperature", n, t, read, r);
                answer(cb, r);
            }, PAGE_READ_BACK_MS);
        });
    }

    /** Driver n's HUD (raw height 1-21, brightness 1-11) from their page. Moves only standing
     *  still: the picture in front of the driver doesn't jump while driving. */
    static void driverHud(Context c, final int n, final int height, final int bright, final Answer cb) {
        final Context app = c.getApplicationContext();
        if (!DriverKeys.hudOk(height, bright)) return;
        final int[] want = {height, bright};
        final boolean follow = Drivers.two(app) && Drivers.hudSync(app);
        if (DriverPage.route(follow, n, Drivers.current(app)) == DriverPage.KEEP) {
            Drivers.saveHud(app, n, want);
            answer(cb, DriverPage.KEPT);
            return;
        }
        final NagService s = self;
        if (s == null || s.h == null) {
            answer(cb, DriverPage.NO_CAR);
            return;
        }
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady()) {
                answer(cb, DriverPage.NO_CAR);
                return;
            }
            int when = DriverPage.hudNow(s.adas.speed());
            if (when != DriverPage.NOW) {
                if (follow) {
                    Drivers.saveHud(app, n, want);
                    s.pendingHud = true;
                } else {
                    s.sharedHud = want;
                }
                answer(cb, when);
                return;
            }
            s.adas.setHud(height, bright);
            s.h.postDelayed(() -> {
                int[] read = s.adas.hud();
                int r = DriverPage.hudVerdict(want, read);
                if (r == DriverPage.TOOK && follow) Drivers.saveHud(app, n, want);
                pageEvent(app, "hud", n, height + "/" + bright, read[0] + "/" + read[1], r);
                answer(cb, r);
            }, PAGE_READ_BACK_MS);
        });
    }

    /** Driver n's HUD power (DriverKeys.HUD_POWER_OFF / HUD_POWER_ON) from their page (#100).
     *  Changes only while standing still, like height and brightness. */
    static void driverHudPower(Context c, final int n, final int power, final Answer cb) {
        final Context app = c.getApplicationContext();
        if (!DriverKeys.hudPowerOk(power)) return;
        final boolean follow = Drivers.two(app) && Drivers.hudSync(app);
        if (DriverPage.route(follow, n, Drivers.current(app)) == DriverPage.KEEP) {
            Drivers.saveHudPower(app, n, power);
            answer(cb, DriverPage.KEPT);
            return;
        }
        final NagService s = self;
        if (s == null || s.h == null) {
            answer(cb, DriverPage.NO_CAR);
            return;
        }
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady()) {
                answer(cb, DriverPage.NO_CAR);
                return;
            }
            int when = DriverPage.hudNow(s.adas.speed());
            if (when != DriverPage.NOW) {
                if (follow) {
                    Drivers.saveHudPower(app, n, power);
                    s.pendingHud = true;
                } else {
                    s.sharedHudPower = power;
                }
                answer(cb, when);
                return;
            }
            s.adas.setHudPower(power);
            s.h.postDelayed(() -> {
                int read = s.adas.hudPower();
                int r = DriverPage.hudPowerVerdict(power, read);
                if (r == DriverPage.TOOK && follow) Drivers.saveHudPower(app, n, power);
                pageEvent(app, "hud_power", n, String.valueOf(power), String.valueOf(read), r);
                answer(cb, r);
            }, PAGE_READ_BACK_MS);
        });
    }

    /** What the car has now, for the driver page. Each field as the car gave it: the page
     *  decides what counts as a reading (DriverPage). */
    static final class CarNow {
        int colour, bright, temp, hudPower;
        int[] hud;
    }

    interface CarNowCb {
        /** Main thread; null = no car connection. */
        void got(CarNow now);
    }

    /** Read lights, temperature and HUD, and keep each real reading as the current driver's when
     *  it follows the driver: a change made with BYD's own buttons becomes theirs. A HUD or
     *  temperature still waiting to go in is the other driver's leftover, so it isn't kept. */
    static void readForDriver(Context c, final CarNowCb cb) {
        final Context app = c.getApplicationContext();
        final NagService s = self;
        if (s == null || s.h == null) {
            new Handler(Looper.getMainLooper()).post(() -> cb.got(null));
            return;
        }
        s.h.post(() -> {
            CarNow now = null;
            if (s.adas != null && s.adas.isReady()) {
                now = new CarNow();
                now.colour = s.lightColour();   // never a colour on trial from More colours
                now.bright = s.adas.ambientBrightness();
                now.temp = s.adas.setTempMain();
                now.hud = s.adas.hud();
                now.hudPower = s.adas.hudPower();
                int n = Drivers.current(app);
                if (Drivers.two(app)) {
                    if (Drivers.ambientSync(app) && s.lightFrom == 0) {
                        // a colour sent at the last switch that hasn't shown yet: what the
                        // cabin has is the driver before's, not this one's (#113)
                        s.lightHand.read(now.colour);
                        if (s.lightHand.mayKeep(now.colour)) Drivers.saveAmbientColour(app, n, now.colour);
                        s.brightHand.read(now.bright);
                        if (s.brightHand.mayKeep(now.bright)) Drivers.saveAmbientBright(app, n, now.bright);
                    }
                    if (Drivers.tempSync(app) && s.coolAt == 0 && !s.pendingTemp) Drivers.saveTemp(app, n, now.temp);
                    if (Drivers.hudSync(app) && !s.pendingHud) {
                        Drivers.saveHud(app, n, now.hud);
                        Drivers.saveHudPower(app, n, now.hudPower);
                    }
                }
            }
            final CarNow got = now;
            new Handler(Looper.getMainLooper()).post(() -> cb.got(got));
        });
    }

    /** Back to one driver. If driver 2 is driving, switch to driver 1 first, the same way a tap
     *  does, so driver 2's kept-off systems come back on and driver 1's choices take effect. */
    static void removeSecondDriver(Context c) {
        Context app = c.getApplicationContext();
        if (Drivers.two(app) && Drivers.current(app) == 2) switchDriver(app, 1, "driver 2 removed");
        // With one driver there's no Edit drivers sheet to switch it off from: give the car its
        // own colour back now.
        if (Drivers.ambientSync(app)) ambientFollow(app, false);
        Drivers.removeSecond(app);
    }

    private void driverSwitched(List<String> before, final boolean dashBefore, final int n) {
        List<String> after = kept(this);
        List<String> on = new ArrayList<>(), off = new ArrayList<>();
        for (String x : NAGS) {
            boolean b = before.contains(x), a = after.contains(x);
            if (b && !a) on.add(x);
            if (!b && a) off.add(x);
        }
        // Same as each driver flipping their own Keep off switches: off now, or back on.
        if (!off.isEmpty()) apply(off, true, "driver " + n, false);
        if (!on.isEmpty()) apply(on, false, "driver " + n, false);
        final boolean dashAfter = dashWanted(this);
        if (dashAfter != dashBefore) {
            Log.w(TAG, "dash: driver " + n + " -> " + (dashAfter ? "wanted" : "not wanted"));
            if (dashAfter) dashTriedAt = SystemClock.elapsedRealtime() - DASH_RETRY_MS;
            h.removeCallbacks(dashLoop);
            h.post(dashLoop);
            h.post(dashAfter ? () -> navFull("driver " + n) : this::navBack);
        }
        h.post(() -> {
            lastBadge = -2;
            badge();
            boolean now = false;
            // Only a driver with a saved seat moves it: Position n of a driver who never saved
            // one is somebody else's seat (they get "Set the seat, then tap Save seat").
            boolean saved = Drivers.seatSaved(this, n);
            if (adas.isReady()) {
                // Their seat choice takes effect at once. Off normally means "the app leaves the
                // seat alone", but if the last driver's choice had the seat running, switch it
                // off: that heat was theirs, not the new driver's.
                Object last = Drivers.settings(this, 3 - n).get(KEY_SEAT_DRIVER);
                boolean lastRan = last instanceof Integer && (Integer) last != Seats.OFF;
                if (seatPick(this, true) != Seats.OFF || lastRan) applySeat(true, "driver switch");
                Object prevShade = Drivers.settings(this, 3 - n).get(KEY_SUNSHADE);
                int prevShadeMode = prevShade instanceof Integer ? (Integer) prevShade : Sunshade.OFF;
                applySunshadeOnSwitch(prevShadeMode, n);
                if (saved) now = seatToPosition(n, "driver switch");
                pendingPhone = phoneToDriver(n, "driver switch") ? 0 : n;
                pendingDrive = !applyDriveInPark("driver " + n);
                if (Drivers.ambientSync(this)) {
                    lightSwitch(lightFrom != 0 ? lightFrom : 3 - n, n);
                }
                if (Drivers.tempSync(this)) {
                    // During Hot day start's Max minute the set temperature is Max's, not the
                    // driver's: keep the one Hot day start will put back instead.
                    if (!pendingTemp) Drivers.saveTemp(this, 3 - n, coolAt != 0 ? coolBefore : adas.setTempMain());
                    pendingTemp = !applyTemp("driver " + n);
                }
                if (Drivers.hudSync(this)) {
                    // The HUD as it is now is the last driver's, unless their own never got
                    // there (still waiting): then it's someone else's and isn't kept for them.
                    if (!pendingHud) {
                        Drivers.saveHud(this, 3 - n, adas.hud());
                        Drivers.saveHudPower(this, 3 - n, adas.hudPower());
                    }
                    pendingHud = !applyHud("driver " + n);
                }
            } else {
                pendingDrive = true;
                pendingPhone = n;
                pendingHud = Drivers.hudSync(this);
                pendingTemp = Drivers.tempSync(this);
                if (lightFrom == 0) lightFrom = 3 - n;
            }
            pendingSeat = now || !saved ? 0 : n;
            final boolean moved = now;
            mainH.post(() -> {
                syncOverlays();
                if (drivers != null) drivers.switched(n, moved, !moved);
            });
        });
    }

    /**
     * Handler thread. Apply the new driver's sunshade preference on profile switch (#98), strictly
     * gated on Park + stationary ({@link Seats#mayMove}) with read-back logging.
     */
    private void applySunshadeOnSwitch(int prevMode, int driverNum) {
        if (!sunshadeFitted(this)) return;
        int gear = adas.gear();
        float spd = adas.speed();
        if (!Seats.mayMove(gear, spd)) {
            Log.w(TAG, "sunshade: driver " + driverNum + " switch skipped (not in Park: gear=" + gear + " spd=" + spd + ")");
            return;
        }
        int newMode = sunshadePick(this);
        int newPct = sunshadePercent(this);
        int newBelow = sunshadeBelow(this);
        float t = adas.outsideTemp();
        if (!Float.isNaN(t)) outsideTemp = t;
        int nowPct = adas.sunshadePercent();
        int action = Sunshade.onDriverSwitch(newMode, newPct, newBelow, prevMode, outsideTemp, nowPct);
        if (action == Sunshade.SWITCH_NONE) return;
        final String label;
        final int reply;
        if (action == Sunshade.SWITCH_CLOSE) {
            reply = adas.closeSunshade();
            label = "closed (0%)";
        } else {
            reply = adas.openSunshade(action);
            label = "to " + action + "%";
        }
        Log.w(TAG, "sunshade: driver " + driverNum + " switch -> " + label + " (was " + nowPct + "%, reply " + reply + ")");
        if (reply != Integer.MIN_VALUE) {
            busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + SUNSHADE_READ_MS + 2_000);   // the read-back runs
            final int want = action;
            h.postDelayed(() -> {
                if (adas != null && adas.isReady()) {
                    int rb = adas.sunshadePercent();
                    Log.w(TAG, "sunshade: driver " + driverNum + " read-back=" + rb + "% (wanted " + want + "%)");
                    event(NagService.this, "sunshade for driver " + driverNum + " (driver switch): "
                            + (want == Sunshade.SWITCH_CLOSE ? "closed" : "opened to " + want + "%")
                            + (rb < 0 ? ", the car didn't say where it is" : Math.abs(rb - want) <= 3 ? ", reads " + rb + "%" : ", still reads " + rb + "%"));
                }
            }, SUNSHADE_READ_MS);
        }
    }

    /** #50: a phone change for driver n is waiting for Park (0 = none). */
    private int pendingPhone;
    private volatile boolean phoneBusy;
    /** The phone a driver switch took CarPlay or Android Auto from and nobody has made good yet. */
    private volatile PhonePlan.Phone phoneOwed;

    /**
     * Handler thread. Phone follows the driver (#50): in Park, ask the car's phone service to
     * make driver n's phone the favourite, connect it, drop the other phone and move CarPlay to
     * it (PhoneFollow). Not in Park: it
     * waits for Park. The service calls block for seconds, so they run on their own thread.
     * False = not done (waiting for Park).
     */
    private boolean phoneToDriver(final int n, final String why) {
        if (!Drivers.phoneSync(this) || !Drivers.two(this)) return true;
        final String mac = Drivers.phoneMac(this, n);
        if (mac == null) return true;
        int gear = adas.gear();
        if (gear < 0 || !Seats.mayMove(gear, adas.speed())) return false;
        if (phoneBusy) return false;
        phoneBusy = true;
        final Context app = getApplicationContext();
        final String one = Drivers.phoneMac(this, 1), two = Drivers.phoneMac(this, 2);
        final int start = startNo;
        final boolean byHand = !why.equals("car start") && !why.equals("in Park now");
        final PhoneFollow.Still still = new PhoneFollow.Still() {
            @Override
            public boolean driver() {
                return Drivers.current(app) == n && Drivers.phoneSync(app);
            }

            @Override
            public boolean parked() {
                int g = adas.gear();
                return g >= 0 && Seats.mayMove(g, adas.speed());
            }

            @Override
            public boolean carOn() {
                return start == startNo;   // carOff counts it on
            }

            /** Tapped just now: always. At a start: not while their phone is known to be away. */
            @Override
            public boolean mayAskAway() {
                return byHand || !Drivers.phoneAway(app, n);
            }

            @Override
            public void seen(boolean connected) {
                Drivers.setPhoneAway(app, n, !connected);
            }

            @Override
            public PhonePlan.Phone owed() {
                return phoneOwed;
            }

            @Override
            public void owe(PhonePlan.Phone p) {
                phoneOwed = p;
            }

            /** Any of our Wi-Fi steps wait while the link comes up (WifiHold). */
            @Override
            public void linking() {
                wifiHold.hold(SystemClock.elapsedRealtime());
            }

            /** For the phone log: both links start over the car's Wi-Fi, and Keep Wi-Fi's own
             *  notes are gone when BYD stops the app (289YXF: nothing left to read). No name. */
            @Override
            public String radio() {
                if (wifiIsOff()) return "off";
                return wifiJoined(new String[1]) ? "on, joined" : "on, not joined";
            }

            @Override
            public boolean homeWifi() {
                return homeWifiAddress();
            }

            @Override
            public boolean wifiOff() {
                return wifiByShell(app, "cmd wifi set-wifi-enabled disabled 2>&1");
            }

            @Override
            public void wifiOn() {
                wifiByShell(app, KeepWifi.SWITCH_ON);
            }
        };
        new Thread(() -> {
            boolean through = PhoneFollow.run(new PhoneClient(app), mac, one, two, n, why, still, SystemClock::sleep,
                    line -> phoneLine(app, line), () -> phoneBusy = false);
            // driven off before the other phone was touched: the next Park does it
            if (!through) h.post(() -> {
                if (pendingPhone == 0 && still.driver()) pendingPhone = n;
            });
        }, "phone-follow").start();
        return true;
    }

    /** wlan0 is the car's own Wi-Fi, never its hotspot (KeepWifi.IFACES): has it an address? */
    private static boolean homeWifiAddress() {
        try {
            java.net.NetworkInterface w = java.net.NetworkInterface.getByName("wlan0");
            if (w == null) return false;
            for (java.net.InetAddress a : java.util.Collections.list(w.getInetAddresses())) {
                if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "phone: couldn't look at the home Wi-Fi: " + t.getClass().getSimpleName());
        }
        return false;
    }

    /** Through the car's debugging connection: Android refuses an app that switches Wi-Fi while
     *  the hotspot is on. Blocking; never asks "Allow USB debugging?". */
    private static boolean wifiByShell(Context app, String command) {
        if (android.provider.Settings.Global.getInt(app.getContentResolver(), "adb_enabled", 1) == 0) return false;
        AdbLocal adb = null;
        try {
            adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7", 3000, false, 10_000, null);
            adb.shell(command);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "phone: couldn't switch Wi-Fi: " + t.getClass().getSimpleName());
            return false;
        } finally {
            if (adb != null) adb.close();
        }
    }

    /** Where a phone switch's lines go: logcat and the event log (so the car report). */
    static void phoneLine(Context c, String line) {
        Log.w(TAG, line);
        event(c, line);
    }

    /** Edit drivers > Follow the driver: switch Phone on/off. On = the current driver's phone now
     *  (in Park) or at the next Park. */
    static void phoneFollow(Context c, final boolean on) {
        final Context app = c.getApplicationContext();
        Drivers.setPhoneSync(app, on);
        final NagService s = self;
        if (!on || s == null || s.h == null) return;
        s.h.post(() -> {
            int n = Drivers.current(app);
            if (s.adas == null || !s.adas.isReady() || !s.phoneToDriver(n, "switched on")) s.pendingPhone = n;
        });
    }

    /** A driver's phone was just picked: if they're at the wheel, move to it. */
    static void phonePicked(Context c, final int n) {
        final NagService s = self;
        if (s == null || s.h == null || n != Drivers.current(c)) return;
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady() || !s.phoneToDriver(n, "phone picked")) s.pendingPhone = n;
        });
    }

    /** Handler thread: move the driver's seat to driver n's position if in Park and still.
     *  False = not now (not in Park, or the gear can't be read): the caller keeps it pending. */
    private boolean seatToPosition(int n, String why) {
        int gear = adas.gear();
        float speed = adas.speed();
        if (gear < 0 || !Seats.mayMove(gear, speed)) return false;
        // A seat still moving (from the last switch, or the seat switch) waits until it stops.
        recallWhenStill(n, why, SEAT_WAITS, ++recallGen, result -> {
            if (result == MOVE_BUSY) Log.w(TAG, "seat memory: position " + n + " given up, the seat kept moving");
        });
        return true;
    }

    /** Handler thread, the car's answer to a recall: MOVE_SENT, then MOVE_MOVED / MOVE_STAYED once
     *  the positions are read back (nothing more when they can't be read), or MOVE_BUSY,
     *  MOVE_NOT_PARKED, MOVE_NO_CAR. */
    private interface Recalled {
        void done(int result);
    }

    /** Handler thread: recall position n, never within 2 s of the last recall and never while
     *  the seat is moving (a second recall STOPS a moving seat). The position is read twice,
     *  SEAT_STILL_MS apart; while it changes, look again every SEAT_WAIT_MS, waits times. Then
     *  read back after SEAT_CHECK_MS to say whether it really moved. */
    private void recallWhenStill(final int n, final String why, final int waits, final int gen, final Recalled cb) {
        if (gen != recallGen) {   // a newer recall (driver switch or tap) took over
            Log.w(TAG, "seat memory: position " + n + " (" + why + ") dropped, a newer one came");
            return;
        }
        if (!adas.isReady()) {
            cb.done(MOVE_NO_CAR);
            return;
        }
        final float a = adas.driverSeatPosition();
        h.postDelayed(() -> {
            if (!adas.isReady()) {
                cb.done(MOVE_NO_CAR);
                return;
            }
            float b = adas.driverSeatPosition();
            long now = android.os.SystemClock.elapsedRealtime();
            int gate = Seats.recallGate(now, lastRecall, a, b);
            if (gate != Seats.RECALL_GO) {
                Log.w(TAG, "seat memory: position " + n + " (" + why + ") waits: "
                        + (gate == Seats.RECALL_TOO_SOON ? "last recall under 2 s ago" : "seat is moving (" + a + " -> " + b + ")"));
                if (waits > 0) h.postDelayed(() -> recallWhenStill(n, why, waits - 1, gen, cb), SEAT_WAIT_MS);
                else cb.done(MOVE_BUSY);
                return;
            }
            if (gen != recallGen) return;
            int g = adas.gear();   // again: time has passed
            if (g < 0 || !Seats.mayMove(g, adas.speed())) {
                cb.done(g < 0 ? MOVE_NO_CAR : MOVE_NOT_PARKED);
                return;
            }
            final float before = b;
            int r = adas.recallDriverSeat(n);
            Log.w(TAG, "seat memory: move to position " + n + " (" + why + ") reply " + r);
            if (r == Integer.MIN_VALUE) {
                cb.done(MOVE_NO_CAR);
                return;
            }
            lastRecall = now;
            cb.done(MOVE_SENT);
            // Did it move? The car's reply only says the command was taken. A seat that stays put
            // was already there, or the car ignored the recall; either way it goes in the log.
            h.postDelayed(() -> {
                if (!adas.isReady()) return;
                // A newer recall was asked for since: the seat now goes where that one sends it, so
                // this read-back would name the wrong position (car test 25 Dec: "position 2, seat
                // moved" for a move to 1). The newer recall says how it went.
                if (gen != recallGen) {
                    Log.w(TAG, "seat memory: position " + n + " (" + why + ") read-back skipped, a newer one came");
                    return;
                }
                float after = adas.driverSeatPosition();
                int res = Seats.moveResult(before, after);
                String msg = res == Seats.MOVE_UNKNOWN
                        ? "seat memory: position " + n + ", can't read where the seat is"
                        : res == Seats.MOVED ? "seat memory: position " + n + ", seat moved (" + before + " -> " + after + ")"
                        : "seat memory: position " + n + ", seat didn't move (" + after + "): already there, or the car ignored it";
                Log.w(TAG, msg);
                event(this, msg);
                if (res != Seats.MOVE_UNKNOWN) cb.done(res == Seats.MOVED ? MOVE_MOVED : MOVE_STAYED);
            }, SEAT_CHECK_MS);
        }, SEAT_STILL_MS);
    }

    /** When the last seat recall was sent (elapsedRealtime). Handler thread. */
    private long lastRecall;
    /** The newest recall asked for; an older one still waiting for the seat to stop gives way. */
    private int recallGen;
    /** Two position reads this far apart that differ = the seat is moving. */
    private static final long SEAT_STILL_MS = 500;
    /** While it moves, look again this often, up to SEAT_WAITS times (longer than a full seat
     *  move from one end to the other, about 25 s). */
    private static final long SEAT_WAIT_MS = 1_000;
    private static final int SEAT_WAITS = 25;
    /** Long enough for a recalled seat to have started moving. */
    private static final long SEAT_CHECK_MS = 6_000;

    /** Send an action to the service if it should be running. */
    static void send(Context c, String action) {
        if (!shouldRun(c)) return;
        c.startForegroundService(new Intent(c, NagService.class).setAction(action));
    }

    /** Set by killNow before starting the service; only code in this process can set it. */
    private static volatile boolean killPending;

    /**
     * One-off "switch the button set off now" (the app's own button), even if nothing else
     * needs the service. A plain method, never a service action: the service is exported (for
     * the watchdog) and the button set can hold safety systems, so another app must not be
     * able to press it.
     */
    static void killNow(Context c) {
        NagService s = self;
        if (s != null) {
            s.killButtonSet("app button", false);
            return;
        }
        killPending = true;
        busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + 8_000);   // shouldRun while it starts
        c.startForegroundService(new Intent(c, NagService.class));
    }

    // ---- Back on. A nag the owner (or a driver switch) brings back on is asked for once, but the
    // car's settings service can be mid-reconnect at that moment and the write is lost. So each
    // one is remembered for a short while and asked again on every poll until the car reads on.
    private static final long WANT_ON_MS = 120_000;
    private static final int WANT_ON_TRIES = 5;
    /** The car takes a second or two to report a switch back on (DMS answers by callback), and
     *  apply() already re-sends once at 1.2 s: no retry before this. Without it the next poll
     *  read the old "off" and re-sent DMS three times in 120 ms (seen on the car 8 Dec). */
    private static final long WANT_ON_GRACE_MS = 6_000;
    /** nag -> {until, tries left, not before} (elapsedRealtime). */
    private static final Map<String, long[]> WANT_ON = new HashMap<>();

    static void wantOn(String nag) {
        long now = SystemClock.elapsedRealtime();
        synchronized (WANT_ON) {
            WANT_ON.put(nag, new long[]{now + WANT_ON_MS, WANT_ON_TRIES, now + WANT_ON_GRACE_MS});
        }
    }

    private static void wantOnDone(String nag) {
        synchronized (WANT_ON) {
            WANT_ON.remove(nag);
        }
    }

    /** Handler thread, after adasRead(): ask again for any back-on the car hasn't taken. */
    private void wantOnTick() {
        List<String> again = new ArrayList<>();
        long now = SystemClock.elapsedRealtime();
        synchronized (WANT_ON) {
            java.util.Iterator<Map.Entry<String, long[]>> it = WANT_ON.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, long[]> e = it.next();
                String n = e.getKey();
                long[] w = e.getValue();
                int st = state(n);
                if (killed(this, n) || st == 1 || now > w[0] || w[1] <= 0) {
                    if (st != 1 && !killed(this, n)) Log.w(TAG, "back on: gave up on " + n + " (car reads " + st + ")");
                    it.remove();
                } else if (st == 0 && now >= w[2]) {
                    w[1]--;
                    w[2] = now + WANT_ON_GRACE_MS;   // one try per grace period, however often we tick
                    again.add(n);
                }
            }
        }
        for (String n : again) {
            Log.w(TAG, "back on: " + n + " still reads off, asking again");
            restore(n);
        }
    }

    /** Keep DRIVER MONITORING off (only that; each other nag has its own switch). */
    static boolean isEnabled(Context c) {
        return killed(c, NAG_DMS);
    }

    /** The app screen is open: run so it can show live car states. */
    static volatile boolean uiOpen;

    /** Run when anything needs us: a keep-off switch, the quick button, or the open app screen. */
    static boolean shouldRun(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean wantOnPending;
        synchronized (WANT_ON) {
            wantOnPending = !WANT_ON.isEmpty();
        }
        return uiOpen || SystemClock.elapsedRealtime() < busyUntil || !kept(c).isEmpty() || wantOnPending
                || p.getBoolean(QuickButton.KEY_SHOW, false) || seatsPicked(c)
                || sunshadePick(c) != Sunshade.OFF || hotOn(c)
                || p.getInt(KEY_HOT_MASK, 0) != 0
                || keepWifiOn(c) || !startupWifiSsid(c).isEmpty() || tripsOn(c) || openOn(c) || Drivers.two(c)
                || p.getBoolean(KEY_LIVE_DASH, false) || p.getBoolean(KEY_LIVE_MINI, false)
                || ShareClient.dailyOn(c) || D50fKeep.on(c) || rackOn(c) || rackOwes(c) || towCard(c)
                || (adbKeepOn(c) && adbPermitted(c));
    }

    // ---- Trips: copies of the car's own trip counters (see Trips). No extra polling: one
    // reading per normal poll (10 s for 3 min after a wake, then every 60 s), plus every 2 s
    // only while the Trips tab is on screen.
    static final String KEY_TRIPS = "trips";
    static final String TRIPS_FILE = "trips.tsv", TRIP_NOW_FILE = "trip-current.tsv", PARKED_FILE = "parked.tsv";
    private static final long LIVE_MS = 2_000, SAVE_GAP_MS = 30_000;
    /** Latest reading and the trip in progress, for the screen. */
    static volatile Trips.Reading live;
    /** A copy of the trip in progress, for the screens (the tracker's own one changes on the
     *  service thread). Swapped whole, never changed in place. */
    static volatile Trips.Trip tripNow;
    /** Bumped when a trip is finished and written (the screen reloads the list). */
    static volatile int tripsVersion;
    private static List<Trips.Trip> cachedTripsForRange;
    private static int cachedTripsForRangeVer = -1;

    /** Real-world remaining range (km) from cached trips + live BMS kWh, or -1 if unknown. */
    static int realRangeKm(Context c) {
        Trips.Reading r = live;
        if (r == null) return -1;
        int ver = tripsVersion;
        if (cachedTripsForRange == null || cachedTripsForRangeVer != ver) {
            cachedTripsForRange = Trips.load(new java.io.File(c.getFilesDir(), TRIPS_FILE));
            cachedTripsForRangeVer = ver;
        }
        return Trips.realRangeKm(cachedTripsForRange, r);
    }
    /** A tab that shows live readings (Trips, Charging or Health) is on screen: read every LIVE_MS. */
    static volatile boolean tripsVisible;
    private final Trips.Tracker tracker = new Trips.Tracker();
    private boolean trackerLoaded;
    private long lastTripSave;
    /** For the owner's battery report only. Never logged. */
    static volatile String vin;
    private int vinTries;
    static final String KEY_DC_SEEN = "dc_seen_wall";
    /** Everyday health readings, written by 0.9.0-exp1 to exp6. Health is the battery test only
     *  now; the old file is deleted at start. */
    static final String OLD_TICKS_FILE = "battery-readings.tsv";

    // ---- The battery test the owner started (see Trips.TestRun). One object for the service and
    // the screen, kept in a small file so it survives the car switching off for the night.
    static final String TEST_FILE = "battery-test.tsv";
    static volatile int testVersion;
    private static Trips.TestRun testRun;

    static synchronized Trips.TestRun testRun(Context c) {
        if (testRun == null) testRun = Trips.TestRun.load(new java.io.File(c.getFilesDir(), TEST_FILE));
        return testRun;
    }

    static void saveTest(Context c) {
        try {
            testRun(c).save(new java.io.File(c.getFilesDir(), TEST_FILE));
        } catch (java.io.IOException e) {
            Log.w(TAG, "battery test save failed: " + e);
        }
        testVersion++;
    }
    /** Charging as the car reports it right now (only known while the car is on). */
    static volatile boolean plugged;
    static volatile float chargeKw = Float.NaN;
    static volatile int chargeRestMin = -1;
    static volatile boolean chargeDone;
    /** elapsedRealtime the car was last seen charging (plugged in and state 1); 0 not this run
     *  (DailyReport). A time, not a flag: a flag would stay set after the car stops answering. */
    static volatile long chargingAt;
    private int lastPlug;
    /** The last look was over what AC can do / over what the standard battery can take. */
    private boolean wasOverAc, wasBigKw;
    /** This plug-in has already been noted as a fast charge. */
    private boolean dcStamped;
    /** When charging began and ended, where the app saw it (Trips.ChargeWatch). */
    private Trips.ChargeWatch chargeWatch;

    /** Why charges stopped (Trips.ChargeStops); loaded at the first look. */
    private Trips.ChargeStops chargeStops;
    /** In memory on purpose: a fresh process is a new car start (see seatDone). */
    private boolean stopStartRead;

    /** Handler thread, every trip look: the car's word on why a charge it was seen doing
     *  stopped, and once per start the reading then (for a charge with the car off). */
    private void chargeStops(long wall, boolean chargingNow, int bms) {
        android.content.SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (chargeStops == null) chargeStops = Trips.ChargeStops.load(p.getString(Trips.KEY_CHARGE_STOPS, ""));
        boolean changed = chargeStops.look(wall, chargingNow, bms, chargeWatch.log);
        if (changed) Log.w(TAG, "charge stopped, car says " + bms);
        if (!stopStartRead) {
            stopStartRead = true;
            int at = adas.bmsState();
            // CAR TEST: unproven whether the car still holds the reason at the next start.
            if (chargeStops.atStart(wall, at, chargeWatch.log)) {
                changed = true;
                event(this, "charge stop code at start: " + at);
            }
            Log.w(TAG, "charge state at start: " + at);
        }
        if (changed) p.edit().putString(Trips.KEY_CHARGE_STOPS, chargeStops.save()).apply();
    }

    static boolean tripsOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_TRIPS, true);
    }

    /** The FBT year log (Australian cars, switched on by the driver): keeps the year's start
     *  reading and the last odometer, so 1 April is caught even with the app closed. */
    private void fbtTick(Trips.Reading r) {
        android.content.SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (r == null || !p.getBoolean(FbtYear.KEY_ON, false)) return;
        FbtYear.State st = FbtYear.State.load(p.getString(FbtYear.KEY_STATE, null));
        int closed = st.closed.size();
        if (FbtYear.look(st, r.wall, r.odo, java.util.TimeZone.getDefault())) {
            p.edit().putString(FbtYear.KEY_STATE, st.save()).apply();
            if (st.closed.size() > closed) {
                FbtYear.Closed c = st.lastYear();
                event(this, "FBT year " + FbtYear.label(c.year, java.util.TimeZone.getDefault()) + " ended: "
                        + Math.round(c.km()) + " km (odometer " + Math.round(c.fromOdo) + " to " + Math.round(c.toOdo) + ")");
            }
        }
    }

    /** Off by default (TripsScreen asks first). Location access can be taken away again in the
     *  car's settings, and a restored backup has the setting without it. */
    static final String KEY_ROUTES = "trip_routes";
    static boolean routesOn(Context c) {
        return tripsOn(c) && c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_ROUTES, false)
                && SavedWifi.allowed(c);
    }

    /** Maps over the car's own SIM (#103). On by default: the map has always used whatever
     *  network the car has, and only some cars block it (HelperScript.dataBlock). */
    static final String KEY_MAP_MOBILE = "trip_map_mobile";
    static boolean mapMobile(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_MAP_MOBILE, true);
    }

    private static final MobileLift LIFT = new MobileLift();
    private static volatile String liftSaid;
    /** Where the car keeps the app off its SIM, ask it not to, at most once a minute (a car
     *  can put the block back at power-on). Called when a map is opened and at the switch. */
    static void liftDataBlockSoon(Context c, boolean now) {
        final Context app = c.getApplicationContext();
        RouteMap.mobileOk = mapMobile(app);
        if (!mapMobile(app) || !routesOn(app)) return;
        long t = SystemClock.elapsedRealtime();
        if (now) LIFT.go(t);
        else if (!LIFT.open(t)) return;
        liftForMaps(app, false);
    }

    private static void liftForMaps(final Context app, final boolean again) {
        new Thread(() -> {
            String r = HelperSetup.liftDataBlock(app);
            LIFT.answered(r);
            Log.w(TAG, "mobile data for maps: " + r);
            if ("lifted".equals(r) || "failed".equals(r)) {
                event(app, "maps over mobile data: BYD's block " + r + (again ? " (again, the open map had stopped loading)" : ""));
            } else if (again && !String.valueOf(r).equals(liftSaid)) {
                liftSaid = String.valueOf(r);   // says whether it's the block or just no signal
                event(app, "maps over mobile data: an open map stopped loading, the car says " + r);
            }
        }, "naglab-mobile-data").start();
    }

    /** From an open map (RouteMap), at each square that came over the network, and while none do: BYD's block can come back
     *  while the app runs (V9MUHN), so with nothing loading the car is asked again (MobileLift). */
    static void mapLoading(Context c, boolean offline) {
        if (!offline) {
            LIFT.loaded();
            return;
        }
        final Context app = c.getApplicationContext();
        if (!mapMobile(app) || !routesOn(app) || onOtherNetwork(app)) return;
        if (LIFT.offline(SystemClock.elapsedRealtime())) liftForMaps(app, true);
    }

    /** On Wi-Fi or a cable, where BYD's block doesn't matter. False with no network at all: a
     *  blocked app sees none. */
    private static boolean onOtherNetwork(Context app) {
        try {
            android.net.ConnectivityManager cm = app.getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities nc = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR);
        } catch (Throwable t) {
            return true;
        }
    }

    /** Before an update check or download (#103, pama84 "update also per car's LTE?"): on a car
     *  that keeps apps off its SIM, ask it to let the app through first, whatever the map
     *  settings. Blocks (worker threads only). Skipped on Wi-Fi; with no network at all it's
     *  tried, because a blocked app sees none. No wait between tries: somebody tapped a button. */
    static void liftDataBlockForUpdate(Context c) {
        liftDataBlockFor(c, "update");
    }

    /** The same for anything else that goes out: what = its name in the event log. Returns what
     *  the car said, null on Wi-Fi (not asked) or when it couldn't be asked. */
    static String liftDataBlockFor(Context c, String what) {
        final Context app = c.getApplicationContext();
        if (onOtherNetwork(app)) return null;
        LIFT.go(SystemClock.elapsedRealtime());
        String r = HelperSetup.liftDataBlock(app);
        LIFT.answered(r);
        Log.w(TAG, "mobile data for the " + what + ": " + r);
        if ("lifted".equals(r) || "failed".equals(r)) event(app, what + " over mobile data: BYD's block " + r);
        return r;
    }

    static java.io.File routesDir(Context c) {
        return new java.io.File(c.getFilesDir(), Routes.DIR);
    }

    private static final long GPS_MS = 2_000, GPS_PARKED_MS = 60_000;
    private boolean gpsOn;
    private Routes.Point lastPoint;
    /** The car's power and speed from the last energyLoop look while driving (handler thread,
     *  like the GPS callback): stored with each route point, so a trip's map can show where the
     *  energy went. Older than ROUTE_READ_MS = not stored. */
    private float routeKw = Float.NaN, routeKmh = Float.NaN;
    private long routeReadAt;
    private static final long ROUTE_READ_MS = 3_000;
    private final android.location.LocationListener gps = new android.location.LocationListener() {
        @Override
        public void onLocationChanged(android.location.Location l) {
            boolean fresh = routeReadAt != 0 && SystemClock.elapsedRealtime() - routeReadAt <= ROUTE_READ_MS;
            Routes.Point p = new Routes.Point(System.currentTimeMillis(), l.getLatitude(), l.getLongitude(),
                    fresh ? routeKmh : Float.NaN, fresh ? routeKw : Float.NaN);
            if (!Routes.keep(lastPoint, p, l.hasAccuracy() ? l.getAccuracy() : Float.MAX_VALUE)) return;
            try {
                Routes.append(routesDir(NagService.this), p);
                lastPoint = p;
            } catch (java.io.IOException e) {
                Log.w(TAG, "route save failed: " + e);
            }
        }

        // Android 10 calls these three; they only have a default from Android 11
        @Override
        public void onStatusChanged(String provider, int status, android.os.Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
        }

        @Override
        public void onProviderDisabled(String provider) {
        }
    };

    /** On the handler thread, every energyLoop look: GPS is on only while the car is being driven
     *  (and for a minute after, so a stop in P doesn't switch it off and on). The plain Android
     *  GPS, the same on every BYD. */
    private void routeTick(long now) {
        boolean want = drivenAt != 0 && now - drivenAt < GPS_PARKED_MS && routesOn(this);
        if (want == gpsOn) return;
        android.location.LocationManager lm = getSystemService(android.location.LocationManager.class);
        if (want) {
            Routes.prune(routesDir(this), System.currentTimeMillis());
            lm.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, GPS_MS, 0, gps, thread.getLooper());
        } else {
            lm.removeUpdates(gps);
        }
        gpsOn = want;
        Log.w(TAG, "route recording " + (want ? "on" : "off"));
    }

    /** On the handler thread. */
    private void tripTick() {
        ShareClient.tick(this);   // a finished battery test waiting to be shared (does nothing otherwise)
        ShareClient.dailyTick(this);   // a tester's car report while driving, only if the owner turned that on
        if (!tripsOn(this) || !adas.isReady()) return;
        if (!trackerLoaded) {
            trackerLoaded = true;
            tracker.current = Trips.loadCurrent(new java.io.File(getFilesDir(), TRIP_NOW_FILE));
            tripNow = tracker.current == null ? null : tracker.current.copy();
        }
        Trips.Reading r = adas.readTrip();
        live = r;
        fbtTick(r);
        if (vin == null && vinTries < 5) {   // doesn't change: read it once
            vinTries++;
            vin = adas.vin();
        }
        float[] ch = adas.readCharge();
        int plug = (int) ch[0];
        plugged = plug >= 1 && plug <= 3;
        r.plugged = plugged;
        // BYD's own constants: 2 = DC, 3 = both. Only 1 (AC) has been seen on a car so far.
        boolean dcPlug = plug == 2 || plug == 3;
        chargeKw = plugged ? ch[1] : Float.NaN;
        // The power figure is a filler when nothing is charging (359.4 unplugged), so a kW
        // reading only counts while the car says it is charging (state 1, seen on the car on
        // AC) and when two looks in a row agree.
        boolean overAc = plugged && ch[3] == 1 && !Float.isNaN(chargeKw) && chargeKw > Trips.AC_MAX_KW + 0.5f;
        boolean fast = dcPlug || (overAc && wasOverAc);
        wasOverAc = overAc;
        // Only the 91.3 kWh car charges faster than 150 kW, so such a charge settles which
        // battery it is. Remembered for good, so it has to be on a DC plug as well.
        boolean bigKw = dcPlug && ch[3] == 1 && !Float.isNaN(chargeKw) && chargeKw > Trips.BIG_PACK_KW && chargeKw < 300f;
        if (bigKw && wasBigKw && !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(Trips.KEY_SEEN_BIG, false)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(Trips.KEY_SEEN_BIG, true).apply();
            Log.w(TAG, "charging at " + chargeKw + " kW: this is the 91.3 kWh battery");
        }
        wasBigKw = bigKw;
        chargeRestMin = plugged ? (int) ch[2] : -1;
        chargeDone = plugged && ch[3] == 2;
        if (plugged && plug != lastPlug) Log.w(TAG, "charge plug " + plug + " state " + (int) ch[3] + " kW " + chargeKw);
        lastPlug = plugged ? plug : 0;
        if (!plugged) dcStamped = false;
        boolean chargingNow = plugged && ch[3] == 1;
        if (chargingNow) chargingAt = SystemClock.elapsedRealtime();
        if (chargeWatch == null) {
            chargeWatch = Trips.ChargeWatch.load(getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getString(Trips.KEY_CHARGES_SEEN, ""));
        }
        boolean wasCharging = chargeWatch.prevCharging;
        if (chargeWatch.look(r.wall, chargingNow)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(Trips.KEY_CHARGES_SEEN, chargeWatch.save()).apply();
            if (chargingNow != wasCharging) Log.w(TAG, "charging " + (chargingNow ? "began" : "ended") + " (seen)");
        }
        chargeStops(r.wall, chargingNow, plugged ? (int) ch[3] : -1);
        if (fast && !dcStamped) {
            // Seen with our own eyes: the DC plug, or more than the car can take on AC. Once
            // per plug-in is enough to mark the charge.
            dcStamped = true;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putLong(KEY_DC_SEEN, r.wall).apply();
            Log.w(TAG, "fast charge seen: plug " + plug + ", " + chargeKw + " kW");
        }
        Trips.TestRun run = testRun(this);
        if (run.running() && run.update(r, dcPlug)) {
            saveTest(this);
            Log.w(TAG, "battery test: state " + run.state + " at " + r.soc + "%"
                    + (run.state == Trips.TestRun.FAILED ? " (" + run.reason + ")" : ""));
        }
        Trips.Trip done = tracker.update(r);
        final Trips.Trip parkedOn = tracker.idle;   // car on, went nowhere (#105)
        // even if dropped below as a ghost; a stored car-on spell too, else a restart in the
        // reset hold loads it back from trip-current.tsv and stores it a second time
        final boolean closed = done != null || parkedOn != null;
        tracker.idle = null;
        // Who drove: the driver when the car first moved. A switch after the notice at the start,
        // before driving off, still counts; a switch mid-trip doesn't move it.
        if (tracker.current != null && (tracker.current.driver == 0 || tracker.current.km < 0.3f)) {
            tracker.current.driver = Drivers.current(this);
        }
        tripNow = tracker.current == null ? null : tracker.current.copy();
        long now = SystemClock.elapsedRealtime();
        try {
            java.io.File all = new java.io.File(getFilesDir(), TRIPS_FILE);
            if (done != null) {
                java.util.List<Trips.Trip> stored = Trips.load(all);
                if (Trips.ghost(stored.isEmpty() ? null : stored.get(stored.size() - 1), done)) {
                    Log.w(TAG, "not a trip (odometer didn't move): " + done.km + " km, " + done.min + " min, odo "
                            + done.odoStart + " -> " + done.odoEnd);
                    done = null;
                }
            }
            if (parkedOn != null) {
                Trips.append(new java.io.File(getFilesDir(), PARKED_FILE), parkedOn);
                tripsVersion++;
                Log.w(TAG, "parked with the car on: " + parkedOn.min + " min, " + parkedOn.kwh + " kWh");
            }
            if (done != null) {
                Trips.append(all, done);
                tripsVersion++;
                Log.w(TAG, "trip done: " + done.km + " km, " + done.min + " min, " + done.kwh + " kWh");
                // A copy you can pull off the car (same folder as the car report).
                java.io.File ext = getExternalFilesDir(null);
                if (ext != null) {
                    Trips.exportCsv(Trips.load(all), new java.io.File(ext, "trips.csv"),
                            java.util.Calendar.getInstance());
                }
            }
            // Also when a trip just finished and nothing is in progress yet: the file then empties,
            // so a restart can't load the finished trip as current and store it a second time.
            if (closed || (tracker.current != null && now - lastTripSave >= SAVE_GAP_MS)) {
                Trips.saveCurrent(new java.io.File(getFilesDir(), TRIP_NOW_FILE), tracker.current);
                lastTripSave = now;
            }
        } catch (java.io.IOException e) {
            Log.w(TAG, "trip save failed: " + e);
        }
    }

    private final Runnable liveLoop = new Runnable() {
        @Override
        public void run() {
            if (!tripsVisible) return;
            tripTick();
            h.postDelayed(this, LIVE_MS);
        }
    };

    /** Start or stop the service to match the saved choices. */
    static void sync(Context c) {
        Intent i = new Intent(c, NagService.class);
        if (shouldRun(c)) {
            c.startForegroundService(i.setAction(ACTION_SYNC));
        } else {
            c.stopService(i);
        }
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(killKey(NAG_DMS), on).apply();
        sync(c);
    }

    static final String KEY_START_WIFI = "startup_wifi_ssid";
    private final StartupWifi startupWifi = new StartupWifi();
    private final Runnable startupWifiCheck = this::startupWifiTick;

    /** Car-wide and off by default. Names are used only through WifiManager, never in shell. */
    static String startupWifiSsid(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_START_WIFI, "");
    }

    static void setStartupWifiSsid(Context c, String name) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_START_WIFI, name == null ? "" : name).apply();
        c.startForegroundService(new Intent(c, NagService.class).setAction(ACTION_SYNC)
                .putExtra("startup_wifi_selection_changed", true));
    }

    private boolean startupWifiCurrent(String name, int token) {
        return startupWifi.current(token) && name.equals(startupWifiSsid(this));
    }

    private void startupWifiTick() {
        h.removeCallbacks(startupWifiCheck);
        String name = startupWifiSsid(this);
        if (name.isEmpty()) return;
        if (startupWifi.due() && wifiHeld() > 0) {
            h.postDelayed(startupWifiCheck, wifiHold.left(SystemClock.elapsedRealtime()) + 1);
            return;
        }
        long wait = startupWifi.next(adas.powerRaw() == AdasClient.POWER_ON_RAW,
                justUpdated(this), SystemClock.elapsedRealtime());
        if (wait > 0) h.postDelayed(startupWifiCheck, wait);
        else if (wait == 0) startupWifiBegin(name, startupWifi.generation());
    }

    /** One attempt per vehicle start, independent of the existing CarPlay/AA recovery policy. */
    private void startupWifiBegin(String name, int token) {
        final Context app = getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                if (!startupWifiCurrent(name, token) || adas.powerRaw() != AdasClient.POWER_ON_RAW) return;
                SavedWifi wifi = new SavedWifi(app);
                if (!wifi.enabled()) {
                    adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app),
                            "naglab@sealion7", 3000, false, 10_000, null);
                    if (!startupWifiCurrent(name, token) || adas.powerRaw() != AdasClient.POWER_ON_RAW) return;
                    long held = wifiHold.left(SystemClock.elapsedRealtime());
                    if (held > 0) {   // a phone switch began meanwhile
                        h.postDelayed(() -> startupWifiBegin(name, token), held);
                        return;
                    }
                    adb.shell(KeepWifi.SWITCH_ON);
                }
                h.post(() -> startupWifiJoin(name, token, 0));
            } catch (Exception e) {
                // No SSID in the report: network names can be personal.
                wifiNote("preferred-wifi: local debugging unavailable; check the background helper");
            } finally {
                if (adb != null) adb.close();
            }
        }, "naglab-startup-wifi").start();
    }

    private void startupWifiJoin(String name, int token, int attempt) {
        if (!startupWifiCurrent(name, token) || adas.powerRaw() != AdasClient.POWER_ON_RAW) return;
        long held = wifiHeld();
        if (held > 0) {
            h.postDelayed(() -> startupWifiJoin(name, token, attempt), held);
            return;
        }
        try {
            SavedWifi wifi = new SavedWifi(this);
            if (!wifi.enabled()) {
                if (attempt < 20) h.postDelayed(() -> startupWifiJoin(name, token, attempt + 1), 1000);
                else wifiNote("preferred-wifi: Wi-Fi did not become ready");
                return;
            }
            String result = wifi.request(name);
            wifiNote("preferred-wifi: " + result);
            if ("connection requested".equals(result)) h.postDelayed(() -> {
                if (!startupWifiCurrent(name, token)) return;
                try {
                    wifiNote(wifi.connected(name) ? "preferred-wifi: connection confirmed"
                            : "preferred-wifi: connection not confirmed; no further selection this drive");
                } catch (SecurityException e) { wifiNote("preferred-wifi: background Wi-Fi permission missing"); }
            }, 5000);
        } catch (SecurityException e) { wifiNote("preferred-wifi: no saved-network access; open the network list on the Start-up page again"); }
        catch (RuntimeException e) { wifiNote("preferred-wifi: Android refused saved-network access"); }
    }

    static final String KEY_KEEP_WIFI = "keep_wifi_on";
    private final KeepWifi keepWifi = new KeepWifi();
    /** Set from the phone switch's thread (phoneToDriver), read by every step here that touches Wi-Fi. */
    private final WifiHold wifiHold = new WifiHold();
    private boolean wifiHoldSaid;

    /** Handler thread: is Wi-Fi to be left alone now, and for how long (0 = no)? Noted once a hold. */
    private long wifiHeld() {
        long left = wifiHold.left(SystemClock.elapsedRealtime());
        if (left > 0 && !wifiHoldSaid) wifiNote("keep-wifi: a driver's phone is being connected, Wi-Fi left alone meanwhile");
        wifiHoldSaid = left > 0;
        return left;
    }
    /** On the handler thread: a look is under way / giving up has been logged for this drive. */
    private boolean wifiBusy, wifiGaveUpLogged;
    private final Runnable wifiCheck = this::keepWifiCheck;
    /** The last few Keep Wi-Fi lines, for the car report (#54: owners can't read the log). */
    static final java.util.ArrayDeque<String> wifiNotes = new java.util.ArrayDeque<>();
    private volatile String wifiLastSeen = "";

    static void wifiNote(String line) {
        Log.w(TAG, line);
        String stamp = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
        synchronized (wifiNotes) {
            wifiNotes.addLast(stamp + " " + line.replace("keep-wifi: ", ""));
            while (wifiNotes.size() > 12) wifiNotes.pollFirst();
        }
    }

    static boolean keepWifiOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_KEEP_WIFI, false);
    }

    static void setKeepWifiOn(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_KEEP_WIFI, on).apply();
        sync(c);
    }

    private boolean wifiIsOff() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            return wm != null && !wm.isWifiEnabled();
        } catch (Throwable t) {
            Log.w(TAG, "keep-wifi: WifiManager check failed: " + t.getMessage());
            return android.provider.Settings.Global.getInt(
                    getContentResolver(), android.provider.Settings.Global.WIFI_ON, 1) == 0;
        }
    }

    /**
     * On the handler thread, after the car's Wi-Fi went off: with CarPlay or Android Auto
     * connected, switch it back on through the car's debugging connection (#18). The rules,
     * and what this can't tell apart, are in KeepWifi. Never asks "Allow USB debugging?".
     */
    private void keepWifiCheck() {
        keepWifiCheck(false);
    }

    /** When this process loaded the service class (elapsedRealtime), for the car report. */
    static final long startedAt = SystemClock.elapsedRealtime();
    /** Sleeps seen with this process running (#53): elapsedRealtime vs uptimeMillis. */
    static final SleepGap sleeps = new SleepGap(SystemClock.elapsedRealtime(), SystemClock.uptimeMillis());
    /** Handler thread: when Keep Wi-Fi last asked the car whether a phone is connected. */
    private long lastWifiLook;

    /**
     * On the handler thread, from every poll and every Wi-Fi look. After a sleep long enough to
     * be the car parked (SleepGap), the app wakes up with last drive's Keep Wi-Fi memory: the
     * "car keeps switching it off, give up" from yesterday, a look that started last night.
     * The car was off, so start Keep Wi-Fi from nothing like any start (#53, Marcus: Android
     * Auto's Wi-Fi only failed after a night parked).
     */
    private void sleepCheck() {
        long slept = sleeps.look(SystemClock.elapsedRealtime(), SystemClock.uptimeMillis());
        if (slept <= 0) return;
        Log.w(TAG, "head unit slept " + SleepGap.span(slept) + " with the app running");
        D50fKeep.kick();
        keepWifi.reset();
        wifiJoin.reset();
        wifiGaveUpLogged = false;
        lastWifiLook = 0;
        // a wake from a night parked is a car start for "Join this Wi-Fi at start" too (#74)
        startupWifi.reset();
        h.removeCallbacks(startupWifiCheck);
        // and for Keep over phone maps: after a sleep like this the app never saw the car off
        hookTries.reset();
        carOn = false;   // until the next look says so
        if (keepWifiOn(this)) wifiNote("keep-wifi: car woke after " + SleepGap.span(slept) + " asleep -> starting fresh");
    }

    /**
     * From every poll: car on, Keep Wi-Fi on, Wi-Fi off and nobody has looked for a minute, so
     * look once (#53). Covers Wi-Fi already off before Android Auto connected (no "went off"
     * from Android then) and a look that ended before the phone showed. One look a minute at
     * most, and only while the car is on.
     */
    private void wifiNudge() {
        if (wifiBusy || !keepWifiOn(this) || !adas.isReady()) return;
        long now = SystemClock.elapsedRealtime();
        if (lastWifiLook != 0 && now - lastWifiLook < KeepWifi.NUDGE_MS) return;
        if (adas.powerRaw() != AdasClient.POWER_ON_RAW) return;
        if (!wifiIsOff() || wifiHeld() > 0) return;
        keepWifiCheck(true);
    }

    /** One line for the car report (#53), or null with the service not running. */
    static String wifiStateLine() {
        NagService s = self;
        return s == null ? null : s.wifiState();
    }

    /** One line for the car report. */
    String wifiState() {
        long now = SystemClock.elapsedRealtime();
        return keepWifi.state(now) + (lastWifiLook == 0 ? ", no look yet" : ", last look " + (now - lastWifiLook) / 1000 + " s ago");
    }

    private void keepWifiCheck(final boolean nudge) {
        if (!keepWifiOn(this) || wifiBusy) return;
        sleepCheck();
        if (!wifiIsOff()) {
            keepWifi.wifiOn();
            return;
        }
        long held = wifiHeld();
        if (held > 0) {   // the phone being connected needs the radio: look once that's over
            h.removeCallbacks(wifiCheck);
            h.postDelayed(wifiCheck, held);
            return;
        }
        wifiBusy = true;
        lastWifiLook = SystemClock.elapsedRealtime();
        final Context app = getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            long again = 0;
            boolean logGaveUp = false;
            try {
                // offerKey=false: never pop up "Allow USB debugging?" while driving
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, false, 10_000, null);
                String resumed = adb.shell(AutoOpen.RESUMED);
                KeepWifi.Look look = KeepWifi.look(adb.shell(KeepWifi.PROBE));
                boolean phone = KeepWifi.phoneLinked(resumed, look);
                long now = SystemClock.elapsedRealtime();
                long wait = wifiHold.left(now);   // a phone switch began while the car was asked
                long d = wait > 0 ? (nudge ? KeepWifi.QUIET : wait) : nudge ? keepWifi.nudge(now, phone) : keepWifi.decide(now, phone);
                String seen = (AutoOpen.phoneOnScreen(resumed) ? "phone on screen, " : "") + look;
                if (!seen.equals(wifiLastSeen)) {   // changes only: small log buffer
                    wifiLastSeen = seen;
                    wifiNote("keep-wifi: Wi-Fi off" + (nudge ? " (minute check)" : "") + ", " + seen
                            + " -> " + (phone ? "phone connected" : "no phone"));
                }
                if (d == KeepWifi.QUIET) {
                    // minute check, no phone, nothing owed: the next poll looks again in a minute
                } else if (d == KeepWifi.GO || d == KeepWifi.RESTORE) {
                    String out = adb.shell(KeepWifi.SWITCH_ON);
                    if (d == KeepWifi.GO) keepWifi.switchedOn(now);
                    h.post(() -> {   // #53: did it join a network after this?
                        wifiJoin.switchedOn(SystemClock.elapsedRealtime());
                        h.removeCallbacks(wifiJoinCheck);
                        h.postDelayed(wifiJoinCheck, 8_000L);
                    });
                    wifiNote((d == KeepWifi.GO
                            ? "keep-wifi: switched back on after CarPlay/AA turned it off"
                            : "keep-wifi: CarPlay/AA ended, Wi-Fi switched back on")
                            + (out == null || out.trim().isEmpty() ? "" : " -> " + out.trim().replace('\n', ' ')));
                } else if (d == KeepWifi.IDLE) {
                    wifiNote("keep-wifi: Wi-Fi off without CarPlay/AA -> leaving off");
                } else {
                    again = d;
                    logGaveUp = phone && keepWifi.gaveUp();
                    if (!phone && d == KeepWifi.SETTLE_MS) {
                        wifiNote("keep-wifi: CarPlay/AA gone, Wi-Fi back on in " + (d / 1000) + " s");
                    }
                }
            } catch (Throwable t) {
                // the minute check can hit the same failure every minute: note it once
                String err = "keep-wifi: local ADB failed: " + t.getMessage();
                if (!err.equals(wifiLastSeen)) {
                    wifiLastSeen = err;
                    wifiNote(err);
                }
            } finally {
                if (adb != null) adb.close();
                final long wait = again;
                final boolean gave = logGaveUp;
                h.post(() -> {
                    wifiBusy = false;
                    if (gave && !wifiGaveUpLogged) {
                        wifiGaveUpLogged = true;
                        wifiNote("keep-wifi: the car keeps switching Wi-Fi off (" + KeepWifi.MAX_IN_WINDOW
                                + " times), leaving it off until CarPlay/AA ends");
                    }
                    if (wait > 0) {
                        h.removeCallbacks(wifiCheck);
                        h.postDelayed(wifiCheck, wait);
                    }
                });
            }
        }, "naglab-keep-wifi").start();
    }

    // ---- Keep debugging on (AdbKeep). Looked at when the service starts, whenever the setting
    // changes (ContentObserver) and on every poll, so a car that switches debugging off at a
    // restart or after an update gets it straight back.
    private final AdbKeep adbKeep = new AdbKeep();
    private android.database.ContentObserver adbObserver;
    private final Runnable adbCheck = this::adbKeepCheck;
    private volatile boolean adbNoPermSaid;

    static boolean adbKeepOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(AdbKeep.KEY, true);
    }

    static void setAdbKeepOn(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(AdbKeep.KEY, on).apply();
        NagService s = self;
        if (s != null && on) s.h.post(s.adbCheck);
        sync(c);
    }

    static boolean adbPermitted(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static Integer adbFlag(Context c) {
        try {
            return android.provider.Settings.Global.getInt(c.getContentResolver(),
                    android.provider.Settings.Global.ADB_ENABLED);
        } catch (Throwable t) {
            return null;
        }
    }

    private void adbNote(String what) {
        Log.w(TAG, "keep-debugging: " + what);
        String stamp = new java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(AdbKeep.KEY_LAST, stamp + " " + what).apply();
    }

    /** On the handler thread. */
    private void adbKeepCheck() {
        long now = SystemClock.elapsedRealtime();
        boolean permitted = adbPermitted(this);
        Integer flag = adbFlag(this);
        if (!permitted && adbKeepOn(this) && flag != null && flag == 1) seedAdbGrant();
        long d = adbKeep.decide(adbKeepOn(this), flag, permitted, now);
        if (d == AdbKeep.NONE || d == AdbKeep.UNREADABLE) return;
        if (d == AdbKeep.NO_PERMISSION) {
            if (!adbNoPermSaid) {
                adbNoPermSaid = true;
                adbNote("debugging is off and this install can't switch it back on (no grant yet): switch it on by hand once");
                event(this, "debugging found off, no permission to switch it back on");
            }
            return;
        }
        if (d > 0) {
            h.removeCallbacks(adbCheck);
            h.postDelayed(adbCheck, d);
            return;
        }
        boolean wasFighting = adbKeep.fighting(now);
        boolean ok;
        try {
            ok = android.provider.Settings.Global.putInt(getContentResolver(),
                    android.provider.Settings.Global.ADB_ENABLED, 1);
        } catch (Throwable t) {
            adbNote("switching debugging back on failed: " + t.getMessage());
            return;
        }
        adbKeep.wrote(now);
        // What the setting reads straight after the write goes in the note and the event line:
        // a write that didn't stick is never called switched back on.
        Integer back = adbFlag(this);
        String note = "debugging was off: " + (ok && back != null && back == 1 ? "switched it back on (reads on)"
                : "tried to switch it back on (reads " + AdbKeep.reads(back) + ")");
        if (!wasFighting && adbKeep.fighting(now)) {
            note += "; the car keeps switching it off: one try every " + AdbKeep.BACKOFF_MS / 60_000 + " min from here";
        }
        adbNote(note);
        event(this, AdbKeep.wroteEvent(back));
        // adbd restarts after the switch: see whether the car's own debugging port answers
        // again (that's what the update, Open at start and the helper use), then let the helper
        // check come back round if its heartbeat stopped meanwhile.
        h.postDelayed(() -> new Thread(() -> {
            boolean open = false;
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new java.net.InetSocketAddress("127.0.0.1", 5555), 2000);
                open = true;
            } catch (Throwable ignored) {
            }
            Log.w(TAG, "keep-debugging: port 5555 " + (open ? "answers" : "does NOT answer") + " after switching it back on");
            String last = getSharedPreferences(PREFS, MODE_PRIVATE).getString(AdbKeep.KEY_LAST, "");
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(AdbKeep.KEY_LAST, last + (open ? "; port 5555 answers" : "; port 5555 doesn't answer")).apply();
        }, "naglab-adb-port").start(), 4_000);
        checkHelperLater(15_000);
    }

    private volatile boolean adbSeedTried;

    /** No grant yet but debugging is on (an in-app update from a build that didn't give it, or
     *  a manual install): give it ourselves through the car's own debugging port, once per run.
     *  Never offers our key, so no "Allow USB debugging?" pops up; an untrusted key just fails. */
    private void seedAdbGrant() {
        if (adbSeedTried) return;
        adbSeedTried = true;
        final Context app = getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, false, 10_000, null);
                String out = adb.shell(AdbKeep.grant(app.getPackageName()) + " 2>&1").trim();
                boolean ok = adbPermitted(app);
                Log.w(TAG, "keep-debugging: grant via local ADB -> " + (ok ? "granted" : "not granted " + out));
                if (ok) adbNoPermSaid = false;
            } catch (Throwable t) {
                Log.w(TAG, "keep-debugging: grant via local ADB failed: " + t.getMessage());
            } finally {
                if (adb != null) adb.close();
            }
        }, "naglab-adb-grant").start();
    }

    private void adbWatch() {
        try {
            adbObserver = new android.database.ContentObserver(h) {
                @Override
                public void onChange(boolean selfChange) {
                    h.removeCallbacks(adbCheck);
                    h.postDelayed(adbCheck, 500);
                }
            };
            getContentResolver().registerContentObserver(
                    android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.ADB_ENABLED),
                    false, adbObserver);
        } catch (Throwable t) {
            Log.w(TAG, "keep-debugging: can't watch the setting: " + t.getMessage());
        }
        h.post(adbCheck);
    }

    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION.equals(i.getAction())) {
                int st = i.getIntExtra(android.net.wifi.WifiManager.EXTRA_WIFI_STATE, -1);
                if (st == android.net.wifi.WifiManager.WIFI_STATE_DISABLED && keepWifiOn(c)) {
                    // The state as it stood when we started listening, right after an update:
                    // that's us restarting mid-drive, not a phone taking the radio.
                    if (isInitialStickyBroadcast() && justUpdated(c)) return;
                    h.removeCallbacks(wifiCheck);
                    h.postDelayed(wifiCheck, 1500L);
                }
                return;
            }
            Log.w(TAG, "wake event " + i.getAction());
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                // The screen going dark is not always the car switching off (the screen-off
                // button mid-drive), and the seats are set once per start. So only arm them
                // for the next start when the car really reads off. A real power-off also kills
                // the app (a fresh process is armed), and every poll checks the same thing.
                h.post(() -> {
                    if (!adas.isReady()) return;
                    int power = adas.powerRaw();
                    // The same re-arming the poll does when it finds the car off (it used to
                    // be a shorter list here, and each new once-per-start thing had to be
                    // remembered in both places).
                    // Confirmed off only (PowerGate); the poll keeps looking after this one.
                    if (powerGate.off(power, AdasClient.POWER_ON_RAW, adas.speed(), SystemClock.elapsedRealtime())) carOff(power);
                });
                return;
            }
            checkHelperLater(20_000);
            D50fKeep.kick();
            h.post(new Runnable() {
                @Override
                public void run() {
                    // The screen often comes on a few seconds before power reads on, and the
                    // poll already waiting was on the 60 s parked cadence: a start was only seen
                    // up to a minute later (15 Dec: Hot day start 47 s after the screen). Restart
                    // the poll and look every 2 s for a while, like the watchdog's kick does.
                    long now = SystemClock.elapsedRealtime();
                    h.removeCallbacks(poll);
                    fastUntil = now + FAST_WINDOW_MS;
                    wakeUntil = now + WAKE_WINDOW_MS;
                    poll.run();
                }
            });
        }
    };

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            tick();
            long now = SystemClock.elapsedRealtime();
            long next = now < wakeUntil ? WAKE_POLL_MS : now < fastUntil ? FAST_POLL_MS : SLOW_POLL_MS;
            h.postDelayed(this, next);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        installCrashHook(this);
        Lang.apply(this);
        loadDmsMode(this);
        loadLaneMode(this);
        if (justUpdated(this)) Log.w(TAG, "first run after an install: the car being on now is not a start");
        new java.io.File(getFilesDir(), OLD_TICKS_FILE).delete();
        EventLog.drop(getFilesDir(), PhoneFollow.OLD_LOG);   // exp20's phone lines named the phones
        D50fKeep.start(this);   // Sealion 5 only, and only when he turned it on
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Nag Killer",
                NotificationManager.IMPORTANCE_MIN));
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Nag Killer")
                .setContentText(Words.t("svc_running"))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(1, n);

        thread = new HandlerThread("naglab");
        thread.start();
        h = new Handler(thread.getLooper());
        client = new DmsClient(this, this);
        lightNote = lightNoteIn(this);
        lightHand = handover(this, CabinLight.Handover.KEY_COLOUR);
        brightHand = handover(this, CabinLight.Handover.KEY_BRIGHT);
        fxHand = handover(this, CabinLight.Handover.KEY_FX);
        adas = new AdasClient(this);
        adas.connect();
        handOverHelper();
        final Context appC = getApplicationContext();
        h.post(() -> {
            carId(appC);                              // made at the first start (0.10.23)
            softwareCheck(appC, CarReport.bydSoftware());  // an OTA update since the last start?
        });

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION);
        registerReceiver(wake, f);
        // BYD's pull-down panel and its pop-ups (PanelCover): the mini window steps aside while
        // either is up
        IntentFilter panelF = new IntentFilter(PanelCover.ACTION);
        for (String a : PanelCover.POPUPS) panelF.addAction(a);
        registerReceiver(panelRx, panelF);   // main thread: the cards go at once, whatever else is running
        frontThread = new HandlerThread("naglab-front");
        frontThread.start();
        frontH = new Handler(frontThread.getLooper());

        quick = new QuickButton(this, new QuickButton.Action() {
            @Override
            public void killAll() {
                killButtonSet("quick button", true);
            }
        });
        drivers = new DriverOverlay(this, who -> switchDriver(this, who, "driver button"));
        syncOverlays();

        running = true;
        self = this;
        frontH.postDelayed(frontLoop, 2_500);
        fastUntil = SystemClock.elapsedRealtime() + FAST_WINDOW_MS;
        Log.w(TAG, "service created");
        h.post(this::checkBootReceiver);
        Live.stats.load(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LIVE_STATS, null));
        h.postDelayed(energyLoop, 5_000);
        h.removeCallbacks(driverLook);   // syncOverlays posted it before the service counted as running
        h.postDelayed(driverLook, 2_500);
        if (dashWanted(this)) h.postDelayed(dashLoop, 3_000);
        if (miniWanted(this)) h.postDelayed(miniLoop, 3_000);
        if (cardWanted(this)) h.postDelayed(comfortLoop, 3_500);
        h.postDelayed(preheatLoop, 4_000);
        h.post(this::navAfterRestart);
        adbWatch();
    }

    /** The screen restarted soon after an ask for Full that the car hadn't confirmed (seen once,
     *  9CR8SX, maybe the driver's own restart): say so in the event log, with what it reads now. */
    private void navAfterRestart() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        long at = p.getLong(KEY_NAV_FAIL_AT, 0);
        if (at == 0) return;
        long ago = System.currentTimeMillis() - at, up = SystemClock.elapsedRealtime();
        p.edit().remove(KEY_NAV_FAIL_AT).apply();
        if (ago < 0 || ago > 10 * 60_000L || up > 5 * 60_000L || up > ago) return;   // not a restart after it
        int nav = navNow();
        event(this, "live dash: screen restarted " + (ago - up) / 1000 + " s after the unconfirmed ask for full; navigation display now "
                + (nav == Integer.MIN_VALUE ? "?" : nav + " " + Live.navWord(nav)));
    }

    // ---- The mini window (#53): see LiveMini. Twice a second while it's wanted.
    static final String KEY_LIVE_MINI = "live_mini";
    private static final long MINI_MS = 500;
    private LiveMini mini;
    private int miniTicks;
    /** The drive mode as the mini window last read it (every 2 s). */
    private int miniMode = Integer.MIN_VALUE;
    private float[] miniCharge;
    private float miniRecent = Float.NaN;
    private int miniSoc = -1;
    private boolean miniFailed;
    /** Mini window only while the car's home screen is in front (#53, on unless switched off). */
    static final String KEY_MINI_HOME = "live_mini_home";
    private int usageAsks;
    private long usageAskedAt = -120_000;

    static boolean miniHomeOnly(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_MINI_HOME, true);
    }

    static void setMiniHomeOnly(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MINI_HOME, on).apply();
        Log.w(TAG, "mini window: home screen only " + on);
    }

    /** Usage access, for "Home screen only": given by the shell through the car's debugging
     *  connection (the helper's grants give it too, at each helper start). At most three tries a
     *  run, a minute apart. Handler thread; the connection itself on its own thread. */
    private void askUsage() {
        long now = SystemClock.elapsedRealtime();
        if (usageAsks >= 3 || now - usageAskedAt < 60_000) return;
        usageAsks++;
        usageAskedAt = now;
        final Context app = getApplicationContext();
        new Thread(() -> {
            AdbLocal a = null;
            try {
                a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7", 3000,
                        false, 0, () -> { });
                a.shell("appops set " + app.getPackageName() + " GET_USAGE_STATS allow 2>&1");
                Log.w(TAG, "mini window: usage access asked for");
            } catch (Throwable t) {
                Log.w(TAG, "mini window: usage access not given: " + t);
            } finally {
                if (a != null) {
                    try {
                        a.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "naglab-usage").start();
    }

    /** The Live page is on screen (set by LiveActivity). The mini window stays out of the app. */
    static volatile boolean liveOpen;
    /** The last figures, so the mini window is back at once and not after the next round of readings. */
    private volatile LiveMini.Data miniLast;

    // ---- The home screen's cards step aside (HomeCards has the rules)
    private final HomeCards cards = new HomeCards();
    private HandlerThread frontThread;
    private Handler frontH;
    private final Runnable frontLoop = new Runnable() {
        private Foreground fg;   // its own: Foreground is for one thread

        @Override
        public void run() {
            if (!running) return;
            Context c = NagService.this;
            boolean miniHome = miniWanted(c) && miniHomeOnly(c), driver = Drivers.buttonMode(c) == DriverStart.BUTTON_HOME;
            if (!miniHome && !cardWanted(c) && !driver) {
                frontH.postDelayed(this, 1_000);
                return;
            }
            if (fg == null) fg = new Foreground(c);
            if (!fg.allowed()) h.post(NagService.this::askUsage);
            long at = SystemClock.elapsedRealtime();
            final String front = fg.front(System.currentTimeMillis()), home = fg.home();
            if (cards.look(front, home, at)) mainH.post(() -> {
                if (!running) return;
                cardsAside();
                if (drivers != null && Drivers.buttonMode(NagService.this) == DriverStart.BUTTON_HOME) drivers.front(front, home);
            });
            frontH.postDelayed(this, cards.next(SystemClock.elapsedRealtime()));
        }
    };

    /** From a card: a finger came down somewhere else on the screen, so an app may be opening. */
    static void touchedOutside() {
        NagService s = self;
        if (s == null || s.frontH == null) return;
        s.cards.touched(SystemClock.elapsedRealtime());
        s.frontH.post(() -> {   // on its own thread, as now() below
            s.frontH.removeCallbacks(s.frontLoop);
            s.frontH.postDelayed(s.frontLoop, HomeCards.QUICK_MS);
        });
    }

    private boolean cardHidden(boolean homeOnly) {
        long now = SystemClock.elapsedRealtime();
        return cards.hidden(homeOnly, uiOpen || liveOpen, panel.down(now), now);
    }

    /** Main thread: each card away or back now, with what it last showed. */
    private void cardsAside() {
        if (!running) return;
        if (cardHidden(miniHomeOnly(this))) {
            if (mini != null) mini.hide();
        } else if (mini != null && miniLast != null && miniWanted(this) && (mini.showing() || mini.show())) {
            mini.update(miniLast);
        }
        if (cardHidden(true)) {
            if (comfort != null) comfort.hide();
        } else if (comfort != null && !comfort.showing() && cardWanted(this)) {
            now(comfortLoop);
        }
    }

    /** Runs one of the handler thread's loops now, from any thread. Taken off and run on that
     *  thread: from outside, one that is running just then has nothing queued to take off, and
     *  puts itself back beside the new one. */
    private void now(Runnable loop) {
        h.post(() -> {
            h.removeCallbacks(loop);
            loop.run();
        });
    }


    static boolean miniWanted(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_LIVE_MINI, false);
    }

    static void setMini(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_LIVE_MINI, on).apply();
        Log.w(TAG, "mini window: " + (on ? "wanted" : "not wanted"));
        NagService s = self;
        if (s != null) {
            s.now(s.miniLoop);
        } else if (on) {
            sync(c);
        }
    }

    private final Runnable miniLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (!miniWanted(NagService.this)) {
                mainH.post(() -> {
                    if (mini != null) mini.hide();
                });
                return;
            }
            final LiveMini.Data d = new LiveMini.Data();
            d.ps = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(Live.KEY_PS, false);
            d.style = dashStyle(NagService.this);
            // its own reading: dashMode only moves while Live on the dash is on, and with the dash
            // switched off it kept the last mode for good (pama84, #53, 19 Dec: always Sport)
            d.mode = miniMode != Integer.MIN_VALUE ? miniMode : energyMode;
            d.awd = Live.awd(dashDrive, dashMotor, Live.drive.peakOut);
            try {
                if (adas.isReady()) {
                    d.kw = Live.drive(adas.powerShared());
                    if (miniTicks++ % 4 == 0 || miniCharge == null) {
                        miniCharge = adas.readCharge();
                        miniMode = adas.driveMode();
                        d.mode = miniMode != Integer.MIN_VALUE ? miniMode : energyMode;
                        float[] l = adas.readLive();
                        miniRecent = l == null ? Float.NaN : l[2];
                        miniSoc = adas.socNow();
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "mini read: " + t);
            }
            float[] ch = miniCharge;
            d.charging = ch != null && Live.charging((int) ch[0]);
            if (ch != null && d.charging && (int) ch[3] == 1) d.chargeKw = ch[1];
            if (ch != null) d.rest = (int) ch[2];
            Trips.Reading r = live;
            d.soc = miniSoc >= 0 ? miniSoc : r == null ? -1 : r.soc;
            d.real = r == null ? -1 : realRangeKm(NagService.this);
            float drive100;
            synchronized (Live.drive) {   // the car's trip counter when usable, as the dash (#89)
                drive100 = Live.driveUse(tripNow, Live.drive.km, Live.drive.outKwh, Live.drive.inKwh).per100;
            }
            // this drive's use once it has a kilometre behind it, the car's recent use before that
            d.per100 = drive100 >= 0 ? drive100 : miniRecent;
            d.perHour = Float.isNaN(d.chargeKw) ? -1 : Live.kmPerHour(d.chargeKw, miniRecent);
            d.preheat = preheatShown;
            miniLast = d;
            // Not over the app's own screens (#53) or another app: asked when it's drawn, the
            // readings above take a moment
            mainH.post(() -> {
                if (!running) return;
                if (cardHidden(miniHomeOnly(NagService.this))) {
                    if (mini != null) mini.hide();
                    return;
                }
                if (mini == null) mini = new LiveMini(NagService.this);
                if (!mini.showing() && !mini.show()) {
                    if (!miniFailed) event(NagService.this, "mini window: " + mini.why);
                    miniFailed = true;
                    return;
                }
                miniFailed = false;
                mini.update(d);
            });
            h.postDelayed(this, MINI_MS);
        }
    };

    // ---- Comfort buttons on the home screen (#86): see Comfort and ComfortCard. Shown where the
    // mini window would be with "Home screen only" on: the car's home screen, never over the
    // app's own pages or BYD's pulled-down panel. The car is read every 2 s while it's up; a tap
    // writes, then reads back 1.2 s later and logs whether the car took it.
    static final String KEY_COMFORT = "comfort_card";
    private static final long COMFORT_MS = 500, COMFORT_READ_MS = 2_000, COMFORT_BACK_MS = 1_200;
    private static final String[] COMFORT_LOG = {"driver seat heat", "driver seat fan", "wheel heat",
            "passenger seat heat", "passenger seat fan", "tow mode"};
    private ComfortCard comfort;
    /** The car's last readings per button (Comfort.UNKNOWN = none). Handler thread. */
    private final int[] comfortLevel = {-1, -1, -1, -1, -1, -1};
    /** A part this car answers 0 for (no seat fans on this trim): no button. */
    private final boolean[] comfortGone = new boolean[Comfort.KINDS], comfortSeen = new boolean[Comfort.KINDS];
    private final Comfort.Pending comfortPending = new Comfort.Pending();
    private long comfortReadAt = -COMFORT_READ_MS;
    private boolean comfortFailed, comfortWheelAsked;

    static boolean comfortWanted(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_COMFORT, false);
    }

    /** #49: a Tow button on the home screen card (the card shows with it alone when the comfort
     *  buttons are off). */
    static boolean towCard(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(RackMode.KEY_CARD, false);
    }

    static void setTowCard(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(RackMode.KEY_CARD, on).commit();
        Log.w(TAG, "tow button on the home screen: " + (on ? "wanted" : "not wanted"));
        NagService s = self;
        if (s != null) s.now(s.comfortLoop);
        else if (on) sync(c);
    }

    /** The home screen card is up for the comfort buttons, the Tow button, or both. */
    static boolean cardWanted(Context c) {
        return comfortWanted(c) || towCard(c);
    }

    static void setComfort(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_COMFORT, on).apply();
        Log.w(TAG, "comfort buttons: " + (on ? "wanted" : "not wanted"));
        NagService s = self;
        if (s != null) {
            s.now(s.comfortLoop);
        } else if (on) {
            sync(c);
        }
    }

    /** Reads every button from the car. Handler thread. */
    private void comfortRead() {
        comfortSeat(Comfort.D_HEAT, adas.readSetting("getSeatHeatingStateDriver"));
        comfortSeat(Comfort.D_FAN, adas.readSetting("getSeatVentilatingState"));
        comfortSeat(Comfort.P_HEAT, adas.readSetting("getSeatHeatingNotL1PState"));
        comfortSeat(Comfort.P_FAN, adas.readSetting("getSeatVentilatingNotL1PState"));
        if (hasWheelHeat(this) || !comfortWheelAsked) {
            comfortWheelAsked = true;
            int st = adas.readSetting("getSteeringWheelHeatingState");
            if (Seats.fitted(st, 2) > 0 && !hasWheelHeat(this)) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_HAS_WHEEL, true).apply();
                Log.w(TAG, "comfort buttons: heated steering wheel fitted (car says " + st + ")");
            }
            comfortLevel[Comfort.WHEEL] = Comfort.wheel(st, st == 2 ? adas.readSetting("getSteeringWheelHeatingGear") : -1);
        }
        comfortReadAt = SystemClock.elapsedRealtime();
    }

    private void comfortSeat(int kind, int raw) {
        comfortLevel[kind] = Comfort.seat(raw);
        // a 0 just after a wake on a car whose seat answered before is not "not fitted"
        if (comfortLevel[kind] >= 0) comfortSeen[kind] = true;
        comfortGone[kind] = !Comfort.fitted(raw) && !comfortSeen[kind];
    }

    /** The buttons this car gets, left to right. */
    private int[] comfortOrder(boolean left) {
        int[] all = Comfort.order(left, hasWheelHeat(this));
        int n = 0;
        for (int k : all) if (!comfortGone[k]) n++;
        int[] o = new int[n];
        int i = 0;
        for (int k : all) if (!comfortGone[k]) o[i++] = k;
        return Comfort.withTow(o, comfortWanted(this), towCard(this));
    }

    private int[] comfortShown() {
        int[] lv = new int[Comfort.KINDS];
        for (int k = 0; k < Comfort.TOW; k++) lv[k] = comfortPending.shown(k, comfortLevel[k]);
        lv[Comfort.TOW] = rackOn(this) ? 1 : 0;
        return lv;
    }

    /** A tap on the card (from the main thread). Handler thread from here. */
    private void comfortTap(final int kind) {
        if (kind == Comfort.TOW) {   // on for this drive, or off again; the card shows it at once
            boolean on = !rackOn(this);
            setRack(this, on);
            event(this, "tow mode switched " + (on ? "on" : "off") + " from the home screen button");
            comfortDraw();
            return;
        }
        final int ask = comfortPending.next(kind, comfortLevel[kind]);
        if (ask == Comfort.UNKNOWN) {
            // no reading: nothing is sent, the car is read again at once
            event(this, "comfort: " + COMFORT_LOG[kind] + " tapped with no reading, read again");
            comfortReadAt = -COMFORT_READ_MS;
            h.removeCallbacks(comfortLoop);
            h.post(comfortLoop);
            return;
        }
        comfortPending.sent(kind, ask);
        comfortDraw();
        int r;
        try {
            switch (kind) {
                case Comfort.D_HEAT: r = adas.setSeatHeat(true, ask); break;
                case Comfort.D_FAN: r = adas.setSeatFan(true, ask); break;
                case Comfort.P_HEAT: r = adas.setSeatHeat(false, ask); break;
                case Comfort.P_FAN: r = adas.setSeatFan(false, ask); break;
                default: r = adas.setSteeringWheelHeat(ask); break;
            }
        } catch (Throwable t) {
            r = Integer.MIN_VALUE;
            Log.w(TAG, "comfort write: " + t);
        }
        final int wrote = r;
        h.postDelayed(() -> {
            if (!running) return;
            try {
                comfortRead();   // all of them: heat on can switch the same seat's fan off
            } catch (Throwable t) {
                Log.w(TAG, "comfort read: " + t);
            }
            int back = comfortLevel[kind];
            int v = Comfort.verdict(ask, back);
            event(this, "comfort: " + COMFORT_LOG[kind] + " " + ask + " (" + (v == Comfort.TOOK ? "took"
                    : v == Comfort.DIDNT_TAKE ? "didn't take, car reads " + back : "no reading back") + ", write " + wrote + ")");
            comfortPending.answered(kind);
            comfortDraw();
        }, COMFORT_BACK_MS);
    }

    /** Puts what the buttons show on the card. Handler thread. */
    private void comfortDraw() {
        final boolean left = LiveActivity.sideLeft(this);
        final int[] order = comfortOrder(left), lv = comfortShown();
        mainH.post(() -> {
            if (comfort != null) comfort.update(order, lv, left);
        });
    }

    private void comfortReadDue(boolean hidden) {
        try {
            if (!hidden && adas.isReady() && SystemClock.elapsedRealtime() - comfortReadAt >= COMFORT_READ_MS) comfortRead();
        } catch (Throwable t) {
            Log.w(TAG, "comfort read: " + t);
        }
    }

    private final Runnable comfortLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (!cardWanted(NagService.this)) {
                mainH.post(() -> {
                    if (comfort != null) comfort.hide();
                });
                return;
            }
            boolean off = cardHidden(true);
            boolean seats = comfortWanted(NagService.this);
            boolean first = seats && comfortReadAt < 0;   // not read yet: which buttons this car has isn't known
            if (first) comfortReadDue(off);
            final boolean left = LiveActivity.sideLeft(NagService.this);
            final int[] order = comfortOrder(left), lv = comfortShown();
            mainH.post(() -> {
                if (!running) return;
                if (cardHidden(true)) {
                    if (comfort != null) comfort.hide();
                    return;
                }
                if (comfort == null) comfort = new ComfortCard(NagService.this, k -> h.post(() -> comfortTap(k)));
                if (!comfort.showing() && !comfort.show(order, lv, left)) {
                    if (!comfortFailed) event(NagService.this, "comfort buttons: " + comfort.why);
                    comfortFailed = true;
                    return;
                }
                comfortFailed = false;
                comfort.update(order, lv, left);
            });
            // after the card is up, so it doesn't wait for the car; what's new shows with the next look
            if (!first && seats) comfortReadDue(off);
            h.postDelayed(this, COMFORT_MS);
        }
    };

    // ---- Live on the dash (#53, test): see LiveDash. Four readings a second while it's wanted;
    // it comes down by itself when the car stops answering for 10 s, and goes back up after.
    static final String KEY_LIVE_DASH = "live_dash";
    private static final long DASH_MS = 100, DASH_LOST_MS = 10_000, DASH_RETRY_MS = 10_000;
    private volatile LiveDash dash;
    private float dashPer100 = Float.NaN;
    private volatile boolean dashLong;
    private volatile boolean dashMedia;
    private volatile DashMedia.Track dashTrack;
    /** Which map the dash is showing for navigation: 0 none (BYD's map, no route), 1 BYD's own
     *  navigation, 2 CarPlay, 3 Android Auto (BYDAutoInstrumentDevice MAP_TYPE_*). 1 stays set
     *  after a BYD route has ended (17 Dec), so it can't tell us a route is running: ours shows
     *  at 0 and 1 (covering BYD's map, route or not) and steps aside for CarPlay/Android Auto. */
    private static volatile int dashFocus;
    static final String FOCUS_KEY = "moet_extension_navi_focus_map";
    /** The dash's navigation display as last read (Live.NAV_MODE_KEY: 1 off .. 4 full),
     *  MIN_VALUE when the car doesn't keep it. Only read: a change goes in the log. */
    private int dashNav = Integer.MIN_VALUE;
    /** The car gave a power reading within the last DASH_LOST_MS. */
    private static volatile boolean dashCarOk;
    /** When dashLoop last read the car's trip counter (#89); elapsedRealtime. */
    private long dashTripAt = -DASH_TRIP_MS;
    private static final long DASH_TRIP_MS = 10_000;
    /** The last try to put the picture up failed: said once in the event log, not every try. */
    private boolean dashFailed;
    /** This start's fresh picture has been seen to (dashAtStart); armed again in carOff. */
    private boolean dashDone;
    private int dashTicks, dashMode = Integer.MIN_VALUE, dashRegen = Integer.MIN_VALUE, dashReal = -1, dashSoc = -1;
    /** AdasClient.driveConfig and the motor-speed reading, for Live.awd. */
    private int dashDrive = Integer.MIN_VALUE;
    private float dashMotor = Float.NaN;
    private long dashOkAt = -1;
    /** Written on the main thread (where the window lives), read by the loop. */
    private volatile long dashTriedAt = -DASH_RETRY_MS;

    /** #53: on two EU cars the dash's map area stays empty until BYD's navigation has been
     *  opened on the screen once, though it's running and the display is on Full (car report
     *  EGPQ5R, 18 Dec). With this on, each start opens it for a moment and goes back. Off by
     *  default: the owner's car doesn't need it. */
    static final String KEY_NAV_WAKE = "live_dash_open_nav";   // not live_dash_nav_*: SettingsFile skips those
    static final long NAV_WAKE_AFTER_MS = 4_000;
    /** Which set of BYD navigation tries is the current one: one more at each start that asks
     *  for them (dashAtStart) and each time the car reads off (carOff), so a set begun earlier
     *  can tell it has been overtaken. Handler thread writes. */
    private static volatile int startNo;

    /** The dash compares this drive with the car's lifetime average instead of recent use
     *  (#53, syonius 20 Dec). Off = recent, as before. */
    static final String KEY_DASH_LONG = "live_dash_long_term";

    static boolean dashLongOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DASH_LONG, false);
    }

    static void setDashLong(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DASH_LONG, on).apply();
        Log.w(TAG, "dash: compare with long-term use " + on);
    }

    /** Live on the dash stays up over the phone's map while CarPlay or Android Auto navigates.
     *  Off by default: the turn-by-turn on the dash is what most drivers want there. */
    static final String KEY_DASH_OVER = "live_dash_over_phone";
    private final HookTries hookTries = new HookTries();

    static boolean dashOverOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DASH_OVER, false);
    }

    static void setDashOver(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DASH_OVER, on).apply();
        Log.w(TAG, "dash: keep over phone maps " + on);
        NagService s = self;
        if (s != null) s.hookTries.reset();
        if (!on) dropHook(c);
    }

    /** The car read on at the last look (startTick); false until it has. */
    private volatile boolean carOn;
    private long hookNoPermAt = -HookTries.FIRST_MS;
    private boolean hookNoPermSaid;

    /** Takes our accessibility service out of Android's list. Not on the Sealion 5, where it is
     *  the boot hook (HelperScript.a11yWant). */
    private static void dropHook(Context c) {
        if (!D50fTest.here() && adbPermitted(c)) hookList(c, false);
    }

    /** Is our accessibility service in Android's list? */
    static boolean hookListed(Context c) {
        String was = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services");
        return Live.accessListed(was, c.getPackageName(), "NagAccess");
    }

    /** Our accessibility service in or out of Android's list; the others stay. Does nothing when
     *  the list can't be read (a failed read is not an empty list). */
    private static boolean hookList(Context c, boolean in) {
        try {
            android.content.ContentResolver cr = c.getContentResolver();
            String was = android.provider.Settings.Secure.getString(cr, "enabled_accessibility_services");
            String now = Live.accessList(was, c.getPackageName(), "NagAccess", in);
            if (!now.equals(was == null ? "" : was)) {
                android.provider.Settings.Secure.putString(cr, "enabled_accessibility_services", now);
            }
            if (in) android.provider.Settings.Secure.putInt(cr, "accessibility_enabled", 1);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "dash: accessibility list: " + t);
            return false;
        }
    }

    /** Handler thread, from dashLoop with "keep over phone maps" on: get the service connected.
     *  BYD's force-stop at every power-off takes it out of the list, so this runs at each start.
     *  When, and what to do with the list: HookTries. NagAccess logs each connect and drop. */
    private void wantHook(long now) {
        NagAccess there = NagAccess.self;
        if (there != null) {
            hookTries.connected(now - there.since);
            return;
        }
        if (!carOn) return;
        if (!hookPermitted(now)) return;
        int step = hookTries.step(now, carOn, hookListed(this));
        if (step == HookTries.NOTHING) return;
        if (step == HookTries.TAKE_OUT) {
            hookList(this, false);   // back in GAP_MS from now
            return;
        }
        boolean ok = hookList(this, true);
        int n = hookTries.tries();
        event(this, "live dash over phone maps: " + (ok ? "service asked for" : "couldn't ask for the service")
                + ", try " + n + (n == HookTries.MOST ? ", the last until the next start"
                : ", next in " + HookTries.wait(n) / 1000 + " s if it isn't there"));
    }

    /** Looked at every 10 s while it's missing: it writes nothing and costs no try, so the switch
     *  works within seconds of the permission coming (an installer run, the helper's start). */
    private boolean hookPermitted(long now) {
        if (now - hookNoPermAt < HookTries.FIRST_MS) return false;
        if (adbPermitted(this)) return true;
        hookNoPermAt = now;
        if (!hookNoPermSaid) {
            hookNoPermSaid = true;
            event(this, "live dash over phone maps: no permission yet (WRITE_SECURE_SETTINGS), asking through debugging");
            seedAdbGrant();
        }
        return false;
    }

    /** Optional Now Playing media card in the right wing of Live on the dash (#114). Off by default. */
    static final String KEY_DASH_MEDIA = "live_dash_media";

    static boolean dashMediaOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DASH_MEDIA, false);
    }

    static void setDashMedia(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DASH_MEDIA, on).apply();
        Log.w(TAG, "dash: show Now Playing media " + on);
    }

    /** The side camera in the dash's side panel while he indicates, in D (#101). Off by default. */
    static final String KEY_SIDE_CAM = "live_dash_side_cam";
    private final SideCamPlan camPlan = new SideCamPlan();
    private SideCam sideCam;
    private volatile boolean camOn;
    private static volatile int camPreview = SideCamPlan.NONE;
    private static volatile long camPreviewUntil;

    static boolean sideCamOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_SIDE_CAM, false);
    }

    static void setSideCam(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_SIDE_CAM, on).apply();
        event(c, "side camera on the dash: switched " + (on ? "on" : "off"));
        NagService s = self;
        if (s != null) s.h.post(() -> {
            if (s.sideCam != null) s.sideCam.forgive();
        });
    }

    /** Shows one side's camera on the dash for 20 s, in P only and only with the switch on, to
     *  check which is which. */
    static void previewSideCam(int side) {
        camPreview = SideCamPlan.previewSide(side);
        camPreviewUntil = SystemClock.elapsedRealtime() + 20_000;
        // no fresh tries from here: any app can send this, and a camera that gave up would be
        // started again and again. The switch and a car start give them.
    }

    static String sideCamLine(Context c) {
        return (sideCamOn(c) ? "on" : "off") + ", " + SideCam.report();
    }

    /** Dash loop thread, ten times a second: runs the cameras in D while Live is on the dash,
     *  and says in d which side to show. */
    private void camTick(LiveDash.Data d, long now) {
        boolean dashUp = dash != null && dash.showing();
        if (!camOn || !dashUp || Trips.CAR != CarModel.SEALION_7) {
            if (sideCam != null) sideCam.tick(false, -1);
            camPlan.cameras(Integer.MIN_VALUE, now);
            return;
        }
        int gear = adas.isReady() ? adas.gear() : Integer.MIN_VALUE, side;
        boolean run;
        if (SideCamPlan.preview(camOn, camPreview, gear, now, camPreviewUntil)) {
            run = true;
            side = camPreview;
        } else {
            run = camPlan.cameras(gear, now);
            side = camPlan.show(run ? adas.readBody("getTurnLightState") : Integer.MIN_VALUE, run, now);
        }
        d.camSide = side;
        d.camInput = SideCamPlan.input(side);
        if (sideCam == null) {
            if (!run) return;
            sideCam = new SideCam(this, () -> {
                LiveDash l = dash;
                if (l != null) l.frame();
            });
        }
        sideCam.tick(run, d.camInput);
    }

    static boolean navWakeOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_NAV_WAKE, false);
    }

    static void setNavWake(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_NAV_WAKE, on).apply();
        Log.w(TAG, "dash: open BYD navigation at start " + on);
    }

    /** The car's debugging switch as Android has it (NavWake.DEBUG_*). Any thread. */
    static int debugging(Context c) {
        try {
            return NavWake.debuggingOf(android.provider.Settings.Global.getInt(c.getContentResolver(),
                    NavWake.DEBUG_SETTING, Integer.MIN_VALUE));
        } catch (Throwable t) {
            return NavWake.DEBUG_UNKNOWN;
        }
    }

    /** Open BYD navigation for a moment, then put back what was in front: NavWake has the
     *  checks and the tries (the car's debugging often doesn't answer at a start, 25 Dec). One
     *  line in the event log at the end, however many tries; each try goes to logcat. start =
     *  startNo when this was asked for. Not on the main thread. */
    static void navWake(Context c, final int start) {
        final Context app = c.getApplicationContext();
        String what;
        try {
            what = new NavWake(new NavWake.Car() {
                @Override
                public NavWake.Link connect() throws Exception {
                    final AdbLocal a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7", 3000,
                            false, 10_000, () -> { });
                    return new NavWake.Link() {
                        @Override
                        public String run(String cmd) throws Exception {
                            return a.shell(cmd);
                        }

                        @Override
                        public void close() {
                            a.close();
                        }
                    };
                }

                @Override
                public int debugging() {
                    return NagService.debugging(app);
                }

                @Override
                public long sinceBootMs() {
                    return SystemClock.elapsedRealtime();
                }

                @Override
                public boolean over() {
                    return !running || startNo != start;
                }

                @Override
                public boolean switchingDebuggingOn() {
                    return adbKeepOn(app) && adbPermitted(app);
                }

                @Override
                public String home() {
                    try {
                        android.content.pm.ResolveInfo r = app.getPackageManager().resolveActivity(
                                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
                        return r != null && r.activityInfo != null ? r.activityInfo.packageName : null;
                    } catch (Throwable t) {
                        return null;
                    }
                }

                @Override
                public void note(String s) {
                    Log.w(TAG, "dash: BYD navigation at start, " + s);
                }
            }, Thread::sleep).run();
        } catch (Throwable t) {
            what = "couldn't (" + t.getClass().getSimpleName() + ")";
        }
        event(app, "dash at start: BYD navigation " + what);
    }

    /** The look for the dash and the mini window (DashStyle). The Look page isn't offered (one
     *  gauge replaced the layouts, 19 Dec), so this is the one design whatever a setting saved
     *  by an earlier trial build or carried in a settings backup says: with no page there'd be
     *  no way to change it back. To offer Look again, read DashStyle.KEY_* here. */
    static DashStyle dashStyle(Context c) {
        return DashStyle.DEFAULT;
    }

    static boolean dashWanted(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_LIVE_DASH, false);
    }

    static void setDash(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_LIVE_DASH, on).apply();
        Log.w(TAG, "dash: " + (on ? "wanted" : "not wanted"));
        NagService s = self;
        if (s != null) {
            // The owner's own tap puts the picture up at once. The wait between tries is for a
            // window the car refused; on 17 Dec 2026 it also held back a tap that came within
            // ten seconds of the last time the picture went up, by up to 7 s.
            if (on) s.dashTriedAt = SystemClock.elapsedRealtime() - DASH_RETRY_MS;
            s.h.removeCallbacks(s.dashLoop);
            s.h.post(s.dashLoop);
            s.h.post(on ? () -> s.navFull("switched on") : s::navBack);
        } else if (on) {
            sync(c);
        }
    }

    // ---- Live on the dash: the dash's navigation display (ClusterClient). The picture needs it
    // at Full. The app asks the dash for Full when the owner switches Live on the dash on, and
    // once at each start with it on (in Park: the dash doesn't change its layout under way unless
    // the driver asked), and puts back what it found when Live on the dash is switched off. At
    // no other time: the steering-wheel button is the driver's, and a size picked there stays.
    static final String KEY_NAV_WAS = "live_dash_nav_was";
    // Up to 30 s to read back (Live.NAV_LOOKS): on one Polish car (9CR8SX) the setting hadn't
    // moved after 13 s.
    /** When an ask for Full went unconfirmed (wall ms), to tell a screen restart after it. */
    static final String KEY_NAV_FAIL_AT = "live_dash_nav_fail_at";
    private static final long NAV_CHECK_MS = 1_500;
    private ClusterClient cluster;
    private int navTarget, navSends, navLooks;
    /** This start's ask is waiting for Park (navAtStart); dropped in carOff. */
    private boolean navPending;

    static int navNowOf(Context c) {
        return android.provider.Settings.Global.getInt(c.getContentResolver(), Live.NAV_MODE_KEY, Integer.MIN_VALUE);
    }

    /** Is BYD's navigation running right now: "running", "not running", "not installed", or why
     *  it can't tell ("debugging off" when that's why). Through the app's own adb connection (Android doesn't show an app other
     *  apps' processes). Only reads. Not on the main thread: up to a few seconds. */
    static String bydNavState(Context c) {
        AdbLocal a = null;
        try {
            a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c.getApplicationContext()), "naglab@sealion7", 2000,
                    false, 0, () -> { });
            String path = a.shell("pm path " + NavWake.BYD_NAV + " 2>/dev/null").trim();
            if (!path.startsWith("package:")) return "not installed";
            String pid = a.shell("pidof " + NavWake.BYD_NAV + " 2>/dev/null").trim();
            return pid.matches("[0-9]+( [0-9]+)*") ? "running" : "not running";
        } catch (Throwable t) {
            return NavWake.cantTell(debugging(c), t);
        } finally {
            if (a != null) {
                try {
                    a.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private int navNow() {
        return android.provider.Settings.Global.getInt(getContentResolver(), Live.NAV_MODE_KEY, Integer.MIN_VALUE);
    }

    /** Handler thread. */
    private void navFull(String why) {
        int nav = navNow();
        if (!Live.navAsk(dashWanted(this), nav) || !ClusterClient.able()) return;
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!p.contains(KEY_NAV_WAS)) p.edit().putInt(KEY_NAV_WAS, nav).apply();
        Log.w(TAG, "dash: navigation display is " + nav + " " + Live.navWord(nav) + ", asking the dash for full (" + why + ")");
        navTo(Live.NAV_FULL);
    }

    /** Live on the dash has been switched off: back to the size the dash had before the app
     *  asked for full, if it still reads full. Handler thread. */
    private void navBack() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        int back = Live.navBack(p.getInt(KEY_NAV_WAS, 0), navNow());
        p.edit().remove(KEY_NAV_WAS).apply();
        if (back == 0 || !ClusterClient.able()) return;
        Log.w(TAG, "dash: Live on the dash is off, navigation display back to " + back + " " + Live.navWord(back));
        navTo(back);
    }

    /** The once-per-start ask, in Park only. False = not in Park yet: startTick asks again. */
    private boolean navAtStart() {
        if (!dashWanted(this) || justUpdated(this)) return true;   // an update restarting us isn't a start
        if (adas.gear() != Trips.GEAR_P) return false;
        navFull("car start");
        return true;
    }

    private void navTo(int mode) {
        navTarget = mode;
        navSends = 0;
        navLooks = 0;
        if (cluster == null) cluster = new ClusterClient(this);
        cluster.connect();
        h.removeCallbacks(navStep);
        h.post(navStep);
    }

    /** Sends the size, then reads back what the car says the dash is at (the command itself
     *  gets no answer). Sent again while it reads something else, three times at most; after
     *  the last send it keeps looking until the 30 s are up (it used to give up one look after
     *  the third send, 4.5 s in, whatever NAV_LOOKS said). */
    private final Runnable navStep = new Runnable() {
        @Override
        public void run() {
            if (!running || cluster == null) return;
            int nav = navNow();
            if (nav == navTarget) {
                if (navSends > 0) Log.w(TAG, "dash: navigation display reads " + nav + " " + Live.navWord(nav) + " after " + navSends + " send(s)");
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_NAV_FAIL_AT).apply();
                cluster.disconnect();
                return;
            }
            if (Live.navGiveUp(++navLooks)) {
                event(NagService.this, "live dash: asked the dash for navigation display " + navTarget + " " + navSends
                        + " time(s), it reads " + nav);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putLong(KEY_NAV_FAIL_AT, System.currentTimeMillis()).apply();
                cluster.disconnect();
                return;
            }
            if (Live.navSend(navSends) && cluster.isReady() && cluster.navMode(navTarget)) navSends++;
            h.postDelayed(this, NAV_CHECK_MS);
        }
    };

    /** Where Live on the dash stands, for the Live page's tester line and the car report. */
    static String dashState(Context c) {
        NagService s = self;
        LiveDash d = s == null ? null : s.dash;
        android.content.ContentResolver cr = c.getContentResolver();
        return Live.dashState(dashWanted(c), d == null ? null : d.up(), s != null && dashCarOk,
                android.provider.Settings.Global.getInt(cr, FOCUS_KEY, 0), d == null ? null : d.why,
                android.provider.Settings.Global.getInt(cr, Live.NAV_MODE_KEY, Integer.MIN_VALUE));
    }

    private final Runnable dashLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (!dashWanted(NagService.this)) {
                if (sideCam != null) sideCam.tick(false, -1);
                mainH.post(() -> {
                    if (dash != null) dash.hide();
                });
                // Show on dash went off (a tap, or the driver now driving doesn't have it): nothing
                // needs the service over the phone's map either
                if (dashOverOn(NagService.this)) dropHook(NagService.this);
                hookTries.reset();
                return;
            }
            long now = SystemClock.elapsedRealtime();
            final LiveDash.Data d = new LiveDash.Data();
            try {
                if (adas.isReady()) {
                    d.power = Live.drive(adas.powerShared());
                    long tNow = SystemClock.elapsedRealtime();
                    PowerCadence.DASH.record(tNow, d.power);   // how often the car moves it
                    if (dashTicks++ % 20 == 0) {   // every 2 s
                        dashMode = adas.driveMode();
                        dashRegen = adas.regenLevel();
                        dashReal = live == null ? -1 : realRangeKm(NagService.this);
                        float[] l = adas.readLive();
                        dashPer100 = l == null ? Float.NaN : l[2];
                        dashMotor = l == null ? Float.NaN : l[1];
                        dashDrive = adas.driveConfig();
                        dashSoc = adas.socNow();
                        dashLong = dashLongOn(NagService.this);
                        dashMedia = dashMediaOn(NagService.this);
                    }
                    if (dashMedia && dashTicks % 4 == 1) {
                        DashMedia.bind(NagService.this);
                        dashTrack = DashMedia.read(NagService.this);
                    }
                    d.ok = !Float.isNaN(d.power);
                }
            } catch (Throwable t) {
                Log.w(TAG, "dash read: " + t);
            }
            if (dashTicks % 10 == 1) {
                int f = android.provider.Settings.Global.getInt(getContentResolver(), FOCUS_KEY, 0);
                if (f != dashFocus) Log.w(TAG, "dash: map focus " + dashFocus + " -> " + f);
                dashFocus = f;
                int nav = android.provider.Settings.Global.getInt(getContentResolver(), Live.NAV_MODE_KEY, Integer.MIN_VALUE);
                if (nav != dashNav) {
                    Log.w(TAG, "dash: navigation display " + (dashNav == Integer.MIN_VALUE ? "?" : String.valueOf(dashNav))
                            + " -> " + (nav == Integer.MIN_VALUE ? "?" : nav + " " + Live.navWord(nav)));
                }
                dashNav = nav;
            }
            if (d.ok) dashOkAt = now;
            dashCarOk = dashOkAt >= 0 && now - dashOkAt < DASH_LOST_MS;
            // The dash leads with the car's trip counter (#89), which the poll only reads once a
            // minute after the first few: read it every 10 s while the dash is up and the car
            // answers (the Trips tab reads it every 2 s while open). Same thread as the poll.
            if (dashCarOk && dash != null && dash.showing() && !tripsVisible && now - dashTripAt >= DASH_TRIP_MS) {
                dashTripAt = now;
                try {
                    tripTick();
                } catch (Throwable t) {
                    Log.w(TAG, "dash trip read: " + t);
                }
            }
            d.trip = tripNow;   // a copy made by tripTick, never changed after
            d.mode = dashMode;
            d.regen = dashRegen;
            d.real = dashReal;
            d.per100 = dashPer100;
            Trips.Reading r = live;
            d.longTerm = dashLong;
            d.life100 = r == null || Float.isNaN(r.life100) ? Float.NaN : Units.per100Km(r.life100);
            d.soc = dashSoc >= 0 ? dashSoc : r == null ? -1 : r.soc;
            synchronized (Live.drive) {
                d.outKwh = Live.drive.outKwh;
                d.inKwh = Live.drive.inKwh;
                d.peakOut = Live.drive.peakOut;
                d.peakIn = Live.drive.peakIn;
                d.km = Live.drive.km;
            }
            d.awd = Live.awd(dashDrive, dashMotor, d.peakOut);
            d.ps = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(Live.KEY_PS, false);
            d.style = dashStyle(NagService.this);
            d.back = Live.drive.backPct();
            d.preheat = preheatShown;
            final boolean over = dashOverOn(NagService.this);
            if (over && dashCarOk) wantHook(now);   // only with the car on: see HookTries
            final NagAccess access = over ? NagAccess.self : null;
            final boolean phoneMap = dashFocus > 1;
            final boolean up = Live.dashUp(dashCarOk, dashFocus, access != null);
            if (dashTicks % 5 == 1) camOn = sideCamOn(NagService.this);
            try {
                camTick(d, now);
            } catch (Throwable t) {
                Log.w(TAG, "side camera: " + t);
            }
            d.showMedia = dashMedia;
            DashMedia.Track mt = dashTrack;
            if (dashMedia && mt != null && mt.hasSession) {
                d.mediaTitle = mt.title;
                d.mediaArtist = mt.artist;
                d.mediaPlaying = mt.playing;
                d.mediaProgress = mt.progress;
                d.mediaLengthMs = mt.lengthMs;
                d.mediaArt = mt.art;
            }
            final boolean retry = now - dashTriedAt >= DASH_RETRY_MS;
            mainH.post(() -> {
                if (!running) return;
                if (dash == null) dash = new LiveDash(NagService.this);
                // the service came or went, or a phone's map took the dash and ours is under it
                if (up && dash.showing() && (!dash.askedOf(access) || phoneMap && !dash.top())) {
                    boolean moved = !dash.askedOf(access);
                    dash.hide();
                    if (moved) dashTriedAt = SystemClock.elapsedRealtime() - DASH_RETRY_MS;
                }
                if (up) {
                    if (!dash.showing() && (retry || SystemClock.elapsedRealtime() - dashTriedAt >= DASH_RETRY_MS)) {
                        dashTriedAt = SystemClock.elapsedRealtime();
                        boolean ok = dash.show(access, phoneMap);
                        if (ok == dashFailed) {   // the first failure, and the first time it works again
                            event(NagService.this, ok ? "live dash: up after all, " + dash.how : "live dash: not up, " + dash.why);
                        }
                        dashFailed = !ok;
                    }
                    dash.update(d);
                } else if (dash.showing()) {
                    Log.w(TAG, dashFocus > 1 ? "dash: navigation on the dash (" + dashFocus + "), stepping aside"
                            : "dash: car quiet for 10 s, taking it down");
                    dash.hide();
                }
            });
            h.postDelayed(this, DASH_MS);
        }
    };

    // ---- Battery preheating on the dash (#69, Preheat): read every 2 s whenever the service
    // runs. In the instrument when Live on the dash is up, else a pill of its own (PreheatChip),
    // and only while it's warming or just done.
    private static final long PREHEAT_MS = 2_000;
    private final Preheat preheat = new Preheat();
    private volatile int preheatShown = Preheat.NONE;
    private int preheatRaw = Integer.MIN_VALUE;
    private PreheatChip chip;
    /** A look at the sign on the dash without warming the battery (tester, see previewPreheat). */
    private static volatile int previewState = Preheat.NONE;
    private static volatile long previewUntil;

    /** Shows the sign for 60 s as if the car said so (MainActivity extra "preheat": 1 warming,
     *  2 ready), so it can be checked on the dash parked. Shows only: nothing goes to the car. */
    static void previewPreheat(int state) {
        previewState = state == Preheat.WARMING || state == Preheat.READY ? state : Preheat.NONE;
        previewUntil = SystemClock.elapsedRealtime() + 60_000;
        NagService s = self;
        if (s != null) {
            s.h.removeCallbacks(s.preheatLoop);
            s.h.post(s.preheatLoop);
        }
    }

    /** For the car report: the raw reading and what the dash shows. */
    static String preheatLine() {
        NagService s = self;
        if (s == null) return "service not running";
        int raw = s.preheatRaw;
        return (raw == Integer.MIN_VALUE ? "no answer" : String.valueOf(raw)) + " (BYD: 0/3 off, 1 heating, 2 done), dash shows "
                + (s.preheatShown == Preheat.WARMING ? "warming" : s.preheatShown == Preheat.READY ? "ready" : "nothing")
                + (s.chip != null && s.chip.why != null ? ", pill: " + s.chip.why : "")
                + "; switch " + (s.adas.hasPreheatSwitch() ? "on this car" : "not on this car")
                + ", needed reading " + s.adas.preheatAllow() + " (BYD: 0 may preheat, 1 not needed)";
    }

    private final Runnable preheatLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            int raw = Integer.MIN_VALUE;
            try {
                if (adas.isReady()) raw = adas.readBody("getChargePreheatState");
            } catch (Throwable t) {
                Log.w(TAG, "preheat read: " + t);
            }
            long now = SystemClock.elapsedRealtime();
            if (raw != preheatRaw) Log.w(TAG, "preheat: car reads " + raw);
            preheatRaw = raw;
            int s = preheat.update(raw, now);
            if (now < previewUntil) s = previewState;
            if (s != preheatShown) {
                event(NagService.this, "battery preheat on the dash: "
                        + (s == Preheat.WARMING ? "warming" : s == Preheat.READY ? "ready" : "gone") + " (car reads " + raw + ")");
            }
            preheatShown = s;
            final int show = s;
            mainH.post(() -> {
                if (!running) return;
                boolean inGauge = dash != null && dash.showing();
                if (chip == null) chip = new PreheatChip(NagService.this);
                chip.set(inGauge ? Preheat.NONE : show);
            });
            h.postDelayed(this, PREHEAT_MS);
        }
    };

    /** The Live page's preheat button (PreheatControl): sends BYD's switch value, then reads the
     *  car back for up to CONFIRM_MS and puts what happened in the event log. Calls done() on
     *  the main thread with whether it took. Not on the main thread itself. */
    static void sendPreheat(Context c, int action, java.util.function.Consumer<Boolean> done) {
        NagService s = self;
        int v = PreheatControl.send(action);
        if (s == null || v == 0 || !s.adas.isReady()) {
            if (done != null) onMain(() -> done.accept(false));
            return;
        }
        // its own thread: the read-back waits up to CONFIRM_MS, and the service's thread draws the dash
        new Thread(() -> {
            int allow = s.adas.preheatAllow(), before = s.adas.preheatState();
            s.adas.setPreheat(v);
            long t0 = SystemClock.elapsedRealtime();
            int now = before;
            while (SystemClock.elapsedRealtime() - t0 < PreheatControl.CONFIRM_MS) {
                SystemClock.sleep(1_000);
                now = s.adas.preheatState();
                if (PreheatControl.took(action, now)) break;
            }
            boolean ok = PreheatControl.took(action, now);
            event(s, "battery preheat " + (v == 1 ? "on" : "off") + " from the Live page: car read " + before + " (needed "
                    + allow + "), now " + now + (ok ? "" : ", didn't take") + " after "
                    + (SystemClock.elapsedRealtime() - t0) / 1000 + " s");
            s.h.removeCallbacks(s.preheatLoop);
            s.h.post(s.preheatLoop);   // the dash sign at once, not at the next read
            if (done != null) s.mainH.post(() -> done.accept(ok));
        }, "naglab-preheat").start();
    }

    private static void onMain(Runnable r) {
        new Handler(android.os.Looper.getMainLooper()).post(r);
    }

    // ---- BYD's pull-down panel and its pop-ups (#53, PanelCover)
    private final PanelCover panel = new PanelCover();
    private final android.content.BroadcastReceiver panelRx = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (PanelCover.popup(a)) {
                boolean show = i.getBooleanExtra(PanelCover.SHOW, false);
                panel.popup(a, show, SystemClock.elapsedRealtime());
                Log.w(TAG, "BYD pop-up " + a + (show ? " up" : " gone"));
            } else {
                boolean open = i.getBooleanExtra(PanelCover.EXPANDED, false);
                panel.panel(open, SystemClock.elapsedRealtime());
                Log.w(TAG, "BYD panel " + (open ? "down" : "up"));
            }
            cardsAside();
            if (miniWanted(NagService.this)) {   // at once, not at the next half-second tick
                now(miniLoop);
            }
            if (comfortWanted(NagService.this)) {
                now(comfortLoop);
            }
        }
    };

    // ---- Live (#53): this drive's energy and the by-mode totals. Once a second while the car is
    // in D or R or moving (one call: getEnginePower); every 10 s otherwise (gear and speed).
    static final String KEY_LIVE_STATS = "live_stats";
    private static final long ENERGY_DRIVING_MS = 1_000, ENERGY_PARKED_MS = 10_000, ENERGY_SAVE_MS = 15_000;
    private int energyMode = Integer.MIN_VALUE, energyRegen = Integer.MIN_VALUE, energyTicks;
    /** elapsedRealtime the car was last seen in D or R or moving; 0 not this run (DailyReport). */
    static volatile long drivenAt;
    private long energySavedAt;

    // ---- The 12 V check (TwelveVolt): the car's whole-volt 12 V reading, about once a minute
    // while driving. The read binds the update service and can wait 3 s, so it runs on its own
    // thread and the answer comes back to the handler thread.
    static final String KEY_TWELVE = "twelve_volt";
    private static final long TWELVE_MS = 60_000;
    private static final java.util.concurrent.ExecutorService TWELVE_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile TwelveVolt twelve;
    private long twelveAt = -TWELVE_MS;
    private boolean twelveBusy;
    private long twelveSavedAt = -10 * 60_000L;
    /** This app start: reads tried, answered, and the last answer, for the car report (so a
     *  check that never fills in tells us whether the car didn't answer or nobody drove). */
    static volatile int twelveTried, twelveAnswered, twelveLast = -1;

    static String twelveReads() {
        return "reads this start: tried " + twelveTried + ", answered " + twelveAnswered
                + (twelveLast >= 0 ? ", last " + twelveLast + " V" : "");
    }

    /** What the 12 V check knows (from the service, or saved). Any thread. */
    static TwelveVolt twelve(Context c) {
        TwelveVolt t = twelve;
        if (t == null) {
            t = TwelveVolt.load(c.getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_TWELVE, null));
            twelve = t;
        }
        return t;
    }

    /** Handler thread, while driving. */
    private void twelveTick(long now) {
        if (twelveBusy || now - twelveAt < TWELVE_MS) return;
        twelveAt = now;
        twelveBusy = true;
        final Context app = getApplicationContext();
        TWELVE_EXEC.execute(() -> {
            twelveTried++;
            final int v = OtaRead.volts(app);
            if (v >= 0) {
                twelveAnswered++;
                twelveLast = v;
            }
            h.post(() -> {
                twelveBusy = false;
                if (v < 0 || !running) return;
                TwelveVolt t = twelve(app);
                int was = t.status(System.currentTimeMillis());
                t.add(System.currentTimeMillis(), v);
                int is = t.status(System.currentTimeMillis());
                long el = SystemClock.elapsedRealtime();
                if (t.changed || is != was || el - twelveSavedAt >= 10 * 60_000L) {
                    twelveSavedAt = el;
                    app.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_TWELVE, t.save()).apply();
                }
                if (is != was) Log.w(TAG, "12 V check: status " + was + " -> " + is + " at " + v + " V");
            });
        });
    }

    // ---- Bike rack or trailer, this drive only (#49; idea, car findings and the first version
    // by Mickey, @m1ckyb). Rules in RackMode. Everything here runs on the handler thread, from
    // the energy loop, which looks every second while the switch is on or something is owed.

    static boolean rackOn(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        return RackMode.on(p.getLong(RackMode.KEY_ON, 0), System.currentTimeMillis(), p.getBoolean(RackMode.KEY_ONCE, true));
    }

    static boolean rackPart(Context c, String key) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(key, true);
    }

    /** For the car report: "off" or "on since 14:02", the two parts, and what is owed. */
    static String rackLine(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        long onAt = p.getLong(RackMode.KEY_ON, 0);
        boolean once = p.getBoolean(RackMode.KEY_ONCE, true);
        String on = !RackMode.on(onAt, System.currentTimeMillis(), once) ? "off"
                : "on since " + new java.text.SimpleDateFormat(once ? "HH:mm" : "d MMM HH:mm", java.util.Locale.US).format(new java.util.Date(onAt));
        return on + (once ? ", off at the next start" : ", KEPT ON across starts") + ", sensors part " + p.getBoolean(RackMode.KEY_QUIET, true) + ", cross traffic part "
                + p.getBoolean(RackMode.KEY_RCT, true) + ", owes sensors/alert/brake "
                + p.getBoolean(RackMode.KEY_OWED_RADAR, false) + "/" + p.getBoolean(RackMode.KEY_OWED_RCTA, false)
                + "/" + p.getBoolean(RackMode.KEY_OWED_RCTB, false);
    }

    private static boolean rackOwes(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        return p.getBoolean(RackMode.KEY_OWED_RADAR, false) || p.getBoolean(RackMode.KEY_OWED_RCTA, false)
                || p.getBoolean(RackMode.KEY_OWED_RCTB, false);
    }

    /** The box's main switch: on for this drive, or off (what it switched off goes back). */
    static void setRack(Context c, boolean on) {
        long now = System.currentTimeMillis();
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putLong(RackMode.KEY_ON, on ? now : 0).putLong(RackMode.KEY_SEEN, on ? now : 0).commit();
        Log.w(TAG, "bike rack mode: switched " + (on ? "on" : "off") + " in the app");
        event(c, on ? "bike rack mode on for this drive (sensors part " + rackPart(c, RackMode.KEY_QUIET)
                + ", cross traffic part " + rackPart(c, RackMode.KEY_RCT) + ")" : "bike rack mode off (switched off in the app)");
        rackKick(c);
    }

    /** One of the two parts, on or off (kept as a setting for the next time). */
    static void setRackPart(Context c, String key, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(key, on).commit();
        rackKick(c);
    }

    private static void rackKick(Context c) {
        NagService s = self;
        if (s != null) s.now(s.rackLoop);
        else sync(c);
    }

    private final RackMode.Reverse rackReverse = new RackMode.Reverse();
    /** Its own look at the gear, every RackMode.LOOK_MS while the mode is on or owes something,
     *  so a shift into R is caught within a quarter of a second (the beeps start at the shift).
     *  Stops by itself; the energy loop and the box start it again. Handler thread. */
    private boolean rackLooping;
    private final Runnable rackLoop = new Runnable() {
        @Override
        public void run() {
            rackLooping = false;
            if (!running || !carOn || !adas.isReady()
                    || !(rackOn(NagService.this) || rackOwes(NagService.this))) return;
            try {
                rackTick(adas.gear());
            } catch (Throwable t) {
                Log.w(TAG, "bike rack mode: " + t);
            }
            rackLooping = true;
            h.postDelayed(this, RackMode.LOOK_MS);
        }
    };
    /** The switch-on (its KEY_ON stamp) the cross traffic part was done for, and its looks. */
    private long rackRctFor;
    private int rackRctLooks;
    /** Said once per switch-on in the event log; every failure is said once too. */
    private long rackSaidFor;
    private boolean rackQuietSaid, rackBackSaid, rackQuietFailSaid, rackBackFailSaid;
    private int rackRadarLooks, rackRctBackLooks;
    private long rackSeenSaved = -60_000L;
    /** When our last write of each kind went out (elapsed ms): a reading within RackMode.SETTLE_MS
     *  of it is still the old value, so putting back waits ("already on, send nothing" would
     *  otherwise let a late write switch it off for good). */
    private long rackRadarSentAt = -RackMode.SETTLE_MS, rackRctSentAt = -RackMode.SETTLE_MS;

    /** One look, at the energy loop's pace. Writes only with the car on. */
    private void rackTick(int gear) {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        long onAt = p.getLong(RackMode.KEY_ON, 0), wall = System.currentTimeMillis();
        boolean on = RackMode.on(onAt, wall, p.getBoolean(RackMode.KEY_ONCE, true));
        if (!on && onAt != 0) {   // too old: this drive is long over
            p.edit().putLong(RackMode.KEY_ON, 0).commit();
            event(this, "bike rack mode off (on for more than " + RackMode.MAX_ON_MS / 3_600_000L + " h)");
        }
        if (!carOn) return;
        long el = SystemClock.elapsedRealtime();
        if (on && el - rackSeenSaved >= 10_000L) {   // "the car was on just now", for the next start's look
            rackSeenSaved = el;
            p.edit().putLong(RackMode.KEY_SEEN, wall).apply();
        }
        if (rackSaidFor != onAt) {
            rackSaidFor = onAt;
            rackQuietSaid = rackBackSaid = rackQuietFailSaid = rackBackFailSaid = false;
            rackReverse.reset();
        }
        boolean rct = on && p.getBoolean(RackMode.KEY_RCT, true);
        if (rct && rackRctFor != onAt) rackRctOff(p, onAt);
        if (!rct) rackRctFor = 0;   // the part back in, or the next switch-on: done afresh
        if (!rct && (p.getBoolean(RackMode.KEY_OWED_RCTA, false) || p.getBoolean(RackMode.KEY_OWED_RCTB, false))
                && SystemClock.elapsedRealtime() - rackRctSentAt >= RackMode.SETTLE_MS) {
            rackRctBack(p);
        }
        boolean owed = p.getBoolean(RackMode.KEY_OWED_RADAR, false);
        int todo = rackReverse.look(gear, on && p.getBoolean(RackMode.KEY_QUIET, true), owed);
        if (todo == RackMode.QUIET) {
            rackRAt = el;
            h.postDelayed(() -> rackQuiet(onAt, 1), RackMode.QUIET_AFTER_MS);
        } else if (todo == RackMode.PUT_BACK) {
            rackSensorsBack();
        }
    }

    /** When this shift into R was seen (elapsed ms), for the event lines. */
    private long rackRAt;

    /** Just into R: press once if the sensors read on, then read back. The car may turn them
     *  on again itself a moment after the shift: a read-back that shows them on while still in
     *  R gets one more press (RackMode.quietAgain), on that fresh reading. */
    private void rackQuiet(long onAt, int go) {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!running || !carOn || !adas.isReady() || p.getLong(RackMode.KEY_ON, 0) != onAt) return;
        int gear = adas.gear(), before = adas.parkingSensors();
        if (!RackMode.pressToQuiet(gear, before)) {
            Log.w(TAG, "bike rack mode: in R, sensors " + RackMode.radarWord(before) + " (gear " + gear + "), nothing sent");
            return;
        }
        p.edit().putBoolean(RackMode.KEY_OWED_RADAR, true).commit();   // before the press: BYD may stop us mid-way
        rackRadarSentAt = SystemClock.elapsedRealtime();
        final long pressedIn = SystemClock.elapsedRealtime() - rackRAt;
        int r = adas.pressParkingSensors();
        h.postDelayed(() -> {
            int after = adas.parkingSensors(), gearAfter = adas.gear();
            String line = "bike rack mode: parking sensors pressed off in reverse " + pressedIn + " ms after the shift"
                    + (go > 1 ? " (press " + go + ")" : "") + ", " + RackMode.radarWord(before)
                    + " -> " + RackMode.radarWord(after) + " (reply " + r + ")";
            Log.w(TAG, line);
            if (RackMode.quietAgain(go, gearAfter, after)) {
                Log.w(TAG, "bike rack mode: the car put the sensors back on in R, pressing once more");
                rackQuiet(onAt, go + 1);
                return;
            }
            boolean took = after == RackMode.RADAR_OFF;
            if (after == RackMode.RADAR_ON) {
                // the press didn't take (or was taken and undone): nothing is owed
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(RackMode.KEY_OWED_RADAR, false).commit();
            }
            if (took ? !rackQuietSaid : !rackQuietFailSaid) {
                if (took) rackQuietSaid = true;
                else rackQuietFailSaid = true;
                event(this, took ? line : line + ", the car didn't take it");
            }
        }, RackMode.CHECK_AFTER_MS);
    }

    /** Out of R with a press owed: press once if the sensors read off. */
    private void rackSensorsBack() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (SystemClock.elapsedRealtime() - rackRadarSentAt < RackMode.SETTLE_MS) return;   // the next look
        int gear = adas.gear(), before = adas.parkingSensors();
        boolean press = RackMode.pressToPutBack(gear, before);
        if (press) rackRadarSentAt = SystemClock.elapsedRealtime();
        int r = press ? adas.pressParkingSensors() : 0;
        if (RackMode.radarSettled(before, press)) {
            p.edit().putBoolean(RackMode.KEY_OWED_RADAR, false).commit();
            rackRadarLooks = 0;
        } else if (++rackRadarLooks >= 10) {   // ten looks with no reading: give the debt up, say so
            p.edit().putBoolean(RackMode.KEY_OWED_RADAR, false).commit();
            rackRadarLooks = 0;
            event(this, "bike rack mode: couldn't read the parking sensors to put them back on (" + RackMode.radarWord(before) + ")");
            return;
        }
        if (!press) {
            Log.w(TAG, "bike rack mode: out of R, sensors " + RackMode.radarWord(before) + ", nothing sent");
            return;
        }
        h.postDelayed(() -> {
            int after = adas.parkingSensors();
            String line = "bike rack mode: parking sensors pressed back on after reverse (gear " + gear + ", "
                    + (SystemClock.elapsedRealtime() - rackRAt) / 1000 + " s after the shift into R), " + RackMode.radarWord(before)
                    + " -> " + RackMode.radarWord(after) + " (reply " + r + ")";
            Log.w(TAG, line);
            boolean took = after == RackMode.RADAR_ON;
            if (took ? !rackBackSaid : !rackBackFailSaid) {
                if (took) rackBackSaid = true;
                else rackBackFailSaid = true;
                event(this, took ? line : line + ", the car didn't take it: switch them on in the pull-down");
            }
        }, RackMode.CHECK_AFTER_MS);
    }

    /** Rear cross traffic alert and brake off, once per switch-on, each only if it reads on. */
    private void rackRctOff(SharedPreferences p, long onAt) {
        int a = adas.rcta(), b = adas.rctb();
        if (!RackMode.rctSettled(a) || !RackMode.rctSettled(b)) {
            if (++rackRctLooks < 5) return;   // no reading yet: look again (the loop is every second)
        }
        rackRctFor = onAt;
        rackRctLooks = 0;
        boolean offA = RackMode.rctSwitchOff(true, a), offB = RackMode.rctSwitchOff(true, b);
        SharedPreferences.Editor e = p.edit();
        if (offA) e.putBoolean(RackMode.KEY_OWED_RCTA, true);
        if (offB) e.putBoolean(RackMode.KEY_OWED_RCTB, true);
        e.commit();
        if (offA || offB) rackRctSentAt = SystemClock.elapsedRealtime();
        int ra = offA ? adas.setRcta(RackMode.RCT_WRITE_OFF) : 0, rb = offB ? adas.setRctb(RackMode.RCT_WRITE_OFF) : 0;
        h.postDelayed(() -> {
            int a2 = adas.rcta(), b2 = adas.rctb();
            String line = "bike rack mode: rear cross traffic alert " + rackStep(offA, a, a2, ra)
                    + ", brake " + rackStep(offB, b, b2, rb);
            Log.w(TAG, line);
            event(this, line);
            // a write that didn't take owes nothing back
            SharedPreferences.Editor e2 = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
            if (offA && RackMode.rctOn(a2)) e2.putBoolean(RackMode.KEY_OWED_RCTA, false);
            if (offB && RackMode.rctOn(b2)) e2.putBoolean(RackMode.KEY_OWED_RCTB, false);
            e2.commit();
        }, RackMode.CHECK_AFTER_MS);
    }

    /** Switch off, car started again, or the part taken out: put back what the mode switched off. */
    private void rackRctBack(SharedPreferences p) {
        boolean oa = p.getBoolean(RackMode.KEY_OWED_RCTA, false), ob = p.getBoolean(RackMode.KEY_OWED_RCTB, false);
        int a = oa ? adas.rcta() : Integer.MIN_VALUE, b = ob ? adas.rctb() : Integer.MIN_VALUE;
        boolean backA = RackMode.rctPutBack(oa, a), backB = RackMode.rctPutBack(ob, b);
        boolean doneA = !oa || RackMode.rctSettled(a), doneB = !ob || RackMode.rctSettled(b);
        if (!doneA || !doneB) {
            if (++rackRctBackLooks < 10) return;   // no reading: look again; after ten, say so and drop it
            doneA = doneB = true;
        }
        rackRctBackLooks = 0;
        p.edit().putBoolean(RackMode.KEY_OWED_RCTA, !doneA).putBoolean(RackMode.KEY_OWED_RCTB, !doneB).commit();
        if (backA || backB) rackRctSentAt = SystemClock.elapsedRealtime();
        int ra = backA ? adas.setRcta(RackMode.RCT_WRITE_ON) : 0, rb = backB ? adas.setRctb(RackMode.RCT_WRITE_ON) : 0;
        final int fa = a, fb = b;
        h.postDelayed(() -> {
            int a2 = oa ? adas.rcta() : Integer.MIN_VALUE, b2 = ob ? adas.rctb() : Integer.MIN_VALUE;
            String line = "bike rack mode: putting back rear cross traffic alert " + (oa ? rackStep(backA, fa, a2, ra) : "not owed")
                    + ", brake " + (ob ? rackStep(backB, fb, b2, rb) : "not owed");
            Log.w(TAG, line);
            event(this, (RackMode.rctOff(a2) && backA) || (RackMode.rctOff(b2) && backB)
                    ? line + ", the car didn't take it: switch it on in the car's settings" : line);
        }, RackMode.CHECK_AFTER_MS);
    }

    /** Car off: the switch is for this drive only. What it owes is put back at the next start
     *  (writes with the car off are not something to count on). carOff runs at every look while
     *  the car is off, so only the first one says it. */
    private void rackCarOff() {
        rackReverse.reset();
        rackRctFor = 0;
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (p.getLong(RackMode.KEY_ON, 0) == 0 || !p.getBoolean(RackMode.KEY_ONCE, true)) return;   // kept on: warns at the start
        p.edit().putLong(RackMode.KEY_ON, 0).commit();
        Log.w(TAG, "bike rack mode: car off, switched off");
        event(this, "bike rack mode off (car off)" + (rackOwes(this) ? ", puts back what it switched off at the next start" : ""));
    }

    /** The car reads on after not being on (a start, a wake, or this process's first look).
     *  For this drive only: a start after a gap switches it off, in case the app never saw the
     *  car off. Kept on: whoever drives now is told, on the screen, with a tap to switch it off. */
    private void rackAtStart() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean once = p.getBoolean(RackMode.KEY_ONCE, true);
        switch (RackMode.atStart(rackOn(this), once, p.getLong(RackMode.KEY_SEEN, 0), System.currentTimeMillis())) {
            case RackMode.START_SWITCH_OFF:
                p.edit().putLong(RackMode.KEY_ON, 0).commit();
                Log.w(TAG, "bike rack mode: a new start, switched off");
                event(this, "bike rack mode off (a new start, the car was off)");
                break;
            case RackMode.START_WARN:
                event(this, "bike rack mode still on at the start (kept on across starts): warning shown");
                rackWarn(0);
                break;
            default:
        }
    }

    /** The warning at a start, once the driver notice and the Who's driving box are done with the
     *  screen (up to a minute), so neither takes the other down. Main thread. */
    private void rackWarn(int tries) {
        mainH.postDelayed(() -> {
            if (!running || drivers == null || !rackOn(this)) return;
            if (drivers.busy() && tries < 12) {
                rackWarn(tries + 1);
                return;
            }
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            StringBuilder s = new StringBuilder(Words.t("rack_warn_on"));
            if (p.getBoolean(RackMode.KEY_QUIET, true)) s.append(": ").append(Words.t("rack_warn_quiet"));
            if (p.getBoolean(RackMode.KEY_RCT, true)) {
                s.append(p.getBoolean(RackMode.KEY_QUIET, true) ? ", " : ": ").append(Words.t("rack_warn_rct"));
            }
            drivers.rackNotice(s.toString(), Words.t("rack_switch_off"), () -> setRack(this, false));
        }, tries == 0 ? 3_000L : 5_000L);
    }

    private static String rackStep(boolean sent, int before, int after, int reply) {
        return sent ? RackMode.rctWord(before) + " -> " + RackMode.rctWord(after) + " (reply " + reply + ")"
                : RackMode.rctWord(before) + ", nothing sent";
    }

    private final Runnable energyLoop = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long next = ENERGY_PARKED_MS, now = SystemClock.elapsedRealtime();
            try {
                if (adas.isReady()) {
                    float speed = adas.speed();
                    int gear = adas.gear();
                    if (carOn && !rackLooping && (rackOn(NagService.this) || rackOwes(NagService.this))) now(rackLoop);
                    boolean driving = gear == 2 || gear == 4 || (!Float.isNaN(speed) && speed >= 1);
                    if (driving) {
                        drivenAt = now;
                        if (energyTicks++ % 5 == 0) {
                            energyMode = adas.driveMode();
                            energyRegen = adas.regenLevel();
                        }
                        float kw = Live.drive(adas.powerShared());
                        Live.drive.add(kw, speed, energyMode, energyRegen, now);
                        routeKw = kw;   // for the route point the GPS gives next (same thread)
                        routeKmh = speed;
                        routeReadAt = now;
                        twelveTick(now);
                        next = ENERGY_DRIVING_MS;
                    } else {
                        Live.drive.add(0f, 0f, energyMode, energyRegen, now);
                    }
                }
                routeTick(now);
                if (Live.stats.changed && now - energySavedAt >= ENERGY_SAVE_MS) {
                    energySavedAt = now;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LIVE_STATS, Live.stats.save()).apply();
                }
            } catch (Throwable t) {
                Log.w(TAG, "live energy: " + t);
            }
            h.postDelayed(this, next);
        }
    };

    /**
     * "Start at boot": the car's Disable Autostart list switches off an app's boot receiver
     * (BootReceiver here), and a BYD update can put the app on that list by itself. Then the
     * app no longer starts after a head-unit reboot or after its own update, and nothing says so.
     * The service only runs when the owner has something switched on, so it switches its own
     * receiver back on (an app may always change its own components) and notes it for the car
     * report. Handler thread.
     */
    private void checkBootReceiver() {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.ComponentName cn = new android.content.ComponentName(this, BootReceiver.class);
            int s = pm.getComponentEnabledSetting(cn);
            if (s != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    && s != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER) return;
            pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP);
            int after = pm.getComponentEnabledSetting(cn);
            String msg = "start at boot was switched off by the car (" + s + "), switched back on: now " + after;
            Log.w(TAG, msg);
            event(this, msg);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putLong(KEY_BOOT_FIXED, System.currentTimeMillis()).apply();
        } catch (RuntimeException e) {
            Log.w(TAG, "start at boot check failed: " + e);
            event(this, "start at boot check failed: " + e);
        }
    }

    /** One line in the app's own event log (kept across head-unit reboots, in the car report). */
    static void event(Context c, String what) {
        EventLog.add(c.getFilesDir(), System.currentTimeMillis(), what);
    }

    /** The anonymous car ID (CarId): made at the first start, from SecureRandom only, kept in
     *  the settings. Any thread. */
    static synchronized String carId(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String id = p.getString(CarId.KEY, null);
        if (CarId.valid(id)) return id;
        id = CarId.newId(new java.security.SecureRandom());
        p.edit().putString(CarId.KEY, id).commit();
        return id;
    }

    /** About > Car report > Anonymous ID > Make a new ID: a new one from now on. The old one isn't written anywhere. */
    static synchronized String resetCarId(Context c) {
        String id = CarId.newId(new java.security.SecureRandom());
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(CarId.KEY, id).commit();
        event(c, "anonymous car ID reset (About)");
        return id;
    }

    /** BYD's software version against the last one seen (saved, so across reboots): a different
     *  one is an OTA update, logged once and kept for the car report. now "" = the car didn't
     *  say (not a change). now = CarReport.bydSoftware(), the version the car report shows (on
     *  the Sealion 5 that is persist.sys.version). Off the main thread: it runs getprop. */
    static synchronized void softwareCheck(Context c, String now) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = p.getString(CarId.KEY_SOFTWARE, null);
        String change = CarId.softwareChange(saved, now);
        SharedPreferences.Editor e = p.edit();
        if (change != null) {
            long wall = System.currentTimeMillis();
            EventLog.add(c.getFilesDir(), wall, change);
            e.putString(CarId.KEY_CHANGE, EventLog.stamp(wall) + "  " + change);
            Log.w(TAG, change);
        }
        String keep = CarId.keep(saved, now);
        if (keep != null && !keep.equals(saved)) e.putString(CarId.KEY_SOFTWARE, keep);
        e.commit();
    }

    static String appVersion(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.getLongVersionCode() + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    private static volatile boolean crashHookSet;

    /**
     * Saves a crash to last-crash.txt (and a line in the event log) before Android's own handler
     * ends the process: logcat is gone after a head-unit reboot, the file isn't. Once per
     * process, from the service and the app screen.
     */
    static void installCrashHook(Context c) {
        if (crashHookSet) return;
        crashHookSet = true;
        final java.io.File dir = c.getApplicationContext().getFilesDir();
        final String version = appVersion(c);
        final Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            EventLog.crash(dir, System.currentTimeMillis(), version, t.getName(), e);
            if (next != null) next.uncaughtException(t, e);
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (intent != null && intent.getBooleanExtra("startup_wifi_selection_changed", false)) h.post(() -> {
            startupWifi.changed();
            h.removeCallbacks(startupWifiCheck);
        });
        if (!startLogged) {
            // What brought this process up: the watchdog and the boot receiver start it with
            // no action, the system restarts it with no intent, the app with its own actions.
            startLogged = true;
            String why = intent == null ? "restarted by the system"
                    : (action != null ? action.replace("au.jaso.naglab.", "")
                    : intent.getStringExtra("why") != null ? "by " + intent.getStringExtra("why") : "started")
                    + ((flags & START_FLAG_REDELIVERY) != 0 ? " (redelivered)" : "")
                    + ((flags & START_FLAG_RETRY) != 0 ? " (retry)" : "");
            event(this, "app started: " + why + ", up " + SystemClock.elapsedRealtime() / 60_000 + " min since screen boot");
        }
        if (!ACTION_SET.equals(action) && !ACTION_SEATS.equals(action) && !shouldRun(this)) {
            Log.w(TAG, "started but nothing to do -> stopping");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SYNC.equals(action)) {
            syncOverlays();
            // Remove + repost on the handler thread itself: removing from here can miss a run in
            // progress, which then reposts itself next to ours (two loops for the rest of the drive).
            h.post(() -> {
                h.removeCallbacks(liveLoop);
                if (tripsVisible) liveLoop.run();
                adasTick();
            });
            return START_STICKY;
        }
        if (ACTION_KILL_ALL.equals(action)) {
            // No longer accepted: any app could send it (see killNow).
            Log.w(TAG, "ignored KILL_ALL from outside the app");
            return START_STICKY;
        }
        if (ACTION_SEATS.equals(action)) {
            // Only the saved choice is applied (the service is exported).
            final String target = intent.getStringExtra("target");
            final boolean hasDriver = intent.hasExtra("driver");
            final boolean driver = intent.getBooleanExtra("driver", true);
            if (target == null && !hasDriver) {
                // Auto temperatures changed: wait until the taps on - / + stop (2 s), then
                // switch the Auto seats/wheel once, instead of a command for every tap.
                h.removeCallbacks(autoReapply);
                h.postDelayed(autoReapply, 2_000);
                return START_STICKY;
            }
            h.post(new Runnable() {
                @Override
                public void run() {
                    if ("rear_left".equals(target)) {
                        applyRearSeat(true, "app");
                        return;
                    }
                    if ("rear_right".equals(target)) {
                        applyRearSeat(false, "app");
                        return;
                    }
                    if ("wheel".equals(target)) {
                        applyWheel("app");
                        return;
                    }
                    // A double tap on the car's screen arrives as two picks ~100 ms apart (seen on
                    // the car 13 Nov 2026): the same seat and choice again within a second is one.
                    int pick = seatPick(NagService.this, driver);
                    long now = SystemClock.elapsedRealtime();
                    int i = driver ? 0 : 1;
                    if (lastSeatPick[i] == pick && now - lastSeatAt[i] < 1_000) return;
                    lastSeatPick[i] = pick;
                    lastSeatAt[i] = now;
                    applySeat(driver, "app");
                }
            });
            return START_STICKY;
        }
        if (ACTION_SET.equals(action)) {
            String nag = intent.getStringExtra("nag");
            boolean kill = intent.getBooleanExtra("kill", true);
            // The service is exported (for the watchdog), so only carry out what the app's own
            // switch already saved: another app can't skip the safety confirm or pick a nag.
            if (!isNag(nag) || killed(this, nag) != kill) {
                Log.w(TAG, "ignored SET " + nag + " kill=" + kill + " (not the saved choice)");
            } else {
                List<String> one = new ArrayList<>();
                one.add(nag);
                apply(one, kill, "switch", false);
            }
            syncOverlays();
            return START_STICKY;
        }
        syncOverlays();
        // Every start (watchdog revive after ACC off, watchdog's power-on kick, app button)
        // reopens the fast-poll window: DMS resets to ON right after power level 0->2.
        // Remove + repost on the handler thread (see ACTION_SYNC): the watchdog's power-on start
        // lands right after the revive start, and two poll loops would double every car call.
        final boolean kill = killPending;
        killPending = false;
        h.post(new Runnable() {
            @Override
            public void run() {
                h.removeCallbacks(poll);
                fastUntil = SystemClock.elapsedRealtime() + FAST_WINDOW_MS;
                poll.run();
            }
        });
        if (kill) killButtonSet("app button", false);
        checkHelperLater(20_000);   // a live watchdog pings us within ~2 s of starting us
        return START_STICKY;
    }

    static boolean pref(Context c, String key) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(key, false);
    }

    // ---- The nags. Each one can be kept off; the buttons re-apply that set. What a nag is
    // called, its keys and whether it is a safety system are its row in Nag; what is here is the
    // car side (state, killAdas, restore).
    static final String NAG_DMS = Nag.DMS, NAG_LANE = Nag.LANE, NAG_CHIME = Nag.CHIME, NAG_CPD = Nag.CPD,
            NAG_FCTB = Nag.FCTB, NAG_ELKA = Nag.ELKA, NAG_AEB = Nag.AEB;
    /** In screen order. */
    static final String[] NAGS = Nag.ids();

    static boolean isNag(String nag) {
        return Nag.of(nag) != null;
    }

    /** Safety systems: off the buttons by default and Keep off asks first. */
    static boolean isSafety(String nag) {
        Nag n = Nag.of(nag);
        return n != null && n.safety();
    }

    static String label(String nag) {
        return Nag.get(nag).label();
    }

    /** The nags with Keep off on, in screen order. */
    static List<String> kept(Context c) {
        List<String> set = new ArrayList<>();
        for (String n : NAGS) if (killed(c, n)) set.add(n);
        return set;
    }

    /** Is this nag in the button set (what the quick button and the big button switch off)?
     *  Its own choice, separate from Keep off. Default: everything but the safety systems
     *  (same keys as 0.8, so an owner's earlier pick survives the update). */
    static boolean inButton(Context c, String nag) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(Nag.BUTTON_PREFIX + nag, !isSafety(nag));
    }

    static void setInButton(Context c, String nag, boolean v) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(Nag.BUTTON_PREFIX + nag, v).apply();
        send(c, ACTION_SYNC);
    }

    /** The button set, in screen order. */
    static List<String> buttonSet(Context c) {
        List<String> set = new ArrayList<>();
        for (String n : NAGS) if (inButton(c, n)) set.add(n);
        return set;
    }

    /** 1 on, 0 off, -1 unknown, for any nag. */
    static int state(String nag) {
        switch (nag) {
            case NAG_DMS:
                return DmsMode.state(dmsMode, dms, fatigue, attention);
            case NAG_LANE:
                return LaneMode.state(laneMode, lane);
            case NAG_CHIME:
                if (tone < 0 && slw < 0) return -1;
                return tone == 1 || slw == 1 ? 1 : 0;
            case NAG_FCTB:
                return fctb;
            case NAG_ELKA:
                return elka;
            case NAG_AEB:
                return aeb;
            case NAG_CPD:
                return cpd;
            default:
                return -1;   // a nag with no reading yet is unknown, never another nag's state
        }
    }

    /** Read lane / chime / child detection into the statics. */
    private void adasRead() {
        int oldLane = lane, oldTone = tone, oldSlw = slw, oldCpd = cpd;
        final int U = Integer.MIN_VALUE;
        lane = adas.lane();
        int t = adas.tone();                        // read: 0 = on, 1 = off
        tone = t == U ? -1 : (t == 0 ? 1 : 0);
        int a = adas.slw2d5(), b = adas.slw2b4();   // read: 1 = on (either bus)
        slw = a == U && b == U ? -1 : (a == 1 || b == 1 ? 1 : 0);
        int c = adas.cpd();   // read: 1 Standard, 3 Delay (both on), 2 off
        cpdRaw = c;
        cpd = c == AdasClient.CPD_ON || c == AdasClient.CPD_DELAY ? 1 : c == AdasClient.CPD_OFF ? 0 : -1;
        int oldFctb = fctb, oldElka = elka, oldAeb = aeb;
        int f = adas.fctb();                        // read: 1 or 2 on, 0 off, 3 not fitted
        fctb = assistState(f);
        int e32 = adas.elka32f(), e2f = adas.elka2f0();
        int s32 = assistState(e32), s2f = assistState(e2f);
        elka = s32 == 1 || s2f == 1 ? 1 : s32 == 0 || s2f == 0 ? 0 : -1;
        int ab = adas.aeb();                        // read: 1 on (car menu), 0 or 2 off (unverified)
        aeb = ab == 1 ? 1 : ab == 0 || ab == 2 ? 0 : -1;
        int oldAlarm = alarm;
        alarm = adas.alarm();                       // Alert Mode: 0 Vibration, 1 Audio, 2 Both (#83)
        if (alarm != oldAlarm) Log.w(TAG, "lane assist alert mode " + alarm);
        keepAlert();
        if (lane != oldLane || tone != oldTone || slw != oldSlw || cpd != oldCpd
                || fctb != oldFctb || elka != oldElka || aeb != oldAeb) {
            Log.w(TAG, "adas lane=" + lane + " tone=" + tone + " slw=" + slw + " cpd=" + cpd
                    + " fctb=" + fctb + " elka=" + elka + " aeb=" + aeb
                    + " (2d5=" + a + " 2b4=" + b + " cpdRaw=" + c + " fctbRaw=" + f
                    + " elka32f=" + e32 + " elka2f0=" + e2f + " aebRaw=" + ab + ")");
        }
        badge();
    }

    /** The car menu's reading for an on/off assist switch: 1 or 2 on, 0 off, anything else
     *  (3 = not fitted, or no answer) unknown. */
    private static int assistState(int raw) {
        if (raw == 1 || raw == 2) return 1;
        if (raw == 0) return 0;
        return -1;
    }

    /** Switch off one non-DMS nag if it is on. Returns true if a write was sent. */
    private boolean killAdas(String nag) {
        switch (nag) {
            case NAG_LANE:
                if (state(NAG_LANE) != 1) return false;
                Log.w(TAG, "lane assist " + lane + (laneMode == LaneMode.WARNING ? " -> warning only: " : " -> off: ")
                        + adas.setLane(LaneMode.write(laneMode)));
                return true;
            case NAG_CHIME:
                boolean sent = false;
                if (tone == 1) {
                    Log.w(TAG, "speed-limit tone -> off: " + adas.setTone(AdasClient.OFF));
                    sent = true;
                }
                if (slw == 1) {
                    Log.w(TAG, "speed-limit warning -> off: " + adas.setSlw(AdasClient.OFF));
                    sent = true;
                }
                return sent;
            case NAG_CPD:
                if (cpd != 1) return false;
                Log.w(TAG, "child detection -> off: " + adas.setCpd(AdasClient.CPD_OFF));
                return true;
            case NAG_FCTB:
                if (fctb != 1) return false;
                Log.w(TAG, "cross traffic brake -> off: " + adas.setFctb(AdasClient.OFF));
                return true;
            case NAG_ELKA:
                if (elka != 1) return false;
                Log.w(TAG, "emergency lane keeping -> off: " + adas.setElka(AdasClient.OFF));
                return true;
            case NAG_AEB:
                if (aeb != 1) return false;
                Log.w(TAG, "emergency braking -> off: " + adas.setAeb(AdasClient.OFF));
                return true;
            default:
                return false;
        }
    }

    /** Poll: read, then keep off the ones the owner asked to keep off automatically. */
    private void adasTick() {
        if (!adas.isReady()) {
            adas.connect();
            return;
        }
        adasRead();
        wantOnTick();
        // Keep-off first: the seat and trip reads below are another 15 or so calls to the car.
        boolean wrote = false;
        long nowEl = SystemClock.elapsedRealtime();
        for (String n : kept(this)) {   // DMS: killAdas returns false (its own callback path)
            int s = state(n);   // 1 = on; off is 0, or 2 for child detection
            if (s >= 0 && s != 1) keepOff.readOff(n);   // the last write took
            if (!keepOff.mayWrite(n, nowEl)) continue;
            if (killAdas(n)) {
                wrote = true;
                fixCount++;   // the screen's "switched off again N times" counts every nag
                lastFixWall = System.currentTimeMillis();
                if (keepOff.wrote(n, nowEl)) {
                    String msg = "keep off: " + n + " still on after " + KeepOffTries.TRIES
                            + " writes in a row, trying again in " + KeepOffTries.PAUSE_MS / 60_000 + " min";
                    Log.w(TAG, msg);
                    event(this, msg);
                }
            }
        }
        if (wrote) {
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    adasRead();
                }
            }, 1500);
        }
        startTick();
        if (pendingSeat > 0 && seatToPosition(pendingSeat, "in Park now")) pendingSeat = 0;
        if (pendingDrive && applyDriveInPark("in Park now")) pendingDrive = false;
        if (pendingPhone > 0 && pendingPhone == Drivers.current(this) && phoneToDriver(pendingPhone, "in Park now")) pendingPhone = 0;
        if (pendingHud && applyHud("standing still now")) pendingHud = false;
        if (pendingTemp && applyTemp("A/C on now")) pendingTemp = false;
        if (lightFrom != 0) {
            if (Drivers.two(this) && Drivers.ambientSync(this)) lightSwitch(lightFrom, Drivers.current(this));
            else lightFrom = 0;
        }
        sharedTick();
        openTick(adas.powerRaw());
        tripTick();
    }

    // ---- Seats: the owner's choice per front seat (fan, heat, or auto by outside temp, see Seats),
    // switched on once at each car start, then left alone for the drive (turn it off by hand and
    // it stays off). Off = the app doesn't touch that seat.
    static final String KEY_SEAT_DRIVER = "seat_driver", KEY_SEAT_PASS = "seat_pass";
    static final String KEY_SEAT_REAR_LEFT = "seat_rear_left", KEY_SEAT_REAR_RIGHT = "seat_rear_right";
    /** "wheel_level" since the wheel got Low / Med / High; 0.10.0-exp3 saved Off / On / Auto
     *  under "wheel_heat" with other numbers (see Seats.wheelFromExp3). */
    static final String KEY_WHEEL_HEAT = "wheel_level", KEY_WHEEL_EXP3 = "wheel_heat";
    /** The car has been seen to have rear seat heat / a heated steering wheel. Remembered so the
     *  Start-up page shows them straight away; a car without them never shows them. */
    static final String KEY_HAS_REAR = "has_rear_heat", KEY_HAS_WHEEL = "has_wheel_heat",
            KEY_SUNSHADE_FITTED = "sunshade_fitted";
    /** This run: 1 the car has it, -1 it said it doesn't (not asked again), 0 not known yet. */
    private int rearKnown, wheelKnown, shadeKnown;

    static boolean sunshadeFitted(Context c) {
        int saved = c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_SUNSHADE_FITTED, Sunshade.FIT_UNKNOWN);
        return saved != Sunshade.FIT_NO || sunshadePick(c) != Sunshade.OFF;
    }

    static boolean hasRearHeat(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_HAS_REAR, false)
                || rearSeatPick(c, true) != Seats.OFF || rearSeatPick(c, false) != Seats.OFF;
    }

    static boolean hasWheelHeat(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_HAS_WHEEL, false)
                || wheelPick(c) != Seats.WHEEL_OFF;
    }

    /** Reads the rear seats and the wheel, but only when there is a reason to: until the car has
     *  said whether it has them, and after that only on a car that has them while one is picked
     *  or the app is on screen. A car without them costs three reads once, then nothing. Only
     *  called with the car on: what a car that has them answers while off is not known. */
    private void readExtras() {
        boolean rearPicked = rearSeatPick(this, true) != Seats.OFF || rearSeatPick(this, false) != Seats.OFF;
        if (rearKnown == 0 || (rearKnown > 0 && (rearPicked || uiOpen))) {
            int l = adas.rearSeatHeatRaw(true), r = adas.rearSeatHeatRaw(false);
            int fl = Seats.fitted(l, 3), fr = Seats.fitted(r, 3);
            // fitted if either answers; not fitted only when both say so and it was never seen
            int k = fl > 0 || fr > 0 ? 1 : fl < 0 && fr < 0 && !hasRearHeat(this) ? -1 : 0;
            seatRearLeft = Seats.now(-1, Seats.level(l));
            seatRearRight = Seats.now(-1, Seats.level(r));
            if (k != 0 && k != rearKnown) {
                rearKnown = k;
                Log.w(TAG, "seat: rear seat heat " + (k > 0 ? "fitted" : "not fitted") + " (car says " + l + " / " + r + ")");
                if (k > 0) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_HAS_REAR, true).apply();
            }
        }
        if (wheelKnown == 0 || (wheelKnown > 0 && (wheelPick(this) != Seats.WHEEL_OFF || uiOpen))) {
            int raw = adas.readSetting("getSteeringWheelHeatingState");
            int k = Seats.fitted(raw, 2);
            if (k < 0 && hasWheelHeat(this)) k = 0;   // seen before on this car: keep asking
            wheelHeat = Seats.wheelState(raw, raw == 2 ? adas.readSetting("getSteeringWheelHeatingGear") : -1);
            if (k != 0 && k != wheelKnown) {
                wheelKnown = k;
                Log.w(TAG, "seat: heated steering wheel " + (k > 0 ? "fitted" : "not fitted") + " (car says " + raw + ")");
                if (k > 0) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_HAS_WHEEL, true).apply();
            }
        }
        if (shadeKnown == 0) {
            int st = adas.sunshadeStateRaw(), pct = adas.sunshadePercent();
            int f = Sunshade.fitted(st, pct);
            if (f != Sunshade.FIT_UNKNOWN) {
                shadeKnown = f == Sunshade.FIT_YES ? 1 : -1;
                Log.w(TAG, "sunshade: " + (f == Sunshade.FIT_YES ? "fitted" : "not fitted")
                        + " (state=" + st + " pct=" + pct + ")");
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_SUNSHADE_FITTED, f).apply();
            }
        }
    }
    static final String KEY_SEAT_HEAT_BELOW = "seat_heat_below", KEY_SEAT_FAN_ABOVE = "seat_fan_above";
    static final String KEY_SEAT_AUTO_LEVEL = "seat_auto_level";
    static final String KEY_SEAT_OCCUPANCY = "seat_occupancy_only";
    /** The last known "someone there?" per seat (by Seats.SEAT_*): 1 / 0, -1 not known this drive. */
    private final int[] occ = {-1, -1, -1};
    private String lastOccLog = "";

    /** Ask the car whether someone is in this seat and remember a known answer. Returns the
     *  latest known one. Every write to a passenger or rear seat asks first, not just the
     *  start: new Auto temperatures or a pick used to switch on an empty seat (#17), and a
     *  remembered answer can be a minute old, or missing for a seat that had no pick. */
    private int seatTaken(int seat) {
        int now = Seats.taken(adas.seatTakenRaw(seat));
        if (now >= 0) occ[seat] = now;
        return occ[seat];
    }
    static final String KEY_SUNSHADE = "sunshade_mode", KEY_SUNSHADE_BELOW = "sunshade_below",
            KEY_SUNSHADE_PCT = "sunshade_pct", KEY_REGEN = DriverKeys.KEY_REGEN,
            KEY_DRIVE_MODE = DriverKeys.KEY_DRIVE_MODE, KEY_STEER_FEEL = DriverKeys.KEY_STEER_FEEL,
            KEY_BRAKE_FEEL = DriverKeys.KEY_BRAKE_FEEL;

    /** The current driver's regen or drive mode pick (0 = the app leaves it to the car). */
    static int drivePick(Context c, String key) {
        int v = c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(key, 0);
        return v >= 0 && v < DriverKeys.pickCount(key) ? v : 0;
    }

    /** Save the current driver's regen or drive mode pick. Nothing is sent to the car here:
     *  drivePicksSaved() does that, once, when the sheet is saved. */
    static void setDrivePick(Context c, String key, int v) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(key, v >= 0 && v < DriverKeys.pickCount(key) ? v : 0).apply();
    }

    /** The current driver's picks changed: they take effect now if the car is in Park, else at
     *  the next Park. One call for the whole sheet: each call sends the mode and then the regen,
     *  so one per pick wrote both to the car twice. */
    static void drivePicksSaved() {
        final NagService s = self;
        if (s != null && s.h != null) s.h.post(() -> {
            if (!s.applyDriveInPark("picked in the app")) s.pendingDrive = true;
        });
    }

    /** This drive's start has been handled. In memory on purpose: BYD force-stops every
     *  third-party app at each ACC off, so a fresh process means a new start (seen on the car
     *  2026-11-08: a quick off/on killed us before we ever read the car as off). Also cleared
     *  when the car reads off (checked every poll, and when the screen goes dark). */
    private static volatile boolean seatDone, sunshadeDone;
    static volatile int seatDriver = -1, seatPass = -1;   // what each front seat is doing now, a Seats choice or -1
    static volatile int seatRearLeft = -1, seatRearRight = -1;   // rear seat heat level (Seats.OFF/HEAT_LOW/HEAT_HIGH) or -1
    static volatile int wheelHeat = -1;                   // steering wheel heat (WHEEL_OFF..WHEEL_HIGH) or -1
    static volatile float outsideTemp = Float.NaN;          // last outside temperature reading (°C), or NaN
    private int seatTries, sunshadeTries;
    private final int[] lastSeatPick = {-1, -1};
    private final long[] lastSeatAt = {0, 0};
    private final Runnable autoReapply = () -> {
        for (boolean d : new boolean[]{true, false}) {
            if (Seats.isAuto(seatPick(this, d))) applySeat(d, "auto temps changed");
        }
        for (boolean l : new boolean[]{true, false}) {
            if (Seats.isAuto(rearSeatPick(this, l))) applyRearSeat(l, "auto temps changed");
        }
        if (Seats.isWheelAuto(wheelPick(this))) applyWheel("auto temps changed");
    };

    static int seatPick(Context c, boolean driver) {
        int v = c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(driver ? KEY_SEAT_DRIVER : KEY_SEAT_PASS, Seats.OFF);
        return Seats.valid(v) ? v : Seats.OFF;
    }

    static int rearSeatPick(Context c, boolean left) {
        int v = c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(left ? KEY_SEAT_REAR_LEFT : KEY_SEAT_REAR_RIGHT, Seats.OFF);
        return Seats.validRear(v) ? v : Seats.OFF;
    }

    static int wheelPick(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        int v = p.contains(KEY_WHEEL_HEAT) ? p.getInt(KEY_WHEEL_HEAT, Seats.WHEEL_OFF)
                : Seats.wheelFromExp3(p.getInt(KEY_WHEEL_EXP3, 0));
        return Seats.validWheel(v) ? v : Seats.WHEEL_OFF;
    }

    static int sunshadePick(Context c) {
        int v = c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_SUNSHADE, Sunshade.OFF);
        return Sunshade.valid(v) ? v : Sunshade.OFF;
    }

    static int sunshadeBelow(Context c) {
        return Sunshade.clampTemp(c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_SUNSHADE_BELOW, Sunshade.DEFAULT_BELOW));
    }

    static int sunshadePercent(Context c) {
        return Sunshade.clampPercent(c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_SUNSHADE_PCT, Sunshade.DEFAULT_PERCENT));
    }

    static void setSunshadePick(Context c, int mode) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_SUNSHADE, Sunshade.valid(mode) ? mode : Sunshade.OFF).apply();
        sunshadeDone = true;   // picking it now is not a car start (Open now is the button for now)
        sync(c);
    }

    static void setSunshadeBelow(Context c, int below) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_SUNSHADE_BELOW, Sunshade.clampTemp(below)).apply();
    }

    static void setSunshadePercent(Context c, int pct) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_SUNSHADE_PCT, Sunshade.clampPercent(pct)).apply();
    }

    /** Open the electric sunshade right now (the "Open now" button in the Sunshade box). A plain
     *  call inside the app, not a service action: the service is exported for the watchdog, and
     *  an action would let any other app on the car work the blind. */
    static void openSunshadeNow(Context c) {
        final NagService s = self;
        if (s == null) {
            sync(c);
            return;
        }
        s.h.post(() -> s.openSunshadeNow("app"));
    }

    static boolean anySeatAuto(Context c) {
        return Seats.isAuto(seatPick(c, true)) || Seats.isAuto(seatPick(c, false))
                || Seats.isAuto(rearSeatPick(c, true)) || Seats.isAuto(rearSeatPick(c, false))
                || Seats.isWheelAuto(wheelPick(c));
    }

    static boolean seatsPicked(Context c) {
        return seatPick(c, true) != Seats.OFF || seatPick(c, false) != Seats.OFF
                || rearSeatPick(c, true) != Seats.OFF || rearSeatPick(c, false) != Seats.OFF
                || wheelPick(c) != Seats.WHEEL_OFF;
    }

    static int seatHeatBelow(Context c) {
        return Seats.clampTemp(c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_SEAT_HEAT_BELOW, Seats.DEFAULT_HEAT_BELOW));
    }

    static int seatFanAbove(Context c) {
        return Seats.clampTemp(c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_SEAT_FAN_ABOVE, Seats.DEFAULT_FAN_ABOVE));
    }

    static int seatAutoLevel(Context c) {
        return Seats.clampAutoLevel(c.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_SEAT_AUTO_LEVEL, Seats.DEFAULT_AUTO_LEVEL));
    }

    static boolean seatOccupancyOnly(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_SEAT_OCCUPANCY, false);
    }

    static void setSeatOccupancyOnly(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_SEAT_OCCUPANCY, on).apply();
        sync(c);
    }

    /** Save a seat's choice and switch that seat to it now. */
    static void setSeatPick(Context c, boolean driver, int pick) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(driver ? KEY_SEAT_DRIVER : KEY_SEAT_PASS, pick).apply();
        c.startForegroundService(new Intent(c, NagService.class).setAction(ACTION_SEATS)
                .putExtra("driver", driver));
    }

    /** Save a rear seat's heat choice and switch that seat to it now. */
    static void setRearSeatPick(Context c, boolean left, int pick) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(left ? KEY_SEAT_REAR_LEFT : KEY_SEAT_REAR_RIGHT, pick).apply();
        c.startForegroundService(new Intent(c, NagService.class).setAction(ACTION_SEATS)
                .putExtra("target", left ? "rear_left" : "rear_right"));
    }

    /** Save heated steering wheel choice and switch it now. */
    static void setWheelPick(Context c, int pick) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_WHEEL_HEAT, pick).apply();
        c.startForegroundService(new Intent(c, NagService.class).setAction(ACTION_SEATS)
                .putExtra("target", "wheel"));
    }

    /** Save auto mode temperatures and level; apply now if any seat or the wheel is set to Auto. */
    static void setSeatAutoTemps(Context c, int heatBelow, int fanAbove, int autoLevel) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_SEAT_HEAT_BELOW, Seats.clampTemp(heatBelow))
                .putInt(KEY_SEAT_FAN_ABOVE, Seats.clampTemp(fanAbove))
                .putInt(KEY_SEAT_AUTO_LEVEL, Seats.clampAutoLevel(autoLevel)).apply();
        if (anySeatAuto(c)) {
            c.startForegroundService(new Intent(c, NagService.class).setAction(ACTION_SEATS));
        }
    }

    private static String seatWord(int pick) {
        return Seats.valid(pick) ? Seats.WORDS[pick] : "unknown";
    }

    /** On the handler thread. */
    private void applySeat(boolean driver, String why) {
        if (!adas.isReady()) {
            adas.connect();
            return;
        }
        int pick = seatPick(this, driver);
        String seat = driver ? "driver" : "passenger";
        int want = pick;
        boolean occOnly = !driver && seatOccupancyOnly(this);
        if (Seats.holdOff(occOnly, occOnly ? seatTaken(Seats.SEAT_PASSENGER) : -1)) {
            Log.w(TAG, "seat passenger: nobody in it, stays off (" + why + ")");
            want = Seats.OFF;
        } else if (Seats.isAuto(pick)) {
            float t = adas.outsideTemp();
            if (!Float.isNaN(t)) outsideTemp = t;
            want = Seats.resolve(pick, outsideTemp, seatHeatBelow(this), seatFanAbove(this), seatAutoLevel(this));
            if (want < 0) {
                Log.w(TAG, "seat " + seat + " auto: no outside temp yet (" + why + ")");
                return;
            }
            Log.w(TAG, "seat " + seat + " auto: outside " + outsideTemp + "C -> " + Seats.WORDS[want] + " (" + why + ")");
        }
        if (want == Seats.OFF) {
            // Switch off whichever is running. The heater only when it reads on.
            if (adas.seatFan(driver) != 0) Log.w(TAG, "seat " + seat + " fan -> off (" + why + ") reply " + adas.setSeatFan(driver, 0));
            if (adas.seatHeat(driver) > 0) Log.w(TAG, "seat " + seat + " heat -> off (" + why + ") reply " + adas.setSeatHeat(driver, 0));
        } else {
            // One write: the car switches the other one off itself.
            int level = Seats.pickLevel(want);
            int r = Seats.heat(want) ? adas.setSeatHeat(driver, level) : adas.setSeatFan(driver, level);
            Log.w(TAG, "seat " + seat + " -> " + Seats.WORDS[want] + " (" + why + ") reply " + r);
        }
        busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + 4000);
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                seatDriver = adas.seatNow(true);
                seatPass = adas.seatNow(false);
                Log.w(TAG, "seat: now driver=" + seatWord(seatDriver) + " passenger=" + seatWord(seatPass));
            }
        }, 2500);
    }

    /** On the handler thread. */
    private void applyRearSeat(boolean left, String why) {
        if (!adas.isReady()) {
            adas.connect();
            return;
        }
        int pick = rearSeatPick(this, left);
        String seat = left ? "rear left" : "rear right";
        int want = pick;
        boolean occOnly = seatOccupancyOnly(this);
        if (Seats.holdOff(occOnly, occOnly ? seatTaken(left ? Seats.SEAT_REAR_LEFT : Seats.SEAT_REAR_RIGHT) : -1)) {
            Log.w(TAG, "seat " + seat + ": nobody in it, stays off (" + why + ")");
            want = Seats.OFF;
        } else if (Seats.isAuto(pick)) {
            float t = adas.outsideTemp();
            if (!Float.isNaN(t)) outsideTemp = t;
            want = Seats.resolveRear(pick, outsideTemp, seatHeatBelow(this), seatAutoLevel(this));
            if (want < 0) {
                Log.w(TAG, "seat " + seat + " auto: no outside temp yet (" + why + ")");
                return;
            }
            Log.w(TAG, "seat " + seat + " auto: outside " + outsideTemp + "C -> " + Seats.WORDS[want] + " (" + why + ")");
        }
        // Off: only when the heater reads on, as for the front seats.
        if (want == Seats.OFF && adas.rearSeatHeat(left) <= 0) return;
        int level = Seats.pickLevel(want);
        int r = adas.setRearSeatHeat(left, level);
        Log.w(TAG, "seat " + seat + " -> " + Seats.WORDS[want] + " (" + why + ") reply " + r);
        busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + 4000);
        h.postDelayed(() -> {
            seatRearLeft = Seats.now(-1, adas.rearSeatHeat(true));
            seatRearRight = Seats.now(-1, adas.rearSeatHeat(false));
            Log.w(TAG, "seat rear: now left=" + seatWord(seatRearLeft) + " right=" + seatWord(seatRearRight));
        }, 2500);
    }

    /** On the handler thread. */
    private void applyWheel(String why) {
        if (!adas.isReady()) {
            adas.connect();
            return;
        }
        int pick = wheelPick(this);
        int want = pick;
        if (Seats.isWheelAuto(pick)) {
            float t = adas.outsideTemp();
            if (!Float.isNaN(t)) outsideTemp = t;
            want = Seats.resolveWheel(pick, outsideTemp, seatHeatBelow(this), seatAutoLevel(this));
            if (want < 0) {
                Log.w(TAG, "wheel heat auto: no outside temp yet (" + why + ")");
                return;
            }
            Log.w(TAG, "wheel heat auto: outside " + outsideTemp + "C -> " + Seats.WHEEL_WORDS[want] + " (" + why + ")");
        }
        boolean off = want == Seats.WHEEL_OFF;
        if (off && adas.steeringWheelHeat() <= Seats.WHEEL_OFF) return;   // off only when it reads on
        int r = adas.setSteeringWheelHeat(want);
        Log.w(TAG, "wheel heat -> " + Seats.WHEEL_WORDS[want] + " (" + why + ") reply " + r);
        busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + 4000);
        h.postDelayed(() -> {
            wheelHeat = adas.steeringWheelHeat();
            Log.w(TAG, "wheel heat: now=" + wheelHeat + " (raw state="
                    + adas.readSetting("getSteeringWheelHeatingState") + " gear="
                    + adas.readSetting("getSteeringWheelHeatingGear") + ")");
        }, 2500);
    }

    /**
     * Every poll, the once-per-start things in one place. The car reads off: arm them all for
     * the next start (carOff). The car is on: do what this start still owes, in this order:
     * who's driving, the sunshade, drive mode and regen, the update check, then the seats.
     * A new thing that happens once per start gets its step here and its re-arming in carOff.
     */
    private final PowerGate powerGate = new PowerGate();

    private void startTick() {
        seatDriver = adas.seatNow(true);
        seatPass = adas.seatNow(false);
        boolean anyAuto = anySeatAuto(this) || Sunshade.isCool(sunshadePick(this));
        hotCleanup();
        int power = adas.powerRaw();
        if (power != AdasClient.POWER_ON_RAW) {
            startupWifi.next(false, false, SystemClock.elapsedRealtime());
            h.removeCallbacks(startupWifiCheck);
        }
        if (power == Integer.MIN_VALUE) return;
        boolean wasOn = carOn;
        carOn = power == AdasClient.POWER_ON_RAW;
        // a new start gets the side camera's tries afresh, also when this process has lived
        // through the night ("no more tries this start" must not mean until the app restarts)
        if (carOn && !wasOn && sideCam != null) sideCam.forgive();
        if (carOn && !wasOn) rackAtStart();   // before the energy loop's first look this start
        if (power != AdasClient.POWER_ON_RAW) {
            // Only a confirmed off re-arms this start's things (PowerGate): one odd read
            // mid-drive used to make the next good read look like a fresh start.
            boolean was = powerGate.waiting();
            if (powerGate.off(power, AdasClient.POWER_ON_RAW, adas.speed(), SystemClock.elapsedRealtime())) {
                carOff(power);
            } else if (!was) {
                Log.w(TAG, "power reads " + power + ": waiting " + PowerGate.OFF_MS / 1000 + " s before treating the car as off");
                // Look every 2 s while it waits (the poll picks its next turn after this tick):
                // on the parked cadence the second look came up to a minute later, so "held for
                // 8 s" was two reads with nothing in between, and a real off took as long.
                wakeUntil = Math.max(wakeUntil, SystemClock.elapsedRealtime() + PowerGate.OFF_MS + 2 * WAKE_POLL_MS);
            }
            return;
        }
        powerGate.off(power, AdasClient.POWER_ON_RAW, Float.NaN, SystemClock.elapsedRealtime());
        lightLeftBehind();   // before anything this start takes the cabin's colour for a driver's
        driverNoticeAtStart();
        readExtras();
        if (anyAuto || uiOpen || (hotOn(this) && !hotDone)) {
            float t = adas.outsideTemp();
            if (!Float.isNaN(t)) outsideTemp = t;
        }
        startupWifiTick();
        sunshadeTick();
        hotTick();
        driveAtStart();
        if (navPending) navPending = !navAtStart();   // before dashAtStart, which asks once itself
        dashAtStart();
        Updater.checkOnStart(this, null);
        seatTick(anyAuto);
    }

    /** Live on the dash, once per start: the picture is taken down and put straight back up a
     *  few seconds in, and a presentation window once more later (Live.dashAfresh says why).
     *  The app is a fresh process at every start, so nothing here depends on what the last
     *  drive left behind. Handler thread. */
    private void dashAtStart() {
        if (dashDone) return;
        dashDone = true;
        if (!dashWanted(this)) return;
        navPending = !navAtStart();
        // #53: on two EU cars the picture only shows once BYD's navigation has been opened.
        // Whether it was running a little into each start goes in the event log (car report).
        final Context app = getApplicationContext();
        if (navWakeOn(this) && !justUpdated(this)) {
            final int start = ++startNo;   // a set of tries still running from before this ends at its next look
            h.postDelayed(() -> new Thread(() -> navWake(app, start), "naglab-navwake").start(), NAV_WAKE_AFTER_MS);
        }
        h.postDelayed(() -> new Thread(() -> event(app, "dash at start: BYD navigation " + bydNavState(app)
                + ", map shown " + android.provider.Settings.Global.getInt(app.getContentResolver(), FOCUS_KEY, Integer.MIN_VALUE)
                + ", navigation display " + navNowOf(app)), "naglab-navcheck").start(), 8_000);
        for (int look = 0; look < Live.DASH_AFRESH_MS.length; look++) {
            final int l = look;
            mainH.postDelayed(() -> dashAfresh(l), Live.DASH_AFRESH_MS[look]);
        }
    }

    /** Main thread. The loop puts the picture back up on its next turn, a quarter of a second on. */
    private void dashAfresh(int look) {
        if (!running || dash == null || !dash.showing() || !Live.dashAfresh(look, dash.overlay())) return;
        Log.w(TAG, "dash: car start, putting the picture up afresh (look " + look + ", was " + dash.how + ")");
        dash.hide();
        dashTriedAt = SystemClock.elapsedRealtime() - DASH_RETRY_MS;
    }

    /** The car reads off: everything that is done once per start is armed for the next one,
     *  and what was waiting for this drive's next Park is dropped. Handler thread. (Open at
     *  start arms itself in openTick. A fresh process is armed too: BYD force-stops the app at
     *  every power-off.) */
    private void carOff(int power) {
        carSeenOff();
        if (seatDone || sunshadeDone) Log.w(TAG, "seat: car not on (" + power + "), armed");
        seatDone = false;
        seatTries = 0;
        sunshadeDone = false;
        sunshadeTries = 0;
        hotDone = false;
        hotTries = 0;
        if (ventAt > 0) {
            // the car went off inside the airing minute: shut them now (hotCleanup does it
            // again at the app's next start if BYD's force-stop gets in first)
            Log.w(TAG, "hot start: car off while airing, closing the windows");
            ventAt = 0;
            h.removeCallbacks(ventLoop);
            closeAired("car off");
        }
        keepOff.reset();
        rackCarOff();
        java.util.Arrays.fill(occ, -1);
        lastOccLog = "";
        startupWifi.reset();
        h.removeCallbacks(startupWifiCheck);
        wifiHold.reset();
        wifiHoldSaid = false;
        phoneOwed = null;
        keepWifi.reset();
        wifiJoin.reset();
        wifiGaveUpLogged = false;
        driveDone = false;
        dashDone = false;
        hookTries.reset();
        startNo++;                 // this start's BYD navigation tries stop here (navWake)
        navPending = false;
        pendingDrive = false;      // the next start sets it anyway
        pendingPhone = 0;
        Updater.resetRun();
        outsideTemp = Float.NaN;   // a start decides on a fresh reading, never last drive's
        noticeDone = false;
        // A seat move waiting for Park belongs to that drive. At the next start somebody is
        // already sitting in the seat: never move it under them.
        if (pendingSeat > 0) Log.w(TAG, "seat memory: car off, dropping the move to position " + pendingSeat);
        pendingSeat = 0;
    }

    /** Who's driving, once per start (an update restarting us mid-drive isn't a start). With a
     *  safety system off it always shows: the driver must be told (docs/adr/0002). */
    private void driverNoticeAtStart() {
        if (noticeDone) return;
        noticeDone = true;
        if (Drivers.two(this) && (!justUpdated(this) || !Drivers.safetyOff(this, Drivers.current(this)).isEmpty())) {
            Log.w(TAG, "driver notice: " + Drivers.current(this));
            mainH.post(() -> {
                if (drivers != null) drivers.notice();
            });
        }
    }

    /** The current driver's drive mode and regen, once per start (an update restarting us
     *  mid-drive isn't one). Not in Park, or the gear can't be read yet: it waits for the next
     *  Park like a driver switch does (the poll asks again), because drive mode and regen never
     *  change under the driver's foot. Up to 0.10.5-exp2 a first look that wasn't Park dropped
     *  it for the drive. */
    private void driveAtStart() {
        if (driveDone) return;
        driveDone = true;
        if (!justUpdated(this) && !applyDriveInPark("car start")) {
            pendingDrive = true;
            Log.w(TAG, "drive mode / regen: not in Park at the start, waiting for Park");
        }
        // #50: the car connects whichever phone it finds first; a little later, put the
        // driver's own phone on (the car's own reconnect would otherwise undo it).
        if (!justUpdated(this) && Drivers.phoneSync(this)) {
            h.postDelayed(() -> {
                int n = Drivers.current(this);
                if (!phoneToDriver(n, "car start")) pendingPhone = n;
            }, 20_000);
        }
    }

    /** The seats' part of a start: car on and not done -> switch the picked seats and steering
     *  wheel on, read back, retry a few times. Also every poll: an empty seat is switched off
     *  (the seat switch). */
    private void seatTick(boolean anyAuto) {
        boolean occOnly = seatOccupancyOnly(this);
        int heatBelow = seatHeatBelow(this), fanAbove = seatFanAbove(this), autoLevel = seatAutoLevel(this);
        boolean[] picked = {seatPick(this, false) != Seats.OFF, rearSeatPick(this, true) != Seats.OFF,
                rearSeatPick(this, false) != Seats.OFF};   // by Seats.SEAT_*
        if (occOnly && (picked[0] || picked[1] || picked[2])) {
            // Only the seats with a pick are asked about (a car without rear heat never is).
            // Switching ON waits for the start to be handled (the start loop below puts occupied
            // seats on). Switching OFF an empty seat happens any time, including the first look
            // after a start or an app restart: a fan left running from before (#17) goes off too.
            int[] raw = new int[3];
            for (int s = 0; s < 3; s++) {
                if (!picked[s]) continue;
                boolean rear = s != Seats.SEAT_PASSENGER, left = s == Seats.SEAT_REAR_LEFT;
                int before = occ[s];
                raw[s] = adas.seatTakenRaw(s);
                int now = Seats.taken(raw[s]);
                // An unknown answer keeps the last known one, so empty -> unknown -> someone still counts.
                if (now >= 0) occ[s] = now;
                int want = rear ? Seats.resolveRear(rearSeatPick(this, left), outsideTemp, heatBelow, autoLevel)
                        : Seats.resolve(seatPick(this, false), outsideTemp, heatBelow, fanAbove, autoLevel);
                int act = Seats.occupancyAction(before, now, want);
                int running = !rear ? seatPass : left ? seatRearLeft : seatRearRight;
                String why = act == Seats.OFF ? "nobody in it" : "someone sat down";
                // Off also when the seat couldn't be read just now: the apply reads it again
                // and only writes to a fan or heater that's running.
                if (act > Seats.OFF ? seatDone : act == Seats.OFF && running != Seats.OFF) {
                    if (rear) applyRearSeat(left, why); else applySeat(false, why);
                }
            }
            String sig = raw[0] + "/" + raw[1] + "/" + raw[2];
            if (!sig.equals(lastOccLog)) {
                lastOccLog = sig;
                Log.w(TAG, "seat: someone sitting? passenger=" + raw[0] + " rear left=" + raw[1]
                        + " rear right=" + raw[2] + " (1 empty, 2 someone)");
            }
        }
        if (seatDone || !seatsPicked(this)) return;
        if (justUpdated(this)) {
            // An install or update restarts us with the car on: not a start. A seat someone
            // switched off by hand this drive stays off (empty seats were handled above).
            Log.w(TAG, "seat: app just updated, not a car start");
            seatDone = true;
            return;
        }
        if (seatTries == 0) {
            Log.w(TAG, "seat: car on, now driver=" + seatDriver + " passenger=" + seatPass
                    + " rear=" + seatRearLeft + "/" + seatRearRight + " wheel=" + wheelHeat
                    + (anyAuto ? " outside=" + outsideTemp + "C" : ""));
        }
        boolean ok = true;
        for (boolean driver : new boolean[]{true, false}) {
            int pick = seatPick(this, driver);
            if (pick == Seats.OFF) continue;
            if (!driver) {
                int hold = Seats.startHold(occOnly, occ[Seats.SEAT_PASSENGER], seatTries);
                if (hold == Seats.START_SKIP) continue;   // empty: someone sitting down switches it on
                if (hold == Seats.START_WAIT) {
                    ok = false;   // the car hasn't said yet whether anyone is in it
                    continue;
                }
            }
            int want = Seats.resolve(pick, outsideTemp, heatBelow, fanAbove, autoLevel);
            if (want < 0) {
                ok = false;   // waiting for the outside temperature reading at power-on
                continue;
            }
            if (want == Seats.OFF) continue;   // auto in deadband: leave seat off
            int now = driver ? seatDriver : seatPass;
            if (now == want) continue;
            ok = false;
            applySeat(driver, "car start");
        }
        for (boolean left : new boolean[]{true, false}) {
            int pick = rearSeatPick(this, left);
            if (pick == Seats.OFF) continue;
            int hold = Seats.startHold(occOnly, occ[left ? Seats.SEAT_REAR_LEFT : Seats.SEAT_REAR_RIGHT], seatTries);
            if (hold == Seats.START_SKIP) continue;
            if (hold == Seats.START_WAIT) {
                ok = false;
                continue;
            }
            int want = Seats.resolveRear(pick, outsideTemp, heatBelow, autoLevel);
            if (want < 0) {
                ok = false;
                continue;
            }
            if (want == Seats.OFF) continue;
            int now = left ? seatRearLeft : seatRearRight;
            if (now == want) continue;
            ok = false;
            applyRearSeat(left, "car start");
        }
        int wPick = wheelPick(this);
        if (wPick != Seats.WHEEL_OFF) {
            int wWant = Seats.resolveWheel(wPick, outsideTemp, heatBelow, autoLevel);
            if (wWant < 0) {
                ok = false;
            } else if (wWant != Seats.WHEEL_OFF && wheelHeat != wWant) {
                ok = false;
                applyWheel("car start");
            }
        }
        if (ok || ++seatTries > 3) {
            Log.w(TAG, "seat: start done (" + (ok ? "set" : "gave up") + ") driver=" + seatDriver
                    + " passenger=" + seatPass + " rear=" + seatRearLeft + "/" + seatRearRight + " wheel=" + wheelHeat);
            seatDone = true;
            seatTries = 0;
        }
    }

    /** This start's drive mode and regen have been handled. Cleared when the car reads off. */
    private boolean driveDone;
    /** A driver switch's HUD, waiting for the car to stand still. Kept over a car off: the next
     *  start doesn't set the HUD by itself. Handler thread. */
    private boolean pendingHud;

    /** The current driver's HUD on/off, height and brightness, only while standing still (the picture
     *  in front of the driver doesn't jump while driving). False = not now. */
    private boolean applyHud(String why) {
        if (!Drivers.hudSync(this) || !Drivers.two(this)) return true;
        int cur = Drivers.current(this);
        int wantPower = Drivers.hudPower(this, cur);
        int[] want = Drivers.hud(this, cur);
        if (want == null && wantPower == 0) return true;   // never kept: the HUD stays as it is
        if (!adas.isReady() || DriverPage.hudNow(adas.speed()) != DriverPage.NOW) return false;
        Log.w(TAG, "hud: driver " + cur + "'s (" + why + ")");
        if (wantPower != 0) {
            adas.setHudPower(wantPower);
            final int sent = wantPower;
            final int who = cur;
            h.postDelayed(() -> {
                if (adas == null || !adas.isReady()) return;
                int read = adas.hudPower();
                Log.w(TAG, "hud: driver " + who + "'s power " + sent + ", reads " + read + " after " + HUD_POWER_READ_MS + " ms");
            }, HUD_POWER_READ_MS);
            if (wantPower == DriverKeys.HUD_POWER_OFF) return true;
        }
        if (want != null) adas.setHud(want[0], want[1]);
        return true;
    }

    /** A driver switch's temperature, waiting for the A/C to be on (and Hot day start's Max
     *  minute to end). Handler thread. */
    private boolean pendingTemp;

    /** The current driver's set temperature. False = not now (A/C off, Hot day start busy). */
    private boolean applyTemp(String why) {
        if (!Drivers.tempSync(this) || !Drivers.two(this)) return true;
        int want = Drivers.temp(this, Drivers.current(this));
        if (want == 0) return true;   // never kept: the temperature stays as it is
        if (!adas.isReady() || !DriverKeys.tempNow(adas.acStateRaw(), coolAt != 0)) return false;
        if (adas.setTempMain() == want) return true;
        Log.w(TAG, "temp: driver " + Drivers.current(this) + "'s " + want + " C (" + why + ")");
        adas.setTempDriver(want);
        return true;
    }

    /** The temperature starts or stops following the driver (Edit drivers > Save). On: the
     *  temperature set now is the current driver's. Off: left as it is. */
    static void tempFollow(Context c, final boolean on) {
        final Context app = c.getApplicationContext();
        Drivers.setTempSync(app, on);
        final NagService s = self;
        if (!on || s == null || s.h == null) return;
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady()) return;
            int now = s.adas.setTempMain();
            Drivers.saveTemp(app, Drivers.current(app), now);
            Log.w(TAG, "temp: following the driver, driver " + Drivers.current(app) + " keeps " + now);
        });
    }

    /** The HUD starts or stops following the driver (Edit drivers > Save). On: what the HUD
     *  shows now is the current driver's. Off: it's left as it is. */
    static void hudFollow(Context c, final boolean on) {
        final Context app = c.getApplicationContext();
        Drivers.setHudSync(app, on);
        final NagService s = self;
        if (!on || s == null || s.h == null) return;
        s.h.post(() -> {
            if (s.adas == null || !s.adas.isReady()) return;
            int[] now = s.adas.hud();
            int pwr = s.adas.hudPower();
            Drivers.saveHud(app, Drivers.current(app), now);
            Drivers.saveHudPower(app, Drivers.current(app), pwr);
            Log.w(TAG, "hud: following the driver, driver " + Drivers.current(app) + " keeps " + now[0] + "/" + now[1] + " power=" + pwr);
        });
    }

    /** A driver switch's (or a new pick's) drive mode and regen, waiting for Park. Handler thread. */
    private boolean pendingDrive;

    /** Gap between setting the drive mode and the regen, so the regen goes to the new mode. */
    private static final long REGEN_AFTER_MODE_MS = 2_000L;
    /** The car's brake mode reads the new value only a moment after the write. */
    private static final long BRAKE_READ_BACK_MS = 1_500L;

    /**
     * The current driver's drive mode, then regen braking. Both change how the car drives, so
     * they are only ever sent in Park and standing still (DriverKeys.parkWrite). False = not now
     * (moving, gear unknown, car service not up): try again at the next Park. The car refuses
     * some changes in some modes; that is logged and left (no retry loop).
     */
    private boolean applyDriveInPark(String why) {
        boolean two = Drivers.two(this);
        int mode = Trips.CAR.setsDriveMode ? drivePick(this, KEY_DRIVE_MODE) : DriverKeys.LEAVE, regen = drivePick(this, KEY_REGEN),
                steer = drivePick(this, KEY_STEER_FEEL), brake = drivePick(this, KEY_BRAKE_FEEL);
        if (!two || (mode == DriverKeys.LEAVE && regen == DriverKeys.LEAVE && steer == DriverKeys.LEAVE
                && brake == DriverKeys.LEAVE)) return true;
        if (!adas.isReady()) return false;
        int gear = adas.gear();
        float speed = adas.speed();
        int m = DriverKeys.parkWrite(mode, DriverKeys.DRIVE_WRITE, two, gear, speed);
        int r = DriverKeys.parkWrite(regen, DriverKeys.REGEN_WRITE, two, gear, speed);
        int st = DriverKeys.parkWrite(steer, DriverKeys.STEER_WRITE, two, gear, speed);
        int bk = DriverKeys.parkWrite(brake, DriverKeys.BRAKE_WRITE, two, gear, speed);
        if (m == DriverKeys.WAIT || r == DriverKeys.WAIT || st == DriverKeys.WAIT || bk == DriverKeys.WAIT) return false;
        if (m != DriverKeys.NOTHING) {
            adas.setDriveMode(m);
            Log.w(TAG, "drive mode: " + DriverKeys.DRIVE_WORDS[mode] + " (" + why + ")");
            final int sent = m;
            h.postDelayed(() -> {
                int now = adas.driveMode();
                boolean shark = Trips.CAR == CarModel.SHARK_6;
                boolean took = now == DriverKeys.driveModeRead(sent, shark);
                if (!took) Log.w(TAG, "drive mode: car reads " + now + " after writing " + sent);
                // in the car report's events: whether it took (the Shark's first test, #57)
                event(getApplicationContext(), "drive mode " + DriverKeys.DRIVE_WORDS[sent] + " sent (" + why + "): "
                        + (took ? "car reads it" : "car reads " + now));
            }, REGEN_AFTER_MODE_MS / 2);
        }
        if (r != DriverKeys.NOTHING) {
            if (m != DriverKeys.NOTHING) h.postDelayed(() -> regenNow(why), REGEN_AFTER_MODE_MS);
            else regenNow(why);
        }
        if (st != DriverKeys.NOTHING) {
            if (m != DriverKeys.NOTHING) h.postDelayed(() -> steerNow(why), REGEN_AFTER_MODE_MS);
            else steerNow(why);
        }
        if (bk != DriverKeys.NOTHING) {
            if (m != DriverKeys.NOTHING) h.postDelayed(() -> brakeNow(why), REGEN_AFTER_MODE_MS);
            else brakeNow(why);
        }
        return true;
    }

    /** The steering feel half of applyDriveInPark, checked against Park again (it may run 2 s later). */
    private void steerNow(String why) {
        int pick = drivePick(this, KEY_STEER_FEEL);
        int st = adas.isReady()
                ? DriverKeys.parkWrite(pick, DriverKeys.STEER_WRITE, Drivers.two(this), adas.gear(), adas.speed())
                : DriverKeys.WAIT;
        if (st == DriverKeys.WAIT) {
            pendingDrive = true;
            return;
        }
        if (st == DriverKeys.NOTHING) return;
        int now = adas.setSteeringFeel(st);
        Log.w(TAG, "steering feel: " + DriverKeys.STEER_WORDS[pick] + " (" + why + ")"
                + (now == st ? "" : ", car reads " + now));
    }

    /** The brake feel half of applyDriveInPark, checked against Park again (it may run 2 s later). */
    private void brakeNow(String why) {
        int pick = drivePick(this, KEY_BRAKE_FEEL);
        int bk = adas.isReady()
                ? DriverKeys.parkWrite(pick, DriverKeys.BRAKE_WRITE, Drivers.two(this), adas.gear(), adas.speed())
                : DriverKeys.WAIT;
        if (bk == DriverKeys.WAIT) {
            pendingDrive = true;
            return;
        }
        if (bk == DriverKeys.NOTHING) return;
        adas.setBrakeFeel(bk);
        Log.w(TAG, "brake feel: " + DriverKeys.BRAKE_WORDS[pick] + " (" + why + ")");
        final int sent = bk;
        h.postDelayed(() -> {
            int now = adas.brakeFeel();
            Log.w(TAG, "brake feel: car reads " + now + (now == DriverKeys.brakeRead(sent) ? " (as sent)" : " after writing " + sent));
        }, BRAKE_READ_BACK_MS);
    }

    /** The regen half of applyDriveInPark, checked against Park again (it may run 2 s later). */
    private void regenNow(String why) {
        int pick = drivePick(this, KEY_REGEN);
        int r = adas.isReady()
                ? DriverKeys.parkWrite(pick, DriverKeys.REGEN_WRITE, Drivers.two(this), adas.gear(), adas.speed())
                : DriverKeys.WAIT;
        if (r == DriverKeys.WAIT) {
            pendingDrive = true;
            return;
        }
        if (r == DriverKeys.NOTHING) return;
        int now = adas.setRegen(r);
        Log.w(TAG, "regen: " + DriverKeys.REGEN_WORDS[pick] + " (" + why + ")"
                + (now == r ? "" : ", car reads " + now + " (it refuses in some drive modes)"));
    }

    /** Open the sunshade once per car start when that is picked (Always, or When cool and it is). */
    private void sunshadeTick() {
        if (sunshadeDone) return;
        int mode = sunshadePick(this);
        if (mode == Sunshade.OFF) {
            // Off at this start is this start's answer. Left open, a switch to a driver who has
            // the sunshade picked opened it in the middle of a drive: only when the driver before
            // had it off. A switch never runs what belongs to a start.
            sunshadeDone = true;
            return;
        }
        if (justUpdated(this)) {
            // an install or update restarts us with the car on: not a start, leave the blind alone
            Log.w(TAG, "sunshade: app just updated, not a car start");
            sunshadeDone = true;
            return;
        }
        int below = sunshadeBelow(this);
        int decision = Sunshade.shouldOpen(mode, outsideTemp, below);
        if (decision == Sunshade.WAIT) {
            if (++sunshadeTries > 5) {
                Log.w(TAG, "sunshade: gave up waiting for outside temp");
                sunshadeDone = true;
                sunshadeTries = 0;
            }
            return;
        }
        if (decision == Sunshade.NO) {
            Log.w(TAG, "sunshade: outside " + outsideTemp + "C >= " + below + "C, leaving closed");
            sunshadeDone = true;
            sunshadeTries = 0;
            return;
        }
        int targetPct = sunshadePercent(this);
        int pct = adas.sunshadePercent();
        int step = Sunshade.openStep(targetPct, pct);
        if (step == Sunshade.ALREADY) {
            Log.w(TAG, "sunshade: already open (" + pct + "% >= " + targetPct + "%)");
            sunshadeDone = true;
            sunshadeTries = 0;
            return;
        }
        if (step == Sunshade.CANT_TELL) {
            if (++sunshadeTries > 3) {
                Log.w(TAG, "sunshade: no reading of where the blind is, left alone (part open could close it)");
                sunshadeDone = true;
                sunshadeTries = 0;
            }
            return;
        }
        int r = adas.openSunshade(targetPct);
        Log.w(TAG, "sunshade: open to " + targetPct + "% (car start" + (mode == Sunshade.COOL ? ", outside " + outsideTemp + "C < " + below + "C" : "")
                + ") reply " + r);
        if (r != Integer.MIN_VALUE || ++sunshadeTries > 3) {
            sunshadeDone = true;
            sunshadeTries = 0;
        }
    }

    // ---- Hot day start (#41, see HotStart): A/C on + Max cooling once per start when it's hot,
    // and with "Air out the windows" the side windows open a little for the first minute in
    // Park. Car-wide, not per driver.
    static final String KEY_HOT = "hot_start", KEY_HOT_ABOVE = "hot_above", KEY_HOT_VENT = "hot_vent", KEY_HOT_DRIVE = "hot_vent_drive", KEY_HOT_PCT = "hot_vent_pct", KEY_HOT_AFTER = "hot_after",
            KEY_HOT_MASK = "hot_aired_mask", KEY_HOT_LAST_AT = "hot_last_at", KEY_HOT_LAST_TEMP = "hot_last_temp",
            KEY_HOT_LAST_AIRED = "hot_last_aired";
    private static volatile boolean hotDone;
    private int hotTries;
    /** When the windows were opened this start (elapsedRealtime), 0 = not airing. */
    private long ventAt;
    /** When the app put Max cooling on (elapsedRealtime), 0 = it didn't. */
    private long coolAt;
    /** Set temperature and fan a few seconds after the app put Max on (0 = not read). */
    private int coolTemp, coolWind, coolBefore;
    private static final long VENT_LOOK_MS = 2_000L;

    static boolean hotOn(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_HOT, false);
    }

    static int hotAbove(Context c) {
        return HotStart.clampTemp(c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HOT_ABOVE, HotStart.DEFAULT_ABOVE));
    }

    static boolean hotVent(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_HOT_VENT, true);
    }

    static void setHotOn(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_HOT, on).apply();
        hotDone = true;   // switching it on now is not a car start
        sync(c);
    }

    static void setHotAbove(Context c, int t) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_HOT_ABOVE, HotStart.clampTemp(t)).apply();
    }

    static int hotVentPct(Context c) {
        return HotStart.ventPct(c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HOT_PCT, HotStart.VENT_PCT));
    }

    static void setHotVentPct(Context c, int p) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_HOT_PCT, HotStart.ventPct(p)).apply();
    }

    /** After Max: 0 = as before, else a set temperature. */
    static int hotAfter(Context c) {
        return HotStart.clampAfter(c.getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HOT_AFTER, HotStart.AFTER_BEFORE));
    }

    static void setHotAfter(Context c, int t) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_HOT_AFTER, HotStart.clampAfter(t)).apply();
    }

    /** true = the aired windows stay open for the rest of the minute when you drive off. */
    static boolean hotVentDrive(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_HOT_DRIVE, false);
    }

    static void setHotVentDrive(Context c, boolean keep) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_HOT_DRIVE, keep).apply();
    }

    static void setHotVent(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_HOT_VENT, on).apply();
    }

    /** The last hot start for the box: {when (wall ms), temp, aired 0/1}, or null. */
    static long[] hotLast(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        long at = p.getLong(KEY_HOT_LAST_AT, 0);
        if (at <= 0) return null;
        return new long[]{at, p.getInt(KEY_HOT_LAST_TEMP, 0), p.getBoolean(KEY_HOT_LAST_AIRED, false) ? 1 : 0};
    }

    private static final long HOT_RETRY_MS = 1_000L;
    private static final int HOT_TRIES = 20;
    private final Runnable hotRetry = () -> {
        if (hotDone || adas.powerRaw() != AdasClient.POWER_ON_RAW) return;
        float t = adas.outsideTemp();
        if (!Float.isNaN(t)) outsideTemp = t;
        hotTick();
    };

    /** Once per start: hot -> A/C on + Max cooling, then (Park only) air the windows. */
    private void hotTick() {
        if (hotDone) return;
        if (!hotOn(this)) {
            hotDone = true;   // Off at this start is this start's answer (like the sunshade)
            return;
        }
        if (justUpdated(this)) {
            Log.w(TAG, "hot start: app just updated, not a car start");
            hotDone = true;
            return;
        }
        int lock = adas.lockRaw();
        int decision = HotStart.decide(true, outsideTemp, hotAbove(this), lock);
        if (decision == HotStart.WAIT) {
            // The outside temperature often isn't readable for the first second or two after
            // power-on. Waiting for the next 10 s poll was too slow: on the car (14 Dec 2026)
            // the decision came 11 s after power-on, by then the driver was in R and the
            // windows were left shut. Look again every second instead.
            if (++hotTries > HOT_TRIES) {
                Log.w(TAG, "hot start: gave up waiting for outside temp");
                hotDone = true;
                return;
            }
            h.removeCallbacks(hotRetry);
            h.postDelayed(hotRetry, HOT_RETRY_MS);
            return;
        }
        h.removeCallbacks(hotRetry);
        hotDone = true;
        if (decision == HotStart.NO) {
            Log.w(TAG, "hot start: outside " + outsideTemp + "C, above " + hotAbove(this) + "C picked, lock " + lock + ": nothing to do");
            return;
        }
        int ac = adas.acStateRaw();
        if (HotStart.acNeedsOn(ac)) Log.w(TAG, "hot start: A/C on (read " + ac + ") reply " + adas.acOn());
        int cool = adas.maxCoolRaw();
        int t0 = adas.setTempMain(), w0 = adas.windLevel();
        coolAt = 0;
        coolTemp = coolWind = 0;
        coolBefore = t0;
        if (HotStart.looksMax(cool, t0, w0)) {
            Log.w(TAG, "hot start: Max cooling already on (read " + cool + ", " + t0 + " C, fan " + w0 + "), left to the driver");
        } else {
            int r = adas.setMaxCool(true);
            coolAt = SystemClock.elapsedRealtime();
            Log.w(TAG, "hot start: Max cooling on (read " + cool + ", " + t0 + " C, fan " + w0 + ") reply " + r);
            h.postDelayed(() -> {
                if (coolAt == 0) return;
                coolTemp = adas.setTempMain();
                coolWind = adas.windLevel();
                Log.w(TAG, "hot start: Max cooling looks like " + coolTemp + " C, fan " + coolWind + " (flag " + adas.maxCoolRaw() + ")");
            }, 4_000);
            h.postDelayed(coolOff, HotStart.MAX_COOL_MS);
        }
        boolean aired = false;
        if (hotVent(this)) {
            int gear = adas.gear();
            float speed = adas.speed();
            if (HotStart.mayOpen(gear, speed)) {
                aired = openAired();
            } else {
                Log.w(TAG, "hot start: not in Park (gear " + gear + ", " + speed + " km/h), windows left alone");
            }
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putLong(KEY_HOT_LAST_AT, System.currentTimeMillis())
                .putInt(KEY_HOT_LAST_TEMP, Math.round(outsideTemp)).putBoolean(KEY_HOT_LAST_AIRED, aired).apply();
        busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + HotStart.VENT_MS + 10_000);
    }

    /** Open the front windows that are shut (or nearly) to the airing gap and remember which. */
    private boolean openAired() {
        int mask = 0;
        StringBuilder log = new StringBuilder();
        for (int w = 0; w < HotStart.WINDOWS; w++) {
            int pct = adas.windowPercent(w);
            log.append(' ').append(pct);
            if (!HotStart.openThis(pct, hotVentPct(this))) continue;
            // remembered BEFORE the write: if BYD force-stops us right after, the next start closes it
            mask = HotStart.maskWith(mask, w);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_HOT_MASK, mask).commit();
            int r = adas.setWindowPercent(w, hotVentPct(this));
            if (r == Integer.MIN_VALUE) {
                mask &= ~(1 << w);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_HOT_MASK, mask).commit();
            }
        }
        Log.w(TAG, "hot start: windows read" + log + ", opening to " + hotVentPct(this) + "% mask " + mask);
        if (mask == 0) return false;
        ventAt = SystemClock.elapsedRealtime();
        h.postDelayed(ventLoop, VENT_LOOK_MS);
        return true;
    }

    /** Every 2 s while airing: shut them when the minute is up or the car leaves Park. */
    private final Runnable ventLoop = new Runnable() {
        @Override
        public void run() {
            if (ventAt == 0) return;
            int power = adas.powerRaw();
            int gear = adas.gear();
            float speed = adas.speed();
            long since = SystemClock.elapsedRealtime() - ventAt;
            if (HotStart.keepOpen(since, gear, speed, power == AdasClient.POWER_ON_RAW, hotVentDrive(NagService.this))) {
                h.postDelayed(this, VENT_LOOK_MS);
                return;
            }
            ventAt = 0;
            closeAired(since >= HotStart.VENT_MS ? "minute up" : "gear " + gear + ", " + speed + " km/h, power " + power);
        }
    };

    private final Runnable coolOff = () -> {
        if (coolAt == 0) return;
        int cool = adas.maxCoolRaw();
        long since = SystemClock.elapsedRealtime() - coolAt;
        int tNow = adas.setTempMain(), wNow = adas.windLevel();
        if (HotStart.coolOffNow(true, cool, since, tNow, wNow, coolTemp, coolWind)) {
            Log.w(TAG, "hot start: Max cooling off after the minute reply " + adas.setMaxCool(false));
            final int before = coolBefore, pick = hotAfter(this);
            h.postDelayed(() -> {
                int t = adas.setTempMain();
                Log.w(TAG, "hot start: after Max off " + t + " C, fan " + adas.windLevel() + " (flag " + adas.maxCoolRaw() + ")");
                int want = HotStart.afterTarget(pick, before, t);
                if (want == 0) return;
                Log.w(TAG, "hot start: set temperature back to " + want + " C (" + (pick == 0 ? "as before" : "picked")
                        + ") reply " + adas.setTempBoth(want));
                h.postDelayed(() -> Log.w(TAG, "hot start: set temperature now reads " + adas.setTempMain() + " C"), 3_000);
            }, 4_000);
        } else {
            Log.w(TAG, "hot start: Max cooling left as it is (flag " + cool + ", " + tNow + " C, fan " + wNow
                    + "; at on " + coolTemp + " C, fan " + coolWind + ")");
        }
        coolAt = 0;
    };

    /** Close the windows the app opened (KEY_HOT_MASK), read back 3 s later, one more go. */
    private void closeAired(String why) {
        int mask = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HOT_MASK, 0);
        if (mask == 0) return;
        for (int w = 0; w < HotStart.WINDOWS; w++) {
            if (!HotStart.inMask(mask, w)) continue;
            int pct = adas.windowPercent(w);
            if (HotStart.closeThis(pct, hotVentPct(this))) adas.setWindowPercent(w, 0);
            else Log.w(TAG, "hot start: window " + w + " opened further by hand (" + pct + "%), left");
        }
        Log.w(TAG, "hot start: closing the aired windows (" + why + ")");
        h.postDelayed(() -> checkClosed(1), 3_000);
    }

    private void checkClosed(int go) {
        int mask = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HOT_MASK, 0);
        int still = 0;
        StringBuilder log = new StringBuilder();
        for (int w = 0; w < HotStart.WINDOWS; w++) {
            if (!HotStart.inMask(mask, w)) continue;
            int pct = adas.windowPercent(w);
            log.append(' ').append(pct);
            if ((pct < 0 || pct > 3) && HotStart.closeThis(pct)) {
                still = HotStart.maskWith(still, w);
                if (go < 2) adas.setWindowPercent(w, 0);
            }
        }
        Log.w(TAG, "hot start: windows read" + log + " after closing (go " + go + ")");
        if (still != 0 && go < 2) {
            h.postDelayed(() -> checkClosed(go + 1), 3_000);
            return;
        }
        if (still != 0) Log.w(TAG, "hot start: windows still open after two goes, mask " + still);
        // Only clear what is shut (an unreadable or stuck one stays for hotCleanup at the next start).
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_HOT_MASK, still).commit();
    }

    /** Windows the app opened and never saw shut (BYD force-stopped it inside the minute): shut
     *  them as soon as the car answers. Every poll, car on or off; costs nothing when the mask is 0. */
    private void hotCleanup() {
        if (ventAt != 0 || !adas.isReady()) return;
        if (getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_HOT_MASK, 0) == 0) return;
        if (cleanupAt > 0 && SystemClock.elapsedRealtime() - cleanupAt < 30_000) return;
        cleanupAt = SystemClock.elapsedRealtime();
        closeAired("left open by an earlier run");
    }

    private long cleanupAt;

    /** On the handler thread: explicit "Open now" tap from the app UI. */
    private void openSunshadeNow(String why) {
        if (!adas.isReady()) {
            adas.connect();
            return;
        }
        int targetPct = sunshadePercent(this);
        int pct = adas.sunshadePercent();
        int step = Sunshade.openStep(targetPct, pct);
        if (step != Sunshade.SEND) {   // it only ever opens: never pull back a blind that's further open
            Log.w(TAG, "sunshade: " + (step == Sunshade.ALREADY ? "already open (" + pct + "% >= " + targetPct + "%)"
                    : "no reading of where the blind is, left alone") + " (" + why + ")");
            return;
        }
        int r = adas.openSunshade(targetPct);
        Log.w(TAG, "sunshade: open to " + targetPct + "% (" + why + ") reply " + r);
        busyUntil = Math.max(busyUntil, SystemClock.elapsedRealtime() + 4000);
    }

    // ---- Open at start (issue #8 tester build): one app, or two side by side, a few seconds
    // after the car comes on. Once per start, like the seats (in memory: BYD's force-stop at
    // ACC off makes a fresh process, and a poll that reads the car off re-arms it).
    private static volatile boolean openDone;
    private long openSeenOn;

    static String openPick(Context c, boolean first) {
        android.content.SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String a = p.getString(AutoOpen.KEY_FIRST, null), b = p.getString(AutoOpen.KEY_SECOND, null);
        if (!AutoOpen.validComponent(a)) a = null;
        if (!AutoOpen.validComponent(b)) b = null;
        if (a == null) {
            a = b;
            b = null;
        }
        return first ? a : b;
    }

    /**
     * An update (or install) restarts the service with the car already on, which looks just
     * like a start (BYD kills the app at ACC off, so a real start is a fresh process too). Seen
     * on the car 28 Nov: installing a build opened the apps.
     */
    static boolean justUpdated(Context c) {
        synchronized (NagService.class) {
            if (updateProcess == null) updateProcess = firstProcessAfterUpdate(c);
            return updateProcess;
        }
    }

    /** null = not worked out yet for this process. Only the FIRST process after an install
     *  counts as "just updated", and only until the app sees the car off: a real off/on after
     *  an install used to be swallowed for 3 minutes (owner, 14 Dec 2026). BYD kills the app
     *  at ACC off, so the next start is a new process that finds the install already seen. */
    private static Boolean updateProcess;
    static final String KEY_UPDATE_SEEN = "update_seen_at", KEY_RESTORED = "settings_restored_at";

    /**
     * The owner's settings are being put back (SettingsBackup) with the car already on: neither
     * this process in its last second nor the one that starts after it may take that for a car
     * start, or the seats, sunshade, Hot day start and Open at start would all run in the
     * garage. This process counts as "just updated" from now, and the next one does too: the
     * install is forgotten as seen (the installer's way: it was put on a minute ago), and the
     * time of the put-back is noted (Put back from a code, on an app that has been there for days).
     */
    static void settingsRestored(Context c) {
        synchronized (NagService.class) {
            final NagService service = self;
            if (service != null) service.h.post(() -> {
                service.startupWifi.changed();
                service.h.removeCallbacks(service.startupWifiCheck);
            });
            updateProcess = true;
            c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_UPDATE_SEEN)
                    .putLong(KEY_RESTORED, System.currentTimeMillis()).commit();
        }
    }

    static final String KEY_HELPER_VC = "helper_handed_vc";
    static final String KEY_HELPER_TRY_VC = "helper_try_vc";
    static final String KEY_HELPER_TRIES = "helper_tries";

    /**
     * Once per app version: hand the running watchdog this version's script (HelperHandoff).
     * BootReceiver also does it on MY_PACKAGE_REPLACED, but that broadcast doesn't always come
     * (D63 Sealion 5, exp24). 20 s after start, so it stays out of the start-up rush; automatic,
     * so it never shows the debugging dialog.
     */
    private void handOverHelper() {
        final Context c = getApplicationContext();
        final long now;
        try {
            now = getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
        } catch (Exception e) {
            return;
        }
        final SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        final int tries = HelperHandoff.triesFor(p.getLong(KEY_HELPER_TRY_VC, 0), now, p.getInt(KEY_HELPER_TRIES, 0));
        if (!HelperHandoff.due(p.getLong(KEY_HELPER_VC, 0), tries, now)) return;
        h.postDelayed(() -> HelperSetup.start(c, false, new HelperSetup.Progress() {
            @Override
            public void step(String text) {
            }

            @Override
            public void done(boolean ok, String text) {
                if (ok) p.edit().putLong(KEY_HELPER_VC, now).apply();
                else p.edit().putLong(KEY_HELPER_TRY_VC, now).putInt(KEY_HELPER_TRIES, tries + 1).apply();
                event(c, "helper handed version " + now + ": " + (ok ? "ok" : "failed") + ", " + text + HelperSetup.why());
            }
        }), 20_000);
    }

    private static boolean firstProcessAfterUpdate(Context c) {
        try {
            long t = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
            SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
            long back = p.getLong(KEY_RESTORED, 0);
            if (back != 0) {
                p.edit().remove(KEY_RESTORED).putLong(KEY_UPDATE_SEEN, t).commit();
                if (Math.abs(System.currentTimeMillis() - back) < 3 * 60_000) return true;
            }
            if (p.getLong(KEY_UPDATE_SEEN, 0) == t) return false;
            p.edit().putLong(KEY_UPDATE_SEEN, t).commit();
            return Math.abs(System.currentTimeMillis() - t) < 3 * 60_000;
        } catch (Exception e) {
            return false;
        }
    }

    /** The car went off in this process: the next on is a real start, update or not. */
    static void carSeenOff() {
        synchronized (NagService.class) {
            updateProcess = false;
        }
    }

    static boolean openOn(Context c) {
        return openPick(c, true) != null || openMediaPick(c) != null || openMedia2Pick(c) != null;
    }

    static void setOpenPick(Context c, String first, String second) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(AutoOpen.KEY_FIRST, first).putString(AutoOpen.KEY_SECOND, first == null ? null : second).apply();
        openDone = true;   // picking it now is not a car start: the next start opens them
        sync(c);
    }

    interface Opened {
        /** On the main thread. */
        void done(String words);
    }

    private void openTick(int power) {
        if (power == Integer.MIN_VALUE) return;
        if (power != AdasClient.POWER_ON_RAW) {
            if (!powerGate.off(power, AdasClient.POWER_ON_RAW, Float.NaN, SystemClock.elapsedRealtime())) return;
            if (openDone) Log.w(TAG, "open at start: car not on (" + power + "), armed");
            openDone = false;
            openSeenOn = 0;
            return;
        }
        if (openDone) return;
        if (!openOn(this)) {
            // Nothing picked at this start is this start's answer (as for the sunshade): a switch
            // to a driver with apps picked used to open them mid-drive, over whatever was up.
            openDone = true;
            return;
        }
        if (justUpdated(this)) {
            Log.w(TAG, "open at start: app just updated, not a car start");
            openDone = true;
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (openSeenOn == 0) {
            openSeenOn = now;
            Log.w(TAG, "open at start: car on, opening in " + AutoOpen.DELAY_MS / 1000 + " s");
            busyUntil = Math.max(busyUntil, now + AutoOpen.DELAY_MS + 20_000);
            h.postDelayed(this::openTickLater, AutoOpen.DELAY_MS);
        }
    }

    private void openTickLater() {
        if (openDone || openSeenOn == 0) return;
        if (adas.isReady() && adas.powerRaw() != AdasClient.POWER_ON_RAW) return;   // switched off again
        openDone = true;
        runOpen(this, true, null);
    }

    /**
     * Open the picked app(s). Through the car's debugging (the only way to ask for split
     * screen). atStart: never pops "Allow USB debugging?" on the driver's screen and steps
     * back if CarPlay or Android Auto is up. One app with debugging off: opened directly.
     */
    static String openMediaPick(Context c) {
        String s = c.getSharedPreferences(PREFS, MODE_PRIVATE).getString(AutoOpen.KEY_MEDIA, null);
        return s != null && AutoOpen.validComponent(s) ? s : null;
    }

    static void setOpenMediaPick(Context c, String comp) {
        SharedPreferences.Editor e = c.getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        if (comp != null && AutoOpen.validComponent(comp)) e.putString(AutoOpen.KEY_MEDIA, comp);
        else e.remove(AutoOpen.KEY_MEDIA);
        e.apply();
        openDone = true;   // as in setOpenPick: picking it now is not a car start
        sync(c);
    }

    static String openMedia2Pick(Context c) {
        String s = c.getSharedPreferences(PREFS, MODE_PRIVATE).getString(AutoOpen.KEY_MEDIA_2, null);
        return s != null && AutoOpen.validComponent(s) ? s : null;
    }

    static void setOpenMedia2Pick(Context c, String comp) {
        SharedPreferences.Editor e = c.getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        if (comp != null && AutoOpen.validComponent(comp)) e.putString(AutoOpen.KEY_MEDIA_2, comp);
        else e.remove(AutoOpen.KEY_MEDIA_2);
        e.apply();
        openDone = true;
        sync(c);
    }

    static void runOpen(final Context ctx, final boolean atStart, final Opened cb) {
        final Context c = ctx.getApplicationContext();
        final String first = openPick(c, true), second = openPick(c, false);
        final List<String> bgApps = new ArrayList<>();
        String m1 = openMediaPick(c), m2 = openMedia2Pick(c);
        if (m1 != null) bgApps.add(m1);
        if (m2 != null && !m2.equals(m1)) bgApps.add(m2);
        if (first == null && bgApps.isEmpty()) return;
        new Thread(() -> {
            String words = "";
            AdbLocal adb = null;
            StringBuilder log = new StringBuilder(new java.util.Date() + (atStart ? " car start\n" : " try now\n"));
            try {
                // At a start the car's debugging can take a moment to come up: three tries.
                for (int i = 0; ; i++) {
                    try {
                        adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000,
                                !atStart, atStart ? 10_000 : 90_000, () -> { });
                        break;
                    } catch (AdbLocal.KeyNotTrustedException e) {
                        throw e;
                    } catch (Exception e) {
                        log.append("# debugging not answering: ").append(e).append('\n');
                        if (!atStart || i >= 2) throw e;
                        Thread.sleep(5_000);
                    }
                }
                final AdbLocal a = adb;
                boolean phoneUp = atStart && AutoOpen.phoneOnScreen(a.shell(AutoOpen.RESUMED));
                if (phoneUp) {
                    log.append("# phone projection on screen, leaving it\n");
                    words = AutoOpener.Result.SKIPPED.shown();
                } else {
                    boolean openedVisibleBg = false;
                    for (String bg : bgApps) {
                        if (MediaWake.trySilentPlay(c, AutoOpen.pkg(bg), 4_000)) {
                            log.append("# background resume via MediaBrowserService (").append(AutoOpen.pkg(bg)).append(")\n");
                            if (words.isEmpty()) words = Words.t("svc_open_resumed");
                        } else {
                            AutoOpener mop = new AutoOpener(a::shell, Thread::sleep);
                            AutoOpener.Result mr = mop.open(bg, null, atStart);
                            log.append(mop.log);
                            if (mr == AutoOpener.Result.OPENED || (mr == AutoOpener.Result.FAILED && openDirect(c, bg))) {
                                Thread.sleep(4_000);
                                openedVisibleBg = true;
                                log.append("# opened background app (").append(AutoOpen.pkg(bg)).append(")\n");
                            }
                        }
                    }
                    if (openedVisibleBg) {
                        if (first == null) a.shell(AutoOpen.HOME);
                        log.append("# background apps ready").append(first == null ? ", returned to Home\n" : "\n");
                        words = first == null ? Words.t("svc_open_opened_home") : Words.t("svc_open_background_opened");
                    }
                    if (first != null) {
                        AutoOpener op = new AutoOpener(a::shell, Thread::sleep);
                        AutoOpener.Result r;
                        try {
                            r = op.open(first, second, atStart);
                        } finally {
                            log.append(op.log);
                        }
                        log.append("# result ").append(r).append('\n');
                        String openWords = r.shown();
                        if (r == AutoOpener.Result.FAILED && second == null && openDirect(c, first)) openWords = Words.t("svc_open_opened");
                        words = words.isEmpty() ? openWords : (openWords + " " + words);
                    }
                }
            } catch (Throwable t) {
                log.append("# ").append(t).append('\n');
                for (String bg : bgApps) {
                    if (MediaWake.trySilentPlay(c, AutoOpen.pkg(bg), 4_000)) {
                        log.append("# background resume via MediaBrowserService (no ADB, ").append(AutoOpen.pkg(bg)).append(")\n");
                        words = Words.t("svc_open_resumed");
                    }
                }
                if (first != null) {
                    String openWords;
                    if (second == null) {
                        openWords = openDirect(c, first) ? Words.t("svc_open_opened") : Words.t("svc_open_failed");
                    } else {
                        openWords = openDirect(c, first) ? Words.t("svc_open_first_only_side")
                                : Words.t("svc_open_side_needs_debugging");
                    }
                    words = words.isEmpty() ? openWords : (openWords + " " + words);
                } else if (words.isEmpty()) {
                    words = Words.t("svc_open_resume_failed");
                }
            } finally {
                if (adb != null) adb.close();
            }
            Log.w(TAG, "open at start: " + log.toString().replace("\n", " | "));
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(c.getFilesDir(), AutoOpen.LOG_FILE))) {
                o.write(log.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception ignored) {
                // only the report misses out
            }
            String stamp = new java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date());
            c.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(AutoOpen.KEY_LAST, Words.f(atStart ? "svc_open_last_start" : "svc_open_last_try", stamp, words)).apply();
            if (cb != null) {
                final String w = words;
                new Handler(android.os.Looper.getMainLooper()).post(() -> cb.done(w));
            }
        }, "naglab-open").start();
    }

    private static boolean openDirect(Context c, String component) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(android.content.ComponentName.unflattenFromString(component))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "open at start: direct open failed: " + t);
            return false;
        }
    }

    // ---- Seat memory: move the driver's seat to one of the car's own saved positions, or save
    // where it is now as one. Only
    // ever from a tap on the app's own screen (never at a start, never from another app: this
    // is a plain method, not a service action), and only with the car in Park, standing still.
    static final int MOVE_SENT = 0, MOVE_NOT_PARKED = 1, MOVE_NO_CAR = 2;
    /** Recall only: the seat is still moving (or the last recall was under 2 s ago), nothing
     *  sent; read back after a recall: the seat moved / stayed where it was. */
    static final int MOVE_BUSY = 3, MOVE_MOVED = 4, MOVE_STAYED = 5;

    interface SeatMoved {
        /** On the main thread: MOVE_SENT, MOVE_NOT_PARKED, MOVE_NO_CAR or MOVE_BUSY; after a
         *  recall that was sent, once more with MOVE_MOVED or MOVE_STAYED when the positions
         *  could be read back. */
        void done(int result);
    }

    private static volatile NagService self;

    /** The service's car connection, for the Live page (#53, reads only). Null when not running. */
    static AdasClient adasNow() {
        NagService s = self;
        return s == null ? null : s.adas;
    }

    /** Move the driver's seat to position 1 or 2. */
    static void recallSeat(int slot, SeatMoved cb) {
        seatMemory(slot, false, cb);
    }

    /** Save where the driver's seat is now as position 1 or 2 (replaces what was there). */
    static void saveSeat(int slot, SeatMoved cb) {
        seatMemory(slot, true, cb);
    }

    private static void seatMemory(final int slot, final boolean save, final SeatMoved cb) {
        final NagService s = self;
        if (s == null || !Seats.slot(slot)) {
            cb.done(MOVE_NO_CAR);
            return;
        }
        final Recalled toMain = res -> s.mainH.post(() -> cb.done(res));
        boolean posted = s.h.post(new Runnable() {
            @Override
            public void run() {
                if (!save && s.adas.isReady()) {
                    // A tap: no waiting for a moving seat (the owner sees why and taps again).
                    int gear = s.adas.gear();
                    if (gear < 0) toMain.done(MOVE_NO_CAR);
                    else if (!Seats.mayMove(gear, s.adas.speed())) toMain.done(MOVE_NOT_PARKED);
                    else s.recallWhenStill(slot, "tapped", 0, ++s.recallGen, toMain);
                    return;
                }
                int result;
                if (!s.adas.isReady()) {
                    s.adas.connect();
                    result = MOVE_NO_CAR;
                } else {
                    int gear = s.adas.gear();
                    float speed = s.adas.speed();
                    if (gear < 0) {
                        result = MOVE_NO_CAR;
                    } else if (!Seats.mayMove(gear, speed)) {
                        result = MOVE_NOT_PARKED;
                    } else {
                        int r = save ? s.adas.saveDriverSeat(slot) : s.adas.recallDriverSeat(slot);
                        result = r == Integer.MIN_VALUE ? MOVE_NO_CAR : MOVE_SENT;
                        if (save && result == MOVE_SENT) Drivers.markSeatSaved(s, slot);
                    }
                    Log.w(TAG, "seat memory: " + (save ? "save as" : "move to") + " position " + slot + " gear " + gear + " speed " + speed
                            + " -> " + (result == MOVE_SENT ? "sent" : result == MOVE_NOT_PARKED ? "not in Park" : "no answer"));
                }
                final int res = result;
                s.mainH.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(res);
                    }
                });
            }
        });
        if (!posted) cb.done(MOVE_NO_CAR);   // the service is shutting down
    }

    private int lastBadge = -2;   // touched on the handler thread h only

    /** Quick button: 1 = a nag in the button set is on right now (a tap will do something),
     *  0 = all off, -1 = the button set is empty (button shown dimmed). */
    private void badge() {
        List<String> set = buttonSet(this);
        int b = set.isEmpty() ? -1 : 0;
        for (String n : set) if (state(n) == 1) b = 1;
        if (b == lastBadge) return;
        lastBadge = b;
        final int fb = b;
        mainH.post(new Runnable() {
            @Override
            public void run() {
                quick.setBadge(fb);
            }
        });
    }

    /** #53 (Marcus, 21 Dec): Wi-Fi on but joined to no network. Rules in WifiJoin. */
    private final WifiJoin wifiJoin = new WifiJoin();
    private final Runnable wifiJoinCheck = this::wifiJoinTick;

    /** Has the car's Wi-Fi joined a network (supplicant COMPLETED)? Needs no location access,
     *  and no network name is read or noted. state[0] gets the supplicant state for the note. */
    private boolean wifiJoined(String[] state) {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.wifi.WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            android.net.wifi.SupplicantState s = info == null ? null : info.getSupplicantState();
            state[0] = s == null ? "unknown" : s.toString();
            return s == android.net.wifi.SupplicantState.COMPLETED;
        } catch (Throwable t) {
            state[0] = "unreadable";
            return false;
        }
    }

    /** On the handler thread, from every poll and 8 s after a Keep Wi-Fi switch-on. */
    private void wifiJoinTick() {
        h.removeCallbacks(wifiJoinCheck);
        if (!keepWifiOn(this) || !adas.isReady() || adas.powerRaw() != AdasClient.POWER_ON_RAW) return;
        long held = wifiHeld();
        if (held > 0) {   // no scan, no join, while a driver's phone is being connected
            h.postDelayed(wifiJoinCheck, held);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        boolean enabled = !wifiIsOff();
        String[] st = {""};
        boolean joined = enabled && wifiJoined(st);
        int a = wifiJoin.look(now, enabled, joined);
        if (a == WifiJoin.JOINED) {
            wifiNote("keep-wifi: Wi-Fi joined a network after " + wifiJoin.lastJoinMs() / 1000 + " s");
        } else if (a == WifiJoin.TRY) {
            StringBuilder did = new StringBuilder();
            try {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                        getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                // targetSdk 28: both still work for this app
                did.append("reconnect ").append(wm.reconnect() ? "asked" : "refused");
                did.append(", scan ").append(wm.startScan() ? "asked" : "refused");
            } catch (Throwable t) {
                did.append("Android refused (").append(t.getClass().getSimpleName()).append(')');
            }
            String name = startupWifiSsid(this);
            if (!name.isEmpty()) {
                try {
                    did.append(", picked network: ").append(new SavedWifi(this).request(name));
                } catch (Throwable t) {
                    did.append(", picked network: no saved-network access");
                }
            }
            wifiNote("keep-wifi: Wi-Fi on but no network joined for " + wifiJoin.unjoinedFor(now) / 1000 + " s (" + st[0]
                    + "), try " + wifiJoin.tries() + "/" + WifiJoin.MAX_TRIES + ": " + did);
        } else if (a == WifiJoin.GAVE_UP) {
            wifiNote("keep-wifi: still no network joined after " + WifiJoin.MAX_TRIES + " tries (" + st[0] + "), leaving it to Android this drive");
        }
        // while it's on and unjoined, don't wait for the slow poll
        if (enabled && !joined && wifiJoin.tries() < WifiJoin.MAX_TRIES) h.postDelayed(wifiJoinCheck, 10_000L);
    }

    private void tick() {
        sleepCheck();
        adbKeepCheck();   // a cheap settings read; the observer usually got there first
        adasTick();
        wifiNudge();
        wifiJoinTick();
        if (!client.isReady()) {
            client.connect();
            return;
        }
        client.query();
    }

    private static final long HELPER_RETRY_MS = 10 * 60_000L;
    private long lastHelperTry;
    private volatile int helperTries;
    private volatile String lastHelperNote;

    /** No heartbeat from the shell watchdog (e.g. after a screen reboot): try to start it via
     *  Wireless ADB on 127.0.0.1. Quietly fails if ADB is off; the app screen shows the state. */
    private void checkHelperLater(long delayMs) {
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!shouldRun(NagService.this) || HelperPing.isAlive(NagService.this)) return;
                long now = SystemClock.elapsedRealtime();
                if (lastHelperTry != 0 && now - lastHelperTry < HELPER_RETRY_MS) return;
                lastHelperTry = now;
                Log.w(TAG, "no helper heartbeat -> trying to start it via local ADB");
                final long upMin = now / 60_000;
                boolean began = HelperSetup.start(NagService.this, false, new HelperSetup.Progress() {
                    @Override
                    public void step(String text) {
                    }

                    @Override
                    public void done(boolean ok, String text) {
                        Log.w(TAG, "helper auto-start: " + text);
                        helperTries++;
                        // D63 (X4C8WS): after a full screen reboot the helper didn't come back and
                        // the report couldn't say why. One line per try, a repeat of the same
                        // failure only once, so a night of tries doesn't fill the log.
                        String line = (ok ? "ok" : "failed") + ", " + text + HelperSetup.why();
                        if (ok || !line.equals(lastHelperNote)) {
                            event(getApplicationContext(), "helper start (no heartbeat, try " + helperTries + ", up " + upMin
                                    + " min since screen boot): " + line);
                        }
                        lastHelperNote = ok ? null : line;
                    }
                });
                if (!began && !"busy".equals(lastHelperNote)) {
                    lastHelperNote = "busy";
                    event(getApplicationContext(), "helper start (no heartbeat, up " + upMin
                            + " min since screen boot): another helper setup was already running");
                }
            }
        }, delayMs);
    }

    private void enforce(final String why) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (!isEnabled(NagService.this) || !client.isReady()) return;
                long now = SystemClock.elapsedRealtime();
                if (now - lastEnforce < MIN_ENFORCE_GAP_MS) return;
                lastEnforce = now;
                Log.w(TAG, "turning driver monitoring OFF (" + why + ")");
                if (killDms()) {
                    fixCount++;
                    lastFixWall = System.currentTimeMillis();
                }
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        client.query();
                    }
                }, 2500);
            }
        });
    }

    /** Last switch result, for the app screen. */
    static volatile String lastKillSummary;

    static String killKey(String nag) {
        return Nag.get(nag).killKey;
    }

    /** Is this nag killed (switched off and kept off)? = its switch in the app. */
    static boolean killed(Context c, String nag) {
        return pref(c, killKey(nag));
    }

    /** The app switch: true = switch it off now and keep it off; false = switch it back on. */
    static void setKilled(Context c, String nag, boolean kill) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(killKey(nag), kill).apply();
        c.startForegroundService(new Intent(c, NagService.class).setAction(ACTION_SET)
                .putExtra("nag", nag).putExtra("kill", kill));
    }

    /**
     * Overlay / big button: switch the button set off now (chosen under "Buttons switch off",
     * separate from Keep off; the buttons never change Keep off). One direction only and safe to repeat: a tap while
     * driving can never switch a nag back ON (it used to toggle, and a second tap brought DMS
     * back, seen on the car 2026-10-24). Bringing a nag back is a deliberate act: its switch in
     * the app, or the car's own settings.
     */
    private void killButtonSet(final String why, final boolean card) {
        final List<String> set = buttonSet(this);
        if (set.isEmpty()) {   // nothing to do: answer straight away
            h.post(new Runnable() {
                @Override
                public void run() {
                    report(set, new HashMap<String, Integer>(), true, card);
                }
            });
            return;
        }
        apply(set, true, why, card);
    }

    // Lane assist WRITE codes from the car's own mode buttons (t1.l sbg_lane_assist, left to right
    // Warning, Prevent, Both, Off): 2, 5, 4, 1. READ codes: 1 Warning, 2 Prevent, 3 Both, 0 Off.
    private static int laneWriteFor(int readMode) {
        switch (readMode) {
            case 1: return 2;
            case 2: return 5;
            default: return 4;   // Both: what the car came with
        }
    }

    /** Remember how a nag was set before we kill it, so "back on" restores the same mode.
     *  Called on every kill with a known reading: a mode is only overwritten by another real
     *  mode, and the chime's two halves are recorded as they are (so a chime that was already
     *  off when killed is not switched on by "back on"). */
    private void snapshot(String nag) {
        SharedPreferences.Editor e = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        if (NAG_LANE.equals(nag) && LaneMode.remember(laneMode, lane)) e.putInt("snap_lane", lane);
        if (NAG_CPD.equals(nag) && (cpdRaw == AdasClient.CPD_ON || cpdRaw == AdasClient.CPD_DELAY)) {
            e.putInt("snap_cpd", cpdRaw);
        }
        if (NAG_CHIME.equals(nag) && tone >= 0 && slw >= 0) {
            e.putBoolean("snap_tone", tone == 1).putBoolean("snap_slw", slw == 1);
        }
        e.apply();
    }

    private void restore(String nag) {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        switch (nag) {
            case NAG_DMS:
                if (client.isReady()) {
                    client.setAll(1);
                } else {
                    pendingDms = 1;   // sent from onConnected()
                    client.connect();
                }
                break;
            case NAG_LANE: {
                int w = laneWriteFor(p.getInt("snap_lane", 3));
                Log.w(TAG, "lane assist -> on (write " + w + "): " + adas.setLane(w));
                break;
            }
            case NAG_CHIME:
                if (p.getBoolean("snap_tone", true)) {
                    Log.w(TAG, "speed-limit tone -> on: " + adas.setTone(AdasClient.ON));
                }
                if (p.getBoolean("snap_slw", false)) {
                    Log.w(TAG, "speed-limit warning -> on: " + adas.setSlw(AdasClient.ON));
                }
                break;
            case NAG_FCTB:
                Log.w(TAG, "cross traffic brake -> on: " + adas.setFctb(AdasClient.ON));
                break;
            case NAG_ELKA:
                Log.w(TAG, "emergency lane keeping -> on: " + adas.setElka(AdasClient.ON));
                break;
            case NAG_AEB:
                Log.w(TAG, "emergency braking -> on: " + adas.setAeb(AdasClient.ON));
                break;
            case NAG_CPD: {
                int m = p.getInt("snap_cpd", AdasClient.CPD_ON);
                Log.w(TAG, "child detection -> on (" + (m == 3 ? "Delay" : "Standard") + "): " + adas.setCpd(m));
                break;
            }
            default:   // never another nag's write
                Log.w(TAG, "restore: nothing known to send for " + nag);
                break;
        }
    }

    /**
     * Switch a set of nags off (kill = true, then kept off by the poll) or back on (false), then
     * read the car back and report what really happened. card = show it beside the overlay.
     */
    private void apply(final List<String> set, final boolean kill, final String why,
                       final boolean card) {
        h.post(new Runnable() {
            @Override
            public void run() {
                busyUntil = SystemClock.elapsedRealtime() + 4_000;   // report() clears it
                Log.w(TAG, (kill ? "kill " : "restore ") + set + " (" + why + ")");
                for (String n : set) {
                    if (kill) wantOnDone(n);
                    else wantOn(n);   // asked again by adasTick until the car reads it on
                }
                if (!adas.isReady()) adas.connect();
                else adasRead();
                final Map<String, Integer> before = new HashMap<>();
                for (String n : set) before.put(n, state(n));
                for (String n : set) act(n, kill);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (client.isReady()) client.query();
                        if (adas.isReady()) {
                            adasRead();
                            // first tap while still binding: the writes could not go out yet
                            boolean again = false;
                            for (String n : set) {
                                if (!NAG_DMS.equals(n) && state(n) == (kill ? 1 : 0)) {
                                    act(n, kill);
                                    again = true;
                                }
                            }
                            if (again) adasRead();
                        }
                    }
                }, 1200);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        report(set, before, kill, card);
                    }
                }, 2600);
            }
        });
    }

    private void act(String n, boolean kill) {
        if (NAG_DMS.equals(n)) {
            if (!kill) {
                restore(n);
            } else if (client.isReady() && killDms()) {
                lastEnforce = SystemClock.elapsedRealtime();
                if (state(n) == 1) {
                    fixCount++;
                    lastFixWall = System.currentTimeMillis();
                }
            } else {
                pendingDms = 0;   // sent from onConnected()
                client.connect();
            }
        } else if (adas.isReady()) {
            if (kill) {
                if (state(n) >= 0) snapshot(n);
                killAdas(n);
            } else {
                restore(n);
            }
        }
    }

    private void report(List<String> set, Map<String, Integer> before,
                        boolean kill, boolean card) {
        final List<String[]> lines = new ArrayList<>();
        final List<String> outcomes = new ArrayList<>();
        StringBuilder sum = new StringBuilder();
        for (String n : set) {
            String what = Report.outcome(before.get(n), state(n), kill);
            outcomes.add(what);
            lines.add(new String[]{label(n), what});
            if (sum.length() > 0) sum.append(" · ");
            sum.append(Nag.get(n).label).append(" ").append(what);   // the log line: English, like its outcomes
        }
        if (set.isEmpty()) sum.append("Nothing picked for the buttons");
        lastKillSummary = sum.toString();
        lastSummaryWall = System.currentTimeMillis();   // the screen shows the summary for 1 min
        busyUntil = 0;
        Log.w(TAG, "result: " + lastKillSummary);
        if (card) {
            final int verdict = Report.verdict(outcomes);
            mainH.post(new Runnable() {
                @Override
                public void run() {
                    quick.showResult(lines, verdict);
                }
            });
        }
        lastBadge = -2;
        badge();
        if (!shouldRun(this)) stopSelf();   // e.g. last nag switched back on from the app
    }

    @Override
    public void onConnected() {
        connected = true;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (pendingDms >= 0) {
                    Log.w(TAG, "late DMS write " + pendingDms + ": "
                            + (pendingDms == 0 ? killDms() : client.setAll(pendingDms)));
                    pendingDms = -1;
                }
                client.query();
            }
        });
    }

    @Override
    public void onDisconnected() {
        connected = false;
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
        if ("dms".equals(which)) { old = dms; dms = value; }
        else if ("fatigue".equals(which)) { old = fatigue; fatigue = value; }
        else if ("attention".equals(which)) { old = attention; attention = value; }
        else return;
        if (value != old) Log.w(TAG, "state " + which + "=" + value);   // changes only: small log buffer
        h.post(this::badge);   // binder thread -> h, where lastBadge lives
        if (value == 1 && DmsMode.unwanted(dmsMode, which)) enforce(which + "=1");
    }

    @Override
    public void onDestroy() {
        if (Live.stats.changed) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LIVE_STATS, Live.stats.save()).apply();
        }
        running = false;
        self = null;
        connected = false;
        if (dash != null) dash.close();
        if (sideCam != null) sideCam.stop();
        if (mini != null) mini.hide();
        if (comfort != null) comfort.hide();
        quick.hide();
        if (drivers != null) drivers.hide();
        if (chip != null) chip.hide();
        try {
            unregisterReceiver(wake);
            unregisterReceiver(panelRx);
        } catch (Throwable ignored) {
        }
        try {
            if (adbObserver != null) getContentResolver().unregisterContentObserver(adbObserver);
        } catch (Throwable ignored) {
        }
        getSystemService(android.location.LocationManager.class).removeUpdates(gps);
        h.removeCallbacksAndMessages(null);
        mainH.removeCallbacksAndMessages(null);
        startupWifi.changed();
        client.disconnect();
        adas.disconnect();
        if (cluster != null) cluster.disconnect();
        thread.quitSafely();
        frontThread.quitSafely();
        Log.w(TAG, "service destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
