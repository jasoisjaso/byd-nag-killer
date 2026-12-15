package com.chrisfriday.driverprofiles;

import java.util.function.Consumer;

/** The background helper's set-up over the car's shell ({@link HelperSetup}): the commands, their order and what came of it. Pure Java, tested on the Mac. */
final class HelperScript {
    private static final String DIR = "/data/local/tmp";

    private HelperScript() {
    }

    enum Outcome { RUNNING, STARTED, DISABLED, FAILED }

    /**
     * Give the app its grants, put the watchdog on the car (checked on arrival) and start it unless it is already running. {@code force} (the owner
     * tapped Start) overrides their own stop marker.
     */
    static Outcome install(CarShell.Session s, String pkg, byte[] watchdog, boolean force, Consumer<String> log) throws CarShell.Failure {
        log.accept("grants: " + s.run(grants(pkg)).trim());
        s.upload(watchdog, DIR + "/driverprofiles_watchdog.sh.new");
        String out = s.run(ensure(DIR, force)).trim();
        log.accept("helper setup: " + out);
        if (out.contains("DRIVERPROFILES_ALREADY_RUNNING")) return Outcome.RUNNING;
        if (out.contains("DRIVERPROFILES_STARTED")) return Outcome.STARTED;
        if (out.contains("DRIVERPROFILES_DISABLED")) return Outcome.DISABLED;
        return Outcome.FAILED;
    }

    /**
     * The two one-off grants only the shell uid can give (install.sh sends the same lines):
     * notification access for ReviveListener (the system then revives the app after BYD's
     * force-stop and after a head-unit reboot) and "display over other apps" for the
     * start-up picker, plus "modify system settings" so a profile can hold the screen brightness (spec 9.21), and WRITE_SECURE_SETTINGS so it can hold display mode and screensaver (BYD keeps those in Global settings).
     * Idempotent; prints DRIVERPROFILES_GRANTS <listener-ok> <overlay-ok> <settings-ok>.
     */
    static String grants(String pkg) {
        String listener = pkg + "/" + pkg + ".ReviveListener";
        return "cmd notification allow_listener " + CarShell.quote(listener) + " >/dev/null 2>&1; L=$?; "
                + "appops set " + CarShell.quote(pkg) + " SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1; O=$?; "
                + "appops set " + CarShell.quote(pkg) + " WRITE_SETTINGS allow >/dev/null 2>&1; W=$?; "
                + "pm grant " + CarShell.quote(pkg) + " android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1; "
                + "echo DRIVERPROFILES_GRANTS $L $O $W";
    }

    /**
     * Idempotent start. Prints DRIVERPROFILES_ALREADY_RUNNING <pid> (same script already running),
     * DRIVERPROFILES_STARTED <pid>, DRIVERPROFILES_DISABLED (owner's stop marker present and !force) or
     * DRIVERPROFILES_FAILED.
     *
     * The pid file survives a head-unit reboot, so a live pid is only trusted when
     * /proc/<pid>/cmdline names the watchdog (skipped where /proc is absent: the Mac tests).
     */
    static String ensure(String dir, boolean force) {
        return "D=" + CarShell.quote(dir) + "; S=\"$D/driverprofiles_watchdog.sh\"; N=\"$S.new\"; "
                + "alive() { [ -n \"$1\" ] && kill -0 \"$1\" 2>/dev/null && "
                + "{ [ ! -d /proc ] || grep -q driverprofiles_watchdog \"/proc/$1/cmdline\" 2>/dev/null; }; }; "
                + (force ? "" : "if [ -f \"$D/driverprofiles_watchdog.disabled\" ]; then "
                        + "rm -f \"$N\"; echo DRIVERPROFILES_DISABLED; exit 0; fi; ")
                + "P=$(cat \"$D/driverprofiles_watchdog.pid\" 2>/dev/null); "
                + "if alive \"$P\" && cmp -s \"$N\" \"$S\"; then "
                + "rm -f \"$N\"; echo DRIVERPROFILES_ALREADY_RUNNING \"$P\"; exit 0; fi; "
                + "if alive \"$P\"; then kill -- \"-$P\" 2>/dev/null || kill \"$P\" 2>/dev/null; fi; "
                + "rm -f \"$D/driverprofiles_watchdog.pid\" \"$D/driverprofiles_watchdog.disabled\"; "
                + "mv \"$N\" \"$S\" && chmod 755 \"$S\"; "
                + "setsid nohup \"$S\" >/dev/null 2>&1 </dev/null & "
                + "sleep 2; P=$(cat \"$D/driverprofiles_watchdog.pid\" 2>/dev/null); "
                + "if alive \"$P\"; then echo DRIVERPROFILES_STARTED \"$P\"; "
                + "else echo DRIVERPROFILES_FAILED; fi";
    }
}
