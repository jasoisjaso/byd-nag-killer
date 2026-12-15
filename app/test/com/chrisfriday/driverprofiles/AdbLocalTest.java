package com.chrisfriday.driverprofiles;

import java.io.DataInputStream;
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
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;

/** Mac-side tests for AdbLocal. Run by test/run.sh (plain JVM, no Android). */
public class AdbLocalTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] a) throws Exception {
        // 1. public-key encoding == real adb's ~/.android/adbkey.pub
        String home = System.getProperty("user.home");
        String pem = new String(Files.readAllBytes(Paths.get(home, ".android", "adbkey")), StandardCharsets.US_ASCII);
        String b64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        RSAPrivateCrtKey priv = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(b64)));
        RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(priv.getModulus(), priv.getPublicExponent()));
        String real = new String(Files.readAllBytes(Paths.get(home, ".android", "adbkey.pub")),
                StandardCharsets.US_ASCII).trim().split(" ")[0];
        check(AdbLocal.Key.encodePublic(pub).equals(real), "encodePublic matches real adbkey.pub");

        // 2. signature == standard PKCS#1 v1.5 over SHA-1 DigestInfo(token)
        AdbLocal.Key key = new AdbLocal.Key(new KeyPair(pub, priv));
        byte[] token = new byte[20];
        new SecureRandom().nextBytes(token);
        byte[] mine = key.sign(token);
        byte[] di = PretendCar.concat(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a,
                0x05, 0x00, 0x04, 0x14}, token);
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(priv);
        s.update(di);
        check(Arrays.equals(mine, s.sign()), "sign() == NONEwithRSA(DigestInfo||token)");

        // 3. key save/load round trip
        AdbLocal.Key gen = AdbLocal.Key.generate();
        AdbLocal.Key back = AdbLocal.Key.load(gen.privateBytes(), gen.publicBytes());
        check(back.publicKeyString("x").equals(gen.publicKeyString("x")), "generate/save/load round trip");

        // 4. handshake + shell against a mock adbd: unknown key first (pubkey prompt), then known key
        PretendCar d = new PretendCar();
        d.start();
        final boolean[] prompted = {false};
        // 4a. automatic mode (offerKey=false) must NOT send the public key -> no dialog on the car
        try (AdbLocal c = AdbLocal.connect("127.0.0.1", d.port, gen, "driverprofiles@test", 3000, false, 5000,
                new AdbLocal.AuthPrompt() {
                    public void onWaitingForUser() {
                        prompted[0] = true;
                    }
                })) {
            check(false, "unknown key without offerKey must fail");
        } catch (AdbLocal.KeyNotTrustedException e) {
            check(!prompted[0] && d.known == null, "unknown key, offerKey=false -> KeyNotTrusted, no pubkey sent");
        }
        try (AdbLocal c = AdbLocal.connect("127.0.0.1", d.port, gen, "driverprofiles@test", 3000, true, 5000,
                new AdbLocal.AuthPrompt() {
                    public void onWaitingForUser() {
                        prompted[0] = true;
                    }
                })) {
            check(prompted[0], "unknown key -> RSAPUBLICKEY sent, user prompt callback fired");
            String out = c.shell("echo hello");
            check(out.equals("ran: echo hello\n"), "shell() returns command output (" + out.trim() + ")");
            String out2 = c.shell("second");
            check(out2.equals("ran: second\n"), "second shell() on same connection");
        }
        prompted[0] = false;
        try (AdbLocal c = AdbLocal.connect("127.0.0.1", d.port, gen, "driverprofiles@test", 3000, false, 5000,
                new AdbLocal.AuthPrompt() {
                    public void onWaitingForUser() {
                        prompted[0] = true;
                    }
                })) {
            check(!prompted[0], "known key, offerKey=false -> mock adbd RSA-verified our signature, no prompt");
            check(c.shell("x").equals("ran: x\n"), "shell() after signature auth");
        }

        // 5. connection refused (Wireless ADB off) surfaces as ConnectException, socket closed
        try (ServerSocket closed = new ServerSocket(0)) {
            int deadPort = closed.getLocalPort();
            closed.close();
            try {
                AdbLocal.connect("127.0.0.1", deadPort, gen, "driverprofiles@test", 1000, false, 1000, null);
                check(false, "connect to closed port must fail");
            } catch (java.net.ConnectException e) {
                check(true, "ADB off -> ConnectException");
            }
        }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

}
