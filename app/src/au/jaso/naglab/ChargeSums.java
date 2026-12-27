package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * #94 (pama84): the Charging card by week, month or year, and what kind each charge was.
 *
 * A charge is AC, DC or Free (own solar, a charger nobody paid for). The owner picks it; the app
 * can't tell where the power came from, so a charge nobody picked is AC or DC by what the car
 * showed and costs the owner's price. Free still counts its kWh everywhere, it just costs
 * nothing; a typed amount beats any sum, so a part-solar day that was partly grid costs what
 * was typed. Pure Java: the screen hands in each charge's kind and typed amount.
 */
final class ChargeSums {
    static final int AC = 0, DC = 1, FREE = 2;

    private ChargeSums() {
    }

    /** What one charge cost: the typed amount if there is one, nothing when Free, else the price
     *  for its kind (NaN when that price isn't set). */
    static float cost(Trips.Charge c, int kind, float paid, int acCents, int dcCents, float acLoss) {
        if (!Float.isNaN(paid)) return paid;
        if (kind == FREE) return 0f;
        return Trips.chargeCost(c, kind == DC, acCents, dcCents, acLoss);
    }

    /** What a free charge would have cost at the AC price (NaN with no AC price). A part-paid
     *  one: that less what was paid, never below nothing. */
    static float saved(Trips.Charge c, float paid, int acCents, float acLoss) {
        if (acCents <= 0) return Float.NaN;
        float full = c.kwh() * acLoss * acCents / 100f;
        return Math.max(0f, full - (Float.isNaN(paid) ? 0f : paid));
    }

    static final class Period {
        /** kWh per bar: paid (AC and DC) and free, stacked. One bar per day (week, month) or per
         *  month (year), in Trips.period's shape so the two tabs read alike. */
        float[] paid, free;
        String[] labels;
        int now;
        /** Everything charged in the period, and how many charges. */
        float kwh;
        int n;
        /** The sum of the charges whose cost is known (paid, free or priced), and their kWh. */
        float cost, costedKwh;
        boolean anyCost;
        /** By kind: kWh, cost (NaN = none of that kind had a known cost). */
        final float[] kindKwh = new float[3], kindCost = {Float.NaN, Float.NaN, Float.NaN};
        /** What the free charges would have cost at the AC price; NaN when it can't be said. */
        float saved = Float.NaN;

        /** Average price per kWh over the charges with a cost, in cents; NaN under 1 kWh. */
        float avgCents() {
            return anyCost && costedKwh >= 1f ? cost / costedKwh * 100f : Float.NaN;
        }

        /** Something other than plain AC in the period: the split is worth showing. */
        boolean mixed() {
            return kindKwh[DC] > 0 || kindKwh[FREE] > 0;
        }
    }

    /** kinds[i], paid[i] belong to charges[i] (paid NaN = nothing typed). A charge counts in
     *  the period of when it ended (the start of the drive after it), as on the Charging list. */
    static Period period(List<Trips.Charge> charges, int[] kinds, float[] paid, long now, Calendar cal, int mode,
                         int acCents, int dcCents, float acLoss) {
        Trips.Period shape = Trips.period(new ArrayList<Trips.Trip>(), now, cal, mode);
        Period p = new Period();
        p.labels = shape.labels;
        p.now = shape.now;
        p.paid = new float[shape.bars.length];
        p.free = new float[shape.bars.length];
        for (int i = 0; i < charges.size(); i++) {
            Trips.Charge c = charges.get(i);
            int at = slot(c.to, now, cal, mode);
            if (at < 0 || at >= p.paid.length) continue;
            int kind = kinds[i];
            float kwh = c.kwh();
            if (kind == FREE) p.free[at] += kwh;
            else p.paid[at] += kwh;
            p.kwh += kwh;
            p.n++;
            p.kindKwh[kind] += kwh;
            float cs = cost(c, kind, paid[i], acCents, dcCents, acLoss);
            if (!Float.isNaN(cs)) {
                p.cost += cs;
                p.costedKwh += kwh;
                p.anyCost = true;
                p.kindCost[kind] = (Float.isNaN(p.kindCost[kind]) ? 0f : p.kindCost[kind]) + cs;
            }
            if (kind == FREE) {
                float s = saved(c, paid[i], acCents, acLoss);
                if (!Float.isNaN(s)) p.saved = (Float.isNaN(p.saved) ? 0f : p.saved) + s;
            }
        }
        return p;
    }

    /** Which bar a time falls in, -1 = outside the period. Same days and months as Trips.period. */
    static int slot(long wall, long now, Calendar cal, int mode) {
        cal.setTimeInMillis(now);
        int y = cal.get(Calendar.YEAR), m = cal.get(Calendar.MONTH);
        long today = Trips.dayStart(now, cal);
        cal.setTimeInMillis(wall);
        int ty = cal.get(Calendar.YEAR), tm = cal.get(Calendar.MONTH), td = cal.get(Calendar.DAY_OF_MONTH);
        if (mode == Trips.MONTH) return ty == y && tm == m ? td - 1 : -1;
        if (mode == Trips.YEAR) {
            int ago = (y * 12 + m) - (ty * 12 + tm);
            return ago >= 0 && ago < 12 ? 11 - ago : -1;
        }
        int ago = (int) Math.round((today - Trips.dayStart(wall, cal)) / 86_400_000.0);
        return ago >= 0 && ago < 7 ? 6 - ago : -1;
    }

    /** The charge that gets the one-tap buttons: the newest, if nobody has said what it was. */
    static int askFor(List<Trips.Charge> charges, boolean[] sorted) {
        int last = charges.size() - 1;
        return last >= 0 && !sorted[last] ? last : -1;
    }
}
