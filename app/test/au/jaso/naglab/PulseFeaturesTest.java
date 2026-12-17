package au.jaso.naglab;

public final class PulseFeaturesTest {
    private static int fails;

    public static void main(String[] a) {
        eq(PulseFeatures.validRegen(PulseFeatures.REGEN_OFF), true);
        eq(PulseFeatures.validRegen(PulseFeatures.REGEN_STANDARD), true);
        eq(PulseFeatures.validRegen(PulseFeatures.REGEN_HIGH), true);
        eq(PulseFeatures.validRegen(-1), false);
        eq(PulseFeatures.validRegen(3), false);

        eq(PulseFeatures.regenLabel(1), "Standard");
        eq(PulseFeatures.regenLabel(2), "High");
        eq(PulseFeatures.regenLabel(0), "—");

        eq(PulseFeatures.driveModeLabel(0), "Normal");
        eq(PulseFeatures.driveModeLabel(1), "Eco");
        eq(PulseFeatures.driveModeLabel(2), "Sport");
        eq(PulseFeatures.driveModeLabel(3), "Snow");
        eq(PulseFeatures.driveModeLabel(-1), "—");

        eq(PulseFeatures.nextDriveMode(0), 1);
        eq(PulseFeatures.nextDriveMode(1), 2);
        eq(PulseFeatures.nextDriveMode(2), 3);
        eq(PulseFeatures.nextDriveMode(3), 0);
        eq(PulseFeatures.nextDriveMode(-1), 0);

        // Park only: Open and Close wait for Park, Stop never does
        eq(PulseFeatures.parkOnlyTailgate(PulseFeatures.TAILGATE_OPEN), true);
        eq(PulseFeatures.parkOnlyTailgate(PulseFeatures.TAILGATE_CLOSE), true);
        eq(PulseFeatures.parkOnlyTailgate(PulseFeatures.TAILGATE_STOP), false);

        // Read back: what the car reads after a write, against what was asked
        eq(PulseFeatures.windowsTook(10, 10), PulseFeatures.TOOK);
        eq(PulseFeatures.windowsTook(10, 8), PulseFeatures.TOOK);       // open is open
        eq(PulseFeatures.windowsTook(10, 0), PulseFeatures.NOT_TAKEN);  // asked to vent, still shut
        eq(PulseFeatures.windowsTook(0, 0), PulseFeatures.TOOK);
        eq(PulseFeatures.windowsTook(0, 10), PulseFeatures.NOT_TAKEN);  // asked to close, still open
        eq(PulseFeatures.windowsTook(0, -1), PulseFeatures.UNREAD);     // no reading is not a "closed"
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_OPEN, 1), PulseFeatures.TOOK);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_OPEN, 0), PulseFeatures.NOT_TAKEN);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_CLOSE, 0), PulseFeatures.TOOK);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_CLOSE, 1), PulseFeatures.NOT_TAKEN);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_CLOSE, -1), PulseFeatures.UNREAD);
        eq(PulseFeatures.tailgateTook(PulseFeatures.TAILGATE_STOP, 1), PulseFeatures.UNREAD);
        eq(PulseFeatures.driveModeTook(2, 2), PulseFeatures.TOOK);
        eq(PulseFeatures.driveModeTook(2, 0), PulseFeatures.NOT_TAKEN);
        eq(PulseFeatures.driveModeTook(0, -1), PulseFeatures.UNREAD);

        eq(PulseFeatures.tyreText(423f), "42.3 PSI");
        eq(PulseFeatures.tyreText(435f), "43.5 PSI");
        eq(PulseFeatures.tyreText(250f), "36 PSI");
        eq(PulseFeatures.tyreText(41f), "41 PSI");
        eq(PulseFeatures.tyreText(2.5f), "36 PSI");
        eq(PulseFeatures.tyreText(0f), "—");
        eq(PulseFeatures.tyreText(Float.NaN), "—");
        eq(PulseFeatures.tyreText(999f), "—");

        eq(PulseFeatures.voltage12vLabel(1), "Normal");
        eq(PulseFeatures.voltage12vLabel(0), "Low");
        eq(PulseFeatures.voltage12vLabel(1, 1), "Normal");
        eq(PulseFeatures.voltage12vLabel(1, 2), "Low");
        eq(PulseFeatures.voltage12vLabel(-1), "—");

        eq(PulseFeatures.sanitizePowerKw(-45), -45f);
        eq(PulseFeatures.sanitizePowerKw(0), 0f);
        eq(PulseFeatures.sanitizePowerKw(120), 120f);
        eq(Float.isNaN(PulseFeatures.sanitizePowerKw(Integer.MIN_VALUE)), true);
        eq(Float.isNaN(PulseFeatures.sanitizePowerKw(65535)), true);
        eq(PulseFeatures.powerKwText(-24.4f), "-24 kW");
        eq(PulseFeatures.powerKwText(48.2f), "+48 kW");
        eq(PulseFeatures.powerKwText(0f), "0 kW");
        eq(PulseFeatures.powerKwText(Float.NaN), "— kW");

        // TPMS alert thresholds, charging ETA, and current trip strip
        float[] normalTyres = {41f, 41f, 41.5f, 41f};
        eq(PulseFeatures.tyreAlertLevel(41f, normalTyres), 0);
        eq(PulseFeatures.tyreAlertLevel(35.5f, normalTyres), 2);  // >6 PSI below 41.5 -> critical
        eq(PulseFeatures.tyreAlertLevel(37.5f, normalTyres), 1);  // 4 PSI drop -> amber warning
        eq(PulseFeatures.tyreAlertLevel(35.0f, new float[]{35f, 35f, 35f, 35f}), 1); // <36 PSI -> amber
        eq(PulseFeatures.tyreAlertLevel(31.0f, new float[]{31f, 31f, 31f, 31f}), 2); // <32 PSI -> red
        eq(PulseFeatures.formatEta(42), "42 min");
        eq(PulseFeatures.formatEta(85), "1h 25m");
        eq(PulseFeatures.formatEta(60), "1h");
        eq(PulseFeatures.formatEta(-1), "");
        Trips.Trip curTrip = new Trips.Trip();
        curTrip.km = 14.2f; curTrip.kwh = 2.3856f; curTrip.min = 18;
        eq(PulseFeatures.formatTripStrip(curTrip), "TRIP  ·  14.2 km  ·  16.8 kWh/100km  ·  18 min");

        // Real-world range tests
        java.util.List<Trips.Trip> trips = new java.util.ArrayList<>();
        Trips.Trip city = new Trips.Trip();
        city.km = 20f; city.kwh = 3.2f; city.min = 30; // 40 km/h, 16.0 kWh/100km
        Trips.Trip hwy = new Trips.Trip();
        hwy.km = 100f; hwy.kwh = 22.0f; hwy.min = 60; // 100 km/h, 22.0 kWh/100km
        trips.add(city);
        trips.add(hwy);

        Trips.Reading live = new Trips.Reading();
        live.bat = 42.0f; live.soc = 50; // 84.0 kWh full pack
        PulseFeatures.RealRange rr = PulseFeatures.calcRealRange(trips, live);
        // Combined: 25.2 kWh / 120 km = 21.0 kWh/100km -> 42.0 / 21.0 * 100 = 200 km, full = 400 km
        eq(rr.realKm, 200);
        eq(rr.fullKm, 400);
        eq(rr.cityKm, 263); // 42.0 / 16.0 * 100 = 262.5 -> 263
        eq(rr.hwyKm, 191);  // 42.0 / 22.0 * 100 = 190.9 -> 191
        eq(PulseFeatures.effText(rr.recentEff), "21.0 kWh/100km");

        if (fails > 0) {
            System.out.println("PulseFeaturesTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("PulseFeaturesTest: ok");
    }

    private static void eq(Object got, Object want) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL want " + want + " got " + got);
        }
    }
}
