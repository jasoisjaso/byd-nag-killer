package au.jaso.naglab;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Backup by code (#106): the backup file, locked on the car with a key made from a code the
 * owner is shown, so the collector only ever holds something it can't read.
 *
 * The code is 16 letters from the collector's alphabet (no 0/O, 1/I/L: it is read off a screen
 * and typed), about 79 bits. Both the id the collector files it under and the key come from
 * the code through SHA-256 with different labels, so the id gives nothing about the key, and
 * without the code there is nothing to try but the whole space. Locked = gzip, then AES-256-GCM
 * with a fresh 12-byte nonce and the id as associated data (a blob moved to another id fails).
 *
 *   blob = "NKB1" + nonce(12) + ciphertext-with-tag
 *
 * Pure Java (Java 8 API), so it is tested off the car. BackupOnline does the sending.
 */
final class BackupCode {
    private BackupCode() {
    }

    static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    static final int LEN = 16;
    private static final byte[] MAGIC = {'N', 'K', 'B', '1'};
    private static final int NONCE = 12, TAG_BITS = 128;
    /** A real backup is well under a megabyte; refuse to unpack anything that grows past this. */
    static final int MAX_PLAIN = 32 * 1024 * 1024;

    static String newCode(Random r) {
        StringBuilder b = new StringBuilder(LEN);
        for (int i = 0; i < LEN; i++) b.append(LETTERS.charAt(r.nextInt(LETTERS.length())));
        return b.toString();
    }

    static String newCode() {
        return newCode(new SecureRandom());
    }

    /** The code as typed (any case, spaces or dashes anywhere) or null if it can't be one.
     *  0 and 1 are read as O and I would be, which aren't in the alphabet either: refused. */
    static String clean(String typed) {
        if (typed == null) return null;
        StringBuilder b = new StringBuilder();
        for (char ch : typed.toUpperCase(Locale.ROOT).toCharArray()) {
            if (ch == ' ' || ch == '-' || ch == '\u2013' || ch == '\t') continue;
            if (LETTERS.indexOf(ch) < 0) return null;
            b.append(ch);
        }
        return b.length() == LEN ? b.toString() : null;
    }

    /** XXXX-XXXX-XXXX-XXXX, for the screen. */
    static String shown(String code) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            if (i > 0 && i % 4 == 0) b.append('-');
            b.append(code.charAt(i));
        }
        return b.toString();
    }

    /** What the collector files it under: 32 hex characters. */
    static String id(String code) {
        byte[] h = sha("nag-killer backup id:" + code);
        StringBuilder b = new StringBuilder(32);
        for (int i = 0; i < 16; i++) b.append(String.format(Locale.ROOT, "%02x", h[i] & 0xff));
        return b.toString();
    }

    static byte[] lock(byte[] plain, String code, Random nonces) throws GeneralSecurityException, IOException {
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(z)) {
            g.write(plain);
        }
        byte[] nonce = new byte[NONCE];
        nonces.nextBytes(nonce);
        Cipher c = cipher(Cipher.ENCRYPT_MODE, code, nonce);
        byte[] ct = c.doFinal(z.toByteArray());
        byte[] out = new byte[MAGIC.length + NONCE + ct.length];
        System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
        System.arraycopy(nonce, 0, out, MAGIC.length, NONCE);
        System.arraycopy(ct, 0, out, MAGIC.length + NONCE, ct.length);
        return out;
    }

    static byte[] lock(byte[] plain, String code) throws GeneralSecurityException, IOException {
        return lock(plain, code, new SecureRandom());
    }

    /** The backup back, or an exception: GeneralSecurityException = wrong code or damaged. */
    static byte[] unlock(byte[] blob, String code) throws GeneralSecurityException, IOException {
        if (blob == null || blob.length < MAGIC.length + NONCE + TAG_BITS / 8
                || !Arrays.equals(Arrays.copyOf(blob, MAGIC.length), MAGIC)) {
            throw new GeneralSecurityException("not a Nag Killer backup");
        }
        byte[] nonce = Arrays.copyOfRange(blob, MAGIC.length, MAGIC.length + NONCE);
        Cipher c = cipher(Cipher.DECRYPT_MODE, code, nonce);
        byte[] z = c.doFinal(blob, MAGIC.length + NONCE, blob.length - MAGIC.length - NONCE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPInputStream g = new GZIPInputStream(new ByteArrayInputStream(z))) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = g.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_PLAIN) throw new IOException("backup too big");
            }
        }
        return out.toByteArray();
    }

    private static Cipher cipher(int mode, String code, byte[] nonce) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(sha("nag-killer backup key:" + code), "AES"), new GCMParameterSpec(TAG_BITS, nonce));
        c.updateAAD(id(code).getBytes(StandardCharsets.US_ASCII));
        return c;
    }

    private static byte[] sha(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The JSON the collector takes. id is hex and data base64, so neither needs escaping. */
    static String uploadJson(String code, byte[] blob) {
        return "{\"id\":\"" + id(code) + "\",\"data\":\"" + java.util.Base64.getEncoder().encodeToString(blob) + "\"}";
    }

    /** data from the collector's answer {"ok":true,"data":"...",...}, or null. */
    static byte[] dataFrom(String reply) {
        if (reply == null) return null;
        int at = reply.indexOf("\"data\":\"");
        if (at < 0) return null;
        int from = at + 8, to = reply.indexOf('"', from);
        if (to < 0) return null;
        try {
            return java.util.Base64.getDecoder().decode(reply.substring(from, to));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
