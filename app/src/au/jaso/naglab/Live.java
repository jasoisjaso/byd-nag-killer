package au.jaso.naglab;

/**
 * The Live page's numbers (#53). Pure, no Android: what counts as a real reading and how it's
 * written. Nothing here goes on screen unless the car gave a sane value.
 */
final class Live {
    private Live() {
    }

    /** Power, raw from getEnginePower. Unproven: the owner's drive read 0, -13, -36, -22, -33,
     *  so it may be kW with drive as negative, or something else. Shown only as a test figure,
     *  as the car gives it, until it's been lined up with the dash. */
    static boolean powerOk(float raw) {
        return !Float.isNaN(raw) && raw > -500 && raw < 800;
    }

    /** Power with drive positive and regen negative. The owner's drive read mostly negative
     *  while moving (cruising takes power), so the car's sign is taken as drive = negative.
     *  A guess until a tester lines it up with the dash: the raw figure stays on the page. */
    static float drive(float raw) {
        return powerOk(raw) ? -raw : Float.NaN;
    }

    /** Motor speed: 8191 (all ones) = none, seen on the owner's RWD. */
    static boolean rpmOk(float raw) {
        return !Float.isNaN(raw) && raw >= 0 && raw < 8000;
    }

    /** kWh/100km: 102.3 / 0 = no data, as the lifetime figure. */
    static boolean consumptionOk(float v) {
        return !Float.isNaN(v) && v >= 5 && v <= 60;
    }

    /** Tyres: the car gives tenths of whatever unit its own tyre page uses (bar, psi or kPa):
     *  442 = 44.2 psi on the owner's car. 0 and all-ones = nothing. */
    static float tyre(float raw) {
        if (Float.isNaN(raw) || raw <= 0 || raw >= 10000) return Float.NaN;
        return raw / 10f;
    }

    static String tyreText(float raw) {
        float v = tyre(raw);
        if (Float.isNaN(v)) return "–";
        return v >= 100 ? String.valueOf(Math.round(v)) : String.format(java.util.Locale.US, "%.1f", v);
    }

    static boolean tyreTempOk(float c) {
        return !Float.isNaN(c) && c > -40 && c < 120;
    }

    /** Range the charge is adding per hour at this power and this driving: kW over kWh/100km.
     *  -1 when either isn't known. (Power at the car, so a little over what reaches the battery.) */
    static int kmPerHour(float kw, float per100) {
        if (Float.isNaN(kw) || kw <= 0 || kw > 400 || !consumptionOk(per100)) return -1;
        return Math.round(kw / per100 * 100f);
    }

    /** Charging view or driving view: a charging plug in (AC, DC or both). V2L is not charging. */
    static boolean charging(int plug) {
        return plug >= 1 && plug <= 3;
    }
}
