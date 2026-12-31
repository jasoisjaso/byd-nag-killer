package au.jaso.naglab;

import java.io.DataInputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Bench check (nkcam/test/run.sh): the app's own hello and its picture ages against the camera
 * tool. System.nanoTime is the clock the tool stamps with here, as SystemClock.uptimeMillis is
 * on the car.
 *
 * Bench <port> <ask> <answer> <camera>; exit 0 = the tool was taken and its pictures read as new.
 * Bench start <tool> <log> <port> <ask> <answer> <camera>: starts the tool first, with the app's
 * own start command, and like the app connects only if that says the tool is up (and then once:
 * the tool must be listening already).
 */
public class Bench {
    public static void main(String[] a) throws Exception {
        int tries = 50;
        if (a[0].equals("start")) {
            String name = new java.io.File(a[1]).getName();
            String cmd = SideCamPlan.startCommand(a[1], name, Integer.parseInt(a[3]), 576, 390, a[4] + ":" + a[5], "49,4,74,27", a[2]);
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            p.waitFor();
            if (!SideCamPlan.started(out)) {
                System.out.println("Bench: the camera tool didn't start");
                System.exit(2);
            }
            a = java.util.Arrays.copyOfRange(a, 3, a.length);
            tries = 1;
        }
        Socket s = null;
        for (int i = 0; s == null && i < tries; i++) {
            try {
                s = new Socket();
                s.connect(new InetSocketAddress("127.0.0.1", Integer.parseInt(a[0])), 500);
            } catch (java.io.IOException e) {
                s = null;
                Thread.sleep(50);
            }
        }
        if (s == null) throw new IllegalStateException("no server");
        s.setSoTimeout(3000);
        DataInputStream in = new DataInputStream(s.getInputStream());
        try {
            SideCamPlan.greet(in, s.getOutputStream(), a[1], a[2]);
        } catch (java.io.IOException e) {
            System.out.println("Bench: refused, " + e.getMessage());
            s.close();
            System.exit(1);
        }
        s.getOutputStream().write(Integer.parseInt(a[3]));
        byte[] head = new byte[24];
        long worst = 0;
        for (int i = 0; i < 10; i++) {
            in.readFully(head);
            ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            int magic = h.getInt(), cam = h.getInt(), w = h.getInt(), ht = h.getInt(), seq = h.getInt(), took = h.getInt();
            if (magic != 0x4E4B4346) throw new IllegalStateException("not a picture");
            in.readFully(new byte[w * ht * 2]);
            long now = System.nanoTime() / 1_000_000, at = SideCamPlan.takenAt(now, now, took);
            if (!SideCamPlan.fresh(at, now)) {
                throw new IllegalStateException("picture " + seq + " of camera " + cam + " reads as " + (now - at) + " ms old");
            }
            worst = Math.max(worst, now - at);
        }
        s.close();
        System.out.println("Bench: taken by the app's hello, 10 pictures, oldest " + worst + " ms");
    }
}
