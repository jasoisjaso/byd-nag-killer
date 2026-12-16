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

    /** Power with drive positive and regen negative, which is how the car gives it: on the
     *  owner's lap (16 Dec, 23:04) it read +82 to +138 while speeding up and -11 to -32 while
     *  slowing down. */
    static float drive(float raw) {
        return powerOk(raw) ? raw : Float.NaN;
    }

    /** Drive mode as getOperationMode reads it: 0 Normal, 1 Eco, 2 Sport, 3 Snow. Null = unknown. */
    static String modeKey(int m) {
        switch (m) {
            case 0: return "pure_drive_normal";
            case 1: return "pure_drive_eco";
            case 2: return "pure_drive_sport";
            case 3: return "live_drive_snow";
            default: return null;
        }
    }

    /** Regen level as getEnergyFeedback reads it: 2 Standard, 3 High. Null = unknown. */
    static String regenKey(int r) {
        return r == 2 ? "pure_regen_standard" : r == 3 ? "pure_regen_high" : null;
    }

    /**
     * Energy in and out of the motors, added up from the power reading twice a second while the
     * Live page is open. A gap over 5 s (page closed) is skipped, not guessed; after 30 min
     * without a reading it starts again, as a new drive.
     */
    static final class Energy {
        static final long GAP_MS = 5_000, NEW_DRIVE_MS = 30 * 60_000L;
        double outKwh, inKwh;
        float peakOut, peakIn;
        long last = -1;

        synchronized void add(float kw, long now) {
            if (Float.isNaN(kw)) return;
            if (last >= 0 && now - last > NEW_DRIVE_MS) reset();
            if (last >= 0 && now > last && now - last <= GAP_MS) {
                double e = kw * (now - last) / 3_600_000.0;
                if (e > 0) outKwh += e;
                else inKwh -= e;
            }
            last = now;
            if (kw > peakOut) peakOut = kw;
            if (-kw > peakIn) peakIn = -kw;
        }

        synchronized void reset() {
            outKwh = inKwh = 0;
            peakOut = peakIn = 0;
            last = -1;
        }

        /** How much of what went out came back through regen, in %. -1 until there's enough. */
        synchronized int backPct() {
            if (outKwh < 0.02) return -1;
            return (int) Math.round(inKwh / outKwh * 100);
        }
    }

    /** The one running count: kept while the app runs, so closing and reopening the page
     *  in the same drive carries on. */
    static final Energy drive = new Energy();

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
