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

    /**
     * The car's phones as its service really behaves (read from it, 25 Dec; reports ENWCF6, UGV2H6
     * and the owner's car): a phone taken off CarPlay any other way than letGo is brought back, and
     * CarPlay on one phone goes nowhere while another is on it.
     */
    static class FakeCar implements PhoneFollow.Car {
        long now;
        boolean disconnected;
        final List<String> asked = new ArrayList<>();
        PhoneFollow.Reply fav = yes(), con = yes(), let = yes(), cp = yes(), aa = yes();
        final java.util.Map<String, boolean[]> on = new java.util.LinkedHashMap<>();   // mac -> {online, favourite, cable, CarPlay before}
        final java.util.Map<String, String> names = new java.util.HashMap<>();
        final java.util.Map<String, Integer> air = new java.util.HashMap<>();
        /** the phone isn't in the car: it never comes on */
        String away;
        /** a phone the car keeps on CarPlay, whatever is asked */
        String sticky;
        /** phones that have been on Android Auto in this car (no iPhone ever has) */
        final java.util.Set<String> android = new java.util.HashSet<>();
        /** how long a phone takes to come off after letGo */
        long offMs;
        private final java.util.Map<String, Long> offAt = new java.util.HashMap<>();
        /** the car puts this phone back on Android Auto by itself from then on, unless another has it */
        String comesBack;
        long backAt;
        /** from this time on the car can't say who is connected / every look fails */
        long deafFrom = -1, failFrom = -1;
        boolean onlineKnown = true;

        FakeCar phone(String mac, String name, boolean online, boolean fav, int airNow, boolean cable, boolean before) {
            on.put(mac, new boolean[]{online, fav, cable, before});
            names.put(mac, name);
            air.put(mac, airNow);
            return this;
        }

        public String missing() {
            return null;
        }

        public List<PhonePlan.Phone> phones() {
            if (failFrom >= 0 && now >= failFrom) throw new IllegalStateException("binder gone");
            List<PhonePlan.Phone> l = new ArrayList<>();
            for (String m : offAt.keySet()) if (now >= offAt.get(m)) air.put(m, 0);
            offAt.values().removeIf(t -> now >= t);
            if (comesBack != null && now >= backAt && !busy()) air.put(comesBack, 1024);
            for (String m : on.keySet()) {
                boolean[] b = on.get(m);
                l.add(new PhonePlan.Phone(m, names.get(m), b[0] && onlineKnown(), b[1], air.get(m), b[2], b[3], android.contains(m)));
            }
            return l;
        }

        public boolean onlineKnown() {
            return onlineKnown && (deafFrom < 0 || now < deafFrom);
        }

        public boolean knows(PhonePlan.Phone p) {
            return true;
        }

        private PhoneFollow.Reply ask(String what, PhonePlan.Phone p, PhoneFollow.Reply r) {
            asked.add(what + " " + PhoneFollow.tail(p.mac));
            return r;
        }

        public PhoneFollow.Reply setFavorite(PhonePlan.Phone p) {
            if (fav.ok) for (String m : on.keySet()) on.get(m)[1] = m.equals(p.mac);
            return ask("setFavorite", p, fav);
        }

        public PhoneFollow.Reply connect(PhonePlan.Phone p) {
            if (con.ok && !p.mac.equals(away)) on.get(p.mac)[0] = true;
            return ask("connect", p, con);
        }

        public PhoneFollow.Reply letGo(PhonePlan.Phone p) {
            if (let.ok && !p.mac.equals(sticky)) {
                if (offMs == 0) air.put(p.mac, 0);
                else offAt.put(p.mac, now + offMs);
            }
            return ask("letGo", p, let);
        }

        public PhoneFollow.Reply carPlay(PhonePlan.Phone p) {
            if (cp.ok && !busy()) air.put(p.mac, 512);
            return ask("carPlay", p, cp);
        }

        private boolean busy() {
            for (int v : air.values()) if (v != 0) return true;
            return false;
        }

        public PhoneFollow.Reply androidAuto(PhonePlan.Phone p) {
            if (aa.ok && !busy()) air.put(p.mac, 1024);
            return ask("androidAuto", p, aa);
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

        final boolean through;

        Run(final FakeCar car, String mac, int driver, String why) {
            this(car, mac, driver, why, PhoneFollow.ALWAYS);
        }

        Run(final FakeCar car, String mac, int driver, String why, PhoneFollow.Still still) {
            through = PhoneFollow.run(car, mac, ONE, TWO, driver, why, still, ms -> car.now += ms, line -> {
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

    /** Both iPhones in the car, driver 1's on CarPlay (steadyau's and the owner's cars). */
    static FakeCar both() {
        return new FakeCar().phone(ONE, "Phone One", true, true, 512, false, true).phone(TWO, "Phone Two", true, false, 0, false, true);
    }

    /** Only driver 1's phone on. */
    static FakeCar oneOn() {
        return new FakeCar().phone(ONE, "Phone One", true, true, 512, false, true).phone(TWO, "Phone Two", false, false, 0, false, true);
    }

    /** steadyau's car (PC3Q9C, 0.10.28-exp2): two Android Auto phones, both on Bluetooth, driver 1's
     *  on Android Auto; it comes off 1 s after it is let go. */
    static FakeCar android() {
        FakeCar car = new FakeCar().phone(ONE, "Phone One", true, true, 1024, false, false).phone(TWO, "Phone Two", true, false, 0, false, false);
        car.android.addAll(Arrays.asList(ONE, TWO));
        car.offMs = 1000;
        return car;
    }

    /** PC3Q9C and what must not be asked for. */
    static void androidAuto() {
        List<String> all = Arrays.asList("setFavorite 2202", "letGo 1101", "androidAuto 2202");
        // 09:31:43, driver switch: no phone was on Android Auto at 8 or 20 s
        FakeCar car = android();
        Run r = new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(all), "PC3Q9C 09:31:43: Android Auto is asked for on theirs (" + car.asked + ")");
        check(r.has("8s: driver 2's phone 2202 connected y favourite y on Android Auto", 9000)
                && r.has("20s: driver 2's phone 2202 connected y favourite y on Android Auto", 21000), "...and it's on it at 8 and 20 s");
        check(r.lines.contains("phone for driver 2 (driver switch): favourite set, other phone off Android Auto after 1 s, "
                + "Android Auto asked; after 8 s their phone is on Android Auto, the other one still on Bluetooth"),
                "...the summary (" + r.find("phone for driver") + ")");
        check(r.find("setFavorite=1 letGo=1 androidAuto=1") != null, "...the raw answers");
        check(r.has("45s: driver 2's phone 2202 connected y favourite y on Android Auto", 46000), "...looked at again at 45 s");
        // 09:32:41 -> 09:33:01, car start: the other phone came back on Android Auto by itself
        car = android();
        car.comesBack = ONE;
        car.backAt = 20000;
        r = new Run(car, TWO, 2, "car start");
        check(car.asked.equals(all) && car.air.get(TWO) == 1024 && car.air.get(ONE) == 0
                && r.has("20s: driver 1's phone 1101 connected y favourite n", 21000), "PC3Q9C 09:32:41: the other phone isn't back on it at 20 s");

        // theirs just connected, nobody on anything: asked too
        car = new FakeCar().phone(TWO, "Phone Two", false, false, 0, false, false);
        car.android.add(TWO);
        new Run(car, TWO, 2, "car start");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "androidAuto 2202")), "just connected: asked (" + car.asked + ")");
        // already on it: not asked again
        car = android();
        new Run(car, ONE, 1, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 1101")) && car.air.get(ONE) == 1024, "already on it: only made the favourite (" + car.asked + ")");
        // never seen on it here = not known: not asked; an iPhone gets CarPlay, never this
        car = android();
        car.android.remove(TWO);
        r = new Run(car, TWO, 2, "driver switch");
        check(!car.asked.contains("androidAuto 2202") && r.find("45s") == null, "never on Android Auto here: not asked (" + car.asked + ")");
        car = new FakeCar().phone(ONE, "Phone One", true, true, 1024, false, false).phone(TWO, "Phone Two", true, false, 0, false, true);
        car.android.add(ONE);
        new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "carPlay 2202")), "an iPhone after an Android Auto phone: CarPlay only (" + car.asked + ")");
        // theirs on a cable: left alone
        car = new FakeCar().phone(ONE, "Phone One", true, true, 0, false, false).phone(TWO, "Phone Two", true, false, 0, true, false);
        car.android.addAll(Arrays.asList(ONE, TWO));
        new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202")), "theirs on a cable: not asked (" + car.asked + ")");
        // the driver changed while the other one was coming off
        car = android();
        final int[] asks = {0};
        new Run(car, TWO, 2, "driver switch", new PhoneFollow.Still() {
            public boolean driver() {
                return asks[0]++ == 0;
            }

            public boolean parked() {
                return true;
            }
        });
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101")), "the driver changed half-way: not asked (" + car.asked + ")");
        // the command number couldn't be read: nothing sent, and the line says so
        car = android();
        car.aa = new PhoneFollow.Reply(false, "no command number");
        r = new Run(car, TWO, 2, "driver switch");
        check(r.find("Android Auto refused (no command number); after 8 s their phone is connected") != null && r.find("45s") == null,
                "no command number: the line says so (" + r.find("phone for driver") + ")");
    }

    static PhoneFollow.Still still(final boolean[] driver, final boolean[] parked) {
        return new PhoneFollow.Still() {
            public boolean driver() {
                return driver[0];
            }

            public boolean parked() {
                return parked[0];
            }
        };
    }

    public static void main(String[] a) {
        // Both on, CarPlay on the other phone: off CarPlay, then off Bluetooth, then CarPlay on theirs
        FakeCar car = both();
        Run r = new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "carPlay 2202")),
                "both on: the other phone off CarPlay, then CarPlay on theirs (" + car.asked + ")");
        check(car.air.get(TWO) == 512 && car.air.get(ONE) == 0, "both on: the car ends up on the driver's phone");
        check(r.lines.contains("phone for driver 2 (driver switch): favourite set, other phone off CarPlay after 0 s, "
                + "CarPlay asked; after 8 s their phone is on CarPlay, the other one still on Bluetooth"), "both on: the summary (" + r.find("phone for driver") + ")");
        check(r.find("driver 2 (driver switch), chose driver 2's phone 2202: setFavorite=1 letGo=1 carPlay=1") != null, "both on: the car's raw answers are logged");
        check(r.has("0s: driver 1's phone 1101 connected y favourite n", 0)
                && r.has("8s: driver 2's phone 2202 connected y favourite y on CarPlay", 8000)
                && r.has("20s: driver 1's phone 1101 connected y favourite n", 20000)
                && r.has("45s: driver 2's phone 2202 connected y favourite y on CarPlay", 45000), "both on: both phones at 0, 8, 20 and 45 s, and who is on CarPlay");
        boolean full = false;
        for (String l : r.lines) full |= l.contains(ONE) || l.contains(TWO) || l.contains("00:11") || l.contains("00:22");
        check(!full, "no full address in any line");
        check(r.through && r.dones == 1 && r.doneAt == 8000, "the next switch may start at 8 s, as before");
        check(car.disconnected && car.now == 45000, "the phone service is let go after the last look");

        // Theirs not on yet: brought on first, before the other one is touched
        car = oneOn();
        r = new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "letGo 1101", "carPlay 2202")), "theirs not on: brought on first (" + car.asked + ")");
        // ... and when it isn't in the car, the other phone stays as it is
        car = oneOn();
        car.away = TWO;
        r = new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202")) && car.on.get(ONE)[0] && car.air.get(ONE) == 512,
                "theirs isn't in the car: the other phone keeps its call and CarPlay (" + car.asked + ")");
        check(r.find("connect asked, their phone didn't come on: the other phone left alone; after 8 s the OTHER phone is on CarPlay") != null, "...and the line says so");

        // The other phone on Bluetooth only: nothing to take off CarPlay
        car = new FakeCar().phone(ONE, "Phone One", true, false, 0, false, true).phone(TWO, "Phone Two", true, true, 512, false, true);
        new Run(car, TWO, 2, "car start");
        check(car.asked.equals(Arrays.asList("setFavorite 2202")) && car.air.get(TWO) == 512, "theirs on CarPlay already: only made the favourite (" + car.asked + ")");
        // Android Auto is let go too; a phone never on CarPlay here isn't asked onto it
        car = new FakeCar().phone(ONE, "Phone One", true, true, 1024, false, false).phone(TWO, "Phone Two", true, false, 0, false, false);
        r = new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101")) && r.find("other phone off Android Auto") != null, "Android Auto on the other phone; theirs never on CarPlay here (" + car.asked + ")");
        check(car.now == 20000, "no CarPlay asked: no 45 s look");
        // On a cable: left alone, nobody pulls a plug from here
        car = new FakeCar().phone(ONE, "Phone One", true, true, 0, true, true).phone(TWO, "Phone Two", true, false, 0, false, false);
        r = new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202")) && r.find("other phone is on a cable: left alone") != null, "the other phone on a cable: left alone (" + car.asked + ")");

        // The car says yes and keeps the other phone on CarPlay: said, never called moved
        car = both();
        car.sticky = ONE;
        r = new Run(car, TWO, 2, "driver switch");
        check(r.find("other phone off CarPlay asked, still on") != null && r.find("after 8 s the OTHER phone is on CarPlay") != null, "a yes that did nothing is said (" + r.find("phone for driver") + ")");
        check(r.doneAt == 8000 + PhoneFollow.LET_GO_S * 1000L, "...after giving it " + PhoneFollow.LET_GO_S + " s");
        // Refused outright
        car = both();
        car.let = no();
        r = new Run(car, TWO, 2, "driver switch");
        check(r.find("other phone off CarPlay refused") != null, "refusals are said (" + r.find("phone for driver") + ")");

        // The driver changed, or drove off, while their phone was coming on: the other one isn't touched
        boolean[] no = {false}, yes = {true};
        car = both();
        r = new Run(car, TWO, 2, "driver switch", still(no, yes));
        check(car.asked.equals(Arrays.asList("setFavorite 2202")) && r.through && r.find("stopped: the driver changed") != null, "the driver changed: stopped, the newer switch does its own");
        car = both();
        r = new Run(car, TWO, 2, "driver switch", still(yes, no));
        check(car.asked.equals(Arrays.asList("setFavorite 2202")) && !r.through && r.find("stopped: not in Park any more") != null, "driven off: stopped, to be done at the next Park");
        // ... but once the other phone is off, driving off doesn't leave the car with neither
        car = both();
        final int[] looks = {0};
        new Run(car, TWO, 2, "driver switch", new PhoneFollow.Still() {
            public boolean driver() {
                return true;
            }

            public boolean parked() {
                return looks[0]++ == 0;
            }
        });
        check(car.asked.contains("carPlay 2202"), "driven off half-way: seen through");

        // nothing to ask (car start already on this phone): logged, and nobody waits for it
        FakeCar calm = oneOn();
        Run al = new Run(calm, ONE, 1, "car start");
        check(al.lines.contains("phone for driver 1 (car start): already on this driver's phone") && calm.asked.isEmpty()
                && al.dones == 1 && al.doneAt == 0, "already: same line, nothing asked, next switch not held back");
        check(al.find("chose driver 1's phone 1101: nothing asked (ALREADY)") != null && al.find("20s: driver 1's phone 1101 connected y") != null,
                "already: the phones are still listed at 0, 8 and 20 s");

        // a switch that starts before the last one's 20 s look says so on that look
        final FakeCar first = both();
        final List<String> lines = new ArrayList<>();
        PhoneFollow.run(first, TWO, ONE, TWO, 2, "driver switch", PhoneFollow.ALWAYS, ms -> {
            first.now += ms;
            if (first.now == 20000) new Run(both(), TWO, 2, "driver switch");
        }, lines::add, () -> { });
        boolean marked = false, early = false;
        for (String l : lines) {
            marked |= l.contains(" 20s (#") && l.contains("started since)");
            early |= l.contains(" 8s (#");
        }
        check(marked && !early, "overlap: only the looks taken after the newer switch are marked");

        // the car not saying who is connected must not read as "not connected", and nothing is moved blind
        FakeCar deaf = both();
        deaf.onlineKnown = false;
        Run d = new Run(deaf, TWO, 2, "driver switch");
        check(d.find("8s: driver 1's phone 1101 connected ? favourite n") != null, "no list of connected phones: ?, not n");
        check(deaf.asked.equals(Arrays.asList("setFavorite 2202")), "no list of connected phones: no connect, no drop (asked " + deaf.asked + ")");
        check(d.lines.contains("phone for driver 2 (driver switch): favourite set, nothing connected or dropped "
                + "(the car didn't say who is connected); after 8 s the car didn't say who is connected"), "no list of connected phones: the summary says so");
        // gone at the 8 s look: "didn't say", not a failure
        FakeCar later = both();
        later.deafFrom = 8000;
        Run dl = new Run(later, TWO, 2, "driver switch");
        check(dl.find("after 8 s the car didn't say who is connected") != null, "no list at the 8 s look: can't tell, not a failure");

        // the extra looks are only for the log: one failing changes nothing the switch does
        FakeCar flaky = both();
        flaky.failFrom = 20000;
        Run f = new Run(flaky, TWO, 2, "driver switch");
        check(f.find("after 8 s their phone is on CarPlay") != null && f.find("stopped:") == null
                && f.find("20s: the car didn't say") != null && flaky.disconnected && f.dones == 1, "a failing last look: summary kept, service let go");

        // phones by role only: never their Bluetooth names, not even inside the car's answers
        FakeCar alex = new FakeCar();
        String ALEX = "AA:BB:CC:00:33:03", OTHER = "AA:BB:CC:00:44:04";
        alex.con = new PhoneFollow.Reply(false, "threw java.lang.SecurityException: Alex's Pixel is busy");
        alex.phone(ALEX, "Alex's Pixel", true, true, 0, false, false).phone(TWO, "Phone Two", false, false, 0, false, false)
                .phone(OTHER, "Kid's iPad", false, false, 0, false, false);
        Run s = new Run(alex, TWO, 2, "driver switch");
        boolean named = false;
        for (String l : s.lines) {
            String low = l.toLowerCase(java.util.Locale.ROOT);
            named |= low.contains("alex") || low.contains("pixel") || low.contains("ipad") || low.contains("kid")
                    || low.contains("phone two");
        }
        check(!s.lines.isEmpty() && !named, "no part of any phone's name in any line");
        check(s.find("0s: other phone 1 3303 connected y favourite n") != null
                && s.find("0s: driver 2's phone 2202 connected n") != null
                && s.find("0s: other phone 2 4404 connected n") != null
                && s.find("20s: other phone 1 3303") != null && s.find("20s: other phone 2 4404") != null,
                "roles: driver's phone, then other phone 1, 2 the same through the switch");
        check(s.find("connect=threw java.lang.SecurityException: (name) is busy") != null,
                "a name inside the car's answer is scrubbed");
        PhoneFollow.Roles roles = new PhoneFollow.Roles("aa:bb:cc:00:11:01", null);
        check("driver 1's phone".equals(roles.of(ONE)) && "other phone 1".equals(roles.of(TWO))
                && "other phone 1".equals(roles.of(TWO)), "roles: address case doesn't matter, numbers stick");

        androidAuto();

        System.out.println(fails == 0 ? "PhoneFollowTest: all passed" : "PhoneFollowTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
