package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import com.chrisfriday.driverprofiles.profiles.AppSettings;
import com.chrisfriday.driverprofiles.profiles.BuildPolicy;
import com.chrisfriday.driverprofiles.profiles.PhoneOnLoad;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.CarState;
import com.chrisfriday.driverprofiles.profiles.ChangeDetector;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.LoadFlow;
import com.chrisfriday.driverprofiles.profiles.LoadHistory;
import com.chrisfriday.driverprofiles.profiles.FakeCarBackend;
import com.chrisfriday.driverprofiles.profiles.LastUsedRecorder;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;
import com.chrisfriday.driverprofiles.profiles.ProfileStore;
import com.chrisfriday.driverprofiles.profiles.Scheduler;
import com.chrisfriday.driverprofiles.profiles.Setting;
import com.chrisfriday.driverprofiles.profiles.VehicleDef;
import com.chrisfriday.driverprofiles.profiles.UnavailableCarBackend;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Process-wide access to the car backend, profile store and loader. Debug builds use the fake car
 * unless told to use the real backend; release builds never do (spec 4.1, BuildPolicy).
 */
final class Cars {
    static final String TAG = "DriverProfilesApp";
    private static final String PREFS = "profiles";

    private static CarBackend car;
    private static ProfileStore store;
    private static ProfileLoader loader;
    private static final LastUsedRecorder recorder = new LastUsedRecorder();
    static final ChangeDetector changeDetector = new ChangeDetector();
    private static StartupController startup;
    /** The app's live link to the car: the service fills it in, the car backend and reports read it. */
    static final CarLink link = new CarLink();

    private Cars() {}

    static boolean debug(Context c) {
        return (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    static synchronized CarBackend car(Context c) {
        // BuildPolicy decides which backend; a release build always gets the real one, never the fake (spec 4.1).
        if (car == null) {
            switch (BuildPolicy.backend(debug(c), settings(c).devRealCar(), EvoBypass.platformPresent())) {
                case FAKE: {
                    FakeCarBackend f = new FakeCarBackend();
                    VehicleDef d = VehicleDefs.byId(c, "sealion7-premium-au");   // the fake car is the AU Premium, as its vehicle file says
                    if (d != null) f.useVehicle(d);
                    car = f;
                    break;
                }
                case EVO:   // debug + "dev_real_car" on a platform that has android.hardware.bydauto (never a Sealion 7): the Evo's Context-bypass backend
                    car = new EvoCarBackend(c.getApplicationContext());
                    break;
                default:
                    final Context svc = c.getApplicationContext();
                    car = new BydCarBackend(svc, link, new com.chrisfriday.driverprofiles.profiles.DriveRequests() {   // the service holds the car's connection: ask it
                        @Override public void alert(Setting s, boolean off) { ProfileService.requestAlert(svc, s, off); }
                        @Override public void seat(boolean driver, int level) { ProfileService.requestSeat(svc, driver, level); }
                        @Override public void ensureService() { ProfileService.sync(svc); }
                    });
            }
        }
        return car;
    }


    /**
     * Whether the driver's door is the one the car calls "right front". By default it is the "left front" one: on a real right-hand-drive Sealion 7 the
     * car's "left front" followed the driver's door (Car probe, 2026-12-04), so the name goes with the driver's seat and not with the side of the road,
     * and neither the market nor the steering wheel's side says anything about it. The saved choice, which the Car probe offers when a car shows
     * otherwise, wins.
     */
    static boolean driverRight(Context c) { return "right".equals(settings(c).driverSide()); }

    /** The service read the car: the real backend turns changes into events. The fake car has its own events, so it ignores this. */
    static void onCarReading(Context c, CarReading r) {
        CarBackend b = car(c);
        if (b instanceof BydCarBackend) ((BydCarBackend) b).onReading(r);
    }

    /** The fake car, or null in release builds. */
    static FakeCarBackend fake(Context c) {
        CarBackend b = car(c);
        return b instanceof FakeCarBackend ? (FakeCarBackend) b : null;
    }

    static synchronized ProfileStore store(Context c) {
        if (store == null) {
            try {
                store = new ProfileStore(new File(c.getFilesDir(), "profiles"));
                store.migrateLegacy(legacy(c.getApplicationContext()));
            } catch (IOException e) {
                throw new IllegalStateException("profile storage unusable: " + e, e);
            }
        }
        return store;
    }

    static synchronized ProfileLoader loader(final Context c) {
        if (loader == null) {
            loader = new ProfileLoader(car(c));
            if (car(c) instanceof BydCarBackend) ((BydCarBackend) car(c)).late = loader;
            final Context app = c.getApplicationContext();
            final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            loader.onLateProblem(r -> main.post(() -> showLate(app, r)));
            car(c).addCarListener(new CarBackend.CarListener() {
                @Override public void onPower(CarState.Power p) { if (p == CarState.Power.OFF) loader.onPowerOff(); else loader.tick(now()); }
                @Override public void onGear(CarState.Gear g, int kph) { loader.tick(now()); }
                @Override public void onDriverDoor(boolean open) { loader.tick(now()); }
                @Override public void onManualSwitch(boolean inUse) { loader.tick(now()); }
                @Override public void onSpecialMode(com.chrisfriday.driverprofiles.profiles.SpecialMode m, boolean on) { if (on) recorder.onModeStart(); }
            });
        }
        return loader;
    }

    /** A problem came in after a Load was shown: its bubble again (placed by {@link Bubbles}), and the Drivers screen keeps saying it. */
    private static void showLate(Context c, ProfileLoader.Result r) {
        if (r != lastResult(c)) return;   // a newer Load has replaced it, or the validation tool made it
        Bubbles.late(c, r);
        if (ProfilesActivity.front != null) ProfilesActivity.front.loadedChanged();
    }

    static long now() { return System.currentTimeMillis(); }

    /** The car's shell, with the app's own key. */
    static CarShell shell(Context c) { return new CarShell(c.getApplicationContext().getFilesDir(), m -> Log.w(TAG, m)); }

    /** Begin watching the car for drivers arriving (idempotent). */
    static synchronized StartupController startup(Context c) {
        if (startup == null) {
            loader(c);
            startup = new StartupController(c.getApplicationContext(), car(c));
            car(c).addCarListener(startup);
        }
        return startup;
    }

    /**
     * Load a driver. allowMovement=false for a memory-slot recall or an unclear start (spec 8.1/8.2). Every load goes through here; the flow itself
     * (the Profile as saved, the order of steps, what follows a change of driver, the second try, Undo) is LoadFlow's.
     * @return null when there is no such driver any more: nothing happened
     */
    static ProfileLoader.Result loadProfile(Context c, String profileId, boolean allowMovement) throws IOException {
        return loadFlow(c).load(profileId, allowMovement);
    }

    /** Undo a load: the car's settings and, if it is still the latest load, the app's records. @return true if anything was reverted */
    static boolean undoLoad(Context c, ProfileLoader.Result r) { return loadFlow(c).undo(r); }

    /** The most recent load's result (its second try if there was one), for the "Loaded / Undo" bubble. Null before any load. */
    static ProfileLoader.Result lastResult(Context c) { return loadFlow(c).latest(); }

    private static LoadFlow loadFlow;

    static synchronized LoadFlow loadFlow(Context c) {
        if (loadFlow == null) {
            final Context app = c.getApplicationContext();
            final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            loadFlow = new LoadFlow(loader(c), car(c), loadHistory(c), ProfileService.driveStart, store(c)::get,
                    new Scheduler() {
                        @Override public long now() { return Cars.now(); }
                        @Override public void after(long delayMs, Runnable r) { main.postDelayed(r, delayMs); }
                    },
                    new LoadFlow.Effects() {
                        @Override public void loadedChanged() {
                            changeDetector.reset();
                            Runnable show = () -> {
                                Theme.refresh(app);
                                HomeCard.refresh(app);
                                if (ProfilesActivity.front != null) ProfilesActivity.front.loadedChanged();
                            };
                            if (main.getLooper().isCurrentThread()) show.run(); else main.post(show);   // at once when it can be: the caller draws on top of it
                        }
                        @Override public void closePickers() {
                            main.post(() -> {   // after the caller's own turn: a picker that was tapped closes itself first, and says so
                                StartupOverlay.dismiss("profile chosen");
                            });
                        }
                        @Override public void log(String line) { Log.w(TAG, line); }
                        @Override public boolean stopHudAuto() {
                            com.chrisfriday.driverprofiles.profiles.AppSettings s = settings(app);
                            if (!s.hudAuto()) return false;
                            s.setHudAuto(false, s.hudAutoMinimum(), s.hudAutoMaximum());
                            return true;
                        }
                        @Override public void resumeHudAuto() {
                            com.chrisfriday.driverprofiles.profiles.AppSettings s = settings(app);
                            s.setHudAuto(true, s.hudAutoMinimum(), s.hudAutoMaximum());
                        }
                        /**
                         * "Your phone" (spec 9.12): when this profile loads, ask the car to prefer and connect its phone, and, once Check settings
                         * has moved CarPlay between two phones on this car, move CarPlay to it too. The favourite and connect calls do not move
                         * CarPlay. Off the caller's thread: the car's answer can take seconds. A failure only goes to the log; the load is not affected.
                         */
                        @Override public void preferPhone(final Profile p, final java.util.function.BooleanSupplier stillWanted) {
                            final String mac = p.phoneMac;
                            final boolean drop = p.phoneDropOthers, connect = p.phoneConnect, carPlay = p.phoneCarPlay && CheckPanel.carPlayProven(app);
                            final String name = p.name;
                            if (p.phoneCarPlay && !carPlay) CarPlayLog.write(app, "load: CarPlay not moved, the check at the car has not passed");
                            new Thread(() -> PhoneOnLoad.run(phoneCar(app, name), mac, connect, drop, carPlay, stillWanted), "driverprofiles-phone").start();
                        }
                    });
        }
        return loadFlow;
    }

    /** The car for {@link PhoneOnLoad}: the phone connection service for the favourite phone, and a CarPlay link opened only when it is asked for. */
    private static PhoneOnLoad.Car phoneCar(final Context app, final String name) {
        return new PhoneOnLoad.Car() {
            private CarPlayLink link;
            @Override public PhoneOnLoad.Answer preferPhone(String mac, boolean dropOthers) {
                DcmClient dcm = new DcmClient(app);
                try {
                    DcmClient.Outcome o = dcm.preferPhone(mac, true, dropOthers);
                    return new PhoneOnLoad.Answer(o.ok, o.text);
                } finally { dcm.disconnect(); }
            }
            @Override public com.chrisfriday.driverprofiles.profiles.CarPlayFollow.Env openCarPlay() {
                link = new CarPlayLink(app);
                if (link.open()) return link;
                link.close();   // it opened part of the way: let go of what it holds; whyNot still has the reason
                return null;
            }
            @Override public String whyNot() { return link.why; }
            @Override public void closeCarPlay() { link.close(); }
            @Override public void log(String line) { Log.w(TAG, line); CarPlayLog.write(app, line); }
            @Override public boolean moving() {
                try { return !car(app).state().isParked(); } catch (RuntimeException e) { return false; }
            }
            @Override public void stayed(com.chrisfriday.driverprofiles.profiles.CarPlayFollow.Why why) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(app,
                        Lang.t("phone.stayed", name) + " " + Lang.t("phone.stayed." + why.name()), android.widget.Toast.LENGTH_LONG).show());
            }
        };
    }

    static boolean switchedOff(Context c) { return loadHistory(c).isSwitchedOff(); }

    private static LoadHistory loadHistory;

    /** Who is loaded and the record of recent loads, kept in the app's preferences. */
    static synchronized LoadHistory loadHistory(final Context c) {
        if (loadHistory == null) {
            final Context app = c.getApplicationContext();
            loadHistory = new LoadHistory(new LoadHistory.Storage() {
                @Override public String string(String key) { return prefs(app).getString(key, null); }
                @Override public long number(String key) { return prefs(app).getLong(key, 0); }
                @Override public void write(Map<String, Object> changes) {
                    SharedPreferences.Editor ed = prefs(app).edit();
                    for (Map.Entry<String, Object> e : changes.entrySet()) {
                        if (e.getValue() == null) ed.remove(e.getKey());
                        else if (e.getValue() instanceof Long) ed.putLong(e.getKey(), (Long) e.getValue());
                        else ed.putString(e.getKey(), String.valueOf(e.getValue()));
                    }
                    ed.apply();
                }
            }, store(app), m -> Log.w(TAG, m));
        }
        return loadHistory;
    }

    // ---- validation on this car ----------------------------------------------------------

    private static com.chrisfriday.driverprofiles.profiles.ValidationStore validation;

    /** What the owner has checked on this car, field by field. Kept in the app's own files. */
    static synchronized com.chrisfriday.driverprofiles.profiles.ValidationStore validation(Context c) {
        if (validation == null) {
            validation = new com.chrisfriday.driverprofiles.profiles.ValidationStore(new java.io.File(c.getFilesDir(), "validation.json"), carSoftware(c));
            validation.shipped(shippedFields(c.getApplicationContext()));
        }
        return validation;
    }

    /** For the scenarios: the list of fields shipped with the car's model on or off, so the owner's own checks can be tried on their own. */
    static void shippedOn(Context c, boolean on) {
        validation(c).shipped(on ? shippedFields(c.getApplicationContext()) : () -> java.util.Collections.<String>emptySet());
    }

    private static java.util.function.Supplier<java.util.Set<String>> shippedFields(final Context app) {
        return () -> {
            com.chrisfriday.driverprofiles.profiles.VehicleDef d = VehicleDefs.current(app);
            if (d == null) return java.util.Collections.<String>emptySet();
            if (!d.validated.isEmpty()) return d.validated;
            // a model the app does not know: only what its owner chose to use from the reference car, after the warning
            com.chrisfriday.driverprofiles.profiles.VehicleDef ref = d.id.equals(com.chrisfriday.driverprofiles.profiles.VehicleDef.UNKNOWN) && settings(app).useReferenceSettings()
                    ? VehicleDefs.byId(app, VehicleDefs.REFERENCE) : null;
            return ref == null ? java.util.Collections.<String>emptySet() : ref.validated;
        };
    }

    /** What names the car's software: the head unit's build and the version of the adapter the app talks to. Either changes with a car update. */
    static String carSoftware(Context c) {
        String adapter;
        try { adapter = String.valueOf(c.getPackageManager().getPackageInfo("com.ts.appservice.caradapter", 0).getLongVersionCode()); }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { adapter = "none"; }
        return android.os.Build.DISPLAY + ", adapter " + adapter;
    }

    /** True when the app shows only validated fields. Default: on in a release build, off in a debug build (the scenarios). */
    static boolean validationGate(Context c) { return BuildPolicy.validationGate(debug(c), settings(c).validationGate()); }

    /** What the start-up controller last decided, in words, for the debug dump; "none" before it has run. */
    static synchronized String startupDecision() { return startup == null ? "none" : startup.lastDecision(); }

    // ---- floating button (spec 8.1a) ---------------------------------------------------------------

    /** Whether an overlay window can be drawn at all (the "display over other apps" app-op). */
    static boolean canOverlay(Context c) { return android.provider.Settings.canDrawOverlays(c); }

    // ---- active profile -------------------------------------------------------------------

    static String activeId(Context c) { return loadHistory(c).activeId(); }

    /** Nobody is the loaded driver from now on: Guest was chosen, or the loaded driver was deleted. */
    static void loadNobody(Context c) { loadFlow(c).nobody(); }

    static Profile active(Context c) {
        String id = activeId(c);
        try { return id == null ? null : store(c).get(id); } catch (IOException e) { return null; }
    }

    private static AppSettings settings;

    /** The app's own settings (backend switch, movement switch, detection sources, picker style). */
    static synchronized AppSettings settings(Context c) {
        if (settings == null) settings = new AppSettings(new PrefsStore(prefs(c)));
        return settings;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- 7.3 last-used recording ------------------------------------------------------------

    private static boolean recording;

    /** Start listening for the driver's own changes (idempotent). */
    static synchronized void startRecording(final Context c) {
        if (recording) return;
        recording = true;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        // no timer ticking while nothing changes: a flush is scheduled only after a change, and repeats until it has been saved
        final Runnable flush = new Runnable() {
            @Override public void run() {
                try { recorder.flush(now(), store(c)); } catch (IOException e) { Log.w(TAG, "last-used save failed: " + e); }
                if (recorder.hasPending()) h.postDelayed(this, 1000);
            }
        };
        for (Setting s : Setting.values()) {
            if (!s.lastUsedCapable) continue;
            car(c).capability(s).addListener((st, v, external) -> {
                recorder.onChange(st, v, external, now(), car(c).state(), active(c));
                if (recorder.hasPending()) { h.removeCallbacks(flush); h.postDelayed(flush, LastUsedRecorder.DEBOUNCE_MS + 100); }
            });
        }
    }

    private static ProfileStore.LegacySettings legacy(final Context c) {
        return new ProfileStore.LegacySettings() {
            @Override public boolean killed(Setting alert) { return ProfileService.legacyKilled(c, alert); }
            @Override public int seatFan(boolean driver) { return ProfileService.legacySeatFan(c, driver); }
        };
    }
}
