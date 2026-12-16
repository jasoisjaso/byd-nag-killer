package au.jaso.naglab;

import java.util.ArrayDeque;

/**
 * "Keep Wi-Fi on" (issue #18, PR #19 by @m1ckyb): wireless CarPlay and Android Auto switch the
 * car's Wi-Fi off; this switches it back on. The rules are here; the Wi-Fi state and the
 * debugging connection are NagService's.
 *
 * When the phone goes (CarPlay/Android Auto ended), a Wi-Fi it left off is switched back on
 * after SETTLE_MS, even if switching on during the session was given up (#54).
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

    /** Answers from decide(): Wi-Fi is off and no phone has been seen this time, leave it (IDLE);
     *  the phone that took it has gone, switch it back on (RESTORE). */
    static final long IDLE = -2, RESTORE = -3;
    /** How often to look while Wi-Fi is off and a phone has it (or may be about to). */
    static final long POLL_MS = 15_000L;
    /** The phone has to be gone this long before Wi-Fi goes back on (a phone reconnecting, a
     *  screen change). */
    static final long SETTLE_MS = 10_000L;
    /** Wi-Fi off with no phone in sight: keep looking this long for one before leaving it off
     *  (the car can switch Wi-Fi off a moment before the phone link shows). */
    static final long LOOK_MS = 2 * 60_000L;

    /** Open connections between the car and a phone on the car's own hotspot or a direct link
     *  (asked through the car's debugging). Measured on the owner's car (16 Dec): wireless
     *  CarPlay holds 3 (ports 7000/5001/6031 over the hotspot's fe80:: link) and they close
     *  within 3 s of CarPlay ending. The hotspot's neighbour table is no good for this: it keeps
     *  a phone REACHABLE for up to 30 min (base_reachable_time 1800000), and `ip link` is
     *  refused to the shell on this car. */
    static final String LINKS = "for p in $(ip -o -4 addr show 2>/dev/null | grep -E ' (wlan1|ap0|p2p[^ ]*) '"
            + " | sed -n 's/.* inet \\([0-9]*\\.[0-9]*\\.[0-9]*\\)\\.[0-9]*\\/.*/\\1/p');"
            + " do ss -tn state established 2>/dev/null | grep -F \" $p.\"; done;"
            + " ss -tn state established 2>/dev/null | grep -F 'fe80::' || true";

    /** Switch on, then ask for a scan: Android 11 doesn't always look for the home network again
     *  on its own after being switched on from the shell (#54). */
    static final String SWITCH_ON = "cmd wifi set-wifi-enabled enabled 2>&1; sleep 3; cmd wifi start-scan 2>&1";

    private final ArrayDeque<Long> sent = new ArrayDeque<>();
    private boolean gaveUp;
    /** A phone was connected while Wi-Fi was off: put Wi-Fi back when it's gone (#54). */
    private boolean taken;
    private long goneSince, lookSince;

    /**
     * Wi-Fi is off and we've just asked whether a phone is connected. GO = switch on now (phone
     * still there: the old #18 behaviour), RESTORE = the phone that had it has gone, switch on,
     * IDLE = no phone, leave it off, anything above 0 = look again in this many ms.
     */
    synchronized long decide(long now, boolean phone) {
        if (phone) {
            taken = true;
            goneSince = 0;
            lookSince = 0;
            long n = next(now);
            return n == GIVE_UP ? POLL_MS : n;   // given up for the drive: still watch for the end
        }
        if (taken) {
            if (goneSince == 0) goneSince = now;
            long left = SETTLE_MS - (now - goneSince);
            if (left > 0) return left;
            taken = false;
            goneSince = 0;
            return RESTORE;
        }
        if (lookSince == 0) lookSince = now;
        return now - lookSince < LOOK_MS ? POLL_MS : IDLE;
    }

    /** Wi-Fi was seen on: nothing is owed. */
    synchronized void wifiOn() {
        taken = false;
        goneSince = 0;
        lookSince = 0;
    }

    synchronized boolean gaveUp() {
        return gaveUp;
    }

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
        taken = false;
        goneSince = 0;
        lookSince = 0;
    }

    /** A phone is connected: CarPlay or Android Auto is what's on the screen, or one of the
     *  links a phone connection uses is up. */
    static boolean phoneLinked(String resumedLine, String links) {
        return AutoOpen.phoneOnScreen(resumedLine) || (links != null && !links.trim().isEmpty());
    }
}
