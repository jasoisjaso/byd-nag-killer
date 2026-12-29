package au.jaso.naglab;

import java.util.List;

/** #81: Since start, Since charge and Long term, worked out from the trip log. Pure. */
final class TripSums {
    private TripSums() {}

    static final int START = 0, CHARGE = 1, LIFE = 2;

    /** The owner tapped Reset: count from then. If a drive was going, what it had done by then
     *  (its counters) is kept so only the rest of it counts. Saved as one line in the settings. */
    static final class Reset {
        static final Reset NONE = new Reset();
        long wall, tripStart;
        float km, kwh = Float.NaN;
        int min;

        static Reset at(long wall, Trips.Trip going) {
            Reset r = new Reset();
            r.wall = wall;
            if (going != null) {
                r.tripStart = going.start;
                r.km = going.km;
                r.min = Math.max(0, going.min);
                r.kwh = going.kwh;
            }
            return r;
        }

        String line() {
            return wall + "," + tripStart + "," + km + "," + min + "," + kwh;
        }

        static Reset parse(String line) {
            if (line == null) return NONE;
            String[] p = line.split(",");
            if (p.length != 5) return NONE;
            try {
                Reset r = new Reset();
                r.wall = Long.parseLong(p[0]);
                r.tripStart = Long.parseLong(p[1]);
                r.km = Float.parseFloat(p[2]);
                r.min = Integer.parseInt(p[3]);
                r.kwh = Float.parseFloat(p[4]);
                return r.wall > 0 ? r : NONE;
            } catch (NumberFormatException e) {
                return NONE;
            }
        }

        /** What of trip t counts after this reset: all of it, the part after (the drive that was
         *  going when Reset was tapped), or none. */
        Trips.Trip after(Trips.Trip t) {
            if (wall == 0 || t.start >= wall) return t;
            if (tripStart == 0 || t.start != tripStart) return null;
            Trips.Trip p = new Trips.Trip();
            p.start = wall;
            p.km = Math.max(0, t.km - km);
            p.min = Math.max(0, t.min - min);
            p.kwh = Float.isNaN(t.kwh) || Float.isNaN(kwh) ? Float.NaN : Math.max(0, t.kwh - kwh);
            return p;
        }
    }

    static final class Sum {
        float km = Float.NaN, kwh = Float.NaN;
        int min = -1, socFrom = -1, socTo = -1;
        /** Since start: when the drive began. Since charge: when the charge ended (the start of
         *  the first trip after it). Long term: the first recorded trip, or the reset. */
        long from;
        /** When the owner's Reset is what this counts from, else 0 (the car start or the charge). */
        long resetAt;

        /** Adds trip t, or the part of it after the reset. */
        void add(Trips.Trip t, Reset r) {
            Trips.Trip p = r.after(t);
            if (p != null) add(p);
        }
        /** km of the trips that had a kWh figure: what kwh is divided by. */
        float kmWithKwh;
        float eff() {
            return kmWithKwh >= 1 && !Float.isNaN(kwh) ? kwh / kmWithKwh * 100f : Float.NaN;
        }

        float speed() {
            return min > 0 && !Float.isNaN(km) ? km / (min / 60f) : Float.NaN;
        }

        void add(Trips.Trip t) {
            if (Float.isNaN(km)) km = 0;
            if (min < 0) min = 0;
            km += t.km;
            min += Math.max(0, t.min);
            if (!Float.isNaN(t.kwh)) {
                kwh = (Float.isNaN(kwh) ? 0 : kwh) + t.kwh;
                kmWithKwh += t.km;
            }
        }
    }

    /** The tabs as the card shows them, left to right (pama84: Start, Long term, Charge). */
    static final int[] ORDER = {START, LIFE, CHARGE};

    static Sum[] of(List<Trips.Trip> done, Trips.Trip cur, Trips.Reading r, Reset start, Reset charge, Reset life) {
        return new Sum[]{sinceStart(done, cur, start), sinceCharge(done, cur, r, charge), longTerm(done, cur, life)};
    }

    /** The drive in progress, unless it's the last drive's counters seen again (issue #28). */
    private static boolean counts(List<Trips.Trip> done, Trips.Trip cur) {
        return cur != null && !done.contains(cur)
                && !Trips.ghost(done.isEmpty() ? null : done.get(done.size() - 1), cur);
    }

    /** The trip in progress, from 0 at every car start (pama84, #81). No trip yet (the car's
     *  counters not in, or halfway through resetting at the start) is 0 too, and so is the last
     *  drive still in hand: loaded from its file, its old counters still up (Trip.extend), or a
     *  #28 ghost. Never the last trip. */
    private static Sum sinceStart(List<Trips.Trip> done, Trips.Trip cur, Reset reset) {
        Sum s = new Sum();
        s.km = 0;
        s.min = 0;
        if (!counts(done, cur) || cur.unseen || cur.stale) return s;
        // Charged on the way with the car left on: the drives before the charge are this start's too.
        int first = done.size();
        for (Trips.Trip t = cur; t.cut() && first > 0 && before(done.get(first - 1), t); t = done.get(first)) first--;
        s.from = first < done.size() ? done.get(first).start : cur.start;
        Reset r = reset.wall > s.from ? reset : Reset.NONE;   // a car start after the reset wins
        s.resetAt = r.wall;
        for (Trips.Trip t : done.subList(first, done.size())) s.add(t, r);
        s.add(cur, r);
        return s;
    }

    /** Is a the drive that ended at the charger where b began? */
    private static boolean before(Trips.Trip a, Trips.Trip b) {
        return Float.isNaN(a.odoEnd) || Float.isNaN(b.odoStart) || Math.abs(a.odoEnd - b.odoStart) < 0.3f;
    }

    /** A trip meter (pama84, #81): every recorded trip, through charges and car starts, until
     *  the owner taps Reset. The car's own since-new figures (odometer, lifetime kWh) are the
     *  Health page's "Since new" line, not this. Nothing recorded and no reset: unknown. */
    private static Sum longTerm(List<Trips.Trip> done, Trips.Trip cur, Reset r) {
        Sum s = new Sum();
        boolean going = counts(done, cur);
        if (done.isEmpty() && !going && r.wall == 0) return s;
        s.resetAt = r.wall;
        s.from = r.wall > 0 ? r.wall : !done.isEmpty() ? done.get(0).start : cur.start;
        s.km = 0;
        s.min = 0;
        for (Trips.Trip t : done) s.add(t, r);
        if (going) s.add(cur, r);
        return s;
    }

    private static Sum sinceCharge(List<Trips.Trip> done, Trips.Trip cur, Trips.Reading live, Reset reset) {
        Sum s = new Sum();
        Trips.Charge last = null;
        for (Trips.Charge c : Trips.charges(done, cur)) if (last == null || c.to > last.to) last = c;
        if (last == null && reset.wall == 0) return s;
        if (last != null) {
            s.socFrom = last.socFrom;
            s.socTo = last.socTo;
            s.from = last.to;
        }
        long from = last == null ? Long.MIN_VALUE : last.to;
        Reset r = reset.wall > from ? reset : Reset.NONE;   // a charge after the reset wins
        s.resetAt = r.wall;
        s.km = 0;   // counting from a known point: nothing driven yet is 0, not unknown
        s.min = 0;
        for (Trips.Trip t : done) if (t.start >= from || t.start == r.tripStart) s.add(t, r);
        if (counts(done, cur) && (cur.start >= from || cur.start == r.tripStart)) s.add(cur, r);
        if (r == Reset.NONE) {
            // the km the Battery page shows: off the odometer, so the two pages always agree
            float odoKm = Trips.sinceCharge(done, cur, live)[0];
            if (!Float.isNaN(odoKm)) s.km = odoKm;
        }
        return s;
    }
}
