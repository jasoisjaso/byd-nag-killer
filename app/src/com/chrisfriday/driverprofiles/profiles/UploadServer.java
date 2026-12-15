package com.chrisfriday.driverprofiles.profiles;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Temporary web server for getting one photo from a phone onto the head unit (spec 6, option 1).
 * Off until {@link #start()}; serves a small upload page at a random one-time address; takes one
 * photo as the raw request body; stops itself after a good upload, after the timeout, or on
 * {@link #stop()}. A wrong token gets a plain 404 and nothing else is ever served.
 * Pure Java (sockets only) so the Mac tests run it.
 */
public final class UploadServer {
    public static final long DEFAULT_TIMEOUT_MS = 5 * 60 * 1000L;
    public static final int DEFAULT_MAX_BYTES = 15 * 1024 * 1024;

    /** Checks and stores a photo. Return null when accepted, or a short message for the phone. */
    public interface Receiver {
        String onPhoto(byte[] data);
        /**
         * The photo with the framing the phone chose: {cx, cy, zoom} as in {@link CropMath} (the phone sends the original, so it can be framed again later), or null when the
         * phone sent none (an old page, or a photo its browser could not draw): then the centre is used. The default ignores the framing.
         */
        default String onPhoto(byte[] data, float[] crop) { return onPhoto(data); }
    }

    /** Why the server stopped: "uploaded", "timeout" or "cancelled". */
    public interface StopListener { void onStopped(String reason); }

    /**
     * How the phone page looks and what it says: the driver's accent colour (the app's own Palette, one text colour for each of the phone's light and dark settings)
     * and the texts in the language the car uses. The defaults are English and the app's indigo.
     */
    public static final class Look {
        public String accent = "#5b6bf0", accentTextLight = "#3a46b8", accentTextDark = "#aab2ff", lang = "en";
        public final java.util.Map<String, String> text = new java.util.LinkedHashMap<>();
        public Look() {
            text.put("lead", "Choose a photo of the driver, then move and zoom it so the face is in the circle. It stays on the car.");
            text.put("choose", "Choose a photo");
            text.put("another", "Choose a different photo");
            text.put("hint", "Drag to move the photo. Pinch or use the slider to zoom.");
            text.put("zoom", "Zoom");
            text.put("canvas", "The photo as it will be cropped");
            text.put("upload", "Use this photo");
            text.put("uploading", "Uploading...");
            text.put("doneTitle", "Done");
            text.put("doneText", "The photo is on the car. You can close this page.");
            text.put("network", "Couldn't reach the car. Check the Wi-Fi.");
            text.put("nopreview", "This photo can't be previewed here. It will be sent as it is.");
        }
        /** #rrggbb for an 0xAARRGGBB colour. */
        public static String hex(int argb) { return String.format(Locale.ROOT, "#%06x", argb & 0xFFFFFF); }
    }

    private final String title;
    private final Look look;
    private final Receiver receiver;
    private final int maxBytes;
    private final long timeoutMs;
    private final StopListener stopListener;
    private final AtomicBoolean running = new AtomicBoolean();
    private ServerSocket server;
    private String token;
    private Thread acceptor, timer;

    /** @param title shown on the phone page, e.g. "Photo for Alex" */
    public UploadServer(String title, Receiver receiver, StopListener stopListener, int maxBytes, long timeoutMs) {
        this(title, new Look(), receiver, stopListener, maxBytes, timeoutMs);
    }

    public UploadServer(String title, Look look, Receiver receiver, StopListener stopListener, int maxBytes, long timeoutMs) {
        this.title = title;
        this.look = look == null ? new Look() : look;
        this.receiver = receiver;
        this.stopListener = stopListener;
        this.maxBytes = maxBytes;
        this.timeoutMs = timeoutMs;
    }

    public synchronized void start() throws IOException {
        if (running.get()) throw new IllegalStateException("already running");
        byte[] r = new byte[10];
        new SecureRandom().nextBytes(r);
        StringBuilder sb = new StringBuilder();
        for (byte b : r) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        token = sb.toString();
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(0));
        running.set(true);
        acceptor = new Thread(this::acceptLoop, "photo-upload");
        acceptor.setDaemon(true);
        acceptor.start();
        timer = new Thread(() -> {
            try { Thread.sleep(timeoutMs); } catch (InterruptedException e) { return; }
            stopWith("timeout");
        }, "photo-upload-timeout");
        timer.setDaemon(true);
        timer.start();
    }

    public int port() { return server.getLocalPort(); }

    public String token() { return token; }

    public boolean isRunning() { return running.get(); }

    /** Address to show the phone, e.g. http://192.168.1.50:41234/ab12... */
    public String url(String host) { return "http://" + host + ":" + port() + "/" + token; }

    public void stop() { stopWith("cancelled"); }

    private void stopWith(String reason) {
        if (!running.compareAndSet(true, false)) return;
        try { server.close(); } catch (IOException ignored) { }
        if (timer != null) timer.interrupt();
        if (stopListener != null) stopListener.onStopped(reason);
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                final Socket s = server.accept();
                Thread t = new Thread(() -> handle(s), "photo-upload-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                return;   // closed
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(15_000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] req = lines[0].split(" ");
            if (req.length < 2) { reply(out, 400, "text/plain", "Bad request"); return; }
            String method = req[0], path = req[1];
            int q = path.indexOf('?');
            String query = q >= 0 ? path.substring(q + 1) : "";
            if (q >= 0) path = path.substring(0, q);
            String base = "/" + token;
            if (method.equals("GET") && (path.equals(base) || path.equals(base + "/"))) {
                reply(out, 200, "text/html; charset=utf-8", page());
            } else if (method.equals("POST") && path.equals(base + "/up")) {
                long len = -1;
                try {
                    for (String l : lines) if (l.toLowerCase(Locale.ROOT).startsWith("content-length:")) len = Long.parseLong(l.substring(15).trim());
                } catch (NumberFormatException e) { reply(out, 400, "text/plain", "Bad request"); return; }
                if (len <= 0) { reply(out, 411, "text/plain", "Choose a photo first"); return; }
                if (len > maxBytes) { reply(out, 413, "text/plain", "That photo is too large (limit " + (maxBytes / 1024 / 1024) + " MB)"); return; }
                ByteArrayOutputStream body = new ByteArrayOutputStream((int) len);
                byte[] buf = new byte[16384];
                long left = len;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) break;
                    body.write(buf, 0, n);
                    left -= n;
                }
                if (left > 0) { reply(out, 400, "text/plain", "The upload was cut off. Try again"); return; }
                float[] crop = cropOf(query);
                String err = running.get() ? receiver.onPhoto(body.toByteArray(), crop) : "This link has expired";
                if (err == null) {
                    reply(out, 200, "text/plain", "ok");
                    stopWith("uploaded");
                } else {
                    reply(out, 422, "text/plain", err);   // the link stays valid so they can try another photo
                }
            } else {
                reply(out, 404, "text/plain", "Not found");
            }
        } catch (SocketTimeoutException e) {
            // slow or stalled client: drop it
        } catch (IOException | RuntimeException e) {
            // malformed request: drop it
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    /** {cx, cy, zoom} from ?cx=0.5&cy=0.4&z=1.8, or null unless all three are there and numbers. The values are clamped by CropMath where they are used. */
    static float[] cropOf(String query) {
        if (query == null || query.isEmpty()) return null;
        Float cx = null, cy = null, z = null;
        for (String kv : query.split("&")) {
            int e = kv.indexOf('=');
            if (e < 0) continue;
            try {
                float v = Float.parseFloat(kv.substring(e + 1));
                if (Float.isNaN(v) || Float.isInfinite(v)) continue;
                String k = kv.substring(0, e);
                if (k.equals("cx")) cx = v; else if (k.equals("cy")) cy = v; else if (k.equals("z")) z = v;
            } catch (NumberFormatException ignored) { }
        }
        return cx == null || cy == null || z == null ? null : new float[]{CropMath.unit(cx), CropMath.unit(cy), CropMath.zoom(z)};
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int matched = 0, c;   // matched = how much of \r\n\r\n we have just seen
        while ((c = in.read()) >= 0) {
            b.write(c);
            if (b.size() > 16384) return null;
            if (c == (matched % 2 == 0 ? '\r' : '\n')) matched++; else matched = c == '\r' ? 1 : 0;
            if (matched == 4) break;
        }
        if (matched != 4) return null;
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void reply(OutputStream out, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String status = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 413 ? "Payload Too Large"
                : code == 422 ? "Unprocessable Entity" : code == 411 ? "Length Required" : "Bad Request";
        String h = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.ISO_8859_1));
        out.write(b);
        out.flush();
    }

    private static String esc(String t) { return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }

    /** A string as a JavaScript literal that cannot end the script block or the attribute it sits in. */
    private static String js(String t) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '<') b.append("\\u003c");
            else if (c == '>') b.append("\\u003e");
            else if (c == '&') b.append("\\u0026");
            else if (c == '\u2028' || c == '\u2029' || c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** The phone's page: choose a photo, frame it in a circle, send the framed square. */
    String page() {
        StringBuilder texts = new StringBuilder("{");
        for (java.util.Map.Entry<String, String> e : look.text.entrySet()) {
            if (texts.length() > 1) texts.append(',');
            texts.append(js(e.getKey())).append(':').append(js(e.getValue()));
        }
        texts.append('}');
        java.util.Map<String, String> v = new java.util.HashMap<>();
        v.put("TITLE", esc(title)); v.put("LANG", esc(look.lang)); v.put("ACCENT", esc(look.accent));
        v.put("ACCENT_TEXT_LIGHT", esc(look.accentTextLight)); v.put("ACCENT_TEXT_DARK", esc(look.accentTextDark)); v.put("TEXTS_JSON", texts.toString());
        // one pass over the template, so a driver's name that looks like a placeholder is never expanded
        StringBuilder out = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{\\{([A-Z_]+)\\}\\}").matcher(UploadPageHtml.TEMPLATE);
        int at = 0;
        while (m.find()) {
            out.append(UploadPageHtml.TEMPLATE, at, m.start());
            String r = v.get(m.group(1));
            out.append(r == null ? m.group() : r);
            at = m.end();
        }
        return out.append(UploadPageHtml.TEMPLATE, at, UploadPageHtml.TEMPLATE.length()).toString();
    }
}
