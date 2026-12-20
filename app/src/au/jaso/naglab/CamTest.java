package au.jaso.naglab;

import android.content.Context;
import android.os.Handler;

import java.io.File;
import java.util.Locale;

/**
 * Side camera on the dash: a parked test (owner OK, 20 Dec). Only in P. Read-only: what the
 * car's camera routes are and whether the app or the shell may use them. Run 1 (MYH4YV) opened
 * the one Camera2 device; it vanished as soon as it was opened and gave no frames, so that is
 * no longer tried. The car has eight QCarCam feeds as video devices (/dev/video51-58, inputs
 * 0-5, 8, 9, 1920x1024 UYVY) and Qualcomm's own viewer (qcarcam_test); this looks at both.
 * The result goes into the next car report (top, so the 96 KB cut can't drop it).
 */
final class CamTest {
    private CamTest() {
    }

    /** The last result, for the car report: text, and the picture as base64 JPEG (or null). */
    static volatile String lastText, lastPicture;


    static final String SHELL = "echo \"video devices: $(ls -l /dev/video* 2>&1 | awk '{print $1, $3, $4, $NF}' | tr '\\n' ';' | cut -c1-700)\"; "
            + "for f in /vendor/bin/ais_v4l2loopback_config.xml /system/bin/ais_v4l2loopback_config.xml /vendor/etc/ais_v4l2loopback_config.xml; do "
            + "[ -r \"$f\" ] && echo \"loopback config $f: $(tr -s ' \\n\\t' ' ' < \"$f\" | cut -c1-1500)\"; done; "
            // MYH4YV (20 Dec): the one Camera2 device (legacy HAL, \"Back\") vanished as soon as it
            // was opened and gave no frames, so it isn't opened any more. These look at the two
            // other routes, read-only: the QCarCam video devices, and Qualcomm's own viewer.
            + "echo \"shell: $(id 2>&1)\"; echo \"app: uid $(stat -c %u /data/data/au.jaso.naglab 2>/dev/null)\"; "
            + "echo \"video51: $(ls -lZ /dev/video51 2>&1)\"; "
            + "echo \"viewer configs: $(ls /vendor/bin/*.xml /vendor/etc/*qcarcam* /vendor/etc/*ais* 2>/dev/null | tr '\\n' ' ')\"; "
            + "for f in /vendor/bin/1cam_pproc_nv12.xml; do [ -r \"$f\" ] && echo \"$f: $(tr -s ' \\n\\t' ' ' < \"$f\" | cut -c1-2500)\"; done; "
            + "echo \"viewer options: $(grep -ao '[[:print:]]\\{5,\\}' /vendor/bin/qcarcam_test 2>/dev/null | grep -iE 'usage|-config|-display|display_id|window|nodisplay|-[a-z_]+=' | sort -u | head -40 | tr '\\n' ';' | cut -c1-2500)\"; "
            + "echo \"rvc options: $(grep -ao '[[:print:]]\\{5,\\}' /vendor/bin/qcarcam_edrm_rvc 2>/dev/null | grep -iE 'usage|-config|display|window|-[a-z_]+=' | sort -u | head -20 | tr '\\n' ';' | cut -c1-1200)\"";


    /**
     * Run 3 (owner OK, 20 Dec): Qualcomm's own viewer (/vendor/bin/qcarcam_test), run as the
     * shell user, shows each camera input in turn on the centre screen for 3 s, then input 0 on
     * the dash (display 1), using Qualcomm's own one-camera config with only the input and
     * display changed. Stopped with an interrupt after 3 s (killed a second later if it won't
     * stop). The driver watches which camera appears each time. Parked (P) only.
     */
    static final String SHOW = "D=/data/local/tmp/naglab_cam; mkdir -p $D 2>/dev/null && : > $D/w 2>/dev/null || { D=/sdcard/Download/.naglab_cam; mkdir -p $D; }\necho \"1cam.xml: $(tr -s ' \\n\\t' ' ' < /vendor/bin/1cam.xml 2>&1 | cut -c1-1500)\"\necho \"8cam.xml: $(tr -s ' \\n\\t' ' ' < /vendor/bin/8cam.xml 2>&1 | cut -c1-2500)\"\nshow() {\n  sed -e \"s/input_id=\\\"[0-9]*\\\"/input_id=\\\"$1\\\"/\" -e \"s/display_id=\\\"[0-9]*\\\"/display_id=\\\"$2\\\"/\" /vendor/bin/1cam.xml > $D/c.xml\n  echo \"input $1 on display $2: starting\"\n  t0=$(date +%s%3N)\n  timeout -k 1 -s INT 3 /vendor/bin/qcarcam_test -config=$D/c.xml > $D/o.txt 2>&1; rc=$?\n  t1=$(date +%s%3N)\n  echo \"input $1 on display $2: rc $rc after $((t1-t0)) ms; $(grep -iE 'init|fail|error|open|frame|fps|start' $D/o.txt | head -8 | cut -c1-200 | tr '\\n' ';')\"\n  sleep 1\n}\nfor i in 0 1 2 3 4 5 8 9; do show $i 0; done\nshow 0 1\npkill -INT -f qcarcam_test 2>/dev/null\necho \"done\"";

    /** Runs the whole test on its own thread and calls done with a short summary. */
    static void start(Context c, java.util.function.Consumer<String> done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            String r;
            try {
                r = run(app);
            } catch (Throwable t) {
                r = "camera test failed: " + t;
            }
            lastText = r;
            final String out = r;
            new Handler(android.os.Looper.getMainLooper()).post(() -> done.accept(out));
        }, "naglab-camtest").start();
    }

    private static String run(Context c) throws Exception {
        StringBuilder b = new StringBuilder();
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date());
        b.append("run ").append(stamp).append('\n');
        AdasClient adas = NagService.adasNow();
        int gear = adas == null ? Integer.MIN_VALUE : adas.gear();
        if (gear != Trips.GEAR_P) {
            lastPicture = null;
            return b.append("not run: only in P (gear reads ").append(gear == Integer.MIN_VALUE ? "no answer" : gear).append(")").toString();
        }
        // the shell part: the camera permission (shell can grant it), and a look at the devices
        AdbLocal a = null;
        try {
            a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c), "naglab@sealion7", 3000, false, 0, () -> { });
            String s = a.shell(SHELL);
            b.append(s == null ? "shell: no answer" : s.trim()).append('\n');
        } catch (Throwable t) {
            b.append("shell: couldn't connect: ").append(t).append('\n');
        } finally {
            if (a != null) {
                try {
                    a.close();
                } catch (Throwable ignored) {
                }
            }
        }
        lastPicture = null;
        // the app itself: would it be let in to a QCarCam video device? Asked, not opened
        // (an open could start the camera feed)
        for (String dev : new String[]{"/dev/video51", "/dev/video53"}) {
            File f = new File(dev);
            b.append("app may read ").append(dev).append(": ").append(f.canRead() ? "yes" : "no").append('\n');
        }
        return b.toString();
    }

    /** The camera show (SHOW), on its own thread; done gets the summary. P only. */
    static void show(Context c, java.util.function.Consumer<String> done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            StringBuilder b = new StringBuilder("camera show ");
            b.append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date())).append('\n');
            AdasClient adas = NagService.adasNow();
            int gear = adas == null ? Integer.MIN_VALUE : adas.gear();
            if (gear != Trips.GEAR_P) {
                b.append("not run: only in P (gear reads ").append(gear).append(")");
            } else {
                AdbLocal a = null;
                try {
                    a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7", 3000, false, 0, () -> { });
                    String s = a.shell(SHOW);
                    b.append(s == null ? "no answer" : s.trim());
                } catch (Throwable t) {
                    b.append("shell: ").append(t);
                } finally {
                    if (a != null) {
                        try {
                            a.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            String prev = lastText;
            lastText = (prev == null ? "" : prev.trim() + "\n") + b;
            final String out = b.toString();
            new Handler(android.os.Looper.getMainLooper()).post(() -> done.accept(out));
        }, "naglab-camshow").start();
    }
}
