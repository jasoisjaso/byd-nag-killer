package au.jaso.naglab;

import java.util.Calendar;
import java.util.Collections;

/** Pure-Java unit tests for KmBudget (annual / lease distance budget calculator). */
public class KmBudgetTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        Units.use(false);

        // 1. Dec 27, 2026 with 31 March reset -> 95 days remaining (~3.12 months)
        Calendar dec27 = Calendar.getInstance();
        dec27.set(2026, Calendar.DECEMBER, 27, 12, 0, 0);
        KmBudget.Result r = KmBudget.compute(dec27, 15_000, 3, 31, 10_000, 21_000, Collections.emptyList(), null);
        check(Math.abs(r.usedDist - 11_000) < 0.1, "usedDist=11000 (got " + r.usedDist + ")");
        check(Math.abs(r.remainingDist - 4_000) < 0.1, "remainingDist=4000");
        check(r.daysRemaining == 95, "95 days from Dec 27 to Mar 31 inclusive (got " + r.daysRemaining + ")");
        check(r.perMonthLeft > 1200 && r.perMonthLeft < 1350, "perMonthLeft ~1281 (got " + r.perMonthLeft + ")");
        check(r.status == KmBudget.STATUS_TIGHT, "98.8% projected -> Tight (got " + r.statusLabel() + ")");
        check("31 Mar".equals(r.resetLabel()), "resetLabel 31 Mar");
        check(r.headline().endsWith("km/mo"), "headline uses km");

        // 2. Comfortably on track: 9,500 used by Dec 27 -> projected ~12,800 -> OK
        KmBudget.Result ok = KmBudget.compute(dec27, 15_000, 3, 31, 10_000, 19_500, Collections.emptyList(), null);
        check(ok.status == KmBudget.STATUS_OK, "on track (got " + ok.statusLabel() + ")");

        // 3. Over pace: 14,500 used by Dec 27 on 15,000 budget -> OVER
        KmBudget.Result over = KmBudget.compute(dec27, 15_000, 3, 31, 10_000, 24_500, Collections.emptyList(), null);
        check(over.status == KmBudget.STATUS_OVER, "over pace detected");
        check(over.perMonthLeft < 200, "small monthly allowance left");

        // 4. Date before reset (Feb 15, 2027) -> period ends Mar 31, 2027 (45 days left)
        Calendar feb15 = Calendar.getInstance();
        feb15.set(2027, Calendar.FEBRUARY, 15, 12, 0, 0);
        KmBudget.Result r2 = KmBudget.compute(feb15, 15_000, 3, 31, 10_000, 23_000, Collections.emptyList(), null);
        check(r2.daysRemaining == 45, "45 days from Feb 15 to Mar 31 (got " + r2.daysRemaining + ")");

        // 5. Leap-day safety: reset Feb 29 in non-leap year 2027 clamps cleanly to Feb 28
        KmBudget.Result rLeap = KmBudget.compute(dec27, 12_000, 2, 29, 0, Double.NaN, Collections.emptyList(), null);
        check(rLeap.daysRemaining > 60 && rLeap.daysRemaining < 70, "clamped leap date works");

        // 6. Miles mode respects Units.word()
        Units.use(true);
        try {
            check(r.headline().endsWith("mi/mo"), "headline uses mi in miles mode");
            check(r.subline().contains("mi/wk"), "subline uses mi in miles mode");
            check(r.detailLine().contains(" mi "), "detailLine uses mi in miles mode");
        } finally {
            Units.use(false);
        }

        System.out.println("KmBudgetTest: ok");
    }
}
