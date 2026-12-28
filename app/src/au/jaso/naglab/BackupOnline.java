package au.jaso.naglab;

import android.content.Context;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * About > Back up > Save online / Put back from a code (#106). The same backup file as the
 * phone download, locked on the car (BackupCode) and kept by the collector for DAYS days. The
 * code is shown once and kept on this car only (prefs backup_online_*, left out of backups).
 * Blocking: worker threads only.
 */
final class BackupOnline {
    private BackupOnline() {
    }

    static final int DAYS = 14;
    static final String KEY_CODE = "backup_online_code", KEY_UNTIL = "backup_online_until";

    /** What a try came to. code/until on a save; settings/files on a put back. */
    static final class Result {
        enum Kind { OK, OFFLINE, REFUSED, NOT_FOUND, WRONG, FAILED }
        Kind kind;
        String code, why;
        long until;
        int settings, files;

        static Result of(Kind k, String why) {
            Result r = new Result();
            r.kind = k;
            r.why = why;
            return r;
        }
    }

    static Result save(Context c) {
        Context app = c.getApplicationContext();
        try {
            byte[] text = SettingsBackup.saveNow(app).getBytes(StandardCharsets.UTF_8);
            String code = BackupCode.newCode();
            String body = BackupCode.uploadJson(code, BackupCode.lock(text, code));
            NagService.liftDataBlockForUpdate(app);   // a car that keeps apps off its SIM
            String reply = ShareClient.post("/v1/backup", body);
            if (reply == null) return Result.of(Result.Kind.OFFLINE, null);
            if (!reply.contains("\"ok\":true")) {
                Log.w(NagService.TAG, "backup online: not taken: " + reply);
                return Result.of(Result.Kind.REFUSED, reply);
            }
            Result r = Result.of(Result.Kind.OK, null);
            r.code = code;
            r.until = System.currentTimeMillis() + DAYS * 86_400_000L;
            app.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CODE, code).putLong(KEY_UNTIL, r.until).apply();
            NagService.event(app, "backup online: saved, " + (body.length() / 1024) + " KB, kept " + DAYS + " days");
            return r;
        } catch (Exception e) {
            Log.w(NagService.TAG, "backup online: save", e);
            return Result.of(Result.Kind.FAILED, e.getClass().getSimpleName());
        }
    }

    /** Fetches, unlocks and puts back. The caller restarts the app after an OK. */
    static Result restore(Context c, String code) {
        Context app = c.getApplicationContext();
        try {
            NagService.liftDataBlockForUpdate(app);
            String reply = ShareClient.get("/v1/backup/" + BackupCode.id(code), 1024 * 1024);
            if (reply == null) return Result.of(Result.Kind.OFFLINE, null);
            byte[] blob = BackupCode.dataFrom(reply);
            if (blob == null) {
                return reply.contains("no such backup") ? Result.of(Result.Kind.NOT_FOUND, null)
                        : Result.of(Result.Kind.REFUSED, reply);
            }
            byte[] text;
            try {
                text = BackupCode.unlock(blob, code);
            } catch (GeneralSecurityException e) {
                return Result.of(Result.Kind.WRONG, null);
            }
            SettingsFile.Data d = SettingsBackup.restore(app, SettingsFile.read(new String(text, StandardCharsets.UTF_8)));
            Result r = Result.of(Result.Kind.OK, null);
            r.settings = d.settings();
            r.files = d.files.size();
            NagService.event(app, "backup online: put back from a code");
            return r;
        } catch (IllegalArgumentException e) {
            Log.w(NagService.TAG, "backup online: restore", e);
            return Result.of(Result.Kind.WRONG, null);
        } catch (Exception e) {
            Log.w(NagService.TAG, "backup online: restore", e);
            return Result.of(Result.Kind.FAILED, e.getClass().getSimpleName());
        }
    }

    /** The last code this car saved, while the collector still keeps it; else null. */
    static String lastCode(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        return p.getLong(KEY_UNTIL, 0) > System.currentTimeMillis() ? p.getString(KEY_CODE, null) : null;
    }

    static long lastUntil(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getLong(KEY_UNTIL, 0);
    }
}
