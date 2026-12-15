package com.chrisfriday.driverprofiles.profiles;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Mac-side tests for UploadServer's request handling with raw requests (ProfilesTest.uploadServer covers the happy path over HTTP):
 * a missing or bad length, an upload cut off, the framing forwarded to the receiver. Run by test/run.sh.
 */
public class UploadServerTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    /** Send these bytes, then (when {@code finish}) close our side; return the whole reply. */
    static String raw(int port, String head, byte[] body, boolean finish) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(5000);
            OutputStream out = s.getOutputStream();
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            if (body != null) out.write(body);
            out.flush();
            if (finish) s.shutdownOutput();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }

    static String post(String token, String query, String contentLength) {
        return "POST /" + token + "/up" + query + " HTTP/1.1\r\nHost: x\r\n" + (contentLength == null ? "" : "Content-Length: " + contentLength + "\r\n") + "\r\n";
    }

    public static void main(String[] args) throws Exception {
        final List<String> got = new ArrayList<>();
        final List<float[]> crops = new ArrayList<>();
        UploadServer srv = new UploadServer("t", new UploadServer.Receiver() {
            public String onPhoto(byte[] data) { return onPhoto(data, null); }
            @Override public String onPhoto(byte[] data, float[] crop) { got.add("len" + data.length); crops.add(crop); return got.size() == 1 ? "no thanks" : null; }
        }, r -> { }, 1000, 60_000);
        srv.start();
        int port = srv.port();
        String t = srv.token();

        String r = raw(port, post(t, "", null), null, true);
        check(r.startsWith("HTTP/1.1 411 ") && r.contains("Choose a photo first"), "no length: 411, asks for a photo first");
        r = raw(port, post(t, "", "0"), null, true);
        check(r.startsWith("HTTP/1.1 411 "), "zero length: 411");
        r = raw(port, post(t, "", "banana"), null, true);
        check(r.startsWith("HTTP/1.1 400 "), "a length that is not a number: 400, not a dropped connection");
        r = raw(port, post(t, "", "10"), new byte[4], true);
        check(r.startsWith("HTTP/1.1 400 ") && r.contains("cut off"), "cut off: 400 says so");
        check(got.isEmpty() && srv.isRunning(), "none of those reached the receiver, and the link is still valid");

        // the framing the phone chose reaches the receiver; the first photo is refused, so the link stays valid
        r = raw(port, post(t, "?cx=0.25&cy=0.75&z=2", "3"), new byte[3], false);
        check(r.startsWith("HTTP/1.1 422 ") && got.size() == 1 && crops.get(0) != null, "framing: a refused photo still shows the framing arrived");
        float[] c = crops.get(0);
        check(Math.abs(c[0] - 0.25f) < 1e-6 && Math.abs(c[1] - 0.75f) < 1e-6 && Math.abs(c[2] - 2f) < 1e-6, "framing: centre and zoom as the phone sent them");
        r = raw(port, post(t, "?cx=0.25", "3"), new byte[3], false);
        check(r.startsWith("HTTP/1.1 200 ") && crops.get(1) == null, "framing: an incomplete framing is ignored (the centre is used)");
        Thread.sleep(200);
        check(!srv.isRunning(), "an accepted photo stops the server");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
