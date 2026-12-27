package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** #94: free (solar) charges, and the Charging card by week, month and year. */
public class ChargeSumsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.01f;
    }

    /** A charge that ended at this time, measured kWh from the car. */
    static Trips.Charge charge(long to, float kwh) {
        Trips.Charge c = new Trips.Charge();
        c.from = to - 8 * 3_600_000L;
        c.to = to;
        c.socFrom = 40;
        c.socTo = 60;
        c.batFrom = 30f;
        c.batTo = 30f + kwh;
        return c;
    }

    public static void main(String[] args) {
        Trips.setCar(CarModel.SEALION_7);
        costs();
        periods();
        ask();
        System.out.println(fails == 0 ? "ChargeSumsTest: all passed" : "ChargeSumsTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }

    static void costs() {
        Trips.Charge c = charge(TripsTest.at(2026, 12, 20, 8, 0), 20f);
        float loss = 1.08f;
        check(near(ChargeSums.cost(c, ChargeSums.AC, Float.NaN, 30, 65, loss), 20f * 1.08f * 0.30f),
                "AC, nothing typed: kWh x losses x the AC price");
        check(near(ChargeSums.cost(c, ChargeSums.DC, Float.NaN, 30, 65, loss), 20f * 0.65f),
                "DC, nothing typed: kWh x the DC price, no AC losses");
        check(ChargeSums.cost(c, ChargeSums.FREE, Float.NaN, 30, 65, loss) == 0f,
                "Free, nothing typed: costs nothing (it used to fall back to the AC price)");
        check(ChargeSums.cost(c, ChargeSums.FREE, Float.NaN, 0, 0, loss) == 0f,
                "Free with no prices set still costs nothing (a known 0, not unknown)");
        check(near(ChargeSums.cost(c, ChargeSums.FREE, 2.5f, 30, 65, loss), 2.5f),
                "Free with an amount typed (part from the grid): the amount counts");
        check(Float.isNaN(ChargeSums.cost(c, ChargeSums.AC, Float.NaN, 0, 65, loss)),
                "AC with no AC price: unknown, as before");
        check(near(ChargeSums.saved(c, Float.NaN, 30, loss), 6.48f), "Free saved = what it would have cost at the AC price");
        check(near(ChargeSums.saved(c, 2.5f, 30, loss), 3.98f), "part-paid free: saved less what was paid");
        check(ChargeSums.saved(c, 50f, 30, loss) == 0f, "saved never goes below nothing");
        check(Float.isNaN(ChargeSums.saved(c, Float.NaN, 0, loss)), "no AC price: saved can't be said");
    }

    static void periods() {
        Calendar cal = Calendar.getInstance();
        long now = TripsTest.at(2026, 12, 26, 18, 0);   // a Saturday
        List<Trips.Charge> l = new ArrayList<>();
        l.add(charge(TripsTest.at(2026, 11, 10, 7, 0), 30f));   // last month: AC
        l.add(charge(TripsTest.at(2026, 12, 3, 7, 0), 20f));    // this month, three weeks back: AC
        l.add(charge(TripsTest.at(2026, 12, 24, 11, 30), 50f)); // Wednesday: DC
        l.add(charge(TripsTest.at(2026, 12, 25, 16, 0), 25f));  // Thursday: free (solar)
        l.add(charge(TripsTest.at(2026, 12, 26, 8, 20), 4f));   // today: AC, nothing typed
        int[] kinds = {ChargeSums.AC, ChargeSums.AC, ChargeSums.DC, ChargeSums.FREE, ChargeSums.AC};
        float[] paid = {Float.NaN, Float.NaN, 32.50f, Float.NaN, Float.NaN};

        ChargeSums.Period w = ChargeSums.period(l, kinds, paid, now, cal, Trips.WEEK, 30, 65, 1.0f);
        check(w.paid.length == 7 && w.now == 6, "week: seven days, today on the right");
        check(w.n == 3 && near(w.kwh, 79f), "week: the last three charges, 79 kWh (got " + w.n + ", " + w.kwh + ")");
        check(near(w.paid[6], 4f) && near(w.paid[4], 50f) && near(w.free[5], 25f) && w.paid[5] == 0f,
                "week: paid and free kWh on their own days, free kept apart for the stripes");
        check(near(w.cost, 4f * 0.30f + 32.50f), "week: cost = today's AC + the DC typed + nothing for free (got " + w.cost + ")");
        check(near(w.kindKwh[ChargeSums.FREE], 25f) && near(w.kindCost[ChargeSums.FREE], 0f), "week: free has its kWh and costs 0");
        check(near(w.kindCost[ChargeSums.DC], 32.50f), "week: DC costs what was typed");
        check(near(w.saved, 25f * 0.30f), "week: saved = the free kWh at the AC price");
        check(near(w.avgCents(), (1.2f + 32.5f) / 79f * 100f), "week: average per kWh counts the free kWh at 0 (got " + w.avgCents() + ")");
        check(w.mixed(), "week: DC and free in it, so the split shows");

        ChargeSums.Period m = ChargeSums.period(l, kinds, paid, now, cal, Trips.MONTH, 30, 65, 1.0f);
        check(m.paid.length == 31 && m.now == 25, "month: December by day, the 26th is now");
        check(m.n == 4 && near(m.kwh, 99f) && near(m.paid[2], 20f), "month: the 3rd counts, November doesn't");

        ChargeSums.Period y = ChargeSums.period(l, kinds, paid, now, cal, Trips.YEAR, 30, 65, 1.0f);
        check(y.paid.length == 12 && y.now == 11 && y.n == 5, "year: twelve months, all five charges");
        check(near(y.paid[10], 30f) && near(y.paid[11], 74f) && near(y.free[11], 25f), "year: November and December bars");

        int[] allAc = {0, 0, 0, 0, 0};
        float[] none = {Float.NaN, Float.NaN, Float.NaN, Float.NaN, Float.NaN};
        ChargeSums.Period n = ChargeSums.period(l, allAc, none, now, cal, Trips.WEEK, 0, 0, 1.0f);
        check(!n.anyCost && Float.isNaN(n.avgCents()) && Float.isNaN(n.saved), "no prices: no cost, no average, nothing saved shown");
        check(!n.mixed(), "all AC: no split to show");
    }

    static void ask() {
        long t = TripsTest.at(2026, 12, 26, 8, 0);
        List<Trips.Charge> l = new ArrayList<>();
        l.add(charge(t - 86_400_000L, 10f));
        l.add(charge(t, 10f));
        check(ChargeSums.askFor(l, new boolean[]{false, false}) == 1, "the newest charge nobody has said anything about gets the buttons");
        check(ChargeSums.askFor(l, new boolean[]{false, true}) == -1, "once it's sorted, no buttons (older ones aren't asked about)");
        check(ChargeSums.askFor(new ArrayList<Trips.Charge>(), new boolean[0]) == -1, "no charges: nothing asked");
    }
}
