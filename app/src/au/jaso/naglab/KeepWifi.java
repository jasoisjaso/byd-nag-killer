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
    /** For the first QUICK_FOR_MS of that look, look every QUICK_MS: Android Auto's link can show
     *  a few seconds after the car drops Wi-Fi, and a 15 s wait then felt long (#53, Germany). */
    static final long QUICK_MS = 3_000L, QUICK_FOR_MS = 30_000L;

    /** Open connections between the car and a phone on the car's own hotspot or a direct link
     *  (asked through the car's debugging). Measured on the owner's car (16 Dec): wireless
     *  CarPlay holds 3 (ports 7000/5001/6031 over the hotspot's fe80:: link) and they close
     *  within 3 s of CarPlay ending. The hotspot's neighbour table is no good for this: it keeps
     *  a phone REACHABLE for up to 30 min (base_reachable_time 1800000), and `ip link` is
     *  refused to the shell on this car. */
    /** 0.10.14 found the phone only from open connections, and on an Android Auto car (#54,
     *  Germany, fw 2606030) it stopped switching Wi-Fi on at all, where 0.10.13's `ip link`
     *  check had worked. Likely why: 0.10.14 only matched " 192.168.43.x", and a Java app's
     *  connection is listed as "[::ffff:192.168.43.x]" (seen on the owner's car, 16 Dec). So ask
     *  all three and decide in look(): open connections when the car lets us list them (ss
     *  falls back to /proc/net when netlink is refused, so it reads on the owner's car), the links
     *  being up when it doesn't. */
    /** The car's own hotspot / direct links (not wlan0, the car's Wi-Fi to home). */
    static final String IFACES = "(wlan[1-9]|swlan[0-9]|ap[0-9]|softap[0-9]|p2p[^ :]*)";
    /** Addresses: the same links (wlan0 is the car's own Wi-Fi: its connections are never a phone). */
    static final String ADDR_IFACES = IFACES;
    /** The whole list, loopback dropped. Never cut it short: the car has ~60 connections of its
     *  own (QNX links) and IPv6 ones, CarPlay's included, come last (0.10.16-exp1 first try cut
     *  at 60 lines and missed CarPlay on the owner's car). */
    static final String PROBE = "echo '#ss'; ss -tn state established 2>&1 | grep -v '127\\.0\\.0\\.1';"
            + " echo '#addr'; ip -o -4 addr show 2>&1;"
            + " echo '#link'; ip link show 2>&1 | grep -E '" + IFACES + "' ; true";

    /** Wireless Android Auto's port. */
    static final String AA_PORT = ":5288";

    /** What one PROBE said. */
    static final class Look {
        boolean ssWorks, linkUp;
        int conns;
        final java.util.List<String> nets = new java.util.ArrayList<>();
        final java.util.List<String> links = new java.util.ArrayList<>();

        /** A phone is connected: open connections when the car lists them, else a link up. */
        boolean phone() {
            return conns > 0 || (!ssWorks && linkUp);
        }

        @Override
        public String toString() {
            return "conns " + (ssWorks ? String.valueOf(conns) : "unreadable") + ", hotspot " + (nets.isEmpty() ? "none" : nets)
                    + ", links up " + (links.isEmpty() ? "none" : links);
        }
    }

    private static final java.util.regex.Pattern IFACE = java.util.regex.Pattern.compile("^\\d+:\\s+" + IFACES + "[:@\\s]");
    private static final java.util.regex.Pattern ADDR = java.util.regex.Pattern.compile("^\\d+:\\s+" + ADDR_IFACES + "[:@\\s]");

    static Look look(String out) {
        Look l = new Look();
        if (out == null) return l;
        String part = "";
        java.util.List<String> ss = new java.util.ArrayList<>();
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.startsWith("#")) {
                part = t;
                continue;
            }
            if (t.isEmpty()) continue;
            if (part.equals("#ss")) {
                if (t.startsWith("Recv-Q")) l.ssWorks = true;
                else ss.add(" " + t);
            } else if (part.equals("#addr")) {
                java.util.regex.Matcher m = ADDR.matcher(t);
                int i = t.indexOf(" inet ");
                if (m.find() && i > 0) {
                    String ip = t.substring(i + 6).trim();
                    int slash = ip.indexOf('/');
                    if (slash > 0) ip = ip.substring(0, slash);
                    int dot = ip.lastIndexOf('.');
                    if (dot > 0) l.nets.add(ip.substring(0, dot + 1));
                }
            } else if (part.equals("#link")) {
                java.util.regex.Matcher m = IFACE.matcher(t);
                if (m.find() && (t.contains(",UP") || t.contains("<UP") || t.contains("state UP"))) {
                    l.linkUp = true;
                    l.links.add(m.group(1));
                }
            }
        }
        for (String c : ss) {
            boolean hit = c.contains("fe80::") || c.contains(AA_PORT + " ") || c.endsWith(AA_PORT);
            // " 192.168.43.x" or, from Java apps like Android Auto, "[::ffff:192.168.43.x]"
            for (String n : l.nets) hit |= c.contains(" " + n) || c.contains(":" + n);
            if (hit) l.conns++;
        }
        return l;
    }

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
        long looked = now - lookSince;
        if (looked < QUICK_FOR_MS) return QUICK_MS;
        if (looked < LOOK_MS) return POLL_MS;
        // Done looking. Forget when this look began: a later off is a new look (#53, 21 Dec:
        // a stale start time made the next morning's first look give up straight away).
        lookSince = 0;
        return IDLE;
    }

    /** Answer from nudge(): no phone and nothing owed. Say nothing, look again at the next nudge. */
    static final long QUIET = -4;
    /** While the car is on and Wi-Fi is off, look this often even if Android never said it went
     *  off (#53: Wi-Fi already off when Android Auto connected, after a night asleep). */
    static final long NUDGE_MS = 60_000L;

    /**
     * A look nobody asked for: Wi-Fi is off and the car is on, but no "Wi-Fi went off" came. A
     * phone (or a phone that had it and went) is handled like any look; with neither, QUIET, and
     * no 2-minute look is started, so an owner who switched Wi-Fi off costs one look a minute.
     */
    synchronized long nudge(long now, boolean phone) {
        if (phone || taken) return decide(now, phone);
        return QUIET;
    }

    /** One line for the car report: what this remembers right now. */
    synchronized String state(long now) {
        long last = sent.isEmpty() ? -1 : now - sent.peekLast();
        return "switch-ons counted " + sent.size()
                + (last < 0 ? "" : " (last " + last / 1000 + " s ago)")
                + (gaveUp ? ", gave up for this drive" : "")
                + (taken ? ", phone had it" + (goneSince > 0 ? ", gone " + (now - goneSince) / 1000 + " s" : "") : "")
                + (lookSince > 0 ? ", looking for " + (now - lookSince) / 1000 + " s" : "");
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
    static boolean phoneLinked(String resumedLine, Look look) {
        return AutoOpen.phoneOnScreen(resumedLine) || (look != null && look.phone());
    }
}
