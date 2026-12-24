package au.jaso.naglab;

/**
 * #90 (BeanDoge, AU Sealion 7, 23 Dec): when the battery runs low BYD puts its "plug car in on
 * time" warning over the right of the dash, which is where Live on the dash shows the range. So
 * under LOW % the range and this drive swap columns (range on the left), and they swap back only
 * above BACK %: a battery sitting round one figure, or a car on the charger, doesn't make the
 * columns jump to and fro. Experimental in 0.10.23: not yet seen on a car under 15%. Not on a
 * plug-in hybrid (Shark 6), where a low battery is everyday: its range stays on the right.
 *
 * Pure (no Android), unit-tested (RangeSideTest).
 */
final class RangeSide {
    static final int LOW = 15, BACK = 20;

    private RangeSide() {
    }

    /** Range on the left from now? wasLeft = where it is now, soc = battery % (-1 = not read).
     *  hybrid = a plug-in hybrid (CarModel.hybrid, the Shark 6): never. Its engine holds or
     *  charges the battery on the move, so a low % is everyday there; the warning this gets out
     *  of the way of was reported on a Sealion 7 only. */
    static boolean left(boolean wasLeft, int soc, boolean hybrid) {
        if (hybrid) return false;
        if (soc < 0) return wasLeft;
        if (soc < LOW) return true;
        if (soc > BACK) return false;
        return wasLeft;
    }
}
