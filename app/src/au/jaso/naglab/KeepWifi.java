package au.jaso.naglab;

import java.util.ArrayDeque;

/**
 * "Keep Wi-Fi on" (issue #18, PR #19 by @m1ckyb): wireless CarPlay and Android Auto switch the
 * car's Wi-Fi off; this switches it back on. The rules are here; the Wi-Fi state and the
 * debugging connection are NagService's.
 *
 * What it can't do: tell the owner switching Wi-Fi off by hand while a phone is connected from
 * the phone taking the radio. Both look the same, so both get switched back on. With no phone
 * connected a Wi-Fi that's off is left off.
 */
final class KeepWifi {

    /** The shortest time between two switch-ons. An off inside it is looked at again when it ends. */
    static final long GAP_MS = 15_000L;
    /** Switched on this many times inside WINDOW_MS and off again each time: the car wants it
     *  off (the phone link needs the radio). Stop until the next car start, don't fight it. */
    static final int MAX_IN_WINDOW = 4;
    static final long WINDOW_MS = 10 * 60_000L;

    /** Answers from next(): go now, or stop for this drive. Anything above 0 is a wait in ms. */
    static final long GO = 0, GIVE_UP = -1;

    /** Lists the network links a phone connection brings up (asked through the car's debugging). */
    static final String LINKS = "ip link show | grep -E '(p2p-wlan|ap0|wlan1).*UP' || true";

    private final ArrayDeque<Long> sent = new ArrayDeque<>();
    private boolean gaveUp;

    /** Wi-Fi is off: switch it on now (GO), ask again in this many ms, or leave it (GIVE_UP). */
    synchronized long next(long now) {
        if (gaveUp) return GIVE_UP;
        while (!sent.isEmpty() && now - sent.peekFirst() >= WINDOW_MS) sent.pollFirst();
        if (sent.size() >= MAX_IN_WINDOW) {
            gaveUp = true;
            return GIVE_UP;
        }
        if (!sent.isEmpty() && now - sent.peekLast() < GAP_MS) return GAP_MS - (now - sent.peekLast());
        return GO;
    }

    /** Wi-Fi was switched back on just now. */
    synchronized void switchedOn(long now) {
        sent.addLast(now);
    }

    /** The car went off: the next drive starts from nothing. */
    synchronized void reset() {
        sent.clear();
        gaveUp = false;
    }

    /** A phone is connected: CarPlay or Android Auto is what's on the screen, or one of the
     *  links a phone connection uses is up. */
    static boolean phoneLinked(String resumedLine, String links) {
        return AutoOpen.phoneOnScreen(resumedLine) || (links != null && !links.trim().isEmpty());
    }
}
