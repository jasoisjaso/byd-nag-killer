package au.jaso.naglab;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

/**
 * Saves and puts back the settings backup (see SettingsFile), for a quick remove before a
 * service visit and a quick return after it, even if the car was wiped in between.
 *
 * The remover and installer talk to it with broadcasts from the computer's adb shell, and the
 * file itself travels inside the broadcasts as base64 in pieces: Android 11's own rules keep the
 * adb shell out of the app's folders (stock Android 11 doesn't even let it read
 * /sdcard/Android/data/&lt;pkg&gt;), so no file is passed through storage. The receiver needs
 * android.permission.DUMP, which the adb shell has and ordinary apps can't get.
 *
 *   am broadcast -f 32 -n au.jaso.naglab/.SettingsBackup -a au.jaso.naglab.SAVE_SETTINGS --ei part N
 *       answers (the broadcast's result data) "N/TOTAL BASE64PIECE". Part 0 takes the snapshot;
 *       the next parts come from that same snapshot.
 *   am broadcast -f 32 -n au.jaso.naglab/.SettingsBackup -a au.jaso.naglab.RESTORE_SETTINGS
 *           --ei part N --ei parts TOTAL --es data BASE64PIECE
 *       answers "got N" for each piece, and after the last one "restored SETTINGS FILES" or
 *       "failed WHY". After a restore the app's process ends a second later, so nothing still
 *       holding the old settings writes them back; the installer then opens it again.
 * The app also keeps a copy in its external files folder (settings-backup.txt, refreshed when its
 * screen is left), for cars where a computer can read that folder.
 */
public class SettingsBackup extends BroadcastReceiver {
    static final String SAVE = "au.jaso.naglab.SAVE_SETTINGS", RESTORE = "au.jaso.naglab.RESTORE_SETTINGS";
    /** Base64 characters per piece: fits one Windows command line (32 767) with room to spare. */
    static final int PIECE = 20000;
    private static final String EXPORT = "settings-export.b64", IMPORT = "settings-import.b64";

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        int part = i.getIntExtra("part", 0);
        try {
            if (SAVE.equals(a)) {
                setResultData(savePiece(c, part));
            } else if (RESTORE.equals(a)) {
                String r = takePiece(c, part, i.getIntExtra("parts", 1), i.getStringExtra("data"));
                setResultData(r);
                if (r.startsWith("restored")) {
                    // A fresh start reads the settings that were just put back.
                    new Handler(Looper.getMainLooper()).postDelayed(
                            () -> android.os.Process.killProcess(android.os.Process.myPid()), 1000);
                }
            }
        } catch (Exception e) {
            Log.w(DmsClient.TAG, "settings backup " + a, e);
            setResultData("failed " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    static synchronized String savePiece(Context c, int part) throws Exception {
        File snap = new File(c.getCacheDir(), EXPORT);
        if (part == 0 || !snap.isFile()) {
            String text = SettingsFile.write(snapshot(c));
            writeBytes(snap, Base64.getEncoder().encode(text.getBytes(StandardCharsets.UTF_8)));
            writeCopy(c, text);
        }
        String b64 = new String(Files.readAllBytes(snap.toPath()), StandardCharsets.US_ASCII);
        int total = Math.max(1, (b64.length() + PIECE - 1) / PIECE);
        if (part < 0 || part >= total) throw new IllegalArgumentException("no part " + part + " of " + total);
        int from = part * PIECE;
        return part + "/" + total + " " + b64.substring(from, Math.min(b64.length(), from + PIECE));
    }

    static synchronized String takePiece(Context c, int part, int parts, String data) throws Exception {
        if (data == null || !data.matches("[A-Za-z0-9+/=]*")) throw new IllegalArgumentException("bad piece");
        File stage = new File(c.getCacheDir(), IMPORT);
        if (part == 0) stage.delete();
        long expect = stage.isFile() ? stage.length() / PIECE : 0;
        if (part != expect) {
            stage.delete();
            throw new IllegalArgumentException("piece " + part + " came, expected " + expect);
        }
        try (FileOutputStream o = new FileOutputStream(stage, true)) {
            o.write(data.getBytes(StandardCharsets.US_ASCII));
        }
        if (part < parts - 1) return "got " + part;
        byte[] text;
        try {
            text = Base64.getDecoder().decode(Files.readAllBytes(stage.toPath()));
        } finally {
            stage.delete();
        }
        SettingsFile.Data d = restore(c, SettingsFile.read(text));
        return "restored " + d.settings() + " " + d.files.size();
    }

    /** A copy when the app's screen is left, off the main thread. */
    static void saveSoon(Context c) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                writeCopy(app, SettingsFile.write(snapshot(app)));
            } catch (Exception e) {
                Log.w(DmsClient.TAG, "settings copy failed", e);
            }
        }, "settings-backup").start();
    }

    /** The backup as it is now, also kept as the copy in the files folder (#106: the Trips
     *  page hands it to a phone). Not on the main thread. */
    static String saveNow(Context c) throws Exception {
        String text = SettingsFile.write(snapshot(c.getApplicationContext()));
        writeCopy(c.getApplicationContext(), text);
        return text;
    }

    static SettingsFile.Data snapshot(Context c) throws Exception {
        SettingsFile.Data d = new SettingsFile.Data();
        d.made = System.currentTimeMillis();
        try {
            d.app = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        String[] names = new File(c.getApplicationInfo().dataDir, "shared_prefs").list();
        if (names != null) {
            for (String n : names) {
                if (!n.endsWith(".xml")) continue;
                String p = n.substring(0, n.length() - 4);
                if (!SettingsFile.prefsName(p)) continue;
                java.util.TreeMap<String, Object> keep = new java.util.TreeMap<>();
                for (Map.Entry<String, ?> e : c.getSharedPreferences(p, Context.MODE_PRIVATE).getAll().entrySet()) {
                    if (!SettingsFile.skipKey(e.getKey()) && e.getValue() != null) keep.put(e.getKey(), e.getValue());
                }
                d.prefs.put(p, keep);
            }
        }
        for (String f : SettingsFile.FILES) {
            File in = new File(c.getFilesDir(), f);
            if (in.isFile()) d.files.put(f, Files.readAllBytes(in.toPath()));
        }
        return d;
    }

    static synchronized SettingsFile.Data restore(Context c, SettingsFile.Data d) throws Exception {
        NagService.settingsRestored(c);   // before the settings land: not a car start
        for (Map.Entry<String, Map<String, Object>> p : d.prefs.entrySet()) {
            SharedPreferences sp = c.getSharedPreferences(p.getKey(), Context.MODE_PRIVATE);
            SharedPreferences.Editor e = sp.edit();
            for (String k : SettingsFile.toRemove(sp.getAll().keySet(), p.getValue())) e.remove(k);
            for (Map.Entry<String, Object> v : p.getValue().entrySet()) put(e, v.getKey(), v.getValue());
            if (!e.commit()) throw new java.io.IOException("can't write settings " + p.getKey());
        }
        for (Map.Entry<String, byte[]> f : d.files.entrySet()) {
            File tmp = new File(c.getFilesDir(), f.getKey() + ".tmp");
            writeBytes(tmp, f.getValue());
            if (!tmp.renameTo(new File(c.getFilesDir(), f.getKey()))) throw new java.io.IOException("can't write " + f.getKey());
        }
        String what = "settings put back: " + d.settings() + " settings, " + d.files.size()
                + " files, saved by " + d.app + " at " + d.made;
        Log.w(DmsClient.TAG, what);
        NagService.event(c, what);
        return d;
    }

    /** The copy in the external files folder, next to trips.csv and the reports. */
    private static synchronized void writeCopy(Context c, String text) throws Exception {
        File ext = c.getExternalFilesDir(null);
        if (ext == null) return;
        File tmp = new File(ext, SettingsFile.NAME + ".tmp");
        writeBytes(tmp, text.getBytes(StandardCharsets.UTF_8));
        if (!tmp.renameTo(new File(ext, SettingsFile.NAME))) tmp.delete();
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor e, String k, Object v) {
        if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
        else if (v instanceof Integer) e.putInt(k, (Integer) v);
        else if (v instanceof Long) e.putLong(k, (Long) v);
        else if (v instanceof Float) e.putFloat(k, (Float) v);
        else if (v instanceof String) e.putString(k, (String) v);
        else if (v instanceof Set) e.putStringSet(k, (Set<String>) v);
    }

    private static void writeBytes(File f, byte[] b) throws java.io.IOException {
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(b);
        }
    }
}
