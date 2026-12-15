package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.TestLang;

import java.io.File;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** The car's shell against a pretend car: the key, what the car said about it, uploads, and why something failed. Run from app/ by test/run.sh. */
public class CarShellTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    interface Act { void run() throws Exception; }

    /** Why it failed, or null when it did not. */
    static CarShell.Why why(Act a) throws Exception {
        try { a.run(); return null; }
        catch (CarShell.Failure f) { return f.why; }
    }

    static File folder() throws Exception { return Files.createTempDirectory("carshell").toFile(); }

    static int closedPort() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) { return s.getLocalPort(); }
    }

    public static void main(String[] args) throws Exception {
        TestLang.en();
        PretendCar car = new PretendCar();
        car.start();

        // the app's key, and whether the car has let it in
        File dir = folder();
        CarShell shell = new CarShell(dir, car.port, 800, m -> { });
        check(!shell.allowed(), "nothing is allowed before a connection");
        check(why(() -> shell.run("x")) == CarShell.Why.NOT_ALLOWED && car.known == null, "a quiet command with an unknown key: not allowed, and the key is not offered");
        check(new File(dir, "adbkey").isFile() && !shell.allowed(), "(a key file alone proves nothing)");
        final boolean[] asked = {false};
        try (CarShell.Session s = shell.ask(() -> asked[0] = true)) {
            check(asked[0] && s.run("echo").equals("ran: echo\n"), "asking offers the key, says the car is asking, and runs commands");
        }
        check(shell.allowed(), "a connection that gets through is remembered");
        check(shell.run("one").equals("ran: one\n"), "and quiet commands work from then on");
        check(why(() -> new CarShell(dir, closedPort(), 800, m -> { }).run("x")) == CarShell.Why.DEBUGGING_OFF && shell.allowed(),
                "debugging off: said as that, and nothing is forgotten");
        car.known = null;   // the car's "Revoke USB debugging authorisations"
        check(why(() -> shell.run("x")) == CarShell.Why.NOT_ALLOWED && !shell.allowed(), "a revoked key: not allowed, and forgotten");

        car.ignoresOfferedKey = true;
        check(why(() -> shell.ask(() -> { }).close()) == CarShell.Why.NOT_ACCEPTED_IN_TIME && !shell.allowed(), "nobody taps Allow: said as that");
        car.ignoresOfferedKey = false;

        try (ServerSocket rude = new ServerSocket(0)) {   // takes the connection and hangs up
            Thread t = new Thread(() -> { try { rude.accept().close(); } catch (Exception ignored) { } });
            t.start();
            check(why(() -> new CarShell(dir, rude.getLocalPort(), 800, m -> { }).run("x")) == CarShell.Why.NO_ANSWER, "a connection hung up on: no answer");
        }

        byte[] before = Files.readAllBytes(new File(dir, "adbkey").toPath());
        shell.allowForDebug();
        check(shell.allowed() && Arrays.equals(before, Files.readAllBytes(new File(dir, "adbkey").toPath())), "the stored key is used again, not remade");
        Files.write(new File(dir, "adbkey").toPath(), new byte[]{1, 2, 3});
        final List<String> log = new ArrayList<>();
        CarShell damaged = new CarShell(dir, car.port, 800, log::add);
        check(why(() -> damaged.run("x")) == CarShell.Why.NOT_ALLOWED && !damaged.allowed() && log.toString().contains("unreadable"),
                "an unreadable key is replaced, and the new one is not taken as allowed: " + log);

        // two first uses at once make one key, and its two halves belong together
        File fresh = folder();
        final List<String> made = Collections.synchronizedList(new ArrayList<>());
        List<Thread> all = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Thread t = new Thread(() -> {
                try { new CarShell(fresh, car.port, 800, made::add).allowForDebug(); } catch (CarShell.Failure e) { made.add("failed " + e); }
            });
            all.add(t);
            t.start();
        }
        for (Thread t : all) t.join();
        check(made.size() == 1, "six first uses at once: one key is made: " + made);
        AdbLocal.Key stored = AdbLocal.Key.load(Files.readAllBytes(new File(fresh, "adbkey").toPath()), Files.readAllBytes(new File(fresh, "adbkey.x509").toPath()));
        byte[] token = new byte[20];
        Signature check = Signature.getInstance("NONEwithRSA");
        check.initVerify(stored.pair.getPublic());
        check.update(PretendCar.concat(new byte[]{0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14}, token));
        check(check.verify(stored.sign(token)), "...and the stored halves match");

        // uploads arrive exactly, or not at all
        PretendCar real = new PretendCar().real();
        real.start();
        CarShell up = new CarShell(folder(), real.port, 800, m -> { });
        byte[] data = new byte[40_001];
        new Random(7).nextBytes(data);
        try (CarShell.Session s = up.ask(() -> { })) {
            s.upload(data, "/data/local/tmp/with space.bin");
        }
        File arrived = new File(real.tmp, "with space.bin");
        check(Arrays.equals(Files.readAllBytes(arrived.toPath()), data), "upload byte-exact (" + data.length + " bytes)");
        int max = 0;
        for (String c : CarShell.uploadCommands(data, "/data/local/tmp/driverprofiles_watchdog.sh.new")) max = Math.max(max, ("shell:" + c).getBytes(StandardCharsets.UTF_8).length + 1);
        check(max <= 4096, "largest OPEN payload " + max + " bytes <= adb's 4096");
        real.tool("base64", "head -c 10");   // the car mangles it
        try (CarShell.Session s = up.quiet(800)) {
            check(why(() -> s.upload(data, "/data/local/tmp/short.bin")) == CarShell.Why.BAD_COPY, "a copy that did not arrive whole is refused");
        }
        check(!new File(real.tmp, "short.bin").exists(), "...and removed");
        real.tool("base64", null);

        // the reason, in the words of the language file
        check(new CarShell.Failure(CarShell.Why.NO_ANSWER, null).reason().equals("adbd did not answer"), "no answer, in words");
        check(new CarShell.Failure(CarShell.Why.NOT_ACCEPTED_IN_TIME, null).reason().equals("Allow USB debugging was not accepted in time"), "not accepted, in words");
        check(new CarShell.Failure(CarShell.Why.REJECTED, null).reason().equals("adbd rejected the key"), "rejected, in words");
        check(new CarShell.Failure(CarShell.Why.BAD_COPY, null).reason().equals("The file didn't arrive whole"), "bad copy, in words");
        check(new CarShell.Failure(CarShell.Why.OTHER, new java.io.IOException("broken pipe")).reason().equals("broken pipe"), "anything else keeps what was said");
        check(new CarShell.Failure(CarShell.Why.OTHER, new java.io.IOException()).reason().equals("no reason given"), "...or says there was nothing");
        check(CarShell.quote("it's").equals("'it'\\''s'"), "quoting survives an apostrophe");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
