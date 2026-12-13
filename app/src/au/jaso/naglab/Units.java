package au.jaso.naglab;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * km or miles, the owner's pick in About (issue #36). The car hands over every distance (range,
 * trip, odometer) in the unit its own screen is set to, so a UK car set to miles already gives
 * miles: the pick only changes the word. A figure that leaves the car or meets something fixed in
 * km goes through {@link #toKm}: the battery share, the bands other cars are grouped in, and the
 * petrol sum (the owner types litres per 100 km).
 *
 * Plain Java like Words, so the Mac tests run it. Set from the pref at the start of the screen and
 * the service ({@link Lang#apply}).
 */
final class Units {
    private Units() {}

    /** Pref: true = the car shows miles. */
    static final String KEY = "distance_miles";

    static final float KM_PER_MILE = 1.609344f;

    /** Lines whose km is not a car distance and stays km with miles on. */
    static final Set<String> KEEP_KM = new HashSet<>(Arrays.asList(
            "batt_price_l100",     // petrol use is typed as litres per 100 km
            "units_miles_sub"));   // the switch itself says what changes

    private static final Pattern KM = Pattern.compile("(?<![A-Za-z])km(?![A-Za-z])");

    private static volatile boolean miles;

    static void use(boolean m) {
        miles = m;
    }

    static boolean miles() {
        return miles;
    }

    /** The short word after a distance: km or mi. */
    static String word() {
        return miles ? "mi" : "km";
    }

    /** A distance from the car, in km. */
    static float toKm(float d) {
        return miles ? d * KM_PER_MILE : d;
    }

    /** A distance in km, in the car's unit. */
    static float fromKm(float km) {
        return miles ? km / KM_PER_MILE : km;
    }

    /** kWh per 100 of the car's unit, per 100 km. */
    static float per100Km(float per100) {
        return miles ? per100 / KM_PER_MILE : per100;
    }

    /** A line of the app's words as it is said: km turned into mi with miles on. */
    static String say(String name, String text) {
        if (!miles || text == null || KEEP_KM.contains(name)) return text;
        return KM.matcher(text).replaceAll("mi");
    }
}
