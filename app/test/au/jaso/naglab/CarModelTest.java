package au.jaso.naglab;

/** Which car it is, and so which battery it has: read off BYD's own software version. */
public final class CarModelTest {
    private static int fails, passes;

    public static void main(String[] a) {
        // Shark 6 (discussion #57, an Australian Premium).
        eq(CarModel.of("56.1.2.2608110.1"), CarModel.SHARK_6);
        eq(CarModel.of("56.2.0.2703050.1"), CarModel.SHARK_6);      // a later update keeps its line number

        // Sealion 7: every version seen so far, Australia and Europe.
        for (String fw : new String[]{"51.1.4.2604130.1", "51.1.4.2609200.1", "51.1.4.2606030.1", "51.1.4.2602270.1"}) {
            eq(CarModel.of(fw), CarModel.SEALION_7);
        }

        // Anything else is taken for the car the app was built on.
        eq(CarModel.of(""), CarModel.SEALION_7);                    // the car wouldn't say
        eq(CarModel.of(null), CarModel.SEALION_7);
        eq(CarModel.of("SOC_260811_S"), CarModel.SEALION_7);        // Android's build name, not BYD's version
        eq(CarModel.of("156.1.2.2608110.1"), CarModel.SEALION_7);   // 56 has to be the whole first number
        eq(CarModel.of("5.6.1.2608110.1"), CarModel.SEALION_7);
        eq(CarModel.of("56"), CarModel.SEALION_7);
        eq(CarModel.of("49.1.2.2511156.1"), CarModel.SEALION_7);    // another BYD line: not known, not guessed

        // The batteries they were sold with.
        eq(CarModel.SHARK_6.pack(), 29.58f);
        eq(CarModel.SHARK_6.biggestPack(), 29.58f);
        eq(CarModel.SHARK_6.onePack(), true);
        eq(CarModel.SHARK_6.hybrid, true);
        eq(CarModel.SHARK_6.name, "Shark 6");
        eq(CarModel.SEALION_7.pack(), 82.56f);
        eq(CarModel.SEALION_7.biggestPack(), 91.3f);
        eq(CarModel.SEALION_7.onePack(), false);
        eq(CarModel.SEALION_7.hybrid, false);
        eq(CarModel.SEALION_7.name, "Sealion 7");
        // As the car report writes them, and the same two figures the rest of the app works with.
        eq(CarModel.SHARK_6.sizes(), "29.58");
        eq(CarModel.SEALION_7.sizes(), "82.56 or 91.3");
        eq(Trips.PACK_STD, 82.56f);
        eq(Trips.PACK_BIG, 91.3f);

        // Drive mode per driver is set on both cars. On the Shark 6 only the reading differs
        // (driveModes); Peter's Shark took Normal, Eco and Sport from driver profiles
        // (discussion #57, 16 Dec, again on 22 Dec). It was switched off once by mistake (18 Dec).
        eq(CarModel.SHARK_6.setsDriveMode, true);
        eq(CarModel.SEALION_7.setsDriveMode, true);

        // No car to ask on this computer: nothing read, so the Sealion 7.
        eq(CarModel.firmware(), "");
        eq(CarModel.now(), CarModel.SEALION_7);

        System.out.println("CarModelTest: " + passes + " passed, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }

    private static void eq(Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) {
            passes++;
        } else {
            fails++;
            System.out.println("FAIL got " + got + " want " + want);
        }
    }
}
