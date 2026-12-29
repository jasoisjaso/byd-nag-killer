package au.jaso.naglab;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Trips, built from the car's OWN trip counters (BYD "current trip": distance, time and energy
 * since the car was switched on). The app never measures anything itself: it copies those
 * counters a few times a minute while the car is on, and a trip ends when the counters reset
 * (next car start). Cheap on purpose: no GPS, no extra polling, one small file. (The map behind
 * a trip is separate and off by default: see Routes.)
 *
 * Pure Java (no Android APIs) so it is tested on the Mac.
 */
final class Trips {
    private Trips() {
    }

    /** Ignore "trips" shorter than this (car switched on and off in the driveway). */
    static final float MIN_KM = 0.1f;
    /** How far over its size new a battery's kWh figure can be and still be believed: the same
     *  margin the battery test allows before it says the numbers don't add up. */
    static final float BAT_OVER = 1.3f;
    static final int GEAR_P = 1;

    /** One reading of the car. NaN / -1 = the car didn't give a usable value. */
    static final class Reading {
        long wall;
        float km = Float.NaN, kwh = Float.NaN, odo = Float.NaN, speed = Float.NaN;
        /** kWh in the battery right now by the car's battery computer (0.2 steps). The dash
         *  percent is this figure over what the computer thinks a full battery holds: on the
         *  12 Nov charge the percent ticked 53, 54, 55 exactly as this passed 53/54/55% of 81.0. */
        float bat = Float.NaN;
        /** The car's other "remaining energy" figure (0.1 steps). Rises faster than bat while
         *  charging (about the power at the wall, not what reaches the battery), so it is kept
         *  only to compare with a charger's own kWh count. Not used for anything shown yet. */
        float grid = Float.NaN;
        /** kWh the car has used since new (its own counter). Counts more than driving: divided
         *  by the odometer it comes out 7-9% over the car's own average (owner's car 18.5 vs
         *  16.9, issue #21 20.7 vs 19.4), so it is never shown as kWh/100km. */
        float life = Float.NaN;
        /** The car's own lifetime average, kWh/100km (general getTotalElecConPHMValue, 0.1
         *  steps): the figure the dash and the BYD app show as the accumulated average. */
        float life100 = Float.NaN;
        int min = -1, soc = -1, range = -1, gear = -1;
        /** The charger was in at this look. */
        boolean plugged;
        /** Plug-in hybrids only (read only there): fuel tank percent, km on fuel, and km on
         *  battery and fuel together, as the car's own dash gives them. -1 = no data (a car
         *  with no tank answers 255 / 2046 / 2047). Shark 6, discussion #57: 17% / 137 / 231. */
        int fuelPct = -1, fuelKm = -1, allKm = -1;

        static int fuelPct(int v) {
            return v >= 0 && v <= 100 ? v : -1;
        }

        static int fuelKm(int v) {
            return v >= 0 && v < 2000 ? v : -1;
        }

        /** The car's other remaining-energy figure (Reading.grid). Not kWh on a plug-in hybrid:
         *  the Shark 6 gives 22.6 at about 25% battery and 98.8 after a full charge, which reads
         *  like a percent (car reports 2Q7CUT, WCP6ZN, 18 Dec), so it isn't kept there. */
        static float grid(float v) {
            return CAR.hybrid ? Float.NaN : bat(v);
        }

        /** The menu's fuel line on a plug-in hybrid: percent and km on fuel and battery
         *  together, or null when the car hasn't given them (or isn't a hybrid). */
        String fuelLine() {
            if (!CAR.hybrid || fuelPct < 0 || allKm < 0) return null;
            return Words.f("batt_fuel_line", fuelPct, allKm);
        }

        /** 102.3 (all ones) = no data; 0 = not read. Anything outside 5-60 isn't a real average. */
        static float life100(float v) {
            return v >= 5 && v <= 60 ? v : Float.NaN;
        }

        /** BYD uses all-ones values (2047, 511, 1048575, ...) for "no data". */
        static float km(float v) {
            return v >= 0 && v < 5000 ? v : Float.NaN;
        }

        static float kwh(float v) {
            return v >= 0 && v < 500 ? v : Float.NaN;
        }

        /** kWh in the battery. A battery can't hold much more than the biggest one the car was
         *  sold with did new, so anything well over that isn't a reading. The Shark 6 gives none:
         *  its range line read "~501 km real" at 55% (discussion #57), which takes a figure of
         *  about 130 kWh in a 29.58 kWh battery (131.07 = 65535 x 0.002, all ones). */
        static float bat(float v) {
            return v > 0 && v < CAR.biggestPack() * BAT_OVER ? v : Float.NaN;
        }

        static float odo(float v) {
            return v > 0 && v < 1_000_000 ? v : Float.NaN;
        }

        static float speed(float v) {
            return v >= 0 && v < 300 ? v : Float.NaN;
        }

        static int min(int v) {
            return v >= 0 && v < 10_000 ? v : -1;
        }

        static int soc(int v) {
            return v >= 0 && v <= 100 ? v : -1;
        }

        static int range(int v) {
            return v >= 0 && v < 2000 ? v : -1;
        }

        Reading copy() {
            Reading c = new Reading();
            c.wall = wall; c.km = km; c.kwh = kwh; c.odo = odo; c.speed = speed; c.bat = bat; c.grid = grid;
            c.life = life; c.life100 = life100; c.min = min; c.soc = soc; c.range = range; c.gear = gear;
            c.plugged = plugged; c.fuelPct = fuelPct; c.fuelKm = fuelKm; c.allKm = allKm;
            return c;
        }

        boolean hasTrip() {
            return !Float.isNaN(km) && min >= 0;
        }

        /** Not in P, or rolling. Unknown gear counts as parked unless the speed says otherwise. */
        boolean moving() {
            return (gear > 0 && gear != GEAR_P) || (!Float.isNaN(speed) && speed > 1);
        }
    }

    /** One trip. kwh may be NaN (car didn't report it). */
    static final class Trip {
        long start, end;
        float km, kwh = Float.NaN, odoStart = Float.NaN, odoEnd = Float.NaN;
        /** kWh in the battery at the start and end (Reading.bat). NaN on trips from before 0.8.6. */
        float batStart = Float.NaN, batEnd = Float.NaN, gridStart = Float.NaN, gridEnd = Float.NaN;
        int min, socStart = -1, socEnd = -1;
        /** When the battery last went UP before this trip moved (charged with the car on): the
         *  real end of that charge. 0 = it didn't. */
        long rise;
        /** Who drove (driver profile 1 or 2, the driver when the trip began); 0 = from before
         *  driver profiles. Column 15. */
        int driver;
        /** Shown only: made by merge(), or contains the trip in progress. Not stored. */
        boolean merged, live;
        /** When the car was last looked at for this trip; 0 = loaded from the file. Not stored. */
        long seen;
        /** The counters of a drive that is over, being read again (see extend). Not stored. */
        boolean stale;
        /** The battery went up with the car standing: charging after the drive (see extend). Not stored. */
        boolean charged;
        /** Read back from trip-current.tsv and not yet seen going on: it takes a second look with
         *  the km or the trip clock further along. A car switched off and on again within a couple
         *  of minutes shows the old counters for a few seconds, too soon for the gap rule. Not stored. */
        boolean unseen;
        /** The first look after the load has been had (see unseen). Not stored. */
        boolean looked;
        /** When this app first saw it (Trip.start); 0 = loaded from the file. Not stored. */
        long watched;
        /** The counters at the first look (not stored): a spell first seen already minutes old
         *  inherited them (the screen waking in the night after a stored wait), and only what it
         *  added itself counts towards Parked, car on (#105). */
        int min0 = -1;
        float kwh0 = Float.NaN;
        /** What the car's own counters had when this trip began. 0 for a trip of its own; more
         *  for the drive after a charge made with the car left on: the car counts straight
         *  through that, so its figures less these are this drive's. Columns 16 to 18. */
        float cutKm, cutKwh;
        int cutMin;

        /** The drive went on after a charge without the car being switched off. */
        boolean cut() {
            return cutKm > 0;
        }

        /** The battery kWh figure moves in 0.2 steps; more than this up while standing = charging. */
        static final float BAT_RISE = 0.4f;

        /** Percent of the battery the drive used (#104: "36% → 11%, 25% used"), -1 when the car
         *  didn't give both ends. A rise (charged with the car on along the way) counts as 0. */
        int used() {
            if (socStart < 0 || socEnd < 0) return -1;
            return Math.max(0, socStart - socEnd);
        }

        /** A snapshot for the screens: the service keeps extending its own trip on its thread. */
        Trip copy() {
            Trip t = new Trip();
            t.start = start; t.end = end; t.km = km; t.kwh = kwh; t.odoStart = odoStart; t.odoEnd = odoEnd;
            t.batStart = batStart; t.batEnd = batEnd; t.gridStart = gridStart; t.gridEnd = gridEnd;
            t.min = min; t.socStart = socStart; t.socEnd = socEnd; t.rise = rise;
            t.merged = merged; t.live = live; t.driver = driver; t.seen = seen; t.stale = stale; t.charged = charged; t.unseen = unseen; t.looked = looked;
            t.watched = watched;
            t.min0 = min0;
            t.kwh0 = kwh0;
            t.cutKm = cutKm;
            t.cutKwh = cutKwh;
            t.cutMin = cutMin;
            return t;
        }

        static Trip start(Reading r) {
            Trip t = new Trip();
            t.watched = r.wall;
            t.min0 = r.min;
            t.kwh0 = r.kwh;
            t.start = r.wall - r.min * 60_000L;
            if (!Float.isNaN(r.odo)) t.odoStart = r.odo - r.km;
            t.socStart = r.soc;
            t.batStart = r.bat;
            t.gridStart = r.grid;
            t.extend(r);
            return t;
        }

        void extend(Reading r) {
            // Is this the drive going on right now, or its counters being read again later? At
            // the next car start the car still shows the OLD trip for a few seconds before it
            // resets (usually a bit further along than our last save: we poll once a minute and
            // get force-stopped at power-off), with tonight's charge in the battery %. The tell
            // is the gap: the car's trip clock runs while the car is on, so between two looks at
            // a drive that is going on it has moved about as far as the time has. A look that
            // comes much later than that is the old trip again, and so is every look after it
            // until the km climb from one look to the next.
            // (Up to 0.10.4 this was judged from the trip's start time. A start stamped too
            // early then made a whole drive count as late: issue #28, a drive shown "72% → 72%".)
            long last = seen != 0 ? seen : end;   // loaded from the file: where it was last saved
            boolean climbed = r.km > km + 0.05f;
            if (looked && (climbed || r.min > min)) unseen = false;
            looked = true;
            // Ahead of the charge checks below, which return early: last night's counters with
            // tonight's charge in the battery are old ones too (Since start reads this, #81).
            if (!climbed && last != 0 && r.wall - last > (r.min - min + 2) * 60_000L) stale = true;
            // Plugged in straight after the drive, with the screen still awake (issue #39, 13 Dec
            // 2026: 18% -> 78% overnight, no charge listed): the looks come a minute apart, so the
            // gap rule never fires and the drive took the battery all the way up. A battery that
            // goes UP while the car stands still is a charge, and the drive is over. Nothing about
            // it changes from here until the km climb (charged with the car on, then driven on).
            if (charged && !climbed) {
                seen = r.wall;
                return;
            }
            charged = false;
            if (!climbed && km >= MIN_KM && ((socEnd >= 0 && r.soc > socEnd)
                    || (!Float.isNaN(batEnd) && !Float.isNaN(r.bat) && r.bat > batEnd + BAT_RISE))) {
                charged = true;
                seen = r.wall;
                return;
            }
            if (last != 0 && r.wall - last > (r.min - min + 2) * 60_000L) stale = true;
            else if (climbed) stale = false;
            seen = r.wall;
            // A spell that went nowhere, read again later (next car start, or the screen waking
            // in the night with the trip clock running): nothing in it is this spell's any more.
            // Kept as last seen, so a "Parked, car on" row says 20 min, not the night (#105).
            if (stale && km < MIN_KM && r.km < MIN_KM) return;
            // A drive that is going on ends now. An old one ends by the car's own trip time, not
            // when we happened to look: stamping that look made the trip "end" hours later,
            // right before the next one, and the short-stop merge then glued a whole day of
            // drives onto the first (12 Nov: a "23 h 23" trip).
            // Neither km nor trip clock moving is the car switched off with the screen still up
            // (#39): that too ends by the trip clock.
            boolean going = climbed || r.min > min;
            end = stale || !going ? Math.max(end, Math.min(r.wall, start + (r.min + 1) * 60_000L)) : r.wall;
            km = r.km;
            min = r.min;
            if (!Float.isNaN(r.kwh)) kwh = r.kwh;
            if (!Float.isNaN(r.odo)) odoEnd = r.odo;
            // An old trip's counters are right, but the battery is what it is now, not then.
            if (r.soc >= 0 && (!stale || socEnd < 0)) socEnd = r.soc;
            // Up a little with the car standing isn't taken along: a slow charger adds less than
            // BAT_RISE from one look to the next, and minute by minute the drive's end went up
            // with the charge until too little of it was left to count.
            if (!Float.isNaN(r.bat) && (!stale || Float.isNaN(batEnd))
                    && (climbed || km < MIN_KM || Float.isNaN(batEnd) || r.bat <= batEnd)) batEnd = r.bat;
            if (!Float.isNaN(r.grid) && (!stale || Float.isNaN(gridEnd))) gridEnd = r.grid;
            if (socStart < 0) socStart = r.soc;
            if (Float.isNaN(batStart)) batStart = r.bat;
            // Charged with the car switched on, then driven off without a restart: the trip
            // starts from the charged battery, so the charge shows up before it.
            // The kWh count too: a short top-up can add a kWh or two without moving the %.
            if (r.km < MIN_KM && socStart >= 0 && (r.soc > socStart
                    || (r.soc == socStart && !Float.isNaN(r.bat) && !Float.isNaN(batStart) && r.bat > batStart + BAT_RISE))) {
                socStart = r.soc;
                rise = r.wall;
                if (!Float.isNaN(r.bat)) batStart = r.bat;
                if (!Float.isNaN(r.grid)) gridStart = r.grid;
            }
        }

        /** kWh/100km, NaN when it can't be worked out (too short or no energy figure). */
        float efficiency() {
            return km >= 1 && !Float.isNaN(kwh) ? kwh / km * 100f : Float.NaN;
        }

        String line() {
            return start + "\t" + end + "\t" + km + "\t" + min + "\t" + kwh + "\t" + odoStart + "\t"
                    + odoEnd + "\t" + socStart + "\t" + socEnd + "\t" + batStart + "\t" + batEnd + "\t" + gridStart + "\t" + gridEnd + "\t" + rise + "\t" + driver
                    + (cut() ? "\t" + cutKm + "\t" + cutMin + "\t" + cutKwh : "");
        }

        static Trip parse(String s) {
            String[] f = s.split("\t");
            if (f.length < 9) return null;
            try {
                Trip t = new Trip();
                t.start = Long.parseLong(f[0]);
                t.end = Long.parseLong(f[1]);
                t.km = Float.parseFloat(f[2]);
                t.min = Integer.parseInt(f[3]);
                t.kwh = Float.parseFloat(f[4]);
                t.odoStart = Float.parseFloat(f[5]);
                t.odoEnd = Float.parseFloat(f[6]);
                t.socStart = Integer.parseInt(f[7]);
                t.socEnd = Integer.parseInt(f[8]);
                if (f.length >= 13) {   // 0.8.6. (11 columns = an early test build that stored the wrong reading)
                    // Through the same check as a fresh reading: 0.10.16-exp3 and earlier stored
                    // the Shark 6's "no data" figure here as if it were kWh (see Reading.bat).
                    t.batStart = Reading.bat(Float.parseFloat(f[9]));
                    t.batEnd = Reading.bat(Float.parseFloat(f[10]));
                    t.gridStart = Reading.grid(Float.parseFloat(f[11]));
                    t.gridEnd = Reading.grid(Float.parseFloat(f[12]));
                    if (f.length >= 14) t.rise = Long.parseLong(f[13]);
                    if (f.length >= 15) t.driver = Integer.parseInt(f[14]);
                    if (f.length >= 18) {
                        t.cutKm = Float.parseFloat(f[15]);
                        t.cutMin = Integer.parseInt(f[16]);
                        t.cutKwh = Float.parseFloat(f[17]);
                    }
                }
                return t;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Follows the car's trip counters. Not thread-safe: one thread (the service's). */
    static final class Tracker {
        Trip current;
        /** After a reset the car doesn't zero its counters together: on the 11 Nov car test the
         *  minutes went to 0 about 10 s before km and kWh did. Until the counters are really back
         *  near zero (or HOLD_MS passes) we wait, else the old km get counted a second time. */
        static final long HOLD_MS = 60_000L;
        float holdKm = Float.NaN;
        int holdMin = -1;
        long holdUntil;

        /** The car's trip clock only counts to 59 minutes and then starts again at 0 (13 Nov
         *  2026, a 61 minute drive: 59, then 0 and 1 with the km still climbing; the trip was
         *  closed at 59 and a second one begun with all 47.6 km on it). The whole hours so far
         *  are kept here and added to what the car says. */
        int hours;
        /** A spell with the car on that went nowhere (#105, pama84: "0 km, 0.4 kWh, 20 min":
         *  waiting with the climate on), closed by the last update. The service stores it on its
         *  own (parked.tsv) and clears it; it is never a trip. */
        Trip idle;
        /** The minutes fell on the hour with the km unchanged: the clock passing the hour with
         *  the car standing, or the first half of a reset. Decided when the km move, or by then. */
        long fellUntil;
        /** The fullest look at the battery while it charged with the car on (Trip.charged), with
         *  the counters as they were: where the drive after it begins. */
        private Reading top;
        /** The trip clock at the last look while it charged: the drive's own minutes stand still
         *  then, and a second hour passing would go unseen. */
        private int heldMin;

        /** A charge made in the middle of a drive with the car left on: the counters never reset,
         *  so until 0.10.28-exp6 it was one trip and the charge showed nowhere. Driving on ends
         *  the drive to the charger, as switching the car off there would have. Only a rise
         *  watched while standing counts (never one from coasting downhill), of the size any
         *  charge needs, and on a plug-in hybrid with the charger in: its engine can charge the
         *  battery at a stop. */
        private boolean droveOnFromCharge(Reading r) {
            return top != null && current.charged && r.km - current.cutKm > current.km + 0.05f
                    && (!CAR.hybrid || top.plugged)
                    && Trips.charged(current.socEnd, top.soc, current.batEnd, top.bat);
        }

        private Trip afterCharge() {
            Trip t = new Trip();
            t.start = t.end = t.watched = t.seen = top.wall;
            t.km = 0;
            t.min = t.min0 = 0;
            t.cutKm = top.km;
            t.cutMin = top.min;
            t.cutKwh = top.kwh;
            t.kwh = t.kwh0 = Float.isNaN(top.kwh) ? Float.NaN : 0;
            t.odoStart = t.odoEnd = top.odo;
            t.socStart = t.socEnd = top.soc;
            t.batStart = t.batEnd = top.bat;
            t.gridStart = t.gridEnd = top.grid;
            t.looked = true;
            return t;
        }

        /** r with the counters as they count for the trip in hand. */
        private Reading own(Reading r) {
            if (!current.cut()) return r;
            Reading o = r.copy();
            o.km = r.km - current.cutKm;
            o.min = Math.max(0, r.min - current.cutMin);
            o.kwh = r.kwh - current.cutKwh;
            return o;
        }

        private Trip begin(Reading r) {
            hours = 0;
            fellUntil = 0;
            top = null;
            return Trip.start(r);
        }

        /** Feed a reading. Returns the trip that just ended (counters reset), else null.
         *  r.min comes in as the car gives it and goes out as the trip's full minutes. */
        Trip update(Reading r) {
            if (!r.hasTrip()) return null;
            int raw = r.min;
            if (!Float.isNaN(holdKm)) {
                boolean settled = r.km + 0.05f < holdKm && raw < holdMin;
                if (!settled && r.wall < holdUntil) return null;
                holdKm = Float.NaN;
                holdMin = -1;
                current = begin(r);
                return null;
            }
            if (current == null) {
                current = begin(r);
                return null;
            }
            // the car's counters for the drive so far (they run on through a charge, see top)
            final float km = current.cutKm + current.km;
            final int min = Math.max(current.cutMin + current.min, current.charged ? heldMin : 0);
            if (hours == 0 && min >= 60) hours = min / 60;   // the app was restarted mid-trip
            boolean kmDrop = r.km + 0.05f < km;
            boolean minDrop = (kmDrop ? raw : hours * 60 + raw) < min;
            if (minDrop && !kmDrop) {
                // Is the clock just passing the hour? Then the time since the trip began says so too.
                double sinceStart = (r.wall - current.start) / 60_000.0 + current.cutMin;
                boolean onTheHour = Math.abs(sinceStart - ((hours + 1) * 60 + raw)) <= 3;
                boolean moved = r.km > km + 0.05f;
                if (onTheHour && !moved && (fellUntil == 0 || r.wall < fellUntil)) {
                    if (fellUntil == 0) fellUntil = r.wall + HOLD_MS;
                    return null;   // standing: wait and see whether the km reset as well
                }
                if (onTheHour) {
                    while (hours * 60 + raw < min) hours++;
                    minDrop = false;
                }
            }
            fellUntil = 0;
            if (kmDrop || minDrop) {
                Trip done = current.km >= MIN_KM ? current : null;
                if (done == null && parkedOn(current)) idle = current;
                if (kmDrop && minDrop) {
                    current = begin(r);
                } else {
                    // Only one counter has reset so far: wait for the other.
                    holdKm = km;
                    holdMin = min;
                    holdUntil = r.wall + HOLD_MS;
                    current = null;
                    hours = 0;
                    top = null;
                }
                return done;
            }
            // The car drove further than this trip says: the counters reset while we weren't
            // looking (app killed between two drives). Close the old one where we last saw it.
            if (!Float.isNaN(r.odo) && !Float.isNaN(current.odoEnd)
                    && r.odo - current.odoEnd > (r.km - km) + 1f) {
                Trip done = current.km >= MIN_KM ? current : null;
                if (done == null && parkedOn(current)) idle = current;
                current = begin(r);
                return done;
            }
            r.min = hours * 60 + raw;
            if (droveOnFromCharge(r)) {
                Trip done = current;
                current = afterCharge();
                top = null;
                current.extend(own(r));
                return done;
            }
            // Hadn't gone anywhere at the last look, and the car's trip clock puts the start
            // somewhere else than where we stamped it: the screen came on by itself in the night
            // and the car is only being started now, the screen's own clock was wrong at the
            // first look, or the trip clock began to count later than the screen came on. The
            // trip begins here. (Issue #28: a 7:45 am drive listed at 3:42 am.) Judged by where
            // the trip stood, not by this look: the first look of the morning can come with the
            // car already rolling (the app shut down in the night and back a minute late).
            if (current.km < MIN_KM && !current.cut() && Math.abs(r.wall - r.min * 60_000L - current.start) > RESTAMP_MS) {
                if (parkedOn(current)) idle = current;   // last night's wait with the climate on (#105)
                current = Trip.start(r);
                return null;
            }
            current.extend(own(r));
            heldMin = current.charged ? r.min : 0;
            if (!current.charged) top = null;
            else if (top == null || fuller(r, top)) top = r.copy();
            return null;
        }

        private static boolean fuller(Reading r, Reading than) {
            if (r.soc != than.soc) return r.soc > than.soc;
            return !Float.isNaN(r.bat) && (Float.isNaN(than.bat) || r.bat > than.bat);
        }

        /** The trip clock counts whole minutes, so the start it gives wanders by up to one. */
        static final long RESTAMP_MS = 120_000L;
    }

    /** A car-on spell this long and using this much counts as "Parked, car on" (#105). Shorter
     *  or less is getting in and out, or the screen waking by itself. */
    static final int PARKED_MIN = 5;
    static final float PARKED_KWH = 0.1f;

    /** The car was on, went nowhere and used energy (the climate, seats, screen), and the app
     *  watched it happen: a trip with no km and the odometer still. Usually closed from the copy
     *  saved while it went on (the car stops the app at power-off), and the next start reads its
     *  counters again (stale): neither says it wasn't real. extend keeps a stale look off it. */
    static boolean parkedOn(Trip t) {
        return t != null && t.km < MIN_KM && t.min >= PARKED_MIN && !Float.isNaN(t.kwh) && t.kwh >= PARKED_KWH
                && t.end > t.start
                // seen for a while, or saved while it went on: not a stale reading picked up a
                // few seconds before the car reset its counters
                && (t.watched == 0 || t.end - t.watched >= 2 * 60_000L)
                // first seen already a whole spell old: its own share has to be one on its own
                && (t.watched == 0 || t.min0 < PARKED_MIN
                    || (t.min - t.min0 >= PARKED_MIN && !Float.isNaN(t.kwh0) && t.kwh - t.kwh0 >= PARKED_KWH))
                && (Float.isNaN(t.odoStart) || Float.isNaN(t.odoEnd) || t.odoEnd - t.odoStart < ODO_STILL);
    }

    /** parked.tsv: the car-on spells, in the trips' own line format, oldest first. Not through
     *  load(): its checks throw out exactly these (no km, odometer still). */
    static List<Trip> loadParked(File f) {
        List<Trip> out = new ArrayList<>();
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String l; (l = r.readLine()) != null; ) {
                Trip t = Trip.parse(l);
                if (t == null || t.km >= MIN_KM) continue;
                t.end = Math.min(t.end, t.start + (t.min + 1) * 60_000L);
                out.add(t);
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    /** Less than this on the odometer is "didn't go anywhere" (it counts in 0.1 km). */
    static final float ODO_STILL = 0.05f;

    /** A "trip" the car never drove. 22 Nov 2026, 2 a.m.: the head unit woke in the night with
     *  the last drive's counters still up (2.4 km, 0.7 kWh) and its trip clock running, and a
     *  2 h trip was stored while the car sat in the driveway. The odometer is the only figure
     *  that can't be stale like that: a trip has to move it, measured from the last real drive
     *  (a trip first seen at its end has no start of its own) or across the trip itself. With
     *  no odometer at all (rows from before it was stored) a trip with no start of its own that
     *  carries the drive before's exact km and kWh is that drive's counters read again.
     *  prev = the last stored real trip, or null. */
    static boolean ghost(Trip prev, Trip t) {
        if (prev != null && !Float.isNaN(prev.odoEnd) && !Float.isNaN(t.odoEnd)
                && t.odoEnd - prev.odoEnd < ODO_STILL) return true;
        if (!Float.isNaN(t.odoStart) && !Float.isNaN(t.odoEnd) && t.odoEnd - t.odoStart < ODO_STILL) return true;
        if (prev != null && Float.isNaN(t.odoStart) && Float.isNaN(t.odoEnd) && t.km == prev.km
                && (t.kwh == prev.kwh || (Float.isNaN(t.kwh) && Float.isNaN(prev.kwh)))) return true;
        return false;
    }

    // ---- Storage: trips.tsv (finished, append-only) + trip-current.tsv (the one in progress).

    static List<Trip> load(File f) {
        List<Trip> out = new ArrayList<>();
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = r.readLine()) != null) {
                Trip t = Trip.parse(l);
                if (t == null) continue;
                Trip prev = out.isEmpty() ? null : out.get(out.size() - 1);
                // 0.8.5-test builds could store the same drive twice (see Tracker hold): a copy
                // with the same km, 0 min, starting right after the real one ended. Skip it.
                if (prev != null && !t.cut() && t.min == 0 && t.km == prev.km && t.start - prev.end < 600_000L
                        && t.start >= prev.start) continue;
                // 0.9.0-exp4 and earlier cut a drive in two at the hour (see Tracker.hours): the
                // first piece stops at 59 minutes, the second starts a minute later with the
                // whole drive's km, counted from the same odometer start. Put them back together.
                if (prev != null && prev.km >= 1 && prev.min % 60 >= 58 && t.km + 0.05f >= prev.km
                        && !Float.isNaN(t.odoStart) && Math.abs(t.odoStart - prev.odoStart) < 0.15f
                        && t.start >= prev.start && t.start - prev.end < 600_000L) {
                    prev.min = (prev.min / 60 + 1) * 60 + t.min;
                    prev.end = Math.min(Math.max(prev.end, t.end), prev.start + (prev.min + 1) * 60_000L);
                    prev.km = t.km;
                    if (!Float.isNaN(t.kwh)) prev.kwh = t.kwh;
                    if (!Float.isNaN(t.odoEnd)) prev.odoEnd = t.odoEnd;
                    if (t.socEnd >= 0) prev.socEnd = t.socEnd;
                    if (!Float.isNaN(t.batEnd)) prev.batEnd = t.batEnd;
                    if (!Float.isNaN(t.gridEnd)) prev.gridEnd = t.gridEnd;
                    continue;
                }
                // 0.8.5 stored ends that were stamped at the NEXT car start (see Trip.extend).
                // The car's own trip time says when it really ended.
                t.end = Math.min(t.end, t.start + (t.min + 1) * 60_000L);
                if (ghost(prev, t)) continue;   // 0.9.0 and earlier stored these (see ghost)
                out.add(t);
            }
        } catch (IOException ignored) {
        }
        unstick(out);
        unrise(out);
        return out;
    }

    /** 0.10.5 and 0.10.6 (and 0.10.4 at times) could store a drive that took a charge made right
     *  after it (issue #39: "22% → 71%" over 8.5 km). A drive that used energy can't end with
     *  more battery than it began with, so such a row ends where its own kWh put it, and the
     *  charge shows between it and the next drive again. Charged with the car on before driving
     *  off is not this: the trip then starts from the charged battery (see Trip.rise).
     *  Not on a plug-in hybrid: its engine can charge the battery on a drive, so a rise is real. */
    static void unrise(List<Trip> chrono) {
        if (CAR.hybrid) return;
        for (Trip t : chrono) {
            if (t.socStart < 0 || t.socEnd < t.socStart + MIN_CHARGE_PCT || Float.isNaN(t.kwh) || t.kwh < 0.5f) continue;
            t.socEnd = Math.max(0, Math.round(t.socStart - t.kwh / PACK_KWH * 100f));
            if (!Float.isNaN(t.batStart) && !Float.isNaN(t.batEnd) && t.batEnd > t.batStart) t.batEnd = t.batStart - t.kwh;
            if (!Float.isNaN(t.gridStart) && !Float.isNaN(t.gridEnd) && t.gridEnd > t.gridStart) t.gridEnd = t.gridStart - t.kwh;
        }
    }

    /** A drive this size can't leave the battery where it was: 1.5% of the pack used moves the
     *  dash figure by at least one. */
    static final float STUCK_PCT = 1.5f;

    /** 0.10.4 and earlier could store a drive with its battery stuck at about the figure it
     *  started with (issue #28, "72% → 72%" over 10 km; see Trip.extend). Only rows that can't
     *  be right are touched: the battery fell by less than half of what the drive itself says
     *  it used. Where the next drive began is the best figure there is for where such a drive
     *  ended, as long as it is lower and no further down than the drive's own kWh explain (a
     *  charge, or days of drives the app missed, in between: left as stored). Oldest first.
     *  Not on a plug-in hybrid: its engine can hold the battery level for a whole drive. */
    static void unstick(List<Trip> chrono) {
        if (CAR.hybrid) return;
        for (int i = 0; i + 1 < chrono.size(); i++) {
            Trip t = chrono.get(i), next = chrono.get(i + 1);
            if (t.socStart < 0 || t.socEnd < 0 || next.socStart < 0 || Float.isNaN(t.kwh)) continue;
            float used = t.kwh / PACK_KWH * 100f;   // percent of the battery the drive used
            if (used < STUCK_PCT || t.socStart - t.socEnd >= used * 0.5f - 0.5f) continue;
            // Both figures stick together. If the kWh moved, the % is what the car gave.
            boolean bat = !Float.isNaN(t.batStart) && !Float.isNaN(t.batEnd);
            if (bat && t.batStart - t.batEnd >= t.kwh * 0.5f) continue;
            if (next.socStart >= t.socEnd || t.socStart - next.socStart > used + 2f) continue;
            t.socEnd = next.socStart;
            if (bat && next.batStart < t.batEnd && t.batStart - next.batStart <= t.kwh + 1.5f) t.batEnd = next.batStart;
            if (!Float.isNaN(t.gridStart) && !Float.isNaN(t.gridEnd) && t.gridStart - t.gridEnd < t.kwh * 0.5f
                    && next.gridStart < t.gridEnd && t.gridStart - next.gridStart <= t.kwh + 1.5f) t.gridEnd = next.gridStart;
        }
    }

    static void append(File f, Trip t) throws IOException {
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8)) {
            w.write(t.line() + "\n");
        }
    }

    static void saveCurrent(File f, Trip t) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            if (t != null) w.write(t.line() + "\n");
        }
        if (!tmp.renameTo(f)) throw new IOException("rename " + tmp);
    }

    static Trip loadCurrent(File f) {
        List<Trip> l = load(f);
        // A spell that hasn't gone anywhere yet (car on, parked: #105): load()'s checks are
        // for finished trips and throw it out (no km, odometer still).
        if (l.isEmpty()) l = loadParked(f);
        if (l.isEmpty()) return null;
        l.get(0).unseen = true;
        return l.get(0);
    }

    // ---- Summaries

    /** A stop shorter than this (servo, drop-off) doesn't split a trip. Owners expect one trip
     *  per journey; Polestar/Kia/BYD Trip Stats all merge short stops (trips-research). */
    static final long MERGE_GAP_MS = 10 * 60_000L;

    /** Newest first: the current trip (if it has gone anywhere) then the finished ones, with
     *  short stops merged. The stored trips stay as recorded; merging is only for showing. */
    static List<Trip> newestFirst(List<Trip> done, Trip current) {
        List<Trip> chrono = new ArrayList<>(done);
        if (current != null && current.km >= MIN_KM
                && !ghost(done.isEmpty() ? null : done.get(done.size() - 1), current)) chrono.add(current);
        List<Trip> merged = merge(chrono);
        List<Trip> out = new ArrayList<>();
        for (int i = merged.size() - 1; i >= 0; i--) out.add(merged.get(i));
        return out;
    }

    /** Oldest first in, oldest first out. A merged trip is a new object; a trip with nothing to
     *  merge is passed through as is (so the screen can still tell the current one). */
    static List<Trip> merge(List<Trip> chrono) {
        List<Trip> out = new ArrayList<>();
        for (Trip t : chrono) {
            Trip prev = out.isEmpty() ? null : out.get(out.size() - 1);
            if (prev != null && t.start - prev.end < MERGE_GAP_MS && t.start >= prev.start
                    && Charge.between(prev, t) == null   // a fast-charge stop stays visible
                    && (prev.driver == 0 || t.driver == 0 || prev.driver == t.driver)) {   // a driver change stays two trips
                out.set(out.size() - 1, join(prev, t));
            } else {
                out.add(t);
            }
        }
        return out;
    }

    static Trip join(Trip a, Trip b) {
        Trip j = new Trip();
        j.start = a.start;
        j.end = b.end;
        j.km = a.km + b.km;
        j.min = (int) ((b.end - a.start) / 60_000L);
        j.kwh = Float.isNaN(a.kwh) || Float.isNaN(b.kwh) ? Float.NaN : a.kwh + b.kwh;
        j.odoStart = a.odoStart;
        j.odoEnd = b.odoEnd;
        j.socStart = a.socStart >= 0 ? a.socStart : b.socStart;
        j.socEnd = b.socEnd >= 0 ? b.socEnd : a.socEnd;
        j.batStart = a.batStart;
        j.batEnd = b.batEnd;
        j.gridStart = a.gridStart;
        j.gridEnd = b.gridEnd;
        j.merged = true;
        j.live = b.live;
        j.driver = a.driver != 0 ? a.driver : b.driver;
        return j;
    }

    /** The last finished trip as the list shows it (short stops merged), or null. */
    static Trip lastShown(List<Trip> done) {
        List<Trip> m = merge(done);
        return m.isEmpty() ? null : m.get(m.size() - 1);
    }

    // ---- Charging. The app is not running while the car charges (the car is off), so a charge
    // is what the battery % says: higher at the start of a trip than at the end of the one before.

    /** The car the app is running on, asked of the car the first time anything here is used
     *  (CarModel.now). Tests change it with setCar. */
    static CarModel CAR = CarModel.now();
    /** What this car's battery held new. Not final on a car sold with more than one: the
     *  Sealion 7 comes with two packs (most cars 82.56 kWh; the European Excellence AWD
     *  91.3 kWh) and the car doesn't say which, so it is worked out from readings or picked by
     *  the owner (see guessPack). */
    static float PACK_KWH = CAR.pack();
    static final float PACK_STD = CarModel.SEALION_STD, PACK_BIG = CarModel.SEALION_BIG;
    /** The standard car tops out at 150 kW on a fast charger, the big-battery one at 230. */
    static final float BIG_PACK_KW = 165f;
    static final String KEY_SEEN_BIG = "seen_big_pack_charge";
    /** How PACK_KWH was settled, in words, for the report: a buyer has to be able to check it. */
    static String PACK_NOTE = "";

    /** For the tests: the app as it is on another car, starting from the battery most of that
     *  model have. On a car, CAR is settled once, above. */
    static void setCar(CarModel car) {
        CAR = car;
        PACK_KWH = car.pack();
        PACK_NOTE = "";
    }

    /** Which pack the readings point to: PACK_BIG, PACK_STD, or NaN when they can't tell.
     *  full = what a full battery holds now by the car's own readings; odo in km.
     *  A standard pack can't hold much more than it did new, so a clearly bigger reading is the
     *  big pack. A smaller reading is the standard pack on a young car; on an older car it
     *  could also be a worn big pack, so then it isn't called. */
    static float guessPack(float full, float odo) {
        if (Float.isNaN(full)) return Float.NaN;
        if (full >= 87.0f) return PACK_BIG;
        if (!Float.isNaN(odo) && odo < 40_000f) return PACK_STD;
        return Float.NaN;
    }
    /** The Sealion 7's on-board charger: 11 kW three-phase, 7 kW single-phase (BYD AU). */
    static final float AC_MAX_KW = 11f;
    /** A battery test starts at or below this. */
    static final int TEST_FROM_PCT = 10;
    /** Smaller rises are rounding or the battery settling, not a charge. */
    static final int MIN_CHARGE_PCT = 2;
    /** A rise in the car's own kWh count this big is a charge even when the % moved less than
     *  MIN_CHARGE_PCT: a short top-up (owner, 29 Dec: 1.68 kWh at the wall, 16 min, ~1.5 kWh
     *  into the battery, under 2% of the pack) was missed. The kWh figure moves in 0.2 steps, so
     *  1 kWh is well clear of it settling. */
    static final float MIN_CHARGE_KWH = 1.0f;

    /** Charged between a and b: the % rose by MIN_CHARGE_PCT, or the car's kWh count rose by
     *  MIN_CHARGE_KWH with the % agreeing (not down, and the kWh no more than the % rise plus
     *  rounding can hold: a kWh jump the % doesn't show is a bad reading, not a charge). */
    static boolean charged(int socFrom, int socTo, float batFrom, float batTo) {
        if (socFrom < 0 || socTo < 0) return false;
        int pct = socTo - socFrom;
        if (pct >= MIN_CHARGE_PCT) return true;
        if (pct < 0 || Float.isNaN(batFrom) || Float.isNaN(batTo)) return false;
        float kwh = batTo - batFrom;
        return kwh >= MIN_CHARGE_KWH && kwh <= (pct + 1.5f) * PACK_KWH / 100f;
    }

    static final class Charge {
        /** Between these two times (end of one trip, start of the next). */
        long from, to;
        /** When it was last seen still going up (car on while charging), else 0. */
        long seenUntil;
        int socFrom, socTo;
        /** kWh in the battery before and after, when the car gave it. */
        float batFrom = Float.NaN, batTo = Float.NaN, gridFrom = Float.NaN, gridTo = Float.NaN;

        /** The car's own count of what went in (not what the charger billed: losses aren't in it). */
        boolean measured() {
            return !Float.isNaN(batFrom) && !Float.isNaN(batTo) && batTo > batFrom;
        }

        /** The latest the charge can have ended: the start of the next trip, or later than that
         *  when it was watched going up with the car on and then driven off without a restart
         *  (the next trip then "started" when the car was switched on, before the charge). */
        long until() {
            return Math.max(to, seenUntil);
        }

        /** Average kW if the whole time it had was spent charging: the least the charger can
         *  have been doing. */
        float minKw() {
            float hours = (until() - from) / 3_600_000f;
            return hours > 0.01f ? kwh() / hours : Float.NaN;
        }

        /** More than an AC charger can give this car (11 kW), so it must have been a DC fast
         *  charger. False only means "can't tell": a fast charge followed by hours parked looks
         *  the same as a slow one, so the owner can change it. */
        boolean mustBeDc() {
            float kw = minKw();
            return !Float.isNaN(kw) && kw > AC_MAX_KW + 0.5f;
        }

        /** Measured when the car gave it, else worked out from the battery % and the pack size. */
        float kwh() {
            return measured() ? batTo - batFrom : (socTo - socFrom) * PACK_KWH / 100f;
        }

        static Charge between(Trip a, Trip b) {
            if (!charged(a.socEnd, b.socStart, a.batEnd, b.batStart)) return null;
            Charge c = new Charge();
            c.from = a.end;
            c.to = b.start;
            c.seenUntil = b.rise;
            c.socFrom = a.socEnd;
            c.socTo = b.socStart;
            c.batFrom = a.batEnd;
            c.batTo = b.batStart;
            c.gridFrom = a.gridEnd;
            c.gridTo = b.gridStart;
            return c;
        }
    }

    /** Charging the app saw itself, while it was running. The car keeps no record of when a
     *  charge began or ended (getChargingStartAndEndTime is a stub that returns null), and the
     *  app is stopped while the car is off, so these exist only when it was watching: charged
     *  with the car on, or the screen awake. Issue #39, 14 Dec 2026: an overnight charge showed
     *  as "6:09 pm - 8:12 am", the time parked, not 10:55 pm - 7:15 am. */
    static final class Seen {
        /** When charging began / ended, 0 = not seen (already going at the first look, or
         *  still going at the last). last = the last look that found it charging. */
        long start, end, last;
    }

    /** The app looks about once a minute; more than this between two looks = it wasn't watching. */
    static final long WATCH_GAP_MS = 3 * 60_000L;
    static final int SEEN_KEEP = 40;
    static final String KEY_CHARGES_SEEN = "charges_seen";

    static final class ChargeWatch {
        /** Oldest first. */
        final List<Seen> log = new ArrayList<>();
        /** The look before this one. Memory only: an app that was just started wasn't watching. */
        long prevLook;
        boolean prevCharging;

        /** One look at the car. charging = the car says it is charging (BMS state 1). True when
         *  the log changed and wants saving. */
        boolean look(long wall, boolean charging) {
            boolean watched = prevLook != 0 && wall >= prevLook && wall - prevLook <= WATCH_GAP_MS;
            Seen tail = log.isEmpty() ? null : log.get(log.size() - 1);
            boolean open = tail != null && tail.end == 0 && wall >= tail.last && wall - tail.last <= WATCH_GAP_MS;
            boolean changed = false;
            if (charging) {
                if (open) {
                    tail.last = wall;
                } else {
                    Seen s = new Seen();
                    // Not charging a minute ago with the app watching: it began just now.
                    s.start = watched && !prevCharging ? wall : 0;
                    s.last = wall;
                    log.add(s);
                    while (log.size() > SEEN_KEEP) log.remove(0);
                }
                changed = true;
            } else if (open && watched && prevCharging) {
                tail.end = wall;   // charging a minute ago, not now: it stopped (full, or unplugged)
                changed = true;
            }
            prevLook = wall;
            prevCharging = charging;
            return changed;
        }

        String save() {
            StringBuilder b = new StringBuilder();
            for (Seen s : log) b.append(s.start).append(',').append(s.end).append(',').append(s.last).append(';');
            return b.toString();
        }

        static ChargeWatch load(String saved) {
            ChargeWatch w = new ChargeWatch();
            if (saved == null) return w;
            for (String one : saved.split(";")) {
                String[] f = one.split(",");
                if (f.length != 3) continue;
                try {
                    Seen s = new Seen();
                    s.start = Long.parseLong(f[0]);
                    s.end = Long.parseLong(f[1]);
                    s.last = Long.parseLong(f[2]);
                    if (s.last > 0) w.log.add(s);
                } catch (NumberFormatException ignored) {
                    // a damaged entry: skip it
                }
            }
            return w;
        }
    }

    // ---- Why a charge stopped: body getBatteryManagementDeviceState, read-only. BYD's own
    // constants (re/charging-getters.md, 12 Nov): 2 CHARG_FINISH, 4 CHARG_TERMINATE, 5 BREAKDOWN_C10,
    // 6 BREAKDOWN_CHARGING_GUN, 7 BREAKDOWN_CHARGER, 8 BREAKDOWN_AC. 10 = "timed out" from another
    // project's list (owner's call); in our car's constants 10 is DISCHARG_READY, so it only
    // counts on the look a charge ends, never as a state by itself. Unknown = empty, never a guess.

    /** The car's state when it is a reason a charge stopped, else 0. */
    static int stopCode(int bms) {
        switch (bms) {
            case 2: case 4: case 5: case 6: case 7: case 8: case 10:
                return bms;
            default:
                return 0;
        }
    }

    /** "Car says: finished", or "" when the car gave no reason. */
    static String stopText(int code) {
        switch (stopCode(code)) {   // whole names, so WordsTest finds each one
            case 2: return Words.t("batt_stop_2");
            case 4: return Words.t("batt_stop_4");
            case 5: return Words.t("batt_stop_5");
            case 6: return Words.t("batt_stop_6");
            case 7: return Words.t("batt_stop_7");
            case 8: return Words.t("batt_stop_8");
            case 10: return Words.t("batt_stop_10");
            default: return "";
        }
    }

    /** One reason the car gave. wall = the end of the charge the app saw (atStart false), or
     *  when it was read at a car start (atStart true). */
    static final class Stop {
        long wall;
        int code;
        boolean atStart;
    }

    static final String KEY_CHARGE_STOPS = "charge_stops";

    /** Why charges stopped, the car's word for it. Its own pref, so the charge log keeps the
     *  format older builds read (going back a version must not lose the charge times). */
    static final class ChargeStops {
        /** Oldest first. */
        final List<Stop> log = new ArrayList<>();

        /** Every look, with the car's state (-1 = not read: the app only reads it with a plug
         *  in). A charge the app saw end gets the first stop code the car gives within one watch
         *  gap of that end. True when the log changed and wants saving. */
        boolean look(long wall, boolean charging, int bms, List<Seen> seen) {
            int code = stopCode(bms);
            if (charging || code == 0 || seen.isEmpty()) return false;
            Seen tail = seen.get(seen.size() - 1);
            if (tail.end == 0 || wall < tail.end || wall - tail.end > WATCH_GAP_MS) return false;
            for (Stop s : log) if (!s.atStart && s.wall == tail.end) return false;
            add(tail.end, code, false);
            return true;
        }

        /** The one read at a car start (CAR TEST: unproven that the car still holds the reason
         *  after a charge with it off). Kept only when it is a stop code and newer than the end
         *  of the last charge the app saw, so it can't be that charge's word again. */
        boolean atStart(long wall, int bms, List<Seen> seen) {
            int code = stopCode(bms);
            if (code == 0 || wall <= 0) return false;
            for (Seen s : seen) if (s.end >= wall || s.last >= wall) return false;
            add(wall, code, true);
            return true;
        }

        private void add(long wall, int code, boolean atStart) {
            Stop s = new Stop();
            s.wall = wall;
            s.code = code;
            s.atStart = atStart;
            log.add(s);
            while (log.size() > SEEN_KEEP) log.remove(0);
        }

        String save() {
            StringBuilder b = new StringBuilder();
            for (Stop s : log) b.append(s.wall).append(',').append(s.code).append(',').append(s.atStart ? 1 : 0).append(';');
            return b.toString();
        }

        static ChargeStops load(String saved) {
            ChargeStops w = new ChargeStops();
            if (saved == null) return w;
            for (String one : saved.split(";")) {
                String[] f = one.split(",");
                if (f.length != 3) continue;
                try {
                    Stop s = new Stop();
                    s.wall = Long.parseLong(f[0]);
                    s.code = stopCode(Integer.parseInt(f[1]));
                    s.atStart = "1".equals(f[2]);
                    if (s.wall > 0 && s.code != 0) w.log.add(s);
                } catch (NumberFormatException ignored) {
                    // a damaged entry: skip it
                }
            }
            return w;
        }
    }

    /** A start read counts for the charge the car stood parked for: read after it was parked
     *  and no later than this after the drive that ended the park began (the read comes a few
     *  seconds into the app's run; the trip's start is the car's own, from its trip clock). */
    static final long START_READ_SLACK_MS = 15 * 60_000L;

    /** Why this charge stopped, as the car said it; 0 = it didn't say (the row then says nothing).
     *  The app saw it end: the reason kept against that end, if any, and nothing else. Not seen
     *  ending (car off): the read at the next start, if it gave a stop code. */
    static int stopFor(Charge c, List<Seen> seen, List<Stop> stops) {
        Seen last = null;
        for (Seen s : seen) {
            if (s.last >= c.from && s.last <= c.until()) last = s;
        }
        if (last != null && last.end != 0) {
            for (Stop st : stops) if (!st.atStart && st.wall == last.end) return st.code;
            return 0;
        }
        int code = 0;
        for (Stop st : stops) {
            if (st.atStart && st.wall > c.from && st.wall <= c.until() + START_READ_SLACK_MS) code = st.code;
        }
        return code;
    }

    /** {began, ended} for this charge where the app saw it, 0 where it didn't. Charged with
     *  the car on and driven off without a restart counts as a seen end (Trip.rise). */
    static long[] seenFor(Charge c, List<Seen> log) {
        long start = 0, end = 0;
        boolean first = true;
        for (Seen s : log) {
            if (s.last < c.from || s.last > c.until()) continue;
            if (first) start = s.start;
            first = false;
            end = s.end;
        }
        if (end == 0 && c.seenUntil > c.from) end = c.seenUntil;
        if (start > 0 && end > 0 && end < start) end = 0;
        return new long[]{start, end};
    }

    /** The time line under a charge: when it really began and ended where the app saw it, else
     *  the time the car stood parked, which is all that is known. The row sits under rowDay. */
    static String chargeWhen(Charge c, long start, long end, long now, Calendar cal) {
        String rowDay = day(c.to, now, cal);
        if (start > 0 && end > 0) return stamp(start, rowDay, now, cal, false) + " – " + clock(end, cal);
        if (start > 0) return Words.f("batt_charging_from", stamp(start, rowDay, now, cal, true));
        if (end > 0) return Words.f("batt_charged_until", stamp(end, rowDay, now, cal, true));
        // Parked overnight needs no day: the row is the morning after. Keeps the line on one row.
        boolean overnight = Math.round((dayStart(c.to, cal) - dayStart(c.from, cal)) / 86_400_000.0) == 1;
        return Words.f("batt_parked", overnight ? clock(c.from, cal) : stamp(c.from, rowDay, now, cal, true), clock(c.to, cal));
    }

    /** "9:05 pm", with the day in front when it isn't the row's day. inLine = after a word,
     *  so "Yesterday" becomes "yesterday". */
    private static String stamp(long wall, String rowDay, long now, Calendar cal, boolean inLine) {
        String d = day(wall, now, cal);
        if (d.equals(rowDay)) return clock(wall, cal);
        if (inLine && (d.equals(Words.t("day_today")) || d.equals(Words.t("day_yesterday")))) {
            d = d.substring(0, 1).toLowerCase(Locale.ROOT) + d.substring(1);
        }
        return d + " " + clock(wall, cal);
    }

    /** Oldest first, from the trips as stored (plus the one in progress). */
    static List<Charge> charges(List<Trip> done, Trip current) {
        List<Charge> out = new ArrayList<>();
        Trip prev = null;
        for (int i = 0; i <= done.size(); i++) {
            Trip t = i < done.size() ? done.get(i) : current;
            if (t == null) continue;
            if (prev != null) {
                Charge c = Charge.between(prev, t);
                if (c != null) out.add(c);
            }
            prev = t;
        }
        return out;
    }

    /** Driven since the last charge: {km, kWh}. km is NaN when there is nothing to show (no
     *  charge in the log, or not driven since). The km come off the odometer, from where the
     *  first drive after the charge began to where the car is now, so they match a trip meter
     *  zeroed at the charger and a drive stored twice can't add to them (issue #28: the figure
     *  also left out the drive in progress). Rows without an odometer: the trips added up.
     *  current = the trip in progress or null; live = the latest reading or null. */
    static float[] sinceCharge(List<Trip> done, Trip current, Reading live) {
        // Called once a second while the page is up: only the trips since the charge are touched.
        int stored = done.size(), n = stored + (current != null ? 1 : 0);
        int first = -1;   // the first drive after the last charge
        for (int i = n - 1; i >= 1 && first < 0; i--) {
            Trip b = i < stored ? done.get(i) : current;
            if (Charge.between(done.get(i - 1), b) != null) first = i;
        }
        if (first < 0) return new float[]{Float.NaN, 0f};
        // The last drive's counters seen again (see ghost) are no drive. They still say where
        // the battery is, so a trip like that can be the one that shows the charge.
        boolean again = current != null && ghost(stored == 0 ? null : done.get(stored - 1), current);
        // And when it is the only thing after the charge, nothing has been driven since: its
        // odometer start is the old drive's, which would put that drive's km on the screen.
        if (again && first == stored) return new float[]{Float.NaN, 0f};
        float km = 0, kwh = 0;
        for (int i = first; i < n; i++) {
            if (i == stored && again) continue;
            Trip t = i < stored ? done.get(i) : current;
            km += t.km;
            if (!Float.isNaN(t.kwh)) kwh += t.kwh;
        }
        Trip after = first < stored ? done.get(first) : current, newest = current != null ? current : done.get(stored - 1);
        float from = !Float.isNaN(after.odoStart) ? after.odoStart : done.get(first - 1).odoEnd;
        float to = live != null && !Float.isNaN(live.odo) ? live.odo : newest.odoEnd;
        if (!Float.isNaN(from) && !Float.isNaN(to) && to >= from) km = to - from;
        return new float[]{km < MIN_KM ? Float.NaN : km, kwh};
    }

    /** A charge to this is a full charge. BYD's Blade (LFP) battery only learns where 100% is
     *  when it gets there, so owners are told to charge full now and then. */
    static final int FULL_PCT = 100;
    /** How far back to look for one: the page asks every second, and the log can be years long. */
    static final long FULL_LOOKBACK_MS = 90L * 86_400_000L;

    /** The last full charge in the log: {km driven since (NaN = can't tell), when it ended (the
     *  start of the drive after it), 1 when it is also the last charge}. Null when there's none
     *  in the last 90 days. km the same way as sinceCharge: off the odometer, trips added up
     *  when there isn't one. current = the trip in progress or null; live = latest reading or null. */
    static double[] sinceFull(List<Trip> done, Trip current, Reading live, long now) {
        int stored = done.size(), n = stored + (current != null ? 1 : 0);
        int full = -1, lastCharge = -1;
        for (int i = n - 1; i >= 1 && full < 0; i--) {
            Trip b = i < stored ? done.get(i) : current;
            if (now - b.start > FULL_LOOKBACK_MS) break;
            Charge c = Charge.between(done.get(i - 1), b);
            if (c == null) continue;
            if (lastCharge < 0) lastCharge = i;
            if (c.socTo >= FULL_PCT) full = i;
        }
        if (full < 0) return null;
        Trip after = full < stored ? done.get(full) : current;
        Trip newest = current != null ? current : done.get(stored - 1);
        boolean again = current != null && ghost(stored == 0 ? null : done.get(stored - 1), current);
        float km = 0;
        for (int i = full; i < n; i++) {
            if (i == stored && again) continue;
            km += (i < stored ? done.get(i) : current).km;
        }
        float from = !Float.isNaN(after.odoStart) ? after.odoStart : done.get(full - 1).odoEnd;
        float to = live != null && !Float.isNaN(live.odo) ? live.odo : newest.odoEnd;
        if (!(again && full == stored) && !Float.isNaN(from) && !Float.isNaN(to) && to >= from) km = to - from;
        return new double[]{km, after.start, full == lastCharge ? 1 : 0};
    }

    /** "Last full charge: 5 days ago, 292 km ago" for the Charging page, "" when there's none. */
    static String fullLine(double[] f, long now, Calendar cal) {
        if (f == null) return "";
        int ago = (int) Math.round((dayStart(now, cal) - dayStart((long) f[1], cal)) / 86_400_000.0);
        String when = ago <= 0 ? Words.t("day_today") : ago == 1 ? Words.t("day_yesterday") : Words.f("batt_days_ago", ago);
        when = when.substring(0, 1).toLowerCase(Locale.getDefault()) + when.substring(1);
        float km = (float) f[0];
        if (f[2] == 1 || Float.isNaN(km) || km < MIN_KM) return Words.f("batt_full_last", when);
        return Words.f("batt_full_since", when, km(km));
    }

    // ---- Battery health = the battery test (below): one full charge, start to finish.

    /** BYD Australia battery warranty: 8 years / 160,000 km, at least this much capacity. */
    static final float WARRANTY_PCT = 70f;
    /** At or over this a tested battery is simply called healthy. Our own line, not BYD's. */
    static final float HEALTHY_PCT = 90f;

    /** The plain line under the health figure. BYD's warranty level is the only hard line there
     *  is, so until other owners' results give a baseline that is all it is judged against. */
    static String verdict(float pct) {
        return pct >= HEALTHY_PCT ? Words.t("pure_health_healthy") : pct >= WARRANTY_PCT ? Words.t("pure_health_above_warranty")
                : Words.t("pure_health_below_warranty");
    }

    /** The test result as written: percent of new for a full-battery kWh, one decimal (#88), never
     *  above 100: a new pack often tests a touch over its label, and "101% of new" reads like a
     *  mistake. At the cap it is a whole "100": a decimal there would claim a precision it lacks. */
    static String pctShown(float kwh) {
        String s = one(Math.min(100f, kwh / PACK_KWH * 100f));
        return s.equals("100.0") ? "100" : s;
    }

    // ---- The battery test. The owner starts it, the app follows it step by step and says so,
    // and the result is the figure a buyer is shown: one charge from 10% or less to 100% on AC,
    // no driving in between. Nothing is counted unless it was started, so nobody waits half a
    // day on a test that was never running.

    static final class TestRun {
        /** GO_LOW only exists in files from an early build ("drive it down first"); see parse. */
        static final int IDLE = 0, GO_LOW = 1, CHARGE = 2, DONE = 3, FAILED = 4;
        int state = IDLE;
        long startWall, lowWall, endWall;
        int lowSoc = -1, lastSoc = -1;
        float lowBat = Float.NaN, lowOdo = Float.NaN, endBat = Float.NaN, fullKwh = Float.NaN;
        /** Where the car stood at the first look after it had clearly charged (2% or more above
         *  the low point). "Driven before it was full" is measured from here, not from the low
         *  point: the app is shut down with the car, so the last low point it saved can be a
         *  minute of driving short of where the car was parked. NaN = not charged yet. */
        float chargedOdo = Float.NaN;
        String reason = "";

        boolean running() {
            return state == CHARGE;
        }

        /** Can it start right now: the battery has to be at TEST_FROM_PCT or less already. Never
         *  on a plug-in hybrid: it keeps about 20% in reserve, so the start can't be reached. */
        static boolean canStart(Reading now) {
            return !CAR.hybrid && now != null && now.soc >= 0 && now.soc <= TEST_FROM_PCT && !Float.isNaN(now.bat);
        }

        /** Starts only from a low battery (no "drive it down first" waiting state). */
        synchronized boolean start(long wall, Reading now) {
            if (!canStart(now)) return false;
            state = CHARGE;
            startWall = wall;
            endWall = 0;
            lastSoc = now.soc;
            endBat = fullKwh = chargedOdo = Float.NaN;
            reason = "";
            setLow(now);
            return true;
        }

        synchronized void stop() {
            state = IDLE;
            reason = "";
        }

        /** kWh that went into the battery between the low point and full. */
        float kwhIn() {
            return endBat - lowBat;
        }

        /** Feed every reading while a test is on. True when anything that is stored changed
         *  (save it): the app is shut down with the car, so what isn't saved is lost. */
        synchronized boolean update(Reading r, boolean dcPlug) {
            if (!running() || r == null || r.soc < 0) return false;
            String before = line();
            lastSoc = r.soc;
            if (r.soc <= lowSoc && !Float.isNaN(r.bat) && r.bat <= lowBat + 0.01f) {
                // Still running it down: the low point follows, every time it moves.
                if (r.soc != lowSoc || Float.compare(r.bat, lowBat) != 0 || Float.compare(r.odo, lowOdo) != 0) {
                    setLow(r);
                }
                chargedOdo = Float.NaN;
            } else if (dcPlug) {
                fail("A fast (DC) charger was plugged in. The test needs an AC charger.");
            } else if (r.soc > lowSoc + 1) {
                if (Float.isNaN(chargedOdo)) chargedOdo = r.odo;   // charged since the low point: it stands here
                if (r.soc >= 100 && !Float.isNaN(r.bat)) {
                    finish(r);
                } else if (!Float.isNaN(r.odo) && !Float.isNaN(chargedOdo) && r.odo - chargedOdo > 0.5f) {
                    fail("The car was driven at " + r.soc + "% before the battery was full.");
                }
            }
            return !line().equals(before);
        }

        /** The first look at a full battery. */
        private void finish(Reading r) {
            endBat = r.bat;
            endWall = r.wall;
            // the dash rounds down, so the low point was on average half a percent higher
            fullKwh = (endBat - lowBat) / (100f - (lowSoc + 0.5f)) * 100f;
            float hours = (endWall - lowWall) / 3_600_000f;
            float kw = hours > 0.01f ? kwhIn() / hours : Float.NaN;
            if (!Float.isNaN(kw) && kw > AC_MAX_KW + 0.5f) {
                // Charged with the car off, so no plug was seen, but no AC charger is this quick.
                fail("It charged faster than an AC charger can (" + one(kwhIn()) + " kWh in "
                        + duration(Math.round(hours * 60f)) + "). The test needs an AC charger.");
            } else if (fullKwh < PACK_KWH * 0.6f || fullKwh > PACK_KWH * BAT_OVER) {
                fail("The car's numbers for this charge don't add up (" + one(fullKwh) + " kWh). Try again.");
            } else {
                state = DONE;
            }
        }

        private void setLow(Reading r) {
            lowSoc = r.soc;
            lowBat = r.bat;
            lowOdo = r.odo;
            lowWall = r.wall;
        }

        /** Why the test stopped, in the app's language. The file keeps the English (it's
         *  logged too), so the four known sentences are read back and said again. */
        String reasonShown() {
            java.util.regex.Matcher m;
            if (reason.startsWith("A fast (DC) charger was plugged in.")) return Words.t("test_fail_dc");
            if ((m = java.util.regex.Pattern.compile("The car was driven at (\\d+)% before").matcher(reason)).find())
                return Words.f("test_fail_driven", Integer.parseInt(m.group(1)));
            if ((m = java.util.regex.Pattern.compile("faster than an AC charger can \\((\\S+) kWh in (.+)\\)\\.").matcher(reason)).find())
                return Words.f("test_fail_too_fast", m.group(1), m.group(2));
            if ((m = java.util.regex.Pattern.compile("don't add up \\((\\S+) kWh\\)").matcher(reason)).find())
                return Words.f("test_fail_numbers", m.group(1));
            return reason;
        }

        private void fail(String why) {
            state = FAILED;
            reason = why;
        }

        /** chargedOdo goes last, after the reason, so an older build still reads the file. */
        String line() {
            return state + "\t" + startWall + "\t" + lowWall + "\t" + endWall + "\t" + lowSoc + "\t" + lastSoc + "\t"
                    + lowBat + "\t" + lowOdo + "\t" + endBat + "\t" + fullKwh + "\t" + reason.replace('\t', ' ')
                    + "\t" + chargedOdo;
        }

        static TestRun parse(String s) {
            TestRun t = new TestRun();
            if (s == null) return t;
            String[] f = s.split("\t", -1);
            if (f.length < 11) return t;
            try {
                t.state = Integer.parseInt(f[0]);
                t.startWall = Long.parseLong(f[1]);
                t.lowWall = Long.parseLong(f[2]);
                t.endWall = Long.parseLong(f[3]);
                t.lowSoc = Integer.parseInt(f[4]);
                t.lastSoc = Integer.parseInt(f[5]);
                t.lowBat = Float.parseFloat(f[6]);
                t.lowOdo = Float.parseFloat(f[7]);
                t.endBat = Float.parseFloat(f[8]);
                t.fullKwh = Float.parseFloat(f[9]);
                t.reason = f[10];
                if (f.length >= 12) t.chargedOdo = Float.parseFloat(f[11]);
            } catch (NumberFormatException e) {
                return new TestRun();
            }
            if (t.state == GO_LOW) t.state = IDLE;   // an early build had a "drive it down" step
            return t;
        }

        static TestRun load(File f) {
            if (!f.exists()) return new TestRun();
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                return parse(r.readLine());
            } catch (IOException e) {
                return new TestRun();
            }
        }

        synchronized void save(File f) throws IOException {
            File tmp = new File(f.getPath() + ".tmp");
            try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                w.write(line() + "\n");
            }
            if (!tmp.renameTo(f)) throw new IOException("rename " + tmp);
        }
    }

    // ---- Cross-checks on the battery test, said the same way here and on the collector's report
    // page (/v/<code>). Both compare the test with energy the battery computer didn't work out.

    /** What a home AC charge gets into the battery out of what the charger meters. Outside this,
     *  one of the two figures is off. 93% on two cars (owner's 15 Nov test, #21). */
    static final float CHARGER_LO = 0.82f, CHARGER_HI = 0.96f;
    /** The car's trip counter against the drop in the battery's own energy figure over the same
     *  drives. They never match: the trip counter counts about 5% less (prochford's 72 trips,
     *  Nov-Dec 2026: 0.92-0.95 per drive). A battery figure that overstates the battery pushes it
     *  lower. PROVISIONAL: one car's range, widened; the car report carries each car's figure
     *  ("trip counter vs battery") so it can be narrowed. Same numbers in the collector. */
    static final float DRIVE_LO = 0.88f, DRIVE_HI = 0.99f;
    /** The driving check counts once this much of the battery figure has been driven off. */
    static final float DRIVE_MIN_KWH = 25f;

    /** A drive the checks can use: both counters moved and agree roughly. A battery figure that
     *  didn't move while the car was driven is the stuck reading from #28, not a real drive. */
    static boolean checkable(Trip t) {
        if (Float.isNaN(t.kwh) || Float.isNaN(t.batStart) || Float.isNaN(t.batEnd) || t.kwh <= 0) return false;
        float drop = t.batStart - t.batEnd;
        if (drop < 0.05f) return false;
        if (drop < 0.5f && t.kwh < 0.5f) return true;   // too short to judge: 0.1 kWh steps
        float r = t.kwh / drop;
        return r >= 0.5f && r <= 1.5f;
    }

    /** {trip counter kWh, battery figure drop kWh, drives} over every checkable drive since. */
    static float[] counterVsBattery(List<Trip> trips, long since) {
        float k = 0, b = 0;
        int n = 0;
        for (Trip t : trips) {
            if (t.start < since || !checkable(t)) continue;
            k += t.kwh;
            b += t.batStart - t.batEnd;
            n++;
        }
        return new float[]{k, b, n};
    }

    /** The driving check for a test that finished at `from`: the drives after it, up to the
     *  first charge (a charge between drives ends it: the battery figure is reset by charging).
     *  {trip kWh, battery drop kWh, drives, 1 if a charge has ended it}. */
    static float[] driveAfter(List<Trip> trips, long from) {
        float k = 0, b = 0;
        int n = 0;
        Trip prev = null;
        for (Trip t : trips) {
            if (from <= 0 || t.start < from) continue;
            if (prev != null && charged(prev, t)) return new float[]{k, b, n, 1};
            prev = t;
            if (!checkable(t)) continue;
            k += t.kwh;
            b += t.batStart - t.batEnd;
            n++;
            // Stop at the drive that reaches the minimum: that's the figure sent to the
            // collector once, so the car's report and the online page show the same check.
            if (b >= DRIVE_MIN_KWH) break;
        }
        return new float[]{k, b, n, 0};
    }

    private static boolean charged(Trip a, Trip b) {
        if (a.socEnd >= 0 && b.socStart >= 0 && b.socStart > a.socEnd + 1) return true;
        return !Float.isNaN(a.batEnd) && !Float.isNaN(b.batStart) && b.batStart > a.batEnd + 0.5f;
    }

    static boolean chargerAgrees(float share) {
        return share >= CHARGER_LO && share <= CHARGER_HI;
    }

    static boolean driveAgrees(float ratio) {
        return ratio >= DRIVE_LO && ratio <= DRIVE_HI;
    }

    // ---- Money. Prices are what the owner typed; nothing is assumed.

    /** kWh the car's figures count are what reached the BATTERY (the dash shows the same, after
     *  charging losses), but the bill is for what came out of the wall. On AC that's more: on the
     *  owner's car the charger put in 81.4 kWh for 75.6 kWh into the battery (15 Nov 2026, one
     *  full AC charge from 8%, = 1.077). Used until the owner's own battery test says better. */
    static final float AC_LOSS_DEFAULT = 1.08f;

    /** Wall kWh per battery kWh on AC: from the owner's battery test when the charger's figure
     *  was typed in (believed between 1.0 and 1.3), else AC_LOSS_DEFAULT. */
    static float acLoss(float chargerKwh, float batteryKwh) {
        if (chargerKwh > 0 && batteryKwh > 0) {
            float f = chargerKwh / batteryKwh;
            if (f >= 1.0f && f <= 1.3f) return f;
        }
        return AC_LOSS_DEFAULT;
    }

    /** Dollars for a charge at the price for its kind, NaN when that price isn't set. AC is
     *  billed at the wall, so battery kWh x acLoss. DC: battery kWh as it is (fast chargers meter
     *  close to the car and BYD's DC losses aren't measured, so nothing is added). */
    static float chargeCost(Charge c, boolean dc, int acCents, int dcCents, float acLoss) {
        int cents = dc ? dcCents : acCents;
        return cents > 0 ? c.kwh() * (dc ? 1f : acLoss) * cents / 100f : Float.NaN;
    }

    /** What the same km would have cost in the petrol car the owner picked (litres per 100 km
     *  times ten, cents per litre). NaN until both are set. */
    static float petrolCost(float km, int l100x10, int centsPerLitre) {
        if (l100x10 <= 0 || centsPerLitre <= 0) return Float.NaN;
        return km * (l100x10 / 10f) / 100f * centsPerLitre / 100f;
    }

    static String dollars(float v) {
        if (Float.isNaN(v)) return "";
        String n = v >= 100 ? String.format(Words.locale(), "%,.0f", v) : String.format(Words.locale(), "%.2f", v);
        return Words.f("money", n);   // "$12.40", "12,40 zł"
    }

    /** kWh charged per calendar month, oldest first, this month last. */
    static float[] months(List<Charge> charges, long now, Calendar cal, int n) {
        float[] out = new float[n];
        cal.setTimeInMillis(now);
        int nowM = cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH);
        for (Charge c : charges) {
            cal.setTimeInMillis(c.to);
            int ago = nowM - (cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH));
            if (ago >= 0 && ago < n) out[n - 1 - ago] += c.kwh();
        }
        return out;
    }

    static String[] monthLabels(long now, Calendar cal, int n) {
        String[] out = new String[n];
        cal.setTimeInMillis(now);
        int m = cal.get(Calendar.MONTH);
        String[] names = months();
        for (int i = 0; i < n; i++) out[n - 1 - i] = names[((m - i) % 12 + 12) % 12];
        return out;
    }

    /** The battery report: one page the owner can print or hand to a buyer. Plain HTML, no
     *  scripts, nothing loaded from the internet. It says what it is: the owner's log of what
     *  the car's battery computer reported, not a certificate.
     *  test = the battery test (only a finished one is shown); it leads the page. testCharger =
     *  kWh the charger showed for that test if the owner typed it. lifeKwh = kWh the car has
     *  used since new (its own counter). life100 = the car's own lifetime average. */
    static String report(List<Trip> done, Trip current, TestRun test,
                         float testCharger, String vin, float odo, float lifeKwh, float life100,
                         String appVersion, long now, Calendar cal) {
        return report(done, current, test, testCharger, vin, odo, lifeKwh, life100, appVersion, now, cal, null);
    }

    /** verify = the code the collector gave this test (null if it wasn't shared): the page
     *  anyone can open to see the same result, which nobody can change. */
    static String report(List<Trip> done, Trip current, TestRun test,
                         float testCharger, String vin, float odo, float lifeKwh, float life100,
                         String appVersion, long now, Calendar cal, String verify) {
        List<Charge> ch = charges(done, current);
        if (test != null && test.state != TestRun.DONE) test = null;
        StringBuilder h = new StringBuilder(4096);
        h.append("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>Battery report</title><style>")
                .append("body{font:15px/1.55 -apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif;color:#1b1d21;max-width:760px;margin:28px auto;padding:0 20px}")
                .append(".brand{display:flex;justify-content:space-between;align-items:baseline;border-bottom:3px solid #e2620e;padding-bottom:10px}")
                .append("h1{font-size:24px;margin:0;letter-spacing:-.01em}h2{font-size:12px;text-transform:uppercase;letter-spacing:.09em;color:#6b7078;margin:30px 0 10px}")
                .append(".sub{color:#5c6169}.small{font-size:13px;color:#6b7078}")
                .append(".big{font-size:44px;font-weight:300;line-height:1.05}.row{display:flex;align-items:center;gap:22px}table{border-collapse:collapse;width:100%}")
                .append(".grid{display:grid;grid-template-columns:repeat(4,1fr);border:1px solid #e3e5e8;border-radius:10px;overflow:hidden;margin:18px 0}")
                .append(".grid div{padding:10px 12px;border-right:1px solid #e3e5e8}.grid div:last-child{border-right:0}")
                .append(".grid span{display:block;font-size:11px;text-transform:uppercase;letter-spacing:.06em;color:#6b7078}.grid b{font-size:17px;font-weight:600}")
                .append(".check{display:flex;gap:12px;padding:10px 0;border-top:1px solid #eceef0}.check:first-of-type{border-top:0}")
                .append(".dot{flex:none;width:10px;height:10px;border-radius:50%;margin-top:7px;background:#1a9d55}.dot.warn{background:#d98a1f}.dot.none{background:#c4c8ce}")
                .append(".check p{margin:0}.verdict{display:inline-block;margin-top:8px;padding:3px 10px;border-radius:999px;background:#e8f6ee;color:#137a42;font-size:13px;font-weight:600}")
                .append(".verdict.warn{background:#fdf1e1;color:#9a5a08}.verdict.none{background:#eef0f2;color:#5c6169}")
                .append("td,th{text-align:left;padding:5px 10px 5px 0;border-bottom:1px solid #e3e5e8;font-size:14px}")
                .append(".box{border:1px solid #d5d8dc;border-radius:10px;padding:12px 14px;margin-top:22px;font-size:14px}.online{border-color:#e2620e}")
                .append("@media (max-width:560px){.grid{grid-template-columns:1fr 1fr}.grid div:nth-child(2){border-right:0}.grid div:nth-child(-n+2){border-bottom:1px solid #e3e5e8}}")
                .append("@media print{body{margin:0}}</style></head><body>");
        h.append("<div class=\"brand\"><h1>Battery report</h1><span class=\"small\">Nag Killer</span></div><div class=\"sub\" style=\"margin-top:8px\">BYD ").append(CAR.name);
        if (vin != null) h.append(" &middot; VIN ").append(vin);
        h.append("<br>").append(dateLong(now, cal));
        if (!Float.isNaN(odo)) h.append(" &middot; ").append(String.format(Locale.US, "%,.0f", odo)).append(' ').append(Units.word());
        h.append("</div>");

        if (test != null) {
            float tk = test.fullKwh;
            boolean hasCharger = !Float.isNaN(testCharger) && testCharger > 0;
            float share = hasCharger ? test.kwhIn() / testCharger : Float.NaN;
            float[] d = driveAfter(done, test.endWall);
            boolean hasDrive = d[1] >= DRIVE_MIN_KWH;
            float dr = hasDrive ? d[0] / d[1] : Float.NaN;
            int checks = (hasCharger ? 1 : 0) + (hasDrive ? 1 : 0);
            int agree = (hasCharger && chargerAgrees(share) ? 1 : 0) + (hasDrive && driveAgrees(dr) ? 1 : 0);
            String verdict = checks == 0 ? "<span class=\"verdict none\">Not cross-checked yet</span>"
                    : agree < checks ? "<span class=\"verdict warn\">A cross-check disagrees</span>"
                    : "<span class=\"verdict\">" + (checks == 2 ? "Checked two ways" : "Cross-checked") + "</span>";
            h.append("<h2>State of health</h2><div class=\"row\">").append(ringSvg(tk / PACK_KWH * 100f, pctShown(tk)))
                    .append("<div><div class=\"big\">").append(pctShown(tk))
                    .append("% of new</div><div class=\"sub\">tested ").append(dateLong(test.endWall, cal))
                    .append(Float.isNaN(test.lowOdo) ? "" : String.format(Locale.US, " at %,.0f %s", test.lowOdo, Units.word()))
                    .append("<br><span class=\"small\">orange mark = the ").append((int) WARRANTY_PCT).append("% warranty line</span></div>")
                    .append(verdict).append("</div></div>");
            h.append("<div class=\"grid\"><div><span>Full battery now</span><b>").append(one(tk)).append(" kWh</b></div>")
                    .append("<div><span>When new</span><b>").append(String.format(Locale.US, "%.2f", PACK_KWH)).append(" kWh</b></div>")
                    .append("<div><span>Test charge</span><b>").append(test.lowSoc).append("% to 100%</b></div>")
                    .append("<div><span>Into the battery</span><b>").append(one(test.kwhIn())).append(" kWh</b></div></div>");
            h.append("<p>Battery test: one charge from ").append(test.lowSoc)
                    .append("% to 100% with no driving in between. The battery took <b>")
                    .append(one(test.kwhIn())).append(" kWh</b>, which makes a full battery <b>").append(one(tk))
                    .append(" kWh</b> against ").append(one(PACK_KWH)).append(" kWh new.</p>");

            h.append("<h2>Cross-checks</h2><div>");
            if (hasCharger) {
                h.append("<div class=\"check\"><span class=\"dot").append(chargerAgrees(share) ? "" : " warn").append("\"></span><p><b>Charger meter: ")
                        .append(Math.round(share * 100f)).append("%</b><br>The charger's own display showed ").append(one(testCharger))
                        .append(" kWh delivered, so ").append(Math.round(share * 100f)).append("% of it reached the battery")
                        .append(chargerAgrees(share) ? " (normal for a home charger: the rest is lost as heat)."
                                : String.format(Locale.US, " (outside the usual %d to %d%%: check the figures).",
                                Math.round(CHARGER_LO * 100f), Math.round(CHARGER_HI * 100f)))
                        .append("</p></div>");
            } else {
                h.append("<div class=\"check\"><span class=\"dot none\"></span><p><b>Charger meter: not added</b><br>")
                        .append("The owner didn't type in what the charger delivered for this test.</p></div>");
            }
            if (hasDrive) {
                h.append("<div class=\"check\"><span class=\"dot").append(driveAgrees(dr) ? "" : " warn").append("\"></span><p><b>Driving check: ")
                        .append(Math.round(dr * 100f)).append("%</b><br>On the ").append((int) d[2])
                        .append(" drives after the test the battery's own figure went down by ").append(one(d[1]))
                        .append(" kWh and the car's trip counter counted ").append(one(d[0])).append(" kWh of it, ")
                        .append(Math.round(dr * 100f)).append("%. ")
                        .append(driveAgrees(dr) ? String.format(Locale.US, "Cars checked so far sit at %d to %d%%, so it agrees.",
                                Math.round(DRIVE_LO * 100f), Math.round(DRIVE_HI * 100f))
                                : dr < DRIVE_LO ? "That's lower than other cars: what a battery figure that overstates the battery looks like."
                                : "That's higher than other cars: the battery figure may understate the battery.")
                        .append("</p></div>");
            } else {
                h.append("<div class=\"check\"><span class=\"dot none\"></span><p><b>Driving check: ")
                        .append(d[3] > 0 ? "not done" : "not yet").append("</b><br>")
                        .append(d[3] > 0 ? "The car was charged again before " + km(DRIVE_MIN_KWH) + " kWh had been driven after the test."
                                : one(d[1]) + " of " + km(DRIVE_MIN_KWH) + " kWh driven since the test so far.")
                        .append("</p></div>");
            }
            h.append("</div>");
            if (verify != null) {
                h.append("<div class=\"box online\"><b>Check this result online:</b> ").append(Share.URL).append("/v/").append(verify)
                        .append("<br>Code ").append(verify).append(". The page shows the same test as the car sent it, with the cross-checks, ")
                        .append("and can't be changed afterwards. No VIN, name or place is on it.</div>");
            }
        }
        if (test == null) {
            h.append("<h2>State of health</h2><p>No battery test yet. The test is one charge from ")
                    .append(TEST_FROM_PCT).append("% or less to 100% on an AC charger, with no driving in between; ")
                    .append("the app works out what a full battery holds from that charge.</p>");
        }
        h.append("<p class=\"small\"><b>Battery size used for the percentages: ").append(one(PACK_KWH)).append(" kWh.</b> ");
        if (CAR.onePack()) {
            h.append("The ").append(CAR.name).append(" was sold with this one battery size.</p>");
        } else {
            h.append(PACK_NOTE).append(" The Sealion 7 was sold with an 82.56 kWh battery (all Australian and NZ cars; "
                    + "Comfort and Design in the UK and Europe) and a 91.3 kWh battery (Excellence AWD in the UK and Europe). "
                    + "If the wrong size is used the percentages are wrong: measured against the smaller one, a worn larger "
                    + "battery looks healthier than it is. Check the size against the car's trim, and go by the kWh figures, "
                    + "which don't depend on it.</p>");
        }
        h.append("<p class=\"sub\">BYD Australia battery warranty: 8 years or 160,000 km, at least ")
                .append((int) WARRANTY_PCT).append("% capacity.");
        h.append("</p>");


        String since = sinceNew(odo, lifeKwh, life100);
        if (since != null) h.append("<h2>Use since new</h2><p>").append(since).append("</p>");
        h.append("<h2>Charging</h2>");
        if (ch.isEmpty()) {
            h.append("<p>No charges logged yet.</p>");
        } else {
            float kwh = 0;
            int toFull = 0, over80 = 0, below20 = 0;
            for (Charge c : ch) {
                kwh += c.kwh();
                if (c.socTo >= 99) toFull++;
                if (c.socTo > 80) over80++;
                if (c.socFrom < 20) below20++;
            }
            h.append("<p>").append(ch.size() == 1 ? "1 charge" : ch.size() + " charges").append(" logged since ")
                    .append(dateLong(ch.get(0).to, cal))
                    .append(", about ").append(km(kwh)).append(" kWh into the battery. ").append(toFull)
                    .append(" went to 100%, ").append(over80).append(" went above 80%, ").append(below20)
                    .append(" started below 20%.</p>");
        }
        float km = 0, kwhT = 0, kmE = 0;
        for (Trip t : done) {
            km += t.km;
            if (!Float.isNaN(t.kwh)) {
                kwhT += t.kwh;
                kmE += t.km;
            }
        }
        if (!done.isEmpty()) {
            h.append("<h2>Driving</h2><p>").append(done.size() == 1 ? "1 trip" : done.size() + " trips").append(" logged since ")
                    .append(dateLong(done.get(0).start, cal)).append(", ").append(String.format(Locale.US, "%,.0f", km)).append(' ').append(Units.word());
            if (kmE >= 1) h.append(", average ").append(one(kwhT / kmE * 100f)).append(" kWh/100").append(Units.word());
            h.append(".</p>");
        }

        h.append("<div class=\"box\"><b>What this is.</b> An owner's log made by the Nag Killer app (").append(appVersion)
                .append(") on the car's own screen. For the battery test it reads the kWh the car's battery computer says ")
                .append("are in the battery at the start and at 100%, and scales the difference up to a full battery. ")
                .append("The result rests on the battery computer's own figures; the cross-checks compare it with energy ")
                .append("measured another way (the charger's meter going in, the car's trip counter going out). It is not ")
                .append("a certificate. kWh is what went into the battery, not what a charger delivered. For a sale, back it ")
                .append("with a dealer or independent battery test.</div></body></html>");
        return h.toString();
    }

    /** The report's "Use since new" line, or null with no odometer. The average is the car's own
     *  (what the dash and the BYD app show), never the kWh counter over the km: that counter
     *  takes in more than driving and comes out 7-9% higher (issue #21). */
    static String sinceNew(float odo, float lifeKwh, float life100) {
        if (Float.isNaN(odo) || odo < 1) return null;
        boolean kwh = !Float.isNaN(lifeKwh), avg = !Float.isNaN(life100);
        if (!kwh && !avg) return null;
        StringBuilder s = new StringBuilder(String.format(Locale.US, "%,.0f %s", odo, Units.word()));
        if (avg) s.append(" at an average of ").append(one(life100)).append(" kWh/100").append(Units.word()).append(" (the car's own figure)");
        s.append('.');
        if (kwh) {
            s.append(String.format(Locale.US, " The car counts %,.0f kWh used since new", lifeKwh))
                    .append(", about ").append(Math.round(lifeKwh / PACK_KWH)).append(" full charge cycles")
                    .append(avg ? ". Divided by the distance that count comes out higher than the car's own average,"
                            + " so go by the average above." : ".");
        }
        return s.toString();
    }

    /** The one grey line on the Health page, "" with no odometer. Same rule as sinceNew. */
    static String sinceNewLine(float odo, float lifeKwh, float life100) {
        if (Float.isNaN(odo) || odo < 1 || (Float.isNaN(lifeKwh) && Float.isNaN(life100))) return "";
        StringBuilder s = new StringBuilder(Words.f("pure_since_new", String.format(Locale.US, "%,.0f", odo)));
        if (!Float.isNaN(lifeKwh)) s.append(String.format(Locale.US, "  \u00B7  %,.0f kWh", lifeKwh));
        if (!Float.isNaN(life100)) s.append("  \u00B7  ").append(one(life100)).append(' ').append(Words.t("unit_kwh_100km"));
        return s.toString();
    }

    /** The health ring as a picture for the report (three quarters of a circle, notch at 70%). */
    private static String ringSvg(float pct, String figure) {
        double r = 52, len = 2 * Math.PI * r * 0.75;
        double shown = Math.max(0, Math.min(100, pct)) / 100.0 * len;
        double ang = Math.toRadians(135 + 270 * WARRANTY_PCT / 100.0);
        return "<svg width=\"150\" height=\"140\" viewBox=\"0 0 130 124\"><g fill=\"none\" stroke-linecap=\"round\" stroke-width=\"11\" transform=\"rotate(135 65 65)\">"
                + "<circle cx=\"65\" cy=\"65\" r=\"52\" stroke=\"#e3e3e3\" stroke-dasharray=\"" + (float) len + " 999\"/>"
                + "<circle cx=\"65\" cy=\"65\" r=\"52\" stroke=\"#111\" stroke-dasharray=\"" + (float) shown + " 999\"/></g>"
                + "<line x1=\"" + (float) (65 + Math.cos(ang) * 44) + "\" y1=\"" + (float) (65 + Math.sin(ang) * 44)
                + "\" x2=\"" + (float) (65 + Math.cos(ang) * 60) + "\" y2=\"" + (float) (65 + Math.sin(ang) * 60)
                + "\" stroke=\"#e2620e\" stroke-width=\"3\"/>"
                + "<text x=\"65\" y=\"74\" text-anchor=\"middle\" font-size=\"25\" font-weight=\"600\">" + figure
                + "%</text><text x=\"65\" y=\"94\" text-anchor=\"middle\" font-size=\"11\" fill=\"#555\">of new</text></svg>";
    }

    /** "11 Dec 2026" for the battery report, which stays in English. */
    static String dateLong(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        return cal.get(Calendar.DAY_OF_MONTH) + " " + MONTHS[cal.get(Calendar.MONTH)] + " " + cal.get(Calendar.YEAR);
    }

    /** The same date on screen, in the app's language: "11 Dec 2026", "11. Dez 2026". */
    static String dateShown(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        return Words.f("date_long", cal.get(Calendar.DAY_OF_MONTH), months()[cal.get(Calendar.MONTH)], cal.get(Calendar.YEAR));
    }

    /** For getting the log off the car: a spreadsheet-friendly copy of everything stored. */
    static void exportCsv(List<Trip> done, File f, Calendar cal) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            w.write("date,start,end,km,minutes,kWh,kWh_per_100km,battery_start,battery_end,odo_start,odo_end,battery_kWh_start,battery_kWh_end\n");
            for (Trip t : done) {
                w.write(isoDay(t.start, cal) + "," + hhmm(t.start, cal) + "," + hhmm(t.end, cal) + ","
                        + csv(t.km) + "," + t.min + "," + csv(t.kwh) + "," + csv(t.efficiency()) + ","
                        + (t.socStart < 0 ? "" : t.socStart) + "," + (t.socEnd < 0 ? "" : t.socEnd) + ","
                        + csv(t.odoStart) + "," + csv(t.odoEnd) + "," + csv(t.batStart) + "," + csv(t.batEnd) + "\n");
            }
        }
        if (!tmp.renameTo(f)) throw new IOException("rename " + tmp);
    }

    private static String csv(float v) {
        return Float.isNaN(v) ? "" : String.format(Locale.US, "%.1f", v);
    }

    private static String isoDay(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        return String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH));
    }

    private static String hhmm(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        return String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }

    // ---- Week / month / year view of the trips.

    static final int WEEK = 0, MONTH = 1, YEAR = 2;

    static final class Period {
        /** km per bar (a day, or a month in the year view) and which bar is "now". */
        float[] bars;
        String[] labels;
        int now;
        float km, kwh, eff = Float.NaN;
        int trips, min;
    }

    /** WEEK = the 7 days ending today, MONTH = this calendar month by day, YEAR = the 12 months
     *  ending this month. Trips count by their start time. */
    static Period period(List<Trip> trips, long now, Calendar cal, int mode) {
        Period p = new Period();
        cal.setTimeInMillis(now);
        int y = cal.get(Calendar.YEAR), m = cal.get(Calendar.MONTH), dom = cal.get(Calendar.DAY_OF_MONTH);
        long today = dayStart(now, cal);
        if (mode == MONTH) {
            cal.setTimeInMillis(now);
            int n = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
            p.bars = new float[n];
            p.labels = new String[n];
            for (int i = 0; i < n; i++) p.labels[i] = i % 7 == 0 ? String.valueOf(i + 1) : "";
            p.now = dom - 1;
        } else if (mode == YEAR) {
            p.bars = new float[12];
            p.labels = new String[12];
            for (int i = 0; i < 12; i++) p.labels[11 - i] = months()[((m - i) % 12 + 12) % 12].substring(0, 1);
            p.now = 11;
        } else {
            p.bars = new float[7];
            p.labels = weekLabels(now, cal);
            p.now = 6;
        }
        float kmE = 0, kwhE = 0;
        for (Trip t : trips) {
            cal.setTimeInMillis(t.start);
            int ty = cal.get(Calendar.YEAR), tm = cal.get(Calendar.MONTH), td = cal.get(Calendar.DAY_OF_MONTH);
            int i;
            if (mode == MONTH) {
                i = ty == y && tm == m ? td - 1 : -1;
            } else if (mode == YEAR) {
                int ago = (y * 12 + m) - (ty * 12 + tm);
                i = ago >= 0 && ago < 12 ? 11 - ago : -1;
            } else {
                int ago = (int) Math.round((today - dayStart(t.start, cal)) / 86_400_000.0);
                i = ago >= 0 && ago < 7 ? 6 - ago : -1;
            }
            if (i < 0 || i >= p.bars.length) continue;
            p.bars[i] += t.km;
            p.km += t.km;
            p.trips++;
            p.min += Math.max(0, t.min);
            if (!Float.isNaN(t.kwh)) {
                p.kwh += t.kwh;
                kmE += t.km;
                kwhE += t.kwh;
            }
        }
        if (kmE >= 1) p.eff = kwhE / kmE * 100f;
        return p;
    }

    static long dayStart(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    // ---- Fitting big figures side by side (the three numbers on the Trips tab).

    /** Figures are never drawn smaller than this share of their full size. */
    static final float FIGURE_MIN_SCALE = 0.5f;

    /**
     * How much figures shown side by side have to shrink (1 = not at all) so that all of them
     * fit in `room` with at least `gap` between neighbours. w = how wide each is at full size;
     * floor = the width each needs whatever the size (the unit written under it).
     */
    static float figureScale(float room, float gap, float[] w, float[] floor) {
        if (figuresWidth(1f, gap, w, floor) <= room) return 1f;
        float lo = FIGURE_MIN_SCALE, hi = 1f;
        for (int i = 0; i < 20; i++) {
            float mid = (lo + hi) / 2;
            if (figuresWidth(mid, gap, w, floor) <= room) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    /** The width a row of figures takes at this scale, gaps included. */
    static float figuresWidth(float scale, float gap, float[] w, float[] floor) {
        float sum = gap * (w.length - 1);
        for (int i = 0; i < w.length; i++) sum += Math.max(w[i] * scale, floor[i]);
        return sum;
    }

    // ---- Formatting (AU): "12.4", "148", "16.1", "23 min", "1 h 05", "7:42 am", "Mon 9 Nov".

    static String km(float v) {
        if (Float.isNaN(v)) return "–";
        return v < 100 ? String.format(Locale.US, "%.1f", v) : String.format(Locale.US, "%.0f", v);
    }

    static String one(float v) {
        return Float.isNaN(v) ? "–" : String.format(Locale.US, "%.1f", v);
    }

    static String duration(int min) {
        if (min < 0) return "–";
        if (min < 60) return Words.f("duration_min", min);
        return Words.f("duration_h_min", min / 60, min % 60);
    }

    /** "9:05 am", or "9:05" in a language that leaves am/pm empty (24-hour clock). */
    static String clock(long wall, Calendar cal) {
        cal.setTimeInMillis(wall);
        int h = cal.get(Calendar.HOUR_OF_DAY), m = cal.get(Calendar.MINUTE);
        String am = Words.t("time_am"), pm = Words.t("time_pm");
        if (am.isEmpty() && pm.isEmpty()) return String.format(Locale.US, "%d:%02d", h, m);
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return String.format(Locale.US, "%d:%02d %s", h12, m, h < 12 ? am : pm);
    }

    /** English month names: the battery report and the shared result stay in English. */
    static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug",
            "Sep", "Oct", "Nov", "Dec"};

    /** Short day names on screen, Sunday first, in the app's language. */
    static String[] days() {
        String[] d = Words.t("days_short").trim().split("\\s+");
        return d.length == 7 ? d : new String[]{"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
    }

    /** Short month names on screen, January first, in the app's language. */
    static String[] months() {
        String[] m = Words.t("months_short").trim().split("\\s+");
        return m.length == 12 ? m : MONTHS;
    }

    static String day(long wall, long now, Calendar cal) {
        long d = dayStart(wall, cal), today = dayStart(now, cal);
        int ago = (int) Math.round((today - d) / 86_400_000.0);
        if (ago == 0) return Words.t("day_today");
        if (ago == 1) return Words.t("day_yesterday");
        cal.setTimeInMillis(wall);
        return Words.f("day_date", days()[cal.get(Calendar.DAY_OF_WEEK) - 1], cal.get(Calendar.DAY_OF_MONTH),
                months()[cal.get(Calendar.MONTH)]);
    }

    /** One-letter day labels for the week chart, oldest first (index 6 = today). */
    static String[] weekLabels(long now, Calendar cal) {
        String[] out = new String[7], days = days();
        for (int i = 0; i < 7; i++) {
            cal.setTimeInMillis(dayStart(now, cal) - (6 - i) * 86_400_000L + 12 * 3_600_000L);
            out[i] = days[cal.get(Calendar.DAY_OF_WEEK) - 1].substring(0, 1);
        }
        return out;
    }

    /** Real-world remaining range (km) from BMS remaining kWh / recent driving efficiency (last ~500 km),
     *  falling back to the car's lifetime counter if < 10 km of logged trips exist. Returns -1 if unknown. */
    static int realRangeKm(List<Trip> trips, Reading live) {
        if (live == null) return -1;
        float remKwh = Float.NaN;
        float fullKwh = Float.NaN;
        if (!Float.isNaN(live.bat) && live.bat > 0f) {
            remKwh = live.bat;
            if (live.soc >= 5) fullKwh = live.bat * 100f / live.soc;
        }
        if (Float.isNaN(fullKwh) && trips != null) {
            for (int i = trips.size() - 1; i >= 0; i--) {
                Trip t = trips.get(i);
                if (t != null && !Float.isNaN(t.batEnd) && t.batEnd > 0f && t.socEnd >= 10) {
                    fullKwh = t.batEnd * 100f / t.socEnd;
                    break;
                }
            }
        }
        if (Float.isNaN(remKwh) && !Float.isNaN(fullKwh) && live.soc >= 0) {
            remKwh = fullKwh * live.soc / 100f;
        }
        if (Float.isNaN(remKwh) || remKwh <= 0f) return -1;

        float recKm = 0f, recKwh = 0f;
        if (trips != null) {
            for (int i = trips.size() - 1; i >= 0; i--) {
                Trip t = trips.get(i);
                if (t == null || t.km < 1f || Float.isNaN(t.kwh) || t.kwh <= 0f) continue;
                float eff = t.kwh / t.km * 100f;
                if (eff < 5f || eff > 60f) continue;
                recKm += t.km;
                recKwh += t.kwh;
                if (recKm >= 500f) break;
            }
        }
        float eff = Float.NaN;
        if (recKm >= 10f && recKwh > 0f) {
            eff = recKwh / recKm * 100f;
        } else if (!Float.isNaN(live.life100)) {
            eff = live.life100;
        } else if (!Float.isNaN(live.life) && !Float.isNaN(live.odo) && live.odo >= 100f && live.life > 0f) {
            float lifeEff = live.life / live.odo * 100f;
            if (lifeEff >= 8f && lifeEff <= 45f) eff = lifeEff;
        }
        if (Float.isNaN(eff) || eff <= 0f) return -1;
        return Math.round(remKwh / eff * 100f);
    }

    /** Format BYD dash range with real-world range beside it: e.g. "415 km (~344 km)". */
    static String rangeText(int carKm, int realKm) {
        if (carKm >= 0 && realKm >= 0) return Words.f("pure_range_both", carKm, realKm);
        if (carKm >= 0) return Words.f("pure_range_car", carKm);
        if (realKm >= 0) return Words.f("pure_range_real", realKm);
        return "";
    }
}
