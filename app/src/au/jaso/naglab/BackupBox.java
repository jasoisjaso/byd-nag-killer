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
        sheet = sh;
        sh.button(Words.t("btn_done"), true, null).onDismiss(() -> {
            if (sheet != sh) return;   // an older box's late goodbye must not stop a newer one
            if (server != null) server.stop();
            server = null;
            sheet = null;
        }).show();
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
