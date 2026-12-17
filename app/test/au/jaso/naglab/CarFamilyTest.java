package au.jaso.naglab;

/** Report-only mode: the app may only change the car on the Sealion 7 software family. */
public final class CarFamilyTest {
    private static int fails, passes;

    public static void main(String[] a) {
        // Cars it's confirmed on: AU + EU Sealion 7, Shark 6 all report DX_BYD_AUTO on API 30.
        eq(CarFamily.known("DX_BYD_AUTO", 30), true);
        // Other BYD software families stay read-only.
        eq(CarFamily.known("DX_BYD_AUTO", 31), false);      // same name, newer Android: not seen yet
        eq(CarFamily.known("msmnile_gvmq", 30), false);     // ro.build.product, not Build.PRODUCT
        eq(CarFamily.known("DiLink5.0", 31), false);         // CN DiLink 5.0 (Android 12)
        eq(CarFamily.known("IVI", 33), false);               // DiLink 5.1 (Android 13)
        eq(CarFamily.known("dx_byd_auto", 30), false);       // exact match only
        eq(CarFamily.known(null, 30), false);
        eq(CarFamily.known("", 29), false);                  // DiLink 3 (Android 10)

        // Writes need both the family and the numbers read from the car itself.
        eq(CarFamily.writesAllowed(true, "DX_BYD_AUTO", 30), true);
        eq(CarFamily.writesAllowed(false, "DX_BYD_AUTO", 30), false);   // built-in AU numbers
        eq(CarFamily.writesAllowed(true, "IVI", 33), false);

        // What counts as a read. Every command the app sends that isn't one of these is a write.
        eq(CarFamily.isRead("getCpdStatus"), true);
        eq(CarFamily.isRead("isSupport"), true);
        eq(CarFamily.isRead("hasMessage"), true);
        eq(CarFamily.isRead("queryFatigue"), true);
        eq(CarFamily.isRead("setCpdStatus"), false);
        eq(CarFamily.isRead("resetSeatParamsDriver"), false);
        eq(CarFamily.isRead("saveSeatParamsAllDriver"), false);
        eq(CarFamily.isRead("turnRearviewMirror"), false);
        eq(CarFamily.isRead("getter"), false);       // "get" then lower case: not a getter name
        eq(CarFamily.isRead("get"), false);
        eq(CarFamily.isRead("issue"), false);
        eq(CarFamily.isRead(null), false);
        eq(CarFamily.isRead(""), false);

        // Platform lines: car-like names only.
        eq(CarFamily.carLike("ts-framework.jar"), true);
        eq(CarFamily.carLike("bydauto"), true);
        eq(CarFamily.carLike("com.ts.car.dcm"), true);
        eq(CarFamily.carLike("android.car.ICar"), true);
        eq(CarFamily.carLike("vehicle"), true);
        eq(CarFamily.carLike("wifi"), false);
        eq(CarFamily.carLike("framework.jar"), false);
        eq(CarFamily.carLike(null), false);
        // Report line says which way it went and why.
        eq(CarFamily.reportLine(true, "DX_BYD_AUTO", 30).startsWith("allowed"), true);
        eq(CarFamily.reportLine(true, "IVI", 33), "BLOCKED, read only: not the Sealion 7 family (IVI, API 33)");
        eq(CarFamily.reportLine(false, "DX_BYD_AUTO", 30), "BLOCKED, read only: couldn't read this car's command numbers");

        System.out.println("CarFamilyTest: " + passes + " passed, " + fails + " failed");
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
