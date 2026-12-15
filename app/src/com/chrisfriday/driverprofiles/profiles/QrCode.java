package com.chrisfriday.driverprofiles.profiles;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal QR code encoder: byte mode, error correction level M, versions 1 to 10 (up to 213 bytes),
 * all eight masks tried with the standard penalty rules. Enough for a short local URL; no library
 * needed on the head unit. Pure Java so the Mac tests can render and check it.
 */
public final class QrCode {
    // index = version (1..10), error correction level M
    private static final int[] ECC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    private static final int[][] ALIGN = {{}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}};
    private static final int MAX_VERSION = 10;

    public final int size;
    private final int version;
    private final boolean[][] dark;       // [y][x]
    private final boolean[][] function;

    /** @throws IllegalArgumentException if the text doesn't fit */
    public static QrCode encodeText(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        for (int ver = 1; ver <= MAX_VERSION; ver++) {
            int cap = dataCodewords(ver) * 8;
            int need = 4 + (ver <= 9 ? 8 : 16) + data.length * 8;
            if (need <= cap) return new QrCode(ver, data);
        }
        throw new IllegalArgumentException("text too long for a QR code here (" + data.length + " bytes)");
    }

    public boolean get(int x, int y) { return x >= 0 && y >= 0 && x < size && y < size && dark[y][x]; }

    private QrCode(int ver, byte[] text) {
        version = ver;
        size = ver * 4 + 17;
        dark = new boolean[size][size];
        function = new boolean[size][size];
        byte[] all = interleave(dataBytes(ver, text), ver);
        drawFunctionPatterns();
        drawCodewords(all);
        int best = 0;
        long bestPenalty = Long.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            applyMask(m);
            drawFormatBits(m);
            long p = penalty();
            if (p < bestPenalty) { best = m; bestPenalty = p; }
            applyMask(m);   // undo
        }
        applyMask(best);
        drawFormatBits(best);
    }

    // ---- data ---------------------------------------------------------------------------------

    private static int rawModules(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int n = ver / 7 + 2;
            r -= (25 * n - 10) * n - 55;
            if (ver >= 7) r -= 36;
        }
        return r;
    }

    private static int dataCodewords(int ver) { return rawModules(ver) / 8 - ECC_PER_BLOCK[ver] * BLOCKS[ver]; }

    private static byte[] dataBytes(int ver, byte[] text) {
        List<Boolean> bits = new ArrayList<>();
        append(bits, 0x4, 4);                                   // byte mode
        append(bits, text.length, ver <= 9 ? 8 : 16);
        for (byte b : text) append(bits, b & 0xFF, 8);
        int cap = dataCodewords(ver) * 8;
        append(bits, 0, Math.min(4, cap - bits.size()));        // terminator
        while (bits.size() % 8 != 0) bits.add(false);
        byte[] out = new byte[dataCodewords(ver)];
        for (int i = 0; i < bits.size(); i++) if (bits.get(i)) out[i >>> 3] |= 1 << (7 - (i & 7));
        for (int i = bits.size() / 8, pad = 0xEC; i < out.length; i++, pad ^= 0xEC ^ 0x11) out[i] = (byte) pad;
        return out;
    }

    private static void append(List<Boolean> bits, int val, int len) {
        for (int i = len - 1; i >= 0; i--) bits.add(((val >>> i) & 1) != 0);
    }

    private static byte[] interleave(byte[] data, int ver) {
        int blocks = BLOCKS[ver], ecc = ECC_PER_BLOCK[ver];
        int raw = rawModules(ver) / 8;
        int numShort = blocks - raw % blocks, shortLen = raw / blocks;
        byte[] div = rsDivisor(ecc);
        byte[][] dat = new byte[blocks][], er = new byte[blocks][];
        int pos = 0;
        for (int k = 0; k < blocks; k++) {
            int len = shortLen - ecc + (k < numShort ? 0 : 1);
            dat[k] = new byte[len];
            System.arraycopy(data, pos, dat[k], 0, len);
            pos += len;
            er[k] = rsRemainder(dat[k], div);
        }
        byte[] out = new byte[raw];
        int o = 0;
        for (int i = 0; i <= shortLen - ecc; i++) for (int k = 0; k < blocks; k++) if (i < dat[k].length) out[o++] = dat[k][i];
        for (int i = 0; i < ecc; i++) for (int k = 0; k < blocks; k++) out[o++] = er[k][i];
        return out;
    }

    // Reed-Solomon over GF(256), polynomial 0x11D
    private static byte[] rsDivisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = mul(root, 2);
        }
        return r;
    }

    private static byte[] rsRemainder(byte[] data, byte[] div) {
        byte[] r = new byte[div.length];
        for (byte b : data) {
            int factor = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= mul(div[i] & 0xFF, factor);
        }
        return r;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    // ---- the matrix ---------------------------------------------------------------------------

    private void set(int x, int y, boolean v) { dark[y][x] = v; function[y][x] = true; }

    private void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3); finder(size - 4, 3); finder(3, size - 4);
        int[] al = ALIGN[version];
        for (int i = 0; i < al.length; i++) for (int j = 0; j < al.length; j++) {
            if ((i == 0 && j == 0) || (i == 0 && j == al.length - 1) || (i == al.length - 1 && j == 0)) continue;
            for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++)
                set(al[j] + dx, al[i] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
        drawFormatBits(0);   // reserve the area
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            long bits = ((long) version << 12) | rem;
            for (int i = 0; i < 18; i++) {
                boolean b = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, c = i / 3;
                set(a, c, b);
                set(c, a, b);
            }
        }
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
            int d = Math.max(Math.abs(dx), Math.abs(dy)), x = cx + dx, y = cy + dy;
            if (x >= 0 && x < size && y >= 0 && y < size) set(x, y, d != 2 && d != 4);
        }
    }

    private void drawFormatBits(int mask) {
        int data = (0 /* level M */ << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int y = up ? size - 1 - vert : vert;
                    if (!function[y][x] && i < data.length * 8) {
                        dark[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
            }
        }
    }

    private void applyMask(int m) {
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            boolean inv;
            switch (m) {
                case 0: inv = (x + y) % 2 == 0; break;
                case 1: inv = y % 2 == 0; break;
                case 2: inv = x % 3 == 0; break;
                case 3: inv = (x + y) % 3 == 0; break;
                case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0;
            }
            if (!function[y][x] && inv) dark[y][x] = !dark[y][x];
        }
    }

    private long penalty() {
        long p = 0;
        for (int pass = 0; pass < 2; pass++) {       // rows, then columns
            for (int a = 0; a < size; a++) {
                int run = 1;
                StringBuilder sb = new StringBuilder();
                for (int b = 0; b < size; b++) {
                    boolean v = pass == 0 ? dark[a][b] : dark[b][a];
                    sb.append(v ? '1' : '0');
                    if (b > 0) {
                        boolean prev = pass == 0 ? dark[a][b - 1] : dark[b - 1][a];
                        if (v == prev) { run++; if (run == 5) p += 3; else if (run > 5) p++; } else run = 1;
                    }
                }
                String s = sb.toString();
                for (int i = s.indexOf("1011101"); i >= 0; i = s.indexOf("1011101", i + 1)) {
                    boolean lightBefore = i >= 4 && s.substring(i - 4, i).equals("0000");
                    boolean lightAfter = i + 11 <= s.length() && s.substring(i + 7, i + 11).equals("0000");
                    if (lightBefore) p += 40;
                    if (lightAfter) p += 40;
                }
            }
        }
        for (int y = 0; y < size - 1; y++) for (int x = 0; x < size - 1; x++) {
            boolean v = dark[y][x];
            if (v == dark[y][x + 1] && v == dark[y + 1][x] && v == dark[y + 1][x + 1]) p += 3;
        }
        int d = 0;
        for (boolean[] row : dark) for (boolean v : row) if (v) d++;
        int total = size * size;
        int k = (Math.abs(d * 20 - total * 10) + total - 1) / total - 1;
        return p + Math.max(0, k) * 10L;
    }
}
