package com.chrisfriday.driverprofiles.profiles;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * The phone's photo page: every placeholder is filled, a driver's name cannot break out of the page or smuggle in a placeholder, the accent and the texts arrive.
 * With an argument (a file path) it writes the page there instead, for tools/test-upload-page.py to open in a browser. Run from app/ by test/run.sh.
 */
public class UploadPageTest {
    static int fails = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) throws Exception {
        UploadServer.Look look = new UploadServer.Look();
        if (args.length > 0) {   // dump for the browser test: args = out file, title, accent, accent text light, accent text dark, lang
            if (args.length > 2) look.accent = args[2];
            if (args.length > 3) look.accentTextLight = args[3];
            if (args.length > 4) look.accentTextDark = args[4];
            if (args.length > 5) look.lang = args[5];
            Files.write(Paths.get(args[0]), new UploadServer(args.length > 1 ? args[1] : "Photo for Chris", look, d -> null, r -> { }, 1000, 1000).page().getBytes(StandardCharsets.UTF_8));
            return;
        }
        look.accent = "#2a6df4"; look.lang = "de";
        look.text.put("choose", "Foto w\u00e4hlen");
        String page = new UploadServer("Photo for Alex", look, d -> null, r -> { }, 1000, 1000).page();
        check(!page.contains("{{"), "every placeholder is filled");
        check(page.contains("<title>Photo for Alex</title>") && page.contains("<h1>Photo for Alex</h1>"), "the title is on the page");
        check(page.contains("--accent:#2a6df4") && page.contains("lang=\"de\""), "the driver's accent and the language arrive");
        check(page.contains("\"choose\":\"Foto w\u00e4hlen\""), "the texts arrive in the car's language");
        String evil = new UploadServer("</title><script>alert(1)</script>{{TEXTS_JSON}}", look, d -> null, r -> { }, 1000, 1000).page();
        check(!evil.contains("<script>alert(1)") && evil.contains("&lt;/title&gt;&lt;script&gt;alert(1)"), "a driver's name cannot break out of the page");
        check(evil.indexOf("{{TEXTS_JSON}}") >= 0 && evil.indexOf("\"lead\":") == evil.lastIndexOf("\"lead\":"), "a name that looks like a placeholder is not expanded");
        look.text.put("lead", "He said \"hi\" </script><b>&");
        String quoted = new UploadServer("t", look, d -> null, r -> { }, 1000, 1000).page();
        check(!quoted.contains("</script><b>") && quoted.contains("\\u003c/script\\u003e"), "texts cannot end the script block");
        // the page still carries the pieces the car's server depends on: the POST address and the framed-square upload
        check(page.contains("'/up'") && page.contains("image/jpeg") && page.contains("window.__crop"), "the page posts the framed JPEG to /up");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
