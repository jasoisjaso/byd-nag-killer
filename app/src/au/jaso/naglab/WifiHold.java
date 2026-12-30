package au.jaso.naglab;

/**
 * Hands off the car's Wi-Fi while a phone is being moved onto CarPlay or Android Auto (#50). Both
 * start over the car's own hotspot, on the same radio. In both of steadyau's tries (TDAD4D,
 * DC64DU, 30 Dec) the app switched Wi-Fi on, or asked it to join a network, 3 to 15 s after asking
 * for the phone, and the link never came up. That the one broke the other is a guess; waiting a
 * minute costs nothing.
 *
 * Only a time, so nothing has to remember to let go. Any thread. No Android, for the tests.
 */
final class WifiHold {
    /** A link can take most of a minute (PhoneFollow.COME_S). */
    static final long HOLD_MS = 75_000L;
    private long until;

    synchronized void hold(long now) {
        until = now + HOLD_MS;
    }

    /** How long Wi-Fi is still to be left alone, 0 = go ahead. */
    synchronized long left(long now) {
        return Math.max(0, until - now);
    }

    /** The car went off: the next start owes nothing. */
    synchronized void reset() {
        until = 0;
    }
}
