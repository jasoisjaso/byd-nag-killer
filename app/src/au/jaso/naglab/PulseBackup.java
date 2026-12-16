package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * BYD Pulse Backup & Restore:
 * Exports and restores all app settings (Nag Killer switches, Seats, Sunshade, Regen,
 * Auto-Open, ADB Rescue, Launcher dock & Default Home) plus trip history and battery test
 * state to a single human-readable JSON file (bydpulse-backup.json).
 */
final class PulseBackup {
    static final String FILENAME = "bydpulse-backup.json";
    private static final Set<String> VOLATILE_KEYS = new HashSet<>(Arrays.asList(
            "pulse_backup_hash", "pulse_backup_ms", "pulse_sync_hash", "pulse_sync_ms"
    ));
    private static final String[] PREF_NAMES = {
            NagService.PREFS, "bydpulse_launcher", Drivers.STORE + 1, Drivers.STORE + 2
    };
    private static final String[] DATA_FILES = {
            NagService.TRIPS_FILE, NagService.TRIP_NOW_FILE, NagService.TEST_FILE
    };

    static final class Summary {
        final boolean ok;
        final String message;
        final File file;
        final int prefsCount;
        final int tripsCount;

        Summary(boolean ok, String message, File file, int prefsCount, int tripsCount) {
            this.ok = ok;
            this.message = message;
            this.file = file;
            this.prefsCount = prefsCount;
            this.tripsCount = tripsCount;
        }
    }

    private PulseBackup() {
    }

    /** Primary backup path in app external files dir (always writable, easy to pull via ADB/USB). */
    static File primaryFile(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) dir = ctx.getFilesDir();
        return new File(dir, FILENAME);
    }

    /** Fallback location in /sdcard/Download for restoring after a clean reinstall. */
    static File downloadFile() {
        try {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (dl != null) return new File(dl, FILENAME);
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Find the best existing backup file (primary first, then Download fallback). */
    static File findExisting(Context ctx) {
        File f = primaryFile(ctx);
        if (f.isFile() && f.length() > 0) return f;
        File dl = downloadFile();
        if (dl != null && dl.isFile() && dl.length() > 0) return dl;
        return null;
    }

    /** Human-readable status line for the Pulse tab UI. */
    static String statusLine(Context ctx) {
        File f = findExisting(ctx);
        if (f == null) {
            return "No backup saved yet.\nSaves to: " + primaryFile(ctx).getAbsolutePath();
        }
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault());
        String when = fmt.format(new Date(f.lastModified()));
        long kb = Math.max(1, (f.length() + 512) / 1024);
        String extra = "";
        try {
            JSONObject root = new JSONObject(readUtf8(f));
            JSONObject files = root.optJSONObject("files");
            if (files != null && files.has(NagService.TRIPS_FILE)) {
                int lines = countNonEmptyLines(files.optString(NagService.TRIPS_FILE, ""));
                extra = " · " + lines + " trips";
            }
        } catch (Throwable ignored) {
        }
        return "Last backup: " + when + extra + " (" + kb + " KB)\n" + f.getAbsolutePath();
    }

    /** Write a full backup of all prefs + trip/battery files. */
    static Summary backup(Context ctx) {
        File out = primaryFile(ctx);
        try {
            JSONObject root = new JSONObject();
            root.put("format", 1);
            root.put("app", BrandConfig.APP_NAME);
            root.put("package", ctx.getPackageName());
            root.put("created_ms", System.currentTimeMillis());

            JSONObject prefsObj = new JSONObject();
            int prefCount = 0;
            for (String name : PREF_NAMES) {
                SharedPreferences sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
                JSONObject bag = new JSONObject();
                for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                    Object v = e.getValue();
                    if (v == null) continue;
                    JSONObject item = new JSONObject();
                    if (v instanceof Boolean) {
                        item.put("t", "b");
                        item.put("v", v);
                    } else if (v instanceof Integer) {
                        item.put("t", "i");
                        item.put("v", v);
                    } else if (v instanceof Long) {
                        item.put("t", "l");
                        item.put("v", v);
                    } else if (v instanceof Float) {
                        item.put("t", "f");
                        item.put("v", ((Float) v).doubleValue());
                    } else if (v instanceof String) {
                        item.put("t", "s");
                        item.put("v", v);
                    } else if (v instanceof Set) {
                        item.put("t", "ss");
                        JSONArray arr = new JSONArray();
                        for (Object s : (Set<?>) v) {
                            if (s != null) arr.put(String.valueOf(s));
                        }
                        item.put("v", arr);
                    } else {
                        continue;
                    }
                    bag.put(e.getKey(), item);
                    prefCount++;
                }
                prefsObj.put(name, bag);
            }
            root.put("prefs", prefsObj);

            JSONObject filesObj = new JSONObject();
            int tripsCount = 0;
            for (String fname : DATA_FILES) {
                File f = new File(ctx.getFilesDir(), fname);
                if (f.isFile() && f.length() > 0) {
                    String content = readUtf8(f);
                    filesObj.put(fname, content);
                    if (NagService.TRIPS_FILE.equals(fname)) {
                        tripsCount = countNonEmptyLines(content);
                    }
                }
            }
            root.put("files", filesObj);

            File parent = out.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            writeUtf8(out, root.toString(2));
            Log.w(DmsClient.TAG, "backup: saved " + prefCount + " settings, " + tripsCount + " trips -> " + out);
            return new Summary(true, "Backed up " + prefCount + " settings & " + tripsCount + " trips",
                    out, prefCount, tripsCount);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "backup failed: " + t.getMessage());
            return new Summary(false, "Backup failed: " + t.getMessage(), out, 0, 0);
        }
    }

    /** Restore all prefs + trip/battery files from the latest backup file. */
    static Summary restore(Context ctx) {
        File src = findExisting(ctx);
        if (src == null) {
            return new Summary(false, "No backup file found", null, 0, 0);
        }
        try {
            JSONObject root = new JSONObject(readUtf8(src));
            if (root.optInt("format", 0) != 1) {
                return new Summary(false, "Unsupported backup format", src, 0, 0);
            }

            int prefCount = 0;
            JSONObject prefsObj = root.optJSONObject("prefs");
            if (prefsObj != null) {
                for (String name : PREF_NAMES) {
                    JSONObject bag = prefsObj.optJSONObject(name);
                    if (bag == null) continue;
                    SharedPreferences.Editor ed = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit();
                    ed.clear();
                    Iterator<String> it = bag.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        JSONObject item = bag.optJSONObject(k);
                        if (item == null) continue;
                        String t = item.optString("t", "");
                        if ("b".equals(t)) {
                            ed.putBoolean(k, item.optBoolean("v"));
                            prefCount++;
                        } else if ("i".equals(t)) {
                            ed.putInt(k, item.optInt("v"));
                            prefCount++;
                        } else if ("l".equals(t)) {
                            ed.putLong(k, item.optLong("v"));
                            prefCount++;
                        } else if ("f".equals(t)) {
                            ed.putFloat(k, (float) item.optDouble("v"));
                            prefCount++;
                        } else if ("s".equals(t)) {
                            ed.putString(k, item.optString("v", ""));
                            prefCount++;
                        } else if ("ss".equals(t)) {
                            JSONArray arr = item.optJSONArray("v");
                            Set<String> set = new HashSet<>();
                            if (arr != null) {
                                for (int i = 0; i < arr.length(); i++) {
                                    set.add(arr.optString(i, ""));
                                }
                            }
                            ed.putStringSet(k, set);
                            prefCount++;
                        }
                    }
                    ed.commit();
                }
            }

            int tripsCount = 0;
            JSONObject filesObj = root.optJSONObject("files");
            if (filesObj != null) {
                for (String fname : DATA_FILES) {
                    if (!filesObj.has(fname)) continue;
                    String content = filesObj.optString(fname, "");
                    writeUtf8(new File(ctx.getFilesDir(), fname), content);
                    if (NagService.TRIPS_FILE.equals(fname)) {
                        tripsCount = countNonEmptyLines(content);
                    }
                }
            }

            NagService.tripsVersion++;
            NagService.sync(ctx);
            Log.w(DmsClient.TAG, "restore: restored " + prefCount + " settings, " + tripsCount + " trips from " + src);
            return new Summary(true, "Restored " + prefCount + " settings & " + tripsCount + " trips",
                    src, prefCount, tripsCount);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "restore failed: " + t.getMessage());
            return new Summary(false, "Restore failed: " + t.getMessage(), src, 0, 0);
        }
    }

    private static int countNonEmptyLines(String s) {
        if (s == null || s.isEmpty()) return 0;
        int n = 0;
        for (String line : s.split("\n")) {
            if (!line.trim().isEmpty()) n++;
        }
        return n;
    }


    private static String readUtf8(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) >= 0) out.write(buf, 0, r);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeUtf8(File f, String content) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }
}
