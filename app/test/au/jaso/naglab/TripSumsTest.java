package au.jaso.naglab;

import java.util.ArrayList;
import java.util.List;

/** #81: Since start / Since charge / Long term, from the app's own trip log and the car's reading. */
public class TripSumsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.05f;
    }

    static final long T0 = TripsTest.at(2026, 12, 20, 8, 0);
    static final long MIN = 60_000L;

    /** A finished trip starting m minutes after T0. */
    static Trips.Trip trip(int m, int min, float km, float kwh, int soc0, int soc1) {
        long s = T0 + m * MIN;
        return TripsTest.trip(s, s + min * MIN, km, min, kwh, 1000 + m, 1000 + m + km, soc0, soc1);
    }

    static Trips.Reading car(float odo, float life100) {
        Trips.Reading r = new Trips.Reading();
        r.odo = odo;
        r.life100 = life100;
        r.gear = Trips.GEAR_P;
        return r;
    }

    public static void main(String[] args) {
        Trips.setCar(CarModel.SEALION_7);
        sinceCharge();
        sinceStart();
        sinceStartAtCarStart();
        sinceStartOldCounters();
        sinceStartAppRestartMidDrive();
        sinceStartQuickRestart();
        sinceStartGhost();
        noChargeYet();
        longTerm();
        resetLongTerm();
        longTermGhost();
        resetCharge();
        resetStart();
        resetSaved();
        sinceChargeGhost();
        System.out.println(fails == 0 ? "TripSumsTest: all passed" : "TripSumsTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    /** Driving: Since start is the trip in progress. Parked: the last trip, short stops merged
     *  the way the list and the big figures show it (9 min shop stop = one trip). */
    static void sinceStart() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        Trips.Trip cur = trip(60, 30, 25.0f, 4.0f, 35, 30);
        TripSums.Sum d = TripSums.of(done, cur, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START];
        check(near(d.km, 25.0f) && d.min == 30, "since start, driving: the trip in progress (got " + d.km + " km " + d.min + " min)");
    }

    /** pama84 (#81, 22 Dec): "Since start = 0 at every car start". The car was just started and
     *  hasn't moved: 0 km 0 min, not the last trip (it used to show until the new one passed
     *  0.1 km). Before the car's counters come in (no trip yet) it's 0 as well. */
    static void sinceStartAtCarStart() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        done.add(trip(120, 10, 5.0f, 1.0f, 35, 34));
        Trips.Trip cur = trip(24 * 60, 0, 0f, 0f, 34, 34);
        cur.odoStart = cur.odoEnd = 2000f;   // the odometer has gone on since the last trip: a real start
        TripSums.Sum s = TripSums.of(done, cur, car(2000, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START];
        check(near(s.km, 0f) && s.min == 0, "since start, car just started: 0 km 0 min, not the last trip (got " + s.km + " km " + s.min + " min)");
        TripSums.Sum n = TripSums.of(done, null, car(2000, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START];
        check(near(n.km, 0f) && n.min == 0, "since start, counters not in yet: 0, not the last trip (got " + n.km + " km " + n.min + " min)");
    }

    static float startKm(List<Trips.Trip> done, Trips.Trip cur) {
        return TripSums.of(done, cur, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START].km;
    }

    /** The next morning the app loads last night's trip from its file and the car still shows that
     *  trip's counters for a few seconds (Trip.extend). None of that is this drive. */
    static void sinceStartOldCounters() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        for (int soc : new int[]{30, 80}) {   // 80: charged overnight
            try {
                java.io.File f = java.io.File.createTempFile("trip-now", ".tsv");
                f.deleteOnExit();
                Trips.saveCurrent(f, trip(60, 30, 25.0f, 4.0f, 35, 30));
                Trips.Tracker t = new Trips.Tracker();
                t.current = Trips.loadCurrent(f);
                String night = soc == 80 ? ", charged overnight" : "";
                float km = startKm(done, t.current.copy());
                check(near(km, 0f), "since start, last drive just loaded, car not read yet: 0" + night + " (got " + km + ")");
                long morning = T0 + 24 * 60 * MIN;
                // the car's counters are usually a bit further along than the last save
                for (int look = 0; look < 2; look++) {
                    t.update(TripsTest.r(morning + look * 5_000L, 25.3f, 30, 4.0f, 1085.3f, soc, Trips.GEAR_P));
                    km = startKm(done, t.current.copy());
                    check(near(km, 0f), "since start, old counters still up, look " + (look + 1) + night + ": 0 (got " + km + ")");
                }
            } catch (java.io.IOException e) {
                check(false, "temp trip file: " + e);
            }
        }
    }

    /** The app restarted in the middle of a drive (an update): the car's trip clock moved as far as
     *  the time did, so it is this drive and Since start shows it. */
    static void sinceStartAppRestartMidDrive() {
        try {
            java.io.File f = java.io.File.createTempFile("trip-now", ".tsv");
            f.deleteOnExit();
            Trips.saveCurrent(f, trip(60, 30, 25.0f, 4.0f, 35, 30));
            Trips.Tracker t = new Trips.Tracker();
            t.current = Trips.loadCurrent(f);
            t.update(TripsTest.r(T0 + 95 * MIN, 27.0f, 35, 4.3f, 1087, 29, Trips.GEAR_P));
            t.update(TripsTest.r(T0 + 96 * MIN, 27.5f, 36, 4.4f, 1087.5f, 29, Trips.GEAR_P));
            float km = startKm(new ArrayList<Trips.Trip>(), t.current.copy());
            check(near(km, 27.5f), "since start, app restarted mid-drive: the whole drive (got " + km + ")");
        } catch (java.io.IOException e) {
            check(false, "temp trip file: " + e);
        }
    }

    /** Off and on again within two minutes: the old counters show for a few seconds, and the gap
     *  is too short to mark them old. Still not this drive. */
    static void sinceStartQuickRestart() {
        try {
            java.io.File f = java.io.File.createTempFile("trip-now", ".tsv");
            f.deleteOnExit();
            Trips.Trip saved = trip(60, 30, 25.0f, 4.0f, 35, 30);
            Trips.saveCurrent(f, saved);
            Trips.Tracker t = new Trips.Tracker();
            t.current = Trips.loadCurrent(f);
            for (int look = 0; look < 3; look++) {
                t.update(TripsTest.r(saved.end + 60_000L + look * 5_000L, 25.3f, 30, 4.0f, 1085.3f, 30, Trips.GEAR_P));
                float km = startKm(new ArrayList<Trips.Trip>(), t.current.copy());
                check(near(km, 0f), "since start, back on within 2 min, look " + (look + 1) + ": 0 (got " + km + ")");
            }
        } catch (java.io.IOException e) {
            check(false, "temp trip file: " + e);
        }
    }

    /** The #28 night wake: counters up again, odometer unmoved. Not a drive since this start. */
    static void sinceStartGhost() {
        List<Trips.Trip> done = new ArrayList<>();
        Trips.Trip a = trip(0, 45, 30.0f, 5.1f, 78, 72);
        done.add(a);
        Trips.Trip ghost = trip(2 * 60, 45, 30.0f, 5.1f, 72, 72);
        ghost.odoStart = Float.NaN;
        ghost.odoEnd = a.odoEnd;
        float km = startKm(done, ghost);
        check(near(km, 0f), "since start, ghost counters: 0 (got " + km + ")");
    }

    /** Long term = a trip meter over the recorded trips (pama84, #81): everything since
     *  recording began, through charges, until the owner taps Reset. Not the odometer and not
     *  the car's own lifetime average (Seali7Aut's since-new figure is on the Health page). */
    static void longTerm() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        done.add(trip(60, 30, 18.0f, 3.6f, 35, 30));
        done.add(trip(24 * 60, 15, 10.0f, 1.5f, 80, 78));   // after a charge: Long term goes on
        Trips.Trip cur = trip(24 * 60 + 40, 15, 8.0f, 1.4f, 78, 76);
        Trips.Reading r = car(12163f, 16.9f);
        r.life = 2249f;
        TripSums.Sum l = TripSums.of(done, cur, r, TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.LIFE];
        check(near(l.km, 48.0f) && l.min == 80, "long term: 12 + 18 + 10 + 8 km in progress = 48 km in 80 min, across the charge (got " + l.km + " km " + l.min + " min)");
        check(near(l.kwh, 8.9f), "long term: 2.4 + 3.6 + 1.5 + 1.4 = 8.9 kWh (got " + l.kwh + ")");
        check(near(l.eff(), 8.9f / 48.0f * 100f), "long term: kWh/100km from the trips, not the car's 16.9 (got " + l.eff() + ")");
        check(near(l.speed(), 36.0f), "long term: average speed 48 km in 1:20 = 36 (got " + l.speed() + ")");
        check(l.from == T0 && l.resetAt == 0, "long term: from the first recorded trip");
        TripSums.Sum none = TripSums.of(new ArrayList<Trips.Trip>(), null, r, TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.LIFE];
        check(Float.isNaN(none.km) && none.min < 0 && Float.isNaN(none.eff()), "long term, nothing recorded yet: unknown, not 0");
    }

    /** Reset on Long term mid-drive: the rest of that drive and what follows, charges or not. */
    static void resetLongTerm() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        Trips.Trip cur = trip(60, 20, 6.0f, 1.0f, 35, 33);
        TripSums.Reset reset = TripSums.Reset.at(cur.start + 20 * MIN, cur);
        cur.km = 20.0f;
        cur.min = 50;
        cur.kwh = 3.0f;
        TripSums.Sum l = TripSums.of(done, cur, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, reset)[TripSums.LIFE];
        check(near(l.km, 14.0f) && l.min == 30 && l.resetAt == reset.wall, "long term reset mid-drive: 14 km 30 min after it (got " + l.km + " km " + l.min + " min)");
        done.add(trip(60, 50, 20.0f, 3.0f, 35, 30));
        done.add(trip(48 * 60, 10, 4.0f, 0.8f, 90, 89));   // charged overnight: no new start for Long term
        TripSums.Sum l2 = TripSums.of(done, null, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, reset)[TripSums.LIFE];
        check(near(l2.km, 18.0f) && l2.resetAt == reset.wall, "long term: a charge doesn't restart it, 14 + 4 = 18 km (got " + l2.km + ")");
        TripSums.Sum l3 = TripSums.of(done, null, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE,
                TripSums.Reset.at(T0 + 72 * 60 * MIN, null))[TripSums.LIFE];
        check(near(l3.km, 0f) && l3.min == 0, "long term reset, nothing driven since: 0 (got " + l3.km + ")");
    }

    /** The #28 ghost (last drive's counters read again) isn't counted twice in Long term. */
    static void longTermGhost() {
        List<Trips.Trip> done = new ArrayList<>();
        Trips.Trip a = trip(0, 45, 30.0f, 5.1f, 78, 72);
        done.add(a);
        Trips.Trip ghost = trip(2 * 60, 45, 30.0f, 5.1f, 72, 72);
        ghost.odoStart = Float.NaN;
        ghost.odoEnd = a.odoEnd;
        TripSums.Sum l = TripSums.of(done, ghost, car(a.odoEnd, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.LIFE];
        check(near(l.km, 30.0f) && l.min == 45, "long term, ghost: 30 km once (got " + l.km + ")");
    }

    /** Reset on Since charge partway through a drive: counts the rest of that drive and what
     *  follows. A charge after the reset starts it again by itself. */
    static void resetCharge() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        done.add(trip(24 * 60, 15, 10.0f, 1.5f, 80, 78));                 // after a charge
        Trips.Trip cur = trip(24 * 60 + 40, 20, 6.0f, 1.0f, 78, 76);      // 6 km in, then Reset
        TripSums.Reset r = TripSums.Reset.at(cur.start + 20 * MIN, cur);
        cur.km = 20.0f;   // the drive goes on to 20 km, 50 min, 3.0 kWh
        cur.min = 50;
        cur.kwh = 3.0f;
        TripSums.Sum c = TripSums.of(done, cur, car(1100, 16.9f), TripSums.Reset.NONE, r, TripSums.Reset.NONE)[TripSums.CHARGE];
        check(near(c.km, 14.0f) && c.min == 30, "reset mid-drive: only what came after, 14 km 30 min (got " + c.km + " km " + c.min + " min)");
        check(near(c.eff(), 2.0f / 14.0f * 100f), "reset mid-drive: kWh after the reset only (got " + c.eff() + ")");
        check(c.resetAt == r.wall, "reset mid-drive: the summary says when it was reset");

        done.add(trip(24 * 60 + 40, 50, 20.0f, 3.0f, 78, 70));   // that drive, finished
        done.add(trip(48 * 60, 10, 4.0f, 0.8f, 90, 89));          // charged again overnight, one trip
        TripSums.Sum c2 = TripSums.of(done, null, car(1100, 16.9f), TripSums.Reset.NONE, r, TripSums.Reset.NONE)[TripSums.CHARGE];
        check(near(c2.km, 4.0f) && c2.socTo == 90 && c2.resetAt == 0, "a charge after the reset wins: only the 4 km since 70% -> 90% (got " + c2.km + ")");
    }

    /** Reset on Since start: the last trip (parked) goes, the next drive counts in full. */
    static void resetStart() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        TripSums.Reset r = TripSums.Reset.at(T0 + 60 * MIN, null);
        TripSums.Sum p = TripSums.of(done, null, car(1100, 16.9f), r, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START];
        check(near(p.km, 0f) && p.min == 0, "reset since start, no drive since: 0 until the next drive (got " + p.km + ")");
        Trips.Trip cur = trip(120, 10, 7.0f, 1.2f, 35, 34);
        TripSums.Sum d = TripSums.of(done, cur, car(1100, 16.9f), r, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.START];
        check(near(d.km, 7.0f) && d.min == 10, "the next drive after a reset counts in full (got " + d.km + ")");
    }

    /** A reset is kept as one line in the settings and read back the same. */
    static void resetSaved() {
        Trips.Trip cur = trip(0, 12, 6.5f, 1.1f, 50, 48);
        TripSums.Reset r = TripSums.Reset.at(T0 + 12 * MIN, cur);
        TripSums.Reset back = TripSums.Reset.parse(r.line());
        check(back.wall == r.wall && back.tripStart == cur.start && near(back.km, 6.5f) && back.min == 12 && near(back.kwh, 1.1f),
                "reset saved and read back (" + r.line() + ")");
        check(TripSums.Reset.parse(null) == TripSums.Reset.NONE && TripSums.Reset.parse("rubbish") == TripSums.Reset.NONE,
                "no reset or a broken line = no reset");
    }

    /** The car shows the last drive's counters again (issue #28's 2 a.m. ghost): no drive, so
     *  Since charge doesn't count it twice, and its km are the Battery page's own figure. */
    static void sinceChargeGhost() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        Trips.Trip a = trip(24 * 60, 15, 10.0f, 1.5f, 80, 78);   // after a charge
        Trips.Trip b = trip(24 * 60 + 40, 45, 30.0f, 5.1f, 78, 72);
        b.odoStart = a.odoEnd;
        b.odoEnd = a.odoEnd + 30.0f;
        done.add(a);
        done.add(b);
        Trips.Trip ghost = trip(26 * 60, 45, 30.0f, 5.1f, 72, 72);
        ghost.odoStart = Float.NaN;
        ghost.odoEnd = b.odoEnd;   // the odometer didn't move
        Trips.Reading r = car(b.odoEnd, 16.9f);
        TripSums.Sum c = TripSums.of(done, ghost, r, TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.CHARGE];
        float battery = Trips.sinceCharge(done, ghost, r)[0];
        check(near(c.km, 40.0f) && near(c.km, battery), "ghost after a drive: 40 km, same as the Battery page's " + battery + " (got " + c.km + ")");
        check(c.min == 60, "ghost after a drive: its 45 min aren't driving time, 60 min (got " + c.min + ")");
    }

    /** Nothing charged since recording began: no numbers rather than zeros. */
    static void noChargeYet() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        TripSums.Sum c = TripSums.of(done, null, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE)[TripSums.CHARGE];
        check(Float.isNaN(c.km) && c.min < 0 && Float.isNaN(c.eff()) && Float.isNaN(c.speed()) && c.socTo < 0,
                "no charge seen yet: everything unknown, nothing shows 0");
    }

    /** Two trips, an overnight charge 30% -> 80% (seen as the gap in battery %), then two trips
     *  and one still going: Since charge counts only what came after the charge. */
    static void sinceCharge() {
        List<Trips.Trip> done = new ArrayList<>();
        done.add(trip(0, 20, 12.0f, 2.4f, 40, 35));
        done.add(trip(60, 30, 18.0f, 3.6f, 35, 30));
        done.add(trip(24 * 60, 15, 10.0f, 1.5f, 80, 78));          // next morning, after the charge
        done.add(trip(24 * 60 + 40, 45, 30.0f, 5.1f, 78, 72));
        Trips.Trip cur = trip(24 * 60 + 120, 15, 8.0f, 1.4f, 72, 70);
        TripSums.Sum[] s = TripSums.of(done, cur, car(1100, 16.9f), TripSums.Reset.NONE, TripSums.Reset.NONE, TripSums.Reset.NONE);
        TripSums.Sum c = s[TripSums.CHARGE];
        check(near(c.km, 48.0f), "since charge: 10 + 30 + 8 km in progress = 48 km (got " + c.km + ")");
        check(c.min == 75, "since charge: 15 + 45 + 15 min = 75 (got " + c.min + ")");
        check(near(c.eff(), 8.0f / 48.0f * 100f), "since charge: kWh/100km from the same trips (got " + c.eff() + ")");
        check(near(c.speed(), 48.0f / 1.25f), "since charge: average speed 38.4 (got " + c.speed() + ")");
        check(c.socFrom == 30 && c.socTo == 80 && c.from == T0 + 24 * 60 * MIN, "since charge: says which charge, 30% -> 80%, and from when");
    }
}
