package au.jaso.naglab;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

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
        for (String c : HelperScript.upload(script, path)) sh(c);
    }

    static boolean alive(String pid) throws Exception {
        return sh("kill -0 " + pid + " 2>/dev/null && echo yes").trim().equals("yes");
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("naglab").toFile();
        bin = new File(dir, "bin");
        bin.mkdirs();
        // macOS has no setsid(1); shim it (on the car toybox provides it)
        File setsid = new File(bin, "setsid");
        Files.write(setsid.toPath(), "#!/bin/sh\nexec \"$@\"\n".getBytes(StandardCharsets.UTF_8));
        setsid.setExecutable(true);
        String d = dir.getAbsolutePath();

        // 0. #103: BYD's SIM block (policy 9) is lifted, nothing else is touched
        File dumpsys = new File(bin, "dumpsys"), cmd = new File(bin, "cmd"), nlog = new File(dir, "cmd.log");
        cmd.delete();
        Files.write(cmd.toPath(), ("#!/bin/sh\necho \"$@\" >> " + nlog.getAbsolutePath() + "\n").getBytes(StandardCharsets.UTF_8));
        cmd.setExecutable(true);
        String[][] cases = {
                {"Policy for UIDs:\n  UID=10123 policy=9 (DIABLE_METERED)\n  UID=10200 policy=1 (REJECT_METERED_BACKGROUND)\n", "lifted"},
                {"Policy for UIDs:\n  UID=10200 policy=9 (DIABLE_METERED)\n  UID=101234 policy=8\n", "none"},
                {"Policy for UIDs:\n  UID=10123 policy=4 (ALLOW_METERED_BACKGROUND)\n", "policy 4"},
                {"Policy for UIDs:\n  UID=10123 policy=1 (REJECT_METERED_BACKGROUND)\n", "policy 1"},
                {"", "none"}};
        for (String[] c : cases) {
            Files.write(dumpsys.toPath(), ("#!/bin/sh\nprintf '" + c[0].replace("\n", "\\n") + "'\n").getBytes(StandardCharsets.UTF_8));
            dumpsys.setExecutable(true);
            nlog.delete();
            String out = sh(HelperScript.dataBlock(10123)).trim();
            boolean ran = nlog.exists();
            check(out.equals(c[1]) && ran == c[1].equals("lifted"), "SIM block: " + c[1] + " (got \"" + out + "\", whitelist ran " + ran + ")");
            if (ran) check(new String(Files.readAllBytes(nlog.toPath()), StandardCharsets.UTF_8).trim()
                    .equals("netpolicy add restrict-background-whitelist 10123"), "SIM block: the whitelist command for this app only");
        }
        dumpsys.delete();
        cmd.delete();

        // 1. byte-exact upload of the real watchdog
        String real = new String(Files.readAllBytes(new File("watchdog.sh").toPath()), StandardCharsets.UTF_8);
        upload(real, d + "/up1");
        check(Arrays.equals(Files.readAllBytes(new File(d, "up1").toPath()),
                real.getBytes(StandardCharsets.UTF_8)), "upload watchdog.sh byte-exact ("
                + real.length() + " bytes, " + (HelperScript.upload(real, "x").size() - 1) + " chunks)");

        // 2. nasty content across chunk boundaries
        StringBuilder nasty = new StringBuilder();
        String soup = "'\"$`\\%!*?;&|<>(){}\n\t";
        for (int i = 0; i < 4000; i++) nasty.append(soup.charAt(i % soup.length()));
        upload(nasty.toString(), d + "/up2");
        check(new String(Files.readAllBytes(new File(d, "up2").toPath()), StandardCharsets.UTF_8)
                .equals(nasty.toString()), "upload of quote/meta-char soup byte-exact");
        int max = 0;
        for (String c : HelperScript.upload(nasty.toString(), "/data/local/tmp/naglab_watchdog.sh.new")) {
            max = Math.max(max, ("shell:" + c).getBytes(StandardCharsets.UTF_8).length + 1);
        }
        check(max <= 4096, "largest OPEN payload " + max + " bytes <= adb's 4096 (worst-case content)");

        // 3. ensure(): fake watchdog writes its pid and sleeps
        String fakeV1 = "#!/bin/sh\necho $$ > " + d + "/naglab_watchdog.pid\nsleep 60 # v1\n";
        String fakeV2 = fakeV1.replace("v1", "v2");
        String n = d + "/naglab_watchdog.sh.new";

        upload(fakeV1, n);
        String r1 = sh(HelperScript.ensure(d, true)).trim();
        check(r1.startsWith("NAGLAB_STARTED"), "fresh start -> " + r1);
        String pid1 = r1.replaceAll("\\D+", "");

        upload(fakeV1, n);
        String r2 = sh(HelperScript.ensure(d, false)).trim();
        check(r2.equals("NAGLAB_ALREADY_RUNNING " + pid1), "same script running -> " + r2);
        check(!new File(n).exists(), "temp .new removed when already running");

        upload(fakeV2, n);
        String r3 = sh(HelperScript.ensure(d, false)).trim();
        String pid3 = r3.replaceAll("\\D+", "");
        check(r3.startsWith("NAGLAB_STARTED") && !pid3.equals(pid1), "new version -> restarted (" + r3 + ")");
        Thread.sleep(300);
        check(!alive(pid1), "old watchdog pid " + pid1 + " was stopped");
        check(alive(pid3), "new watchdog pid " + pid3 + " running");

        // owner's stop marker: the automatic path must leave it alone, the button overrides it
        sh("kill " + pid3);
        Files.write(new File(d, "naglab_watchdog.disabled").toPath(), new byte[0]);
        upload(fakeV2, n);
        String r4 = sh(HelperScript.ensure(d, false)).trim();
        check(r4.equals("NAGLAB_DISABLED") && new File(d, "naglab_watchdog.disabled").exists()
                && !new File(n).exists(), "disabled marker, automatic -> NAGLAB_DISABLED, marker kept (" + r4 + ")");
        upload(fakeV2, n);
        String r5 = sh(HelperScript.ensure(d, true)).trim();
        check(r5.startsWith("NAGLAB_STARTED") && !new File(d, "naglab_watchdog.disabled").exists(),
                "disabled marker, button -> marker cleared, started (" + r5 + ")");
        sh("kill " + r5.replaceAll("\\D+", ""));

        // a path with a space must survive the quoting
        File spaced = new File(dir, "with space");
        spaced.mkdirs();
        String fakeSpaced = "#!/bin/sh\necho $$ > '" + spaced.getAbsolutePath() + "/naglab_watchdog.pid'\nsleep 60\n";
        upload(fakeSpaced, spaced.getAbsolutePath() + "/naglab_watchdog.sh.new");
        String r6 = sh(HelperScript.ensure(spaced.getAbsolutePath(), true)).trim();
        check(r6.startsWith("NAGLAB_STARTED"), "dir with a space -> " + r6);
        sh("kill " + r6.replaceAll("\\D+", ""));

        // workDir(): a folder that refuses writes is skipped, the next one (made if missing) is used
        File locked = new File(dir, "locked");
        locked.mkdirs();
        locked.setWritable(false);
        String fallback = d + "/shared/.naglab";
        String w1 = sh(HelperScript.workDir(locked.getAbsolutePath(), fallback)).trim();
        check(w1.equals(fallback) && new File(fallback).isDirectory() && new File(fallback).list().length == 0,
                "unwritable first folder -> falls back, test file removed (" + w1 + ")");
        check(sh(HelperScript.workDir(d, fallback)).trim().equals(d), "writable first folder is kept");
        check(sh(HelperScript.workDir(locked.getAbsolutePath())).trim().equals("NAGLAB_NO_DIR"), "nothing writable -> NAGLAB_NO_DIR");
        locked.setWritable(true);
        check(HelperScript.WORK_DIRS[0].equals("/data/local/tmp"), "the usual folder is tried first");

        // the real watchdog run from another folder keeps its files there ($0 decides)
        String wd = new String(Files.readAllBytes(new File("watchdog.sh").toPath()), StandardCharsets.UTF_8);
        check(wd.contains("DIR=${0%/*}") && HelperScript.ensure(d, true).contains("setsid nohup sh "),
                "watchdog takes its folder from its own path, and is started with sh");

        // Shared storage (any folder but /data/local/tmp): the script runs from memory, so a file
        // changed after the start (any app can write there) never runs, and $0 is still the path.
        File shared = new File(dir, "shared2");
        shared.mkdirs();
        String sd = shared.getAbsolutePath();
        String pwned = sd + "/PWNED";
        String head = "#!/bin/sh\necho $$ > " + sd + "/naglab_watchdog.pid\necho \"$0\" > " + sd + "/zero\nsleep 1\n";
        String safe = ": " + "x".repeat(("touch " + pwned).length() - 2) + "\nsleep 30\n";
        String evil = "touch " + pwned + "\nsleep 30\n";
        upload(head + safe, sd + "/naglab_watchdog.sh.new");
        String r7 = sh(HelperScript.ensure(sd, true)).trim();
        check(r7.startsWith("NAGLAB_STARTED"), "shared-storage start -> " + r7);
        Files.write(new File(sd, "naglab_watchdog.sh").toPath(), (head + evil).getBytes(StandardCharsets.UTF_8));
        Thread.sleep(1800);
        check(!new File(pwned).exists(), "shared storage: a script changed after the start never runs");
        String zero = new String(Files.readAllBytes(new File(sd, "zero").toPath()), StandardCharsets.UTF_8).trim();
        check(zero.equals(sd + "/naglab_watchdog.sh"), "shared storage: $0 is still the script's path (" + zero + ")");
        sh("kill " + r7.replaceAll("\\D+", ""));
        // control: run straight from the file, the same change DOES run (so the check above means something)
        Files.write(new File(sd, "ctl.sh").toPath(), (head.replace("naglab_watchdog.pid", "ctl.pid") + safe).getBytes(StandardCharsets.UTF_8));
        sh("sh " + sd + "/ctl.sh >/dev/null 2>&1 & sleep 0.3");
        Files.write(new File(sd, "ctl.sh").toPath(), (head.replace("naglab_watchdog.pid", "ctl.pid") + evil).getBytes(StandardCharsets.UTF_8));
        Thread.sleep(1800);
        System.out.println("INFO control (sh runs the file): changed script " + (new File(pwned).exists() ? "ran" : "did not run"));
        sh("kill $(cat " + sd + "/ctl.pid) 2>/dev/null; rm -f " + pwned);

        // installChecked(): the update only goes in if the file still matches the download
        File pm = new File(bin, "pm");
        Files.write(pm.toPath(), ("#!/bin/sh\nwc -c | tr -d ' ' > " + sd + "/pm-got\necho Success\n").getBytes(StandardCharsets.UTF_8));
        pm.setExecutable(true);
        byte[] apkBytes = "pretend apk bytes".getBytes(StandardCharsets.UTF_8);
        File apkF = new File(sd, "naglab-update.apk");
        Files.write(apkF.toPath(), apkBytes);
        String goodSha = sh("shasum -a 256 " + apkF.getAbsolutePath() + " | cut -c1-64").trim();
        // macOS has no sha256sum: shim it with shasum (toybox has it on the car)
        File sum = new File(bin, "sha256sum");
        Files.write(sum.toPath(), "#!/bin/sh\nexec shasum -a 256 \"$@\"\n".getBytes(StandardCharsets.UTF_8));
        sum.setExecutable(true);
        String ok = sh(HelperScript.installChecked(apkF.getAbsolutePath(), apkBytes.length, goodSha)).trim();
        String got = new String(Files.readAllBytes(new File(sd, "pm-got").toPath()), StandardCharsets.UTF_8).trim();
        check(ok.equals("Success") && got.equals(String.valueOf(apkBytes.length)), "update file unchanged -> installed (" + ok + ", " + got + " bytes)");
        new File(sd, "pm-got").delete();
        String bad = sh(HelperScript.installChecked(apkF.getAbsolutePath(), apkBytes.length, goodSha.replace(goodSha.charAt(0), goodSha.charAt(0) == 'a' ? 'b' : 'a'))).trim();
        check(bad.startsWith("Failure") && !new File(sd, "pm-got").exists(), "update file changed -> not installed, says Failure (" + bad + ")");
        check(!HelperScript.installChecked("/x", 1, goodSha).contains("'"), "install line has no single quote (it runs inside sh -c '...')");

        // uploadBytes(): the base64 fallback rebuilds the file exactly, at every chunk edge
        java.util.Random rnd = new java.util.Random(7);
        int step = HelperScript.UPLOAD_STEP;
        for (int size : new int[]{0, 1, step - 1, step, step + 1, 3 * step + 17, 200_000}) {
            byte[] data = new byte[size];
            rnd.nextBytes(data);
            String up = sd + "/up-" + size + ".apk";
            String last = "";
            int longest = 0;
            for (String c : HelperScript.uploadBytes(data, up, sd + "/up.log")) {
                longest = Math.max(longest, ("shell:" + c).getBytes(StandardCharsets.UTF_8).length + 1);
                last = sh(c);
            }
            check(last.trim().equals(String.valueOf(size)) && Arrays.equals(Files.readAllBytes(new File(up).toPath()), data)
                    && longest <= 4096, "uploadBytes round-trips " + size + " bytes (reports " + last.trim()
                    + ", longest command " + longest + " bytes)");
        }

        // detachedInstall(): the install job really runs, writes its log, removes the APK and
        // reopens the app (fake pm + am), and the command ends with the sleep the car needs
        File am = new File(bin, "am");
        Files.write(am.toPath(), ("#!/bin/sh\necho \"$@\" > " + sd + "/am-got\n").getBytes(StandardCharsets.UTF_8));
        am.setExecutable(true);
        Files.write(apkF.toPath(), apkBytes);
        // Android's pm hands its own output over to the system to write to, and the system isn't
        // allowed to write to shared storage: with the log there the install never starts. Seen on
        // the Shark 6 (discussion #57, 16 Dec 2026) and the same on a stock Android 11 emulator:
        // "cmd: Failure calling service package: Failed transaction (2147483646)". This pm fails
        // that way whenever its output is a file, the way the car's does for a file in shared storage.
        // "pm grant" (Keep debugging on, after the install) is noted on its own, not counted as an install.
        Files.write(pm.toPath(), ("#!/bin/sh\nif [ \"$1\" = grant ]; then echo \"$@\" > " + sd + "/pm-grant; exit 0; fi\n"
                + "if [ -f /dev/stdout ] || [ -f /dev/stderr ]; then\n"
                + "  echo \"cmd: Failure calling service package: Failed transaction (2147483646)\" >&2\n  exit 2\nfi\n"
                + "wc -c | tr -d ' ' > " + sd + "/pm-got\necho Success\n").getBytes(StandardCharsets.UTF_8));
        new File(sd, "pm-got").delete();
        String line = HelperScript.detachedInstall(
                HelperScript.installChecked(apkF.getAbsolutePath(), apkBytes.length, goodSha),
                sd + "/naglab-update.log", apkF.getAbsolutePath(), "au.jaso.naglab");
        check(line.trim().endsWith("& sleep 2"), "detached install ends with '& sleep 2' (a bare '&' never ran on the car)");
        sh(line);
        Thread.sleep(500);
        String log = new String(Files.readAllBytes(new File(sd, "naglab-update.log").toPath()), StandardCharsets.UTF_8).trim();
        String amGot = new String(Files.readAllBytes(new File(sd, "am-got").toPath()), StandardCharsets.UTF_8).trim();
        File pmGot = new File(sd, "pm-got");
        String installed = pmGot.exists() ? new String(Files.readAllBytes(pmGot.toPath()), StandardCharsets.UTF_8).trim() : "nothing";
        check(log.equals("Success") && installed.equals(String.valueOf(apkBytes.length)),
                "shared storage: pm's output never goes straight into the log file (log '" + log + "', pm got " + installed + " bytes)");
        check(!apkF.exists() && amGot.equals("start -n au.jaso.naglab/.MainActivity"),
                "detached install ran: apk removed, app reopened (" + amGot + ")");
        File grantF = new File(sd, "pm-grant");
        String granted = grantF.exists() ? new String(Files.readAllBytes(grantF.toPath()), StandardCharsets.UTF_8).trim() : "nothing";
        check(granted.equals("grant au.jaso.naglab android.permission.WRITE_SECURE_SETTINGS"),
                "detached install then grants Keep debugging on (" + granted + ")");
        // a changed file still ends as a Failure line in the log, and pm is never run
        Files.write(apkF.toPath(), apkBytes);
        pmGot.delete();
        sh(HelperScript.detachedInstall(
                HelperScript.installChecked(apkF.getAbsolutePath(), apkBytes.length, goodSha.replace(goodSha.charAt(0), goodSha.charAt(0) == 'a' ? 'b' : 'a')),
                sd + "/naglab-update.log", apkF.getAbsolutePath(), "au.jaso.naglab"));
        Thread.sleep(500);
        log = new String(Files.readAllBytes(new File(sd, "naglab-update.log").toPath()), StandardCharsets.UTF_8).trim();
        check(log.startsWith("Failure [the update file was changed") && !pmGot.exists(),
                "shared storage, file changed: the log says Failure and pm isn't run (" + log + ")");

        // grants(): same component + app-op as install.sh, and it always reports (no cmd/appops on the Mac)
        String g = HelperScript.grants("au.jaso.naglab");
        check(g.contains("allow_listener 'au.jaso.naglab/au.jaso.naglab.NagListener'"), "grants names the NagListener component");
        check(g.contains("appops set 'au.jaso.naglab' SYSTEM_ALERT_WINDOW allow"), "grants sets the overlay app-op");
        String gr = sh(g).trim();
        check(gr.startsWith("NAGLAB_GRANTS "), "grants reports -> " + gr);

        // a11yWant(): the marker that tells the watchdog to keep the accessibility hook on
        // (Sealion 5 only, D63). On: written; off: gone; both safe to repeat.
        File ad = Files.createTempDirectory("nk-a11y").toFile();
        File want = new File(ad, "naglab_a11y.want");
        sh(HelperScript.a11yWant(ad.getAbsolutePath(), true));
        sh(HelperScript.a11yWant(ad.getAbsolutePath(), true));
        check(want.exists(), "a11yWant on: marker written");
        sh(HelperScript.a11yWant(ad.getAbsolutePath(), false));
        check(!want.exists(), "a11yWant off: marker removed");
        sh(HelperScript.a11yWant(ad.getAbsolutePath(), false));
        check(!want.exists(), "a11yWant off twice: still fine");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
