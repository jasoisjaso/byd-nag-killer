package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/** Shell commands HelperSetup sends over ADB. Pure Java so test/run.sh checks them on the Mac. */
final class HelperScript {
    static final int CHUNK = 1500;   // keeps each "shell:" OPEN well under adb's 4096-byte max

    private HelperScript() {
    }

    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /**
     * The two one-off grants only the shell uid can give (install.sh sends the same lines):
     * notification access for NagListener (the system then revives the app after BYD's
     * force-stop and after a head-unit reboot) and "display over other apps" for the quick
     * button. Idempotent; prints NAGLAB_GRANTS <listener-ok> <overlay-ok>. Also usage access, for
     * the mini window's "Home screen only" (Foreground); not counted: nothing else needs it.
     */
    static String grants(String pkg) {
        String listener = pkg + "/" + pkg + ".NagListener";
        return "cmd notification allow_listener " + quote(listener) + " >/dev/null 2>&1; L=$?; "
                + "appops set " + quote(pkg) + " SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1; O=$?; "
                + "appops set " + quote(pkg) + " GET_USAGE_STATS allow >/dev/null 2>&1; "
                + AdbKeep.grant(pkg) + " >/dev/null 2>&1; W=$?; "
                + "echo NAGLAB_GRANTS $L $O $W";
    }

    /**
     * Sealion 5 (D63, EGT3XC): the marker that tells the watchdog to keep the app's accessibility
     * hook (NagAccess) in Android's list. Android binds it at boot, so it brings the app back after
     * a full head-unit reboot that the watchdog itself doesn't live through. The watchdog does
     * the list itself (BYD's force-stop removes it at every car off); this only says yes or no.
     */
    static String a11yWant(String dir, boolean on) {
        String f = quote(dir + "/naglab_a11y.want");
        return on ? ": > " + f : "rm -f " + f;
    }

    /** Android 11 gates saved-network names and selection behind location permission.
     * Only run when the owner opens the saved-network picker (#74, Mitch's patch granted it at
     * every helper setup; most owners never use it) or says yes to Map my trips (GPS, Routes). */
    /**
     * #103 (pama84, Austria: the map said "no internet" away from Wi-Fi): on some DiLink 5 cars
     * BYD keeps sideloaded apps off the car's own SIM with a network-policy bit of its own (8,
     * on top of Android's 1: `dumpsys netpolicy` shows the app as "policy=9"). Seen on European
     * cars by another BYD app's testers; the owner's Australian car has no such row. Android's
     * own `cmd netpolicy add restrict-background-whitelist UID` replaces the app's policy with 4
     * (allowed on metered networks), which lifts it. Only where BYD's bit is there; prints
     * "lifted", "policy N" (nothing to do) or "none" (no row: not blocked).
     */
    static String dataBlock(int uid) {
        String u = String.valueOf(uid);
        return "p=$(dumpsys netpolicy 2>/dev/null | grep -o 'UID=" + u + " policy=[0-9]*' | head -n 1); p=${p##*=}; "
                + "if [ -n \"$p\" ] && [ $((p & 8)) -ne 0 ]; then cmd netpolicy add restrict-background-whitelist " + u
                + " >/dev/null 2>&1 && echo lifted || echo failed; elif [ -n \"$p\" ]; then echo policy $p; else echo none; fi";
    }

    static String locationGrants(String pkg) {
        return "pm grant " + quote(pkg) + " android.permission.ACCESS_FINE_LOCATION >/dev/null 2>&1; "
                + "pm grant " + quote(pkg) + " android.permission.ACCESS_BACKGROUND_LOCATION >/dev/null 2>&1";
    }

    /**
     * Where the shell may write: /data/local/tmp on most cars, but on the Shark 6's SOC_260811_S
     * software SELinux refuses every write there, even from a PC (#22). Shared storage is the
     * fallback (the shell user is in sdcard_rw). Tried in order; prints the first folder a test
     * file could be written to, or NAGLAB_NO_DIR.
     */
    static final String[] WORK_DIRS = {"/data/local/tmp", "/sdcard/Download/.naglab"};

    static String workDir(String... dirs) {
        StringBuilder s = new StringBuilder("for d in");
        for (String d : dirs) s.append(' ').append(quote(d));
        return s.append("; do mkdir -p \"$d\" 2>/dev/null; if ( : > \"$d/.naglab_w\" ) 2>/dev/null; then ")
                .append("rm -f \"$d/.naglab_w\"; echo \"$d\"; exit 0; fi; done; echo NAGLAB_NO_DIR").toString();
    }

    /** Read-only look at why a file can't be written in dir: who the shell is, the folder, the
     *  security mode, and a test write (removed again). One line each. */
    static String diagnose(String dir) {
        String t = quote(dir + "/naglab_probe");
        return "echo \"id: $(id 2>&1)\"; echo \"dir: $(ls -ld " + quote(dir) + " 2>&1)\"; "
                + "echo \"selinux: $(getenforce 2>&1)\"; "
                + "echo \"write: $( (echo x > " + t + ") 2>&1 && echo ok; rm -f " + t + ")\"";
    }

    /**
     * Start the watchdog at $S (in folder $D), detached. In /data/local/tmp only the shell can
     * write, so sh runs the file. In shared storage any app can write, and sh reads a script
     * bit by bit as it runs, so a changed file would run as the shell user: there the whole
     * script is read into memory once and run from that ($0 stays the path, which the watchdog
     * uses to find its folder, and the process still names naglab_watchdog). install.sh and the
     * Mac/Windows installers send the same line.
     */
    static final String START = "case \"$D\" in /data/local/tmp) setsid nohup sh \"$S\" >/dev/null 2>&1 </dev/null & ;; "
            + "*) setsid nohup sh -c \"$(cat \"$S\")\" \"$S\" >/dev/null 2>&1 </dev/null & ;; esac;";

    /** The in-app update's install line for an APK in shared storage (Updater): only if the file
     *  there still has the checked download's sha256, as any app can write that folder. A car
     *  without sha256sum installs as before. No single quotes: it runs inside sh -c '...'.
     *  pm gets pipes at both ends. It hands its input and output over to the system, which isn't
     *  allowed to touch files in shared storage: with its output sent straight into the log file
     *  there, the install never started (Shark 6, discussion #57: "cmd: Failure calling service
     *  package: Failed transaction (2147483646)", the same on a stock Android 11 emulator). So
     *  the shell's own cat writes the log. */
    static String installChecked(String apkPath, long size, String sha) {
        return "H=$(sha256sum " + apkPath + " 2>/dev/null | cut -c1-64); "
                + "if [ -z \"$H\" ] || [ \"$H\" = " + sha + " ]; then cat " + apkPath + " | pm install -r -S " + size
                + " 2>&1 | cat; else echo \"Failure [the update file was changed before it could be installed]\"; fi";
    }

    /**
     * The in-app update's install, detached: installing kills the app, and the command has to
     * outlive it. The trailing "sleep 2" matters: on the car a job started as the very last
     * thing in an adb shell command dies with the shell before it detaches, and nothing runs
     * (seen 13 Nov 2026, three out of three). The install output goes to logPath, then the APK
     * is removed and the app reopened.
     */
    static String detachedInstall(String install, String logPath, String apkPath, String pkg) {
        // The grant after the install: the build being replaced may not have asked for it yet
        // (AdbKeep). Harmless when it's already given.
        return "setsid nohup sh -c '" + install + " > " + logPath + " 2>&1; "
                + AdbKeep.grant(pkg) + " >/dev/null 2>&1; rm -f "
                + apkPath + "; am start -n " + pkg + "/.MainActivity' >/dev/null 2>&1 </dev/null & sleep 2";
    }

    static final int UPLOAD_STEP = 1800;   // raw bytes per command: 2400 base64 chars, well under adb's 4096

    /**
     * Commands that write bytes to path over a plain adb shell, for cars where the shell can't
     * read the app's own files (Shark 6, #22): empty the file, append base64 chunks, then print
     * the size (the caller compares it with what it sent).
     */
    static List<String> uploadBytes(byte[] data, String path, String logPath) {
        List<String> cmds = new ArrayList<>();
        cmds.add("rm -f " + logPath + " " + path + " && : > " + path);
        java.util.Base64.Encoder enc = java.util.Base64.getEncoder();
        for (int off = 0; off < data.length; off += UPLOAD_STEP) {
            int len = Math.min(UPLOAD_STEP, data.length - off);
            String b64 = enc.encodeToString(java.util.Arrays.copyOfRange(data, off, off + len));
            cmds.add("printf '%s' '" + b64 + "' | base64 -d >> " + path);
        }
        cmds.add("chmod 644 " + path + " 2>/dev/null; wc -c < " + path);
        return cmds;
    }

    /** rm + printf chunks appending the script to newPath. */
    static List<String> upload(String script, String newPath) {
        List<String> cmds = new ArrayList<>();
        cmds.add("rm -f " + quote(newPath));
        for (int i = 0; i < script.length(); i += CHUNK) {
            String part = script.substring(i, Math.min(script.length(), i + CHUNK));
            cmds.add("printf '%s' " + quote(part) + " >> " + quote(newPath));
        }
        return cmds;
    }

    /**
     * Idempotent start. Prints NAGLAB_ALREADY_RUNNING <pid> (same script already running),
     * NAGLAB_STARTED <pid>, NAGLAB_DISABLED (owner's stop marker present and !force) or
     * NAGLAB_FAILED.
     *
     * The pid file survives a head-unit reboot, so a live pid is only trusted when
     * /proc/<pid>/cmdline names the watchdog (skipped where /proc is absent: the Mac tests).
     */
    static String ensure(String dir, boolean force) {
        return "D=" + quote(dir) + "; S=\"$D/naglab_watchdog.sh\"; N=\"$S.new\"; "
                + "alive() { [ -n \"$1\" ] && kill -0 \"$1\" 2>/dev/null && "
                + "{ [ ! -d /proc ] || grep -q naglab_watchdog \"/proc/$1/cmdline\" 2>/dev/null; }; }; "
                + (force ? "" : "if [ -f \"$D/naglab_watchdog.disabled\" ]; then "
                        + "rm -f \"$N\"; echo NAGLAB_DISABLED; exit 0; fi; ")
                + "P=$(cat \"$D/naglab_watchdog.pid\" 2>/dev/null); "
                + "if alive \"$P\" && cmp -s \"$N\" \"$S\"; then "
                + "rm -f \"$N\"; echo NAGLAB_ALREADY_RUNNING \"$P\"; exit 0; fi; "
                + "if alive \"$P\"; then kill -- \"-$P\" 2>/dev/null || kill \"$P\" 2>/dev/null; fi; "
                + "rm -f \"$D/naglab_watchdog.pid\" \"$D/naglab_watchdog.disabled\"; "
                + "mv \"$N\" \"$S\" && chmod 755 \"$S\"; "
                + START + " "
                + "sleep 2; P=$(cat \"$D/naglab_watchdog.pid\" 2>/dev/null); "
                + "if alive \"$P\"; then echo NAGLAB_STARTED \"$P\"; "
                + "else echo NAGLAB_FAILED; fi";
    }
}
