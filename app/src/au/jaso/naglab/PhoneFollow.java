package au.jaso.naglab;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One phone switch (#50): plan it, ask the car, look again after 8 s. Pure Java; the car is behind
 * Car (PhoneClient), so a report's sequence can be replayed on the computer (PhoneFollowTest).
 *
 * Besides the one summary line, each switch writes LOG lines: what the car answered to each
 * command, and every paired phone at 0, 8 and 20 s (short name, last 4 of its address,
 * connected, favourite), so "the chosen phone never connected" and "the other came back" differ.
 */
final class PhoneFollow {
    private PhoneFollow() {
    }

    /** Starts every detail line; the car report lists these in its phone section. */
    static final String LOG = "phone log #";
    private static final int NAME_MAX = 12;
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

    /** One look at the car's phones. */
    private static final class Look {
        final List<PhonePlan.Phone> phones;
        final boolean onlineKnown;

        Look(List<PhonePlan.Phone> phones, boolean onlineKnown) {
            this.phones = phones;
            this.onlineKnown = onlineKnown;
        }

        static Look at(Car car) {
            List<PhonePlan.Phone> p = car.phones();
            return new Look(p, car.onlineKnown());
        }

        /** A look taken only for the log: it failing must not change what the switch does. */
        static Look forLog(Car car) {
            try {
                return at(car);
            } catch (RuntimeException e) {
                return new Look(null, false);
            }
        }
    }

    /**
     * Blocks for 20 s.
     *
     * @param done run once, when the next switch may start: at once if nothing was asked, else
     *             after 8 s. The 20 s look happens after it.
     */
    static void run(Car car, String mac, int driver, String why, Sleeper sleeper, Log log, Runnable done) {
        final int id = switches.incrementAndGet();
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
                    Look first = Look.at(car);
                    PhonePlan.Plan p = PhonePlan.plan(first.phones, mac);
                    String tag = LOG + id + " driver " + driver + " (" + why + "), chose " + tail(mac) + ": ";
                    if (p.step != PhonePlan.Step.PREFER) {
                        line = head + p.words();
                        log.line(tag + "nothing asked (" + p.step + ")");
                        phones(log, id, "0s", first);
                    } else {
                        asked = true;
                        String did = prefer(car, p, tag, log);
                        phones(log, id, "0s", Look.forLog(car));
                        sleeper.sleep(8000);   // Bluetooth takes a few seconds to move
                        eight = Look.at(car);
                        Boolean on = PhonePlan.landed(eight.phones, mac);
                        line = head + did + "; after 8 s " + (on == null ? "the car didn't say"
                                : on ? "their phone is the one connected" : "their phone is NOT the only one connected");
                    }
                }
            } catch (RuntimeException e) {
                look = false;
                line = "phone for driver " + driver + " (" + why + ") stopped: " + e;
            }
            log.line(line);
            if (!asked) {
                released = true;
                done.run();
                if (!look) return;
                sleeper.sleep(8000);
                eight = Look.forLog(car);
            }
            if (eight != null) phones(log, id, "8s", eight);
            if (!released) {
                released = true;
                done.run();
            }
            if (!look) return;
            sleeper.sleep(12_000);
            phones(log, id, "20s", Look.forLog(car));
        } finally {
            if (!released) done.run();
            car.disconnect();
        }
    }

    /** Every paired phone on its own line. */
    private static void phones(Log log, int id, String at, Look l) {
        int latest = switches.get();
        String tag = LOG + id + " " + at + (latest == id ? "" : " (#" + latest + " started since)") + ": ";
        if (l.phones == null) {
            log.line(tag + "the car didn't say");
            return;
        }
        if (l.phones.isEmpty()) log.line(tag + "no paired phones listed");
        for (PhonePlan.Phone p : l.phones) {
            log.line(tag + shortName(p.name) + " " + tail(p.mac) + " connected "
                    + (l.onlineKnown ? yn(p.online) : "?") + " favourite " + yn(p.favourite));
        }
    }

    private static String yn(boolean b) {
        return b ? "y" : "n";
    }

    static String shortName(String name) {
        String s = name.replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "(no name)";
        return s.length() <= NAME_MAX ? s : s.substring(0, NAME_MAX).trim();
    }

    /** The last 4 characters of the address, colons aside. */
    static String tail(String mac) {
        String s = mac.replace(":", "").toUpperCase(Locale.ROOT);
        return s.substring(Math.max(0, s.length() - 4));
    }

    /** Carry out a PREFER plan. Returns words for the summary line (no names or addresses). */
    private static String prefer(Car car, PhonePlan.Plan p, String tag, Log log) {
        if (!car.knows(p.phone)) {
            log.line(tag + "nothing asked (lost the car's id)");
            return "lost the car's id for the phone";
        }
        Reply fav = car.setFavorite(p.phone);
        Reply con = p.connect ? car.connect(p.phone) : null;
        Reply drop = p.dropOthers ? car.disconnectOthers(p.phone) : null;
        log.line(tag + "setFavorite=" + raw(fav) + " connect=" + raw(con) + " disconnectOthers=" + raw(drop));
        return "favourite " + (fav.ok ? "set" : "refused")
                + (con == null ? "" : ", connect " + (con.ok ? "asked" : "refused"))
                + (drop == null ? "" : ", other phone " + (drop.ok ? "dropped" : "not dropped"));
    }

    private static String raw(Reply r) {
        return r == null ? "not asked" : r.raw;
    }
}
