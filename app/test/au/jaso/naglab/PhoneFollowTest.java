package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** #50: the phone switch as car report ENWCF6 saw it, replayed against a stand-in phone service. */
public class PhoneFollowTest {
    static int fails;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final String ONE = "AA:BB:CC:00:11:01", TWO = "AA:BB:CC:00:22:02";

    static PhonePlan.Phone ph(String mac, String name, boolean online, boolean fav) {
        return new PhonePlan.Phone(mac, name, online, fav);
    }

    /** The car's phones by time since the switch, and what it answers when asked. */
    static class FakeCar implements PhoneFollow.Car {
        long now;
        boolean disconnected;
        final List<String> asked = new ArrayList<>();
        PhoneFollow.Reply fav = yes(), con = yes(), drop = yes();
        List<PhonePlan.Phone> before, at0, at8, at20;

        public String missing() {
            return null;
        }

        boolean onlineKnown = true;
        /** from this stand-in time on the car can't say who is connected any more */
        long deafFrom = -1;
        long failAt = -1;
        int looks;

        public List<PhonePlan.Phone> phones() {
            if (now == failAt) throw new IllegalStateException("binder gone");
            // the first look is the one the plan is made from
            if (looks++ == 0) return before;
            return now < 8000 ? at0 : now < 20000 ? at8 : at20;
        }

        public boolean onlineKnown() {
            return onlineKnown && (deafFrom < 0 || now < deafFrom);
        }

        public boolean knows(PhonePlan.Phone p) {
            return true;
        }

        public PhoneFollow.Reply setFavorite(PhonePlan.Phone p) {
            asked.add("setFavorite");
            return fav;
        }

        public PhoneFollow.Reply connect(PhonePlan.Phone p) {
            asked.add("connect");
            return con;
        }

        public PhoneFollow.Reply disconnectOthers(PhonePlan.Phone p) {
            asked.add("disconnectOthers");
            return drop;
        }

        public void disconnect() {
            disconnected = true;
        }
    }

    static PhoneFollow.Reply yes() {
        return new PhoneFollow.Reply(true, "1");
    }

    static PhoneFollow.Reply no() {
        return new PhoneFollow.Reply(false, "0");
    }

    /** What one switch logged, and when (ms of stand-in time). */
    static class Run {
        final List<String> lines = new ArrayList<>();
        final List<Long> times = new ArrayList<>();
        long doneAt = -1;
        int dones;

        Run(final FakeCar car, String mac, int driver, String why) {
            PhoneFollow.run(car, mac, ONE, TWO, driver, why, ms -> car.now += ms, line -> {
                lines.add(line);
                times.add(car.now);
            }, () -> {
                doneAt = car.now;
                dones++;
            });
        }

        /** A line containing part, logged at that stand-in time. */
        boolean has(String part, long at) {
            for (int i = 0; i < lines.size(); i++) if (lines.get(i).endsWith(part) && times.get(i) == at) return true;
            return false;
        }

        String find(String part) {
            for (String l : lines) if (l.contains(part)) return l;
            return null;
        }
    }

    /** Evening, 22 Dec 23:33:37: driver 2 picked, connect refused, phone 1 not dropped. */
    static FakeCar evening() {
        FakeCar c = new FakeCar();
        c.con = no();
        c.drop = no();
        c.before = Arrays.asList(ph(ONE, "Phone One", true, true), ph(TWO, "Phone Two", false, false));
        c.at0 = c.at8 = c.at20 = Arrays.asList(ph(ONE, "Phone One", true, false), ph(TWO, "Phone Two", false, true));
        return c;
    }

    /** Morning, 23 Dec: both phones on, driver 2's to be preferred and phone 1 dropped. */
    static FakeCar morning() {
        FakeCar c = new FakeCar();
        c.before = Arrays.asList(ph(ONE, "Phone One", true, true), ph(TWO, "Phone Two", true, false));
        c.at0 = Arrays.asList(ph(ONE, "Phone One", false, false), ph(TWO, "Phone Two", true, true));
        return c;
    }

    public static void main(String[] a) {
        FakeCar car = evening();
        Run r = new Run(car, TWO, 2, "driver switch");
        check(r.lines.contains("phone for driver 2 (driver switch): favourite set, connect refused, other phone not dropped; "
                + "after 8 s their phone is NOT the only one connected"), "evening: the line ENWCF6 has, word for word");
        check(car.asked.equals(Arrays.asList("setFavorite", "connect", "disconnectOthers")),
                "evening: asks the car the same three things in the same order");
        check(r.find("setFavorite=1 connect=0 disconnectOthers=0") != null, "evening: the car's raw answers are logged");

        // the header names the switch and the chosen phone, then every paired phone on its own line
        check(r.find("driver 2 (driver switch), chose driver 2's phone 2202: setFavorite=1") != null, "evening: which phone was chosen");
        check(r.has("0s: driver 1's phone 1101 connected y favourite n", 0)
                        && r.has("0s: driver 2's phone 2202 connected n favourite y", 0)
                        && r.has("8s: driver 1's phone 1101 connected y favourite n", 8000)
                        && r.has("8s: driver 2's phone 2202 connected n favourite y", 8000)
                        && r.has("20s: driver 1's phone 1101 connected y favourite n", 20000)
                        && r.has("20s: driver 2's phone 2202 connected n favourite y", 20000),
                "evening: both phones at 0, 8 and 20 s");
        boolean full = false;
        for (String l : r.lines) full |= l.contains(ONE) || l.contains(TWO) || l.contains("00:11") || l.contains("00:22");
        check(!full, "no full address in any line");
        check(r.dones == 1 && r.doneAt == 8000, "the next switch may start at 8 s, as before (not 20)");
        check(car.disconnected && car.now == 20000, "the phone service is let go after the 20 s look");

        // Morning, 23 Dec 06:12:14: phone 2 already on, so no connect; phone 1 dropped; at 8 s not alone.
        // "the chosen phone never stayed connected" and "the other came back" must read differently.
        FakeCar gone = morning();
        gone.at8 = gone.at20 = Arrays.asList(ph(ONE, "Phone One", false, false), ph(TWO, "Phone Two", false, true));
        Run g = new Run(gone, TWO, 2, "driver switch");
        FakeCar back = morning();
        back.at8 = back.at20 = Arrays.asList(ph(ONE, "Phone One", true, false), ph(TWO, "Phone Two", true, true));
        Run b = new Run(back, TWO, 2, "driver switch");
        String same = "phone for driver 2 (driver switch): favourite set, other phone dropped; "
                + "after 8 s their phone is NOT the only one connected";
        check(g.lines.contains(same) && b.lines.contains(same), "morning: both cases give ENWCF6's line");
        check(g.find("connect=not asked disconnectOthers=1") != null, "morning: connect was not asked");
        check(g.find("8s: driver 2's phone 2202 connected n") != null && g.find("8s: driver 1's phone 1101 connected n") != null,
                "morning, chosen phone gone: the log says so");
        check(b.find("0s: driver 1's phone 1101 connected n") != null && b.find("8s: driver 1's phone 1101 connected y") != null
                && b.find("8s: driver 2's phone 2202 connected y") != null, "morning, other phone back: the log says so");

        // nothing to ask (car start already on this phone): logged the same, and nobody waits for it
        FakeCar calm = new FakeCar();
        calm.before = calm.at0 = calm.at8 = calm.at20 =
                Arrays.asList(ph(ONE, "Phone One", true, true), ph(TWO, "Phone Two", false, false));
        Run al = new Run(calm, ONE, 1, "car start");
        check(al.lines.contains("phone for driver 1 (car start): already on this driver's phone") && calm.asked.isEmpty()
                && al.dones == 1 && al.doneAt == 0, "already: same line, nothing asked, next switch not held back");
        check(al.find("chose driver 1's phone 1101: nothing asked (ALREADY)") != null && al.find("20s: driver 1's phone 1101 connected y") != null,
                "already: the phones are still listed at 0, 8 and 20 s");

        // a switch that starts before the last one's 20 s look says so on that look
        final FakeCar first = evening();
        final List<String> lines = new ArrayList<>();
        PhoneFollow.run(first, TWO, ONE, TWO, 2, "driver switch", ms -> {
            first.now += ms;
            if (first.now == 20000) new Run(evening(), TWO, 2, "driver switch");
        }, lines::add, () -> { });
        boolean marked = false, early = false;
        for (String l : lines) {
            marked |= l.contains("20s (#") && l.contains("started since)");
            early |= l.contains("8s (#");
        }
        check(marked && !early, "overlap: only the look taken after the newer switch is marked");

        // the car not saying who is connected must not read as "not connected"
        FakeCar deaf = evening();
        deaf.onlineKnown = false;
        Run d = new Run(deaf, TWO, 2, "driver switch");
        check(d.find("8s: driver 1's phone 1101 connected ? favourite n") != null,
                "no list of connected phones: ?, not n");
        // ... and nothing is moved blind: only the favourite is asked, and the summary doesn't
        // report a failure the car never showed
        check(deaf.asked.equals(Arrays.asList("setFavorite")), "no list of connected phones: no connect, no drop (asked " + deaf.asked + ")");
        check(d.lines.contains("phone for driver 2 (driver switch): favourite set, nothing connected or dropped "
                + "(the car didn't say who is connected); after 8 s the car didn't say who is connected"),
                "no list of connected phones: the summary says so (" + d.find("phone for driver 2") + ")");
        // the list was there when the switch was planned, gone at the 8 s look: asked as usual,
        // and the look is "didn't say", not "NOT the only one connected"
        FakeCar later = evening();
        later.deafFrom = 8000;
        Run dl = new Run(later, TWO, 2, "driver switch");
        check(later.asked.equals(Arrays.asList("setFavorite", "connect", "disconnectOthers"))
                && dl.lines.contains("phone for driver 2 (driver switch): favourite set, connect refused, other phone not dropped; "
                + "after 8 s the car didn't say who is connected"),
                "no list at the 8 s look: can't tell, not a failure (" + dl.find("phone for driver 2") + ")");

        // the extra looks are only for the log: one failing changes nothing the switch does
        FakeCar flaky = evening();
        flaky.failAt = 20000;
        Run f = new Run(flaky, TWO, 2, "driver switch");
        check(f.find("after 8 s their phone is NOT") != null && f.find("stopped:") == null
                && f.find("20s: the car didn't say") != null && flaky.disconnected && f.dones == 1,
                "a failing last look: summary kept, service let go");

        // phones by role only: never their Bluetooth names, not even inside the car's answers
        FakeCar alex = new FakeCar();
        String ALEX = "AA:BB:CC:00:33:03", OTHER = "AA:BB:CC:00:44:04";
        alex.con = new PhoneFollow.Reply(false, "threw java.lang.SecurityException: Alex's Pixel is busy");
        alex.before = alex.at0 = alex.at8 = alex.at20 = Arrays.asList(ph(ALEX, "Alex's Pixel", true, true),
                ph(TWO, "Phone Two", false, false), ph(OTHER, "Kid's iPad", false, false));
        Run s = new Run(alex, TWO, 2, "driver switch");
        boolean named = false;
        for (String l : s.lines) {
            String low = l.toLowerCase(java.util.Locale.ROOT);
            named |= low.contains("alex") || low.contains("pixel") || low.contains("ipad") || low.contains("kid")
                    || low.contains("phone two");
        }
        check(!s.lines.isEmpty() && !named, "no part of any phone's name in any line");
        check(s.find("0s: other phone 1 3303 connected y favourite y") != null
                && s.find("0s: driver 2's phone 2202 connected n") != null
                && s.find("0s: other phone 2 4404 connected n") != null
                && s.find("20s: other phone 1 3303") != null && s.find("20s: other phone 2 4404") != null,
                "roles: driver's phone, then other phone 1, 2 the same through the switch");
        check(s.find("connect=threw java.lang.SecurityException: (name) is busy") != null,
                "a name inside the car's answer is scrubbed");
        PhoneFollow.Roles roles = new PhoneFollow.Roles("aa:bb:cc:00:11:01", null);
        check("driver 1's phone".equals(roles.of(ONE)) && "other phone 1".equals(roles.of(TWO))
                && "other phone 1".equals(roles.of(TWO)), "roles: address case doesn't matter, numbers stick");

        System.out.println(fails == 0 ? "PhoneFollowTest: all passed" : "PhoneFollowTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
