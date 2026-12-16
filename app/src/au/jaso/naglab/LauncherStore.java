package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistence and PackageManager helpers for the BYD Pulse custom launcher:
 * - 6 customizable dock slots with smart automotive defaults on first launch
 * - Cached launchable app list for a butter-smooth full-screen App Drawer
 * - Safe OEM BYD Home fallback and Android Default Launcher settings shortcut
 */
final class LauncherStore {
    private static final String PREFS = "bydpulse_launcher";
    private static final String KEY_DOCK = "dock_pkgs";
    private static final String KEY_KEEP_HOME = "keep_default_home";
    static final int DOCK_SLOTS = 6;

    /** Preferred default apps to auto-populate the dock on first run (only installed ones are added). */
    private static final String[] PREFERRED_DEFAULTS = {
            "com.google.android.apps.maps",
            "com.waze",
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.byd.carsettings",
            "com.android.settings",
            "com.byd.phone",
            "com.byd.radio",
            "com.byd.music",
            "com.byd.nav",
            "com.android.chrome",
            "org.mozilla.firefox",
    };

    static final class AppEntry {
        final String label;
        final String pkg;
        final String activity;
        final Drawable icon;

        AppEntry(String label, String pkg, String activity, Drawable icon) {
            this.label = label;
            this.pkg = pkg;
            this.activity = activity;
            this.icon = icon;
        }
    }

    private static volatile List<AppEntry> cachedApps;
    private static volatile Map<String, AppEntry> cachedByPkg;

    private LauncherStore() {
    }

    static synchronized List<AppEntry> getApps(Context ctx, boolean forceRefresh) {
        if (cachedApps != null && !forceRefresh) return cachedApps;
        PackageManager pm = ctx.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        List<AppEntry> out = new ArrayList<>();
        Map<String, AppEntry> byPkg = new HashMap<>();
        String myPkg = ctx.getPackageName();
        if (list != null) {
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg == null || pkg.equals(myPkg)) continue;
                if (byPkg.containsKey(pkg)) continue;
                CharSequence cs = ri.loadLabel(pm);
                String label = cs != null && cs.length() > 0 ? cs.toString().trim() : pkg;
                Drawable icon = null;
                try {
                    icon = ri.loadIcon(pm);
                } catch (Throwable ignored) {
                }
                AppEntry entry = new AppEntry(label, pkg, ri.activityInfo.name, icon);
                out.add(entry);
                byPkg.put(pkg, entry);
            }
        }
        Collections.sort(out, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        cachedApps = out;
        cachedByPkg = byPkg;
        return out;
    }

    static AppEntry findByPkg(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        if (cachedByPkg == null) getApps(ctx, false);
        return cachedByPkg != null ? cachedByPkg.get(pkg) : null;
    }

    static List<String> getDockPackages(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saved = sp.getString(KEY_DOCK, null);
        if (saved != null) {
            List<String> out = new ArrayList<>();
            for (String p : saved.split(",")) {
                String s = p.trim();
                if (!s.isEmpty()) out.add(s);
            }
            while (out.size() < DOCK_SLOTS) out.add("");
            return out.subList(0, DOCK_SLOTS);
        }
        // First run: populate from installed preferred car apps
        List<AppEntry> all = getApps(ctx, false);
        List<String> defaults = new ArrayList<>();
        for (String pref : PREFERRED_DEFAULTS) {
            if (defaults.size() >= DOCK_SLOTS) break;
            if (findByPkg(ctx, pref) != null) defaults.add(pref);
        }
        for (AppEntry e : all) {
            if (defaults.size() >= DOCK_SLOTS) break;
            if (!defaults.contains(e.pkg)) defaults.add(e.pkg);
        }
        while (defaults.size() < DOCK_SLOTS) defaults.add("");
        saveDockPackages(ctx, defaults);
        return defaults;
    }

    static void saveDockPackages(Context ctx, List<String> pkgs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DOCK_SLOTS; i++) {
            if (i > 0) sb.append(',');
            String p = i < pkgs.size() && pkgs.get(i) != null ? pkgs.get(i).trim() : "";
            sb.append(p);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_DOCK, sb.toString()).apply();
    }

    static void setDockSlot(Context ctx, int slot, String pkg) {
        if (slot < 0 || slot >= DOCK_SLOTS) return;
        List<String> cur = new ArrayList<>(getDockPackages(ctx));
        cur.set(slot, pkg == null ? "" : pkg);
        saveDockPackages(ctx, cur);
    }

    static boolean launchApp(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) {
                AppEntry e = findByPkg(ctx, pkg);
                if (e != null) {
                    i = new Intent(Intent.ACTION_MAIN);
                    i.addCategory(Intent.CATEGORY_LAUNCHER);
                    i.setComponent(new ComponentName(e.pkg, e.activity));
                }
            }
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "launcher: failed to start " + pkg + ": " + t);
            return false;
        }
    }

    /** Launch the OEM BYD Home screen (any other CATEGORY_HOME activity that isn't BYD Pulse). */
    static boolean launchOemHome(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> homes = pm.queryIntentActivities(home, 0);
        String myPkg = ctx.getPackageName();
        ResolveInfo fallback = null;
        if (homes != null) {
            for (ResolveInfo ri : homes) {
                if (ri.activityInfo == null) continue;
                String p = ri.activityInfo.packageName;
                if (myPkg.equals(p)) continue;
                if (p.contains("byd") || p.contains("dilink") || p.contains("ts.")) {
                    return startHomeResolve(ctx, ri);
                }
                if (fallback == null) fallback = ri;
            }
        }
        return fallback != null && startHomeResolve(ctx, fallback);
    }

    private static boolean startHomeResolve(Context ctx, ResolveInfo ri) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            i.setComponent(new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "launcher: OEM home failed: " + t);
            return false;
        }
    }

    static boolean isDefaultLauncher(Context ctx) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && ctx.getPackageName().equals(ri.activityInfo.packageName);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isKeepDefaultHome(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_KEEP_HOME, false);
    }

    static void setKeepDefaultHome(Context ctx, boolean keep) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_KEEP_HOME, keep).apply();
    }

    /** Re-assert BYD Pulse as the system default Home launcher via local ADB (survives DiLink reboots). */
    static void applyDefaultHomeViaLocalAdb(final Context ctx, final boolean openHome, final long delayMs, final Runnable onDone) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            AdbLocal adb = null;
            try {
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, true, 15_000, null);
                String comp = app.getPackageName() + "/" + LauncherActivity.class.getName();
                String cmd = "cmd package set-home-activity " + HelperScript.quote(comp) + " 2>&1";
                if (openHome) {
                    cmd += "; am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "
                            + HelperScript.quote(comp) + " 2>&1";
                }
                String res = adb.shell(cmd);
                Log.w(DmsClient.TAG, "launcher: set-home-activity via local ADB -> " + (res == null ? "" : res.trim()));
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "launcher: set-home-activity via local ADB failed: " + t.getMessage());
            } finally {
                if (adb != null) adb.close();
                if (onDone != null) onDone.run();
            }
        }, "bydpulse-home-restore").start();
    }

    /** Called on boot: if the user enabled Keep as Default Home, re-apply via local ADB after boot settles. */
    static void onBoot(Context ctx) {
        if (!isKeepDefaultHome(ctx)) return;
        Log.w(DmsClient.TAG, "launcher: boot -> scheduling default Home restore");
        applyDefaultHomeViaLocalAdb(ctx, true, 3500, null);
    }

    /** If Keep as Default Home is enabled and BYD reset it, silently restore via local ADB. */
    static void ensureDefaultHomeIfKept(Context ctx) {
        if (isKeepDefaultHome(ctx) && !isDefaultLauncher(ctx)) {
            applyDefaultHomeViaLocalAdb(ctx, false, 0, null);
        }
    }

    static void openDefaultLauncherSettings(Context ctx) {
        for (String action : Arrays.asList(Settings.ACTION_HOME_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)) {
            try {
                Intent i = new Intent(action);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return;
            } catch (Throwable ignored) {
            }
        }
    }
}
