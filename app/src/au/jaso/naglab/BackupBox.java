package au.jaso.naglab;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * About > Back up to your phone (#106): the same file the remover saves (settings, drivers, trips,
 * battery test), handed to a phone on the car's Wi-Fi. The page is served only while the box is
 * up: closing it, or leaving or turning the screen (MainActivity.onPause), stops it.
 *
 * The box itself says only where to go. What to do with the file, and how to put it back, is on
 * the phone's page, where the file is.
 *
 * Save online / Put back from a code (#106, BackupOnline): the same file, locked on the car and
 * kept by the collector 14 days under a code shown here. Works with no Wi-Fi too (car's SIM).
 */
final class BackupBox {
    private final MainActivity a;
    private ReportServer server;
    private Sheet sheet;
    private boolean busy;
    /** Goes up when the box closes or the screen is left: a backup still being made for an
     *  older one stops its server instead of showing it. */
    private int token;

    BackupBox(MainActivity a) {
        this.a = a;
    }

    void open() {
        if (busy) return;
        busy = true;
        final int tok = token;
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            String err = null;
            ReportServer srv = null;
            List<String> ips = new ArrayList<>();
            try {
                byte[] text = SettingsBackup.saveNow(app).getBytes(StandardCharsets.UTF_8);
                File csv = new File(app.getExternalFilesDir(null), "trips.csv");
                byte[] trips = csv.isFile() ? java.nio.file.Files.readAllBytes(csv.toPath()) : new byte[0];
                ips = ReportServer.addresses();
                if (!ips.isEmpty()) {
                    srv = new ReportServer(page(trips.length > 0), trips).file("/" + SettingsFile.NAME, "text/plain; charset=utf-8", text);
                    if (!srv.start()) srv = null;
                }
            } catch (Exception e) {
                Log.w(NagService.TAG, "backup: " + e);
                err = String.valueOf(e.getMessage());
            }
            final String fErr = err;
            final ReportServer fSrv = srv;
            final String at = srv == null ? null : "http://" + ips.get(0) + ":" + ReportServer.PORT;
            a.runOnUiThread(() -> {
                busy = false;
                if (tok != token || a.isFinishing() || a.isDestroyed()) {
                    if (fSrv != null) fSrv.stop();
                    return;
                }
                close();
                server = fSrv;
                show(at, fErr);
            });
        }, "naglab-backup").start();
    }

    /** at = the address to open, null = the car is on no network; err = the file couldn't be made. */
    void show(String at, String err) {
        Sheet sh = new Sheet(a, Words.t("backup_title"));
        if (err != null) sh.text(Words.f("backup_failed", err));
        else if (at != null) sh.text(Words.t("batt_report_open_wifi")).big(at).note(Words.t("backup_open"));
        else sh.text(Words.t("backup_no_wifi"));
        String last = BackupOnline.lastCode(a);
        if (last != null) {
            sh.note(Words.f("backup_online_last", BackupCode.shown(last),
                    Trips.dateShown(BackupOnline.lastUntil(a), java.util.Calendar.getInstance())));
        }
        sheet = sh;
        sh.button(Words.t("backup_online_restore_btn"), false, this::askCode);
        sh.button(Words.t("backup_online_save_btn"), false, this::saveOnline);
        sh.button(Words.t("btn_done"), true, null).onDismiss(() -> {
            if (sheet != sh) return;   // an older box's late goodbye must not stop a newer one
            if (server != null) server.stop();
            server = null;
            sheet = null;
        }).show();
    }

    // ---- Save online / Put back from a code

    private void saveOnline() {
        if (busy) return;
        busy = true;
        final int tok = token;
        final Sheet wait = new Sheet(a, Words.t("backup_online_save_title")).text(Words.t("backup_online_saving"));
        wait.show();
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            final BackupOnline.Result r = BackupOnline.save(app);
            a.runOnUiThread(() -> {
                busy = false;
                wait.dismiss();
                if (tok != token || a.isFinishing() || a.isDestroyed()) return;
                saved(r);
            });
        }, "naglab-backup-online").start();
    }

    /** The code once it's saved, or why it wasn't. */
    void saved(BackupOnline.Result r) {
        Sheet sh = new Sheet(a, Words.t("backup_online_save_title"));
        if (r.kind == BackupOnline.Result.Kind.OK) {
            sh.big(BackupCode.shown(r.code))
                    .text(Words.f("backup_online_saved", Trips.dateShown(r.until, java.util.Calendar.getInstance())))
                    .note(Words.t("backup_online_private"));
        } else {
            sh.text(failText(r));
        }
        sh.button(Words.t("btn_done"), true, null).show();
    }

    void askCode() {
        Sheet sh = new Sheet(a, Words.t("backup_online_restore_title")).text(Words.t("backup_online_restore_body"));
        final android.widget.EditText e = new android.widget.EditText(a);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setHint("XXXX-XXXX-XXXX-XXXX");
        e.setTextSize(26);
        e.setTextColor(MainActivity.TEXT);
        e.setHintTextColor(MainActivity.SUB);
        e.setSingleLine(true);
        sh.body().addView(e, new android.widget.LinearLayout.LayoutParams(-1, -2));
        sh.button(Words.t("btn_cancel"), false, null);
        sh.button(Words.t("backup_online_restore_go"), true, () -> {
            String code = BackupCode.clean(e.getText().toString());
            if (code == null) {
                new Sheet(a, Words.t("backup_online_restore_title")).text(Words.t("backup_online_bad_code"))
                        .button(Words.t("btn_done"), true, this::askCode).show();
                return;
            }
            restore(code);
        }).show();
    }

    private void restore(final String code) {
        if (busy) return;
        busy = true;
        final Sheet wait = new Sheet(a, Words.t("backup_online_restore_title")).text(Words.t("backup_online_fetching"));
        wait.show();
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            final BackupOnline.Result r = BackupOnline.restore(app, code);
            a.runOnUiThread(() -> {
                busy = false;
                wait.dismiss();
                if (a.isFinishing() || a.isDestroyed()) {
                    if (r.kind == BackupOnline.Result.Kind.OK) restart(app);
                    return;
                }
                Sheet sh = new Sheet(a, Words.t("backup_online_restore_title"));
                if (r.kind == BackupOnline.Result.Kind.OK) {
                    // The old settings are still in this process: it ends, and the screen comes back
                    // with the ones just put back (as after the installer's restore).
                    sh.text(Words.t("backup_online_restored")).button(Words.t("btn_done"), true, () -> restart(app)).show();
                    a.getWindow().getDecorView().postDelayed(() -> restart(app), 4000);
                } else {
                    sh.text(failText(r)).button(Words.t("btn_done"), true, null).show();
                }
            });
        }, "naglab-backup-online").start();
    }

    private static boolean restarting;

    /** Opens the screen again in a moment and ends this process. The app may start an activity
     *  from the background: it has the overlay permission. If it doesn't come up, the service is
     *  back within seconds anyway (notification listener) and the icon opens the screen. */
    private static void restart(Context app) {
        if (restarting) return;
        restarting = true;
        try {
            android.content.Intent i = new android.content.Intent(app, MainActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(app, 106, i,
                    android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_CANCEL_CURRENT);
            android.app.AlarmManager am = app.getSystemService(android.app.AlarmManager.class);
            if (am != null) am.set(android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 1500, pi);
        } catch (Exception e) {
            Log.w(NagService.TAG, "backup online: restart", e);
        }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                () -> android.os.Process.killProcess(android.os.Process.myPid()), 300);
    }

    static String failText(BackupOnline.Result r) {
        switch (r.kind) {
            case OFFLINE: return Words.t("backup_online_offline");
            case NOT_FOUND: return Words.t("backup_online_not_found");
            case WRONG: return Words.t("backup_online_wrong");
            case REFUSED: return Words.t("backup_online_refused");
            default: return Words.f("backup_failed", r.why == null ? "?" : r.why);
        }
    }

    void close() {
        token++;
        Sheet was = sheet;
        sheet = null;
        if (server != null) server.stop();
        server = null;
        if (was != null) was.dismiss();
    }

    private static String page(boolean trips) {
        return "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
                + "<title>Nag Killer backup</title><body style='font:17px/1.5 sans-serif;max-width:36em;margin:1.5em auto;padding:0 1em'>"
                + "<h2 style='font-weight:500'>" + esc(Words.t("backup_page_title")) + "</h2>"
                + "<p><a href='/" + SettingsFile.NAME + "' style='font-size:20px'>" + esc(Words.t("backup_page_file")) + "</a></p>"
                + "<p>" + esc(Words.t("backup_page_keep")) + "</p>"
                + "<p>" + esc(Words.t("backup_page_restore")) + "</p>"
                + (trips ? "<p><a href='/trips.csv'>" + esc(Words.t("backup_page_csv")) + "</a></p>" : "")
                + "</body>";
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
