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
        /** a phone that is in the car but doesn't come on while another has the screen (J7GXQT) */
        String shy;
        /** a phone asked for without being connected: the car takes the other one off, looks for
         *  it for 20 s, then gives up; one that is there is on after comeMs */
        private String sought;
        private long soughtAt;
        long comeMs = 12_000;
        /** a phone whose link never comes up: the car lists it as connected and on Android Auto while
         *  it calls it, then drops it (TDAD4D, DC64DU) */
        String fails;
        long callMs = 30_000;
        /** how many times its link fails before it comes up like any other */
        int failTimes = Integer.MAX_VALUE;
        /** the car calls this phone by itself as soon as no other is on */
        String selfStart;
        /** letGo says no and does it */
        boolean dropAnyway;
        /** the service doesn't take a link for this phone */
        String refuse;
        /** the car calls this phone by itself at recallAt, and drops it after recallMs */
        String recall;
        long recallAt, recallMs;
        /** this phone leaves the car */
        String leaves;
        long leavesAt, deafTo = Long.MAX_VALUE;
        private long callEnd = -1;
        private boolean onBefore;
        /** a link that takes this long to come up: listed at once, up later */
        long slowMs;
        private long upAt;
        /** how often the switch said it's about to move a link, and what had been asked by then */
        final List<String> links = new ArrayList<>();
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
            if (sought != null && now - soughtAt >= (sought.equals(away) ? 20_000 : comeMs)) {
                if (sought.equals(away)) air.put(sought, 0);
                else on.get(sought)[0] = true;
                sought = null;
            }
            if (callEnd >= 0 && now >= callEnd) {
                air.put(fails, 0);
                on.get(fails)[0] = onBefore;
                callEnd = -1;
            }
            for (String m : offAt.keySet()) if (now >= offAt.get(m)) air.put(m, 0);
            offAt.values().removeIf(t -> now >= t);
            if (selfStart != null && !busy()) {
                String m = selfStart;
                selfStart = null;
                link(new PhonePlan.Phone(m, "", true, false), 1024);
            }
            if (leaves != null && now >= leavesAt) on.get(leaves)[0] = false;
            if (recall != null && now >= recallAt) {
                air.put(recall, now < recallAt + recallMs ? 1024 : 0);
                if (now >= recallAt + recallMs) recall = null;
            }
            if (comesBack != null && now >= backAt && !busy()) air.put(comesBack, 1024);
            for (String m : on.keySet()) {
                boolean[] b = on.get(m);
                l.add(new PhonePlan.Phone(m, names.get(m), b[0] && onlineKnown(), b[1], air.get(m),
                        air.get(m) != 0 && !m.equals(sought) && !(m.equals(fails) && callEnd >= 0) && !(m.equals(recall) && now >= recallAt) && now >= upAt, b[2], b[3], android.contains(m)));
            }
            return l;
        }

        public boolean onlineKnown() {
            return onlineKnown && (deafFrom < 0 || now < deafFrom || now >= deafTo);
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
            if (con.ok && !p.mac.equals(away) && !(p.mac.equals(shy) && busy())) on.get(p.mac)[0] = true;
            return ask("connect", p, con);
        }

        public PhoneFollow.Reply letGo(PhonePlan.Phone p) {
            if (let.ok && !p.mac.equals(sticky)) {
                if (offMs == 0) air.put(p.mac, 0);
                else offAt.put(p.mac, now + offMs);
            }
            if (dropAnyway) air.put(p.mac, 0);
            return ask("letGo", p, let);
        }

        public PhoneFollow.Reply carPlay(PhonePlan.Phone p) {
            if (cp.ok) link(p, 512);
            return ask("carPlay", p, cp);
        }

        /** on a home Wi-Fi, and how long its address stays once Wi-Fi is told to go off */
        boolean home;
        long homeStays = 700, homeGoneAt = -1;

        boolean home() {
            return home && (homeGoneAt < 0 || now < homeGoneAt);
        }

        void wifiOff() {
            if (homeGoneAt < 0) homeGoneAt = now + homeStays;
        }

        private void link(PhonePlan.Phone p, int kind) {
            // Android Auto: the phone is told the home Wi-Fi's address, calls for 30 s and gives
            // up. The car switches Wi-Fi off in the same breath, too late for this one.
            if (kind == 1024 && home()) {
                fails = p.mac;
                failTimes = 1;
                wifiOff();
            }
            if (p.mac.equals(fails) && failTimes-- > 0) {
                for (String m : air.keySet()) air.put(m, 0);
                onBefore = on.get(p.mac)[0];
                on.get(p.mac)[0] = true;
                air.put(p.mac, kind);
                callEnd = now + callMs;
                return;
            }
            upAt = now + slowMs;
            if (!on.get(p.mac)[0]) {
                for (String m : air.keySet()) air.put(m, 0);
                sought = p.mac;
                soughtAt = now;
            } else if (sought != null) {   // asked for by the user: the car stops looking for the first
                air.put(sought, 0);
                sought = null;
            } else if (busy()) return;
            air.put(p.mac, kind);
        }

        private boolean busy() {
            for (int v : air.values()) if (v != 0) return true;
            return false;
        }

        public PhoneFollow.Reply androidAuto(PhonePlan.Phone p) {
            if (p.mac.equals(refuse)) return ask("androidAuto", p, new PhoneFollow.Reply(false, "no service"));
            if (aa.ok) link(p, 1024);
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
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "androidAuto 1101")), "the driver changed half-way: theirs not asked, the other one gets it back (" + car.asked + ")");
        // the command number couldn't be read: nothing sent, and the line says so
        car = android();
        car.aa = new PhoneFollow.Reply(false, "no command number");
        r = new Run(car, TWO, 2, "driver switch");
        check(r.find("Android Auto refused (no command number), Android Auto back on the other phone refused (no command number); after 8 s their phone is connected") != null && r.find("45s") == null,
                "no command number: the line says so (" + r.find("phone for driver") + ")");
    }

    /** What the app remembers between switches, and what happens around one. */
    static class Life implements PhoneFollow.Still {
        boolean on = true, may = true;
        PhonePlan.Phone owed;

        public PhonePlan.Phone owed() {
            return owed;
        }

        public void owe(PhonePlan.Phone p) {
            owed = p;
        }

        Boolean seen;
        int driverFor = Integer.MAX_VALUE;

        public boolean driver() {
            return driverFor-- > 0;
        }

        public boolean parked() {
            return true;
        }

        public boolean carOn() {
            return on;
        }

        public boolean mayAskAway() {
            return may;
        }

        public void seen(boolean connected) {
            seen = connected;
        }
    }

    /** The driver's phone isn't on Bluetooth and doesn't come on while the other has the screen. */
    static void notConnected() {
        // J7GXQT 10:29:13 and 10:31:34: Android Auto on the other phone, theirs in the car but not on
        FakeCar car = android();
        car.on.get(TWO)[0] = false;
        car.shy = TWO;
        Life life = new Life();
        Run r = new Run(car, TWO, 2, "driver switch", life);
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "androidAuto 2202")) && car.air.get(TWO) == 1024 && car.air.get(ONE) == 0,
                "J7GXQT: asked for all the same, and it comes (" + car.asked + ")");
        check(r.find("connect asked, their phone didn't come on, Android Auto asked for it anyway, on it after 12 s; after 8 s their phone is on Android Auto") != null,
                "...the summary (" + r.find("phone for driver") + ")");
        check(Boolean.TRUE.equals(life.seen) && r.dones == 1 && r.find("45s") != null, "...remembered as here, looked at again at 45 s");
        // CarPlay the same way
        car = oneOn();
        car.shy = TWO;
        new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "carPlay 2202")) && car.air.get(TWO) == 512, "an iPhone: CarPlay (" + car.asked + ")");

        // at home: the other phone gets it back, once, and the next start leaves it alone
        for (int kind : new int[]{512, 1024}) {
            car = kind == 512 ? oneOn() : android();
            car.on.get(TWO)[0] = false;
            car.away = TWO;
            life = new Life();
            r = new Run(car, TWO, 2, "car start", life);
            String link = kind == 512 ? "carPlay" : "androidAuto";
            check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", link + " 2202", link + " 1101")) && car.air.get(ONE) == kind && car.on.get(ONE)[0],
                    "not in the car: the other phone gets " + link + " back (" + car.asked + ")");
            check(r.find("it didn't come in 40 s, " + (kind == 512 ? "CarPlay" : "Android Auto") + " asked back on the other phone") != null && Boolean.FALSE.equals(life.seen),
                    "...said and remembered (" + r.find("phone for driver") + ")");
            check(r.doneAt == (PhoneFollow.ON_S + PhoneFollow.FIND_S + 8) * 1000L && r.dones == 1, "...and it ends: the next switch may start after " + r.doneAt / 1000 + " s");
            car.asked.clear();
            life = new Life();
            life.may = false;
            r = new Run(car, TWO, 2, "car start", life);
            check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202")) && car.air.get(ONE) == kind && r.find("it didn't come last time either") != null,
                    "the next start: the other phone keeps it (" + car.asked + ")");
        }
        // the other phone came back on it by itself meanwhile: not asked for twice
        car = android();
        car.on.get(TWO)[0] = false;
        car.away = TWO;
        car.comesBack = ONE;
        car.backAt = 40_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(!car.asked.contains("androidAuto 1101") && r.find("the other phone is back on") != null, "back by itself: nothing asked (" + car.asked + ")");

        // never on wireless here, on a cable, or nobody else connected: not asked for
        car = oneOn();
        car.away = TWO;
        car.on.get(TWO)[3] = false;
        new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202")) && car.air.get(ONE) == 512, "never on it in this car: the other phone left alone (" + car.asked + ")");
        car = new FakeCar().phone(ONE, "Phone One", true, true, 0, true, true).phone(TWO, "Phone Two", false, false, 0, false, true);
        car.away = TWO;
        new Run(car, TWO, 2, "driver switch");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202")), "the other one on a cable: left alone (" + car.asked + ")");
        car = new FakeCar().phone(ONE, "Phone One", false, false, 0, false, true).phone(TWO, "Phone Two", false, false, 0, false, true);
        car.away = TWO;
        new Run(car, TWO, 2, "car start");
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202")), "no phone in the car: the car finds one by itself (" + car.asked + ")");

        // the driver is switched back while the car looks for it: the other phone gets it back at once
        car = oneOn();
        car.away = TWO;
        life = new Life();
        life.driverFor = 3;
        r = new Run(car, TWO, 2, "driver switch", life);
        check(car.air.get(ONE) == 512 && r.find("the driver changed, CarPlay asked back on the other phone") != null && r.doneAt < 40_000, "switched back: given back at once (" + r.find("phone for driver") + ")");
        // the car goes off: nothing more is sent to it
        final FakeCar gone = oneOn();
        gone.away = TWO;
        new Run(gone, TWO, 2, "driver switch", new Life() {
            public boolean carOn() {
                return gone.now < 20_000;
            }
        });
        check(gone.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "carPlay 2202")), "car off: nothing more is asked (" + gone.asked + ")");
        // driven off before it was asked for: the next Park does it
        car = oneOn();
        car.away = TWO;
        r = new Run(car, TWO, 2, "driver switch", still(new boolean[]{true}, new boolean[]{false}));
        check(car.air.get(ONE) == 512 && !r.through, "driven off first: the other phone keeps it, done at the next Park");
    }

    /** steadyau, 30 Dec, exp7: the car said "on Android Auto" while it was only calling the phone. */
    static void neverCameUp() {
        // TDAD4D 07:51:59: both on Bluetooth, driver 1's phone listed on it to 20 s, off it at 45
        FakeCar car = android();
        car.fails = TWO;
        Run r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "androidAuto 2202", "androidAuto 1101"))
                && car.air.get(ONE) == 1024 && car.air.get(TWO) == 0, "TDAD4D: it never came up, the other phone gets it back (" + car.asked + ")");
        check(r.find("after 8 s their phone is connecting to Android Auto") != null, "...at 8 s it isn't called on it yet (" + r.find("phone for driver") + ")");
        check(r.find("8s: driver 2's phone 2202 connected y favourite y connecting to Android Auto") != null, "...nor in the look");
        check(r.find("Android Auto didn't come up on their phone, Android Auto asked back on the other phone") != null, "...and the end is said");
        check(r.dones == 1 && r.doneAt == 9000, "...the next switch isn't held back by it");

        // DC64DU 08:10:54: theirs not on Bluetooth, nobody on Android Auto. Listed as connected while called
        car = android();
        car.air.put(ONE, 0);
        car.on.get(TWO)[0] = false;
        car.fails = TWO;
        car.con = no();
        Life life = new Life();
        r = new Run(car, TWO, 2, "driver switch", life);
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "androidAuto 2202")), "DC64DU: nobody had it, nobody is asked back (" + car.asked + ")");
        check(r.find("on it after") == null && r.find("it didn't come in 30 s") != null && Boolean.FALSE.equals(life.seen),
                "...not called a success (" + r.find("phone for driver") + ")");
        // the same with the other phone on it: given back, once
        car = android();
        car.on.get(TWO)[0] = false;
        car.fails = TWO;
        car.con = no();
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "connect 2202", "androidAuto 2202", "androidAuto 1101")) && car.air.get(ONE) == 1024,
                "called in vain: given back once (" + car.asked + ")");

        // slow but it comes: 50 s, seen through and nothing taken from it
        car = android();
        car.slowMs = 50_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "androidAuto 2202")) && car.air.get(TWO) == 1024, "up after 50 s: left alone (" + car.asked + ")");
        // never up, never off: the watch ends, and a link that's on its way isn't cut
        car = android();
        car.slowMs = 3_600_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.now <= 90_000 && car.disconnected && car.asked.size() == 3, "connecting for ever: the watch ends at " + car.now / 1000 + " s");
        // the car can't say at the end: nothing is moved blind
        car = android();
        car.fails = TWO;
        car.deafFrom = 40_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(!car.asked.contains("androidAuto 1101"), "the car can't say: nothing asked (" + car.asked + ")");
        car = android();
        car.fails = TWO;
        car.failFrom = 40_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.disconnected && !car.asked.contains("androidAuto 1101"), "the service gone at the end: nothing thrown, nothing asked");

        // the driver was switched back, or the car went off, meanwhile: nothing more from this one
        final FakeCar back = android();
        back.fails = TWO;
        new Run(back, TWO, 2, "driver switch", new Life() {
            public boolean driver() {
                return back.now < 30_000;
            }
        });
        check(back.asked.contains("androidAuto 1101") && back.air.get(ONE) == 1024, "switched meanwhile to a driver with no phone, so no newer switch: still given back (" + back.asked + ")");
        final FakeCar off = android();
        off.fails = TWO;
        new Run(off, TWO, 2, "driver switch", new Life() {
            public boolean carOn() {
                return off.now < 30_000;
            }
        });
        check(!off.asked.contains("androidAuto 1101"), "car off meanwhile: nothing more is asked (" + off.asked + ")");
        // the same driver picked again meanwhile: only the newest switch gives it back
        final FakeCar twice = android();
        twice.fails = TWO;
        PhoneFollow.run(twice, TWO, ONE, TWO, 2, "driver switch", new Life(), ms -> {
            twice.now += ms;
            if (twice.now == 21_000) new Run(both(), TWO, 2, "driver switch");
        }, l -> { }, () -> { });
        check(!twice.asked.contains("androidAuto 1101"), "a newer switch has started: left to it (" + twice.asked + ")");

        // the car starts the link on their phone by itself once the other is off, and it fails
        car = android();
        car.selfStart = TWO;
        car.fails = TWO;
        life = new Life();
        r = new Run(car, TWO, 2, "driver switch", life);
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "androidAuto 1101")) && car.air.get(ONE) == 1024,
                "the car called it by itself and it never came: given back (" + car.asked + ")");
        check(life.owed == null, "...and nothing is owed any more");
        // theirs refused after the other one was let go
        car = android();
        car.refuse = TWO;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.air.get(ONE) == 1024 && r.find("Android Auto refused (no service), Android Auto asked back on the other phone") != null,
                "refused after the other was let go: given back at once (" + r.find("phone for driver") + ")");

        // tapped 2, 1, 2: the newer switch asks nothing new (the car is calling), and takes the debt over
        final FakeCar tap = android();
        tap.fails = TWO;
        tap.callMs = 40_000;
        final Life shared = new Life();
        PhoneFollow.run(tap, TWO, ONE, TWO, 2, "driver switch", shared, ms -> {
            tap.now += ms;
            if (tap.now == 21_000) new Run(tap, TWO, 2, "driver switch", shared);
        }, l -> { }, () -> { });
        check(tap.air.get(ONE) == 1024 && tap.asked.indexOf("androidAuto 1101") == tap.asked.lastIndexOf("androidAuto 1101"),
                "tapped again while it's called: the other phone still gets it back, once (" + tap.asked + ")");

        // the other phone is being called again by the car, and drops: that isn't "back on"
        car = android();
        car.fails = TWO;
        car.recall = ONE;
        car.recallAt = 40_000;
        car.recallMs = 12_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.air.get(ONE) == 1024 && car.asked.contains("androidAuto 1101"), "the other one only being called at 45 s: waited for, then asked (" + car.asked + ")");
        // the other phone has left the car: not called after
        car = android();
        car.fails = TWO;
        car.leaves = ONE;
        car.leavesAt = 30_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(!car.asked.contains("androidAuto 1101") && r.find("the other phone isn't connected any more") != null, "the other phone has gone: not asked (" + car.asked + ")");

        // one look the car doesn't answer, at 45 s: looked again
        car = android();
        car.fails = TWO;
        car.deafFrom = 44_000;
        car.deafTo = 48_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.air.get(ONE) == 1024, "one look without an answer: looked again, given back (" + car.asked + ")");
        car = android();
        car.fails = TWO;
        car.deafFrom = 40_000;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(r.find("the car doesn't say whether Android Auto came up") != null && car.now < 90_000, "never an answer: said, and it ends (" + car.now / 1000 + " s)");
        // not known at the end of the wait for a phone that wasn't connected: not "didn't come"
        car = android();
        car.on.get(TWO)[0] = false;
        car.fails = TWO;
        car.con = no();
        car.deafFrom = 30_000;
        life = new Life();
        r = new Run(car, TWO, 2, "driver switch", life);
        check(r.find("it didn't come in") == null && life.seen == null, "no answer isn't 'didn't come' (" + r.find("phone for driver") + ")");
        // the asking back is looked at too: the car's yes proves nothing
        car = android();
        car.fails = TWO;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(r.find("asked back 20s: driver 1's phone 1101 connected y favourite n on Android Auto") != null, "looked at after it was asked back");

        // back to driver 1 while theirs failed and left: driver 1's own phone was the one it was taken from
        car = android();
        car.air.put(ONE, 0);
        car.on.get(ONE)[1] = false;
        car.on.get(TWO)[0] = false;
        car.on.get(TWO)[1] = true;
        life = new Life();
        life.owed = new PhonePlan.Phone(ONE, "", true, false, 1024, false, false, true);
        r = new Run(car, ONE, 1, "driver switch", life);
        check(car.air.get(ONE) == 1024 && life.owed == null, "switched back: driver 1's phone is put back on it (" + car.asked + ")");

        // a newer switch that stops early still pays what an older one left
        for (boolean refused : new boolean[]{true, false}) {
            car = android();
            car.air.put(ONE, 0);
            car.on.get(TWO)[0] = false;
            car.con = no();
            if (refused) car.refuse = TWO;
            life = refused ? new Life() : new Life() {
                public boolean parked() {
                    return false;
                }
            };
            life.owed = new PhonePlan.Phone(ONE, "", true, true, 1024, false, false, true);
            r = new Run(car, TWO, 2, "driver switch", life);
            check(car.air.get(ONE) == 1024 && life.owed == null && car.asked.indexOf("androidAuto 1101") == car.asked.lastIndexOf("androidAuto 1101"),
                    (refused ? "refused" : "driven off") + ": the other phone still gets it back, once (" + car.asked + ")");
        }
        // letting go refused, and the car drops it all the same when theirs is called
        car = android();
        car.let = no();
        car.fails = TWO;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(!car.asked.contains("androidAuto 2202") || car.air.get(ONE) == 1024, "letting go refused: not left with neither (" + car.asked + ")");
        car = android();
        car.let = no();
        car.selfStart = TWO;
        car.fails = TWO;
        car.offMs = 0;
        car.dropAnyway = true;
        r = new Run(car, TWO, 2, "driver switch", new Life());
        check(car.air.get(ONE) == 1024, "let go says no but it drops: given back (" + car.asked + ")");

        // a phone that takes its time keeps Wi-Fi still the whole while
        final FakeCar lng = android();
        lng.on.get(TWO)[0] = false;
        lng.fails = TWO;
        lng.con = no();
        lng.callMs = 100_000;
        final long[] last = {0, 0};
        new Run(lng, TWO, 2, "driver switch", new Life() {
            public void linking() {
                if (last[0] > 0) last[1] = Math.max(last[1], lng.now - last[0]);
                last[0] = lng.now;
            }
        });
        check(last[0] > 90_000 && last[1] < WifiHold.HOLD_MS, "called for 100 s: the hold is renewed (last at " + last[0] / 1000 + " s, longest gap " + last[1] / 1000 + ")");

        // Wi-Fi is asked to keep still before each step that moves a link
        final FakeCar w = android();
        w.fails = TWO;
        new Run(w, TWO, 2, "driver switch", new Life() {
            public void linking() {
                w.links.add(String.valueOf(w.asked.size()));
            }
        });
        check(w.links.equals(Arrays.asList("1", "2", "3")), "Wi-Fi held before letGo, Android Auto and giving back (" + w.links + ")");
    }

    /** steadyau's car at a start (289YXF, 1 Jan, 0.10.28): both phones on Bluetooth, driver 1's the
     *  favourite, nobody on Android Auto and the car not calling either. */
    static FakeCar atStart() {
        FakeCar car = android();
        car.air.put(ONE, 0);
        car.fails = ONE;
        return car;
    }

    /** 289YXF 06:45:47: the app asked for Android Auto on the driver's phone, the car called it
     *  for 20 s and more and gave up before 45 s, and the app left it at that: he had to switch
     *  the car off and on. Nobody else had it, so there was nobody to give it back to. */
    static void askedAgain() {
        final String again = "Android Auto didn't come up on their phone, asked once more";
        FakeCar car = atStart();
        car.failTimes = 1;
        Run r = new Run(car, ONE, 1, "car start", new Life());
        check(r.lines.contains("phone for driver 1 (car start): favourite set, Android Auto asked; after 8 s their phone is connecting to Android Auto, the other one still on Bluetooth")
                && r.has("20s: driver 1's phone 1101 connected y favourite y connecting to Android Auto", 20000)
                && r.has("45s: driver 1's phone 1101 connected y favourite y", 45000), "289YXF: the start as the report has it (" + r.find("phone for driver") + ")");
        check(car.asked.equals(Arrays.asList("setFavorite 1101", "androidAuto 1101", "androidAuto 1101")) && car.air.get(ONE) == 1024,
                "289YXF: it didn't come up and nobody else had it: asked once more, and it's on (" + car.asked + ")");
        check(r.has("phone for driver 1 (car start): " + again, 45000), "...said in the event log (" + r.find("didn't come up") + ")");
        check(r.find("asked again: androidAuto=1") != null && r.find("asked again: driver 1's phone 1101 connected y favourite y on Android Auto") != null,
                "...the car's answer and a look after it");
        check(r.lines.contains("phone for driver 1 (car start): Android Auto came up on their phone after that, in 2 s"), "...and how it ended (" + r.lines.get(r.lines.size() - 1) + ")");
        check(r.dones == 1 && r.doneAt == 8000 && car.disconnected, "...the next switch isn't held back by it");

        // it never comes: one more ask, not a third, and the watch ends
        car = atStart();
        r = new Run(car, ONE, 1, "car start", new Life());
        check(car.asked.equals(Arrays.asList("setFavorite 1101", "androidAuto 1101", "androidAuto 1101")) && car.air.get(ONE) == 0,
                "never comes: asked twice, no more (" + car.asked + ")");
        check(r.lines.contains("phone for driver 1 (car start): Android Auto still didn't come up on their phone, left at that") && car.now <= 110_000 && car.disconnected,
                "...said, and it ends at " + car.now / 1000 + " s (" + r.lines.get(r.lines.size() - 1) + ")");
        // called for longer than the watch: left at that, never cut
        car = atStart();
        car.failTimes = 1;
        car.slowMs = 3_600_000;
        r = new Run(car, ONE, 1, "car start", new Life());
        check(car.asked.size() == 3 && car.air.get(ONE) == 1024 && car.now <= 110_000 && r.find("is still connecting on their phone, left at that") != null,
                "still being called a minute after the second ask: left alone (" + r.lines.get(r.lines.size() - 1) + ")");

        // not asked again: driven off, another phone on it by then, the driver changed, their phone gone, the car off
        final FakeCar gone = atStart();
        r = new Run(gone, ONE, 1, "car start", new Life() {
            public boolean parked() {
                return gone.now < 30_000;
            }
        });
        check(gone.asked.equals(Arrays.asList("setFavorite 1101", "androidAuto 1101")) && r.lines.contains("phone for driver 1 (car start): Android Auto didn't come up on their phone"),
                "driven off meanwhile: not asked again, nothing comes up over what the driver has open (" + gone.asked + ")");
        car = atStart();
        car.comesBack = TWO;
        car.backAt = 40_000;
        r = new Run(car, ONE, 1, "car start", new Life());
        check(car.asked.size() == 2 && car.air.get(TWO) == 1024, "the car put the other phone on it meanwhile: left alone (" + car.asked + ")");
        final FakeCar changed = atStart();
        new Run(changed, ONE, 1, "car start", new Life() {
            public boolean driver() {
                return changed.now < 30_000;
            }
        });
        check(changed.asked.size() == 2, "the driver changed meanwhile: not asked again (" + changed.asked + ")");
        car = atStart();
        car.leaves = ONE;
        car.leavesAt = 40_000;
        r = new Run(car, ONE, 1, "car start", new Life());
        check(car.asked.size() == 2, "their phone isn't connected any more: not asked again (" + car.asked + ")");
        final FakeCar off = atStart();
        new Run(off, ONE, 1, "car start", new Life() {
            public boolean carOn() {
                return off.now < 30_000;
            }
        });
        check(off.asked.size() == 2, "car off meanwhile: not asked again (" + off.asked + ")");
        final FakeCar offLate = atStart();
        r = new Run(offLate, ONE, 1, "car start", new Life() {
            public boolean carOn() {
                return offLate.now < 50_000;
            }
        });
        check(offLate.asked.size() == 3 && r.find("after that") == null && r.find("still didn't") == null && offLate.now < 60_000, "car off after the second ask: the watch stops, nothing said");

        // the car called their phone by itself and gave up: asked for once
        car = atStart();
        car.failTimes = 1;
        car.selfStart = ONE;
        r = new Run(car, ONE, 1, "car start", new Life());
        check(car.asked.equals(Arrays.asList("setFavorite 1101", "androidAuto 1101")) && car.air.get(ONE) == 1024
                && r.find("favourite set, Android Auto on its way") != null && r.find("Android Auto didn't come up on their phone, asked for it") != null,
                "the car's own call failed: asked for once (" + car.asked + ")");

        // Wi-Fi keeps still for the second ask too, and the log says what the car's Wi-Fi was doing
        final FakeCar w = atStart();
        w.failTimes = 1;
        r = new Run(w, ONE, 1, "car start", new Life() {
            public void linking() {
                w.links.add(String.valueOf(w.asked.size()));
            }

            public String radio() {
                return w.asked.size() < 2 ? "on, joined" : "off";
            }
        });
        check(w.links.size() >= 2 && w.links.get(0).equals("1") && w.links.get(1).equals("2"), "Wi-Fi held before each ask (" + w.links + ")");
        check(r.find("chose driver 1's phone 1101: setFavorite=1 androidAuto=1; car Wi-Fi on, joined") != null && r.find("asked again: androidAuto=1; car Wi-Fi off") != null,
                "the car's Wi-Fi at each ask is in the log (" + r.find("chose") + ")");
        check(new Run(atStart(), ONE, 1, "car start", new Life()).find("car Wi-Fi") == null, "Wi-Fi not known: nothing said about it");
    }

    /** A car on a home Wi-Fi that the app can (or can't) switch off. */
    static class AtHome extends Life {
        final FakeCar car;
        boolean can = true;
        int backOn;

        AtHome(FakeCar car) {
            this.car = car;
            car.home = true;
        }

        public boolean homeWifi() {
            return car.home();
        }

        public boolean wifiOff() {
            car.asked.add("wifiOff");
            if (can) car.wifiOff();
            return can;
        }

        public void wifiOn() {
            backOn++;
        }
    }

    /** steadyau, WUVCHH, 2 Jan 07:40:27, 0.10.29-exp1: a driver switch with the car's Wi-Fi "on,
     *  joined". The new driver's phone never came up and the other one got Android Auto back. */
    static void homeWifi() {
        FakeCar car = android();
        AtHome life = new AtHome(car);
        Run r = new Run(car, TWO, 2, "driver switch", life);
        check(car.asked.equals(Arrays.asList("setFavorite 2202", "letGo 1101", "wifiOff", "androidAuto 2202")) && car.air.get(TWO) == 1024,
                "WUVCHH: off the home Wi-Fi first, and Android Auto comes up on the driver's phone (" + car.asked + ")");
        check(r.find("homeWifi=off after 750ms androidAuto=1") != null && r.find("didn't come up") == null, "...and the log says so (" + r.find("chose") + ")");
        check(life.backOn == 0, "...Wi-Fi is left to the car and Keep Wi-Fi after that");

        // the report's own night: nobody switches Wi-Fi off in time
        car = android();
        life = new AtHome(car);
        life.can = false;
        r = new Run(car, TWO, 2, "driver switch", life);
        check(r.find("homeWifi=couldn't switch off") != null && r.find("Android Auto didn't come up on their phone, Android Auto asked back on the other phone") != null
                && car.air.get(ONE) == 1024, "debugging off: as before, asked anyway and given back (" + r.find("didn't come up") + ")");

        // the address never goes: asked anyway after 6 s
        car = android();
        car.homeStays = 3_600_000;
        r = new Run(car, TWO, 2, "driver switch", new AtHome(car));
        check(r.find("homeWifi=still there after 6000ms androidAuto=1") != null, "the address stays: asked anyway after 6 s (" + r.find("chose") + ")");

        // not on a home Wi-Fi, or CarPlay: Wi-Fi isn't touched
        car = android();
        life = new AtHome(car);
        car.home = false;
        new Run(car, TWO, 2, "driver switch", life);
        check(!car.asked.contains("wifiOff") && car.air.get(TWO) == 1024, "not joined: Wi-Fi not touched (" + car.asked + ")");
        car = both();
        new Run(car, TWO, 2, "driver switch", new AtHome(car));
        check(!car.asked.contains("wifiOff") && car.air.get(TWO) == 512, "CarPlay: Wi-Fi not touched (" + car.asked + ")");

        // the driver changed while Wi-Fi was going off: the first phone gets it back
        final FakeCar ch = android();
        r = new Run(ch, TWO, 2, "driver switch", new AtHome(ch) {
            public boolean driver() {
                return !ch.asked.contains("wifiOff");
            }
        });
        check(!ch.asked.contains("androidAuto 2202") && ch.asked.contains("androidAuto 1101") && ch.air.get(ONE) == 1024,
                "the driver changed meanwhile: theirs not asked, the other one gets it back (" + ch.asked + ")");
        // the car's service refuses: Wi-Fi goes back on
        car = android();
        car.aa = no();
        life = new AtHome(car);
        new Run(car, TWO, 2, "driver switch", life);
        check(life.backOn == 1, "Android Auto refused: Wi-Fi back on, once (" + life.backOn + ")");

        // a switch that failed left a debt to this very phone; it comes up on the second ask: paid
        car = atStart();
        car.failTimes = 1;
        Life debt = new Life();
        debt.owed = new PhonePlan.Phone(ONE, "Phone One", true, false);
        new Run(car, ONE, 1, "driver switch", debt);
        check(car.air.get(ONE) == 1024 && debt.owed == null, "up on the second ask: nothing is owed any more");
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
        notConnected();
        neverCameUp();
        askedAgain();
        homeWifi();

        System.out.println(fails == 0 ? "PhoneFollowTest: all passed" : "PhoneFollowTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
