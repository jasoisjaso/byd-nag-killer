package com.chrisfriday.driverprofiles.profiles;

import java.awt.image.BufferedImage;
import java.io.File;

/** Test tool: renders a QR code to a PNG so a real decoder can check it. Usage: QrPng "text" out.png */
public class QrPng {
    public static void main(String[] a) throws Exception {
        QrCode q = QrCode.encodeText(a[0]);
        int scale = 10, quiet = 4, n = (q.size + 2 * quiet) * scale;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            int mx = x / scale - quiet, my = y / scale - quiet;
            img.setRGB(x, y, q.get(mx, my) ? 0x000000 : 0xFFFFFF);
        }
        javax.imageio.ImageIO.write(img, "png", new File(a[1]));
        System.out.println(a[1] + " version size " + q.size);
    }
}
