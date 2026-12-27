package au.jaso.naglab;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java annual distance budget calculator (e.g. novated lease / FBT year ending 31 March,
 * or any custom annual reset date). Works in the car's own distance unit ({@link Units#word()}).
 */
final class KmBudget {
    static final int STATUS_OK = 0;
    static final int STATUS_TIGHT = 1;
    static final int STATUS_OVER = 2;

    static final int DEFAULT_ANNUAL = 15_000;
    static final int DEFAULT_RESET_MONTH = 3; // March (1..12)
    static final int DEFAULT_RESET_DAY = 31;

    private static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    static final class Result {
        final double annualDist;
        final int resetMonth;
        final int resetDay;
        final double usedDist;
        final double remainingDist;
        final int daysElapsed;
        final int daysRemaining;
        final double monthsRemaining;
        final double perMonthLeft;
        final double perWeekLeft;
        final double perDayLeft;
        final double actualPerMonth;
        final double projectedTotal;
        final int status;

        Result(double annualDist, int resetMonth, int resetDay,
               double usedDist, double remainingDist,
               int daysElapsed, int daysRemaining, double monthsRemaining,
               double perMonthLeft, double perWeekLeft, double perDayLeft,
               double actualPerMonth, double projectedTotal, int status) {
            this.annualDist = annualDist;
            this.resetMonth = resetMonth;
            this.resetDay = resetDay;
            this.usedDist = usedDist;
            this.remainingDist = remainingDist;
            this.daysElapsed = daysElapsed;
            this.daysRemaining = daysRemaining;
            this.monthsRemaining = monthsRemaining;
            this.perMonthLeft = perMonthLeft;
            this.perWeekLeft = perWeekLeft;
            this.perDayLeft = perDayLeft;
            this.actualPerMonth = actualPerMonth;
            this.projectedTotal = projectedTotal;
            this.status = status;
        }

        String resetLabel() {
            String m = (resetMonth >= 1 && resetMonth <= 12) ? MONTHS[resetMonth - 1] : "Mar";
            return resetDay + " " + m;
        }

        String statusLabel() {
            return status == STATUS_OVER ? "Over pace" : status == STATUS_TIGHT ? "Tight" : "On track";
        }

        String headline() {
            return String.format(Locale.US, "~%,d %s/mo", Math.round(perMonthLeft), Units.word());
        }

        String subline() {
            return String.format(Locale.US, "%,d %s/wk · %dd left",
                    Math.round(perWeekLeft), Units.word(), daysRemaining);
        }

        String detailLine() {
            String u = Units.word();
            String rem = remainingDist >= 0
                    ? String.format(Locale.US, "%,d %s left", Math.round(remainingDist), u)
                    : String.format(Locale.US, "%,d %s over", Math.round(Math.abs(remainingDist)), u);
            return String.format(Locale.US, "Used %,d / %,d %s · %s · Pace %,d/mo",
                    Math.round(usedDist), Math.round(annualDist), u, rem, Math.round(actualPerMonth));
        }
    }

    private KmBudget() {
    }

    private static Calendar startOfDay(int year, int month1Based, int day) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, Math.max(0, Math.min(11, month1Based - 1)));
        int maxD = c.getActualMaximum(Calendar.DAY_OF_MONTH);
        c.set(Calendar.DAY_OF_MONTH, Math.max(1, Math.min(maxD, day)));
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    private static int daysBetweenInclusive(Calendar a, Calendar b) {
        long diffMs = b.getTimeInMillis() - a.getTimeInMillis();
        return Math.max(1, (int) Math.round(diffMs / 86_400_000.0) + 1);
    }

    /**
     * Compute annual distance budget for the active period ending on the next (resetMonth/resetDay).
     *
     * @param todayCal       current local date/time
     * @param annualDist     annual allowance in the car's unit (km or mi)
     * @param resetMonth     1..12 (e.g. 3 for March)
     * @param resetDay       1..31 (e.g. 31)
     * @param manualStartOdo optional starting odometer (<= 0 means auto from logged trips)
     * @param currentOdo     live car odometer (NaN or <= 0 if unavailable)
     * @param doneTrips      completed trips
     * @param curTrip        active in-progress trip (nullable)
     */
    static Result compute(Calendar todayCal, double annualDist, int resetMonth, int resetDay,
                          double manualStartOdo, double currentOdo,
                          List<Trips.Trip> doneTrips, Trips.Trip curTrip) {
        double budget = Math.max(100.0, annualDist);
        int rm = Math.max(1, Math.min(12, resetMonth));
        int rd = Math.max(1, Math.min(31, resetDay));

        Calendar today = startOfDay(todayCal.get(Calendar.YEAR), todayCal.get(Calendar.MONTH) + 1,
                todayCal.get(Calendar.DAY_OF_MONTH));
        Calendar thisYearReset = startOfDay(today.get(Calendar.YEAR), rm, rd);

        Calendar periodEnd;
        Calendar prevReset;
        if (!today.after(thisYearReset)) {
            periodEnd = thisYearReset;
            prevReset = startOfDay(today.get(Calendar.YEAR) - 1, rm, rd);
        } else {
            periodEnd = startOfDay(today.get(Calendar.YEAR) + 1, rm, rd);
            prevReset = thisYearReset;
        }
        Calendar periodStart = (Calendar) prevReset.clone();
        periodStart.add(Calendar.DAY_OF_MONTH, 1);

        int totalDays = daysBetweenInclusive(periodStart, periodEnd);
        int daysElapsed = daysBetweenInclusive(periodStart, today);
        int daysRemaining = daysBetweenInclusive(today, periodEnd);
        double monthsRemaining = daysRemaining / 30.4375;
        double monthsElapsed = daysElapsed / 30.4375;

        double usedDist;
        if (manualStartOdo > 0 && !Double.isNaN(currentOdo) && currentOdo >= manualStartOdo) {
            usedDist = currentOdo - manualStartOdo;
        } else {
            long startMs = periodStart.getTimeInMillis();
            double sum = 0.0;
            if (doneTrips != null) {
                for (Trips.Trip t : doneTrips) {
                    if (t != null && t.start >= startMs && t.km > 0) {
                        sum += t.km;
                    }
                }
            }
            if (curTrip != null && curTrip.start >= startMs && curTrip.km > 0) {
                sum += curTrip.km;
            }
            usedDist = sum;
        }

        double remainingDist = budget - usedDist;
        double availDist = Math.max(0.0, remainingDist);
        double perMonthLeft = availDist / monthsRemaining;
        double perWeekLeft = availDist / (daysRemaining / 7.0);
        double perDayLeft = availDist / daysRemaining;
        double actualPerMonth = usedDist / monthsElapsed;
        double projectedTotal = (usedDist / daysElapsed) * totalDays;

        int status;
        if (remainingDist < 0 || projectedTotal > budget * 1.05) status = STATUS_OVER;
        else if (projectedTotal > budget * 0.95) status = STATUS_TIGHT;
        else status = STATUS_OK;

        return new Result(budget, rm, rd, usedDist, remainingDist,
                daysElapsed, daysRemaining, monthsRemaining,
                perMonthLeft, perWeekLeft, perDayLeft,
                actualPerMonth, projectedTotal, status);
    }
}
