package au.jaso.naglab;

import java.util.Random;

/**
 * The anonymous car ID (0.10.23): one line in every car report and daily report, so the reports
 * from one car can be counted as one car (before this the number of cars was only a guess).
 *
 * Made once, on the app's first start, from random numbers only: never from the VIN, a serial
 * number, a network (MAC) address or Android's own ID, and not the battery-sharing id
 * (Share.KEY_ID) either, so a car report can't be tied to a public battery report. About > Car report >
 * Anonymous ID makes a new one.
 *
 * Also here: BYD's software version against the last one seen, so an OTA update shows up in the
 * event log as "BYD software changed: OLD -> NEW".
 *
 * Pure (no Android), unit-tested (CarIdTest). NagService.carId keeps it in the settings.
 */
final class CarId {
    static final String KEY = "car_anon_id", KEY_SOFTWARE = "byd_software_last", KEY_CHANGE = "byd_software_change";

    private CarId() {
    }

    /** A random (version 4) UUID from r: pass a SecureRandom on the car. */
    static String newId(Random r) {
        byte[] b = new byte[16];
        r.nextBytes(b);
        b[6] = (byte) ((b[6] & 0x0f) | 0x40);   // version 4
        b[8] = (byte) ((b[8] & 0x3f) | 0x80);   // IETF variant
        StringBuilder sb = new StringBuilder(36);
        for (int i = 0; i < 16; i++) {
            if (i == 4 || i == 6 || i == 8 || i == 10) sb.append('-');
            sb.append(Character.forDigit((b[i] >> 4) & 15, 16)).append(Character.forDigit(b[i] & 15, 16));
        }
        return sb.toString();
    }

    /** One of ours (a saved value from a bad backup or an older format is made again). */
    static boolean valid(String id) {
        return id != null && id.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    }

    /** The car report's line. */
    static String line(String id) {
        return "car id   " + id + " (random, made on this car; new one: About > Car report > Anonymous ID)";
    }

    /** BYD's software version, the one the car report's "car" line shows and the update check
     *  compares. The Sealion 7 family: firmware (ro.product.version.soc.name). The classic-SDK
     *  cars (Sealion 5): classicVersion (persist.sys.version) when the car gives one, as it often
     *  gives nothing for the other. "" = the car didn't say. */
    static String software(boolean classic, String classicVersion, String firmware) {
        if (classic && classicVersion != null && !classicVersion.isEmpty()) return classicVersion;
        return firmware == null ? "" : firmware;
    }

    /** The event for a BYD software update, or null: nothing saved yet (first sight), the same,
     *  or the car didn't say this time. */
    static String softwareChange(String saved, String now) {
        if (saved == null || saved.isEmpty() || now == null || now.isEmpty() || now.equals(saved)) return null;
        return "BYD software changed: " + saved + " -> " + now;
    }

    /** What to save as the last version seen: the car's, unless it didn't say. */
    static String keep(String saved, String now) {
        return now == null || now.isEmpty() ? saved : now;
    }
}
