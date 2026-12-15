package com.chrisfriday.driverprofiles;

/** Putting the home screen card add-on on the car and taking it off, over the car's shell ({@link HomeCardAddon}). Pure Java, tested on the Mac. */
final class HomeCardScript {
    /** Installing says nothing until it is finished. */
    private static final int INSTALL_MS = 90_000;

    private HomeCardScript() {}

    /** Upload the add-on (checked on arrival), install it and remove the upload. @return null when done, else the last thing the car said */
    static String add(CarShell.Session s, byte[] apk, String path) throws CarShell.Failure {
        s.patience(INSTALL_MS);
        s.upload(apk, path);
        return said(s.run("pm install -r " + CarShell.quote(path) + " 2>&1; rm -f " + CarShell.quote(path)));
    }

    /** @return null when done, else the last thing the car said */
    static String remove(CarShell.Session s, String pkg) throws CarShell.Failure {
        s.patience(INSTALL_MS);
        return said(s.run("pm uninstall " + CarShell.quote(pkg) + " 2>&1"));
    }

    private static String said(String output) { return succeeded(output) ? null : lastLine(output); }

    /** pm says "Success" on a line of its own. */
    static boolean succeeded(String output) {
        for (String line : output.split("\n")) if (line.trim().equals("Success")) return true;
        return false;
    }

    /** The last thing the car said, for the owner. */
    private static String lastLine(String output) {
        String[] lines = output.trim().split("\n");
        return lines[lines.length - 1].trim();
    }
}
