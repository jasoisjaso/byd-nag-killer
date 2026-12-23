package au.jaso.naglab;

/**
 * Whether the service should hand the background helper (watchdog) this app version's script.
 *
 * After an update a watchdog that is already running keeps the OLD script until someone runs
 * HelperSetup again. BootReceiver does that on MY_PACKAGE_REPLACED, but on a Sealion 5 (D63,
 * 6YC923/MC7C4Z, exp24) that broadcast never came after the in-app update, so exp24's boot hook
 * never reached the car. So the service checks once per version as well: HelperSetup is
 * idempotent (HelperScript.ensure leaves a watchdog alone when the script is the same), so doing
 * it twice is harmless. Debugging off = the local ADB connect fails, so stop after MAX_TRIES for
 * that version instead of trying at every start.
 *
 * Pure (no Android), so it can be unit-tested.
 */
final class HelperHandoff {
    static final int MAX_TRIES = 3;

    private HelperHandoff() {
    }

    /** handed = version code last handed over OK (0 = never), tries = failed tries for now. */
    static boolean due(long handed, int tries, long now) {
        return handed != now && tries < MAX_TRIES;
    }

    /** Failed tries are counted per version: a different version starts again at 0. */
    static int triesFor(long triedVersion, long now, int tries) {
        return triedVersion == now ? tries : 0;
    }
}
