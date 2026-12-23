package au.jaso.naglab;

/**
 * D63 6YC923/MC7C4Z: exp24 went on kosmos's Sealion 5 with the in-app update, but no
 * MY_PACKAGE_REPLACED reached the app, so the running watchdog kept exp23's script and the boot
 * hook never got into Android's list. The service has to hand the helper the new version itself.
 */
public final class HelperHandoffTest {
    private static int fails;

    public static void main(String[] a) {
        // fresh install / first build with this check: nothing handed yet -> due
        eq(HelperHandoff.due(0, 0, 141), true, "never handed: due");
        // same version already handed: not due
        eq(HelperHandoff.due(141, 0, 141), false, "handed this version: not due");
        // updated since the last hand-off: due, whatever the tries said for the old one
        eq(HelperHandoff.due(140, 0, 141), true, "older version handed: due");
        // downgrade (test build back to a release) still needs the matching script
        eq(HelperHandoff.due(142, 0, 141), true, "newer version handed (downgrade): due");
        // failed tries for this version: keep trying, but stop after MAX_TRIES (debugging off)
        eq(HelperHandoff.due(140, HelperHandoff.MAX_TRIES - 1, 141), true, "tries left: due");
        eq(HelperHandoff.due(140, HelperHandoff.MAX_TRIES, 141), false, "out of tries: not due");

        // the tries count belongs to one version: a new version starts again at 0
        eq(HelperHandoff.triesFor(141, 141, 2), 2, "same version keeps its tries");
        eq(HelperHandoff.triesFor(141, 142, 3), 0, "new version: tries back to 0");

        if (fails > 0) {
            System.out.println("HelperHandoffTest: " + fails + " FAIL");
            System.exit(1);
        }
        System.out.println("HelperHandoffTest: all passed");
    }

    private static void eq(Object got, Object want, String what) {
        if (!String.valueOf(got).equals(String.valueOf(want))) {
            fails++;
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
        }
    }
}
