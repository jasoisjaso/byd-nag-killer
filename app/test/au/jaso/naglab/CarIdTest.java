package au.jaso.naglab;

import java.util.Random;

/**
 * 0.10.23 (owner, 22-24 Dec): reports carry no per-car id, so the number of cars could only be
 * guessed (floor ~10, likely 50-100). Every car report now has one line with a random id made on
 * the car: made from a random number only (never the VIN, a serial, a MAC or the Android ID), so
 * it says which reports are one car and nothing else. And BYD software updates show up as an
 * event: "BYD software changed: OLD -> NEW".
 */
public final class CarIdTest {
    private static int fails;

    public static void main(String[] a) {
        // a random UUID (version 4), lower case, 36 characters
        String id = CarId.newId(new Random(1));
        eq(id.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"), true, "UUID v4 shape: " + id);
        // only from the random source: the same seed gives the same id, another seed another one
        eq(CarId.newId(new Random(1)), id, "same random numbers, same id");
        eq(CarId.newId(new Random(2)).equals(id), false, "other random numbers, other id");
        // a saved id is kept only when it's one of ours; anything else is made again
        eq(CarId.valid(id), true, "own id valid");
        eq(CarId.valid(null), false, "none saved");
        eq(CarId.valid(""), false, "empty");
        eq(CarId.valid("LGXCE4CC0R0012345"), false, "a VIN is never an id");
        eq(CarId.valid(id.toUpperCase()), false, "not our shape (upper case)");
        // the report line: one line, says what it is
        eq(CarId.line("3f2b8c1e-0d4a-4c6e-9b1f-7a2d5e8c0b14"),
                "car id   3f2b8c1e-0d4a-4c6e-9b1f-7a2d5e8c0b14 (random, made on this car; new one: About > Car report > Anonymous ID)",
                "report line");

        // BYD software version: the first one seen is only remembered, a different one is an event
        eq(CarId.softwareChange(null, "51.1.4.2604130.1"), null, "first seen: no event");
        eq(CarId.softwareChange("", "51.1.4.2604130.1"), null, "nothing saved: no event");
        eq(CarId.softwareChange("51.1.4.2604130.1", "51.1.4.2604130.1"), null, "same: no event");
        eq(CarId.softwareChange("51.1.4.2604130.1", "51.1.4.2611200.1"),
                "BYD software changed: 51.1.4.2604130.1 -> 51.1.4.2611200.1", "OTA: event");
        // the car didn't say this time: not a change (and the saved one stays)
        eq(CarId.softwareChange("51.1.4.2604130.1", ""), null, "car silent: no event");
        eq(CarId.softwareChange("51.1.4.2604130.1", null), null, "car silent (null): no event");
        eq(CarId.keep("51.1.4.2604130.1", ""), "51.1.4.2604130.1", "car silent: keep the saved one");
        eq(CarId.keep("51.1.4.2604130.1", "51.1.4.2611200.1"), "51.1.4.2611200.1", "new one saved");
        eq(CarId.keep(null, "51.1.4.2604130.1"), "51.1.4.2604130.1", "first one saved");

        // Which version that is. The Sealion 7 family: ro.product.version.soc.name. The Sealion 5
        // (classic BYD SDK) keeps its version in persist.sys.version and often gives nothing for
        // the other, so the check has to read what the car report's "car" line reads, or an
        // update there is never seen. (The Sealion 5 values here are made up: none is on record.)
        eq(CarId.software(false, "", "51.1.4.2604130.1"), "51.1.4.2604130.1", "Sealion 7 family: BYD's own version");
        eq(CarId.software(false, "9.9", "51.1.4.2604130.1"), "51.1.4.2604130.1", "Sealion 7 family: the classic one is not looked at");
        eq(CarId.software(false, "", ""), "", "Sealion 7 family, car silent");
        eq(CarId.software(true, "D50F-13.1.32", ""), "D50F-13.1.32", "Sealion 5: its own version");
        eq(CarId.software(true, "D50F-13.1.32", "SOC-1"), "D50F-13.1.32", "Sealion 5: its own version first");
        eq(CarId.software(true, "", "SOC-1"), "SOC-1", "Sealion 5 without one: the other, as the report does");
        eq(CarId.software(true, null, null), "", "Sealion 5, car silent");
        eq(CarId.softwareChange(CarId.software(true, "D50F-13.1.32", ""), CarId.software(true, "D50F-13.1.40", "")),
                "BYD software changed: D50F-13.1.32 -> D50F-13.1.40", "Sealion 5 OTA: event");

        if (fails > 0) {
            System.out.println("CarIdTest: " + fails + " FAIL");
            System.exit(1);
        }
        System.out.println("CarIdTest: all passed");
    }

    private static void eq(Object got, Object want, String what) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
        }
    }
}
