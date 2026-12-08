package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Local JSON Backup & Restore:
 * Exports and restores all app settings (both drivers' profiles, switches, seats, sunshade,
 * regen/drive mode, auto-open) plus trip history and battery test state to a single
 * human-readable JSON file (naglab-backup.json) in the app's external files folder.
 */
final class LocalBackup {
    static final String FILENAME = "naglab-backup.json";
    private static final String[] PREF_NAMES = {
            NagService.PREFS, Drivers.STORE + 1, Drivers.STORE + 2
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

    private LocalBackup() {
    }

    static File backupFile(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) dir = ctx.getFilesDir();
        return new File(dir, FILENAME);
    }

    static String statusLine(Context ctx) {
        File f = backupFile(ctx);
        if (!f.isFile() || f.length() == 0) {
            return "No backup saved yet (" + f.getAbsolutePath() + ")";
        }
        String when = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
                .format(new Date(f.lastModified()));
        long kb = Math.max(1L, f.length() / 1024L);
        return "Last backup: " + when + " (" + kb + " KB) — " + f.getAbsolutePath();
    }

    static Summary backup(Context ctx) {
        File out = backupFile(ctx);
        try {
            JSONObject root = new JSONObject();
            root.put("format", 1);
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
            return new Summary(true, "Saved " + prefCount + " settings & " + tripsCount + " trips",
                    out, prefCount, tripsCount);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "backup failed: " + t.getMessage());
            return new Summary(false, "Backup failed: " + t.getMessage(), out, 0, 0);
        }
    }

    static Summary restore(Context ctx) {
        File src = backupFile(ctx);
        if (!src.isFile() || src.length() == 0) {
            return new Summary(false, "No backup file found at " + src.getAbsolutePath(), src, 0, 0);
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
                        if ("b".equals(t)) ed.putBoolean(k, item.optBoolean("v", false));
                        else if ("i".equals(t)) ed.putInt(k, item.optInt("v", 0));
                        else if ("l".equals(t)) ed.putLong(k, item.optLong("v", 0L));
                        else if ("f".equals(t)) ed.putFloat(k, (float) item.optDouble("v", 0.0));
                        else if ("s".equals(t)) ed.putString(k, item.optString("v", ""));
                        else if ("ss".equals(t)) {
                            JSONArray arr = item.optJSONArray("v");
                            Set<String> set = new HashSet<>();
                            if (arr != null) {
                                for (int i = 0; i < arr.length(); i++) set.add(arr.optString(i, ""));
                            }
                            ed.putStringSet(k, set);
                        } else {
                            continue;
                        }
                        prefCount++;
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
            NagService.sync(ctx);
            Log.w(DmsClient.TAG, "backup: restored " + prefCount + " settings, " + tripsCount + " trips from " + src);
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
        for (String ln : s.split("\n")) {
            if (!ln.trim().isEmpty()) n++;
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
