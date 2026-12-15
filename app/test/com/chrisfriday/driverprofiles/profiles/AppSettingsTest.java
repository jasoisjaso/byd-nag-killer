package com.chrisfriday.driverprofiles.profiles;

/** Mac-side tests for AppSettings: the defaults, the rules for a value never set, and the key names the device already holds. Run by test/run.sh. */
public class AppSettingsTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        MapSettingsStore store = new MapSettingsStore();
        AppSettings s = new AppSettings(store);

        // never set: the defaults
        check(!s.devRealCar(), "defaults: the real backend is off");
        TestLang.en();
        check(s.driverSide() == null && s.validationGate() == null, "defaults: driver side and validation gate are unset, so the build and locale decide");

        // driver side: anything but "right" is "left"
        s.setDriverSide("right");
        check("right".equals(s.driverSide()), "driver side: right is kept");
        s.setDriverSide("banana");
        check("left".equals(s.driverSide()), "driver side: anything else is left");

        // validation gate: unset is not the same as off
        s.setValidationGate(false);
        check(Boolean.FALSE.equals(s.validationGate()), "validation gate: a saved off is off, not unset");

        // values round-trip
        s.setDevRealCar(true);
        check(s.devRealCar(), "values: what was set is what is read");

        // the key names are what devices already hold: renaming one would silently reset the owner's choice
        check(store.contains("dev_real_car") && store.contains("driver_side") && store.contains("validation_gate"), "keys: switches keep their names");

        // automatic HUD brightness: the three keep their names, and each write of them is a new generation (the service starts afresh)
        int g0 = s.hudAutoGeneration();
        check(!s.hudAuto() && s.hudAutoMinimum() == 3 && s.hudAutoMaximum() == 9, "hud auto: off, levels 3 to 9 by default");
        s.setHudAuto(true, 2, 10);
        check(s.hudAuto() && s.hudAutoMinimum() == 2 && s.hudAutoMaximum() == 10 && s.hudAutoGeneration() == g0 + 1, "hud auto: a write is stored and changes the generation");
        s.setHudAuto(true, 2, 10);
        check(s.hudAutoGeneration() == g0 + 2, "hud auto: the same choice written again is still a new generation (a fresh run)");
        check(store.contains("hud_auto") && store.contains("hud_auto_min") && store.contains("hud_auto_max") && !store.contains("hud_auto_gen"), "keys: hud auto keeps its names and the generation is not stored");

        AppSettings card = new AppSettings(new MapSettingsStore());
        check(card.cardDrivers() == 2, "home card: two drivers until chosen");
        card.setCardDrivers(4);
        check(card.cardDrivers() == 4, "home card: the choice is kept");
        card.setCardDrivers(9);
        check(card.cardDrivers() == 4, "home card: never more than the widest card holds");
        card.setCardDrivers(0);
        check(card.cardDrivers() == 2, "home card: never fewer than two");
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
