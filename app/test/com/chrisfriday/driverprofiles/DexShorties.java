package com.chrisfriday.driverprofiles;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class DexShorties {
    private DexShorties() {}

    /** Method name to shorty for every method named on {@code descriptor} ("Lcom/ts/lib/caradapter/body/ICarBodyService;"). Empty when no dex names it. */
    static Map<String, String> read(File jar, String descriptor) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().startsWith("classes") || !e.getName().endsWith(".dex")) continue;
                ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20);
                try (InputStream in = z.getInputStream(e)) {
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                }
                add(ByteBuffer.wrap(o.toByteArray()).order(ByteOrder.LITTLE_ENDIAN), descriptor, out);
            }
        }
        return out;
    }

    private static void add(ByteBuffer d, String descriptor, Map<String, String> out) {
        int strings = d.getInt(0x3C), types = d.getInt(0x44), protos = d.getInt(0x4C), methods = d.getInt(0x5C);
        int count = d.getInt(0x58);
        for (int i = 0; i < count; i++) {
            int at = methods + 8 * i;   // method_id: u2 class, u2 proto, u4 name
            int type = d.getShort(at) & 0xffff, proto = d.getShort(at + 2) & 0xffff;
            if (!descriptor.equals(string(d, strings, d.getInt(types + 4 * type)))) continue;
            out.put(string(d, strings, d.getInt(at + 4)), string(d, strings, d.getInt(protos + 12 * proto)));   // proto_id starts with its shorty
        }
    }

    /** A string of the dex: a length (uleb128), then the bytes up to a zero. Only plain ASCII names are compared here. */
    private static String string(ByteBuffer d, int strings, int index) {
        int p = d.getInt(strings + 4 * index);
        while ((d.get(p++) & 0x80) != 0) { }
        int end = p;
        while (d.get(end) != 0) end++;
        byte[] b = new byte[end - p];
        for (int i = 0; i < b.length; i++) b[i] = d.get(p + i);
        return new String(b, StandardCharsets.UTF_8);
    }
}
