package au.jaso.naglab;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/** Trips from the car's counters. Readings below are from the owner's drive on 2026-11-11. */
public class TripsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static final Calendar CAL = Calendar.getInstance(TimeZone.getTimeZone("Australia/Brisbane"));

    static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Australia/Brisbane"));
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static Trips.Reading r(long wall, float km, int min, float kwh, float odo, int soc, int gear) {
        Trips.Reading x = new Trips.Reading();
        x.wall = wall;
        x.km = Trips.Reading.km(km);
        x.min = Trips.Reading.min(min);
        x.kwh = Trips.Reading.kwh(kwh);
        x.odo = Trips.Reading.odo(odo);
        x.soc = Trips.Reading.soc(soc);
        x.gear = gear;
        return x;
    }

    static Trips.Trip trip(long start, long end, float km, int min, float kwh, float odoStart, float odoEnd, int socStart, int socEnd) {
        Trips.Trip t = new Trips.Trip();
        t.start = start;
        t.end = end;
        t.km = km;
        t.min = min;
        t.kwh = kwh;
        t.odoStart = odoStart;
        t.odoEnd = odoEnd;
        t.socStart = socStart;
        t.socEnd = socEnd;
        return t;
    }

    /** A drive as the app sees it: a look a minute, the car's counters rising evenly from zero. */
    static void drive28(Trips.Tracker t, long from, int mins, float km, float kwh, float odo0, int soc0, int soc1) {
        for (int m = 0; m <= mins; m++) {
            float f = (float) m / mins, kmNow = Math.round(km * f * 10f) / 10f;
            t.update(r(from + m * 60_000L, kmNow, m, Math.round(kwh * f * 10f) / 10f, odo0 + kmNow,
                    soc0 - Math.round((soc0 - soc1) * f), m == 0 ? 1 : 4));
        }
    }

    static Trips.Reading parkedLook(long wall, int min, float kwh) {
        Trips.Reading x = new Trips.Reading();
        x.wall = wall;
        x.km = Trips.Reading.km(0f);
        x.min = Trips.Reading.min(min);
        x.kwh = Trips.Reading.kwh(kwh);
        x.odo = Trips.Reading.odo(1000f);
        x.soc = Trips.Reading.soc(60);
        x.gear = 1;
        return x;
    }

    /** A drive, the car off, 1.5 kWh in 16 minutes, the next drive: counted whether or not the
     *  app looks once a minute while it charges, whatever level the battery is at. */
    private static void slowTopUp() {
        for (boolean awake : new boolean[]{false, true}) {
            int n = 0, hit = 0;
            for (double from = 60; from < 68; from += 0.05) {
                Trips.Tracker t = new Trips.Tracker();
                List<Trips.Trip> done = new ArrayList<>();
                double bat = from;
                long t0 = at(2026, 11, 29, 15, 0);
                for (int m = 0; m <= 12; m++) topUpLook(t, done, t0 + m * 60_000L, m, m, 9000 + m, bat = from - m * 0.18);
                for (int m = 1; m <= 16; m++) {
                    bat += 1.5 / 16;
                    if (awake) topUpLook(t, done, t0 + (12 + m) * 60_000L, 12, 12, 9012, bat);
                }
                for (int m = 0; m <= 5; m++) topUpLook(t, done, t0 + (30 + m) * 60_000L, m, m, 9012 + m, bat - m * 0.18);
                n++;
                hit += Trips.charges(done, t.current).size();
            }
            check(hit == n, "1.5 kWh slow top-up, app " + (awake ? "looking every minute" : "not looking") + ": counted at " + hit + " of " + n + " battery levels");
        }
    }

    /** The car left on at the charger and driven on: its counters run straight through, and the
     *  charge used to show nowhere (0.10.28-exp6 and earlier). */
    private static void chargedMidDrive() {
        final long t0 = at(2026, 11, 29, 14, 0);
        // owner, 29 Dec: 1.5 kWh in 16 minutes; a fast charge; one with the clock passing two hours
        float[][] how = {{1.5f, 16}, {24.8f, 20}, {30f, 150}};
        for (float[] c : how) {
            String what = c[0] + " kWh in " + (int) c[1] + " min, car left on: ";
            Trips.Tracker t = new Trips.Tracker();
            List<Trips.Trip> done = new ArrayList<>();
            double bat = 41;
            for (int m = 0; m <= 12; m++) carOnLook(t, done, t0, m, m, m * 0.18f, bat = 41 - m * 0.18, true);
            int n = 12;
            for (int m = 1; m <= c[1]; m++) carOnLook(t, done, t0, ++n, 12, 2.16f + m * 0.01f, bat += c[0] / c[1], true);
            check(done.isEmpty() && t.current.km == 12f, what + "nothing changes while it stands there");
            // 5 minutes more in P with the climate on, then off; the app is stopped half-way
            for (int m = 1; m <= 5; m++) carOnLook(t, done, t0, ++n, 12, 2.16f + c[1] * 0.01f + m * 0.02f, bat -= 0.02, true);
            float used = 2.16f + c[1] * 0.01f + 0.1f;
            for (int m = 1; m <= 12; m++) {
                if (m == 6) {
                    Trips.Trip saved = Trips.Trip.parse(t.current.line());
                    check(saved != null && saved.cut(), what + "the drive on is saved as one that goes on");
                    t = new Trips.Tracker();
                    t.current = saved;
                    t.current.unseen = true;
                }
                carOnLook(t, done, t0, ++n, 12 + m, used + m * 0.18f, bat -= 0.18, false);
            }
            List<Trips.Charge> got = Trips.charges(done, t.current);
            check(got.size() == 1 && Math.abs(got.get(0).kwh() - c[0]) < 0.45f, what + "the charge is there ("
                    + (got.isEmpty() ? "none" : got.get(0).kwh() + " kWh") + ")");
            Trips.Trip a = done.get(0), b = t.current;
            check(done.size() == 1 && a.km == 12f && a.min >= 12 && a.min <= 18 && a.end <= t0 + 19 * 60_000L,
                    what + "the drive there: 12 km, " + a.min + " min (a slow charge shows after a few minutes)");
            check(Math.abs(b.km - 12f) < 0.01f && b.min >= 12 && b.min <= 18 && b.kwh > 2f && b.kwh < 2.5f,
                    what + "the drive on is its own: " + b.km + " km " + b.min + " min " + b.kwh + " kWh");
            check(b.used() >= 2 && b.used() <= 4, what + "used " + b.used() + "%");
            check(Trips.newestFirst(done, b).size() == 2, what + "two rows with the charge between");
            check(Math.abs(Trips.sinceCharge(done, b, null)[0] - 12f) < 0.01f, what + "12 km since the charge");
            TripSums.Sum start = TripSums.of(done, b, null, TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START];
            check(Math.abs(start.km - 24f) < 0.01f && start.from == a.start, what + "Since start is still the whole way (" + start.km + " km)");
            // the next start: the counters go back to 0
            carOnLook(t, done, t0 + 9 * 3_600_000L, 0, 0, 0, bat, true);
            check(done.size() == 2 && Math.abs(done.get(1).km - 12f) < 0.01f && t.current.km == 0 && !t.current.cut(), what + "and the next start is a new trip");
        }
        // not a charge: coasting down a mountain, a bit of settling, a hybrid's engine at a stop
        Trips.Tracker t = new Trips.Tracker();
        List<Trips.Trip> done = new ArrayList<>();
        for (int m = 0; m <= 10; m++) carOnLook(t, done, t0, m, m, m * 0.18f, 41 - m * 0.18, false);
        for (int m = 11; m <= 20; m++) carOnLook(t, done, t0, m, m, 1.8f, 39.2 + (m - 10) * 0.4, false);
        check(done.isEmpty(), "4 kWh back down a mountain: one drive");
        for (int m = 21; m <= 25; m++) carOnLook(t, done, t0, m, 20, 1.8f, 43.8, true);
        carOnLook(t, done, t0, 26, 21, 2f, 43.6, false);
        check(done.isEmpty() && t.current.km == 21f, "the battery settling up 0.6 kWh at a stop: one drive");
        CarModel was = Trips.CAR;
        try {
            Trips.setCar(CarModel.SHARK_6);
            for (boolean plug : new boolean[]{false, true}) {
                t = new Trips.Tracker();
                done.clear();
                for (int m = 0; m <= 10; m++) carOnLook(t, done, t0, m, m, m * 0.18f, 14 - m * 0.18, false);
                for (int m = 11; m <= 20; m++) {
                    Trips.Reading x = carOn(t0, m, 10, 1.8f, 12.2 + (m - 10) * 0.3, true);
                    x.plugged = plug;
                    Trips.Trip d = t.update(x);
                    if (d != null) done.add(d);
                }
                carOnLook(t, done, t0, 21, 11, 2f, 15, false);
                check(done.size() == (plug ? 1 : 0), "Shark 6, 3 kWh at a stop, charger " + (plug ? "in: a charge" : "not in: its engine, one drive"));
            }
        } finally {
            Trips.setCar(was);
        }
    }

    /** One look, minute m of a car that stays on: its trip clock counts to 59 and round again. */
    private static Trips.Reading carOn(long t0, int m, float km, float kwh, double bat, boolean parked) {
        double b = Math.floor(bat / 0.2 + 1e-6) * 0.2;
        Trips.Reading x = r(t0 + m * 60_000L, km, m % 60, kwh, 9000 + km, (int) Math.floor(b / Trips.PACK_KWH * 100 + 1e-4), parked ? 1 : 4);
        x.bat = (float) b;
        return x;
    }

    private static void carOnLook(Trips.Tracker t, List<Trips.Trip> done, long t0, int m, float km, float kwh, double bat, boolean parked) {
        Trips.Trip d = t.update(carOn(t0, m, km, kwh, bat, parked));
        if (d != null) done.add(d);
    }

    private static void topUpLook(Trips.Tracker t, List<Trips.Trip> done, long wall, float km, int min, float odo, double bat) {
        double kwh = Math.floor(bat / 0.2) * 0.2;   // the car's own steps
        Trips.Reading x = r(wall, km, min, km * 0.18f, odo, (int) Math.floor(kwh / 81 * 100 + 1e-4), 0);
        x.bat = (float) kwh;
        Trips.Trip d = t.update(x);
        if (d != null) done.add(d);
    }

    public static void main(String[] a) throws Exception {
        slowTopUp();
        chargedMidDrive();
        // Sentinels
        check(Float.isNaN(Trips.Reading.km(-1f)) && Float.isNaN(Trips.Reading.km(6553.5f)), "negative / huge trip km = no data");
        check(Float.isNaN(Trips.Reading.odo(1048575f)), "odo 1048575 = no data");
        check(Float.isNaN(Trips.Reading.kwh(2047f)), "kwh 2047 = no data");
        check(Trips.Reading.soc(255) == -1, "soc 255 = no data");

        // The real drive: parked 23 min, then 3.3 km.
        Trips.Tracker t = new Trips.Tracker();
        check(t.update(r(at(2026, 11, 11, 6, 28), 0.0f, 23, 0.3f, 5290.0f, 40, 1)) == null, "first reading starts a trip");
        check(t.current.start == at(2026, 11, 11, 6, 5), "start = now - trip time (6:05)");
        t.update(r(at(2026, 11, 11, 6, 31), 0.2f, 26, 0.4f, 5290.2f, 40, 4));
        t.update(r(at(2026, 11, 11, 6, 35), 3.3f, 30, 1.0f, 5293.3f, 39, 4));
        check(t.current.km == 3.3f && t.current.min == 30, "trip grows");
        check(t.current.socStart == 40 && t.current.socEnd == 39, "battery 40 -> 39");
        check(Math.abs(t.current.odoStart - 5290.0f) < 0.01, "odo at start");
        check(Math.abs(t.current.efficiency() - 30.3f) < 0.1, "1.0 kWh / 3.3 km = 30.3 kWh/100km");
        check(t.current.used() == 1, "#104: 40 -> 39 = 1% used");
        Trips.Trip u = new Trips.Trip();
        u.socStart = 36; u.socEnd = 11;
        check(u.used() == 25, "#104: 36 -> 11 = 25% used");
        u.socEnd = 40;
        check(u.used() == 0, "charged on the way: 0, not less");
        u.socEnd = -1;
        check(u.used() == -1, "no reading at the end: nothing to say");

        // Next start: counters reset -> the drive is finished.
        Trips.Trip done = t.update(r(at(2026, 11, 11, 17, 10), 0.0f, 0, 0.0f, 5293.3f, 39, 1));
        check(done != null && done.km == 3.3f, "counter reset ends the trip");
        check(t.current.km == 0f, "new trip starts at 0");

        // Driveway on/off: too short, dropped.
        t.update(r(at(2026, 11, 11, 17, 12), 0.05f, 2, 0.0f, 5293.35f, 39, 1));
        check(t.update(r(at(2026, 11, 11, 18, 0), 0.0f, 0, 0.0f, 5293.35f, 39, 1)) == null, "tiny trip dropped");

        // App missed the reset: odometer moved further than the trip counter says.
        Trips.Tracker t2 = new Trips.Tracker();
        t2.update(r(at(2026, 11, 12, 7, 0), 12.0f, 20, 2.0f, 5300f, 38, 4));
        Trips.Trip missed = t2.update(r(at(2026, 11, 12, 18, 0), 15.0f, 25, 2.5f, 5330f, 34, 4));
        check(missed != null && missed.km == 12.0f, "odo jump closes the old trip");
        check(t2.current.km == 15.0f, "and starts the one we see now");

        // Real car 11 Nov 15:30: minutes reset ~10 s before km/kWh. Must not make a 2nd trip.
        Trips.Tracker t4 = new Trips.Tracker();
        t4.update(r(at(2026, 11, 11, 15, 29), 9.7f, 26, 2.3f, 5400f, 32, 1));
        Trips.Trip first = t4.update(r(at(2026, 11, 11, 15, 30), 9.7f, 0, 2.3f, 5400f, 32, 1));
        check(first != null && first.km == 9.7f && first.min == 26, "minutes reset ends the trip once");
        check(t4.update(r(at(2026, 11, 11, 15, 30) + 5_000, 9.7f, 0, 2.3f, 5400f, 32, 1)) == null,
                "half-reset counters ignored");
        check(t4.update(r(at(2026, 11, 11, 15, 30) + 10_000, 0f, 0, 0f, 5400f, 32, 1)) == null
                && t4.current != null && t4.current.km == 0f, "no phantom trip when km resets 10 s later");
        // Car never finishes the reset: give up waiting after a minute.
        Trips.Tracker t5 = new Trips.Tracker();
        t5.update(r(at(2026, 11, 11, 15, 29), 9.7f, 26, 2.3f, 5400f, 32, 1));
        t5.update(r(at(2026, 11, 11, 15, 30), 9.7f, 0, 2.3f, 5400f, 32, 1));
        t5.update(r(at(2026, 11, 11, 15, 32), 9.9f, 2, 2.4f, 5400.2f, 32, 4));
        check(t5.current != null && t5.current.km == 9.9f, "hold ends after a minute");

        // Real car 13 Nov: a 61 minute drive. The car's trip clock read 59, then 0, then 1, with
        // the km still climbing. That is one trip, not a 59 minute one and a second "trip" of
        // 47.6 km in a minute.
        Trips.Tracker hourTrip = new Trips.Tracker();
        long setOff = at(2026, 11, 13, 18, 21);
        hourTrip.update(r(setOff, 0.0f, 0, 0.0f, 5414.9f, 45, 4));
        hourTrip.update(r(setOff + 59 * 60_000L, 46.5f, 59, 8.3f, 5461.4f, 34, 4));
        Trips.Trip cutAtHour = hourTrip.update(r(setOff + 60 * 60_000L, 47.2f, 0, 8.4f, 5462.1f, 34, 4));
        check(cutAtHour == null && hourTrip.current.km == 47.2f && hourTrip.current.min == 60, "the clock passing the hour doesn't end the trip");
        check(hourTrip.update(r(setOff + 61 * 60_000L, 47.6f, 1, 8.4f, 5462.5f, 34, 4)) == null
                && hourTrip.current.min == 61 && hourTrip.current.start == setOff, "61 minutes, still the trip that began at 6:21");
        // the next start, over an hour later: old counters for a moment, minutes to 0, then km
        long laterStart = at(2026, 11, 13, 20, 37);
        check(hourTrip.update(r(laterStart, 47.6f, 1, 8.4f, 5462.5f, 34, 1)) == null && hourTrip.current.min == 61, "the old counters at the next start change nothing");
        Trips.Trip wholeDrive = hourTrip.update(r(laterStart + 5_000, 47.6f, 0, 8.4f, 5462.5f, 34, 1));
        check(wholeDrive != null && wholeDrive.km == 47.6f && wholeDrive.min == 61, "the reset ends it once, as 47.6 km in 61 minutes");
        check(hourTrip.update(r(laterStart + 15_000, 0f, 0, 0f, 5462.5f, 34, 1)) == null && hourTrip.current.km == 0f && hourTrip.current.min == 0,
                "and the new trip starts from nothing, no hour carried over");
        // The hour passes while the car stands (a long wait with the car on): km unchanged, so
        // it could be the start of a reset. Wait a minute; the km never reset; same trip.
        Trips.Tracker waitTrip = new Trips.Tracker();
        waitTrip.update(r(setOff, 0.0f, 0, 0.0f, 5414.9f, 45, 4));
        waitTrip.update(r(setOff + 59 * 60_000L, 10.0f, 59, 2.0f, 5424.9f, 43, 1));
        check(waitTrip.update(r(setOff + 60 * 60_000L, 10.0f, 0, 2.0f, 5424.9f, 43, 1)) == null && waitTrip.current.min == 59, "standing on the hour: wait and see");
        check(waitTrip.update(r(setOff + 61 * 60_000L + 1_000, 10.0f, 1, 2.0f, 5424.9f, 43, 1)) == null
                && waitTrip.current != null && waitTrip.current.min == 61 && waitTrip.current.km == 10.0f, "the km never reset: the same trip, 61 minutes");
        // A 59 minute trip, car off and on reborn within a couple of minutes: the minutes setOff to
        // 0 right on the hour here too, but the km follow, so it is a new trip.
        Trips.Tracker quickTrip = new Trips.Tracker();
        quickTrip.update(r(setOff, 0.0f, 0, 0.0f, 5414.9f, 45, 4));
        quickTrip.update(r(setOff + 59 * 60_000L, 30.0f, 59, 5.0f, 5444.9f, 40, 1));
        check(quickTrip.update(r(setOff + 61 * 60_000L, 30.0f, 0, 5.0f, 5444.9f, 40, 1)) == null, "off and on at the hour: wait for the km");
        Trips.Trip endedAt59 = quickTrip.update(r(setOff + 61 * 60_000L + 10_000, 0f, 0, 0f, 5444.9f, 40, 1));
        check(endedAt59 != null && endedAt59.km == 30.0f && endedAt59.min == 59 && quickTrip.current.km == 0f, "the km reset too: the 59 minute trip ended, a new one began");
        // The app restarted 75 minutes into a drive: it picks the hour up from the saved trip.
        Trips.Tracker reborn = new Trips.Tracker();
        reborn.current = Trips.Trip.parse(hourTrip.current.line());
        reborn.current.start = setOff;
        reborn.current.end = setOff + 75 * 60_000L;
        reborn.current.km = 60f;
        reborn.current.min = 75;
        reborn.current.odoEnd = 5474.9f;
        check(reborn.update(r(setOff + 76 * 60_000L, 60.8f, 16, 10f, 5475.7f, 30, 4)) == null && reborn.current.min == 76,
                "restarted mid-trip: 16 on the car's clock is minute 76");

        // Real car 12 Nov: at the next start the car shows the old trip for a moment before the
        // reset. That reading must not move the trip's end (it glued Wed evening + Thu together).
        Trips.Tracker t6 = new Trips.Tracker();
        t6.update(r(at(2026, 11, 11, 18, 40), 3.0f, 6, 0.6f, 5410f, 30, 4));
        t6.update(r(at(2026, 11, 11, 18, 54), 9.1f, 20, 1.9f, 5416.1f, 29, 4));   // last poll before power-off
        // next morning the car still shows the old trip, a bit further along than our last poll
        t6.update(r(at(2026, 11, 12, 6, 20), 9.5f, 21, 2.0f, 5416.5f, 54, 1));
        Trips.Trip eve = t6.update(r(at(2026, 11, 12, 6, 20) + 15_000, 0f, 0, 0f, 5416.5f, 54, 1));
        check(eve != null && eve.km == 9.5f && eve.end >= at(2026, 11, 11, 18, 55) && eve.end <= at(2026, 11, 11, 18, 56),
                "stale reading at next start: final km kept, end stays the evening before");
        check(eve.socEnd == 29, "overnight charge doesn't show as the trip's end battery");
        t6.update(r(at(2026, 11, 12, 6, 45), 9.6f, 25, 2.1f, 5426.1f, 52, 1));
        List<Trips.Trip> two = Trips.newestFirst(Arrays.asList(eve), t6.current);
        check(two.size() == 2 && !two.get(0).merged, "evening and next morning stay two trips");
        check(Trips.period(two, at(2026, 11, 12, 20, 0), CAL, Trips.WEEK).bars[6] == 9.6f, "morning drive counts for Thursday");
        // Trips already stored by 0.8.5 with the late end are repaired on load.
        Trips.Trip bad = Trips.Trip.parse(eve.line());
        bad.end = at(2026, 11, 12, 6, 20);
        File bf = new File(Files.createTempDirectory("tripsbad").toFile(), "trips.tsv");
        Trips.append(bf, bad);
        long fixedEnd = Trips.load(bf).get(0).end;
        check(fixedEnd >= at(2026, 11, 11, 18, 55) && fixedEnd <= at(2026, 11, 11, 18, 57), "stored late end repaired");

        // Charging = battery % higher at the next trip's start than at the last trip's end.
        List<Trips.Charge> ch = Trips.charges(Arrays.asList(eve), t6.current);
        check(ch.size() == 1 && ch.get(0).socFrom == 29 && ch.get(0).socTo == 54, "overnight charge 29% -> 54% found");
        check(ch.get(0).to == t6.current.start && Math.abs(ch.get(0).kwh() - 20.64f) < 0.01, "charge sits before the morning trip, about 20.6 kWh");
        check(!ch.get(0).measured(), "no battery kWh on these trips: the charge kWh is an estimate");
        Trips.Trip c1 = new Trips.Trip();
        c1.start = at(2026, 11, 13, 7, 0); c1.end = at(2026, 11, 13, 7, 30); c1.km = 30; c1.kwh = 5; c1.min = 30; c1.socStart = 30; c1.socEnd = 24;
        Trips.Trip c2 = new Trips.Trip();
        c2.start = at(2026, 11, 13, 7, 38); c2.end = at(2026, 11, 13, 8, 0); c2.km = 20; c2.kwh = 3; c2.min = 22; c2.socStart = 45; c2.socEnd = 41;
        check(Trips.merge(Arrays.asList(c1, c2)).size() == 2, "8 min fast-charge stop is not merged away");
        // Battery kWh from the car: the charge is the difference between the two trips.
        c1.batStart = 32.4f; c1.batEnd = 27.5f;
        c2.socStart = 45; c2.socEnd = 41; c2.batStart = 44.8f; c2.batEnd = 41.5f;
        Trips.Charge fast = Trips.charges(Arrays.asList(c1, c2), null).get(0);
        check(fast.measured() && Math.abs(fast.kwh() - 17.3f) < 0.01, "charge measured from the car: 17.3 kWh");
        Trips.Trip rt = Trips.Trip.parse(c2.line());
        check(rt.batStart == 44.8f && rt.batEnd == 41.5f, "battery kWh stored and loaded");
        check(Float.isNaN(Trips.Trip.parse("1\t2\t3.0\t4\t1.0\tNaN\tNaN\t50\t49").batStart), "0.8.5 line still loads");
        // Driver profiles: column 15, and a swap of drivers at a quick stop stays two trips.
        check(rt.driver == 0, "trip from before driver profiles: no driver");
        Trips.Trip dr1 = new Trips.Trip();
        dr1.start = at(2026, 11, 15, 9, 0); dr1.end = at(2026, 11, 15, 9, 20); dr1.km = 15; dr1.kwh = 3; dr1.min = 20; dr1.socStart = 60; dr1.socEnd = 57; dr1.driver = 1;
        Trips.Trip dr2 = new Trips.Trip();
        dr2.start = at(2026, 11, 15, 9, 23); dr2.end = at(2026, 11, 15, 9, 40); dr2.km = 12; dr2.kwh = 2; dr2.min = 17; dr2.socStart = 57; dr2.socEnd = 55; dr2.driver = 2;
        check(Trips.Trip.parse(dr2.line()).driver == 2, "driver stored and loaded");
        check(Trips.merge(Arrays.asList(dr1, dr2)).size() == 2, "different drivers at a 3 min stop: two trips");
        dr2.driver = 1;
        check(Trips.merge(Arrays.asList(dr1, dr2)).size() == 1, "same driver at a 3 min stop: one trip");
        dr2.driver = 0;
        List<Trips.Trip> dm = Trips.merge(Arrays.asList(dr1, dr2));
        check(dm.size() == 1 && dm.get(0).driver == 1, "old trip joins, keeps the known driver");
        c2.socStart = 25; c2.socEnd = 21;
        check(Trips.charges(Arrays.asList(c1, c2), null).isEmpty(), "1% up with a 17 kWh jump the % doesn't show: not a charge");
        // A short top-up (29 Dec, owner car: 16 min, 1.68 kWh at the wall): the % moved 1, the
        // car's kWh count 1.6. That is a charge; before 0.10.28-exp4 it was missed.
        c1.socEnd = 85; c1.batEnd = 70.2f;
        c2.socStart = 86; c2.socEnd = 84; c2.batStart = 71.8f; c2.batEnd = 69.9f;
        List<Trips.Charge> small = Trips.charges(Arrays.asList(c1, c2), null);
        check(small.size() == 1 && small.get(0).measured() && Math.abs(small.get(0).kwh() - 1.6f) < 0.01,
                "short top-up: 85% -> 86%, +1.6 kWh counted");
        c2.batStart = 70.8f;
        check(Trips.charges(Arrays.asList(c1, c2), null).isEmpty(), "1% up, +0.6 kWh: settling, not a charge");
        c2.batStart = Float.NaN;
        check(Trips.charges(Arrays.asList(c1, c2), null).isEmpty(), "1% up with no kWh from the car: still not a charge");
        check(Trips.charged(85, 85, 70.2f, 71.4f) && !Trips.charged(85, 84, 70.2f, 71.4f) && !Trips.charged(85, 85, 70.2f, 72.0f),
                "same %, +1.2 kWh counts; % down or more kWh than the % can hold doesn't");
        // Charged with the car on, % still the same: the trip after starts from the charged kWh.
        Trips.Tracker tk = new Trips.Tracker();
        Trips.Reading k1 = r(at(2026, 11, 29, 15, 38), 0f, 0, 0f, 9000f, 85, 0);
        k1.bat = 70.2f;
        tk.update(k1);
        Trips.Reading k2 = r(at(2026, 11, 29, 15, 55), 0f, 17, 0.1f, 9000f, 85, 0);   // trip clock runs with the car on
        k2.bat = 71.4f;
        tk.update(k2);
        check(tk.current != null && tk.current.batStart == 71.4f && tk.current.rise == k2.wall,
                "car on, kWh up 1.2 with the % unchanged: the trip starts from the charged battery");
        c1.socEnd = 24; c1.batEnd = 27.5f; c2.socStart = 25; c2.socEnd = 21; c2.batStart = 44.8f; c2.batEnd = 41.5f;
        check(Trips.lastShown(Arrays.asList(c1, c2)).km == 50f, "last trip card = the merged trip the list shows");
        File csv = new File(Files.createTempDirectory("tripscsv").toFile(), "trips.csv");
        Trips.exportCsv(Arrays.asList(c1), csv, CAL);
        List<String> rows = Files.readAllLines(csv.toPath());
        check(rows.size() == 2 && rows.get(1).equals("2026-11-13,07:00,07:30,30.0,30,5.0,16.7,30,24,,,32.4,27.5"), "csv copy: " + rows.get(1));

        // Four charges 40% -> 80% between long drives, for the report and the month totals.
        List<Trips.Trip> hl = new ArrayList<>();
        float[] fulls = {82.0f, 80.0f, 95.0f, 81.0f};   // 95 = one odd charge
        long day0 = at(2026, 9, 1, 7, 0);
        float bat = 30f, odoH = 1000f;
        for (int i = 0; i < fulls.length; i++) {
            Trips.Trip dn = new Trips.Trip();   // drive 80% -> 40%
            dn.start = day0 + i * 86_400_000L; dn.end = dn.start + 3_600_000L; dn.km = 200; dn.min = 60; dn.kwh = 30;
            dn.socStart = i == 0 ? 60 : 80; dn.socEnd = 40;
            dn.batStart = bat; dn.batEnd = bat - (dn.socStart - 40) * 0.82f;
            dn.odoStart = odoH; dn.odoEnd = odoH + 200; odoH += 200;
            hl.add(dn);
            bat = dn.batEnd + 40 * fulls[i] / 100f;   // charge 40% -> 80%
        }
        Trips.Trip nx = new Trips.Trip();
        nx.start = day0 + 4 * 86_400_000L; nx.end = nx.start + 600_000L; nx.km = 5; nx.min = 10;
        nx.socStart = 80; nx.socEnd = 79; nx.batStart = bat; nx.batEnd = bat - 0.8f; nx.odoStart = odoH;
        hl.add(nx);
        String rep = Trips.report(hl, null, null, Float.NaN, "LGXTESTVIN0000001", 1805f, Float.NaN, Float.NaN, "0.8.6",
                at(2026, 11, 12, 20, 0), CAL);
        check(rep.contains("No battery test yet") && rep.contains("VIN LGXTESTVIN0000001")
                && rep.contains("1,805 km") && rep.contains("not a certificate") && rep.contains("4 charges logged")
                && !rep.contains("Readings"),
                "battery report without a test: says so, has the car, the charges and the disclaimer");
        float[] mo = Trips.months(Trips.charges(hl, null), at(2026, 11, 12, 20, 0), CAL, 6);
        check(mo[5] == 0 && Math.abs(mo[3] - (32.8f + 32f + 38f + 32.4f)) < 0.05, "kWh per month: all four charges in September");
        check(Arrays.equals(Trips.monthLabels(at(2026, 2, 3, 9, 0), CAL, 4), new String[]{"Nov", "Dec", "Jan", "Feb"}), "month labels wrap the year");
        // Charged with the car on, then driven off without a restart.
        Trips.Tracker t7 = new Trips.Tracker();
        Trips.Reading on = r(at(2026, 11, 14, 9, 0), 0f, 1, 0f, 6000f, 50, 1); on.bat = 48f;
        t7.update(on);
        Trips.Reading up = r(at(2026, 11, 14, 9, 40), 0f, 41, 0.2f, 6000f, 70, 1); up.bat = 64.5f;
        t7.update(up);
        Trips.Reading go = r(at(2026, 11, 14, 9, 55), 9f, 56, 1.9f, 6009f, 68, 4); go.bat = 62.8f;
        t7.update(go);
        check(t7.current.socStart == 70 && t7.current.batStart == 64.5f, "charging with the car on moves the trip's start battery up");
        check(t7.current.rise == at(2026, 11, 14, 9, 40) && Trips.Trip.parse(t7.current.line()).rise == t7.current.rise, "and remembers when the charge was last seen going up");

        // No data from the car = no trip.
        Trips.Tracker t3 = new Trips.Tracker();
        check(t3.update(r(at(2026, 11, 12, 7, 0), Float.NaN, -1, Float.NaN, Float.NaN, -1, -1)) == null
                && t3.current == null, "unreadable reading ignored");

        // Moving
        check(!r(0, 0, 0, 0, 0, 0, 1).moving(), "P = parked");
        check(r(0, 0, 0, 0, 0, 0, 4).moving(), "D = moving");
        Trips.Reading sp = r(0, 0, 0, 0, 0, 0, -1);
        sp.speed = 40;
        check(sp.moving(), "unknown gear but 40 km/h = moving");

        // Storage round trip
        File dir = Files.createTempDirectory("trips").toFile();
        File f = new File(dir, "trips.tsv");
        Trips.append(f, done);
        Trips.append(f, missed);
        List<Trips.Trip> back = Trips.load(f);
        check(back.size() == 2 && back.get(0).km == 3.3f && back.get(1).socEnd == 38, "append + load");
        File cur = new File(dir, "trip-current.tsv");
        Trips.saveCurrent(cur, t2.current);
        check(Trips.loadCurrent(cur).km == 15.0f, "current trip saved and loaded");
        Files.write(f.toPath(), Arrays.asList("garbage", done.line()));
        check(Trips.load(f).size() == 1, "bad lines skipped");
        Trips.Trip ph = Trips.Trip.parse(first.line());
        ph.start = first.end + 10_000;
        ph.end = ph.start;
        ph.min = 0;
        Files.write(f.toPath(), Arrays.asList(first.line(), ph.line()));
        check(Trips.load(f).size() == 1, "stored phantom copy skipped on load");
        // The two rows 0.9.0-exp4 stored for the 13 Nov drive (cut at the hour) read back as one.
        Trips.Trip p1 = new Trips.Trip(), p2 = new Trips.Trip();
        p1.start = at(2026, 11, 13, 18, 21);
        p1.end = at(2026, 11, 13, 19, 20);
        p1.km = 46.5f;
        p1.min = 59;
        p1.kwh = 8.3f;
        p1.odoStart = 5414.9f;
        p1.odoEnd = 5461.3f;
        p1.socStart = 45;
        p1.socEnd = 34;
        p2.start = at(2026, 11, 13, 19, 21);
        p2.end = at(2026, 11, 13, 19, 23);
        p2.km = 47.6f;
        p2.min = 1;
        p2.kwh = 8.4f;
        p2.odoStart = 5414.9f;
        p2.odoEnd = 5462.5f;
        p2.socStart = 34;
        p2.socEnd = 34;
        Trips.Trip after = new Trips.Trip();
        after.start = at(2026, 11, 13, 20, 37);
        after.end = at(2026, 11, 13, 20, 49);
        after.km = 6.7f;
        after.min = 11;
        after.kwh = 0.9f;
        after.odoStart = 5462.5f;
        after.odoEnd = 5469.1f;
        after.socStart = 34;
        after.socEnd = 33;
        Files.write(f.toPath(), Arrays.asList(first.line(), p1.line(), p2.line(), after.line()));
        List<Trips.Trip> mended = Trips.load(f);
        check(mended.size() == 3 && mended.get(1).km == 47.6f && mended.get(1).min == 61 && mended.get(1).kwh == 8.4f
                && mended.get(1).start == p1.start && mended.get(1).odoEnd == 5462.5f && mended.get(1).socStart == 45
                && mended.get(2).km == 6.7f, "a drive cut in two at the hour reads back as one: 47.6 km, 61 min, from 6:21 pm");
        float sum = 0;
        for (Trips.Trip mt : mended) sum += mt.km;
        check(Math.abs(sum - (9.7f + 47.6f + 6.7f)) < 0.01f, "and its km are counted once");

        // Summaries
        long now = at(2026, 11, 12, 20, 0);
        List<Trips.Trip> all = new ArrayList<>(Arrays.asList(done, missed));
        check(Trips.newestFirst(all, t2.current).get(0) == t2.current, "current trip first");
        check(Arrays.equals(Trips.weekLabels(now, CAL), new String[]{"F", "S", "S", "M", "T", "W", "T"}),
                "day letters end on Thursday 12 Nov");

        // Week / month / year
        Trips.Period pw = Trips.period(all, now, CAL, Trips.WEEK);
        check(pw.bars.length == 7 && pw.bars[6] == 12.0f && pw.bars[5] == 3.3f && pw.trips == 2 && pw.min == 50 && pw.now == 6,
                "week view: two trips, 50 min");
        Trips.Period pm = Trips.period(all, now, CAL, Trips.MONTH);
        check(pm.bars.length == 30 && pm.bars[10] == 3.3f && pm.bars[11] == 12.0f && pm.now == 11
                && pm.labels[0].equals("1") && pm.labels[7].equals("8") && pm.labels[1].isEmpty(), "month view: November by day");
        Trips.Period py = Trips.period(all, at(2027, 1, 5, 9, 0), CAL, Trips.YEAR);
        check(py.bars.length == 12 && Math.abs(py.bars[9] - 15.3f) < 0.01 && py.labels[11].equals("J") && py.labels[9].equals("N"),
                "year view: November is two bars back from January");
        check(Trips.period(all, at(2027, 1, 5, 9, 0), CAL, Trips.MONTH).trips == 0, "new month starts empty");

        // Short stop merged, long stop not
        Trips.Trip m1 = new Trips.Trip();
        m1.start = at(2026, 11, 13, 7, 0); m1.end = at(2026, 11, 13, 7, 30); m1.km = 30; m1.kwh = 5; m1.socStart = 80; m1.socEnd = 74;
        Trips.Trip m2 = new Trips.Trip();
        m2.start = at(2026, 11, 13, 7, 35); m2.end = at(2026, 11, 13, 8, 0); m2.km = 20; m2.kwh = 3; m2.socStart = 74; m2.socEnd = 70;
        Trips.Trip m3 = new Trips.Trip();
        m3.start = at(2026, 11, 13, 17, 0); m3.end = at(2026, 11, 13, 17, 40); m3.km = 50; m3.kwh = 9;
        List<Trips.Trip> mg = Trips.merge(Arrays.asList(m1, m2, m3));
        check(mg.size() == 2 && mg.get(0).km == 50f && mg.get(0).kwh == 8f && mg.get(0).min == 60,
                "5 min stop merged: 50 km, 8 kWh, 60 min");
        check(mg.get(0).socStart == 80 && mg.get(0).socEnd == 70, "merged battery 80 -> 70");
        check(mg.get(1) == m3, "9 hour gap not merged");
        check(Trips.newestFirst(Arrays.asList(m1, m2), null).size() == 1, "list shows the merged trip");

        // Full test and kinds of charger
        Trips.Trip e1 = new Trips.Trip();
        e1.start = at(2026, 12, 1, 17, 0); e1.end = at(2026, 12, 1, 18, 0); e1.km = 60; e1.min = 60; e1.kwh = 11;
        e1.socStart = 22; e1.socEnd = 8; e1.batStart = 18.0f; e1.batEnd = 6.8f;
        Trips.Trip e2 = new Trips.Trip();
        e2.start = at(2026, 12, 2, 7, 0); e2.end = at(2026, 12, 2, 7, 30); e2.km = 20; e2.min = 30; e2.kwh = 4;
        e2.socStart = 100; e2.socEnd = 95; e2.batStart = 81.0f; e2.batEnd = 77.0f;
        List<Trips.Charge> tc = Trips.charges(Arrays.asList(e1, e2), null);
        Trips.Charge full = tc.get(0);
        check(full.measured() && Math.abs(full.kwh() - 74.2f) < 0.01, "8% -> 100% overnight: 74.2 kWh into the battery");
        check(!full.mustBeDc() && Math.abs(full.minKw() - 74.2f / 13f) < 0.01, "13 hours for 74 kWh could be AC");
        Trips.Trip e3 = new Trips.Trip();
        e3.start = at(2026, 12, 2, 8, 0); e3.end = e3.start + 600_000L; e3.km = 5; e3.min = 10;
        e3.socStart = 95; e3.socEnd = 94; e3.batStart = 77.0f; e3.batEnd = 76.2f;
        e2.socEnd = 40; e2.batEnd = 32.4f;
        Trips.Charge fastC = Trips.charges(Arrays.asList(e2, e3), null).get(0);
        check(fastC.mustBeDc(), "44.6 kWh in half an hour can only be a fast charger");
        check(Math.abs(Trips.chargeCost(fastC, true, 28, 65, 1.08f) - 44.6f * 0.65f) < 0.01
                && Math.abs(Trips.chargeCost(fastC, false, 28, 65, 1.08f) - 44.6f * 1.08f * 0.28f) < 0.01
                && Float.isNaN(Trips.chargeCost(fastC, true, 28, 0, 1.08f)),
                "cost by kind of charger, AC billed at the wall (battery kWh x losses); no price = no figure");
        check(Math.abs(Trips.acLoss(81.4f, 75.6f) - 1.0767f) < 0.001, "the owner's 15 Nov test: 81.4 kWh in, 75.6 reached the battery");
        check(Trips.acLoss(Float.NaN, 75.6f) == Trips.AC_LOSS_DEFAULT && Trips.acLoss(60f, 75.6f) == Trips.AC_LOSS_DEFAULT
                && Trips.acLoss(120f, 75.6f) == Trips.AC_LOSS_DEFAULT, "no charger figure or one that can't be right: the default");
        check(Math.abs(Trips.petrolCost(100f, 74, 237) - 17.54f) < 0.01 && Float.isNaN(Trips.petrolCost(100f, 0, 237)), "100 km at 7.4 L/100km and 237c = $17.54");
        check(Trips.dollars(17.538f).equals("$17.54") && Trips.dollars(1234.5f).equals("$1,234") || Trips.dollars(1234.5f).equals("$1,235"), "dollars");
        // The battery test: started by the owner, followed step by step.
        Trips.TestRun run = new Trips.TestRun();
        Trips.Reading b0 = r(at(2026, 12, 1, 16, 0), 0, 1, 0, 5990f, 22, 4); b0.bat = 18.0f;
        check(!run.start(b0.wall, b0) && run.state == Trips.TestRun.IDLE, "a test can't start at 22%");
        Trips.Reading b1 = r(at(2026, 12, 1, 17, 30), 40, 60, 8, 6030f, 10, 4); b1.bat = 8.3f;
        check(run.start(b1.wall, b1) && run.state == Trips.TestRun.CHARGE && run.lowSoc == 10, "at 10% it starts, low point recorded");
        Trips.Reading b2 = r(at(2026, 12, 1, 18, 0), 60, 90, 11, 6050f, 8, 4); b2.bat = 6.8f;
        run.update(b2, false);
        check(run.lowSoc == 8 && run.lowBat == 6.8f && run.lowOdo == 6050f, "driving on lower moves the low point down");
        Trips.Reading b3 = r(at(2026, 12, 1, 21, 0), 0, 5, 0, 6050f, 31, 1); b3.bat = 25.2f;
        run.update(b3, false);
        check(run.state == Trips.TestRun.CHARGE && run.lastSoc == 31, "part way up, still running");
        check(Trips.TestRun.parse(run.line()).lowSoc == 8 && Trips.TestRun.parse(run.line()).state == Trips.TestRun.CHARGE, "test state stored and loaded");
        Trips.Reading b4 = r(at(2026, 12, 2, 7, 0), 0, 1, 0, 6050f, 100, 1); b4.bat = 81.0f;
        run.update(b4, false);
        check(run.state == Trips.TestRun.DONE && Math.abs(run.fullKwh - 74.2f / 91.5f * 100f) < 0.01 && Math.abs(run.kwhIn() - 74.2f) < 0.01,
                "full: 74.2 kWh over 91.5% = 81.1 kWh");
        Trips.TestRun drove = new Trips.TestRun();
        drove.start(b2.wall, b2);
        Trips.Reading d0 = r(at(2026, 12, 1, 21, 50), 0, 1, 0, 6050f, 40, 1); d0.bat = 32.6f;
        drove.update(d0, false);
        check(drove.state == Trips.TestRun.CHARGE && drove.chargedOdo == 6050f, "part charged, car started: still running, and where it stands is noted");
        Trips.Reading d1 = r(at(2026, 12, 1, 22, 0), 5, 10, 1, 6056f, 40, 4); d1.bat = 32.5f;
        drove.update(d1, false);
        check(drove.state == Trips.TestRun.FAILED && drove.reason.contains("driven at 40%"), "driving before full stops the test and says why");
        Trips.TestRun fastT = new Trips.TestRun();
        fastT.start(b2.wall, b2);
        Trips.Reading f1 = r(at(2026, 12, 1, 18, 20), 0, 1, 0, 6050f, 20, 1); f1.bat = 16.4f;
        fastT.update(f1, true);
        check(fastT.state == Trips.TestRun.FAILED && fastT.reason.contains("AC charger"), "a fast charger stops the test");

        // Started on the road, driven home, charged overnight with the car off. The app is shut
        // down with the car, so only what was saved survives (13 Nov review: the low point was
        // saved only when the percent changed, and the next morning it read "driven at 100%").
        Trips.TestRun night = new Trips.TestRun();
        Trips.Reading n0 = r(at(2026, 12, 1, 17, 30), 40, 60, 8, 6030f, 10, 4); n0.bat = 8.4f;
        night.start(n0.wall, n0);
        String onDisk = night.line();
        Trips.Reading n1 = r(at(2026, 12, 1, 17, 34), 43, 64, 8.7f, 6033f, 9, 4); n1.bat = 7.6f;
        if (night.update(n1, false)) onDisk = night.line();
        Trips.Reading n2 = r(at(2026, 12, 1, 17, 38), 46, 68, 9.0f, 6036f, 9, 4); n2.bat = 7.4f;
        boolean movedInside = night.update(n2, false);
        if (movedInside) onDisk = night.line();
        check(movedInside && Trips.TestRun.parse(onDisk).lowOdo == 6036f && Trips.TestRun.parse(onDisk).lowBat == 7.4f,
                "the low point is saved every time it moves, not only when the percent changes");
        check(!night.update(n2, false), "nothing to save while it sits at the low point");
        // parked 800 m further on than the last look (the app never saw the last minute)
        Trips.TestRun morning = Trips.TestRun.parse(onDisk);
        Trips.Reading n3 = r(at(2026, 12, 2, 7, 0), 0, 1, 0, 6036.8f, 100, 1); n3.bat = 81.0f;
        morning.update(n3, false);
        check(morning.state == Trips.TestRun.DONE && Math.abs(morning.kwhIn() - 73.6f) < 0.01,
                "charged overnight with the car off: done at the first look, not 'driven at 100%'");
        Trips.TestRun partNight = Trips.TestRun.parse(onDisk);
        Trips.Reading n4 = r(at(2026, 12, 1, 23, 0), 0, 1, 0, 6036.8f, 60, 1); n4.bat = 48.6f;
        partNight.update(n4, false);
        check(partNight.state == Trips.TestRun.CHARGE, "part charged and not moved: still running");
        Trips.TestRun partBack = Trips.TestRun.parse(partNight.line());
        check(partBack.chargedOdo == 6036.8f, "where it stood after charging is stored and loaded");
        Trips.Reading n5 = r(at(2026, 12, 1, 23, 5), 2, 6, 0.4f, 6038.8f, 60, 4); n5.bat = 48.2f;
        partBack.update(n5, false);
        check(partBack.state == Trips.TestRun.FAILED && partBack.reason.contains("driven at 60%"), "then driven before full: stopped");
        Trips.TestRun old11 = Trips.TestRun.parse("2\t5\t6\t0\t9\t9\t7.4\t6036.0\tNaN\tNaN\t");
        check(old11.state == Trips.TestRun.CHARGE && Float.isNaN(old11.chargedOdo) && old11.lowOdo == 6036f,
                "a running test saved by 0.9.0-exp1 (11 columns) still loads");
        // Fast charged with the car off: no plug was seen, but the time gives it away.
        Trips.TestRun quick = Trips.TestRun.parse(onDisk);
        Trips.Reading n6 = r(at(2026, 12, 1, 18, 30), 0, 1, 0, 6036.8f, 100, 1); n6.bat = 81.0f;
        quick.update(n6, false);
        check(quick.state == Trips.TestRun.FAILED && quick.reason.contains("faster than an AC charger"),
                "73.6 kWh in 52 minutes with the car off can't have been AC: " + quick.reason);

        // A charge watched with the car on, then driven off without a restart: the next trip
        // "starts" when the car was switched on, minutes after the last one ended. The time the
        // charge had runs to when it was last seen going up, not to that start.
        Trips.Trip w1 = new Trips.Trip();
        w1.start = at(2026, 12, 3, 16, 30); w1.end = at(2026, 12, 3, 17, 0); w1.km = 20; w1.min = 30; w1.kwh = 4;
        w1.socStart = 45; w1.socEnd = 40; w1.batStart = 36.4f; w1.batEnd = 32.4f;
        Trips.Trip w2 = new Trips.Trip();
        w2.start = at(2026, 12, 3, 17, 3); w2.end = at(2026, 12, 3, 19, 0); w2.km = 10; w2.min = 117; w2.kwh = 2;
        w2.socStart = 53; w2.socEnd = 51; w2.batStart = 42.9f; w2.batEnd = 41.3f; w2.rise = at(2026, 12, 3, 18, 33);
        Trips.Charge watched = Trips.charges(Arrays.asList(w1, w2), null).get(0);
        check(watched.until() == w2.rise && !watched.mustBeDc() && Math.abs(watched.minKw() - 10.5f / 1.55f) < 0.01,
                "10.5 kWh watched over 90 minutes on a wallbox is not a fast charge: " + watched.minKw() + " kW");
        w2.rise = 0;
        check(Trips.charges(Arrays.asList(w1, w2), null).get(0).mustBeDc(), "the same 10.5 kWh in a 3 minute stop could only be a fast charger");
        Trips.TestRun idle = new Trips.TestRun();
        check(Trips.guessPack(81.0f, 5369f) == Trips.PACK_STD && Trips.guessPack(89.8f, 5369f) == Trips.PACK_BIG
                && Float.isNaN(Trips.guessPack(81.0f, 120000f)) && Float.isNaN(Trips.guessPack(Float.NaN, 100f))
                && Trips.guessPack(88.0f, 150000f) == Trips.PACK_BIG, "pack guess: big, standard, or can't tell");
        check(!idle.update(b4, false) && idle.state == Trips.TestRun.IDLE, "nothing counts unless a test was started");
        check(Trips.TestRun.parse("1\t5\t0\t0\t-1\t57\tNaN\tNaN\tNaN\tNaN\t").state == Trips.TestRun.IDLE, "an old drive-it-down test is dropped");
        String rep2 = Trips.report(Arrays.asList(e1, e2), null, run, 86.0f, null, 6000f, 1100f, Float.NaN, "0.8.6", at(2026, 12, 3, 9, 0), CAL);
        check(rep2.contains("Battery test") && rep2.contains("The charger's own display showed 86.0 kWh") && rep2.contains("98.2% of new")
                && rep2.contains("tested 2 Dec 2026 at 6,050 km") && !rep2.contains("on an AC charger") && rep2.contains("State of health") && !rep2.contains("Since the test") && rep2.contains("Use since new"),
                "report leads with the test, the charger check, then day-to-day readings");


        // 15 Nov 2026 on the owner's car: 8% to 100%, the battery computer went 6.8 -> 82.4 kWh,
        // the charger showed 81.4 kWh. The report leads with one figure.
        Trips.TestRun nov = Trips.TestRun.parse(Trips.TestRun.parse(onDisk).line());
        nov.state = Trips.TestRun.DONE; nov.lowSoc = 8; nov.lowBat = 6.8f; nov.endBat = 82.4f; nov.lowOdo = 5560f;
        nov.endWall = at(2026, 11, 15, 8, 36); nov.fullKwh = (82.4f - 6.8f) / (100f - 8.5f) * 100f;
        String rep3 = Trips.report(new ArrayList<Trips.Trip>(), null, nov, 81.4f, null, 5684f, 1052f, 16.9f, "0.9.0",
                at(2026, 11, 17, 9, 0), CAL);
        check(rep3.contains("100% of new") && rep3.contains("tested 15 Nov 2026 at 5,560 km") && rep3.contains("75.6 kWh")
                && rep3.contains("82.6 kWh") && rep3.contains("93% of it reached the battery") && !rep3.contains("about 97"),
                "report: the test result, the charger check, nothing else claiming a health figure");
        check(Trips.pctShown(nov.fullKwh).equals("100") && Trips.pctShown(66f).equals("79.9"), "percent of new, never over 100");

        // #88: the test result has one decimal. 90.9 of 91.3 kWh is 99.6%, not 100%.
        float wasPack = Trips.PACK_KWH;
        Trips.PACK_KWH = 91.3f;
        Trips.TestRun big = Trips.TestRun.parse(nov.line());
        big.fullKwh = 90.9f;
        String rep88 = Trips.report(new ArrayList<Trips.Trip>(), null, big, Float.NaN, null, 5684f, 1052f, 16.9f, "0.10.23",
                at(2026, 11, 17, 9, 0), CAL);
        check(rep88.contains("99.6% of new") && rep88.contains(">99.6%</text>"), "report and its ring: 99.6%");
        big.fullKwh = 92f;
        rep88 = Trips.report(new ArrayList<Trips.Trip>(), null, big, Float.NaN, null, 5684f, 1052f, 16.9f, "0.10.23",
                at(2026, 11, 17, 9, 0), CAL);
        check(rep88.contains("100% of new") && rep88.contains(">100%</text>"), "report: capped is a whole 100%");
        Trips.PACK_KWH = wasPack;

        // Formatting
        check(rep3.contains("<svg") && rep3.contains("warranty line"), "report has the ring picture");
        check(Trips.km(12.44f).equals("12.4") && Trips.km(148.2f).equals("148"), "km format");
        check(Trips.duration(23).equals("23 min") && Trips.duration(65).equals("1 h 05 min"), "durations");
        check(Trips.clock(at(2026, 11, 11, 7, 42), CAL).equals("7:42 am"), "7:42 am");
        check(Trips.clock(at(2026, 11, 11, 12, 5), CAL).equals("12:05 pm"), "12:05 pm");
        check(Trips.day(at(2026, 11, 12, 7, 0), now, CAL).equals("Today"), "Today");
        check(Trips.day(at(2026, 11, 11, 7, 0), now, CAL).equals("Yesterday"), "Yesterday");
        check(Trips.day(at(2026, 11, 9, 7, 0), now, CAL).equals("Mon 9 Nov"), "Mon 9 Nov");
        // the date with its year: on screen it goes through the words file (month names, the
        // order), in English the same as the report's
        check(Trips.dateShown(at(2026, 11, 9, 7, 0), CAL).equals("9 Nov 2026")
                && Trips.dateLong(at(2026, 11, 9, 7, 0), CAL).equals("9 Nov 2026"), "9 Nov 2026, got "
                + Trips.dateShown(at(2026, 11, 9, 7, 0), CAL));
        check(Trips.one(Float.NaN).equals("–"), "missing value shows a dash");

        // Big figures side by side. Widths in px as on the car: a four-character number is 216
        // wide, "59" is 126, the row has 686 and two figures stay at least 42 apart.
        float[] units = {30, 131, 46};
        check(Trips.figureScale(686, 42, new float[]{216, 216, 126}, units) == 1f, "46.5 / 17.8 / 59 fit at full size");
        float[] hour = {216, 216, 216};
        float s = Trips.figureScale(686, 42, hour, units);
        check(s < 1f && s > 0.9f && Trips.figuresWidth(s, 42, hour, units) <= 686
                && Trips.figuresWidth(s + 0.01f, 42, hour, units) > 686, "over an hour (1:35) they shrink together, only as far as needed");
        float[] dash = {40, 40, 40};
        check(Trips.figuresWidth(1f, 42, dash, units) == 40 + 131 + 46 + 84, "a column is never narrower than the unit under it");
        check(Trips.figureScale(200, 42, hour, units) == Trips.FIGURE_MIN_SCALE, "figures stop shrinking at half size");

        // 22 Nov 2026: a 2 h "trip" at 2 a.m. that nobody took. The head unit woke in the night
        // with the last drive's counters still up (2.4 km, 0.7 kWh) and the trip clock running;
        // the odometer never moved (5940.9 before, 5940.9 at the next real drive). The rows the
        // car stored, as Trips.exportCsv wrote them:
        Trips.Trip lastReal = trip(at(2026, 11, 21, 22, 8), at(2026, 11, 21, 22, 12), 2.4f, 3, 0.7f, 5938.5f, 5940.9f, 71, 70);
        Trips.Trip ghost = trip(at(2026, 11, 22, 1, 29), at(2026, 11, 22, 3, 33), 2.4f, 123, 0.7f, Float.NaN, 5940.9f, 0, 70);
        ghost.batStart = 57.3f;
        ghost.batEnd = 57.3f;
        Trips.Trip nextReal = trip(at(2026, 11, 22, 8, 56), at(2026, 11, 22, 9, 48), 13.4f, 51, 2.8f, 5940.9f, 5954.3f, 70, 66);
        check(Trips.ghost(lastReal, ghost), "night wake: odometer didn't move since the last drive = not a trip");
        check(!Trips.ghost(lastReal, nextReal), "the next real drive (odometer +13.4) is a trip");
        check(!Trips.ghost(null, lastReal), "first trip ever, odometer moved: a trip");
        Trips.Trip standStill = trip(at(2026, 11, 22, 1, 0), at(2026, 11, 22, 2, 0), 2.4f, 60, 0.7f, 5940.9f, 5940.9f, 70, 70);
        check(Trips.ghost(null, standStill), "km on the counter but odometer start = end: not a trip");
        // Seen only at its end (app started late): start worked out from odo - km, still a trip.
        Trips.Trip late = trip(at(2026, 11, 22, 11, 34), at(2026, 11, 22, 12, 10), 14.6f, 35, 2.8f, Float.NaN, 5976.3f, 64, 61);
        check(!Trips.ghost(nextReal, late), "odometer start unknown but it moved since the last drive: a trip");
        // No odometer anywhere (very old rows): a copy of the last drive's counters is the tell.
        Trips.Trip oldA = trip(at(2026, 11, 1, 9, 0), at(2026, 11, 1, 9, 10), 5.0f, 10, 1.0f, Float.NaN, Float.NaN, 50, 49);
        Trips.Trip oldCopy = trip(at(2026, 11, 2, 2, 0), at(2026, 11, 2, 3, 0), 5.0f, 60, 1.0f, Float.NaN, Float.NaN, 0, 49);
        Trips.Trip oldB = trip(at(2026, 11, 2, 9, 0), at(2026, 11, 2, 9, 20), 8.0f, 20, 1.5f, Float.NaN, Float.NaN, 49, 47);
        check(Trips.ghost(oldA, oldCopy), "no odometer: same km and kWh as the drive before, no start = a copy");
        check(!Trips.ghost(oldA, oldB), "no odometer, different counters: kept");
        Files.write(f.toPath(), Arrays.asList(lastReal.line(), ghost.line(), nextReal.line(), late.line()));
        List<Trips.Trip> cleaned = Trips.load(f);
        check(cleaned.size() == 3 && cleaned.get(0).start == lastReal.start && cleaned.get(1).start == nextReal.start
                && cleaned.get(2).start == late.start, "the stored 2 a.m. row is dropped on load, the real drives stay");
        float cleanedKm = 0;
        for (Trips.Trip ct : cleaned) cleanedKm += ct.km;
        check(Math.abs(cleanedKm - (2.4f + 13.4f + 14.6f)) < 0.01f, "and the week's km don't count it");
        // While it is happening it isn't shown as the trip in progress either.
        List<Trips.Trip> shown = Trips.newestFirst(Arrays.asList(lastReal), ghost);
        check(shown.size() == 1 && shown.get(0).start == lastReal.start, "a ghost in progress isn't listed");
        check(Trips.newestFirst(Arrays.asList(lastReal), nextReal).get(0) == nextReal, "a real trip in progress still is");

        // Issue #28 (8 Dec 2026, an owner's photo): his 7:45 am drive was listed as "Today 3:42 am,
        // 10.3 km, 32 min, 72% → 72%". The screen had come on in the night with the trip counters
        // at zero and the app was still up in the morning: the trip kept the night's start, and
        // every look of the drive then counted as a look at an old trip, so the battery never moved.
        long wake = at(2026, 12, 8, 3, 42), setOff28 = at(2026, 12, 8, 7, 45);
        Trips.Tracker nightWake = new Trips.Tracker();
        for (int sec = 0; sec <= 30; sec += 10) nightWake.update(r(wake + sec * 1000L, 0f, 0, 0f, 8213.5f, 72, 1));
        drive28(nightWake, setOff28, 32, 10.3f, 2.2f, 8213.5f, 72, 69);
        check(nightWake.current.start == setOff28, "screen woke in the night, counters at zero: the drive is listed when it began (7:45), not at the wake");
        check(nightWake.current.socStart == 72 && nightWake.current.socEnd == 69, "and its battery moves, 72 -> 69");
        check(nightWake.current.end == setOff28 + 32 * 60_000L, "it ends at the last look");
        // The afternoon start: the morning's counters are still up for a moment, with a charge in
        // the battery. However often that is looked at, it isn't this trip's battery or end.
        long arvo = at(2026, 12, 8, 16, 49);
        nightWake.update(r(arvo, 10.3f, 32, 2.2f, 8223.8f, 80, 1));
        nightWake.update(r(arvo + 2_000, 10.3f, 32, 2.2f, 8223.8f, 80, 1));
        nightWake.update(r(arvo + 4_000, 10.3f, 32, 2.2f, 8223.8f, 80, 1));
        Trips.Trip morning28 = nightWake.update(r(arvo + 6_000, 0f, 0, 0f, 8223.8f, 80, 1));
        check(morning28 != null && morning28.socEnd == 69 && morning28.end <= setOff28 + 34 * 60_000L,
                "the old counters at the next start, looked at three times: still 69% and the morning's end");
        // The same morning with the screen's own clock wrong at the first look (it said 3:42).
        Trips.Tracker clockWrong = new Trips.Tracker();
        clockWrong.update(r(wake, 0f, 0, 0f, 8213.5f, 72, 1));
        drive28(clockWrong, setOff28, 32, 10.3f, 2.2f, 8213.5f, 72, 69);
        check(clockWrong.current.start == setOff28 && clockWrong.current.socEnd == 69, "clock wrong at the first look: same, 7:45 and 72 -> 69");
        // The night wake again, but the morning's first look comes a minute into the drive (the
        // app was shut down in the night and came back late): the car has already moved 0.3 km.
        Trips.Tracker lateLook = new Trips.Tracker();
        lateLook.update(r(wake, 0f, 0, 0f, 8213.5f, 72, 1));
        lateLook.update(r(setOff28 + 60_000L, 0.3f, 1, 0.1f, 8213.8f, 72, 4));
        lateLook.update(r(setOff28 + 120_000L, 0.8f, 2, 0.2f, 8214.3f, 71, 4));
        check(lateLook.current.start == setOff28, "first look of the morning already 0.3 km in: still listed at 7:45, not at the wake");
        check(Math.abs(lateLook.current.odoStart - 8213.5f) < 0.01f && lateLook.current.km == 0.8f && lateLook.current.socEnd == 71,
                "and it is one drive from where the car stood, battery moving");
        // A drive first seen under way, with no trip before it, keeps the start its clock gives.
        Trips.Tracker underWay = new Trips.Tracker();
        underWay.update(r(setOff28 + 300_000L, 2.1f, 5, 0.4f, 8215.6f, 72, 4));
        underWay.update(r(setOff28 + 360_000L, 2.6f, 6, 0.5f, 8216.1f, 71, 4));
        check(underWay.current.start == setOff28 && underWay.current.km == 2.6f, "first seen under way: start from the trip clock, carried on");
        // His other row, "Sun 6 Dec 2:47 pm, 12.9 km, 27 min, 79% → 79%": the screen was on for four
        // minutes before the car's trip clock began to count.
        long on28 = at(2026, 12, 6, 14, 47);
        Trips.Tracker slowClock = new Trips.Tracker();
        for (int m = 0; m <= 3; m++) slowClock.update(r(on28 + m * 60_000L, 0f, 0, 0f, 8187.1f, 79, 1));
        drive28(slowClock, on28 + 4 * 60_000L, 27, 12.9f, 2.8f, 8187.1f, 79, 76);
        check(slowClock.current.socEnd == 76, "trip clock starts late: the battery still moves, 79 -> 76");
        check(slowClock.current.start >= on28 + 2 * 60_000L && slowClock.current.start <= on28 + 4 * 60_000L,
                "and the trip starts about when its clock did");
        // A trip clock that runs slow (or stops at the lights) once the car is moving: nothing to
        // re-stamp, but each look is still a look at a drive that is going on.
        Trips.Tracker lazyClock = new Trips.Tracker();
        for (int m = 0; m <= 20; m++) {
            lazyClock.update(r(on28 + m * 60_000L, m * 0.5f + 0.2f, m / 2, m * 0.1f, 8187.3f + m * 0.5f, 79 - m / 7, 4));
        }
        check(lazyClock.current.socEnd == 77 && lazyClock.current.end == on28 + 20 * 60_000L,
                "trip clock behind the real time while driving: battery and end follow each look");
        // The 12 Nov case again (old trip seen at the next start), with more than one look at it,
        // and once more in a process that only has the saved trip to go on.
        Trips.Tracker twice = new Trips.Tracker();
        twice.update(r(at(2026, 11, 11, 18, 40), 3.0f, 6, 0.6f, 5410f, 30, 4));
        twice.update(r(at(2026, 11, 11, 18, 54), 9.1f, 20, 1.9f, 5416.1f, 29, 4));
        String savedEvening = twice.current.line();
        for (int sec = 0; sec <= 20; sec += 10) twice.update(r(at(2026, 11, 12, 6, 20) + sec * 1000L, 9.5f, 21, 2.0f, 5416.5f, 54, 1));
        check(twice.current.socEnd == 29 && twice.current.km == 9.5f && twice.current.end <= at(2026, 11, 11, 18, 56),
                "old trip looked at three times the next morning: final km, the evening's battery and end");
        Trips.Tracker freshProcess = new Trips.Tracker();
        freshProcess.current = Trips.Trip.parse(savedEvening);
        for (int sec = 0; sec <= 20; sec += 10) freshProcess.update(r(at(2026, 11, 12, 6, 20) + sec * 1000L, 9.5f, 21, 2.0f, 5416.5f, 54, 1));
        check(freshProcess.current.socEnd == 29 && freshProcess.current.end <= at(2026, 11, 11, 18, 56),
                "the same after the app was shut down with the car: judged from where the trip was saved");
        // The app restarted in the middle of a drive: the saved trip carries on, battery and all.
        Trips.Tracker midDrive = new Trips.Tracker();
        midDrive.current = Trips.Trip.parse(savedEvening);
        midDrive.update(r(at(2026, 11, 11, 18, 57), 10.6f, 23, 2.2f, 5417.6f, 28, 4));
        check(midDrive.current.socEnd == 28 && midDrive.current.end == at(2026, 11, 11, 18, 57), "restarted mid-drive: the trip carries on");
        // Seen again after a gap, and then the km climb between two looks: it is being driven.
        Trips.Tracker carriesOn = new Trips.Tracker();
        carriesOn.update(r(at(2026, 11, 11, 18, 40), 3.0f, 6, 0.6f, 5410f, 30, 4));
        carriesOn.update(r(at(2026, 11, 11, 19, 30), 3.0f, 6, 0.6f, 5410f, 30, 4));
        check(carriesOn.current.end < at(2026, 11, 11, 19, 0), "a look after a gap doesn't move the end");
        carriesOn.update(r(at(2026, 11, 11, 19, 30) + 20_000, 3.3f, 6, 0.7f, 5410.3f, 29, 4));
        check(carriesOn.current.socEnd == 29 && carriesOn.current.end == at(2026, 11, 11, 19, 30) + 20_000,
                "the km climb between two looks: the trip is going on again");

        // Rows 0.10.4 and earlier stored with the battery stuck (issue #28): the end battery is
        // filled in from where the next drive began, when that is lower and nothing else explains it.
        Trips.Trip stuck = trip(wake, wake + 33 * 60_000L, 10.3f, 32, 2.2f, 8213.5f, 8223.8f, 72, 72);
        stuck.batStart = 58.3f; stuck.batEnd = 58.1f;   // the little it lost standing before the drive
        Trips.Trip after28 = trip(arvo, arvo + 20 * 60_000L, 9.1f, 20, 1.8f, 8223.8f, 8232.9f, 69, 67);
        after28.batStart = 55.9f; after28.batEnd = 54.3f;
        Trips.Trip coast = trip(arvo + 3_600_000L, arvo + 3_900_000L, 6.0f, 5, 0.1f, 8232.9f, 8238.9f, 67, 67);   // downhill, really used nothing
        coast.batStart = 54.3f; coast.batEnd = 54.2f;
        Trips.Trip last28 = trip(arvo + 7_200_000L, arvo + 7_800_000L, 10.7f, 10, 2.1f, 8238.9f, 8249.6f, 66, 64);
        File stuckFile = new File(Files.createTempDirectory("trips28").toFile(), "trips.tsv");
        Files.write(stuckFile.toPath(), Arrays.asList(stuck.line(), after28.line(), coast.line(), last28.line()));
        List<Trips.Trip> unstuck = Trips.load(stuckFile);
        check(unstuck.size() == 4 && unstuck.get(0).socEnd == 69 && unstuck.get(0).batEnd == 55.9f,
                "stored 72% -> 72% over 2.2 kWh: shown as 72 -> 69, where the next drive began");
        check(unstuck.get(1).socEnd == 67 && unstuck.get(2).socEnd == 67 && unstuck.get(2).batEnd == 54.2f,
                "a normal row and a drive that really used nothing are left alone");
        Trips.Trip charged28 = trip(arvo + 86_400_000L, arvo + 86_400_000L + 600_000L, 8f, 10, 1.6f, 8249.6f, 8257.6f, 90, 88);
        Trips.Trip stuckThenCharge = trip(arvo + 80_000_000L, arvo + 80_600_000L, 9f, 10, 1.9f, 8240.6f, 8249.6f, 64, 64);
        Files.write(stuckFile.toPath(), Arrays.asList(stuckThenCharge.line(), charged28.line()));
        check(Trips.load(stuckFile).get(0).socEnd == 64, "stuck, but charged before the next drive: nothing to go on, left as stored");
        Trips.Trip longDrive = trip(arvo, arvo + 3_600_000L, 150f, 60, 25f, 8300f, 8450f, 80, 51);   // 30% used, 29 shown
        Trips.Trip dayAfter = trip(arvo + 86_400_000L, arvo + 86_400_000L + 600_000L, 8f, 10, 1.6f, 8450f, 8458f, 50, 48);
        Files.write(stuckFile.toPath(), Arrays.asList(longDrive.line(), dayAfter.line()));
        check(Trips.load(stuckFile).get(0).socEnd == 51, "a drive whose battery moved about as far as it used: left alone, whatever the next start says");

        // "km since the last charge" (issue #28): it left out the drive in progress, and it added
        // up trip counters. Now it is the odometer since the first drive after the charge.
        Trips.Trip s1 = trip(at(2026, 12, 4, 17, 0), at(2026, 12, 4, 17, 30), 20f, 30, 4f, 1000f, 1020f, 50, 45);
        Trips.Trip s2 = trip(at(2026, 12, 5, 9, 0), at(2026, 12, 5, 9, 40), 30f, 40, 6f, 1020f, 1050f, 80, 74);   // charged 45 -> 80 overnight
        Trips.Trip s3 = trip(at(2026, 12, 6, 9, 0), at(2026, 12, 6, 9, 20), 12.5f, 20, 2.5f, 1050f, 1062.5f, 74, 71);
        Trips.Trip sNow = trip(at(2026, 12, 8, 18, 17), at(2026, 12, 8, 19, 1), 10.7f, 44, 2.1f, 1062.5f, 1073.2f, 71, 69);
        Trips.Reading sLive = r(at(2026, 12, 8, 19, 2), 10.7f, 44, 2.1f, 1073.2f, 69, 1);
        float[] since = Trips.sinceCharge(Arrays.asList(s1, s2, s3), sNow, sLive);
        check(Math.abs(since[0] - 53.2f) < 0.01f && Math.abs(since[1] - 10.6f) < 0.01f,
                "since the last charge counts the drive in progress: 53.2 km, 10.6 kWh, got " + since[0] + " / " + since[1]);
        since = Trips.sinceCharge(Arrays.asList(s1, s2, s3), null, null);
        check(Math.abs(since[0] - 42.5f) < 0.01f && Math.abs(since[1] - 8.5f) < 0.01f, "parked, nothing in progress: 42.5 km, 8.5 kWh");
        Trips.Trip s3Again = trip(s3.end + 120_000L, s3.end + 180_000L, 12.5f, 1, 2.5f, Float.NaN, 1062.5f, 71, 71);
        since = Trips.sinceCharge(Arrays.asList(s1, s2, s3, s3Again), null, null);
        check(Math.abs(since[0] - 42.5f) < 0.01f, "a drive that got into the log twice doesn't add km: the odometer decides, got " + since[0]);
        Trips.Trip noOdo2 = trip(s2.start, s2.end, 30f, 40, 6f, Float.NaN, Float.NaN, 80, 74);
        Trips.Trip noOdo3 = trip(s3.start, s3.end, 12.5f, 20, 2.5f, Float.NaN, Float.NaN, 74, 71);
        since = Trips.sinceCharge(Arrays.asList(s1, noOdo2, noOdo3), null, null);
        check(Math.abs(since[0] - 42.5f) < 0.01f, "no odometer on the rows: the trips added up");
        check(Float.isNaN(Trips.sinceCharge(Arrays.asList(s2, s3), sNow, sLive)[0]), "no charge in the log: nothing to show");
        Trips.Trip sGhost = trip(at(2026, 12, 7, 2, 30), at(2026, 12, 7, 2, 40), 12.5f, 20, 2.5f, Float.NaN, 1062.5f, 0, 71);
        since = Trips.sinceCharge(Arrays.asList(s1, s2, s3), sGhost, null);
        check(Math.abs(since[0] - 42.5f) < 0.01f && Math.abs(since[1] - 8.5f) < 0.01f, "the last drive's counters seen again in the night aren't a drive");
        Trips.Trip sFresh = trip(at(2026, 12, 9, 7, 0), at(2026, 12, 9, 7, 1), 0f, 1, 0f, 1073.2f, 1073.2f, 90, 90);
        check(Float.isNaN(Trips.sinceCharge(Arrays.asList(s1, s2, s3, sNow), sFresh, r(at(2026, 12, 9, 7, 1), 0f, 1, 0f, 1073.2f, 90, 1))[0]),
                "just charged, not driven yet: nothing to show");
        // After a charge the last drive's counters come up again as a "trip" of their own (the
        // night wake, or a reset that came in two halves), this time with their odometer start
        // and the charged battery. Still nothing driven since that charge.
        Trips.Trip sAgainCharged = trip(at(2026, 12, 7, 2, 30), at(2026, 12, 7, 2, 31), 12.5f, 20, 2.5f, 1050f, 1062.5f, 90, 90);
        since = Trips.sinceCharge(Arrays.asList(s1, s2, s3), sAgainCharged, r(at(2026, 12, 7, 2, 31), 12.5f, 20, 2.5f, 1062.5f, 90, 1));
        check(Float.isNaN(since[0]), "the last drive's counters seen again after a charge: nothing driven since, got " + since[0]);

        // The last full charge (the Blade battery wants one now and then): when, and km since.
        Trips.Trip f2 = trip(at(2026, 12, 5, 9, 0), at(2026, 12, 5, 9, 40), 30f, 40, 6f, 1020f, 1050f, 100, 94);   // 45 -> 100 overnight
        Trips.Trip f3 = trip(at(2026, 12, 6, 9, 0), at(2026, 12, 6, 9, 20), 12.5f, 20, 2.5f, 1050f, 1062.5f, 94, 91);
        Trips.Trip f4 = trip(at(2026, 12, 7, 9, 0), at(2026, 12, 7, 9, 10), 7.5f, 10, 1.5f, 1062.5f, 1070f, 97, 96);   // topped up 91 -> 97
        long fNow = at(2026, 12, 8, 19, 2);
        double[] sf = Trips.sinceFull(Arrays.asList(s1, f2, f3, f4), null, r(fNow, 0f, 0, 0f, 1073.2f, 96, 1), fNow);
        check(sf != null && Math.abs(sf[0] - 53.2) < 0.01 && (long) sf[1] == f2.start && sf[2] == 0,
                "a top-up since: the full charge is still the one before it, 53.2 km on the odometer since");
        sf = Trips.sinceFull(Arrays.asList(s1, f2, f3), null, null, fNow);
        check(sf != null && Math.abs(sf[0] - 42.5) < 0.01 && sf[2] == 1, "the last charge was the full one: 42.5 km, marked as the last charge");
        check(Trips.sinceFull(Arrays.asList(s1, s2, s3), null, null, fNow) == null, "only a charge to 80%: no full charge to show");
        check(Trips.sinceFull(Arrays.asList(s1, f2, f3), null, null, fNow + 100L * 86_400_000L) == null,
                "a full charge more than 90 days back isn't looked for");
        Trips.Trip f2NoOdo = trip(f2.start, f2.end, 30f, 40, 6f, Float.NaN, Float.NaN, 100, 94);
        Trips.Trip f3NoOdo = trip(f3.start, f3.end, 12.5f, 20, 2.5f, Float.NaN, Float.NaN, 94, 91);
        sf = Trips.sinceFull(Arrays.asList(s1, f2NoOdo, f3NoOdo), null, null, fNow);
        check(sf != null && Math.abs(sf[0] - 42.5) < 0.01, "no odometer on the rows: the trips added up, got " + (sf == null ? "null" : sf[0]));

        // Issue #39 (13 Dec 2026): home at 18%, plugged in straight away, the screen stayed awake
        // and the app kept looking once a minute while the battery went to 78%. No charge was
        // listed: the drive took the battery all the way up, so the morning drive began where it
        // ended. Same night with the trip clock stopped and with it running.
        for (int clockRuns = 0; clockRuns <= 1; clockRuns++) {
            Trips.Tracker n39 = new Trips.Tracker();
            long home = at(2026, 12, 13, 18, 0);
            drive28(n39, home - 25 * 60_000L, 25, 14.2f, 2.6f, 20000f, 21, 18);
            long lastDrive = home;
            int soc = 18;
            for (int m = 1; m <= 600; m++) {   // ten hours on the charger, a look a minute
                if (m % 10 == 0 && soc < 78) soc++;
                Trips.Reading x = r(lastDrive + m * 60_000L, 14.2f, clockRuns == 1 ? (25 + m) % 60 : 25, 2.6f, 20014.2f, soc, 1);
                x.bat = 14.6f + (soc - 18) * 0.81f;
                n39.update(x);
            }
            check(n39.current != null && n39.current.socEnd == 18 && n39.current.km == 14.2f,
                    "#39 clock " + (clockRuns == 1 ? "running" : "stopped") + ": charging after the drive leaves it at 18%, got "
                            + (n39.current == null ? "no trip" : n39.current.socEnd + "% " + n39.current.km + " km"));
            // Trip clock running with the car standing looks like waiting in P with the car on, so
            // then it ends at the first look the battery went up (10 min here), never in the morning.
            check(n39.current == null || n39.current.end <= home + (clockRuns == 1 ? 11 : 2) * 60_000L,
                    "#39: the drive still ends when it ended, not in the morning");
            long morn39 = at(2026, 12, 14, 7, 15);
            n39.update(r(morn39, 14.2f, 25, 2.6f, 20014.2f, 78, 1));   // old counters for a few seconds
            Trips.Trip eve39 = n39.update(r(morn39 + 10_000, 0f, 0, 0f, 20014.2f, 78, 1));
            if (eve39 == null) eve39 = n39.update(r(morn39 + 20_000, 0f, 0, 0f, 20014.2f, 78, 1));
            check(eve39 != null && eve39.socEnd == 18, "#39: the evening drive is stored at 18%");
            if (eve39 != null) {
                List<Trips.Charge> ch39 = Trips.charges(Arrays.asList(eve39), n39.current);
                check(ch39.size() == 1 && ch39.get(0).socFrom == 18 && ch39.get(0).socTo == 78,
                        "#39: the morning shows the overnight charge 18% -> 78%");
            }
        }
        // Charged with the car left on, then driven on without a restart: the drive goes on from
        // the charged battery (as before), the charging time isn't added to the end.
        Trips.Tracker on39 = new Trips.Tracker();
        long dcAt = at(2026, 12, 13, 12, 0);
        drive28(on39, dcAt - 60 * 60_000L, 59, 100f, 18f, 30000f, 80, 58);
        for (int m = 1; m <= 20; m++) on39.update(r(dcAt + m * 60_000L, 100f, 59, 18f, 30100f, 58 + m, 1));
        check(on39.current.socEnd == 58, "charging with the car on: the drive is held at 58%");
        Trips.Trip to39 = on39.update(r(dcAt + 21 * 60_000L, 100.5f, 59, 18.1f, 30100.5f, 78, 4));
        check(to39 != null && to39.km == 100f && to39.socEnd == 58 && !on39.current.charged
                        && Math.abs(on39.current.km - 0.5f) < 0.01f && on39.current.socStart == 78,
                "driven on after it: the drive to the charger is done, the next one starts from 78%");
        // Standing in traffic or a few seconds between looks: the battery only falls, nothing held.
        Trips.Tracker jam = new Trips.Tracker();
        drive28(jam, dcAt, 10, 5f, 1f, 40000f, 50, 49);
        jam.update(r(dcAt + 11 * 60_000L, 5f, 11, 1.05f, 40005f, 48, 4));
        check(jam.current.socEnd == 48 && !jam.current.charged, "standing with the battery falling: still the drive");

        // Rows 0.10.6 and earlier stored with the charge in them (#39, and his 17 Nov "22% -> 71%").
        Trips.Trip took = trip(at(2026, 11, 17, 18, 38), at(2026, 11, 17, 18, 59), 8.5f, 20, 1.7f, 16416.0f, 16424.4f, 22, 71);
        took.batStart = 17.9f; took.batEnd = 57.5f;
        Trips.Trip next39 = trip(at(2026, 11, 18, 17, 42), at(2026, 11, 18, 17, 47), 1.9f, 4, 0.6f, 16424.4f, 16426.4f, 71, 70);
        Trips.Trip downhill = trip(at(2026, 11, 19, 9, 0), at(2026, 11, 19, 9, 20), 12f, 20, 0.2f, 16426.4f, 16438.4f, 70, 72);
        Files.write(stuckFile.toPath(), Arrays.asList(took.line(), next39.line(), downhill.line()));
        List<Trips.Trip> rows39 = Trips.load(stuckFile);
        check(rows39.get(0).socEnd == 20 && Math.abs(rows39.get(0).batEnd - 16.2f) < 0.01f,
                "stored 22% -> 71% over 1.7 kWh: shown as 22 -> 20, got " + rows39.get(0).socEnd + " / " + rows39.get(0).batEnd);
        List<Trips.Charge> ch17 = Trips.charges(rows39, null);
        check(ch17.size() == 1 && ch17.get(0).socFrom == 20 && ch17.get(0).socTo == 71, "and the 17 Nov charge is back: 20% -> 71%");
        check(rows39.get(2).socEnd == 72, "a long downhill that used almost nothing is left alone");

        // The line under the health figure: BYD's 70% warranty level is the only hard line.
        check("Healthy".equals(Trips.verdict(100f)) && "Healthy".equals(Trips.verdict(90f)), "90% and up is healthy");
        check("Above BYD's warranty level".equals(Trips.verdict(89.9f))
                && "Above BYD's warranty level".equals(Trips.verdict(70f)), "70 to under 90% is above the warranty level");
        check(Trips.verdict(69.9f).startsWith("Below BYD's warranty level"), "under 70% is below the warranty level");

        // Range at your own driving (PR #16): battery kWh / recent kWh per km.
        java.util.List<Trips.Trip> rr = new java.util.ArrayList<>();
        Trips.Trip r1 = new Trips.Trip();
        r1.km = 46.5f;
        r1.kwh = 8.28f;   // 17.8 kWh/100km, a real drive of the owner's
        rr.add(r1);
        Trips.Trip r2 = new Trips.Trip();
        r2.km = 0.4f;
        r2.kwh = 0.6f;    // under 1 km: left out
        rr.add(r2);
        Trips.Reading rl = new Trips.Reading();
        rl.soc = 50;
        rl.bat = 40.5f;
        check(Trips.realRangeKm(rr, rl) == 227, "40.5 kWh at 17.8 kWh/100km is 227 km, got " + Trips.realRangeKm(rr, rl));
        rl.bat = Float.NaN;
        check(Trips.realRangeKm(rr, rl) == -1, "no battery kWh and no trip with one: no figure");
        check(Trips.realRangeKm(new java.util.ArrayList<>(), null) == -1, "no reading: no figure");
        Trips.Reading nl = new Trips.Reading();
        nl.soc = 50;
        nl.bat = 40.5f;
        nl.odo = 5000f;
        nl.life = 925f;   // 18.5 kWh/100km over the car's life, under 10 km of logged trips
        check(Trips.realRangeKm(new java.util.ArrayList<>(), nl) == 219, "falls back to the lifetime figure");
        nl.life100 = 16.9f;   // the car's own average wins over the counter
        check(Trips.realRangeKm(new java.util.ArrayList<>(), nl) == 240, "falls back to the car's own average, got "
                + Trips.realRangeKm(new java.util.ArrayList<>(), nl));

        // Issue #21: 16,929 km, the counter says 3,500 kWh (20.7 over the km), the car and the BYD
        // app say 19.4. The report and the Health line give the car's 19.4, never the 20.7.
        String sn = Trips.sinceNew(16929f, 3500f, 19.4f);
        check(sn.contains("16,929 km at an average of 19.4 kWh/100km (the car's own figure)") && sn.contains("3,500 kWh")
                && sn.contains("about 42 full charge cycles") && !sn.contains("20.7"), "since new: the car's average, got " + sn);
        String sn2 = Trips.sinceNew(16929f, 3500f, Float.NaN);
        check(sn2.contains("3,500 kWh") && !sn2.contains("kWh/100km") && !sn2.contains("20.7"),
                "since new without the car's average: no worked-out average, got " + sn2);
        check(Trips.sinceNew(Float.NaN, 3500f, 19.4f) == null && Trips.sinceNew(16929f, Float.NaN, Float.NaN) == null,
                "since new: nothing without km or figures");
        String ln = Trips.sinceNewLine(16929f, 3500f, 19.4f);
        check(ln.equals("Since new: 16,929 km  \u00B7  3,500 kWh  \u00B7  19.4 kWh/100km"), "health line, got " + ln);
        check(Trips.sinceNewLine(16929f, 3500f, Float.NaN).equals("Since new: 16,929 km  \u00B7  3,500 kWh")
                && Trips.sinceNewLine(Float.NaN, 3500f, 19.4f).isEmpty(), "health line without an average / km");

        // A car set to miles (issue #36): the car's own numbers, said in miles; the warranty stays km.
        Units.use(true);
        String snMi = Trips.sinceNew(10519f, 3500f, 31.2f);
        check(snMi.contains("10,519 mi at an average of 31.2 kWh/100mi") && !snMi.contains(" km"), "since new in miles, got " + snMi);
        check(Trips.sinceNewLine(10519f, 3500f, 31.2f).equals("Since new: 10,519 mi  \u00B7  3,500 kWh  \u00B7  31.2 kWh/100mi"),
                "health line in miles");
        String repMi = Trips.report(hl, null, nov, 81.4f, null, 3532f, Float.NaN, Float.NaN, "0.10.6",
                at(2026, 11, 17, 9, 0), CAL);
        check(repMi.contains("3,532 mi") && repMi.contains("at 5,560 mi") && repMi.contains(" mi, average ")
                        && repMi.contains("kWh/100mi") && repMi.contains("160,000 km")
                        && !repMi.replace("160,000 km", "").contains(" km"),
                "battery report in miles, warranty still in km");
        Units.use(false);
        check(Float.isNaN(Trips.Reading.life100(102.3f)) && Float.isNaN(Trips.Reading.life100(0f))
                && Trips.Reading.life100(16.9f) == 16.9f, "car average: 102.3 and 0 are no data");
        check(rep3.contains("5,684 km at an average of 16.9 kWh/100km") && !rep3.contains("18.5"),
                "report: the car's own average, got the since-new part wrong");
        check("415 km (~344 km)".equals(Trips.rangeText(415, 344)) && "415 km".equals(Trips.rangeText(415, -1))
                && "".equals(Trips.rangeText(-1, -1)), "range text");

        chargeTimes();
        chargeStops();
        shark();
        parkedOn();

        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("TripsTest OK");
    }

    /** #105 (pama84): "0 km, 0.4 kWh, 20 min" with the car on and parked is kept, as its own
     *  thing, never as a trip. */
    static void parkedOn() throws Exception {
        long t0 = at(2026, 12, 28, 8, 31);
        // watched as it went on: a look a minute, 20 min, the climate using 0.4 kWh
        Trips.Tracker t = new Trips.Tracker();
        for (int m = 0; m <= 20; m++) t.update(r(t0 + m * 60_000L, 0f, m, Math.round(0.4f * m / 20f * 10f) / 10f, 7000f, 65, 1));
        check(t.idle == null, "parked: nothing kept while it goes on");
        Trips.Trip none = t.update(r(at(2026, 12, 28, 12, 0), 0f, 0, 0f, 7000f, 64, 1));
        check(none == null, "parked: never a trip");
        check(t.idle != null && t.idle.min == 20 && t.idle.kwh == 0.4f && t.idle.start == t0, "parked: 20 min, 0.4 kWh, from 8:31");
        check(t.idle != null && t.idle.socStart == 65, "parked: battery at the start kept");

        // the usual way: the car stops the app at power-off, the next start loads the saved spell,
        // shows its old counters for a few seconds (stale) and then resets them
        Trips.Tracker l = new Trips.Tracker();
        for (int m = 0; m <= 20; m++) l.update(r(t0 + m * 60_000L, 0f, m, Math.round(0.4f * m / 20f * 10f) / 10f, 7000f, 65, 1));
        File dir = Files.createTempDirectory("parked").toFile();
        File now = new File(dir, "trip-current.tsv");
        Trips.saveCurrent(now, l.current);
        Trips.Tracker n = new Trips.Tracker();
        n.current = Trips.loadCurrent(now);
        long next = at(2026, 12, 28, 17, 5);
        List<Trips.Trip> kept = new ArrayList<>();
        long[] looks = {next, next + 4_000, next + 8_000, next + 60_000};
        float[] kms = {0f, 0f, 0f, 0f};
        int[] mins = {20, 21, 0, 1};   // old counters (the trip clock running on a moment), then the reset
        float[] kwhs = {0.4f, 0.4f, 0f, 0f};
        Trips.Trip spell = null;
        for (int i = 0; i < looks.length; i++) {
            n.update(r(looks[i], kms[i], mins[i], kwhs[i], 7000f, 64, 1));
            if (n.idle != null) kept.add(n.idle);
            n.idle = null;   // as the service does
        }
        if (!kept.isEmpty()) spell = kept.get(0);
        check(kept.size() == 1, "parked: kept once from the saved copy, got " + kept.size());
        check(spell != null && spell.min == 20 && spell.start == t0 && spell.kwh == 0.4f, "parked: still 20 min and 0.4 kWh from 8:31");
        n.idle = spell;

        // getting in and out, or two minutes with the screen on: not worth a row
        Trips.Tracker s = new Trips.Tracker();
        for (int m = 0; m <= 3; m++) s.update(r(t0 + m * 60_000L, 0f, m, 0.1f, 7000f, 65, 1));
        s.update(r(t0 + 3_600_000L, 0f, 0, 0f, 7000f, 65, 1));
        check(s.idle == null, "parked: 3 minutes isn't kept");
        // the screen woke on its own with nothing on: no energy, no row
        Trips.Tracker z = new Trips.Tracker();
        for (int m = 0; m <= 30; m++) z.update(r(t0 + m * 60_000L, 0f, m, 0f, 7000f, 65, 1));
        z.update(r(t0 + 7_200_000L, 0f, 0, 0f, 7000f, 65, 1));
        check(z.idle == null, "parked: 30 minutes using nothing isn't kept");
        // a stale reading picked up seconds before a reset is never a spell of its own
        Trips.Tracker q = new Trips.Tracker();
        q.update(r(next, 0f, 20, 0.4f, 7000f, 64, 1));
        q.update(r(next + 6_000, 0f, 0, 0f, 7000f, 64, 1));
        check(q.idle == null, "parked: counters seen for a few seconds aren't a spell");
        // a real drive after waiting is one trip, and no parked row
        Trips.Tracker d = new Trips.Tracker();
        for (int m = 0; m <= 10; m++) d.update(r(t0 + m * 60_000L, 0f, m, 0.2f, 7000f, 65, 1));
        for (int m = 11; m <= 25; m++) d.update(r(t0 + m * 60_000L, (m - 10) * 0.6f, m, 0.2f + (m - 10) * 0.1f, 7000f + (m - 10) * 0.6f, 64, 4));
        Trips.Trip drove = d.update(r(t0 + 5 * 3_600_000L, 0f, 0, 0f, 7009f, 62, 1));
        check(drove != null && drove.km > 8f && d.idle == null, "parked: a wait before a drive is part of the drive");

        // stored and read back on its own (trips.tsv's checks would throw it out)
        File pf = new File(dir, "parked.tsv");
        Trips.append(pf, t.idle);
        Trips.append(pf, n.idle);
        List<Trips.Trip> back = Trips.loadParked(pf);
        check(back.size() == 2 && back.get(0).kwh == 0.4f && back.get(1).min == 20, "parked: read back from parked.tsv");
        check(Trips.load(pf).isEmpty(), "parked: never in the trip list");

        // review 28 Dec: a 20 min wait is stored at the wake1's screen wake; the wake itself
        // starts from the wait's counters and must not become a second "Parked, car on"
        {
            long M = 60_000L, w0 = 1_800_000_000_000L;
            Trips.Tracker tk = new Trips.Tracker();
            int stored = 0;
            for (int m = 0; m <= 20; m++) {
                tk.update(parkedLook(w0 + m * M, m, 0.02f * m));
                if (tk.idle != null) { stored++; tk.idle = null; }
            }
            long wake1 = w0 + 6 * 60 * M;
            for (int m = 0; m <= 5; m++) {
                tk.update(parkedLook(wake1 + m * M, 20 + m, 0.4f));
                if (tk.idle != null) { stored++; tk.idle = null; }
            }
            long wake2 = w0 + 12 * 60 * M;
            for (int m = 0; m <= 2; m++) {
                tk.update(parkedLook(wake2 + m * M, m, 0f));
                if (tk.idle != null) { stored++; tk.idle = null; }
            }
            check(stored == 1, "parked: a night screen wake after a wait is one spell, not two: " + stored);
        }
    }

    /** When a charge really began and ended, where the app saw it (issue #39). */
    static void chargeTimes() {
        // Issue #39, 14 Dec: parked 6:09 pm, charged 10:55 pm - 7:15 am with the car off, drove at
        // 8:12 am. The car keeps no record of the charge times, so the row says it is the time parked.
        long nowW = at(2026, 12, 14, 17, 26);
        Trips.Trip pa = new Trips.Trip();
        pa.start = at(2026, 12, 13, 17, 40); pa.end = at(2026, 12, 13, 18, 9); pa.km = 8.5f; pa.kwh = 3; pa.min = 29; pa.socStart = 22; pa.socEnd = 18;
        Trips.Trip pb = new Trips.Trip();
        pb.start = at(2026, 12, 14, 8, 12); pb.end = at(2026, 12, 14, 8, 40); pb.km = 20; pb.kwh = 4; pb.min = 28; pb.socStart = 78; pb.socEnd = 73;
        Trips.Charge night = Trips.charges(Arrays.asList(pa, pb), null).get(0);
        List<Trips.Seen> none = new ArrayList<>();
        long[] w0 = Trips.seenFor(night, none);
        check(w0[0] == 0 && w0[1] == 0, "nothing seen: no times");
        String parked = Trips.chargeWhen(night, w0[0], w0[1], nowW, CAL);
        check("Parked 6:09 pm – 8:12 am".equals(parked), "car off all night: the parked window, said so (" + parked + ")");

        // Watched: plugged in with the car on, then left on until full.
        Trips.ChargeWatch cw = new Trips.ChargeWatch();
        long t = at(2026, 12, 13, 22, 53);
        check(!cw.look(t, false), "not charging, nothing seen: nothing to save");
        t += 60_000; check(!cw.look(t, false), "still not charging");
        t = at(2026, 12, 13, 22, 55);
        check(cw.look(t, true) && cw.log.size() == 1 && cw.log.get(0).start == t, "charging began, seen: real start");
        for (int i = 0; i < 5; i++) { t += 60_000; cw.look(t, true); }
        check(cw.log.size() == 1 && cw.log.get(0).end == 0 && cw.log.get(0).last == t, "same charge going on");
        t += 60_000;
        check(cw.look(t, false) && cw.log.get(0).end == t, "stopped while watched: real end");
        check(!cw.look(t + 60_000, false), "stopped stays stopped");
        Trips.ChargeWatch back = Trips.ChargeWatch.load(cw.save());
        check(back.log.size() == 1 && back.log.get(0).start == cw.log.get(0).start && back.log.get(0).end == cw.log.get(0).end,
                "saved and loaded");
        check(back.prevLook == 0 && !back.prevCharging, "a loaded watch hasn't been watching");
        long[] w1 = Trips.seenFor(night, back.log);
        String both = Trips.chargeWhen(night, w1[0], w1[1], nowW, CAL);
        check("Yesterday 10:55 pm – 11:01 pm".equals(both), "seen both ends: the real times (" + both + ")");

        // Car switched on with it already charging (app just started): start unknown, end seen.
        Trips.ChargeWatch late = new Trips.ChargeWatch();
        long u = at(2026, 12, 14, 6, 50);
        late.look(u, true);
        check(late.log.get(0).start == 0, "already charging at the first look: start not known");
        u = at(2026, 12, 14, 6, 51); late.look(u, true);
        u = at(2026, 12, 14, 6, 52); late.look(u, false);
        long[] w2 = Trips.seenFor(night, late.log);
        check(w2[0] == 0 && w2[1] == u, "end seen");
        check("Charged until 6:52 am".equals(Trips.chargeWhen(night, w2[0], w2[1], nowW, CAL)), "only the end: charged until");

        // Plugged in with the car on, then switched off: start seen, end not.
        Trips.ChargeWatch early = new Trips.ChargeWatch();
        early.look(at(2026, 12, 13, 22, 54), false);
        early.look(at(2026, 12, 13, 22, 55), true);
        early.look(at(2026, 12, 13, 22, 56), true);
        long[] w3 = Trips.seenFor(night, early.log);
        check(w3[0] == at(2026, 12, 13, 22, 55) && w3[1] == 0, "start seen, end not");
        check("Charging from yesterday 10:55 pm".equals(Trips.chargeWhen(night, w3[0], w3[1], nowW, CAL)), "only the start: charging from");
        // The app restarted after a gap: a new charge entry, start unknown.
        early.look(at(2026, 12, 14, 7, 10), true);
        check(early.log.size() == 2 && early.log.get(1).start == 0, "gap in the looks: a new entry, start unknown");
        early.prevLook = 0;
        Trips.ChargeWatch early2 = Trips.ChargeWatch.load(early.save());
        early2.look(at(2026, 12, 14, 7, 11), true);
        check(early2.log.size() == 2, "restarted within a minute or two of the last look: same charge");

        // A charge outside this window is not this one's.
        Trips.ChargeWatch other = new Trips.ChargeWatch();
        other.look(at(2026, 12, 10, 20, 0), false);
        other.look(at(2026, 12, 10, 20, 1), true);
        other.look(at(2026, 12, 10, 20, 2), false);
        long[] w4 = Trips.seenFor(night, other.log);
        check(w4[0] == 0 && w4[1] == 0, "a charge from another night is ignored");
        // Charged with the car on, then driven off without a restart: Trip.rise is the real end.
        pb.rise = at(2026, 12, 14, 7, 15);
        Trips.Charge risen = Trips.charges(Arrays.asList(pa, pb), null).get(0);
        long[] w5 = Trips.seenFor(risen, none);
        check(w5[1] == pb.rise && "Charged until 7:15 am".equals(Trips.chargeWhen(risen, w5[0], w5[1], nowW, CAL)), "rise counts as a seen end");
        pb.rise = 0;
        // Parked over more than one night: the day goes in front.
        Trips.Trip pz = new Trips.Trip();
        pz.start = at(2026, 12, 11, 17, 0); pz.end = at(2026, 12, 11, 18, 9); pz.km = 8.5f; pz.kwh = 3; pz.min = 29; pz.socStart = 22; pz.socEnd = 18;
        Trips.Charge weekend = Trips.charges(Arrays.asList(pz, pb), null).get(0);
        String wk = Trips.chargeWhen(weekend, 0, 0, nowW, CAL);
        check("Parked Fri 11 Dec 6:09 pm – 8:12 am".equals(wk), "parked for days: the day in front (" + wk + ")");
        Trips.ChargeWatch ok = Trips.ChargeWatch.load("1,2,3;bad;4,x,6;");
        check(ok.log.size() == 1, "damaged entries skipped");
        Trips.ChargeWatch many = new Trips.ChargeWatch();
        long m = at(2026, 11, 1, 0, 0);
        for (int i = 0; i < 50; i++) { many.look(m, true); m += 10 * 60_000; }
        check(many.log.size() == Trips.SEEN_KEEP, "keeps the last " + Trips.SEEN_KEEP);
    }

    /** Why a charge stopped, as the car says it (body getBatteryManagementDeviceState). Codes from
     *  BYD's own constants (re/charging-getters.md): 2 finished, 4 stopped, 5-8 faults, 10 timed out
     *  (10 from the other project's list; BYD's constant name there says "discharge ready"). */
    static void chargeStops() {
        // Only the stop codes count; anything else (1 charging, 9 schedule, 15 unplugged, -1 not
        // read) is not a reason, so the row says nothing rather than guess.
        int[] stops = {2, 4, 5, 6, 7, 8, 10};
        for (int s : stops) check(Trips.stopCode(s) == s, "stop code " + s + " kept");
        for (int s : new int[]{-1, 0, 1, 3, 9, 11, 12, 13, 14, 15, 255, Integer.MIN_VALUE}) {
            check(Trips.stopCode(s) == 0, "state " + s + " is not a reason the charge stopped");
        }
        check("Car says: finished".equals(Trips.stopText(2)), "2 = finished (" + Trips.stopText(2) + ")");
        check("Car says: stopped".equals(Trips.stopText(4)), "4 = stopped");
        check("Car says: charging system fault".equals(Trips.stopText(5)), "5 = charging system fault");
        check("Car says: plug fault".equals(Trips.stopText(6)), "6 = plug fault");
        check("Car says: charger fault".equals(Trips.stopText(7)), "7 = charger fault");
        check("Car says: AC fault".equals(Trips.stopText(8)), "8 = AC fault");
        check("Car says: timed out".equals(Trips.stopText(10)), "10 = timed out");
        check("".equals(Trips.stopText(0)) && "".equals(Trips.stopText(15)), "unknown: empty, never a guess");

        // Issue #39's night: parked 6:09 pm, driven at 8:12 am.
        Trips.Trip pa = new Trips.Trip();
        pa.start = at(2026, 12, 13, 17, 40); pa.end = at(2026, 12, 13, 18, 9); pa.km = 8.5f; pa.kwh = 3; pa.min = 29; pa.socStart = 22; pa.socEnd = 18;
        Trips.Trip pb = new Trips.Trip();
        pb.start = at(2026, 12, 14, 8, 12); pb.end = at(2026, 12, 14, 8, 40); pb.km = 20; pb.kwh = 4; pb.min = 28; pb.socStart = 78; pb.socEnd = 73;
        Trips.Charge night = Trips.charges(Arrays.asList(pa, pb), null).get(0);

        // Watched to the end with the car on: the look that finds it no longer charging says why.
        Trips.ChargeWatch cw = new Trips.ChargeWatch();
        Trips.ChargeStops st = new Trips.ChargeStops();
        long t = at(2026, 12, 13, 22, 54);
        cw.look(t, false); st.look(t, false, 15, cw.log);
        for (int i = 0; i < 4; i++) { t += 60_000; cw.look(t, true); check(!st.look(t, true, 1, cw.log), "charging: nothing to say yet"); }
        t += 60_000;
        cw.look(t, false);
        check(st.look(t, false, 2, cw.log), "ended while watched, the car says finished: kept");
        check(Trips.stopFor(night, cw.log, st.log) == 2, "the row's charge: finished");
        check(!st.look(t + 60_000, false, 2, cw.log), "the same end isn't kept twice");
        Trips.ChargeStops back = Trips.ChargeStops.load(st.save());
        check(Trips.stopFor(night, cw.log, back.log) == 2, "saved and loaded");
        check(Trips.ChargeWatch.load(cw.save()).log.size() == 1, "the charge log's own format is unchanged (older builds read it)");

        // Unplugged: the car reads nothing (the app only reads the state with a plug in), or 15.
        Trips.ChargeWatch uw = new Trips.ChargeWatch();
        Trips.ChargeStops us = new Trips.ChargeStops();
        long u = at(2026, 12, 13, 22, 55);
        uw.look(u, true); us.look(u, true, 1, uw.log);
        u += 60_000; uw.look(u, true); us.look(u, true, 1, uw.log);
        u += 60_000; uw.look(u, false);
        check(!us.look(u, false, -1, uw.log), "unplugged, no state read: nothing kept");
        check(!us.look(u + 60_000, false, 15, uw.log), "15 (no plug) is not a reason");
        check(Trips.stopFor(night, uw.log, us.log) == 0, "unplugged: the row says nothing");

        // A pause first, the reason a look later (still within a watch gap): the car's next word.
        Trips.ChargeWatch pw = new Trips.ChargeWatch();
        Trips.ChargeStops ps = new Trips.ChargeStops();
        long p = at(2026, 12, 13, 23, 0);
        pw.look(p, true); ps.look(p, true, 1, pw.log);
        p += 60_000; pw.look(p, true); ps.look(p, true, 1, pw.log);
        p += 60_000; pw.look(p, false); ps.look(p, false, 13, pw.log);
        long ended = p;
        p += 60_000; pw.look(p, false);
        check(ps.look(p, false, 6, pw.log) && Trips.stopFor(night, pw.log, ps.log) == 6, "pause then plug fault: plug fault");
        check(ps.log.get(0).wall == ended, "kept against the charge's end");
        // Hours later the car still says 2: too late to be this charge's reason.
        Trips.ChargeWatch lw = new Trips.ChargeWatch();
        Trips.ChargeStops ls = new Trips.ChargeStops();
        long q = at(2026, 12, 13, 23, 0);
        lw.look(q, true); lw.look(q + 60_000, true); lw.look(q + 120_000, false);
        check(!ls.look(q + 120_000 + Trips.WATCH_GAP_MS + 60_000, false, 2, lw.log), "a reason long after the end isn't kept");

        // A charge on another night doesn't lend this one its reason.
        Trips.ChargeWatch ow = new Trips.ChargeWatch();
        Trips.ChargeStops os = new Trips.ChargeStops();
        long o = at(2026, 12, 10, 20, 0);
        ow.look(o, true); ow.look(o + 60_000, true); ow.look(o + 120_000, false);
        os.look(o + 120_000, false, 4, ow.log);
        check(Trips.stopFor(night, ow.log, os.log) == 0, "another night's reason is ignored");
        check(Trips.ChargeStops.load("1,2,0;bad;3,x,1;").log.size() == 1, "damaged entries skipped");

        // Charged with the car off (the app wasn't watching), still plugged in at the 8:12 start:
        // the one read at the start says why. Whether the car keeps the reason that long is a car test.
        List<Trips.Seen> none = new ArrayList<>();
        Trips.ChargeStops ss = new Trips.ChargeStops();
        long start = at(2026, 12, 14, 8, 12) + 20_000;
        check(ss.atStart(start, 2, none), "start read, finished: kept");
        check(ss.log.get(0).atStart, "kept as a start read");
        check(Trips.stopFor(night, none, ss.log) == 2, "car-off charge: the start read says finished");
        check(Trips.stopFor(night, none, Trips.ChargeStops.load(ss.save()).log) == 2, "start read saved and loaded");
        Trips.ChargeStops sn = new Trips.ChargeStops();
        check(!sn.atStart(start, 15, none) && !sn.atStart(start, 1, none) && !sn.atStart(start, -1, none)
                && !sn.atStart(start, 9, none), "start read that isn't a stop code: not kept");
        check(Trips.stopFor(night, none, sn.log) == 0, "no stop code at the start: the row says nothing");

        // Not newer than the last charge the app saw end: it may be that charge's word, not kept.
        Trips.ChargeWatch aw = new Trips.ChargeWatch();
        long a0 = at(2026, 12, 14, 8, 30);
        aw.look(a0, true); aw.look(a0 + 60_000, true); aw.look(a0 + 120_000, false);
        Trips.ChargeStops as = new Trips.ChargeStops();
        check(!as.atStart(a0 + 60_000, 2, aw.log), "start read older than the last seen end: not kept");
        check(as.atStart(a0 + 180_000, 2, aw.log), "start read newer than the last seen end: kept");

        // The app saw this charge end: its own look wins over the start read, even an empty one.
        Trips.ChargeWatch ew = new Trips.ChargeWatch();
        long e0 = at(2026, 12, 13, 23, 0);
        ew.look(e0, true); ew.look(e0 + 60_000, true); ew.look(e0 + 120_000, false);   // unplugged: no reason
        Trips.ChargeStops es = new Trips.ChargeStops();
        es.atStart(start, 2, ew.log);
        check(Trips.stopFor(night, ew.log, es.log) == 0, "end seen without a reason: the start read doesn't fill it in");
        // The car went off mid-charge (end not seen): the start read counts.
        Trips.ChargeWatch mw = new Trips.ChargeWatch();
        mw.look(e0, false); mw.look(e0 + 60_000, true); mw.look(e0 + 120_000, true);
        Trips.ChargeStops ms = new Trips.ChargeStops();
        ms.atStart(start, 4, mw.log);
        check(Trips.stopFor(night, mw.log, ms.log) == 4, "car off mid-charge: the start read says stopped");

        // A start read belongs to the charge the car was parked for, not a later or earlier one.
        Trips.ChargeStops ls2 = new Trips.ChargeStops();
        ls2.atStart(at(2026, 12, 14, 17, 30), 2, none);
        check(Trips.stopFor(night, none, ls2.log) == 0, "an afternoon start read isn't the night's reason");
        Trips.ChargeStops es2 = new Trips.ChargeStops();
        es2.atStart(at(2026, 12, 13, 17, 0), 2, none);
        check(Trips.stopFor(night, none, es2.log) == 0, "a start read before it was parked isn't this charge's");
    }

    /** A drive as an older build stored it, with the same figure in both battery kWh columns. */
    static Trips.Trip stored(long start, int min, float km, float kwh, float odoStart, int socStart, int socEnd, float bat) {
        Trips.Trip t = trip(start, start + min * 60_000L, km, min, kwh, odoStart, odoStart + km, socStart, socEnd);
        t.batStart = t.batEnd = bat;
        return t;
    }

    /** The Shark 6 (discussion #57, 16 Dec 2026): a plug-in hybrid with a 29.58 kWh battery. */
    static void shark() throws Exception {
        // Its car doesn't give the kWh in the battery. The range line read "~501 km real" at 55%,
        // which takes a reading of about 130 kWh, over four times what the battery holds: 131.07
        // is 65535 x 0.002, BYD's all-ones "no data".
        final float filler = 131.07f;
        check(Float.isNaN(Trips.Reading.bat(filler)), "battery kWh 131.07 = no data");
        check(Trips.Reading.bat(81.0f) == 81.0f && Trips.Reading.bat(89.8f) == 89.8f,
                "a full Sealion 7 battery, either size, is still a reading");

        // What 0.10.13 stored on that car: the filler in the battery columns of every drive.
        File f = new File(Files.createTempDirectory("tripsshark").toFile(), "trips.tsv");
        Trips.append(f, stored(at(2026, 12, 14, 17, 0), 70, 60.0f, 15.4f, 5000f, 82, 30, filler));
        Trips.append(f, stored(at(2026, 12, 15, 8, 0), 50, 43.0f, 11.2f, 5060f, 100, 57, filler));
        Trips.append(f, stored(at(2026, 12, 16, 15, 0), 55, 48.9f, 12.5f, 5103f, 99, 56, filler));
        long now = at(2026, 12, 16, 16, 30);
        // The engine charged the battery on one drive and held it level on the next.
        File hf = new File(Files.createTempDirectory("tripshybrid").toFile(), "trips.tsv");
        Trips.append(hf, stored(at(2026, 12, 16, 9, 0), 70, 80.0f, 3.1f, 6000f, 25, 60, Float.NaN));
        Trips.append(hf, stored(at(2026, 12, 17, 9, 0), 30, 30.0f, 3.0f, 6080f, 60, 60, Float.NaN));
        Trips.append(hf, stored(at(2026, 12, 18, 9, 0), 25, 20.0f, 2.4f, 6110f, 58, 50, Float.NaN));

        // Taken for a Sealion 7, as up to 0.10.16-exp3: the figures in the owner's photos.
        List<Trips.Charge> was = Trips.charges(Trips.load(f), null);
        check(was.size() == 2 && Math.abs(was.get(0).kwh() - 57.8f) < 0.05 && Math.abs(was.get(1).kwh() - 34.7f) < 0.05,
                "taken for a Sealion 7: 30% -> 100% about 57.8 kWh, 57% -> 99% about 34.7 kWh (what the Shark showed)");
        List<Trips.Trip> fixedUp = Trips.load(hf);
        check(fixedUp.get(0).socEnd == 21 && fixedUp.get(1).socEnd == 58 && Trips.charges(fixedUp, null).size() == 1,
                "taken for a Sealion 7: a battery that rose or stood still on a drive is put right (control)");

        Trips.setCar(CarModel.SHARK_6);
        try {
            check(Trips.CAR == CarModel.SHARK_6 && Trips.PACK_KWH == 29.58f, "Shark 6: the battery is 29.58 kWh");
            List<Trips.Trip> done = Trips.load(f);
            List<Trips.Charge> ch = Trips.charges(done, null);
            check(ch.size() == 2 && !ch.get(0).measured() && !ch.get(1).measured(),
                    "Shark 6: no battery kWh from the car, so a charge is worked out from the %");
            check(Math.abs(ch.get(0).kwh() - 20.7f) < 0.05 && Math.abs(ch.get(1).kwh() - 12.4f) < 0.05,
                    "Shark 6: 30% -> 100% about 20.7 kWh, 57% -> 99% about 12.4 kWh (got " + ch.get(0).kwh() + ", " + ch.get(1).kwh() + ")");
            float[] mo = Trips.months(ch, now, CAL, 6);
            check(Math.abs(mo[5] - 33.1f) < 0.05, "Shark 6: this month 33.1 kWh, not 92.5 (got " + mo[5] + ")");

            // Range at your own driving: no battery kWh to work it out from, so no figure.
            Trips.Reading live = new Trips.Reading();
            live.soc = 55;
            live.range = 37;
            live.bat = Trips.Reading.bat(filler);
            check(Trips.realRangeKm(done, live) == -1, "Shark 6: no real-range figure instead of ~501 km (got " + Trips.realRangeKm(done, live) + ")");
            // The battery test can never start on a plug-in hybrid (keeps ~20% in reserve; Peter,
            // Grugly84, 21 Dec), even if a reading ever said 10% or less.
            Trips.Reading low = new Trips.Reading();
            low.soc = 8;
            low.bat = 2.5f;
            Trips.TestRun tr = new Trips.TestRun();
            check(!Trips.TestRun.canStart(low) && !tr.start(System.currentTimeMillis(), low),
                    "Shark 6: the battery test doesn't start, even at 8%");
            check(Float.isNaN(Trips.Reading.bat(40f)) && Trips.Reading.bat(16.3f) == 16.3f,
                    "Shark 6: more than its battery can hold is no reading");
            // The other remaining-energy figure reads like a percent on a Shark (22.6 at ~25%,
            // 98.8 after a full charge: car reports 2Q7CUT / WCP6ZN): never kept as kWh there.
            check(Float.isNaN(Trips.Reading.grid(22.6f)) && Float.isNaN(Trips.Reading.grid(98.8f)),
                    "Shark 6: getRemainingBatteryPower isn't kept as kWh");
            check(CarModel.SHARK_6.hybrid && !CarModel.SHARK_6.seatMemory && CarModel.SEALION_7.seatMemory,
                    "Shark 6: no seat memory, the Sealion 7 has it");
            check(!CarModel.SHARK_6.driveModes && CarModel.SEALION_7.driveModes,
                    "Shark 6: drive modes aren't the Sealion 7's numbers");
            check(CarModel.SHARK_6.setsDriveMode && CarModel.SEALION_7.setsDriveMode,
                    "drive mode per driver on both (Shark: Peter, 16 Dec)");
            // Fuel: what the Shark gave (17% / 137 / 231) passes; a car with no tank's "no data"
            // (255 / 2046 / 2047) doesn't, and without the figures there's no fuel line.
            check(Trips.Reading.fuelPct(17) == 17 && Trips.Reading.fuelKm(137) == 137 && Trips.Reading.fuelKm(231) == 231,
                    "Shark 6: its fuel figures are kept");
            check(Trips.Reading.fuelPct(255) == -1 && Trips.Reading.fuelKm(2046) == -1 && Trips.Reading.fuelKm(2047) == -1,
                    "no tank: 255 / 2046 / 2047 are no reading");
            Trips.Reading nofuel = new Trips.Reading();
            nofuel.fuelPct = 17;
            check(nofuel.fuelLine() == null, "Shark 6: no fuel line without the km in all");

            // A plug-in hybrid's engine can charge the battery on the move, or hold it level: those
            // drives stay as the car gave them, and no charge is made up after them.
            List<Trips.Trip> hy = Trips.load(hf);
            check(hy.size() == 3 && hy.get(0).socEnd == 60 && hy.get(1).socEnd == 60 && Trips.charges(hy, null).isEmpty(),
                    "Shark 6: 25% -> 60% and 60% -> 60% drives kept as stored, no charge listed");

            String rep = Trips.report(done, null, null, Float.NaN, null, 5152f, Float.NaN, Float.NaN, "0.10.16-exp4", now, CAL);
            check(rep.contains("BYD Shark 6") && !rep.contains("Sealion") && rep.contains("29.6 kWh")
                    && !rep.contains("82.56") && !rep.contains("91.3") && rep.contains("about 33.1 kWh into the battery"),
                    "Shark 6: the battery report names the car and its one battery size");
        } finally {
            Trips.setCar(CarModel.SEALION_7);
        }
        check(Trips.CAR == CarModel.SEALION_7 && Trips.PACK_KWH == Trips.PACK_STD, "back on the Sealion 7: 82.56 kWh");
        check(Trips.Reading.grid(50.1f) == 50.1f, "Sealion 7: getRemainingBatteryPower still kept");
        Trips.Reading sf = new Trips.Reading();
        sf.fuelPct = 17;
        sf.allKm = 231;
        check(sf.fuelLine() == null, "Sealion 7: never a fuel line");
        String repS = Trips.report(Trips.load(f), null, null, Float.NaN, null, 5152f, Float.NaN, Float.NaN, "0.10.16-exp4", now, CAL);
        check(repS.contains("BYD Sealion 7") && repS.contains("82.56 kWh battery") && repS.contains("91.3 kWh battery"),
                "Sealion 7: the battery report still names it and both battery sizes");
    }
}
