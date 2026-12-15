package com.chrisfriday.driverprofiles;

import java.io.DataInputStream;
import java.io.File;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import javax.crypto.Cipher;

/**
 * The car's adbd and shell, as far as the app needs them: the real handshake with a real signature check (like adbd's RSA_verify), and commands either
 * echoed back or, after {@link #real}, run in a real /bin/sh with /data/local/tmp moved to a folder of the test's and the car's tools stood in for.
 */
final class PretendCar extends Thread {
    final ServerSocket ss;
    final int port;
    volatile RSAPublicKey known;      // "Always allow" list
    /** The owner never taps Allow: an offered key is not answered. */
    volatile boolean ignoresOfferedKey;
    /** Where /data/local/tmp is, once the shell is real; null while commands are echoed. */
    volatile File tmp;
    private File bin;
    /** Every command received. */
    final List<String> commands = Collections.synchronizedList(new ArrayList<>());

    /** Run commands in a real shell from now on. pm writes what it was asked to pm.log and answers with the file pm.answer, or Success. */
    PretendCar real() throws Exception {
        File dir = Files.createTempDirectory("pretendcar").toFile();
        bin = new File(dir, "bin");
        bin.mkdirs();
        tool("sha256sum", "shasum -a 256 \"$@\"");   // the car has these two; not every Mac does
        tool("setsid", "exec \"$@\"");
        tool("pm", "echo \"$@\" >> '" + dir + "/pm.log'; if [ -f '" + dir + "/pm.answer' ]; then cat '" + dir + "/pm.answer'; else echo Success; fi");
        tmp = dir;
        return this;
    }

    void tool(String name, String script) throws Exception {
        File f = new File(bin, name);
        if (script == null) { f.delete(); return; }
        Files.write(f.toPath(), ("#!/bin/sh\n" + script + "\n").getBytes(StandardCharsets.UTF_8));
        f.setExecutable(true);
    }

    private byte[] answer(String cmd) throws Exception {
        commands.add(cmd);
        if (tmp == null) return ("ran: " + cmd + "\n").getBytes(StandardCharsets.UTF_8);
        ProcessBuilder pb = new ProcessBuilder("/bin/sh", "-c", cmd.replace("/data/local/tmp", tmp.getAbsolutePath())).redirectErrorStream(true);
        pb.environment().put("PATH", bin.getAbsolutePath() + ":/usr/bin:/bin:/usr/sbin:/sbin");
        Process p = pb.start();
        byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return out;
    }

    static byte[] concat(byte[] x, byte[] y) {
        byte[] r = Arrays.copyOf(x, x.length + y.length);
        System.arraycopy(y, 0, r, x.length, y.length);
        return r;
    }

    PretendCar() throws Exception {
        ss = new ServerSocket(0);
        port = ss.getLocalPort();
        setDaemon(true);
    }

    public void run() {
        try {
            while (true) {
                try (Socket s = ss.accept()) {
                    serve(s);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    void send(OutputStream o, int cmd, int a0, int a1, byte[] d) throws Exception {
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(d.length).putInt(0).putInt(~cmd);
        o.write(h.array());
        o.write(d);
        o.flush();
    }

    int[] hdr = new int[6];

    byte[] read(DataInputStream in) throws Exception {
        byte[] hb = new byte[24];
        in.readFully(hb);
        ByteBuffer h = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 6; i++) hdr[i] = h.getInt();
        if (hdr[5] != ~hdr[0]) throw new Exception("bad magic");
        byte[] d = new byte[hdr[3]];
        in.readFully(d);
        if (AdbLocal.checksum(d) != hdr[4]) throw new Exception("bad checksum");
        return d;
    }

    boolean verify(RSAPublicKey k, byte[] token, byte[] sig) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.DECRYPT_MODE, k);
        byte[] dec = c.doFinal(sig);
        byte[] want = concat(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02,
                0x1a, 0x05, 0x00, 0x04, 0x14}, token);
        return Arrays.equals(dec, want);
    }

    static RSAPublicKey parse(String text) throws Exception {
        byte[] b = Base64.getDecoder().decode(text.trim().split(" ")[0]);
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        int words = bb.getInt();
        bb.getInt();
        byte[] be = new byte[words * 4];
        for (int i = 0; i < words; i++) {
            int w = bb.getInt();
            int p = (words - 1 - i) * 4;
            be[p] = (byte) (w >>> 24);
            be[p + 1] = (byte) (w >>> 16);
            be[p + 2] = (byte) (w >>> 8);
            be[p + 3] = (byte) w;
        }
        bb.position(8 + words * 8);
        int e = bb.getInt();
        return (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(new BigInteger(1, be), BigInteger.valueOf(e)));
    }

    void serve(Socket s) throws Exception {
        DataInputStream in = new DataInputStream(s.getInputStream());
        OutputStream o = s.getOutputStream();
        read(in);
        if (hdr[0] != AdbLocal.A_CNXN) throw new Exception("expected CNXN");
        byte[] token = new byte[20];
        new SecureRandom().nextBytes(token);
        send(o, AdbLocal.A_AUTH, 1, 0, token);
        while (true) {
            byte[] d = read(in);
            if (hdr[0] != AdbLocal.A_AUTH) throw new Exception("expected AUTH");
            if (hdr[1] == 2) {
                if (known != null && verify(known, token, d)) break;
                new SecureRandom().nextBytes(token);
                send(o, AdbLocal.A_AUTH, 1, 0, token);
            } else if (hdr[1] == 3) {
                if (ignoresOfferedKey) continue;
                known = parse(new String(d, 0, d.length - 1, StandardCharsets.UTF_8));  // "Always allow"
                break;
            }
        }
        send(o, AdbLocal.A_CNXN, 0x01000000, 4096, AdbLocal.cstr("device::ro.product.name=mock;"));
        int remoteSeq = 100;
        while (true) {
            byte[] d = read(in);
            if (hdr[0] == AdbLocal.A_OPEN) {
                int local = hdr[1], mine = remoteSeq++;
                String svc = new String(d, 0, d.length - 1, StandardCharsets.UTF_8);
                send(o, AdbLocal.A_OKAY, mine, local, new byte[0]);
                String cmd = svc.substring("shell:".length());
                byte[] payload = answer(cmd);
                // split in two WRTEs to exercise reassembly
                int h = payload.length / 2;
                send(o, AdbLocal.A_WRTE, mine, local, Arrays.copyOfRange(payload, 0, h));
                read(in);  // OKAY
                send(o, AdbLocal.A_WRTE, mine, local, Arrays.copyOfRange(payload, h, payload.length));
                read(in);  // OKAY
                send(o, AdbLocal.A_CLSE, mine, local, new byte[0]);
                read(in);  // CLSE
            }
        }
    }
}
