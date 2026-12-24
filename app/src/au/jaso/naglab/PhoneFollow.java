package au.jaso.naglab;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One phone switch (#50): plan it, ask the car, look again after 8 s. Pure Java; the car is behind
 * Car (PhoneClient), so a report's sequence can be replayed on the computer (PhoneFollowTest).
 *
 * When the car lists the phones but can't say who is connected, that is "not known", not "not
 * connected": only the favourite is set, and the summary says the car didn't say.
 *
 * Besides the one summary line, each switch writes LOG lines: what the car answered to each
 * command, and every paired phone at 0, 8 and 20 s (its role, last 4 of its address, connected,
 * favourite), so "the chosen phone never connected" and "the other came back" differ.
 *
 * A phone is named by its role only: "driver 1's phone", "driver 2's phone" or "other phone N".
 * Its Bluetooth name is never written anywhere (these lines go to logcat, the event log and the
 * car report, and reports promise no names): not even inside the car's own answers, which are
 * scrubbed of every paired phone's name before they are logged.
 */
final class PhoneFollow {
    private PhoneFollow() {
    }

    /** Starts every detail line; the car report lists these in its phone section. */
    static final String LOG = "phone look #";
    /** exp20 started its lines with this and put the phone's name in them: dropped from the event log. */
    static final String OLD_LOG = "phone log #";
    /** Numbers the switches this app run: their looks overlap when two come close together. */
    private static final AtomicInteger switches = new AtomicInteger();

    /** What the car answered to one command: whether it counts as done, and exactly what came back. */
    static final class Reply {
        final boolean ok;
        final String raw;

        Reply(boolean ok, String raw) {
            this.ok = ok;
            this.raw = raw;
        }
    }

    /** The car's phone service. Blocking. */
    interface Car {
        /** null when every command is there, else what's missing */
        String missing();

        /** null if the car didn't answer */
        List<PhonePlan.Phone> phones();

        /** false: the last phones() couldn't ask who is connected, so its y/n means nothing */
        boolean onlineKnown();

        /** false: the car's own id for this phone is gone, nothing can be asked about it */
        boolean knows(PhonePlan.Phone p);

        Reply setFavorite(PhonePlan.Phone p);

        Reply connect(PhonePlan.Phone p);

        Reply disconnectOthers(PhonePlan.Phone p);

        void disconnect();
    }

    interface Sleeper {
        void sleep(long ms);
    }

    interface Log {
        void line(String s);
    }

    /** Names each phone by its role, the same way through one switch. */
    static final class Roles {
        private final String one, two;
        private final java.util.Map<String, Integer> others = new java.util.HashMap<>();
        private final java.util.Set<String> names = new java.util.HashSet<>();

        Roles(String one, String two) {
            this.one = norm(one);
            this.two = norm(two);
        }

        private static String norm(String mac) {
            return mac == null ? null : mac.trim().toUpperCase(Locale.ROOT);
        }

        /** "driver 1's phone", "driver 2's phone" or "other phone N", N by first sight this switch. */
        String of(String mac) {
            String m = norm(mac);
            if (m != null && m.equals(one)) return "driver 1's phone";
            if (m != null && m.equals(two)) return "driver 2's phone";
            Integer n = others.get(m);
            if (n == null) others.put(m, n = others.size() + 1);
            return "other phone " + n;
        }

        /** Remembers the names in a look so they can be scrubbed out of anything the car says. */
        void saw(List<PhonePlan.Phone> phones) {
            if (phones != null) for (PhonePlan.Phone p : phones) names.add(p.name);
        }

        /** s with every seen phone name, and every word of it, taken out; addresses too. */
        String scrub(String s) {
            if (s == null) return null;
            String out = s.replaceAll("(?:[0-9A-Fa-f]{2}[:_-]){5}[0-9A-Fa-f]{2}", "(address)");
            for (String n : names) {
                if (n == null || n.trim().isEmpty()) continue;
                out = out.replace(n, "(name)");
                for (String w : n.split("[\\s'\u2019\"._,()-]+")) {
                    if (w.length() >= 2) out = out.replaceAll("(?i)" + java.util.regex.Pattern.quote(w), "(name)");
                }
            }
            return out;
        }
    }

    /** One look at the car's phones. */
    private static final class Look {
        final List<PhonePlan.Phone> phones;
        final boolean onlineKnown;

        Look(List<PhonePlan.Phone> phones, boolean onlineKnown) {
            this.phones = phones;
            this.onlineKnown = onlineKnown;
        }

        static Look at(Car car, Roles roles) {
            List<PhonePlan.Phone> p = car.phones();
            roles.saw(p);
            return new Look(p, car.onlineKnown());
        }

        /** A look taken only for the log: it failing must not change what the switch does. */
        static Look forLog(Car car, Roles roles) {
            try {
                return at(car, roles);
            } catch (RuntimeException e) {
                return new Look(null, false);
            }
        }
    }

    /**
     * Blocks for 20 s.
     *
     * @param one  driver 1's phone (address), or null
     * @param two  driver 2's phone (address), or null
     * @param done run once, when the next switch may start: at once if nothing was asked, else
     *             after 8 s. The 20 s look happens after it.
     */
    static void run(Car car, String mac, String one, String two, int driver, String why, Sleeper sleeper,
                    Log log, Runnable done) {
        final int id = switches.incrementAndGet();
        final Roles roles = new Roles(one, two);
        String head = "phone for driver " + driver + " (" + why + "): ";
        boolean released = false;
        try {
            boolean look = false, asked = false;
            String line;
            Look eight = null;
            try {
                String miss = car.missing();
                if (miss != null) {
                    line = head + miss;
                } else {
                    look = true;
                    Look first = Look.at(car, roles);
                    PhonePlan.Plan p = PhonePlan.plan(first.phones, mac, first.onlineKnown);
                    String tag = LOG + id + " driver " + driver + " (" + why + "), chose " + roles.of(mac) + " " + tail(mac) + ": ";
                    if (p.step != PhonePlan.Step.PREFER) {
                        line = head + p.words();
                        log.line(tag + "nothing asked (" + p.step + ")");
                        phones(log, id, "0s", first, roles);
                    } else {
                        asked = true;
                        String did = prefer(car, p, tag, log, roles);
                        phones(log, id, "0s", Look.forLog(car, roles), roles);
                        sleeper.sleep(8000);   // Bluetooth takes a few seconds to move
                        eight = Look.at(car, roles);
                        Boolean on = PhonePlan.landed(eight.phones, mac, eight.onlineKnown);
                        // can't tell is never a failure: no answer, or no list of who is connected
                        line = head + did + "; after 8 s " + (on == null
                                ? (eight.phones == null ? "the car didn't say" : "the car didn't say who is connected")
                                : on ? "their phone is the one connected" : "their phone is NOT the only one connected");
                    }
                }
            } catch (RuntimeException e) {
                look = false;
                // only the kind of failure: a message could carry a phone's name
                line = "phone for driver " + driver + " (" + why + ") stopped: " + e.getClass().getName();
            }
            log.line(line);
            if (!asked) {
                released = true;
                done.run();
                if (!look) return;
                sleeper.sleep(8000);
                eight = Look.forLog(car, roles);
            }
            if (eight != null) phones(log, id, "8s", eight, roles);
            if (!released) {
                released = true;
                done.run();
            }
            if (!look) return;
            sleeper.sleep(12_000);
            phones(log, id, "20s", Look.forLog(car, roles), roles);
        } finally {
            if (!released) done.run();
            car.disconnect();
        }
    }

    /** Every paired phone on its own line, by role. */
    private static void phones(Log log, int id, String at, Look l, Roles roles) {
        int latest = switches.get();
        String tag = LOG + id + " " + at + (latest == id ? "" : " (#" + latest + " started since)") + ": ";
        if (l.phones == null) {
            log.line(tag + "the car didn't say");
            return;
        }
        if (l.phones.isEmpty()) log.line(tag + "no paired phones listed");
        for (PhonePlan.Phone p : l.phones) {
            log.line(tag + roles.of(p.mac) + " " + tail(p.mac) + " connected "
                    + (l.onlineKnown ? yn(p.online) : "?") + " favourite " + yn(p.favourite));
        }
    }

    private static String yn(boolean b) {
        return b ? "y" : "n";
    }

    /** The last 4 characters of the address, colons aside. */
    static String tail(String mac) {
        String s = mac.replace(":", "").toUpperCase(Locale.ROOT);
        return s.substring(Math.max(0, s.length() - 4));
    }

    /** Carry out a PREFER plan. Returns words for the summary line (no names or addresses). */
    private static String prefer(Car car, PhonePlan.Plan p, String tag, Log log, Roles roles) {
        if (!car.knows(p.phone)) {
            log.line(tag + "nothing asked (lost the car's id)");
            return "lost the car's id for the phone";
        }
        Reply fav = car.setFavorite(p.phone);
        Reply con = p.connect ? car.connect(p.phone) : null;
        Reply drop = p.dropOthers ? car.disconnectOthers(p.phone) : null;
        log.line(tag + roles.scrub("setFavorite=" + raw(fav) + " connect=" + raw(con) + " disconnectOthers=" + raw(drop)));
        return "favourite " + (fav.ok ? "set" : "refused")
                + (p.onlineKnown ? "" : ", nothing connected or dropped (the car didn't say who is connected)")
                + (con == null ? "" : ", connect " + (con.ok ? "asked" : "refused"))
                + (drop == null ? "" : ", other phone " + (drop.ok ? "dropped" : "not dropped"));
    }

    private static String raw(Reply r) {
        return r == null ? "not asked" : r.raw;
    }
}
