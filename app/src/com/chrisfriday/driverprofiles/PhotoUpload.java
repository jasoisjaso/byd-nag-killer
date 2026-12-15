package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.QrCode;
import com.chrisfriday.driverprofiles.profiles.UploadServer;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;

/**
 * "Upload from phone" (spec 6): starts the temporary upload server only while this dialog is open,
 * shows a QR code for its one-time address, and shuts it down after the upload, after 5 minutes,
 * or when the dialog closes.
 */
final class PhotoUpload {
    private final Activity act;
    private final Profile profile;
    private final Runnable onDone;
    private final Handler h = new Handler(Looper.getMainLooper());
    private UploadServer server;
    private AlertDialog dialog;
    private TextView clock;
    private long deadline;
    private boolean finished;

    private PhotoUpload(Activity a, Profile p, Runnable onDone) {
        act = a;
        profile = p;
        this.onDone = onDone;
    }

    static void start(Activity a, Profile p, Runnable onDone) {
        new PhotoUpload(a, p, onDone).begin();
    }

    /** Every private IPv4 address the car has, as {interface name, address}, in the order localAddress prefers them. */
    static java.util.List<String[]> candidates() {
        java.util.List<String[]> first = new java.util.ArrayList<>(), rest = new java.util.ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String n = ni.getName();
                    ((n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("eth")) ? first : rest).add(new String[]{n, a.getHostAddress()});
                }
            }
        } catch (java.net.SocketException e) {
            // none found
        }
        first.addAll(rest);
        return first;
    }

    /** The car's address on the local network (Wi-Fi or hotspot), or null when it has none. */
    static String localAddress() {
        try {
            String fallback = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String n = ni.getName();
                    if (n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("eth")) return a.getHostAddress();
                    if (fallback == null) fallback = a.getHostAddress();
                }
            }
            return fallback;
        } catch (java.net.SocketException e) {
            return null;
        }
    }

    /** The phone page in the car's language and the driver's accent colour (the same Palette the screens use). */
    private UploadServer.Look look() {
        UploadServer.Look l = new UploadServer.Look();
        com.chrisfriday.driverprofiles.profiles.Palette.Accent dark = com.chrisfriday.driverprofiles.profiles.Palette.from(profile.color, true);
        com.chrisfriday.driverprofiles.profiles.Palette.Accent light = com.chrisfriday.driverprofiles.profiles.Palette.from(profile.color, false);
        l.accent = UploadServer.Look.hex(dark.fill);
        l.accentTextDark = UploadServer.Look.hex(dark.text);
        l.accentTextLight = UploadServer.Look.hex(light.text);
        l.lang = com.chrisfriday.driverprofiles.profiles.Lang.code();
        for (String k : new java.util.ArrayList<>(l.text.keySet())) l.text.put(k, Lang.t("photo.page." + k));
        return l;
    }

    private void begin() {
        java.util.List<String[]> found = candidates();
        StringBuilder seen = new StringBuilder();
        for (String[] c : found) seen.append(seen.length() == 0 ? "" : ", ").append(c[0]).append(' ').append(c[1]);
        CarPlayLog.write(act, "photo upload addresses: " + (found.isEmpty() ? "none" : seen));
        final String host = found.isEmpty() ? null : found.get(0)[1];
        if (host == null) {
            Toast.makeText(act, Lang.t("network.none"), Toast.LENGTH_LONG).show();
            return;
        }
        UploadServer.Receiver receiver = new UploadServer.Receiver() {
            @Override public String onPhoto(byte[] data) { return onPhoto(data, null); }
            @Override public String onPhoto(byte[] data, float[] crop) {
                try {
                    Profile fresh = Cars.store(act).get(profile.id);
                    if (fresh == null) return Lang.t("photo.upload.gone");
                    fresh.photo = Photos.save(act, fresh, data, crop);   // keeps the original, so the photo can be moved again on the car
                    if (Cars.store(act).change(fresh.id, x -> x.takePhotoOf(fresh)) == null) { Photos.delete(act, fresh); return Lang.t("photo.upload.gone"); }
                    return null;
                } catch (IOException e) {
                    return Lang.sentence(e.getMessage());
                }
            }
        };
        server = new UploadServer(Lang.t("photo.upload.title", profile.name), look(), receiver, reason -> h.post(() -> stopped(reason)), UploadServer.DEFAULT_MAX_BYTES, UploadServer.DEFAULT_TIMEOUT_MS);
        try {
            server.start();
        } catch (IOException e) {
            Toast.makeText(act, Lang.t("photo.upload.startfail", Lang.detail(e.getMessage())), Toast.LENGTH_LONG).show();
            return;
        }
        String url = server.url(host);
        deadline = System.currentTimeMillis() + UploadServer.DEFAULT_TIMEOUT_MS;

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Kit.dp(act, 28), Kit.dp(act, 8), Kit.dp(act, 28), Kit.dp(act, 8));
        col.addView(new QrView(act, QrCode.encodeText(url)), new LinearLayout.LayoutParams(Kit.dp(act, 250), Kit.dp(act, 250)));
        TextView steps = Kit.text(act, Lang.t("photo.upload.steps"), 18, Colors.SUB, false);
        steps.setGravity(Gravity.CENTER);
        steps.setPadding(0, Kit.dp(act, 16), 0, Kit.dp(act, 6));
        col.addView(steps, new LinearLayout.LayoutParams(Kit.dp(act, 420), -2));
        TextView u = Kit.text(act, url, 14, Colors.DIM, false);
        u.setGravity(Gravity.CENTER);
        col.addView(u, new LinearLayout.LayoutParams(Kit.dp(act, 420), -2));
        java.util.List<String> others = new java.util.ArrayList<>();
        for (String[] c : found) if (!c[1].equals(host) && !others.contains(server.url(c[1]))) others.add(server.url(c[1]));
        if (!others.isEmpty()) {
            TextView o = Kit.text(act, Lang.t("photo.upload.other", android.text.TextUtils.join("  ", others)), 14, Colors.DIM, false);
            o.setGravity(Gravity.CENTER);
            o.setPadding(0, Kit.dp(act, 6), 0, 0);
            col.addView(o, new LinearLayout.LayoutParams(Kit.dp(act, 420), -2));
        }
        clock = Kit.text(act, "", 16, Colors.SUB, false);
        clock.setPadding(0, Kit.dp(act, 8), 0, Kit.dp(act, 8));
        clock.setIncludeFontPadding(true);
        clock.setGravity(Gravity.CENTER);
        col.addView(clock, new LinearLayout.LayoutParams(-1, -2));

        dialog = new AlertDialog.Builder(act, R.style.AppDialog)
                .setTitle(Lang.t("photo.upload.dialog", profile.name)).setView(scroll(col))
                .setNegativeButton(Lang.t("common.cancel"), (d, w) -> close())
                .setOnCancelListener(d -> close()).create();
        dialog.show();
        Kit.styleDialog(act, dialog);   // straight away, so the entrance never shows the stock buttons
        tick();
    }

    /** If the screen is short, the dialog scrolls rather than squeezing its last line. */
    private android.widget.ScrollView scroll(View content) {
        android.widget.ScrollView sv = new android.widget.ScrollView(act);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        return sv;
    }

    private void tick() {
        if (finished) return;
        long left = Math.max(0, deadline - System.currentTimeMillis()) / 1000;
        clock.setText(Lang.t("photo.upload.closes", String.format(java.util.Locale.ROOT, "%d:%02d", left / 60, left % 60)));
        h.postDelayed(this::tick, 1000);
    }

    private void close() {
        finished = true;
        h.removeCallbacksAndMessages(null);
        if (server != null) server.stop();
    }

    private void stopped(String reason) {
        if (finished && !"uploaded".equals(reason)) return;
        finished = true;
        h.removeCallbacksAndMessages(null);
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        if ("uploaded".equals(reason)) {
            Toast.makeText(act, Lang.t("photo.upload.added", profile.name), Toast.LENGTH_SHORT).show();
            onDone.run();
        } else if ("timeout".equals(reason)) {
            Toast.makeText(act, Lang.t("photo.upload.timeout"), Toast.LENGTH_LONG).show();
        }
    }

    /** Black modules on white with a quiet zone: the form phone cameras read most reliably. */
    static final class QrView extends View {
        private final QrCode qr;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        QrView(Context c, QrCode qr) { this(c, qr, Lang.t("photo.upload.qr")); }

        QrView(Context c, QrCode qr, String description) {
            super(c);
            this.qr = qr;
            setContentDescription(description);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth();
            p.setColor(0xFFFFFFFF);
            cv.drawRoundRect(0, 0, w, w, Kit.dp(getContext(), 16), Kit.dp(getContext(), 16), p);
            int quiet = 3, n = qr.size + 2 * quiet;
            float cell = w / n;
            p.setColor(0xFF000000);
            p.setAntiAlias(false);
            for (int y = 0; y < qr.size; y++) for (int x = 0; x < qr.size; x++) {
                if (qr.get(x, y)) {
                    r.set((x + quiet) * cell, (y + quiet) * cell, (x + quiet + 1) * cell + 0.5f, (y + quiet + 1) * cell + 0.5f);
                    cv.drawRect(r, p);
                }
            }
            p.setAntiAlias(true);
        }
    }
}
