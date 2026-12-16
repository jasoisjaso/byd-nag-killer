package au.jaso.naglab;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import dalvik.system.PathClassLoader;

/**
 * Steering-wheel / hardware key mapping for BYD DiLink 5.
 *
 * Subscribes to Thundersoft's native DiLink 5 key service (com.ts.lib.settings.key.KeySettingsManager
 * or android.hardware.bydauto.SettingsManagerImpl) via reflection on /system/framework/ts-framework.jar,
 * adapted from Yash Srivastava's Overdrive-release (MIT license).
 *
 * Note: DiLink 5 key callbacks are observational (BYD's own key action still runs), so unused
 * buttons or long-presses work best.
 */
final class SteeringKeys {
    private static final String TAG = "NagLab";
    private static final String KEY_ENABLED = "pulse_key_enabled";
    private static final String KEY_CODE = "pulse_key_code";
    private static final String KEY_CLICK = "pulse_key_click";
    private static final String KEY_ACTION = "pulse_key_action";

    static final int CLICK_ANY = 0;
    static final int CLICK_SHORT = 1;
    static final int CLICK_LONG = 2;

    static final int ACTION_NONE = 0;
    static final int ACTION_KILL_NAGS = 1;
    static final int ACTION_CYCLE_DRIVE = 2;
    static final int ACTION_DRIVER_SEAT = 3;
    static final int ACTION_OPEN_LAUNCHER = 4;
    static final int ACTION_COMFORT_OFF = 5;

    static final String[] ACTION_LABELS = {
            "Off",
            "Kill Nags",
            "Cycle Drive Mode",
            "Toggle Driver Seat",
            "Open Cockpit Home",
            "All Comfort Off"
    };

    private static final long DEBOUNCE_MS = 600L;
    private static final long LEARN_TIMEOUT_MS = 15_000L;

    interface LearnCallback {
        void onLearned(int keyValue, int click);
        void onTimeout();
    }

    private static final Handler mainH = new Handler(Looper.getMainLooper());
    private static volatile boolean subscribed;
    private static volatile String sourceName = "Not connected";
    private static volatile Object managerRef;
    private static volatile Object proxyRef;
    private static volatile Method unsubMethod;
    private static volatile long lastTriggerMs;
    private static volatile LearnCallback learnCb;
    private static volatile Runnable learnTimeoutTask;

    private SteeringKeys() {
    }

    // ---- Pure-Java logic (unit-tested) ----

    static boolean matches(int boundKey, int boundClick, int keyValue, int click) {
        if (boundKey < 0 || keyValue != boundKey) return false;
        return boundClick == CLICK_ANY || click == boundClick;
    }

    static String clickLabel(int click) {
        if (click == CLICK_SHORT) return "Short press";
        if (click == CLICK_LONG) return "Long press";
        return "Any press";
    }

    static String describeBinding(int keyValue, int click) {
        if (keyValue < 0) return "Not mapped";
        return "Key " + keyValue + " · " + clickLabel(click);
    }

    static String actionLabel(int action) {
        if (action >= 0 && action < ACTION_LABELS.length) return ACTION_LABELS[action];
        return ACTION_LABELS[0];
    }

    // ---- Saved settings ----

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply();
        if (on) {
            start(c);
            NagService.sync(c);
        } else {
            stop();
            NagService.sync(c);
        }
    }

    static int boundKey(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getInt(KEY_CODE, -1);
    }

    static int boundClick(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getInt(KEY_CLICK, CLICK_ANY);
    }

    static int boundAction(Context c) {
        int a = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getInt(KEY_ACTION, ACTION_KILL_NAGS);
        return (a >= 0 && a < ACTION_LABELS.length) ? a : ACTION_KILL_NAGS;
    }

    static void setBinding(Context c, int keyValue, int click) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_CODE, keyValue)
                .putInt(KEY_CLICK, click)
                .apply();
    }

    static void setAction(Context c, int action) {
        int clamped = (action >= 0 && action < ACTION_LABELS.length) ? action : ACTION_NONE;
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_ACTION, clamped)
                .apply();
    }

    static void clearBinding(Context c) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_CODE)
                .remove(KEY_CLICK)
                .apply();
    }

    static String statusLine(Context c) {
        if (learnCb != null) return "Listening... press a steering-wheel button now";
        if (!isEnabled(c)) return "Off";
        if (subscribed) return "Active (" + sourceName + ")";
        return sourceName;
    }

    // ---- Learn mode ----

    static void beginLearn(Context ctx, final LearnCallback cb) {
        final Context app = ctx.getApplicationContext();
        cancelLearn();
        learnCb = cb;
        start(app);
        Runnable timeout = new Runnable() {
            @Override
            public void run() {
                LearnCallback pending = learnCb;
                if (pending == cb) {
                    learnCb = null;
                    learnTimeoutTask = null;
                    if (!isEnabled(app)) stop();
                    pending.onTimeout();
                }
            }
        };
        learnTimeoutTask = timeout;
        mainH.postDelayed(timeout, LEARN_TIMEOUT_MS);
    }

    static void cancelLearn() {
        learnCb = null;
        if (learnTimeoutTask != null) {
            mainH.removeCallbacks(learnTimeoutTask);
            learnTimeoutTask = null;
        }
    }

    // ---- DiLink 5 reflection subscription ----

    static synchronized void start(Context ctx) {
        if (subscribed) return;
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                attach(app);
            }
        }, "bydpulse-keys").start();
    }

    static synchronized void stop() {
        if (!subscribed) return;
        try {
            if (unsubMethod != null && managerRef != null && proxyRef != null) {
                unsubMethod.invoke(managerRef, proxyRef);
            }
        } catch (Throwable t) {
            Log.w(TAG, "keys: unsubscribe failed: " + t);
        } finally {
            subscribed = false;
            managerRef = null;
            proxyRef = null;
            unsubMethod = null;
            sourceName = "Stopped";
        }
    }

    private static synchronized void attach(final Context app) {
        if (subscribed) return;
        ClassLoader cl = loadFrameworkClassLoader(app);
        Class<?> listenerCls;
        try {
            listenerCls = cl.loadClass("com.ts.lib.settings.key.OnKeyListener");
        } catch (Throwable t) {
            sourceName = "Unavailable (DiLink 5 key service not found)";
            Log.w(TAG, "keys: OnKeyListener not found: " + t.getMessage());
            return;
        }

        Object proxy = Proxy.newProxyInstance(
                listenerCls.getClassLoader(),
                new Class<?>[]{listenerCls},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object p, Method m, Object[] args) {
                        String name = m.getName();
                        if ("onKeyClick".equals(name) && args != null && args.length >= 2) {
                            int keyVal = ((Number) args[0]).intValue();
                            int click = ((Number) args[1]).intValue();
                            onKeyEvent(app, keyVal, click);
                        } else if ("toString".equals(name)) {
                            return "BYDPulseKeyListener";
                        } else if ("hashCode".equals(name)) {
                            return System.identityHashCode(p);
                        } else if ("equals".equals(name)) {
                            return p == (args != null && args.length > 0 ? args[0] : null);
                        }
                        return null;
                    }
                });

        // 1. Primary path (verified in Sealion 7 ts-framework.jar): KeySettingsManager.subscribeKeyCallback
        if (tryAttach(cl, app, "com.ts.lib.settings.key.KeySettingsManager",
                "subscribeKeyCallback", "unSubscribeKeyCallback", listenerCls, proxy, "KeySettingsManager")) {
            return;
        }
        // 2. Fallback path (other DiLink 5 builds): SettingsManagerImpl.setOnKeyListener
        if (tryAttach(cl, app, "android.hardware.bydauto.SettingsManagerImpl",
                "setOnKeyListener", null, listenerCls, proxy, "SettingsManagerImpl")) {
            return;
        }
        sourceName = "Unavailable (could not bind key manager)";
    }

    private static boolean tryAttach(ClassLoader cl, Context app, String mgrClassName,
                                     String subName, String unsubName, Class<?> listenerCls,
                                     Object proxy, String label) {
        try {
            Class<?> mgrCls = cl.loadClass(mgrClassName);
            Object mgr = null;
            try {
                Method gi = mgrCls.getMethod("getInstance", Context.class);
                mgr = gi.invoke(null, app);
            } catch (NoSuchMethodException ignored) {
                Method gi = mgrCls.getMethod("getInstance");
                mgr = gi.invoke(null);
            }
            if (mgr == null) return false;
            Method sub = mgrCls.getMethod(subName, listenerCls);
            sub.invoke(mgr, proxy);
            Method unsub = null;
            if (unsubName != null) {
                try {
                    unsub = mgrCls.getMethod(unsubName, listenerCls);
                } catch (Throwable ignored) {
                }
            }
            managerRef = mgr;
            proxyRef = proxy;
            unsubMethod = unsub;
            subscribed = true;
            sourceName = label;
            Log.w(TAG, "keys: subscribed via " + label);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "keys: " + label + " attach failed: " + t);
            return false;
        }
    }

    private static ClassLoader loadFrameworkClassLoader(Context app) {
        try {
            java.io.File jar = new java.io.File("/system/framework/ts-framework.jar");
            if (jar.isFile()) {
                return new PathClassLoader(jar.getAbsolutePath(), app.getClassLoader());
            }
        } catch (Throwable ignored) {
        }
        return app.getClassLoader();
    }

    private static void onKeyEvent(final Context app, final int keyValue, final int click) {
        Log.w(TAG, "keys: onKeyClick key=" + keyValue + " click=" + click);
        final LearnCallback cb = learnCb;
        if (cb != null) {
            cancelLearn();
            setBinding(app, keyValue, click == CLICK_SHORT || click == CLICK_LONG ? click : CLICK_ANY);
            mainH.post(new Runnable() {
                @Override
                public void run() {
                    cb.onLearned(keyValue, click);
                }
            });
            return;
        }
        if (!isEnabled(app)) return;
        if (!matches(boundKey(app), boundClick(app), keyValue, click)) return;

        long now = SystemClock.elapsedRealtime();
        if (now - lastTriggerMs < DEBOUNCE_MS) return;
        lastTriggerMs = now;

        final int action = boundAction(app);
        Log.w(TAG, "keys: matched key=" + keyValue + " click=" + click + " -> " + actionLabel(action));
        dispatch(app, action);
    }

    private static void dispatch(final Context app, int action) {
        switch (action) {
            case ACTION_KILL_NAGS:
                NagService.killNow(app);
                toast(app, "BYD Pulse: Silencing nags");
                break;
            case ACTION_CYCLE_DRIVE: {
                int next = NagService.pulseCycleDriveMode(app);
                toast(app, "Drive Mode → " + PulseFeatures.driveModeLabel(next));
                break;
            }
            case ACTION_DRIVER_SEAT: {
                PulseFeatures.Telemetry t = NagService.pulseTelemetry;
                boolean heat = t != null && !Float.isNaN(t.outsideTemp) && t.outsideTemp < 18f;
                int cur = Seats.pickLevel(NagService.seatDriver);
                int nextLvl = (cur + 1) % 3;
                int choice = nextLvl == 0 ? Seats.OFF
                        : heat ? (nextLvl == 1 ? Seats.HEAT_LOW : Seats.HEAT_HIGH)
                        : (nextLvl == 1 ? Seats.FAN_LOW : Seats.FAN_HIGH);
                NagService.pulseSetSeat(app, true, choice);
                String lbl = choice >= 0 && choice < Seats.WORDS.length ? Seats.WORDS[choice] : "Off";
                toast(app, "Driver Seat → " + lbl);
                break;
            }
            case ACTION_OPEN_LAUNCHER: {
                Intent i = new Intent(app, LauncherActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                app.startActivity(i);
                break;
            }
            case ACTION_COMFORT_OFF:
                NagService.pulseScene(app, "comfort_off");
                toast(app, "BYD Pulse: All Comfort Off");
                break;
            default:
                break;
        }
    }

    private static void toast(final Context app, final String msg) {
        mainH.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(app, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
