package au.jaso.naglab;

import android.content.Context;

/**
 * Side camera on the dash: what this car has for a camera feed, for the car report. BYD's own
 * side camera only shows under ~15 km/h (owner, 20 Dec), so a dash view needs a feed of our own.
 * On DiLink 5 the surround cameras come through Qualcomm's AIS / QCarCam service (inputs 0-3,
 * libais_client). This only LOOKS, through the car's own debugging connection as the shell
 * user: files, services, processes. It opens no camera and changes nothing.
 */
final class CamProbe {
    private CamProbe() {
    }

    /** One shell line; each command's output is capped so the report stays small. */
    static final String SCRIPT = "echo \"bins: $(ls /vendor/bin /system/bin 2>/dev/null | grep -iE 'qcarcam|ais_|cam_|avm' | tr '\\n' ' ')\"; "
            + "echo \"libs: $(ls /vendor/lib64 /system/lib64 2>/dev/null | grep -iE 'qcarcam|ais_client|libais|bmmcamera|avm' | sort -u | tr '\\n' ' ')\"; "
            + "echo \"services: $(service list 2>/dev/null | grep -iE 'cam|avm|ais|panorama' | cut -c1-80 | tr '\\n' ';' | cut -c1-600)\"; "
            + "echo \"procs: $(ps -A -o NAME 2>/dev/null | grep -iE 'ais|qcarcam|cam|avm' | sort -u | tr '\\n' ' ')\"; "
            + "echo \"props: $(getprop 2>/dev/null | grep -iE 'ais|qcarcam|avm|camera' | cut -c1-90 | tr '\\n' ';' | cut -c1-600)\"; "
            + "echo \"cameras: $(dumpsys media.camera 2>/dev/null | grep -iE 'Number of camera devices|Camera ID|Facing|Resolution' | head -12 | tr '\\n' ';' | cut -c1-600)\"; "
            + "echo \"packages: $(pm list packages 2>/dev/null | grep -iE 'avm|camera|dvr|panorama' | sed 's/package://' | tr '\\n' ' ')\"";

    /** The report's lines, or why it couldn't look. Not on the main thread. */
    static String run(Context c) {
        AdbLocal a = null;
        try {
            a = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(c.getApplicationContext()), "naglab@sealion7", 3000,
                    false, 0, () -> { });
            String out = a.shell(SCRIPT);
            return out == null ? "no answer" : out.trim();
        } catch (Throwable t) {
            return "couldn't look: " + t;
        } finally {
            if (a != null) {
                try {
                    a.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
