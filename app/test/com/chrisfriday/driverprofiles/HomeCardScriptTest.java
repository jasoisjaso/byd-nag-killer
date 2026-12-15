package com.chrisfriday.driverprofiles;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

/** Adding and removing the home screen card add-on over the car's shell, against a pretend car, and what counts as success. */
public class HomeCardScriptTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static String read(File f) throws Exception { return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : ""; }

    public static void main(String[] a) throws Exception {
        PretendCar car = new PretendCar().real();
        car.start();
        CarShell shell = new CarShell(Files.createTempDirectory("cardkey").toFile(), car.port, 800, m -> { });
        byte[] apk = new byte[20_001];
        new Random(7).nextBytes(apk);
        String path = "/data/local/tmp/addon.apk";
        File temp = new File(car.tmp, "addon.apk"), pm = new File(car.tmp, "pm.log");
        car.tool("pm", "echo \"$@\" >> '" + car.tmp + "/pm.log'; cp \"$3\" '" + car.tmp + "/installed' 2>/dev/null; if [ -f '" + car.tmp + "/pm.answer' ]; then cat '" + car.tmp + "/pm.answer'; else echo Success; fi");

        try (CarShell.Session s = shell.ask(() -> { })) {
            String said = HomeCardScript.add(s, apk, path);
            check(said == null, "added: nothing to say -> " + said);
            check(read(pm).trim().equals("install -r " + car.tmp + "/addon.apk") && Arrays.equals(Files.readAllBytes(new File(car.tmp, "installed").toPath()), apk),
                    "pm is given the add-on exactly as it was sent");
            check(!temp.exists(), "and the upload is removed afterwards");

            Files.write(new File(car.tmp, "pm.answer").toPath(), "noise\nFailure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]\n".getBytes(StandardCharsets.UTF_8));
            said = HomeCardScript.add(s, apk, path);
            check("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]".equals(said) && !temp.exists(), "refused by the car: the last thing it said, and the upload is removed -> " + said);

            Files.delete(pm.toPath());
            car.tool("base64", "head -c 5");
            CarShell.Why why = null;
            try { HomeCardScript.add(s, apk, path); } catch (CarShell.Failure f) { why = f.why; }
            check(why == CarShell.Why.BAD_COPY && !pm.exists() && !temp.exists(), "a copy that did not arrive whole: pm is never called, and it is removed -> " + why);
            car.tool("base64", null);

            Files.delete(new File(car.tmp, "pm.answer").toPath());
            check(HomeCardScript.remove(s, "com.byd.mycar.ts") == null && read(pm).trim().equals("uninstall com.byd.mycar.ts"), "removed: the add-on only, by name");
            Files.write(new File(car.tmp, "pm.answer").toPath(), "Failure [DELETE_FAILED_INTERNAL_ERROR]\n".getBytes(StandardCharsets.UTF_8));
            check("Failure [DELETE_FAILED_INTERNAL_ERROR]".equals(HomeCardScript.remove(s, "com.byd.mycar.ts")), "a removal the car refuses says why");
        }

        check(!HomeCardScript.succeeded("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Success is not a word here]"), "a failure that mentions success is not success");
        check(HomeCardScript.succeeded("Performing Streamed Install\nSuccess\n"), "success is a line of its own");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
