package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The Trips page by day (layout E, owner 28 Dec 2026): each day's drives, the time the car sat
 * on without going anywhere (#105) and the charges, in the order they happened, with the day's
 * sums. Pure Java (no Android), so it is tested on a computer.
 */
final class TripDays {
    private TripDays() {
    }

    static final int DRIVE = 0, PARKED = 1, CHARGE = 2;

    static final class Item {
        final int kind;
        final Trips.Trip trip;
        final Trips.Charge charge;
        /** Where it goes in the day: a drive or a car-on spell by its start, a charge right after
         *  the drive before it (or at the day's start after a night), before the next drive. */
        final long at;

        Item(int kind, Trips.Trip trip, Trips.Charge charge, long at) {
            this.kind = kind;
            this.trip = trip;
            this.charge = charge;
            this.at = at;
        }
    }

    static final class Day {
        long start;
        final List<Item> items = new ArrayList<>();
        int drives, min;
        float km, kwh;
        /** kWh with the car on and parked; counted apart from driving. */
        float parkedKwh;
        /** Battery percent used: drives and car-on spells, each from its own start and end. */
        int used;

        /** The last drive of the day, or null when it had none (only waiting or charging). */
        Trips.Trip lastDrive() {
            for (int i = items.size() - 1; i >= 0; i--) if (items.get(i).kind == DRIVE) return items.get(i).trip;
            return null;
        }

        boolean has(Trips.Trip t) {
            return find(t) != null;
        }

        /** This day's copy of the drive (by its start: a reload makes new objects), or null. */
        Trips.Trip find(Trips.Trip t) {
            if (t == null) return null;
            for (Item i : items) if (i.trip != null && i.trip.start == t.start) return i.trip;
            return null;
        }
    }

    /** Percent of the battery a drive (or a wait with the car on) used, -1 when the car didn't
     *  give both ends. A rise (charged with the car on along the way) counts as 0, not less. */
    static int used(Trips.Trip t) {
        if (t.socStart < 0 || t.socEnd < 0) return -1;
        return Math.max(0, t.socStart - t.socEnd);
    }

    /** Newest day first, at most maxDays. newestFirst = the list the page shows (Trips.newestFirst:
     *  short stops already merged, the drive in progress first); parked = parked.tsv. */
    static List<Day> of(List<Trips.Trip> newestFirst, List<Trips.Trip> parked, List<Trips.Charge> charges,
                        Calendar cal, int maxDays) {
        TreeMap<Long, Day> byDay = new TreeMap<>(Collections.reverseOrder());
        for (Trips.Trip t : newestFirst) add(byDay, cal, new Item(DRIVE, t, null, t.start));
        for (Trips.Trip p : parked) add(byDay, cal, new Item(PARKED, p, null, p.start));
        for (Trips.Charge c : charges) {
            // listed where the next drive was, as the list always had it
            for (Trips.Trip t : newestFirst) {
                if (c.to == t.start) {
                    // right after the drive before it, or first thing in the day after a night
                    long at = Math.max(c.from + 1, Trips.dayStart(t.start, cal));
                    if (at >= t.start) at = t.start - 1;
                    add(byDay, cal, new Item(CHARGE, null, c, at));
                    break;
                }
            }
        }
        List<Day> out = new ArrayList<>();
        for (Map.Entry<Long, Day> e : byDay.entrySet()) {
            Day d = e.getValue();
            Collections.sort(d.items, (x, y) -> Long.compare(x.at, y.at));
            for (Item i : d.items) {
                if (i.kind == CHARGE) continue;
                int u = used(i.trip);
                if (u > 0) d.used += u;
                if (i.kind == DRIVE) {
                    d.drives++;
                    d.km += i.trip.km;
                    d.min += Math.max(0, i.trip.min);
                    if (!Float.isNaN(i.trip.kwh)) d.kwh += i.trip.kwh;
                } else if (!Float.isNaN(i.trip.kwh)) {
                    d.parkedKwh += i.trip.kwh;
                }
            }
            out.add(d);
            if (out.size() >= maxDays) break;
        }
        return out;
    }

    private static void add(TreeMap<Long, Day> byDay, Calendar cal, Item i) {
        long day = Trips.dayStart(i.at, cal);
        Day d = byDay.get(day);
        if (d == null) {
            d = new Day();
            d.start = day;
            byDay.put(day, d);
        }
        d.items.add(i);
    }

    /** The day a trip is in, or null. */
    static Day find(List<Day> days, long dayStart) {
        for (Day d : days) if (d.start == dayStart) return d;
        return null;
    }
}
