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
        /** Since start: the finished last trip (parked), and when it began. Since charge: when
         *  the charge ended (the start of the first trip after it). */
        boolean last;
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
        /** An average the car gives itself (Long term), used instead of kwh / km. */
        float carAvg = Float.NaN;

        float eff() {
            if (!Float.isNaN(carAvg)) return carAvg;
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

    static Sum[] of(List<Trips.Trip> done, Trips.Trip cur, Trips.Reading r, Reset start, Reset charge) {
        return new Sum[]{sinceStart(done, cur, start), sinceCharge(done, cur, r, charge), longTerm(r)};
    }

    /** The trip in progress once it has gone anywhere, else the last one as the list shows it. */
    private static Sum sinceStart(List<Trips.Trip> done, Trips.Trip cur, Reset reset) {
        Sum s = new Sum();
        Trips.Trip t = cur;
        if (t == null || t.km < Trips.MIN_KM) {
            Trips.Trip l = Trips.lastShown(done);
            if (l != null) {
                t = l;
                s.last = true;
            }
        }
        if (t == null) return s;
        s.from = t.start;
        Reset r = reset.wall > t.start ? reset : Reset.NONE;   // a car start after the reset wins
        s.resetAt = r.wall;
        s.add(t, r);
        return s;
    }

    /** The odometer and the car's own lifetime average. Not the car's kWh-since-new over the
     *  odometer: that counter takes in more than driving (comes out 7-9% high). No lifetime
     *  driving time from the car, so time and speed stay unknown. */
    private static Sum longTerm(Trips.Reading r) {
        Sum s = new Sum();
        if (r == null) return s;
        s.km = r.odo;
        s.carAvg = r.life100;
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
        // the last drive's counters seen again (issue #28) are no drive
        boolean ghost = cur != null && Trips.ghost(done.isEmpty() ? null : done.get(done.size() - 1), cur);
        if (cur != null && !ghost && !done.contains(cur) && (cur.start >= from || cur.start == r.tripStart)) s.add(cur, r);
        if (r == Reset.NONE) {
            // the km the Battery page shows: off the odometer, so the two pages always agree
            float odoKm = Trips.sinceCharge(done, cur, live)[0];
            if (!Float.isNaN(odoKm)) s.km = odoKm;
        }
        return s;
    }
}
