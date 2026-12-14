package au.jaso.naglab;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** The menu's car picture, repainted: run on the real res/drawable-nodpi/car.png. */
public final class CarPaintTest {
    private static int fails;

    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("res/drawable-nodpi/car.png"));
        int w = img.getWidth(), h = img.getHeight();
        int[] src = img.getRGB(0, 0, w, h, null, 0, w);

        // The constant still matches the photo (someone swaps car.png -> retune BODY_L)
        int[] ls = new int[256];
        int n = 0;
        for (int c : src) if ((c >>> 24) >= 8 && CarPaint.luma(c) >= 45) { ls[CarPaint.luma(c)]++; n++; }
        int seen = 0, median = 0;
        for (int i = 0; i < 256; i++) { seen += ls[i]; if (seen >= n / 2) { median = i; break; } }
        check(Math.abs(median - CarPaint.BODY_L) <= 3, "BODY_L " + CarPaint.BODY_L + " vs photo median " + median);

        // Photo = untouched
        int[] same = src.clone();
        CarPaint.recolour(same, 0);
        check(java.util.Arrays.equals(same, src), "photo pick changes nothing");

        for (int p : CarPaint.PAINTS) {
            if (p == 0) continue;
            int[] px = src.clone();
            CarPaint.recolour(px, p);
            long r = 0, g = 0, b = 0;
            int body = 0, darkMoved = 0, alphaMoved = 0;
            for (int i = 0; i < px.length; i++) {
                if ((px[i] >>> 24) != (src[i] >>> 24)) alphaMoved++;
                if ((src[i] >>> 24) < 8) continue;
                if (CarPaint.luma(src[i]) < 45) { if (px[i] != src[i]) darkMoved++; continue; }
                if (CarPaint.weight(src[i]) < 1f) continue;
                r += (px[i] >> 16) & 255; g += (px[i] >> 8) & 255; b += px[i] & 255;
                body++;
            }
            String hex = Integer.toHexString(p);
            check(alphaMoved == 0, hex + ": outline unchanged");
            check(darkMoved == 0, hex + ": tyres/grille/glass untouched (" + darkMoved + " moved)");
            // The body's average lands near the paint (within 45 per channel; the photo's own light
            // and shade spread it, white/black clip a little)
            int ar = (int) (r / body), ag = (int) (g / body), ab = (int) (b / body);
            int er = (p >> 16) & 255, eg = (p >> 8) & 255, eb = p & 255;
            check(Math.abs(ar - er) <= 45 && Math.abs(ag - eg) <= 45 && Math.abs(ab - eb) <= 45,
                    hex + ": body " + ar + "," + ag + "," + ab + " vs paint " + er + "," + eg + "," + eb);
        }

        check(CarPaint.PAINTS.length == CarPaint.NAMES.length, "a name per paint");
        check(CarPaint.sane(0xFFC02828) == 0xFFC02828, "known pick kept");
        check(CarPaint.sane(0xFF123456) == 0, "unknown pick = photo");

        System.out.println(fails == 0 ? "CarPaintTest: all passed" : "CarPaintTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    private static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }
}
