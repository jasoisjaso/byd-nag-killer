package au.jaso.naglab;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One phone switch (#50): plan it, move the car to the driver's phone, look again after 8 s. Pure Java; the car is behind
 * Car (PhoneClient), so a report's sequence can be replayed on the computer (PhoneFollowTest).
 *
 * The order matters (read from the car's phone service, 25 Dec). While any phone is on CarPlay or
 * Android Auto, "drop the other phones" answers yes and does nothing, and its "connect" is an
 * empty command that always answers no. So: the driver's phone is brought on first; the other phone is taken off CarPlay the way a tap in the
 * car's phone list does it, or the car brings it straight back; and CarPlay is asked for on the
 * driver's phone, or Android Auto if that is what it has been on in this car (PC3Q9C: with nobody
 * asking, neither phone was on it 20 s later, or the other one came back by itself). A phone on a
 * cable is left alone.
 *
 * While another phone is on CarPlay or Android Auto the driver's often doesn't come on at all
 * (J7GXQT, 26 Dec 10:29 and 10:31; @chrisfriday saw the same and found the way round it, Driver Profiles
 * 1.0.5, MIT). The car's own phone page then asks for it all the same: its CarPlay and Android Auto
 * services take a phone that isn't connected, drop the one that's on, and look for it for about
 * 20 s. So after ON_S the app asks that way too, once, and only when another phone is connected
 * (with none, the car connects the driver's by itself). It doesn't come within FIND_S: the phone
 * that was on gets it back, and at the next starts the app doesn't try this again until it has
 * seen that phone connected (Still.mayAskAway), so a phone that stays at home costs the other one
 * its CarPlay once, not every morning.
 *
 * "Listed as on it" isn't on it: the car lists a phone as connected and on Android Auto from the
 * moment it calls it (TDAD4D and DC64DU, 30 Dec: to 20 s and more, off it at 45, and the app had
 * called both a success). Only Phone.up counts, and once a link was asked for it's looked at
 * again at 45 s: not there, and the phone that was on gets it back.
 *
 * Nobody had it and the driver's own phone still didn't come up (289YXF, 1 Jan: a car start, the
 * car called the phone for 20 s and more and gave up, and he had to switch the car off and on):
 * the car's own service gives up by itself after 25 to 45 s and doesn't try again, so the app asks
 * once more, in Park only (a late ask must not bring a phone's screen up over what a driver who
 * has left has open), and watches that one through. Never a third time.
 *
 * Android Auto with the car on a home Wi-Fi often never comes up (WUVCHH, 2 Jan: "on, joined" at
 * the ask; TDAD4D). Read in the car's Android Auto service: with its hotspot already on, it tells
 * the phone the address of the first wlan link that has one, and the home Wi-Fi's comes before the
 * hotspot's. It does switch the home Wi-Fi off first, but doesn't wait for it to go. So the app
 * switches it off itself and waits until the address is gone, then asks. CarPlay's service asks
 * for the hotspot by name and doesn't have this.
 *
 * The other phone's Bluetooth is not touched. The car refused to drop it both times it was asked
 * (owner's car, 25 Dec, report 3NMK2S, CarPlay moved all the same), and before it refuses, that
 * command tries to set "never connect by itself" on the phone.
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

        /** Bring its Bluetooth on. */
        Reply connect(PhonePlan.Phone p);

        /** Take it off wireless CarPlay / Android Auto (p.air says which). */
        Reply letGo(PhonePlan.Phone p);

        /** Wireless CarPlay on this phone, please. */
        Reply carPlay(PhonePlan.Phone p);

        /** Wireless Android Auto on this phone, please. */
        Reply androidAuto(PhonePlan.Phone p);

        void disconnect();
    }

    /** Is the switch still wanted? Asked before the other phone is touched, and on the way. */
    interface Still {
        /** the same driver is driving */
        boolean driver();

        boolean parked();

        /** the car is still on */
        default boolean carOn() {
            return true;
        }

        /** may a phone that isn't connected be asked for? */
        default boolean mayAskAway() {
            return true;
        }

        /** the driver's phone was seen connected, or was asked for like that and never came */
        default void seen(boolean connected) {
        }

        /** a phone is about to be taken off or asked onto CarPlay / Android Auto: the car's Wi-Fi
         *  should be left alone while the link comes up */
        default void linking() {
        }

        /** What the car's Wi-Fi is doing, for the log: "off", "on, joined", "on, not joined".
         *  null = not known, and nothing is said. */
        default String radio() {
            return null;
        }

        /** the car still has an address on a home Wi-Fi */
        default boolean homeWifi() {
            return false;
        }

        /** Switch the car's Wi-Fi off (its hotspot stays). false = couldn't ask. */
        default boolean wifiOff() {
            return false;
        }

        /** Back on: Android Auto wasn't asked for after all. */
        default void wifiOn() {
        }

        /** The phone a switch took the link from and nobody has made good yet; null = none. Kept
         *  outside the switch, so a newer one takes it over. */
        default PhonePlan.Phone owed() {
            return null;
        }

        default void owe(PhonePlan.Phone p) {
        }
    }

    static final Still ALWAYS = new Still() {
        public boolean driver() {
            return true;
        }

        public boolean parked() {
            return true;
        }
    };

    /** How long the car gets for each step. */
    static final int ON_S = 15, LET_GO_S = 20;
    /** A phone asked for without being connected: the car takes the other one off, then looks for
     *  it for 20 s. Not even on Bluetooth after FIND_S = it isn't there. Once it is, its link can
     *  take most of a minute to come up. */
    static final int FIND_S = 40, COME_S = 60, COME_LOOK_S = 2;
    /** After the 45 s look, a link still on its way gets this much longer before it's left at that. */
    static final int LATE_S = 30;
    /** How long the home Wi-Fi gets to let go of its address before Android Auto is asked for
     *  anyway, and how often that's looked at. */
    static final int WIFI_OFF_MS = 6_000, WIFI_LOOK_MS = 250;

    /** Is this still the newest switch? */
    interface Newest {
        boolean yes();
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
     * Blocks for 20 s; when a link was moved until it's settled, up to about three minutes
     * (four when the driver's own phone is asked once more).
     *
     * @param one  driver 1's phone (address), or null
     * @param two  driver 2's phone (address), or null
     * @param done run once, when the next switch may start: at once if nothing was asked, else
     *             after 8 s. The 20 s look happens after it.
     * @return false: stopped before the other phone was touched because the car isn't in Park any
     *         more. Try again at the next Park.
     */
    static boolean run(Car car, String mac, String one, String two, int driver, String why, Still still, Sleeper sleeper,
                       Log log, Runnable done) {
        final int id = switches.incrementAndGet();
        final Roles roles = new Roles(one, two);
        String head = "phone for driver " + driver + " (" + why + "): ";
        boolean released = false;
        final Move move = new Move(car, still, sleeper);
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
                    if (p.phone != null && p.phone.online) still.seen(true);
                    String tag = LOG + id + " driver " + driver + " (" + why + "), chose " + roles.of(mac) + " " + tail(mac) + ": ";
                    if (p.step != PhonePlan.Step.PREFER) {
                        line = head + p.words();
                        log.line(tag + "nothing asked (" + p.step + ")");
                        phones(log, id, "0s", first, roles);
                    } else {
                        asked = true;
                        String radio = radio(still);   // before anything is asked
                        String did = move.to(p, first.phones);
                        log.line(tag + roles.scrub(move.raw.toString()) + radio);
                        phones(log, id, "0s", Look.forLog(car, roles), roles);
                        sleeper.sleep(8000);   // Bluetooth takes a few seconds to move
                        eight = Look.at(car, roles);
                        line = head + did + "; after 8 s " + PhonePlan.outcome(eight.phones, mac, eight.onlineKnown);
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
                if (!look) return true;
                sleeper.sleep(8000);
                eight = Look.forLog(car, roles);
            }
            if (eight != null) phones(log, id, "8s", eight, roles);
            if (!released) {
                released = true;
                done.run();
            }
            if (!look) return !move.leftPark;
            sleeper.sleep(12_000);
            phones(log, id, "20s", Look.forLog(car, roles), roles);
            if (move.askedLink || move.had != null) {   // CarPlay / Android Auto start their own link: it can take most of a minute
                sleeper.sleep(25_000);
                phones(log, id, "45s", Look.forLog(car, roles), roles);
                String end = move.settle(() -> switches.get() == id);
                if (end != null) log.line(head + end);
                if (move.askedBack) {   // its yes proves nothing either
                    log.line(LOG + id + " asked back: " + roles.scrub(move.raw.toString()));
                    sleeper.sleep(20_000);
                    phones(log, id, "asked back 20s", Look.forLog(car, roles), roles);
                }
                if (move.askedAgain) {   // one more go on the driver's own phone: seen through too
                    log.line(LOG + id + " asked again: " + roles.scrub(move.raw.toString()) + move.radioThen);
                    String after = move.again(() -> switches.get() == id);
                    phones(log, id, "asked again", Look.forLog(car, roles), roles);
                    if (after != null) log.line(head + after);
                }
            }
            return !move.leftPark;
        } finally {
            if (move.wifiOwed) still.wifiOn();
            if (!released) done.run();
            car.disconnect();
        }
    }

    /** "; car Wi-Fi off" and the like for a log line, "" when the app can't say. Never throws. */
    private static String radio(Still still) {
        try {
            String r = still.radio();
            return r == null ? "" : "; car Wi-Fi " + r;
        } catch (RuntimeException e) {
            return "";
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
                    + (l.onlineKnown ? yn(p.online) : "?") + " favourite " + yn(p.favourite)
                    + (p.air == 0 ? "" : " " + PhonePlan.air(p))
                    + (p.cable ? " on a cable" : ""));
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

    /** Carries out a PREFER plan, one step at a time, each one seen through before the next. */
    private static final class Move {
        private final Car car;
        private final Still still;
        private final Sleeper sleeper;
        /** What was asked and exactly what came back. */
        final StringBuilder raw = new StringBuilder();
        boolean leftPark, askedLink;
        /** The driver's phone while its link is on its way, and the phone it was taken from: that
         *  one gets it back if it never comes. Settled = both null. */
        private PhonePlan.Phone want, had;
        private boolean wantCarPlay;
        /** settle() asked for the other phone: worth one more look. */
        boolean askedBack;
        /** settle() asked once more for the driver's own: again() watches it. */
        boolean askedAgain;
        /** The car's Wi-Fi just before that ask, for the log. */
        String radioThen = "";
        /** The app switched the car's Wi-Fi off and Android Auto hasn't been asked for since. */
        boolean wifiOwed;
        /** How often the driver's own phone has been asked onto CarPlay / Android Auto. */
        private int asks;

        Move(Car car, Still still, Sleeper sleeper) {
            this.car = car;
            this.still = still;
            this.sleeper = sleeper;
            had = still.owed();
        }

        private Reply asked(String what, Reply r) {
            raw.append(raw.length() == 0 ? "" : " ").append(what).append('=').append(raw(r));
            return r;
        }

        /** The car's phones, or null when it doesn't say who is connected. */
        private List<PhonePlan.Phone> look() {
            List<PhonePlan.Phone> l = car.phones();
            return l == null || !car.onlineKnown() ? null : l;
        }

        private static PhonePlan.Phone in(List<PhonePlan.Phone> l, PhonePlan.Phone p) {
            if (l != null && p != null) for (PhonePlan.Phone x : l) if (PhonePlan.sameMac(x.mac, p.mac)) return x;
            return null;
        }

        /** The phone as the car lists it now, or null (not listed, or the car didn't say). */
        private PhonePlan.Phone now(PhonePlan.Phone p) {
            return in(look(), p);
        }

        /** The link is on its way up (or down), not there. */
        private static boolean coming(PhonePlan.Phone p) {
            return p != null && p.air != 0 && !p.up;
        }

        private static final int ON = 0, OFF_AIR = 1;

        /** Seconds until the phone is as wanted, or -1 when it isn't after max. A look the car
         *  doesn't answer is neither. */
        private int until(PhonePlan.Phone p, int want, int max) {
            for (int s = 0; ; s++) {
                PhonePlan.Phone n = now(p);
                if (n != null && (want == ON ? n.online : n.air == 0)) return s;
                if (s >= max) return -1;
                sleeper.sleep(1000);
            }
        }

        private static String after(int s) {
            return s < 0 ? " asked, still on" : " after " + s + " s";
        }

        /** Returns words for the summary line (no names or addresses). */
        String to(PhonePlan.Plan p, List<PhonePlan.Phone> phones) {
            PhonePlan.Phone me = p.phone;
            // taken from this very phone by a switch that failed: theirs to have, nobody to give it back to
            final boolean mine = had != null && PhonePlan.sameMac(had.mac, me.mac);
            if (mine) had = null;
            if (!car.knows(me)) {
                raw.append("nothing asked (lost the car's id)");
                return "lost the car's id for the phone";
            }
            StringBuilder did = new StringBuilder("favourite ").append(asked("setFavorite", car.setFavorite(me)).ok ? "set" : "refused");
            if (!p.onlineKnown) return did.append(", nothing connected or dropped (the car didn't say who is connected)").toString();
            if (p.connect) {
                boolean ok = asked("connect", car.connect(me)).ok;
                int s = until(me, ON, ON_S);
                if (s < 0) {
                    did.append(", connect ").append(ok ? "asked" : "refused").append(", their phone didn't come on");
                    return away(p, me, did);
                }
                still.seen(true);
                did.append(", their phone on after ").append(s).append(" s");
            }
            boolean cut = false;
            for (PhonePlan.Phone x : phones) {
                if (!p.dropOthers || !x.online || PhonePlan.sameMac(x.mac, me.mac)) continue;
                if (x.cable) {
                    did.append(", other phone is on a cable: left alone");
                    continue;
                }
                if (!still.driver()) return did.append(", stopped: the driver changed").append(cut ? giveBack() : "").toString();
                // once the other phone has been taken off, the rest is seen through in any gear
                if (!cut && !still.parked()) {
                    leftPark = true;
                    return did.append(", stopped: not in Park any more").toString();
                }
                cut = true;
                PhonePlan.Phone n = now(x);
                if (n != null && n.air != 0) {
                    still.linking();
                    boolean ok = asked("letGo", car.letGo(n)).ok;
                    if (n.up) owe(n);   // also on a no: asking for the other link can still drop it
                    did.append(n.air == PhonePlan.AIR_CARPLAY ? ", other phone off CarPlay" : ", other phone off Android Auto")
                            .append(ok ? after(until(x, OFF_AIR, LET_GO_S)) : " refused");
                }
            }
            if (!cut && !p.connect && !mine) return did.toString();
            PhonePlan.Phone n = now(me);
            if (n == null || !n.online) {   // no answer, or it just dropped: looked at again at 45 s
                if (had != null) await(me, me.carPlayBefore);
            } else if (n.up || n.cable) {
                owe(null);
            } else if (n.air != 0) {   // the car is bringing it on by itself
                still.linking();
                await(me, n.air == PhonePlan.AIR_CARPLAY);
                did.append(", ").append(kind(wantCarPlay)).append(" on its way");
            } else if (!n.carPlayBefore && !n.androidAutoBefore) {
                owe(null);   // never on either here: Bluetooth is all it gets
            } else if (!still.driver()) {
                did.append(", stopped: the driver changed").append(giveBack());
            } else {
                boolean cp = n.carPlayBefore;
                Reply r = ask(me, cp);
                did.append(", ").append(kind(cp)).append(r.ok ? " asked" : refused(r));
                if (r.ok) await(me, cp);
                else did.append(giveBack());
            }
            return did.toString();
        }

        private static String refused(Reply r) {
            return " refused (" + r.raw + ")";
        }

        private void await(PhonePlan.Phone p, boolean carPlay) {
            askedLink = true;
            want = p;
            wantCarPlay = carPlay;
        }

        /** The phone that gets the link back if the driver's never comes up; null = settled. */
        private void owe(PhonePlan.Phone p) {
            had = p;
            still.owe(p);
        }

        /** CarPlay or Android Auto on p, whichever it has been on in this car. */
        private Reply link(PhonePlan.Phone p, boolean carPlay, boolean back) {
            still.linking();
            if (carPlay) return asked("carPlay", car.carPlay(p));
            // switching Wi-Fi off can take seconds: still wanted after that? Giving it back is, whoever drives
            if (homeWifiOff() && !back && !(still.carOn() && still.driver() && (asks < 2 || still.parked()))) {
                return asked("androidAuto", new Reply(false, "not wanted any more"));
            }
            Reply r = asked("androidAuto", car.androidAuto(p));
            if (r.ok) wifiOwed = false;   // the car keeps Wi-Fi off for this by itself
            return r;
        }

        /** Takes the car off a home Wi-Fi, see the top. true = the app switched Wi-Fi off. */
        private boolean homeWifiOff() {
            if (!still.homeWifi()) return false;
            if (!still.wifiOff()) {
                raw.append(raw.length() == 0 ? "" : " ").append("homeWifi=couldn't switch off");
                return false;
            }
            wifiOwed = true;
            int ms = 0;
            while (still.homeWifi() && ms < WIFI_OFF_MS) {
                sleeper.sleep(WIFI_LOOK_MS);
                ms += WIFI_LOOK_MS;
            }
            raw.append(raw.length() == 0 ? "" : " ").append("homeWifi=").append(still.homeWifi() ? "still there after " : "off after ").append(ms).append("ms");
            return true;
        }

        /** The same on the driver's own phone, counted: settle() asks at most once more. */
        private Reply ask(PhonePlan.Phone me, boolean carPlay) {
            asks++;
            return link(me, carPlay, false);
        }

        private static String kind(boolean carPlay) {
            return carPlay ? "CarPlay" : "Android Auto";
        }

        /** The driver's phone isn't connected and didn't come: asked for directly, see the top. */
        private String away(PhonePlan.Plan p, PhonePlan.Phone me, StringBuilder did) {
            List<PhonePlan.Phone> l = look();
            boolean known = l != null;
            boolean cable = false;
            PhonePlan.Phone has = null;
            if (known) for (PhonePlan.Phone x : l) {
                cable |= x.cable;
                if (x.up && !PhonePlan.sameMac(x.mac, me.mac)) has = x;
            }
            final boolean cp = me.carPlayBefore;
            if (!known || !p.dropOthers || cable || !cp && !me.androidAutoBefore) return did.append(": the other phone left alone").toString();
            if (!still.mayAskAway()) return did.append(": the other phone left alone (it didn't come last time either)").toString();
            if (!still.carOn() || !still.driver()) return did.append(", stopped: the driver changed").toString();
            if (!still.parked()) {
                leftPark = true;
                return did.append(", stopped: not in Park any more").toString();
            }
            Reply r = ask(me, cp);
            if (!r.ok) return did.append(", ").append(kind(cp)).append(refused(r)).toString();
            if (has != null) owe(has);
            await(me, cp);
            did.append(", ").append(kind(cp)).append(" asked for it anyway");
            PhonePlan.Phone n = null;
            boolean on = false;
            int s = 0;
            for (; s < (on ? COME_S : FIND_S); s += COME_LOOK_S) {
                sleeper.sleep(COME_LOOK_S * 1000L);
                if (!still.carOn()) return did.append(", stopped: the car went off").toString();
                if (!still.driver()) return did.append(", the driver changed").append(giveBack()).toString();
                n = now(me);
                if (n == null) continue;
                if (n.online && n.up) {
                    still.seen(true);
                    return did.append(", on it after ").append(s + COME_LOOK_S).append(" s").toString();
                }
                // listed as connected while the car called it, and dropped again: it isn't here
                if (on && !n.online && n.air == 0) {
                    s += COME_LOOK_S;
                    break;
                }
                on |= n.online;
                if (coming(n)) still.linking();   // still busy with it: Wi-Fi waits on
            }
            if (n == null) return did.append(", the car doesn't say whether it came").toString();
            still.seen(n.online);
            if (n.online && n.air != 0) return did.append(", still connecting after ").append(s).append(" s").toString();
            if (n.online) {   // connected, and nobody started it on it: once more
                return did.append(", connected but not on it, asked again").append(ask(me, cp).ok ? "" : ", refused").toString();
            }
            return did.append(", it didn't come in ").append(s).append(" s").append(giveBack()).toString();
        }

        /**
         * 45 s after a switch that moved a link: is it up? Still on its way, or no answer: LATE_S
         * more. Not there: the phone that was on gets it back, whoever is driving by now, unless a
         * newer switch has taken over (it finds the debt in Still.owed). Nobody had it: the
         * driver's own phone is asked once more (onceMore). Returns the words for the event log,
         * null when there's nothing to say. Never throws.
         */
        String settle(Newest newest) {
            if (want == null && had == null) return null;
            raw.setLength(0);
            try {
                List<PhonePlan.Phone> l;
                PhonePlan.Phone n;
                for (int s = 0; ; s += COME_LOOK_S) {
                    l = look();
                    n = in(l, want);
                    boolean busy = coming(n) || coming(in(l, had));
                    if (l != null && !busy || s >= LATE_S) break;
                    if (busy) still.linking();
                    sleeper.sleep(COME_LOOK_S * 1000L);
                }
                if (!newest.yes() || !still.carOn()) return null;
                String k = want == null ? "the link" : kind(wantCarPlay);
                if (l == null) return "the car doesn't say whether " + k + " came up";
                if (n != null && (n.up || n.cable)) {
                    owe(null);
                    return null;
                }
                if (coming(n)) return k + " is still connecting on their phone, left at that";
                if (onceMore(l, n)) {
                    boolean first = asks == 0;   // the car had called it by itself
                    radioThen = radio(still);
                    Reply r = ask(want, wantCarPlay);
                    askedAgain = r.ok;
                    if (!r.ok) want = null;
                    return k + " didn't come up on their phone, " + (r.ok ? first ? "asked for it" : "asked once more" : "a second ask" + refused(r));
                }
                String back = giveBack();
                askedBack = raw.length() > 0;
                return k + " didn't come up on their phone" + back;
            } catch (RuntimeException e) {
                return null;
            }
        }

        /**
         * The driver's own phone didn't come up and there's nobody to give the link back to: is
         * it asked for once more? Only while everything still stands: it's the phone that was
         * wanted and it is still connected, no phone is on CarPlay or Android Auto, being called
         * or on a cable, the same driver, in Park, and it hasn't been asked twice already.
         */
        private boolean onceMore(List<PhonePlan.Phone> l, PhonePlan.Phone n) {
            if (had != null || want == null || n == null || !n.online || asks >= 2) return false;
            for (PhonePlan.Phone x : l) if (x.air != 0 || x.cable) return false;
            return still.driver() && still.parked();
        }

        /**
         * After settle() asked once more: watches that ask through, for COME_S at most. Returns
         * the words for the event log; null when the car went off or a newer switch took over.
         * Never throws, never asks for anything.
         */
        String again(Newest newest) {
            final String k = kind(wantCarPlay);
            final PhonePlan.Phone me = want;
            want = null;
            try {
                PhonePlan.Phone n = null;
                boolean called = false;
                for (int s = COME_LOOK_S; s <= COME_S; s += COME_LOOK_S) {
                    sleeper.sleep(COME_LOOK_S * 1000L);
                    if (!newest.yes() || !still.carOn()) return null;
                    n = now(me);
                    if (n == null) continue;
                    if (n.up || n.cable) {
                        owe(null);   // also a debt from an earlier switch to this very phone: it has it
                        return k + " came up on their phone after that, in " + s + " s";
                    }
                    if (coming(n)) {
                        called = true;
                        still.linking();   // still busy with it: Wi-Fi waits on
                    } else if (called || !n.online) {
                        break;   // the car has given up on it again, or the phone has gone
                    }
                }
                if (n == null) return "the car doesn't say whether " + k + " came up";
                if (coming(n)) return k + " is still connecting on their phone, left at that";
                return k + " still didn't come up on their phone, left at that";
            } catch (RuntimeException e) {
                return null;
            }
        }

        /** Back to the phone that was on, once, unless one is on by now or the car doesn't say. */
        private String giveBack() {
            if (had == null) {
                want = null;
                return "";
            }
            List<PhonePlan.Phone> l = look();
            if (l == null) return ", the car doesn't say who is on now";
            PhonePlan.Phone to = had, h = in(l, had);
            if (coming(h)) return ", the other phone is connecting";
            want = null;
            owe(null);
            for (PhonePlan.Phone x : l) if (x.online && x.up) return PhonePlan.sameMac(x.mac, to.mac) ? ", the other phone is back on" : "";
            if (h == null || !h.online) return ", the other phone isn't connected any more";
            boolean cp = to.air == PhonePlan.AIR_CARPLAY;
            Reply r = link(to, cp, true);
            askedLink |= r.ok;
            return ", " + kind(cp) + (r.ok ? " asked back on the other phone" : " back on the other phone" + refused(r));
        }
    }

    private static String raw(Reply r) {
        return r == null ? "not asked" : r.raw;
    }
}
