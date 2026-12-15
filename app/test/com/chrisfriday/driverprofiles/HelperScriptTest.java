package com.chrisfriday.driverprofiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/** Runs HelperScript's commands with the Mac's /bin/sh (POSIX) to check upload + ensure logic. */
public class HelperScriptTest {
    static int fails = 0;
    static File bin;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static String sh(String cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("/bin/sh", "-c", cmd).redirectErrorStream(true);
        pb.environment().put("PATH", bin.getAbsolutePath() + ":/usr/bin:/bin:/usr/sbin:/sbin");
        Process p = pb.start();
        byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return new String(out, StandardCharsets.UTF_8);
    }

    static void upload(String script, String path) throws Exception {
        for (String c : CarShell.uploadCommands(script.getBytes(StandardCharsets.UTF_8), path)) sh(c);
    }

    static boolean alive(String pid) throws Exception {
        return sh("kill -0 " + pid + " 2>/dev/null && echo yes").trim().equals("yes");
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("driverprofiles").toFile();
        bin = new File(dir, "bin");
        bin.mkdirs();
        // macOS has no setsid(1); shim it (on the car toybox provides it)
        File setsid = new File(bin, "setsid");
        Files.write(setsid.toPath(), "#!/bin/sh\nexec \"$@\"\n".getBytes(StandardCharsets.UTF_8));
        setsid.setExecutable(true);
        String d = dir.getAbsolutePath();

        // 1. the real watchdog arrives exactly (the car's base64; any content, since it goes as base64)
        File setBase = new File(bin, "sha256sum");
        Files.write(setBase.toPath(), "#!/bin/sh\nshasum -a 256 \"$@\"\n".getBytes(StandardCharsets.UTF_8));
        setBase.setExecutable(true);
        String real = new String(Files.readAllBytes(new File("watchdog.sh").toPath()), StandardCharsets.UTF_8);
        upload(real, d + "/up1");
        check(Arrays.equals(Files.readAllBytes(new File(d, "up1").toPath()), real.getBytes(StandardCharsets.UTF_8)), "upload watchdog.sh byte-exact (" + real.length() + " bytes)");

        // 3. ensure(): fake watchdog writes its pid and sleeps
        String fakeV1 = "#!/bin/sh\necho $$ > " + d + "/driverprofiles_watchdog.pid\nsleep 60 # v1\n";
        String fakeV2 = fakeV1.replace("v1", "v2");
        String n = d + "/driverprofiles_watchdog.sh.new";

        upload(fakeV1, n);
        String r1 = sh(HelperScript.ensure(d, true)).trim();
        check(r1.startsWith("DRIVERPROFILES_STARTED"), "fresh start -> " + r1);
        String pid1 = r1.replaceAll("\\D+", "");

        upload(fakeV1, n);
        String r2 = sh(HelperScript.ensure(d, false)).trim();
        check(r2.equals("DRIVERPROFILES_ALREADY_RUNNING " + pid1), "same script running -> " + r2);
        check(!new File(n).exists(), "temp .new removed when already running");

        upload(fakeV2, n);
        String r3 = sh(HelperScript.ensure(d, false)).trim();
        String pid3 = r3.replaceAll("\\D+", "");
        check(r3.startsWith("DRIVERPROFILES_STARTED") && !pid3.equals(pid1), "new version -> restarted (" + r3 + ")");
        Thread.sleep(300);
        check(!alive(pid1), "old watchdog pid " + pid1 + " was stopped");
        check(alive(pid3), "new watchdog pid " + pid3 + " running");

        // owner's stop marker: the automatic path must leave it alone, the button overrides it
        sh("kill " + pid3);
        Files.write(new File(d, "driverprofiles_watchdog.disabled").toPath(), new byte[0]);
        upload(fakeV2, n);
        String r4 = sh(HelperScript.ensure(d, false)).trim();
        check(r4.equals("DRIVERPROFILES_DISABLED") && new File(d, "driverprofiles_watchdog.disabled").exists()
                && !new File(n).exists(), "disabled marker, automatic -> DRIVERPROFILES_DISABLED, marker kept (" + r4 + ")");
        upload(fakeV2, n);
        String r5 = sh(HelperScript.ensure(d, true)).trim();
        check(r5.startsWith("DRIVERPROFILES_STARTED") && !new File(d, "driverprofiles_watchdog.disabled").exists(),
                "disabled marker, button -> marker cleared, started (" + r5 + ")");
        sh("kill " + r5.replaceAll("\\D+", ""));

        // a path with a space must survive the quoting
        File spaced = new File(dir, "with space");
        spaced.mkdirs();
        String fakeSpaced = "#!/bin/sh\necho $$ > '" + spaced.getAbsolutePath() + "/driverprofiles_watchdog.pid'\nsleep 60\n";
        upload(fakeSpaced, spaced.getAbsolutePath() + "/driverprofiles_watchdog.sh.new");
        String r6 = sh(HelperScript.ensure(spaced.getAbsolutePath(), true)).trim();
        check(r6.startsWith("DRIVERPROFILES_STARTED"), "dir with a space -> " + r6);
        sh("kill " + r6.replaceAll("\\D+", ""));

        // grants(): same component + app-op as install.sh, and it always reports (no cmd/appops on the Mac)
        String g = HelperScript.grants("com.chrisfriday.driverprofiles");
        check(g.contains("allow_listener 'com.chrisfriday.driverprofiles/com.chrisfriday.driverprofiles.ReviveListener'"), "grants names the ReviveListener component");
        check(g.contains("appops set 'com.chrisfriday.driverprofiles' SYSTEM_ALERT_WINDOW allow"), "grants sets the overlay app-op");
        check(g.contains("pm grant 'com.chrisfriday.driverprofiles' android.permission.WRITE_SECURE_SETTINGS"), "grants: WRITE_SECURE_SETTINGS for display mode and screensaver");
        check(g.contains("appops set 'com.chrisfriday.driverprofiles' WRITE_SETTINGS allow"), "grants sets the modify-system-settings app-op (screen brightness)");
        check(!g.contains("GET_USAGE_STATS"), "grants: nothing for the removed quick access tile");
        String gr = sh(g).trim();
        check(gr.startsWith("DRIVERPROFILES_GRANTS "), "grants reports -> " + gr);

        // the whole set-up, over the car's shell: grants, a checked upload, the start, and what came of it
        PretendCar car = new PretendCar().real();
        car.start();
        car.tool("cmd", "exit 0");
        car.tool("appops", "exit 0");
        CarShell shell = new CarShell(Files.createTempDirectory("helperkey").toFile(), car.port, 800, m -> { });
        byte[] watchdog = "#!/bin/sh\necho $$ > /data/local/tmp/driverprofiles_watchdog.pid\nsleep 60\n".replace("/data/local/tmp", car.tmp.getAbsolutePath())
                .getBytes(StandardCharsets.UTF_8);
        java.util.List<String> log = new java.util.ArrayList<>();
        try (CarShell.Session s = shell.ask(() -> { })) {
            HelperScript.Outcome first = HelperScript.install(s, "com.example", watchdog, true, log::add);
            check(first == HelperScript.Outcome.STARTED, "set-up on a car without the helper: started (" + first + " " + log + ")");
            check(car.commands.get(0).contains("allow_listener") && car.commands.get(car.commands.size() - 1).contains("setsid"), "grants come first, the start last");
            check(HelperScript.install(s, "com.example", watchdog, false, log::add) == HelperScript.Outcome.RUNNING, "again: already running");
        }
        String pid = new String(Files.readAllBytes(new File(car.tmp, "driverprofiles_watchdog.pid").toPath()), StandardCharsets.UTF_8).trim();
        sh("kill " + pid);
        Files.write(new File(car.tmp, "driverprofiles_watchdog.disabled").toPath(), new byte[0]);
        try (CarShell.Session s = shell.quiet(800)) {
            check(HelperScript.install(s, "com.example", watchdog, false, log::add) == HelperScript.Outcome.DISABLED, "switched off by the owner, automatic: left alone");
        }
        car.tool("base64", "head -c 5");
        try (CarShell.Session s = shell.quiet(800)) {
            CarShell.Why why = null;
            try { HelperScript.install(s, "com.example", watchdog, true, log::add); } catch (CarShell.Failure f) { why = f.why; }
            check(why == CarShell.Why.BAD_COPY && !new File(car.tmp, "driverprofiles_watchdog.sh.new").exists()
                    && new File(car.tmp, "driverprofiles_watchdog.disabled").exists(), "a copy that did not arrive whole is never started: " + why);
        }
        car.tool("base64", null);
        car.tool("setsid", "exit 1");
        try (CarShell.Session s = shell.quiet(800)) {
            check(HelperScript.install(s, "com.example", watchdog, true, log::add) == HelperScript.Outcome.FAILED, "a watchdog that does not come up: failed");
        }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
