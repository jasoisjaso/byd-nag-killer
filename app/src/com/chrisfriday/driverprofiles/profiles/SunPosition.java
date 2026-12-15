package com.chrisfriday.driverprofiles.profiles;

/**
 * How high the sun is, in degrees above the horizon (negative below it), from the clock and a place. Accurate to about a degree, which is far
 * more than automatic HUD brightness needs. No library, no network. When the car gives no position, {@link #approximate} guesses one
 * from the device time zone: the longitude from the zone's offset, and the hemisphere from its name.
 */
public final class SunPosition {
    private SunPosition() {}

    /** The sun's elevation in degrees at a moment (UTC milliseconds) and place (latitude north positive, longitude east positive). */
    public static double elevation(long utcMillis, double latDeg, double lonDeg) {
        double days = utcMillis / 86400000.0 + 2440587.5 - 2451545.0;          // days since J2000
        double g = Math.toRadians((357.529 + 0.98560028 * days) % 360);        // mean anomaly
        double q = (280.459 + 0.98564736 * days) % 360;                        // mean longitude
        double lambda = Math.toRadians(q + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g));
        double eps = Math.toRadians(23.439 - 0.00000036 * days);
        double declination = Math.asin(Math.sin(eps) * Math.sin(lambda));
        double rightAscension = Math.atan2(Math.cos(eps) * Math.sin(lambda), Math.cos(lambda));
        double gmstHours = (18.697374558 + 24.06570982441908 * days) % 24;
        double hourAngle = Math.toRadians(gmstHours * 15 + lonDeg) - rightAscension;
        double lat = Math.toRadians(latDeg);
        double sinElevation = Math.sin(lat) * Math.sin(declination) + Math.cos(lat) * Math.cos(declination) * Math.cos(hourAngle);
        return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, sinElevation))));
    }

    /** A place guessed from the time zone, as {latitude, longitude}: used only when the car and the phone give no position. */
    public static double[] approximate(String zoneId, int utcOffsetMinutes) {
        double lon = utcOffsetMinutes / 60.0 * 15.0;
        return new double[]{isSouthern(zoneId) ? -33.0 : 45.0, lon};
    }

    private static boolean isSouthern(String id) {
        if (id == null) return false;
        for (String p : new String[]{"Australia/", "Antarctica/", "Pacific/Auckland", "Pacific/Fiji", "America/Sao_Paulo", "America/Argentina/",
                "America/Santiago", "America/Lima", "America/Montevideo", "Africa/Johannesburg", "Africa/Maputo", "Indian/Reunion", "Indian/Mauritius"}) {
            if (id.startsWith(p)) return true;
        }
        return false;
    }
}
